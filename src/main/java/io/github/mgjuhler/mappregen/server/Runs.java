package io.github.mgjuhler.mappregen.server;

import io.github.mgjuhler.mappregen.MapPregen;
import io.github.mgjuhler.mappregen.core.BandPlanner;
import io.github.mgjuhler.mappregen.core.Eta;
import io.github.mgjuhler.mappregen.core.Throttle;
import io.github.mgjuhler.mappregen.core.config.DimensionSettings;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Starts, ticks and ends runs. Generator and flying player always start and stop together here. */
public final class Runs {
	private static final int ETA_WINDOW = 200;

	private Runs() {
	}

	/**
	 * Starts a run in the command source's dimension.
	 *
	 * A bare command continues what is stored for the dimension: its centre, and
	 * the larger of its radius and the configured one. The configured centre and
	 * radius only apply to a dimension without progress (or after a reset).
	 *
	 * @param radius radius in blocks, or empty for the stored or configured one
	 * @param center centre {x, z} in blocks, or empty for the stored or configured one
	 * @return 1 when a run started, 0 otherwise
	 */
	public static int start(CommandSourceStack src, Mode mode, OptionalInt radius, Optional<int[]> center) {
		MinecraftServer server = src.getServer();
		RunState run = RunState.of(server);
		if (run.active()) {
			src.sendFailure(Messages.tr("mappregen.msg.already_running"));
			return 0;
		}
		ServerPlayer player = src.getPlayer();
		if (mode.sweeps() && player == null) {
			src.sendFailure(Messages.tr("mappregen.msg.needs_player"));
			return 0;
		}
		ServerLevel level = src.getLevel();
		MapPregenConfig cfg = MapPregen.config();
		DimensionSettings dim = cfg.forDimension(level.dimension().identifier().toString());
		ProgressData stored = ProgressData.get(level);
		boolean hasStored = stored.bandWidth > 0 && (stored.sweptBands > 0 || stored.generatedBands > 0);
		int radiusBlocks = radius.orElse(hasStored ? Math.max(dim.radiusBlocks, stored.radiusBlocks) : dim.radiusBlocks);
		int centerChunkX = center.map(c -> Math.floorDiv(c[0], 16))
				.orElse(hasStored ? stored.centerChunkX : Math.floorDiv(dim.centerX, 16));
		int centerChunkZ = center.map(c -> Math.floorDiv(c[1], 16))
				.orElse(hasStored ? stored.centerChunkZ : Math.floorDiv(dim.centerZ, 16));
		return begin(src, server, level, player, mode, radiusBlocks,
				centerChunkX, centerChunkZ, waitRadius(src, cfg, player, server));
	}

	private static int begin(CommandSourceStack src, MinecraftServer server, ServerLevel level, ServerPlayer player,
			Mode mode, int radiusBlocks, int centerChunkX, int centerChunkZ, int waitRadius) {
		MapPregenConfig cfg = MapPregen.config();
		BandPlanner planner = new BandPlanner(centerChunkX, centerChunkZ, waitRadius);
		ProgressData data = ProgressData.get(level);
		adoptGeometry(src, data, planner);
		// A band that was flown reached the client, so its chunks exist. The generator never walks it again.
		if (data.generatedBands < data.sweptBands) {
			data.generatedBands = data.sweptBands;
			data.generatedIndexInBand = 0;
			data.setDirty();
		}
		int bandCount = planner.bandCount(radiusBlocks);
		boolean done = mode == Mode.GENERATE ? data.generatedBands >= bandCount : data.sweptBands >= bandCount;
		if (done) {
			src.sendSuccess(() -> Messages.tr("mappregen.msg.already_done", planner.coveredRadiusBlocks(bandCount)), false);
			return 0;
		}

		RunState run = RunState.of(server);
		run.dimension = level.dimension();
		run.mode = mode;
		run.planner = planner;
		run.bandCount = bandCount;
		run.radiusBlocks = radiusBlocks;
		run.throttle = new Throttle(cfg.chunksPerTick, cfg.throttleTargetMs);
		run.eta = new Eta(ETA_WINDOW);
		run.maxBlocksPerTick = cfg.maxBlocksPerTick;
		run.starterId = player == null ? null : player.getUUID();
		run.startNanos = System.nanoTime();
		run.chunksDone = 0;

		data.mode = mode.id();
		data.paused = false;
		data.radiusBlocks = radiusBlocks;
		data.playerId = Optional.ofNullable(run.starterId);
		data.setDirty();

		if (mode.generates()) {
			run.generator = new Generator(level, run, cfg.lookaheadBands);
		}
		if (mode.sweeps()) {
			run.sweep = new SweepController(server, level, run, player, cfg);
			run.sweep.start(player);
		}
		if (cfg.showBossBar && player != null) {
			run.hud = new PregenHud(player);
		}
		src.sendSuccess(() -> Messages.tr("mappregen.msg.started", radiusBlocks, bandCount, waitRadius), false);
		return 1;
	}

