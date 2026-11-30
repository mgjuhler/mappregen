package io.github.mgjuhler.mappregen.core.config;

/** User settings, stored as config/mappregen.json. */
public final class MapPregenConfig {
	public static final String OVERWORLD = "minecraft:overworld";
	public static final String NETHER = "minecraft:the_nether";
	public static final String END = "minecraft:the_end";

	public DimensionSettings overworld = new DimensionSettings(5000, 0, 0, 200);
	public DimensionSettings nether = new DimensionSettings(1000, 0, 0, 100);
	public DimensionSettings end = new DimensionSettings(5000, 0, 0, 100);

	/** Chunks the generator may request per server tick. */
	public int chunksPerTick = 4;
	/** The generator slows down while server ticks take longer than this; 0 switches the brake off. */
	public int throttleTargetMs = 40;
	/** How far the flying player moves per tick at most. */
	public int maxBlocksPerTick = 8;
	/** Chunks around the player that must have arrived before moving on; 0 = automatic, as wide as the view distance allows. */
	public int waitRadius = 0;
	/** Move on anyway after this long without all chunks arriving. */
	public int waitTimeoutSeconds = 10;
	/** Minimum ticks to stay at each step, for map mods that need time per chunk. */
	public int minDwellTicks = 0;
	/** How many bands the generator may be ahead of the flying player. */
	public int lookaheadBands = 2;
	public boolean showBossBar = true;
	public boolean chatPerBand = false;

	/** Forces every value into its allowed range. */
	public MapPregenConfig clamp() {
		if (overworld == null) {
			overworld = new DimensionSettings(5000, 0, 0, 200);
		}
		if (nether == null) {
			nether = new DimensionSettings(1000, 0, 0, 100);
		}
		if (end == null) {
			end = new DimensionSettings(5000, 0, 0, 100);
		}
		overworld.clamp();
		nether.clamp();
		end.clamp();
		chunksPerTick = clamp(chunksPerTick, 1, 64);
		throttleTargetMs = clamp(throttleTargetMs, 0, 200);
		maxBlocksPerTick = clamp(maxBlocksPerTick, 1, 64);
		waitRadius = clamp(waitRadius, 0, 32);
		waitTimeoutSeconds = clamp(waitTimeoutSeconds, 1, 120);
		minDwellTicks = clamp(minDwellTicks, 0, 100);
		lookaheadBands = clamp(lookaheadBands, 1, 10);
		return this;
	}

	/** Settings for a dimension id such as "minecraft:the_nether"; unknown dimensions use the overworld's. */
	public DimensionSettings forDimension(String dimensionId) {
		if (NETHER.equals(dimensionId)) {
			return nether;
		}
		if (END.equals(dimensionId)) {
			return end;
		}
		return overworld;
	}

	static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
