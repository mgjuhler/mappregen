package io.github.mgjuhler.mappregen.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * A key that stops the run, so there is always a way out of spectator mode
 * without typing. Unbound by default; set it under Controls.
 */
public final class StopKeybind {
	private static KeyMapping key;

	private StopKeybind() {
	}

	public static void register() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("mappregen", "keys"));
		key = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("mappregen.key.stop", InputConstants.UNKNOWN.getValue(), category));
	}

	public static void tick(Minecraft mc) {
		while (key != null && key.consumeClick()) {
			stopRun(mc);
		}
	}

	/** Does what /pregen stop does. */
	public static void stopRun(Minecraft mc) {
		if (mc.player != null) {
			mc.player.connection.sendCommand("pregen stop");
		}
	}
}
