package io.github.mgjuhler.mappregen.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SweepPathTest {
	@Test
	void pointHasZeroLength() {
		SweepPath p = SweepPath.point(8, 8);
		assertEquals(0.0, p.length());
		assertArrayEquals(new double[] {8, 8}, p.positionAt(5));
		assertTrue(p.isComplete(0));
	}

	@Test
	void squareLengthIsPerimeter() {
		assertEquals(896.0, SweepPath.square(0, 0, 112).length());
	}

	@Test
	void squareStartsNorthWestAndGoesClockwise() {
		SweepPath p = SweepPath.square(0, 0, 112);
		assertArrayEquals(new double[] {-112, -112}, p.positionAt(0));
		assertArrayEquals(new double[] {112, -112}, p.positionAt(224));
		assertArrayEquals(new double[] {112, 112}, p.positionAt(448));
		assertArrayEquals(new double[] {-112, 112}, p.positionAt(672));
		assertArrayEquals(new double[] {-112, -112}, p.positionAt(896));
		assertArrayEquals(new double[] {0, -112}, p.positionAt(112));
	}

	@Test
	void positionClampsOutsideRange() {
		SweepPath p = SweepPath.square(0, 0, 112);
		assertArrayEquals(p.positionAt(896), p.positionAt(10000));
		assertArrayEquals(p.positionAt(0), p.positionAt(-5));
	}

	@Test
	void squareIsCompleteOnlyAtFullLap() {
		SweepPath p = SweepPath.square(0, 0, 112);
		assertFalse(p.isComplete(895.9));
		assertTrue(p.isComplete(896));
	}

	@Test
	void centerOffsetIsApplied() {
		assertArrayEquals(new double[] {100 - 16, -50 - 16}, SweepPath.square(100, -50, 16).positionAt(0));
	}

	@Test
	void nextStopNeverJumpsOverACorner() {
		SweepPath p = SweepPath.square(0, 0, 112); // side 224
		assertEquals(64.0, p.nextStop(0, 64));
		assertEquals(224.0, p.nextStop(192, 64), "must stop at the corner, not 256");
		assertEquals(288.0, p.nextStop(224, 64));
		assertEquals(896.0, p.nextStop(880, 64));
	}

	@Test
	void nextStopOnAPointCompletesIt() {
		SweepPath p = SweepPath.point(8, 8);
		assertTrue(p.isComplete(p.nextStop(0, 8)));
	}
}
