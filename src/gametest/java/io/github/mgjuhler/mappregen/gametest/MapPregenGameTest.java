package io.github.mgjuhler.mappregen.gametest;

import io.github.mgjuhler.mappregen.MapPregen;
import io.github.mgjuhler.mappregen.client.ChunkArrivalWatcher;
import io.github.mgjuhler.mappregen.client.ConfigScreenBuilder;
import io.github.mgjuhler.mappregen.client.StopKeybind;
import io.github.mgjuhler.mappregen.core.config.ConfigIO;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import io.github.mgjuhler.mappregen.server.Generator;
import io.github.mgjuhler.mappregen.server.ProgressData;
import io.github.mgjuhler.mappregen.server.RunState;
import java.util.Optional;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Automated in-game checks: a real client and integrated server run the mod end to end. */
public class MapPregenGameTest implements FabricClientGameTest {
	private static final Logger LOG = LoggerFactory.getLogger("mappregen-gametest");

	@Override
	public void runTest(ClientGameTestContext ctx) {
		ctx.runOnClient(mc -> mc.options.renderDistance().set(6));
		MapPregenConfig cfg = MapPregen.config();
		cfg.waitRadius = 2;
		cfg.maxBlocksPerTick = 16;
		cfg.chunksPerTick = 8;
		cfg.waitTimeoutSeconds = 5;
		cfg.lookaheadBands = 1;
		cfg.showBossBar = true;

		TestWorldSave save;
		double[] expected;
		try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
			TestServerContext server = sp.getServer();
			server.runCommand("gamemode creative @a");
			server.runCommand("difficulty peaceful");
			ctx.waitTicks(20);

			diskCheckOnlySkipsFullChunks(server);
			generateCreatesChunksOnDisk(ctx, server);
			sweepVisitsBandsAndRestoresPlayer(ctx, server);
			stopRestoresPlayer(ctx, server);
			silentClientAbortsTheRun(ctx, server);
			leavingTheDimensionPausesAndRestores(ctx, server);
			resumePauseAndStopOnStoredRun(ctx, server);
			alreadyDoneDoesNothing(ctx, server);
			resetNeedsConfirm(server);
			markSweptSkipsTheInnerBands(ctx, server);
			startGeneratesAheadAndFlies(ctx, server);
			speedAndStatusOnRunningRun(ctx, server);
			generateWithCentreSkipsExistingChunks(ctx, server);
			autoWaitRadiusWorksAtHighRenderDistance(ctx, server);
			progressSurvivesAChangedWaitRadius(ctx, server);
			bareCommandContinuesTheStoredRun(ctx, server);
			stopKeyEndsTheRun(ctx, server);
			configScreenOpensAndSaves(ctx);

			save = sp.getWorldSave();
			expected = startSweepBeforeLeaving(ctx, server);
		}
		// The world was closed in the middle of a sweep. Open it again.
		try (TestSingleplayerContext sp = save.open()) {
			leavingTheWorldKeepsProgressAndPlayer(ctx, sp.getServer(), expected);
		}
		LOG.info("All MapPregen client gametests passed");
	}

	/** Starts a sweep and returns {sweptBands, sweptDistanceInBand} shortly before the world is closed. */
	private double[] startSweepBeforeLeaving(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		exec(server, "pregen reset confirm");
		check("leave: sweep starts", exec(server, "pregen sweep 2000") == 1 ? null : "sweep did not start");
		ctx.waitTicks(100);
		return server.computeOnServer(s -> {
			ProgressData d = progress(s);
			if (player(s).gameMode() != GameType.SPECTATOR) throw new AssertionError("leave: player is not flying");
			return new double[] {d.sweptBands, d.sweptDistanceInBand};
		});
	}

	/** Quitting mid-sweep must not strand the player in spectator, and the progress must be on disk. */
	private void leavingTheWorldKeepsProgressAndPlayer(ClientGameTestContext ctx, TestServerContext server, double[] expected) {
		ctx.waitTicks(40);
		check("leaving the world keeps progress and player", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			ServerPlayer p = player(s);
			if (p.gameMode() != GameType.CREATIVE) return "player came back as " + p.gameMode() + ", expected CREATIVE";
			if (Math.abs(p.getX() - 100.5) > 0.01 || Math.abs(p.getY() - 120) > 0.01 || Math.abs(p.getZ() - 100.5) > 0.01)
				return "player came back at " + p.position() + ", expected 100.5 120 100.5";
			if (!d.hasRun() || !d.paused) return "the run should be stored as paused, but mode='" + d.mode + "' paused=" + d.paused;
			if (d.bandWidth != 5) return "stored band width is " + d.bandWidth + ", expected 5";
			if (d.radiusBlocks != 2000) return "stored radius is " + d.radiusBlocks;
			double before = expected[0] * 1e6 + expected[1];
			double now = d.sweptBands * 1e6 + d.sweptDistanceInBand;
			if (now < before) return "progress went back: was band " + expected[0] + " + " + expected[1] + ", now band "
					+ d.sweptBands + " + " + d.sweptDistanceInBand;
			if (d.sweptBands == 0 && d.sweptDistanceInBand == 0) return "no progress was stored at all";
			return null;
		}));
		check("join hint tells about the paused run", server.computeOnServer(s ->
				io.github.mgjuhler.mappregen.server.Runs.joinHint(player(s)) ? null : "no hint for a stored paused run"));
		check("resume after restart", exec(server, "pregen resume") == 1 ? null : "/pregen resume failed after reopening the world");
		ctx.waitTicks(40);
		check("resume after restart flies on", server.computeOnServer(s ->
				player(s).gameMode() == GameType.SPECTATOR && !progress(s).paused ? null : "the run did not continue"));
		exec(server, "pregen stop");
		ctx.waitTicks(10);
		check("stop after restart restores player", server.computeOnServer(s ->
				player(s).gameMode() == GameType.CREATIVE ? null : "player is " + player(s).gameMode()));
		check("no join hint without a stored run", server.computeOnServer(s ->
				io.github.mgjuhler.mappregen.server.Runs.joinHint(player(s)) ? "hint sent although nothing is stored" : null));
	}

	/** Only a chunk stored with status "full" may be skipped; a half-generated one must be finished. */
	private void diskCheckOnlySkipsFullChunks(TestServerContext server) {
		check("disk check only skips full chunks", server.computeOnServer(s -> {
			CompoundTag full = new CompoundTag();
			full.putString("Status", "minecraft:full");
			CompoundTag half = new CompoundTag();
			half.putString("Status", "minecraft:features");
			if (!Generator.isFullOnDisk(Optional.of(full))) return "a chunk stored as full was not recognised";
			if (Generator.isFullOnDisk(Optional.of(half))) return "a chunk stored at status 'features' was treated as done";
			if (Generator.isFullOnDisk(Optional.of(new CompoundTag()))) return "a chunk without status was treated as done";
			if (Generator.isFullOnDisk(Optional.empty())) return "a missing chunk was treated as done";
			return null;
		}));
	}

	/** /pregen generate creates every chunk of the area on disk without touching the player. */
	private void generateCreatesChunksOnDisk(ClientGameTestContext ctx, TestServerContext server) {
		// An untouched area far from the player; w=2 and radius 32 blocks (2 chunks) -> one band of 5x5 chunks.
		MapPregen.config().overworld.centerX = 4800;
		MapPregen.config().overworld.centerZ = 4800;
		try {
			check("generate: area is empty before", server.computeOnServer(s ->
					countFullOnDisk(s, 300, 300, 2) == 0 ? null : "chunks around 300,300 already exist on disk"));
			server.runCommand("pregen generate 32");
			ctx.waitTicks(5);
			check("generate start", server.computeOnServer(s -> {
				if (!"generate".equals(progress(s).mode)) return "stored mode is '" + progress(s).mode + "', expected 'generate'";
				if (player(s).gameMode() != GameType.CREATIVE) return "generate must not touch the player's game mode";
				return null;
			}));
			waitForServer(ctx, server, 2400, s -> !progress(s).hasRun());
			// Write everything out, so the check below reads what is really on disk.
			server.runOnServer(s -> s.saveAllChunks(true, true, true));
			check("generate creates chunks on disk", server.computeOnServer(s -> {
				ProgressData d = progress(s);
				if (d.generatedBands != 1) return "generatedBands is " + d.generatedBands + ", expected 1";
				int full = countFullOnDisk(s, 300, 300, 2);
				if (full != 25) return full + " of 25 chunks are full on disk";
				if (d.lastRunChunks != 25) return "last run counted " + d.lastRunChunks + " chunks, expected 25";
				return null;
			}));
		} finally {
			MapPregen.config().overworld.centerX = 0;
			MapPregen.config().overworld.centerZ = 0;
		}
	}

	private static int countFullOnDisk(MinecraftServer server, int centerChunkX, int centerChunkZ, int radius) {
		int full = 0;
		for (int x = centerChunkX - radius; x <= centerChunkX + radius; x++) {
			for (int z = centerChunkZ - radius; z <= centerChunkZ + radius; z++) {
				Optional<CompoundTag> tag = server.overworld().getChunkSource().chunkMap.read(new ChunkPos(x, z)).join();
				if (Generator.isFullOnDisk(tag)) {
					full++;
				}
			}
		}
		return full;
	}

	/** A sweep puts the player in spectator, flies every band and puts the player back exactly. */
	private void sweepVisitsBandsAndRestoresPlayer(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		// The generate test left progress around 4800,4800; a bare command would continue that area.
		exec(server, "pregen reset confirm");
		// w=2 -> band width 5; radius 100 blocks = 7 chunks -> bands 0 and 1
		server.runCommand("execute as @a at @s run pregen sweep 100");
		ctx.waitTicks(10);
		check("sweep start", server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			if (p.gameMode() != GameType.SPECTATOR) return "player is " + p.gameMode() + ", expected SPECTATOR during the sweep";
			if (!"sweep".equals(progress(s).mode)) return "stored mode is '" + progress(s).mode + "', expected 'sweep'";
			// Looking at the sky keeps the terrain out of view, so the client does not build it.
			if (Math.abs(p.getXRot() + 90) > 0.5) return "player looks at pitch " + p.getXRot() + ", expected straight up (-90)";
			return null;
		}));
		waitForServer(ctx, server, 6000, s -> !progress(s).hasRun());
		check("sweep visits bands and restores player", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			ServerPlayer p = player(s);
			if (d.sweptBands != 2) return "sweptBands is " + d.sweptBands + ", expected 2";
			if (d.lastRunTimeouts != 0) return d.lastRunTimeouts + " steps timed out, expected 0";
			if (p.gameMode() != GameType.CREATIVE) return "player is " + p.gameMode() + ", expected CREATIVE again";
			if (Math.abs(p.getX() - 100.5) > 0.01 || Math.abs(p.getY() - 120) > 0.01 || Math.abs(p.getZ() - 100.5) > 0.01)
				return "player is at " + p.position() + ", expected 100.5 120 100.5";
			if (Math.abs(p.getYRot() - 45) > 0.5 || Math.abs(p.getXRot() - 10) > 0.5)
				return "player looks " + p.getYRot() + "/" + p.getXRot() + ", expected 45/10";
			if (d.returnPoint.isPresent()) return "return point still stored after the run";
			return null;
		}));
	}

	/** /pregen stop in the middle of a sweep restores the player and keeps the progress. */
	private void stopRestoresPlayer(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		server.runCommand("execute as @a at @s run pregen sweep 400");
		ctx.waitTicks(3);
		check("larger radius continues from the edge", server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			double fromCentre = Math.max(Math.abs(p.getX() - 8), Math.abs(p.getZ() - 8));
			// bands 0 and 1 are done; band 2's midline is 160 blocks out. It must not start at the centre again.
			return Math.abs(fromCentre - 160) < 1 ? null : "player is " + fromCentre + " blocks from the centre, expected 160";
		}));
		ctx.waitTicks(20);
		// A spectator can drift with the movement keys. The check must be made where the path says, not where the player is.
		server.runCommand("tp @a 3000 200 3000");
		ctx.waitTicks(4);
		check("a player moved off the path is put back at once", server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			double fromCentre = Math.max(Math.abs(p.getX() - 8), Math.abs(p.getZ() - 8));
			return fromCentre < 400 ? null : "player is still " + fromCentre + " blocks from the centre, far off the path";
		}));
		ctx.waitTicks(33);
		check("stop: sweep is running", server.computeOnServer(s ->
				player(s).gameMode() == GameType.SPECTATOR ? null : "player is not in spectator 60 ticks into the sweep"));
		server.runCommand("pregen stop");
		ctx.waitTicks(10);
		check("stop restores player", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			ServerPlayer p = player(s);
			if (d.hasRun()) return "a run is still stored after stop: mode '" + d.mode + "'";
			if (p.gameMode() != GameType.CREATIVE) return "player is " + p.gameMode() + ", expected CREATIVE";
			if (Math.abs(p.getX() - 100.5) > 0.01 || Math.abs(p.getZ() - 100.5) > 0.01) return "player is at " + p.position();
			if (d.sweptBands < 2) return "sweptBands dropped to " + d.sweptBands + ", progress must be kept";
			return null;
		}));
	}

	/** A client that never reports chunks (no mod installed) must not keep the player flying forever. */
	private void silentClientAbortsTheRun(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		int before = server.computeOnServer(s -> progress(s).sweptBands);
		double distanceBefore = server.computeOnServer(s -> progress(s).sweptDistanceInBand);
		MapPregen.config().waitTimeoutSeconds = 1;
		ChunkArrivalWatcher.suppress(true);
		try {
			server.runCommand("execute as @a at @s run pregen sweep 2000");
			// 20 steps in a row time out after 1 s each, then the run gives up.
			waitForServer(ctx, server, 700, s -> !progress(s).hasRun());
		} finally {
			ChunkArrivalWatcher.suppress(false);
			MapPregen.config().waitTimeoutSeconds = 5;
		}
		check("silent client aborts the run", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			ServerPlayer p = player(s);
			if (p.gameMode() != GameType.CREATIVE) return "player is " + p.gameMode() + ", expected CREATIVE after the abort";
			if (Math.abs(p.getX() - 100.5) > 0.01 || Math.abs(p.getZ() - 100.5) > 0.01) return "player is at " + p.position();
			if (d.sweptBands != before) return "sweptBands went from " + before + " to " + d.sweptBands + " although nothing was confirmed";
			if (d.sweptDistanceInBand != distanceBefore)
				return "distance in band went from " + distanceBefore + " to " + d.sweptDistanceInBand
						+ "; unconfirmed steps must not count as flown";
			if (d.lastRunTimeouts < 19) return "only " + d.lastRunTimeouts + " timeouts recorded, expected the 19 that moved on";
			return null;
		}));
	}

	/** Leaving the run's dimension pauses the run and puts the player back; it never flies on in the wrong world. */
	private void leavingTheDimensionPausesAndRestores(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		server.runCommand("execute as @a at @s run pregen sweep 2000");
		ctx.waitTicks(40);
		check("dimension change: sweep is running", server.computeOnServer(s ->
				player(s).gameMode() == GameType.SPECTATOR ? null : "player is not in spectator"));
		server.runCommand("execute in minecraft:the_nether run tp @a 0 100 0");
		ctx.waitTicks(40);
		check("leaving the dimension pauses and restores", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			ServerPlayer p = player(s);
			if (!d.hasRun() || !d.paused) return "run should be stored as paused, but mode='" + d.mode + "' paused=" + d.paused;
			if (p.level() != s.overworld()) return "player is in " + p.level().dimension().identifier() + ", expected the overworld";
			if (p.gameMode() != GameType.CREATIVE) return "player is " + p.gameMode() + ", expected CREATIVE";
			if (Math.abs(p.getX() - 100.5) > 0.01 || Math.abs(p.getZ() - 100.5) > 0.01) return "player is at " + p.position();
			return null;
		}));
	}

	/** A run paused by leaving the dimension can be resumed, paused by command, and dropped with stop. */
	private void resumePauseAndStopOnStoredRun(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		double distanceBefore = server.computeOnServer(s -> progress(s).sweptDistanceInBand);
		int bandsBefore = server.computeOnServer(s -> progress(s).sweptBands);
		check("resume returns success", exec(server, "pregen resume") == 1 ? null : "/pregen resume did not start anything");
		ctx.waitTicks(40);
		check("resume continues the stored run", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			if (player(s).gameMode() != GameType.SPECTATOR) return "player is " + player(s).gameMode() + ", expected SPECTATOR";
			if (d.paused) return "run is still marked paused";
			if (d.sweptBands < bandsBefore) return "sweptBands went back from " + bandsBefore + " to " + d.sweptBands;
			if (d.sweptBands == bandsBefore && d.sweptDistanceInBand <= distanceBefore)
				return "distance did not move on from " + distanceBefore + " (now " + d.sweptDistanceInBand + ")";
			return null;
		}));
		check("pause returns success", exec(server, "pregen pause") == 1 ? null : "/pregen pause failed");
		ctx.waitTicks(10);
		check("pause restores player and keeps the run", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			if (player(s).gameMode() != GameType.CREATIVE) return "player is " + player(s).gameMode() + ", expected CREATIVE";
			if (!d.hasRun() || !d.paused) return "run should be stored as paused";
			if (RunState.of(s).active()) return "run is still active in memory";
			return null;
		}));
		check("stop drops a paused run", exec(server, "pregen stop") == 1 ? null : "/pregen stop refused to drop the paused run");
		check("stop dropped the stored run", server.computeOnServer(s -> progress(s).hasRun() ? "run is still stored" : null));
		check("resume with nothing stored fails", exec(server, "pregen resume") == 0 ? null : "/pregen resume claimed success");
	}

	/** A radius that is already covered starts nothing and leaves the player alone. */
	private void alreadyDoneDoesNothing(ClientGameTestContext ctx, TestServerContext server) {
		int bandsBefore = server.computeOnServer(s -> progress(s).sweptBands);
		check("already done returns 0", exec(server, "pregen sweep 50") == 0 ? null : "/pregen sweep 50 started a run");
		ctx.waitTicks(5);
		check("already done does nothing", server.computeOnServer(s -> {
			if (player(s).gameMode() != GameType.CREATIVE) return "player is " + player(s).gameMode();
			if (progress(s).hasRun()) return "a run was stored";
			if (progress(s).sweptBands != bandsBefore) return "sweptBands changed";
			return null;
		}));
		check("radius 0 does nothing", exec(server, "pregen sweep 0") == 0 ? null : "/pregen sweep 0 started a run");
	}

	/** /pregen reset only resets after confirm. */
	private void resetNeedsConfirm(TestServerContext server) {
		int bandsBefore = server.computeOnServer(s -> progress(s).sweptBands);
		check("reset without confirm returns 0", exec(server, "pregen reset") == 0 ? null : "reset ran without confirm");
		check("reset without confirm keeps progress", server.computeOnServer(s ->
				progress(s).sweptBands == bandsBefore && bandsBefore > 0 ? null : "sweptBands is " + progress(s).sweptBands));
		check("reset confirm returns 1", exec(server, "pregen reset confirm") == 1 ? null : "reset confirm failed");
		check("reset confirm clears progress", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			return d.sweptBands == 0 && d.generatedBands == 0 && d.bandWidth == 0 ? null
					: "left: swept " + d.sweptBands + ", generated " + d.generatedBands + ", bandWidth " + d.bandWidth;
		}));
	}

	/** /pregen mark-swept marks whole bands inside the radius as flown, so the next sweep starts outside them. */
	private void markSweptSkipsTheInnerBands(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		// w=2: bands reach out to 2, 7, 12 chunks. 130 blocks = 8 chunks -> bands 0 and 1 fit, band 2 does not.
		check("mark-swept returns 1", exec(server, "pregen mark-swept 130") == 1 ? null : "mark-swept failed");
		check("mark-swept rounds down to whole bands", server.computeOnServer(s ->
				progress(s).sweptBands == 2 ? null : "sweptBands is " + progress(s).sweptBands + ", expected 2"));
		check("a run with generator skips the bands already flown", server.computeOnServer(s -> {
			try {
				s.getCommands().getDispatcher().execute("pregen start 160", player(s).createCommandSourceStack());
			} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
				return "start failed: " + e.getMessage();
			}
			// Flown means the client had the chunks, so they exist. The generator must not walk them again
			// while the player waits in spectator.
			int generated = progress(s).generatedBands;
			return generated >= 2 ? null : "generator starts at band " + generated + " although bands 0 and 1 are marked as flown";
		}));
		exec(server, "pregen stop");
		ctx.waitTicks(10);
		standAtStart(ctx, server);
		check("sweep after mark-swept starts", exec(server, "pregen sweep 160") == 1 ? null : "sweep did not start");
		ctx.waitTicks(5);
		check("sweep starts on the first unmarked band", server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			double fromCentre = Math.max(Math.abs(p.getX() - 8), Math.abs(p.getZ() - 8));
			// band 2's midline is 2 * 5 chunks = 160 blocks from the centre chunk's centre
			return Math.abs(fromCentre - 160) < 1 ? null : "player is " + fromCentre + " blocks from the centre, expected 160";
		}));
		waitForServer(ctx, server, 6000, s -> !progress(s).hasRun());
		check("sweep after mark-swept finishes", server.computeOnServer(s ->
				progress(s).sweptBands == 3 && progress(s).lastRunTimeouts == 0 ? null
						: "sweptBands " + progress(s).sweptBands + ", timeouts " + progress(s).lastRunTimeouts));
	}

	/** /pregen start generates ahead of the flying player and both finish every band. */
	private void startGeneratesAheadAndFlies(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		exec(server, "pregen reset confirm");
		check("start returns 1", exec(server, "pregen start 100") == 1 ? null : "start failed");
		ctx.waitTicks(10);
		check("start: both parts run", server.computeOnServer(s -> {
			RunState run = RunState.of(s);
			if (run.generator == null || run.sweep == null) return "generator or sweep missing";
			if (player(s).gameMode() != GameType.SPECTATOR) return "player is " + player(s).gameMode();
			return null;
		}));
		waitForServer(ctx, server, 6000, s -> !progress(s).hasRun());
		check("start generates ahead and flies", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			if (d.generatedBands != 2 || d.sweptBands != 2) return "generated " + d.generatedBands + ", swept " + d.sweptBands + ", expected 2 and 2";
			if (d.lastRunTimeouts != 0) return d.lastRunTimeouts + " timeouts";
			if (player(s).gameMode() != GameType.CREATIVE) return "player is " + player(s).gameMode();
			return null;
		}));
	}

	/** /pregen speed changes a running run; /pregen status works with and without a run. */
	private void speedAndStatusOnRunningRun(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		check("status without a run", exec(server, "pregen status") == 1 ? null : "status failed without a run");
		check("speed without a run fails", exec(server, "pregen speed 2") == 0 ? null : "speed claimed success without a run");
		exec(server, "pregen start 2000");
		ctx.waitTicks(10);
		check("speed returns 1", exec(server, "pregen speed 2 4") == 1 ? null : "speed failed");
		check("speed changes the running run", server.computeOnServer(s -> {
			RunState run = RunState.of(s);
			if (run.maxBlocksPerTick != 4) return "maxBlocksPerTick is " + run.maxBlocksPerTick;
			if (run.throttle.configured() != 2) return "chunks per tick is " + run.throttle.configured();
			if (MapPregen.config().chunksPerTick != 8) return "speed must not change the saved config";
			return null;
		}));
		check("status with a run", exec(server, "pregen status") == 1 ? null : "status failed during a run");
		ctx.waitTicks(30);
		net.minecraft.server.level.ServerBossEvent[] bar = new net.minecraft.server.level.ServerBossEvent[1];
		check("boss bar is shown during a run", server.computeOnServer(s -> {
			RunState run = RunState.of(s);
			if (run.hud == null) return "no boss bar although showBossBar is on";
			bar[0] = run.hud.event();
			if (!bar[0].getPlayers().contains(player(s))) return "the player does not see the boss bar";
			String title = bar[0].getName().getString();
			if (!title.contains("MapPregen") || !title.contains("%")) return "unexpected boss bar title: " + title;
			return null;
		}));
		check("second start is refused", exec(server, "pregen start 100") == 0 ? null : "a second run started");
		exec(server, "pregen stop");
		ctx.waitTicks(10);
		check("boss bar is removed after the run", server.computeOnServer(s ->
				bar[0].getPlayers().isEmpty() ? null : "the boss bar is still shown after stop"));
	}

	/** A centre given on the command line is used, and a second pass finds every chunk on disk. */
	private void generateWithCentreSkipsExistingChunks(ClientGameTestContext ctx, TestServerContext server) {
		check("generate with centre starts", exec(server, "pregen generate 32 -4800 -4800") == 1 ? null : "generate failed");
		waitForServer(ctx, server, 2400, s -> !progress(s).hasRun());
		server.runOnServer(s -> s.saveAllChunks(true, true, true));
		check("generate with centre", server.computeOnServer(s -> {
			int full = countFullOnDisk(s, -300, -300, 2);
			if (full != 25) return full + " of 25 chunks are full on disk around -300,-300";
			if (progress(s).lastRunNewChunks != 25) return "new chunks: " + progress(s).lastRunNewChunks + ", expected 25";
			return null;
		}));
		exec(server, "pregen reset confirm");
		check("second generate starts", exec(server, "pregen generate 32 -4800 -4800") == 1 ? null : "second generate failed");
		waitForServer(ctx, server, 2400, s -> !progress(s).hasRun());
		check("second pass skips existing chunks", server.computeOnServer(s -> {
			ProgressData d = progress(s);
			if (d.generatedBands != 1) return "generatedBands is " + d.generatedBands;
			if (d.lastRunChunks != 25) return "chunks handled: " + d.lastRunChunks + ", expected 25";
			if (d.lastRunNewChunks != 0) return d.lastRunNewChunks + " chunks were generated again";
			return null;
		}));
	}

	/** With the wait radius on auto and a high render distance, the corner chunks must still arrive. */
	private void autoWaitRadiusWorksAtHighRenderDistance(ClientGameTestContext ctx, TestServerContext server) {
		MapPregen.config().waitRadius = 0;
		setRenderDistance(ctx, 12);
		ctx.waitTicks(40);
		try {
			standAtStart(ctx, server);
			// The test before left progress around -4800,-4800; a bare command would continue that area.
			exec(server, "pregen reset confirm");
			check("auto sweep starts", exec(server, "pregen sweep 100") == 1 ? null : "sweep failed");
			waitForServer(ctx, server, 6000, s -> !progress(s).hasRun());
			check("auto wait radius works at render distance 12", server.computeOnServer(s -> {
				ProgressData d = progress(s);
				if (d.bandWidth != 17) return "band width is " + d.bandWidth + ", expected 17 (wait radius 8)";
				if (d.lastRunTimeouts != 0) return d.lastRunTimeouts + " steps timed out: chunks in the wait square never arrived";
				if (d.sweptBands != 1) return "sweptBands is " + d.sweptBands;
				return null;
			}));
		} finally {
			MapPregen.config().waitRadius = 2;
			setRenderDistance(ctx, 6);
		}
	}

	/** Another render distance means bands of another width. What was covered must be carried over, not thrown away. */
	private void progressSurvivesAChangedWaitRadius(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		exec(server, "pregen reset confirm");
		// wait radius 2: bands reach 2, 7, 12 chunks out. Mark three bands (12 chunks = 192 blocks) as flown.
		check("carry over: mark", exec(server, "pregen mark-swept 192") == 1 ? null : "mark-swept failed");
		check("carry over: three bands marked", server.computeOnServer(s ->
				progress(s).sweptBands == 3 ? null : "sweptBands is " + progress(s).sweptBands));
		MapPregen.config().waitRadius = 3;
		try {
			// wait radius 3: bands reach 3, 10, 17 chunks. Two of them fit inside the 12 chunks already covered.
			check("progress survives a changed wait radius", server.computeOnServer(s -> {
				try {
					s.getCommands().getDispatcher().execute("pregen sweep 400", player(s).createCommandSourceStack());
				} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
					return "sweep failed: " + e.getMessage();
				}
				ProgressData d = progress(s);
				if (d.bandWidth != 7) return "band width is " + d.bandWidth + ", expected 7";
				if (d.sweptBands != 2) return "sweptBands is " + d.sweptBands + ", expected 2 carried over (0 means it started over)";
				if (d.generatedBands < 2) return "generatedBands is " + d.generatedBands + ", expected at least 2";
				return null;
			}));
			exec(server, "pregen stop");
			ctx.waitTicks(10);
			// A new centre is a different area: that does start over.
			check("a new centre starts over", server.computeOnServer(s -> {
				try {
					s.getCommands().getDispatcher().execute("pregen sweep 400 1600 1600", player(s).createCommandSourceStack());
				} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
					return "sweep failed: " + e.getMessage();
				}
				return progress(s).sweptBands == 0 ? null : "sweptBands is " + progress(s).sweptBands + " for a new centre";
			}));
			exec(server, "pregen stop");
			ctx.waitTicks(10);
		} finally {
			MapPregen.config().waitRadius = 2;
		}
	}

	/**
	 * A run started with its own centre and radius, then stopped. A bare command afterwards must continue that
	 * run, not start over around the configured centre (Mads lost 15 bands to this on 01-12).
	 */
	private void bareCommandContinuesTheStoredRun(ClientGameTestContext ctx, TestServerContext server) {
		standAtStart(ctx, server);
		exec(server, "pregen reset confirm");
		check("bare: explicit run starts", exec(server, "pregen sweep 9000 1600 1600") == 1 ? null : "sweep failed");
		exec(server, "pregen stop");
		ctx.waitTicks(10);
		server.runOnServer(s -> {
			progress(s).sweptBands = 2;
			progress(s).generatedBands = 2;
			progress(s).setDirty();
		});
		check("bare command continues the stored run", server.computeOnServer(s -> {
			try {
				s.getCommands().getDispatcher().execute("pregen sweep", player(s).createCommandSourceStack());
			} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
				return "bare sweep failed: " + e.getMessage();
			}
			ProgressData d = progress(s);
			if (d.centerChunkX != 100 || d.centerChunkZ != 100)
				return "centre chunk is " + d.centerChunkX + "," + d.centerChunkZ + ", expected the stored 100,100";
			if (d.sweptBands != 2) return "sweptBands is " + d.sweptBands + ", expected 2 kept (0 means it started over)";
			if (RunState.of(s).radiusBlocks != 9000) return "radius is " + RunState.of(s).radiusBlocks + ", expected the stored 9000";
			return null;
		}));
		exec(server, "pregen stop");
		ctx.waitTicks(10);
		exec(server, "pregen reset confirm");
	}

	/** The stop key is registered (unbound by default) and ends a run like /pregen stop. */
	private void stopKeyEndsTheRun(ClientGameTestContext ctx, TestServerContext server) {
		check("stop key is registered", ctx.computeOnClient(mc -> {
			for (net.minecraft.client.KeyMapping key : mc.options.keyMappings) {
				if ("mappregen.key.stop".equals(key.getName())) {
					return key.isUnbound() ? null : "the stop key must not claim a key by default";
				}
			}
			return "no key mapping named mappregen.key.stop";
		}));
		standAtStart(ctx, server);
		exec(server, "pregen reset confirm");
		exec(server, "pregen start 2000");
		ctx.waitTicks(20);
		check("stop key: run is active", server.computeOnServer(s -> RunState.of(s).active() ? null : "run did not start"));
		ctx.runOnClient(StopKeybind::stopRun);
		ctx.waitTicks(20);
		check("stop key ends the run", server.computeOnServer(s -> {
			if (RunState.of(s).active()) return "run is still active";
			if (player(s).gameMode() != GameType.CREATIVE) return "player is " + player(s).gameMode();
			return null;
		}));
	}

	/** The config screen opens, closes through its save button and writes the config file. */
	private void configScreenOpensAndSaves(ClientGameTestContext ctx) {
		ctx.setScreen(() -> ConfigScreenBuilder.build(null));
		ctx.waitTicks(5);
		check("config screen opens", ctx.computeOnClient(mc -> mc.screen != null ? null : "config screen did not open"));
		ctx.takeScreenshot("mappregen-config-screen");
		if (!ctx.tryClickScreenButton("Save & Quit") && !ctx.tryClickScreenButton("Save & Done")) {
			ctx.runOnClient(mc -> mc.setScreen(null));
		}
		ctx.waitTicks(2);
		check("config screen closes", ctx.computeOnClient(mc -> mc.screen == null ? null : "config screen did not close"));

		// Round trip through the save path the screen's save button uses.
		int before = MapPregen.config().maxBlocksPerTick;
		MapPregen.config().maxBlocksPerTick = 23;
		MapPregen.saveConfig();
		int stored = ConfigIO.load(MapPregen.configFile()).maxBlocksPerTick;
		MapPregen.config().maxBlocksPerTick = before;
		MapPregen.saveConfig();
		check("config save and load round trip", stored == 23 ? null : "stored maxBlocksPerTick is " + stored);
	}

	/** Changes the render distance and tells the server, as the options screen does. */
	private static void setRenderDistance(ClientGameTestContext ctx, int chunks) {
		ctx.runOnClient(mc -> {
			mc.options.renderDistance().set(chunks);
			mc.options.broadcastOptions();
		});
	}

	/** Runs a command as the player and returns its result; 0 when it fails. */
	private static int exec(TestServerContext server, String command) {
		return server.computeOnServer(s -> {
			try {
				return s.getCommands().getDispatcher().execute(command, player(s).createCommandSourceStack());
			} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
				LOG.info("command '{}' failed: {}", command, e.getMessage());
				return 0;
			}
		});
	}

	/** Puts the player on a stone block at 100.5 120 100.5, so "put back exactly" is not blurred by falling. */
	private static void standAtStart(ClientGameTestContext ctx, TestServerContext server) {
		server.runCommand("tp @a 100.5 120 100.5 45 10");
		ctx.waitTicks(20);
		server.runCommand("setblock 100 119 100 minecraft:stone");
		server.runCommand("tp @a 100.5 120 100.5 45 10");
		ctx.waitTicks(10);
		check("test setup: standing at the start point", server.computeOnServer(s ->
				Math.abs(player(s).getY() - 120) < 0.01 ? null : "player is at " + player(s).position()));
	}

	private static ProgressData progress(MinecraftServer server) {
		return ProgressData.get(server.overworld());
	}

	private static ServerPlayer player(MinecraftServer server) {
		return server.getPlayerList().getPlayers().get(0);
	}

	private static void waitForServer(ClientGameTestContext ctx, TestServerContext server, int maxTicks, Predicate<MinecraftServer> done) {
		for (int waited = 0; waited < maxTicks; waited += 10) {
			if (server.computeOnServer(done::test)) {
				return;
			}
			ctx.waitTicks(10);
		}
		throw new AssertionError("condition not reached within " + maxTicks + " ticks");
	}

	private static void check(String name, String error) {
		if (error != null) {
			throw new AssertionError(name + ": " + error);
		}
		LOG.info("PASS: {}", name);
	}
}