	/**
	 * Makes the stored progress fit the planner of this run. With the same
	 * centre and another band width (the render distance changed), what was
	 * covered is carried over as whole bands of the new width, rounded down.
	 * Only a new centre starts over.
	 */
	private static void adoptGeometry(CommandSourceStack src, ProgressData data, BandPlanner planner) {
		int cx = planner.centerChunkX();
		int cz = planner.centerChunkZ();
		if (data.geometryMatches(cx, cz, planner.bandWidth())) {
			return;
		}
		boolean hadProgress = data.bandWidth != 0 && (data.sweptBands > 0 || data.generatedBands > 0);
		if (data.bandWidth > 0 && data.centerChunkX == cx && data.centerChunkZ == cz) {
			BandPlanner old = new BandPlanner(cx, cz, data.waitRadius());
			int swept = planner.bandsWithinChunks(old.coveredChunks(data.sweptBands));
			int generated = planner.bandsWithinChunks(old.coveredChunks(data.generatedBands));
			data.resetGeometry(cx, cz, planner.bandWidth());
			data.sweptBands = swept;
			data.generatedBands = Math.max(generated, swept);
			data.setDirty();
			if (hadProgress) {
				src.sendSuccess(() -> Messages.tr("mappregen.msg.geometry_converted",
						Math.max(0, planner.coveredRadiusBlocks(swept))), false);
			}
			return;
		}
		data.resetGeometry(cx, cz, planner.bandWidth());
		if (hadProgress) {
			src.sendSuccess(() -> Messages.tr("mappregen.msg.geometry_reset"), false);
		}
	}

	/** Chunks around the player that must arrive before stepping on: configured, or what the view distance allows. */
	private static int waitRadius(CommandSourceStack src, MapPregenConfig cfg, ServerPlayer player, MinecraftServer server) {
		if (cfg.waitRadius > 0) {
			return cfg.waitRadius;
		}
		int view = viewDistance(player, server);
		if (view < 4) {
			src.sendSuccess(() -> Messages.tr("mappregen.msg.low_render_distance"), false);
		}
		return BandPlanner.autoWaitRadius(view);
	}

	private static int viewDistance(ServerPlayer player, MinecraftServer server) {
		int view = server.getPlayerList().getViewDistance();
		return player == null ? view : Math.min(view, player.requestedViewDistance());
	}

