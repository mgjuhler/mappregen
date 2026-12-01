package io.github.mgjuhler.mappregen.core;

/**
 * Decides how many chunks the generator may request this tick. Halves the
 * budget whenever the server tick runs longer than the target, and creeps
 * back up one chunk for every {@value #RECOVERY_TICKS} ticks within target.
 */
public final class Throttle {
	static final int RECOVERY_TICKS = 20;
	private static final int IN_FLIGHT_PER_BUDGET = 2;
	private static final int MAX_IN_FLIGHT = 128;

	private final int configured;
	private final double targetTickMs;
	private int current;
	private int goodTicks;

	/** @param targetTickMs zero or negative switches the automatic brake off */
	public Throttle(int configuredChunksPerTick, double targetTickMs) {
		this.configured = Math.max(1, configuredChunksPerTick);
		this.targetTickMs = targetTickMs;
		this.current = this.configured;
	}

	/** Call once per server tick with the latest tick duration. */
	public int budget(double lastTickMs) {
		if (targetTickMs <= 0) {
			return configured;
		}
		if (lastTickMs > targetTickMs) {
			current = Math.max(1, current / 2);
			goodTicks = 0;
		} else if (current < configured && ++goodTicks >= RECOVERY_TICKS) {
			current++;
			goodTicks = 0;
		}
		return current;
	}

	public int current() {
		return current;
	}

	/**
	 * How many chunks may be generating at the same time. This, not the start
	 * rate, is what loads the processor: generation runs on the worker threads
	 * and barely shows in the server tick time, so it is kept close to the
	 * budget and shrinks with the brake.
	 */
	public int maxInFlight() {
		return Math.min(MAX_IN_FLIGHT, current * IN_FLIGHT_PER_BUDGET);
	}

	public int configured() {
		return configured;
	}
}
