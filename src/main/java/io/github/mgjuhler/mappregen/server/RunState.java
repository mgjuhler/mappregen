package io.github.mgjuhler.mappregen.server;

import io.github.mgjuhler.mappregen.core.BandPlanner;
import io.github.mgjuhler.mappregen.core.Eta;
import io.github.mgjuhler.mappregen.core.Throttle;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

/** The run in progress on one server, kept in memory. At most one run per server. */
public final class RunState {
	private static final Map<MinecraftServer, RunState> STATES = new ConcurrentHashMap<>();

	/** Dimension of the run; null = no run. */
	public ResourceKey<Level> dimension;
	public Mode mode;
	public BandPlanner planner;
	public int bandCount;
	public int radiusBlocks;
	public Throttle throttle;
	public Eta eta;
	/** Who started the run; gets the boss bar and the messages. */
	public UUID starterId;
	public int maxBlocksPerTick;
	public SweepController sweep;
	public Generator generator;
	public PregenHud hud;
	/** Chunks the generator has finished or found complete in this run. */
	public long generatedChunks;
	/** Chunks really generated in this run (not found on disk). */
	public long newChunks;
	public long startNanos;
	/** Chunks finished in this run, for the progress display and the last-run summary. */
	public long chunksDone;

	public static RunState of(MinecraftServer server) {
		return STATES.computeIfAbsent(server, s -> new RunState());
	}

	public static void remove(MinecraftServer server) {
		STATES.remove(server);
	}

	public boolean active() {
		return dimension != null;
	}

	public void clear() {
		dimension = null;
		mode = null;
		planner = null;
		bandCount = 0;
		radiusBlocks = 0;
		throttle = null;
		eta = null;
		starterId = null;
		sweep = null;
		generator = null;
		hud = null;
		generatedChunks = 0;
		newChunks = 0;
	}
}
