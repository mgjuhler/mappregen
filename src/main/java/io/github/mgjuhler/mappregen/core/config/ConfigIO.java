package io.github.mgjuhler.mappregen.core.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConfigIO {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
	private static final Logger LOG = LoggerFactory.getLogger("mappregen");

	private ConfigIO() {
	}

	/**
	 * Reads the config. A missing file is created with defaults. A file that
	 * cannot be parsed is left untouched, so a typo never costs the user
	 * their settings; defaults are used for this session.
	 */
	public static MapPregenConfig load(Path file) {
		if (!Files.exists(file)) {
			MapPregenConfig cfg = new MapPregenConfig();
			save(file, cfg);
			return cfg;
		}
		try {
			MapPregenConfig cfg = GSON.fromJson(Files.readString(file), MapPregenConfig.class);
			if (cfg != null) {
				boolean migrated = cfg.migrate();
				cfg.clamp();
				if (migrated) {
					save(file, cfg);
				}
				return cfg;
			}
			LOG.warn("Config {} is empty, using defaults", file);
		} catch (Exception e) {
			LOG.warn("Could not read config {}, using defaults: {}", file, e.toString());
		}
		return new MapPregenConfig();
	}

	public static void save(Path file, MapPregenConfig cfg) {
		try {
			if (file.getParent() != null) {
				Files.createDirectories(file.getParent());
			}
			cfg.configVersion = MapPregenConfig.CURRENT_VERSION;
			Files.writeString(file, GSON.toJson(cfg.clamp()));
		} catch (IOException e) {
			LOG.warn("Could not save config to {}", file, e);
		}
	}
}
