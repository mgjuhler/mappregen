package io.github.mgjuhler.mappregen.gametest;

import io.github.mgjuhler.mappregen.MapPregen;
import io.github.mgjuhler.mappregen.client.ChunkArrivalWatcher;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import io.github.mgjuhler.mappregen.server.Generator;
import io.github.mgjuhler.mappregen.server.ProgressData;
import java.util.Optional;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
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

			LOG.info("All MapPregen client gametests passed");
		}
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
		// w=2 -> band width 5; radius 100 blocks = 7 chunks -> bands 0 and 1
		server.runCommand("execute as @a at @s run pregen sweep 100");
		ctx.waitTicks(10);
		check("sweep start", server.computeOnServer(s -> {
			ServerPlayer p = player(s);
			if (p.gameMode() != GameType.SPECTATOR) return "player is " + p.gameMode() + ", expected SPECTATOR during the sweep";
			if (!"sweep".equals(progress(s).mode)) return "stored mode is '" + progress(s).mode + "', expected 'sweep'";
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
		ctx.waitTicks(60);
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
