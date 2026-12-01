package io.github.mgjuhler.mappregen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits the area around a centre chunk into square bands (rings), numbered
 * from the inside out. Every band is exactly as wide as what a player on its
 * midline receives: {@code waitRadius} chunks to each side.
 *
 * <p>Band 0 is the square within {@code waitRadius} of the centre. Band k
 * (k >= 1) is the ring whose midline lies {@code k * bandWidth} chunks out.
 * Distances are Chebyshev distances in chunks.
 */
public final class BandPlanner {
	private final int centerChunkX;
	private final int centerChunkZ;
	private final int waitRadius;

	public BandPlanner(int centerChunkX, int centerChunkZ, int waitRadius) {
		if (waitRadius < 1) {
			throw new IllegalArgumentException("waitRadius must be at least 1: " + waitRadius);
		}
		this.centerChunkX = centerChunkX;
		this.centerChunkZ = centerChunkZ;
		this.waitRadius = waitRadius;
	}

	public int centerChunkX() {
		return centerChunkX;
	}

	public int centerChunkZ() {
		return centerChunkZ;
	}

	public int waitRadius() {
		return waitRadius;
	}

	public int bandWidth() {
		return 2 * waitRadius + 1;
	}

	/** Radius in chunks, rounded up; negative radii count as zero. */
	public static int radiusChunks(int radiusBlocks) {
		if (radiusBlocks <= 0) {
			return 0;
		}
		return (radiusBlocks + 15) / 16;
	}

	/**
	 * The widest wait radius that works for a view distance. The server sends
	 * chunks in a circle around the player, not a square: chunk (dx, dz) is
	 * sent when max(0,|dx|-1)^2 + max(0,|dz|-1)^2 is below view^2. The corner
	 * of the wait square has to be inside that circle; this takes the largest
	 * square that fits and then one chunk less, to be on the safe side.
	 */
	public static int autoWaitRadius(int viewDistance) {
		int view = Math.max(2, viewDistance);
		int largest = 1;
		while (2L * largest * largest < (long) view * view) {
			largest++;
		}
		return Math.max(1, Math.min(largest - 1, view - 1));
	}

	/** Number of bands (0..K-1) needed to cover the radius; always at least 1. */
	public int bandCount(int radiusBlocks) {
		int beyondFirst = radiusChunks(radiusBlocks) - waitRadius;
		if (beyondFirst <= 0) {
			return 1;
		}
		return (beyondFirst + bandWidth() - 1) / bandWidth() + 1;
	}

	/** Number of whole bands that lie completely inside the radius; rounds down, may be 0. */
	public int bandsWithin(int radiusBlocks) {
		return bandsWithinChunks(Math.max(0, radiusBlocks) / 16);
	}

	/**
	 * Number of whole bands that lie completely within {@code chunks} of the
	 * centre chunk (Chebyshev distance); rounds down, may be 0. Together with
	 * {@link #coveredChunks} this carries progress over to another wait radius.
	 */
	public int bandsWithinChunks(int chunks) {
		if (chunks < waitRadius) {
			return 0;
		}
		return (chunks - waitRadius) / bandWidth() + 1;
	}

	/** How far out, in chunks from the centre chunk, the first {@code bandCount} bands reach; -1 for none. */
	public int coveredChunks(int bandCount) {
		return bandCount < 1 ? -1 : outerDistance(bandCount - 1);
	}

	/** Chunks in the first {@code bandCount} bands together. */
	public long totalChunks(int bandCount) {
		if (bandCount < 1) {
			return 0;
		}
		long side = 2L * outerDistance(bandCount - 1) + 1;
		return side * side;
	}

	/** Chunks covered by a flight that finished {@code sweptBands} bands and is {@code distance} blocks into the next. */
	public long sweptChunks(int sweptBands, double distanceInBand) {
		double length = pathForBand(sweptBands).length();
		double share = length <= 0 ? 0 : Math.max(0, Math.min(1, distanceInBand / length));
		return totalChunks(sweptBands) + Math.round(chunkCount(sweptBands) * share);
	}

	/** How far out, in blocks from the centre chunk's origin, the first {@code bandCount} bands reach. */
	public int coveredRadiusBlocks(int bandCount) {
		if (bandCount < 1) {
			return 0;
		}
		return outerDistance(bandCount - 1) * 16 + 15;
	}

	public int innerDistance(int band) {
		return band == 0 ? 0 : outerDistance(band - 1) + 1;
	}

	public int outerDistance(int band) {
		return waitRadius + band * bandWidth();
	}

	public long chunkCount(int band) {
		long outerSide = 2L * outerDistance(band) + 1;
		if (band == 0) {
			return outerSide * outerSide;
		}
		long innerSide = 2L * (innerDistance(band) - 1) + 1;
		return outerSide * outerSide - innerSide * innerSide;
	}

	/**
	 * All chunks of a band, layer by layer from the inside out. Each layer is
	 * walked clockwise from its north-west corner, so neighbours in the list
	 * are neighbours in the world.
	 */
	public List<ChunkXZ> chunksInBand(int band) {
		List<ChunkXZ> out = new ArrayList<>((int) Math.min(chunkCount(band), Integer.MAX_VALUE - 8));
		for (int d = innerDistance(band); d <= outerDistance(band); d++) {
			addLayer(out, d);
		}
		return out;
	}

	private void addLayer(List<ChunkXZ> out, int d) {
		if (d == 0) {
			out.add(new ChunkXZ(centerChunkX, centerChunkZ));
			return;
		}
		int west = centerChunkX - d;
		int east = centerChunkX + d;
		int north = centerChunkZ - d;
		int south = centerChunkZ + d;
		for (int x = west; x < east; x++) {
			out.add(new ChunkXZ(x, north));
		}
		for (int z = north; z < south; z++) {
			out.add(new ChunkXZ(east, z));
		}
		for (int x = east; x > west; x--) {
			out.add(new ChunkXZ(x, south));
		}
		for (int z = south; z > north; z--) {
			out.add(new ChunkXZ(west, z));
		}
	}

	/** The line to fly for a band: the centre point for band 0, otherwise the band's midline. */
	public SweepPath pathForBand(int band) {
		double x = centerChunkX * 16.0 + 8;
		double z = centerChunkZ * 16.0 + 8;
		if (band == 0) {
			return SweepPath.point(x, z);
		}
		return SweepPath.square(x, z, (double) band * bandWidth() * 16);
	}
}
