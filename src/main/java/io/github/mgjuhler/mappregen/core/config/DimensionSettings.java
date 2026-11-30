package io.github.mgjuhler.mappregen.core.config;

/** Area settings for one dimension. Mutable so Gson keeps defaults for missing fields. */
public final class DimensionSettings {
	/** Distance from the centre in each axis, in blocks. */
	public int radiusBlocks = 5000;
	public int centerX = 0;
	public int centerZ = 0;
	/** Height the player is flown at; cosmetic in spectator mode. */
	public int flyY = 200;

	public DimensionSettings() {
	}

	public DimensionSettings(int radiusBlocks, int centerX, int centerZ, int flyY) {
		this.radiusBlocks = radiusBlocks;
		this.centerX = centerX;
		this.centerZ = centerZ;
		this.flyY = flyY;
	}

	void clamp() {
		radiusBlocks = MapPregenConfig.clamp(radiusBlocks, 0, 1_000_000);
		centerX = MapPregenConfig.clamp(centerX, -29_000_000, 29_000_000);
		centerZ = MapPregenConfig.clamp(centerZ, -29_000_000, 29_000_000);
		flyY = MapPregenConfig.clamp(flyY, -64, 512);
	}
}
