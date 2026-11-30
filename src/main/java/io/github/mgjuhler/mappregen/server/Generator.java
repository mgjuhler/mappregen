package io.github.mgjuhler.mappregen.server;

import io.github.mgjuhler.mappregen.MapPregen;
import io.github.mgjuhler.mappregen.core.ChunkXZ;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;

/**
 * Generates the bands' chunks in the background, band by band from the inside
 * out. Chunks that are already complete on disk are skipped without being
 * loaded. New chunks are loaded through a temporary ticket, so the worker
 * threads generate several at once and the server thread never waits for them.
 */
public final class Generator {
	/** Loads the chunk fully, is never written to disk, and stays until we remove it. */
	private static final TicketType TICKET = new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING);
	/** Disk lookups kept ahead of the generator. */
	private static final int MAX_PENDING_READS = 64;
	/** Existing chunks skipped per tick at most, so an already generated world is walked quickly but in steps. */
	private static final int MAX_SKIPS_PER_TICK = 256;
	private static final int ETA_SAMPLE_TICKS = 20;

	private record PendingRead(int index, ChunkXZ chunk, CompletableFuture<Optional<CompoundTag>> onDisk) {
	}

	private record Loading(ChunkPos pos, CompletableFuture<?> loaded) {
	}

	private final ServerLevel level;
	private final RunState run;
	private final int lookaheadBands;

	private List<ChunkXZ> bandChunks;
	private int loadedBand = -1;
	/** Next index of the band's chunk list to look up on disk. */
	private int readIndex;
	private final ArrayDeque<PendingRead> pendingReads = new ArrayDeque<>();
	/** Chunks being generated right now, by their index in the band. */
	private final TreeMap<Integer, Loading> loading = new TreeMap<>();

	private long sampleChunks;
	private long sampleStartNanos = System.nanoTime();
	private int sampleTicks;

	public Generator(ServerLevel level, RunState run, int lookaheadBands) {
		this.level = level;
		this.run = run;
		this.lookaheadBands = Math.max(1, lookaheadBands);
	}

	/** @return true when a chunk tag read from disk is a completely generated chunk */
	public static boolean isFullOnDisk(Optional<CompoundTag> tag) {
		if (tag.isEmpty()) {
			return false;
		}
		try {
			return SerializableChunkData.getChunkStatusFromTag(tag.get()) == ChunkStatus.FULL;
		} catch (RuntimeException e) {
			return false;
		}
	}

	public int chunksInFlight() {
		return loading.size();
	}

	/**
	 * One server tick of generating.
	 *
	 * @return true when every band of the run is generated
	 */
	public boolean tick(double lastTickMs) {
		ProgressData data = ProgressData.get(level);
		int budget = run.throttle.budget(lastTickMs);
		int generated = collectFinished();
		run.newChunks += generated;
		int finished = generated;

		if (data.generatedBands >= run.bandCount) {
			return loading.isEmpty();
		}
		// With a flying player, stay only a few bands ahead of it.
		boolean mayStartMore = run.mode != Mode.BOTH || data.generatedBands - data.sweptBands < lookaheadBands;
		if (mayStartMore) {
			ensureBand(data.generatedBands);
			refillReads();
			finished += dispatch(budget);
			completeBandIfDone(data);
		}

		// Persist the oldest chunk not yet finished, so a restart repeats nothing but re-checks everything open.
		int lowWater = loading.isEmpty()
				? (pendingReads.isEmpty() ? readIndex : pendingReads.peekFirst().index())
				: loading.firstKey();
		if (loadedBand == data.generatedBands && data.generatedIndexInBand != lowWater) {
			data.generatedIndexInBand = lowWater;
			data.setDirty();
		}

		run.generatedChunks += finished;
		if (run.mode == Mode.GENERATE) {
			run.chunksDone += finished;
			sample(finished);
		}
		return data.generatedBands >= run.bandCount && loading.isEmpty();
	}

	private void ensureBand(int band) {
		if (loadedBand == band) {
			return;
		}
		bandChunks = run.planner.chunksInBand(band);
		loadedBand = band;
		ProgressData data = ProgressData.get(level);
		readIndex = Math.min(Math.max(0, data.generatedIndexInBand), bandChunks.size());
		pendingReads.clear();
	}

	private void refillReads() {
		while (pendingReads.size() < MAX_PENDING_READS && readIndex < bandChunks.size()) {
			ChunkXZ chunk = bandChunks.get(readIndex);
			pendingReads.addLast(new PendingRead(readIndex, chunk,
					level.getChunkSource().chunkMap.read(new ChunkPos(chunk.x(), chunk.z()))));
			readIndex++;
		}
	}

	/** Walks the looked-up chunks in order: skips complete ones, starts generating the others within the budget. */
	private int dispatch(int budget) {
		int started = 0;
		int skipped = 0;
		int maxInFlight = Math.min(256, Math.max(16, run.throttle.configured() * 20));
		while (!pendingReads.isEmpty() && skipped < MAX_SKIPS_PER_TICK) {
			PendingRead next = pendingReads.peekFirst();
			if (!next.onDisk().isDone()) {
				break;
			}
			Optional<CompoundTag> tag;
			try {
				tag = next.onDisk().join();
			} catch (RuntimeException e) {
				MapPregen.LOG.warn("Could not read chunk {},{} from disk; generating it", next.chunk().x(), next.chunk().z());
				tag = Optional.empty();
			}
			if (isFullOnDisk(tag)) {
				pendingReads.removeFirst();
				skipped++;
				continue;
			}
			if (started >= budget || loading.size() >= maxInFlight) {
				break;
			}
			pendingReads.removeFirst();
			ChunkPos pos = new ChunkPos(next.chunk().x(), next.chunk().z());
			loading.put(next.index(), new Loading(pos, level.getChunkSource().addTicketAndLoadWithRadius(TICKET, pos, 0)));
			started++;
		}
		return skipped;
	}

	/** Releases the tickets of chunks that finished generating. */
	private int collectFinished() {
		int finished = 0;
		Iterator<Map.Entry<Integer, Loading>> it = loading.entrySet().iterator();
		while (it.hasNext()) {
			Loading l = it.next().getValue();
			if (l.loaded().isDone()) {
				level.getChunkSource().removeTicketWithRadius(TICKET, l.pos(), 0);
				it.remove();
				finished++;
			}
		}
		return finished;
	}

	private void completeBandIfDone(ProgressData data) {
		if (readIndex >= bandChunks.size() && pendingReads.isEmpty() && loading.isEmpty()) {
			data.generatedBands++;
			data.generatedIndexInBand = 0;
			data.setDirty();
			loadedBand = -1;
		}
	}

	private void sample(int finished) {
		sampleChunks += finished;
		if (++sampleTicks >= ETA_SAMPLE_TICKS) {
			long now = System.nanoTime();
			run.eta.record((int) Math.min(sampleChunks, Integer.MAX_VALUE), now - sampleStartNanos);
			sampleChunks = 0;
			sampleTicks = 0;
			sampleStartNanos = now;
		}
	}

	/** Stops generating: lets go of every chunk in flight. Chunks already written stay. */
	public void close() {
		for (Loading l : loading.values()) {
			level.getChunkSource().removeTicketWithRadius(TICKET, l.pos(), 0);
		}
		loading.clear();
		pendingReads.clear();
	}
}
