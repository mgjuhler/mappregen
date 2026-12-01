package io.github.mgjuhler.mappregen.server;

import io.github.mgjuhler.mappregen.MapPregen;
import io.github.mgjuhler.mappregen.core.SweepPath;
import io.github.mgjuhler.mappregen.core.SweepStepper;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import io.github.mgjuhler.mappregen.net.ChunkReadyPayload;
import io.github.mgjuhler.mappregen.net.SweepStatePayload;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/**
 * Server side of the flying player. Moves the player along each band's path in
 * spectator mode and only steps on once the client reports that the chunks
 * around the current position have arrived.
 */
public final class SweepController {
	/** Give up when this many steps in a row time out: the client is not reporting at all. */
	static final int MAX_CONSECUTIVE_TIMEOUTS = 20;
	/** A client report older than this many server ticks is not trusted. */
	private static final int REPORT_MAX_AGE_TICKS = 10;

	public enum Result { RUNNING, PLAYER_GONE, ABORTED, FINISHED }

	private final MinecraftServer server;
	private final ServerLevel level;
	private final RunState run;
	private final UUID playerId;
	private final int flyY;
	private final SweepStepper stepper;
	private final int brakeTargetMs;
	private final boolean lookUp;

	private SweepPath path;
	private int pathBand = -1;
	private long bandStartNanos;
	private int timeouts;
	private boolean waitingForGenerator;

	// The last position the client confirmed; an abort rolls progress back to here.
	private int confirmedBand;
	private double confirmedDistance;

	private int reportChunkX;
	private int reportChunkZ;
	private boolean reportAllPresent;
	private int reportTick = Integer.MIN_VALUE / 2;

	public SweepController(MinecraftServer server, ServerLevel level, RunState run, ServerPlayer player,
			MapPregenConfig cfg) {
		this.server = server;
		this.level = level;
		this.run = run;
		this.playerId = player.getUUID();
		this.flyY = cfg.forDimension(level.dimension().identifier().toString()).flyY;
		this.stepper = new SweepStepper(cfg.minDwellTicks, cfg.waitTimeoutSeconds * 20, MAX_CONSECUTIVE_TIMEOUTS);
		this.brakeTargetMs = cfg.throttleTargetMs;
		this.lookUp = cfg.lookUpWhileFlying;
	}

	public UUID playerId() {
		return playerId;
	}

	public int timeouts() {
		return timeouts;
	}

	/** True while the flight is held back because the server is behind. */
	public boolean braking() {
		return stepper.holding();
	}

	public boolean waitingForGenerator() {
		return waitingForGenerator;
	}

