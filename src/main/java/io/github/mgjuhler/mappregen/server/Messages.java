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
