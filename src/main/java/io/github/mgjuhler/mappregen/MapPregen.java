package io.github.mgjuhler.mappregen;

import io.github.mgjuhler.mappregen.core.config.ConfigIO;
import io.github.mgjuhler.mappregen.core.config.MapPregenConfig;
import io.github.mgjuhler.mappregen.net.ChunkReadyPayload;
import io.github.mgjuhler.mappregen.net.SweepStatePayload;
import io.github.mgjuhler.mappregen.server.PregenCommands;
import io.github.mgjuhler.mappregen.server.RunState;
import io.github.mgjuhler.mappregen.server.Runs;
import io.github.mgjuhler.mappregen.server.SweepController;
import java.nio.file.Path;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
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

		PayloadTypeRegistry.serverboundPlay().register(ChunkReadyPayload.TYPE, ChunkReadyPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(SweepStatePayload.TYPE, SweepStatePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ChunkReadyPayload.TYPE, (payload, context) -> {
			RunState run = RunState.of(context.server());
			if (run.sweep != null && run.sweep.playerId().equals(context.player().getUUID())) {
				run.sweep.onClientReport(payload);
			}
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> PregenCommands.register(dispatcher));
		ServerTickEvents.END_SERVER_TICK.register(Runs::tick);

		// Leaving mid-run pauses it and puts the player back before the player data is saved.
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			RunState run = RunState.of(server);
			if (run.active() && run.sweep != null && run.sweep.playerId().equals(handler.player.getUUID())) {
				Runs.pause(server, "mappregen.msg.paused_player_left");
			}
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			SweepController.restoreIfNeeded(handler.player);
			Runs.joinHint(handler.player);
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> Runs.pause(server, "mappregen.msg.paused"));
		ServerLifecycleEvents.SERVER_STOPPED.register(RunState::remove);
		LOG.info("MapPregen loaded");
	}
}
