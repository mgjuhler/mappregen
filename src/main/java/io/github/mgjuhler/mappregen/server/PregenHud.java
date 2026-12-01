package io.github.mgjuhler.mappregen.server;

import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

/** The progress bar at the top of the screen while a run is active. */
public final class PregenHud {
	private static final int UPDATE_EVERY_TICKS = 20;

	private final ServerBossEvent event;
	private int ticks = UPDATE_EVERY_TICKS;

	public PregenHud(ServerPlayer player) {
		event = new ServerBossEvent(UUID.randomUUID(), Component.literal("MapPregen"),
				BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.PROGRESS);
		event.setProgress(0f);
		event.addPlayer(player);
	}

	public ServerBossEvent event() {
		return event;
	}

	/** Call every server tick; refreshes the text and the bar about once a second. */
	public void tick(RunState run, ProgressData data) {
		if (++ticks < UPDATE_EVERY_TICKS) {
			return;
		}
		ticks = 0;
		long total = run.planner.totalChunks(run.bandCount);
		long done = Runs.chunksDone(run, data);
		event.setProgress(total <= 0 ? 1f : Math.max(0f, Math.min(1f, (float) done / total)));

		boolean flying = run.mode != Mode.GENERATE;
		int band = Math.min((flying ? data.sweptBands : data.generatedBands) + 1, run.bandCount);
		MutableComponent title = Messages.tr("mappregen.hud.title", dimensionName(run), band, run.bandCount,
				Runs.percentDone(run, data));
		if (run.sweep != null && run.sweep.waitingForGenerator()) {
			title.append(Messages.tr("mappregen.hud.waiting"));
		} else if (run.sweep != null && run.sweep.braking()) {
			title.append(Messages.tr("mappregen.hud.braking"));
		} else if (run.eta.hasEstimate()) {
			title.append(Messages.tr("mappregen.hud.eta", Messages.duration(run.eta.estimateSeconds(Runs.chunksRemaining(run, data)))));
		}
		event.setName(title);
	}

	private static Component dimensionName(RunState run) {
		String id = run.dimension.identifier().toString();
		return switch (id) {
			case "minecraft:overworld" -> Messages.tr("mappregen.dim.overworld");
			case "minecraft:the_nether" -> Messages.tr("mappregen.dim.nether");
			case "minecraft:the_end" -> Messages.tr("mappregen.dim.end");
			default -> Component.literal(id);
		};
	}

	public void remove() {
		event.removeAllPlayers();
	}
}
