package io.github.mgjuhler.mappregen.server;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import io.github.mgjuhler.mappregen.MapPregen;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Chat texts sent from the server. Each carries its English text as fallback,
 * so a player without the mod on the client still reads English instead of a key.
 */
public final class Messages {
	private static final Map<String, String> ENGLISH = loadEnglish();

	private Messages() {
	}

	public static MutableComponent tr(String key, Object... args) {
		return Component.translatableWithFallback(key, ENGLISH.getOrDefault(key, key), args);
	}

	/** "about 45 s", "about 25 min" or "about 1 h 40 min". */
	public static MutableComponent duration(long seconds) {
		if (seconds < 60) {
			return tr("mappregen.time.seconds", Math.max(1, seconds));
		}
		long minutes = Math.round(seconds / 60.0);
		if (minutes < 60) {
			return tr("mappregen.time.minutes", minutes);
		}
		return tr("mappregen.time.hours", minutes / 60, minutes % 60);
	}

	private static Map<String, String> loadEnglish() {
		try (InputStream in = MapPregen.class.getResourceAsStream("/assets/mappregen/lang/en_us.json")) {
			if (in != null) {
				return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
						new TypeToken<Map<String, String>>() { }.getType());
			}
		} catch (Exception e) {
			MapPregen.LOG.warn("Could not load English texts", e);
		}
		return Map.of();
	}
}
