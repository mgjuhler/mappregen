package io.github.mgjuhler.mappregen.core;

/**
 * Decides, once per server tick, whether the flying player may take its next
 * step: wait for the client to have the surrounding chunks, move on anyway
 * after a timeout, or give up when the client never reports at all.
 */
public final class SweepStepper {
	public enum Action { WAIT, ADVANCE, ABORT }

	public static final int MAX_HOLD_TICKS = 100;

	private final int minDwellTicks;
	private final int timeoutTicks;
	private final int maxConsecutiveTimeouts;
	private int ticksSinceMove;
	private int consecutiveTimeouts;
	private boolean lastAdvanceWasTimeout;
	private int holdTicks;
	private boolean holding;

	public SweepStepper(int minDwellTicks, int timeoutTicks, int maxConsecutiveTimeouts) {
		this.minDwellTicks = Math.max(0, minDwellTicks);
		this.timeoutTicks = Math.max(1, Math.max(timeoutTicks, this.minDwellTicks));
		this.maxConsecutiveTimeouts = Math.max(1, maxConsecutiveTimeouts);
	}

	/** @param clientReady the client reports every chunk around the player's current position as received */
	public Action tick(boolean clientReady) {
		return tick(clientReady, false);
	}

	/**
	 * @param clientReady the client reports every chunk around the stop as received
	 * @param serverBusy  the server is behind; hold the flight so the load can drop.
	 *                    A hold does not count towards the timeout, and never lasts
	 *                    longer than {@value #MAX_HOLD_TICKS} ticks in a row.
	 */
	public Action tick(boolean clientReady, boolean serverBusy) {
		if (serverBusy && holdTicks < MAX_HOLD_TICKS) {
			holdTicks++;
			holding = true;
			return Action.WAIT;
		}
		holding = false;
		if (!serverBusy) {
			holdTicks = 0;
		}
		Action action = step(clientReady);
		if (action == Action.ADVANCE) {
			holdTicks = 0;
		}
		return action;
	}

	/** True while the last tick was held back because the server was busy. */
	public boolean holding() {
		return holding;
	}

	private Action step(boolean clientReady) {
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
