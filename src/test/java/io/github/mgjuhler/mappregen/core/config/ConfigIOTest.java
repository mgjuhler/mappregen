package io.github.mgjuhler.mappregen.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigIOTest {
	@TempDir
	Path dir;

	@Test
	void defaultsWhenMissingAndFileIsWritten() {
		Path f = dir.resolve("mappregen.json");
		MapPregenConfig cfg = ConfigIO.load(f);
		assertEquals(5000, cfg.overworld.radiusBlocks);
		assertEquals(0, cfg.overworld.centerX);
		assertEquals(0, cfg.overworld.centerZ);
		assertEquals(200, cfg.overworld.flyY);
		assertEquals(1000, cfg.nether.radiusBlocks);
		assertEquals(100, cfg.nether.flyY);
		assertEquals(5000, cfg.end.radiusBlocks);
		assertEquals(100, cfg.end.flyY);
		assertEquals(4, cfg.chunksPerTick);
		assertEquals(40, cfg.throttleTargetMs);
		assertEquals(8, cfg.maxBlocksPerTick);
		assertEquals(0, cfg.waitRadius);
		assertEquals(10, cfg.waitTimeoutSeconds);
		assertEquals(0, cfg.minDwellTicks);
		assertEquals(2, cfg.lookaheadBands);
		assertTrue(cfg.showBossBar);
		assertFalse(cfg.chatPerBand);
		assertTrue(Files.exists(f));
	}

	@Test
	void roundTrip() {
		Path f = dir.resolve("mappregen.json");
		MapPregenConfig cfg = new MapPregenConfig();
		cfg.nether.radiusBlocks = 2500;
		cfg.nether.centerX = -300;
		cfg.chunksPerTick = 12;
		cfg.waitRadius = 6;
		cfg.showBossBar = false;
		ConfigIO.save(f, cfg);
		MapPregenConfig loaded = ConfigIO.load(f);
		assertEquals(2500, loaded.nether.radiusBlocks);
		assertEquals(-300, loaded.nether.centerX);
		assertEquals(12, loaded.chunksPerTick);
		assertEquals(6, loaded.waitRadius);
		assertFalse(loaded.showBossBar);
	}

	@Test
	void unknownAndMissingFieldsTolerated() throws Exception {
		Path f = dir.resolve("mappregen.json");
		Files.writeString(f, "{\"chunksPerTick\": 9, \"somethingElse\": true}");
		MapPregenConfig cfg = ConfigIO.load(f);
		assertEquals(9, cfg.chunksPerTick);
		assertEquals(8, cfg.maxBlocksPerTick);
		assertEquals(1000, cfg.nether.radiusBlocks);
	}

	@Test
	void clampsOutOfRange() throws Exception {
		Path f = dir.resolve("mappregen.json");
		Files.writeString(f, "{\"chunksPerTick\": 999, \"waitRadius\": -3, \"maxBlocksPerTick\": 0,"
				+ " \"waitTimeoutSeconds\": 0, \"lookaheadBands\": 0, \"minDwellTicks\": -1,"
				+ " \"throttleTargetMs\": -5, \"nether\": null, \"overworld\": {\"radiusBlocks\": -10}}");
		MapPregenConfig cfg = ConfigIO.load(f);
		assertEquals(64, cfg.chunksPerTick);
		assertEquals(0, cfg.waitRadius);
		assertEquals(1, cfg.maxBlocksPerTick);
		assertEquals(1, cfg.waitTimeoutSeconds);
		assertEquals(1, cfg.lookaheadBands);
		assertEquals(0, cfg.minDwellTicks);
		assertEquals(0, cfg.throttleTargetMs);
		assertEquals(1000, cfg.nether.radiusBlocks, "null dimension falls back to its defaults");
		assertEquals(0, cfg.overworld.radiusBlocks);
	}

	@Test
	void corruptFileGivesDefaultsAndIsNotOverwritten() throws Exception {
		Path f = dir.resolve("mappregen.json");
		Files.writeString(f, "{ not json !!");
		MapPregenConfig cfg = ConfigIO.load(f);
		assertEquals(4, cfg.chunksPerTick);
		assertEquals("{ not json !!", Files.readString(f));
	}

	@Test
	void forDimensionPicksTheRightSettings() {
		MapPregenConfig cfg = new MapPregenConfig();
		assertSame(cfg.overworld, cfg.forDimension("minecraft:overworld"));
		assertSame(cfg.nether, cfg.forDimension("minecraft:the_nether"));
		assertSame(cfg.end, cfg.forDimension("minecraft:the_end"));
		assertSame(cfg.overworld, cfg.forDimension("somemod:moon"));
		assertSame(cfg.overworld, cfg.forDimension(null));
	}
}