	/** Continues a paused run with the geometry it was started with. */
	public static int resume(CommandSourceStack src) {
		MinecraftServer server = src.getServer();
		if (RunState.of(server).active()) {
			src.sendFailure(Messages.tr("mappregen.msg.already_running"));
			return 0;
		}
		ServerLevel level = levelWithStoredRun(server, src.getLevel());
		if (level == null) {
			src.sendFailure(Messages.tr("mappregen.msg.nothing_to_resume"));
			return 0;
		}
		ProgressData data = ProgressData.get(level);
		Mode mode = Mode.fromId(data.mode);
		ServerPlayer player = src.getPlayer();
		if (mode.sweeps()) {
			if (player == null) {
				src.sendFailure(Messages.tr("mappregen.msg.needs_player"));
				return 0;
			}
			if (player.level() != level) {
				src.sendFailure(Messages.tr("mappregen.msg.resume_wrong_dimension", level.dimension().identifier().toString()));
				return 0;
			}
			if (BandPlanner.autoWaitRadius(viewDistance(player, server)) < data.waitRadius()) {
				int needed = 2;
				while (needed < 64 && BandPlanner.autoWaitRadius(needed) < data.waitRadius()) {
					needed++;
				}
				src.sendFailure(Messages.tr("mappregen.msg.resume_render_distance", needed));
				return 0;
			}
		}
		int started = begin(src, server, level, player, mode, data.radiusBlocks,
				data.centerChunkX, data.centerChunkZ, data.waitRadius());
		if (started == 0) {
			// Nothing was left to do: the stored run is over.
			data.clearRun();
		}
		return started;
	}

	/**
	 * Tells a joining player about a paused run of theirs, so a run interrupted
	 * by quitting the world is not silently forgotten.
	 *
	 * @return true when a hint was sent
	 */
	public static boolean joinHint(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		for (ServerLevel level : server.getAllLevels()) {
			ProgressData data = ProgressData.get(level);
			boolean theirs = data.playerId.map(id -> id.equals(player.getUUID())).orElse(false)
					|| (data.playerId.isEmpty() && server.isSingleplayerOwner(player.nameAndId()));
			if (data.hasRun() && data.paused && theirs) {
				player.sendSystemMessage(Messages.tr("mappregen.msg.resumable"));
				return true;
			}
		}
		return false;
	}

	private static ServerLevel levelWithStoredRun(MinecraftServer server, ServerLevel preferred) {
		if (ProgressData.get(preferred).hasRun()) {
			return preferred;
		}
		for (ServerLevel level : server.getAllLevels()) {
			if (ProgressData.get(level).hasRun()) {
				return level;
			}
		}
		return null;
	}

	public static int pauseCommand(CommandSourceStack src) {
		if (!RunState.of(src.getServer()).active()) {
			src.sendFailure(Messages.tr("mappregen.msg.not_running"));
			return 0;
		}
		pause(src.getServer(), "mappregen.msg.paused");
		return 1;
	}

	/** Stops the running run, or drops a paused one that is only stored. */
	public static int stopCommand(CommandSourceStack src) {
		MinecraftServer server = src.getServer();
		if (RunState.of(server).active()) {
			end(server, "mappregen.msg.stopped");
			return 1;
		}
		ServerLevel level = levelWithStoredRun(server, src.getLevel());
		if (level == null) {
			src.sendFailure(Messages.tr("mappregen.msg.not_running"));
			return 0;
		}
		ProgressData.get(level).clearRun();
		src.sendSuccess(() -> Messages.tr("mappregen.msg.stopped_stored"), false);
		return 1;
	}

	/** Changes the speed of the running run only; the saved config is not touched. */
	public static int speed(CommandSourceStack src, int chunksPerTick, OptionalInt blocksPerTick) {
		RunState run = RunState.of(src.getServer());
		if (!run.active()) {
			src.sendFailure(Messages.tr("mappregen.msg.not_running"));
			return 0;
		}
		run.throttle = new Throttle(chunksPerTick, MapPregen.config().throttleTargetMs);
		blocksPerTick.ifPresent(b -> run.maxBlocksPerTick = b);
		src.sendSuccess(() -> Messages.tr("mappregen.msg.speed_set", chunksPerTick, run.maxBlocksPerTick), false);
		return 1;
	}

