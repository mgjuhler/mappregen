package io.github.mgjuhler.mappregen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.mgjuhler.mappregen.core.SweepStepper.Action;
import org.junit.jupiter.api.Test;

class SweepStepperTest {
	@Test
	void waitsUntilClientReady() {
		SweepStepper s = new SweepStepper(0, 200, 20);
		for (int i = 0; i < 10; i++) {
			assertEquals(Action.WAIT, s.tick(false));
		}
		assertEquals(Action.ADVANCE, s.tick(true));
		assertFalse(s.lastAdvanceWasTimeout());
	}

	@Test
	void respectsMinDwell() {
		SweepStepper s = new SweepStepper(5, 200, 20);
		for (int round = 0; round < 2; round++) {
			for (int i = 0; i < 4; i++) {
				assertEquals(Action.WAIT, s.tick(true), "round " + round + " tick " + (i + 1));
			}
			assertEquals(Action.ADVANCE, s.tick(true));
		}
	}

	@Test
	void timesOutAndAdvancesAnyway() {
		SweepStepper s = new SweepStepper(0, 3, 20);
		assertEquals(Action.WAIT, s.tick(false));
		assertEquals(Action.WAIT, s.tick(false));
		assertEquals(Action.ADVANCE, s.tick(false));
		assertTrue(s.lastAdvanceWasTimeout());
		assertEquals(1, s.consecutiveTimeouts());
	}

	@Test
	void readyStepResetsTimeoutStreak() {
		SweepStepper s = new SweepStepper(0, 1, 20);
		assertEquals(Action.ADVANCE, s.tick(false));
		assertEquals(Action.ADVANCE, s.tick(false));
		assertEquals(2, s.consecutiveTimeouts());
		assertEquals(Action.ADVANCE, s.tick(true));
		assertEquals(0, s.consecutiveTimeouts());
		assertFalse(s.lastAdvanceWasTimeout());
	}

	@Test
	void abortsAfterMaxConsecutiveTimeouts() {
		SweepStepper s = new SweepStepper(0, 1, 3);
		assertEquals(Action.ADVANCE, s.tick(false));
		assertEquals(Action.ADVANCE, s.tick(false));
		assertEquals(Action.ABORT, s.tick(false));
	}

	@Test
	void timeoutIsNeverShorterThanDwell() {
		// A dwell longer than the timeout must still be honoured when the client is ready.
		SweepStepper s = new SweepStepper(10, 3, 20);
		for (int i = 0; i < 9; i++) {
			assertEquals(Action.WAIT, s.tick(true), "tick " + (i + 1));
		}
		assertEquals(Action.ADVANCE, s.tick(true));
		assertFalse(s.lastAdvanceWasTimeout());
	}
}
