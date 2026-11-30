package io.github.mgjuhler.mappregen.core;

/**
 * Decides, once per server tick, whether the flying player may take its next
 * step: wait for the client to have the surrounding chunks, move on anyway
 * after a timeout, or give up when the client never reports at all.
 */
public final class SweepStepper {
	public enum Action { WAIT, ADVANCE, ABORT }

	private final int minDwellTicks;
	private final int timeoutTicks;
	private final int maxConsecutiveTimeouts;
	private int ticksSinceMove;
	private int consecutiveTimeouts;
	private boolean lastAdvanceWasTimeout;

	public SweepStepper(int minDwellTicks, int timeoutTicks, int maxConsecutiveTimeouts) {
		this.minDwellTicks = Math.max(0, minDwellTicks);
		this.timeoutTicks = Math.max(1, Math.max(timeoutTicks, this.minDwellTicks));
		this.maxConsecutiveTimeouts = Math.max(1, maxConsecutiveTimeouts);
	}

	/** @param clientReady the client reports every chunk around the player's current position as received */
	public Action tick(boolean clientReady) {
		ticksSinceMove++;
		if (clientReady) {
			if (ticksSinceMove < minDwellTicks) {
				return Action.WAIT;
			}
			ticksSinceMove = 0;
			consecutiveTimeouts = 0;
			lastAdvanceWasTimeout = false;
			return Action.ADVANCE;
		}
		if (ticksSinceMove < timeoutTicks) {
			return Action.WAIT;
		}
		consecutiveTimeouts++;
		if (consecutiveTimeouts >= maxConsecutiveTimeouts) {
			return Action.ABORT;
		}
		ticksSinceMove = 0;
		lastAdvanceWasTimeout = true;
		return Action.ADVANCE;
	}

	public boolean lastAdvanceWasTimeout() {
		return lastAdvanceWasTimeout;
	}

	public int consecutiveTimeouts() {
		return consecutiveTimeouts;
	}
}
