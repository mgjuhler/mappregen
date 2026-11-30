package io.github.mgjuhler.mappregen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EtaTest {
	private static final long SECOND = 1_000_000_000L;

	@Test
	void noEstimateBeforeFiveSamples() {
		Eta eta = new Eta(200);
		for (int i = 0; i < 4; i++) {
			eta.record(1, SECOND);
		}
		assertFalse(eta.hasEstimate());
		assertEquals(0, eta.estimateSeconds(100));
	}

	@Test
	void estimatesFromAverage() {
		Eta eta = new Eta(200);
		for (int i = 0; i < 10; i++) {
			eta.record(2, SECOND);
		}
		assertTrue(eta.hasEstimate());
		assertEquals(50, eta.estimateSeconds(100));
	}

	@Test
	void windowDropsOldSamples() {
		Eta eta = new Eta(5);
		for (int i = 0; i < 5; i++) {
			eta.record(1, 10 * SECOND);
		}
		for (int i = 0; i < 5; i++) {
			eta.record(1, SECOND);
		}
		assertEquals(10, eta.estimateSeconds(10));
	}

	@Test
	void samplesWithoutChunksAreIgnored() {
		Eta eta = new Eta(200);
		for (int i = 0; i < 10; i++) {
			eta.record(0, SECOND);
		}
		assertFalse(eta.hasEstimate());
	}

	@Test
	void nothingRemainingMeansZero() {
		Eta eta = new Eta(200);
		for (int i = 0; i < 10; i++) {
			eta.record(1, SECOND);
		}
		assertEquals(0, eta.estimateSeconds(0));
	}
}