	/** Remembers where the player was, switches to spectator and moves to where the sweep continues. */
	public void start(ServerPlayer player) {
		ProgressData data = ProgressData.get(level);
		data.returnPoint = Optional.of(new ProgressData.ReturnPoint(
				player.gameMode().getName(),
				player.level().dimension().identifier().toString(),
				player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
		data.playerId = Optional.of(playerId);
		data.setDirty();
		confirmedBand = data.sweptBands;
		confirmedDistance = data.sweptDistanceInBand;
		player.setGameMode(GameType.SPECTATOR);
		ensurePath(data.sweptBands);
		moveTo(player, data.sweptDistanceInBand);
		ServerPlayNetworking.send(player, new SweepStatePayload(true, run.planner.waitRadius()));
	}

	public void onClientReport(ChunkReadyPayload report) {
		reportChunkX = report.centerChunkX();
		reportChunkZ = report.centerChunkZ();
		reportAllPresent = report.allPresent();
		reportTick = server.getTickCount();
	}

	/** One server tick of flying. */
	public Result tick() {
		ServerPlayer player = server.getPlayerList().getPlayer(playerId);
		if (player == null || player.hasDisconnected() || !player.isAlive() || player.level() != level) {
			return Result.PLAYER_GONE;
		}
		ProgressData data = ProgressData.get(level);
		if (data.sweptBands >= run.bandCount) {
			return Result.FINISHED;
		}
		waitingForGenerator = run.mode == Mode.BOTH && data.generatedBands <= data.sweptBands;
		if (waitingForGenerator) {
			return Result.RUNNING;
		}
		ensurePath(data.sweptBands);

		// The check counts for the stop the path says, not for wherever the player is: a spectator
		// can drift with the movement keys. Put a player who left the stop's chunk back on it.
		double[] stop = path.positionAt(data.sweptDistanceInBand);
		int stopChunkX = chunkCoord(stop[0]);
		int stopChunkZ = chunkCoord(stop[1]);
		if (chunkCoord(player.getX()) != stopChunkX || chunkCoord(player.getZ()) != stopChunkZ) {
			moveTo(player, data.sweptDistanceInBand);
		}
		boolean fresh = server.getTickCount() - reportTick <= REPORT_MAX_AGE_TICKS;
		boolean sameChunk = reportChunkX == stopChunkX && reportChunkZ == stopChunkZ;
		// Hold the flight while the server is behind: it is the server that loads and sends the chunks.
		boolean serverBusy = brakeTargetMs > 0 && server.getCurrentSmoothedTickTime() > brakeTargetMs;
		switch (stepper.tick(fresh && sameChunk && reportAllPresent, serverBusy)) {
			case WAIT:
				return Result.RUNNING;
			case ABORT:
				// The steps taken on timeouts were never confirmed; they must not count as flown.
				data.sweptBands = confirmedBand;
				data.sweptDistanceInBand = confirmedDistance;
				data.setDirty();
				return Result.ABORTED;
			default:
				break;
		}
		if (!stepper.lastAdvanceWasTimeout()) {
			confirmedBand = data.sweptBands;
			confirmedDistance = data.sweptDistanceInBand;
		}
		if (stepper.lastAdvanceWasTimeout()) {
			timeouts++;
			MapPregen.LOG.warn("Chunks around chunk {},{} did not all reach the client in time; moving on",
					stopChunkX, stopChunkZ);
		}

		// Never step further than the wait radius, so the areas checked at two stops always overlap,
		// and never past a corner (see SweepPath.nextStop).
		double step = Math.min(run.maxBlocksPerTick, run.planner.waitRadius() * 16);
		data.sweptDistanceInBand = path.nextStop(data.sweptDistanceInBand, step);
		if (path.isComplete(data.sweptDistanceInBand)) {
			int finished = data.sweptBands;
			run.eta.record((int) Math.min(run.planner.chunkCount(finished), Integer.MAX_VALUE),
					System.nanoTime() - bandStartNanos);
			run.chunksDone += run.planner.chunkCount(finished);
			data.sweptBands++;
			data.sweptDistanceInBand = 0;
			data.setDirty();
			if (MapPregen.config().chatPerBand) {
				player.sendSystemMessage(Messages.tr("mappregen.msg.band_done", data.sweptBands, run.bandCount));
			}
			if (data.sweptBands >= run.bandCount) {
				return Result.FINISHED;
			}
			ensurePath(data.sweptBands);
		}
		data.setDirty();
		moveTo(player, data.sweptDistanceInBand);
		return Result.RUNNING;
	}

	private void ensurePath(int band) {
		if (pathBand != band) {
			path = run.planner.pathForBand(band);
			pathBand = band;
			bandStartNanos = System.nanoTime();
		}
	}

	private void moveTo(ServerPlayer player, double distance) {
		double[] pos = path.positionAt(distance);
		// Looking straight up keeps the terrain out of view, so the client does not build it.
		player.teleportTo(level, pos[0], flyY, pos[1], Set.of(), 0f, lookUp ? -90f : 90f, false);
	}

	private static int chunkCoord(double block) {
		return (int) Math.floor(block) >> 4;
	}

	/**
	 * Puts the player back where and how they were before the sweep.
	 *
	 * @return true when a stored return point was applied
	 */
	public static boolean restore(ServerPlayer player, ProgressData data) {
		Optional<ProgressData.ReturnPoint> stored = data.returnPoint;
		if (stored.isEmpty()) {
			return false;
		}
		ProgressData.ReturnPoint rp = stored.get();
		MinecraftServer server = player.level().getServer();
		ServerLevel target = null;
		Identifier dimension = Identifier.tryParse(rp.dimension());
		if (dimension != null) {
			target = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
		}
		if (target == null) {
			target = server.overworld();
		}
		player.teleportTo(target, rp.x(), rp.y(), rp.z(), Set.of(), rp.yaw(), rp.pitch(), false);
		player.setGameMode(GameType.byName(rp.gameMode(), GameType.SURVIVAL));
		data.returnPoint = Optional.empty();
		data.setDirty();
		if (ServerPlayNetworking.canSend(player, SweepStatePayload.TYPE)) {
			ServerPlayNetworking.send(player, new SweepStatePayload(false, 0));
		}
		return true;
	}

	/**
	 * Called when a player joins: if a sweep was cut short for this player
	 * (crash, lost connection), put them back. The run stays stored as paused.
	 */
	public static void restoreIfNeeded(ServerPlayer player) {
		for (ServerLevel level : player.level().getServer().getAllLevels()) {
			ProgressData data = ProgressData.get(level);
			if (data.returnPoint.isEmpty() || data.playerId.isEmpty() || !data.playerId.get().equals(player.getUUID())) {
				continue;
			}
			restore(player, data);
			if (data.hasRun()) {
				data.paused = true;
				data.setDirty();
			} else {
				data.playerId = Optional.empty();
				data.setDirty();
			}
		}
	}
}
