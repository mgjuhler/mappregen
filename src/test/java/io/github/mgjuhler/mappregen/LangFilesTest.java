package io.github.mgjuhler.mappregen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class LangFilesTest {
	private static Map<String, String> load(String name) throws Exception {
		Path file = Path.of("src/main/resources/assets/mappregen/lang", name);
		return new Gson().fromJson(Files.readString(file), new TypeToken<Map<String, String>>() { }.getType());
	}

	@Test
	void danishAndEnglishHaveTheSameKeys() throws Exception {
		assertEquals(new TreeSet<>(load("en_us.json").keySet()), new TreeSet<>(load("da_dk.json").keySet()));
	}

	@Test
	void resetHintNamesTheDimensionInTheCommandToType() throws Exception {
		// "/pregen reset confirm" without a dimension resets the dimension you stand in.
		// The hint must spell out the dimension that was asked for.
		for (String file : new String[] {"en_us.json", "da_dk.json"}) {
			String hint = load(file).get("mappregen.msg.reset_confirm");
			assertTrue(hint.contains("/pregen reset confirm %1$s"), file + ": " + hint);
		}
	}

	@Test
	void placeholdersMatchBetweenLanguages() throws Exception {
		Map<String, String> en = load("en_us.json");
		Map<String, String> da = load("da_dk.json");
		for (String key : en.keySet()) {
			assertEquals(count(en.get(key)), count(da.get(key)), "placeholders differ for " + key);
		}
	}

	private static int count(String text) {
		int n = 0;
		for (int i = text.indexOf('%'); i >= 0; i = text.indexOf('%', i + 2)) {
			if (i + 1 < text.length() && text.charAt(i + 1) != '%') {
				n++;
			}
		}
		return n;
	}
}
