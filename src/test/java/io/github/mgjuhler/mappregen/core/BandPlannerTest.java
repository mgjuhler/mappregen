package io.github.mgjuhler.mappregen.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BandPlannerTest {
	private static int chebyshev(ChunkXZ a, int cx, int cz) {
		return Math.max(Math.abs(a.x() - cx), Math.abs(a.z() - cz));
	}

	@Test
	void rejectsWaitRadiusBelowOne() {
		assertThrows(IllegalArgumentException.class, () -> new BandPlanner(0, 0, 0));
	}

	@Test
	void bandWidthIsTwoWPlusOne() {
		assertEquals(7, new BandPlanner(0, 0, 3).bandWidth());
	}

	@Test
	void radiusChunksRoundsUp() {
		assertEquals(0, BandPlanner.radiusChunks(0));
		assertEquals(1, BandPlanner.radiusChunks(1));
		assertEquals(1, BandPlanner.radiusChunks(16));
		assertEquals(2, BandPlanner.radiusChunks(17));
		assertEquals(313, BandPlanner.radiusChunks(5000));
	}

	@Test
	void negativeRadiusCountsAsZero() {
		assertEquals(0, BandPlanner.radiusChunks(-50));
		assertEquals(1, new BandPlanner(0, 0, 3).bandCount(-50));
	}

	@Test
	void bandCountCoversRadius() {
		BandPlanner p = new BandPlanner(0, 0, 3);
		assertEquals(1, p.bandCount(0));
		assertEquals(1, p.bandCount(48));
		assertEquals(2, p.bandCount(64));
		assertEquals(46, p.bandCount(5000));
	}

	@Test
	void coveredRadiusMatchesBandCount() {
		BandPlanner p = new BandPlanner(0, 0, 3);
		assertEquals(63, p.coveredRadiusBlocks(1));
		assertEquals(175, p.coveredRadiusBlocks(2));
	}

	@Test
	void bandsTileWithoutOverlapOrGaps() {
		BandPlanner p = new BandPlanner(0, 0, 2);
		Set<ChunkXZ> union = new HashSet<>();
		long total = 0;
		for (int band = 0; band <= 3; band++) {
			List<ChunkXZ> chunks = p.chunksInBand(band);
			total += chunks.size();
			union.addAll(chunks);
		}
		int outer = p.outerDistance(3);
		assertEquals(17, outer);
		long side = 2L * outer + 1;
		assertEquals(side * side, union.size(), "union must be the full square");
		assertEquals(union.size(), total, "bands must not overlap");
		for (ChunkXZ c : union) {
			assertTrue(chebyshev(c, 0, 0) <= outer);
		}
	}

	@Test
	void chunkCountMatchesListSize() {
		for (int w : new int[] {2, 5}) {
			BandPlanner p = new BandPlanner(0, 0, w);
			for (int band = 0; band <= 4; band++) {
				assertEquals(p.chunksInBand(band).size(), p.chunkCount(band), "w=" + w + " band=" + band);
			}
		}
	}

	@Test
	void chunksInBandAreOrderedAlongRing() {
		BandPlanner p = new BandPlanner(0, 0, 2);
		List<ChunkXZ> chunks = p.chunksInBand(2);
		for (int i = 1; i < chunks.size(); i++) {
			ChunkXZ a = chunks.get(i - 1);
			ChunkXZ b = chunks.get(i);
			int step = Math.max(Math.abs(a.x() - b.x()), Math.abs(a.z() - b.z()));
			boolean sameLayer = chebyshev(a, 0, 0) == chebyshev(b, 0, 0);
			assertTrue(step <= (sameLayer ? 1 : 2), "jump of " + step + " at index " + i);
		}
	}

	@Test
	void centerOffsetIsApplied() {
		BandPlanner p = new BandPlanner(10, -20, 2);
		List<ChunkXZ> chunks = p.chunksInBand(0);
		assertEquals(25, chunks.size());
		for (ChunkXZ c : chunks) {
			assertTrue(Math.abs(c.x() - 10) <= 2 && Math.abs(c.z() + 20) <= 2);
		}
	}

	@Test
	void pathForBandZeroIsCenterPoint() {
		SweepPath path = new BandPlanner(10, -20, 2).pathForBand(0);
		assertEquals(0.0, path.length());
		assertEquals(10 * 16 + 8, path.positionAt(0)[0]);
		assertEquals(-20 * 16 + 8, path.positionAt(0)[1]);
	}

	@Test
	void pathForOuterBandFollowsMidline() {
		// w=2 -> bandWidth 5; band 2 midline is 10 chunks = 160 blocks from the centre chunk's centre
		SweepPath path = new BandPlanner(0, 0, 2).pathForBand(2);
		assertEquals(8 * 160.0, path.length());
		assertEquals(8 - 160.0, path.positionAt(0)[0]);
		assertEquals(8 - 160.0, path.positionAt(0)[1]);
	}

	@Test
	void autoWaitRadiusKeepsTheCornerInsideTheViewCircle() {
		// The server sends chunk (dx,dz) when max(0,|dx|-1)^2 + max(0,|dz|-1)^2 < view^2.
		for (int view = 2; view <= 32; view++) {
			int w = BandPlanner.autoWaitRadius(view);
			assertTrue(w >= 1, "view " + view);
			assertTrue(w <= Math.max(1, view - 1), "view " + view + " gave w " + w);
			long corner = 2L * (w - 1) * (w - 1);
			assertTrue(corner < (long) view * view, "view " + view + ": corner of w " + w + " is never sent");
		}
	}

	@Test
	void autoWaitRadiusKnownValues() {
		assertEquals(1, BandPlanner.autoWaitRadius(2));
		assertEquals(4, BandPlanner.autoWaitRadius(6));
		assertEquals(8, BandPlanner.autoWaitRadius(12));
		assertEquals(11, BandPlanner.autoWaitRadius(16));
		assertEquals(22, BandPlanner.autoWaitRadius(32));
		assertEquals(1, BandPlanner.autoWaitRadius(0));
	}

	@Test
	void bandsWithinRoundsDown() {
		BandPlanner p = new BandPlanner(0, 0, 2);
		assertEquals(0, p.bandsWithin(0));
		assertEquals(0, p.bandsWithin(31));
		assertEquals(1, p.bandsWithin(32));
		assertEquals(1, p.bandsWithin(100));
		assertEquals(2, p.bandsWithin(112));
		assertEquals(2, p.bandsWithin(130));
		assertEquals(3, p.bandsWithin(192));
	}

	@Test
	void chunkTotalsAddUp() {
		BandPlanner p = new BandPlanner(0, 0, 2);
		assertEquals(25, p.totalChunks(1));
		assertEquals(15 * 15, p.totalChunks(2));
		assertEquals(0, p.totalChunks(0));
	}

	@Test
	void sweptChunksCountsWholeBandsPlusTheShareOfTheCurrentOne() {
		BandPlanner p = new BandPlanner(0, 0, 2);
		assertEquals(0, p.sweptChunks(0, 0));
		assertEquals(25, p.sweptChunks(1, 0));
		// band 1 has 200 chunks and a path of 640 blocks; half way round is 100 chunks
		assertEquals(125, p.sweptChunks(1, 320));
		assertEquals(225, p.sweptChunks(1, 99999));
	}

	@Test
	void everyChunkOfABandIsInsideSomeStopsWaitSquare() {
		// The flying player is only checked where it stops. Whatever the step size,
		// the wait squares of all stops together must cover the whole band, corners included.
		for (int w : new int[] {2, 8}) {
			BandPlanner p = new BandPlanner(0, 0, w);
			for (int step : new int[] {8, 16, 20, 24, 32, 48, 64}) {
				double usedStep = Math.min(step, w * 16);
				for (int band = 0; band <= 5; band++) {
					SweepPath path = p.pathForBand(band);
					Set<ChunkXZ> covered = new HashSet<>();
					double distance = 0;
					for (int guard = 0; ; guard++) {
						assertTrue(guard < 100_000, "path never completes");
						double[] pos = path.positionAt(distance);
						int cx = (int) Math.floor(pos[0]) >> 4;
						int cz = (int) Math.floor(pos[1]) >> 4;
						for (int dx = -w; dx <= w; dx++) {
							for (int dz = -w; dz <= w; dz++) {
								covered.add(new ChunkXZ(cx + dx, cz + dz));
							}
						}
						if (path.isComplete(distance)) {
							break;
						}
						distance = path.nextStop(distance, usedStep);
					}
					List<ChunkXZ> missing = new java.util.ArrayList<>(p.chunksInBand(band));
					missing.removeAll(covered);
					assertTrue(missing.isEmpty(), "w=" + w + " step=" + step + " band=" + band + " never checks " + missing);
				}
			}
		}
	}

	@Test
	void coveredChunksIsTheOuterEdgeOfTheLastBand() {
		BandPlanner p = new BandPlanner(0, 0, 11);
		assertEquals(-1, p.coveredChunks(0), "nothing covered yet");
		assertEquals(11, p.coveredChunks(1));
		assertEquals(310, p.coveredChunks(14));
	}

	@Test
	void progressCarriesOverToAnotherWaitRadius() {
		// 14 bands flown at wait radius 11 cover 310 chunks out. At wait radius 8 (bands of 17)
		// that is 18 whole bands: the 18th ends at 297, the 19th would end at 314.
		BandPlanner wide = new BandPlanner(0, 0, 11);
		BandPlanner narrow = new BandPlanner(0, 0, 8);
		assertEquals(18, narrow.bandsWithinChunks(wide.coveredChunks(14)));
		assertTrue(narrow.coveredChunks(18) <= wide.coveredChunks(14), "must never claim more than was covered");
		// and back again: never more than before
		assertEquals(13, wide.bandsWithinChunks(narrow.coveredChunks(18)));
		assertEquals(0, narrow.bandsWithinChunks(-1));
		assertEquals(0, narrow.bandsWithinChunks(7));
		assertEquals(1, narrow.bandsWithinChunks(8));
	}
}
