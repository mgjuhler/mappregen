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
}
