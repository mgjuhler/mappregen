package io.github.mgjuhler.mappregen.client;

import io.github.mgjuhler.mappregen.net.ChunkReadyPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * While a sweep runs, tells the server every tick whether all chunks within
 * the wait radius of the player have reached this client. Only the client
 * knows that, and it is what makes the map fill in without holes.
 */
public final class ChunkArrivalWatcher {
	private static boolean active;
	private static int waitRadius;
	private static boolean suppressed;

	private ChunkArrivalWatcher() {
	}

	public static void start(int radius) {
		active = true;
		waitRadius = radius;
	}

	public static void stop() {
		active = false;
	}

	/** Test hook: act like a client without the mod by staying silent. */
	public static void suppress(boolean value) {
		suppressed = value;
	}

	public static void tick(Minecraft mc) {
		if (!active || suppressed || mc.player == null || mc.level == null) {
			return;
		}
		if (!ClientPlayNetworking.canSend(ChunkReadyPayload.TYPE)) {
			return;
		}
		int cx = (int) Math.floor(mc.player.getX()) >> 4;
		int cz = (int) Math.floor(mc.player.getZ()) >> 4;
		ClientPlayNetworking.send(new ChunkReadyPayload(cx, cz, allPresent(mc.level.getChunkSource(), cx, cz)));
	}

	private static boolean allPresent(ClientChunkCache chunks, int cx, int cz) {
		for (int dx = -waitRadius; dx <= waitRadius; dx++) {
			for (int dz = -waitRadius; dz <= waitRadius; dz++) {
				if (chunks.getChunk(cx + dx, cz + dz, ChunkStatus.FULL, false) == null) {
					return false;
				}
			}
		}
		return true;
	}
}
