package io.github.mgjuhler.mappregen;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MapPregen implements ModInitializer {
	public static final String MOD_ID = "mappregen";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOG.info("MapPregen loaded");
	}
}
