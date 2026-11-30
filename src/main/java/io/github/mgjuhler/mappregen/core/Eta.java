package io.github.mgjuhler.mappregen.core;

/** Remaining-time estimate from a moving average of the most recent work samples. */
public final class Eta {
	private static final int MIN_SAMPLES = 5;

	private final int[] chunks;
	private final long[] nanos;
	private int next;
	private int size;

	public Eta(int window) {
		int w = Math.max(MIN_SAMPLES, window);
		this.chunks = new int[w];
		this.nanos = new long[w];
	}

	/** One sample: {@code chunkCount} chunks were finished in {@code elapsedNanos}. */
	public void record(int chunkCount, long elapsedNanos) {
		if (chunkCount <= 0 || elapsedNanos < 0) {
			return;
		}
		chunks[next] = chunkCount;
		nanos[next] = elapsedNanos;
		next = (next + 1) % chunks.length;
		size = Math.min(size + 1, chunks.length);
	}

	public boolean hasEstimate() {
		return size >= MIN_SAMPLES;
	}

	public long estimateSeconds(long chunksRemaining) {
		if (!hasEstimate() || chunksRemaining <= 0) {
			return 0;
		}
		long totalChunks = 0;
		long totalNanos = 0;
		for (int i = 0; i < size; i++) {
			totalChunks += chunks[i];
			totalNanos += nanos[i];
		}
		double secondsPerChunk = totalNanos / 1e9 / totalChunks;
		return Math.round(secondsPerChunk * chunksRemaining);
	}
}
