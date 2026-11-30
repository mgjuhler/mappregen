package io.github.mgjuhler.mappregen;

import io.github.mgjuhler.mappregen.core.config.ConfigIO;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import java.nio.file.Path;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MapPregen implements ModInitializer {
	public static final String MOD_ID = "mappregen";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	private static volatile MapPregenConfig config = new MapPregenConfig();

	/** The one config instance shared by the server side and the client's config screen. */
	public static MapPregenConfig config() {
		return config;
	}

	public static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("mappregen.json");
	}

	public static void reloadConfig() {
		config = ConfigIO.load(configFile());
	}

	public static void saveConfig() {
		ConfigIO.save(configFile(), config);
	}

	@Override
	public void onInitialize() {
		reloadConfig();
		LOG.info("MapPregen loaded");
	}
}
