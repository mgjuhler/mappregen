package io.github.mgjuhler.mappregen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ThrottleTest {
	@Test
	void startsAtConfigured() {
		assertEquals(4, new Throttle(4, 40).budget(10));
	}

	@Test
	void halvesWhenTickExceedsTarget() {
		Throttle t = new Throttle(4, 40);
		assertEquals(2, t.budget(50));
		assertEquals(1, t.budget(50));
		assertEquals(1, t.budget(50), "never drops below one chunk per tick");
	}

	@Test
	void recoversOneStepPerTwentyGoodTicks() {
		Throttle t = new Throttle(4, 40);
		t.budget(50);
		t.budget(50);
		for (int i = 0; i < 19; i++) {
			assertEquals(1, t.budget(10), "good tick " + (i + 1));
		}
		assertEquals(2, t.budget(10));
	}

	@Test
	void neverExceedsConfigured() {
		Throttle t = new Throttle(2, 40);
		for (int i = 0; i < 100; i++) {
			t.budget(10);
		}
		assertEquals(2, t.current());
	}

	@Test
	void badTickResetsRecoveryCount() {
		Throttle t = new Throttle(4, 40);
		t.budget(50); // 2
		for (int i = 0; i < 19; i++) {
			t.budget(10);
		}
		assertEquals(1, t.budget(50));
		for (int i = 0; i < 19; i++) {
			assertEquals(1, t.budget(10));
		}
		assertEquals(2, t.budget(10));
	}

	@Test
	void disabledWhenTargetIsZero() {
		assertEquals(4, new Throttle(4, 0).budget(500));
	}

	@Test
	void configuredBelowOneIsTreatedAsOne() {
		assertEquals(1, new Throttle(0, 40).budget(10));
	}

	@Test
	void chunksInFlightFollowTheBrakedBudget() {
		// Chunks in flight is what really loads the processor, so it stays close to the budget.
		Throttle t = new Throttle(4, 40);
		assertEquals(8, t.maxInFlight());
		t.budget(50);
		assertEquals(4, t.maxInFlight());
		t.budget(50);
		assertEquals(2, t.maxInFlight());
	}

	@Test
	void chunksInFlightAreCapped() {
		assertEquals(128, new Throttle(64, 0).maxInFlight());
	}
}