	/**
	 * Marks the whole bands inside the radius as already flown, for an area an
	 * earlier tool has covered. Rounds down: a band that only partly lies
	 * inside is flown again rather than risking a hole in the map.
	 */
	public static int markSwept(CommandSourceStack src, int radiusBlocks) {
		MinecraftServer server = src.getServer();
		if (RunState.of(server).active()) {
			src.sendFailure(Messages.tr("mappregen.msg.already_running"));
			return 0;
		}
		ServerLevel level = src.getLevel();
		MapPregenConfig cfg = MapPregen.config();
		DimensionSettings dim = cfg.forDimension(level.dimension().identifier().toString());
		BandPlanner planner = new BandPlanner(Math.floorDiv(dim.centerX, 16), Math.floorDiv(dim.centerZ, 16),
				waitRadius(src, cfg, src.getPlayer(), server));
		ProgressData data = ProgressData.get(level);
		adoptGeometry(src, data, planner);
		int bands = planner.bandsWithin(radiusBlocks);
		if (bands == 0) {
			src.sendFailure(Messages.tr("mappregen.msg.marked_swept_none", radiusBlocks, planner.coveredRadiusBlocks(1)));
			return 0;
		}
		if (bands > data.sweptBands) {
			data.sweptBands = bands;
			data.sweptDistanceInBand = 0;
			data.setDirty();
		}
		int marked = data.sweptBands;
		src.sendSuccess(() -> Messages.tr("mappregen.msg.marked_swept", planner.coveredRadiusBlocks(marked), marked), false);
		return 1;
	}

	/** Forgets all progress for a dimension. Chunks on disk are not touched. */
	public static int reset(CommandSourceStack src, ServerLevel level, boolean confirmed) {
		String dimension = level.dimension().identifier().toString();
		if (RunState.of(src.getServer()).active()) {
			src.sendFailure(Messages.tr("mappregen.msg.already_running"));
			return 0;
		}
		if (!confirmed) {
			src.sendSuccess(() -> Messages.tr("mappregen.msg.reset_confirm", dimension), false);
			return 0;
		}
		ProgressData data = ProgressData.get(level);
		data.resetGeometry(0, 0, 0);
		data.clearRun();
		src.sendSuccess(() -> Messages.tr("mappregen.msg.reset_done", dimension), false);
		return 1;
	}

	public static int status(CommandSourceStack src) {
		MinecraftServer server = src.getServer();
		RunState run = RunState.of(server);
		if (run.active()) {
			ServerLevel level = server.getLevel(run.dimension);
			ProgressData data = ProgressData.get(level);
			src.sendSuccess(() -> Messages.tr("mappregen.status.running", run.dimension.identifier().toString(),
					run.mode.id(), run.radiusBlocks), false);
			if (run.generator != null) {
				src.sendSuccess(() -> Messages.tr("mappregen.status.generator", Math.min(data.generatedBands + 1, run.bandCount),
						run.bandCount, run.generator.chunksInFlight(), run.throttle.current()), false);
			}
			if (run.sweep != null) {
				src.sendSuccess(() -> Messages.tr(run.sweep.waitingForGenerator()
								? "mappregen.status.sweep_waiting" : "mappregen.status.sweep",
						Math.min(data.sweptBands + 1, run.bandCount), run.bandCount, percentDone(run, data),
						run.maxBlocksPerTick), false);
			}
			if (run.eta.hasEstimate()) {
				src.sendSuccess(() -> Messages.tr("mappregen.status.eta",
						Messages.duration(run.eta.estimateSeconds(chunksRemaining(run, data)))), false);
			}
			return 1;
		}
		src.sendSuccess(() -> Messages.tr("mappregen.msg.not_running"), false);
		for (ServerLevel level : server.getAllLevels()) {
			ProgressData data = ProgressData.get(level);
			String dimension = level.dimension().identifier().toString();
			if (data.bandWidth > 0) {
				BandPlanner planner = new BandPlanner(data.centerChunkX, data.centerChunkZ, data.waitRadius());
				src.sendSuccess(() -> Messages.tr("mappregen.status.stored", dimension,
						planner.coveredRadiusBlocks(data.generatedBands), planner.coveredRadiusBlocks(data.sweptBands)), false);
			}
			if (data.hasRun()) {
				src.sendSuccess(() -> Messages.tr("mappregen.status.paused", dimension, data.mode, data.radiusBlocks), false);
			}
		}
		return 1;
	}

