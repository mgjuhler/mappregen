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
	 * @param radius radius in blocks, or empty for the configured one
	 * @param center centre {x, z} in blocks, or empty for the configured one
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
		int radiusBlocks = radius.orElse(dim.radiusBlocks);
		int centerX = center.map(c -> c[0]).orElse(dim.centerX);
		int centerZ = center.map(c -> c[1]).orElse(dim.centerZ);
		return begin(src, server, level, player, mode, radiusBlocks,
				Math.floorDiv(centerX, 16), Math.floorDiv(centerZ, 16), waitRadius(src, cfg, player, server));
	}

	private static int begin(CommandSourceStack src, MinecraftServer server, ServerLevel level, ServerPlayer player,
			Mode mode, int radiusBlocks, int centerChunkX, int centerChunkZ, int waitRadius) {
		MapPregenConfig cfg = MapPregen.config();
		BandPlanner planner = new BandPlanner(centerChunkX, centerChunkZ, waitRadius);
		ProgressData data = ProgressData.get(level);
		if (!data.geometryMatches(centerChunkX, centerChunkZ, planner.bandWidth())) {
			boolean hadProgress = data.bandWidth != 0 && (data.sweptBands > 0 || data.generatedBands > 0);
			data.resetGeometry(centerChunkX, centerChunkZ, planner.bandWidth());
			if (hadProgress) {
				src.sendSuccess(() -> Messages.tr("mappregen.msg.geometry_reset"), false);
			}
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
		src.sendSuccess(() -> Messages.tr("mappregen.msg.started", radiusBlocks, bandCount, waitRadius), false);
		return 1;
	}

	/** Chunks around the player that must arrive before stepping on: configured, or render distance minus 2. */
	private static int waitRadius(CommandSourceStack src, MapPregenConfig cfg, ServerPlayer player, MinecraftServer server) {
		if (cfg.waitRadius > 0) {
			return cfg.waitRadius;
		}
		int view = server.getPlayerList().getViewDistance();
		if (player != null) {
			view = Math.min(view, player.requestedViewDistance());
		}
		if (view < 3) {
			src.sendSuccess(() -> Messages.tr("mappregen.msg.low_render_distance"), false);
		}
		return Math.max(1, view - 2);
	}

	/** Runs once per server tick. */
	public static void tick(MinecraftServer server) {
		RunState run = RunState.of(server);
		if (!run.active()) {
			return;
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
		boolean restored = restoreSweeper(server, run, data);
		closeGenerator(run);
		data.lastRunChunks = run.chunksDone;
		data.lastRunNanos = System.nanoTime() - run.startNanos;
		data.lastRunTimeouts = run.sweep == null ? 0 : run.sweep.timeouts();
		data.mode = "";
		data.paused = false;
		if (restored || data.returnPoint.isEmpty()) {
			data.playerId = Optional.empty();
		}
		data.setDirty();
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
