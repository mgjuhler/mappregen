package io.github.mgjuhler.mappregen.client;

import io.github.mgjuhler.mappregen.net.SweepStatePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class MapPregenClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(SweepStatePayload.TYPE, (payload, context) -> {
			if (payload.sweeping()) {
				ChunkArrivalWatcher.start(payload.waitRadius());
			} else {
				ChunkArrivalWatcher.stop();
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(ChunkArrivalWatcher::tick);
		StopKeybind.register();
		ClientTickEvents.END_CLIENT_TICK.register(StopKeybind::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ChunkArrivalWatcher.stop());
	}
}