	/** Chunks of the run that are done: flown ones when a player flies, generated ones otherwise. */
	public static long chunksDone(RunState run, ProgressData data) {
		if (run.mode == Mode.GENERATE) {
			return Math.min(run.planner.totalChunks(run.bandCount),
					run.planner.totalChunks(data.generatedBands) + data.generatedIndexInBand);
		}
		return Math.min(run.planner.totalChunks(run.bandCount),
				run.planner.sweptChunks(data.sweptBands, data.sweptDistanceInBand));
	}

	public static long chunksRemaining(RunState run, ProgressData data) {
		return Math.max(0, run.planner.totalChunks(run.bandCount) - chunksDone(run, data));
	}

	public static int percentDone(RunState run, ProgressData data) {
		long total = run.planner.totalChunks(run.bandCount);
		return total <= 0 ? 100 : (int) (100 * chunksDone(run, data) / total);
	}

	/** Runs once per server tick. */
	public static void tick(MinecraftServer server) {
		RunState run = RunState.of(server);
		if (!run.active()) {
			return;
		}
		if (run.hud != null) {
			run.hud.tick(run, ProgressData.get(server.getLevel(run.dimension)));
		}
		// The generator goes first, so a band it finishes this tick is open to the flying player at once.
		if (run.generator != null && run.generator.tick(server.getCurrentSmoothedTickTime()) && run.sweep == null) {
			end(server, "mappregen.msg.finished_generate");
			return;
		}
		if (run.sweep != null) {
			switch (run.sweep.tick()) {
				case PLAYER_GONE -> pause(server, "mappregen.msg.paused_player_left");
				case ABORTED -> end(server, "mappregen.msg.aborted_no_client");
				case FINISHED -> end(server, "mappregen.msg.finished");
				default -> { }
			}
		}
	}

	/** Stops the run but keeps it stored, so /pregen resume can continue it. */
	public static void pause(MinecraftServer server, String messageKey) {
		RunState run = RunState.of(server);
		if (!run.active()) {
			return;
		}
		ServerLevel level = server.getLevel(run.dimension);
		ProgressData data = ProgressData.get(level);
		restoreSweeper(server, run, data);
		closeGenerator(run);
		data.paused = true;
		data.setDirty();
		tell(server, run, Messages.tr(messageKey));
		run.clear();
	}

	/** Ends the run for good: finished, stopped by the user, or aborted. Progress counters stay. */
	public static void end(MinecraftServer server, String messageKey) {
		RunState run = RunState.of(server);
		if (!run.active()) {
			return;
		}
		ServerLevel level = server.getLevel(run.dimension);
		ProgressData data = ProgressData.get(level);
		restoreSweeper(server, run, data);
		closeGenerator(run);
		data.lastRunChunks = run.chunksDone;
		data.lastRunNanos = System.nanoTime() - run.startNanos;
		data.lastRunTimeouts = run.sweep == null ? 0 : run.sweep.timeouts();
		data.lastRunNewChunks = run.newChunks;
		data.clearRun();
		int bandsDone = run.mode == Mode.GENERATE ? data.generatedBands : data.sweptBands;
		tell(server, run, Messages.tr(messageKey, bandsDone, run.bandCount));
		if (data.lastRunTimeouts > 0) {
			tell(server, run, Messages.tr("mappregen.msg.finished_timeouts", data.lastRunTimeouts));
		}
		run.clear();
	}

	private static void closeGenerator(RunState run) {
		if (run.generator != null) {
			run.generator.close();
		}
		if (run.hud != null) {
			run.hud.remove();
		}
	}

	private static boolean restoreSweeper(MinecraftServer server, RunState run, ProgressData data) {
		if (run.sweep == null) {
			return false;
		}
		ServerPlayer player = server.getPlayerList().getPlayer(run.sweep.playerId());
		return player != null && SweepController.restore(player, data);
	}

	private static void tell(MinecraftServer server, RunState run, Component message) {
		ServerPlayer starter = run.starterId == null ? null : server.getPlayerList().getPlayer(run.starterId);
		if (starter != null) {
			starter.sendSystemMessage(message);
		} else {
			MapPregen.LOG.info(message.getString());
		}
	}
}
