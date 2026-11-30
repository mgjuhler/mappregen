package io.github.mgjuhler.mappregen.core;

/**
 * The line the player is moved along inside one band, in block coordinates.
 * Either a single point (the innermost band) or a closed square walked
 * clockwise from its north-west corner.
 */
public final class SweepPath {
	private final double centerX;
	private final double centerZ;
	private final double halfSide;

	private SweepPath(double centerX, double centerZ, double halfSide) {
		this.centerX = centerX;
		this.centerZ = centerZ;
		this.halfSide = halfSide;
	}

	public static SweepPath point(double x, double z) {
		return new SweepPath(x, z, 0);
	}

	public static SweepPath square(double centerX, double centerZ, double halfSideBlocks) {
		if (halfSideBlocks < 0) {
			throw new IllegalArgumentException("halfSideBlocks must not be negative: " + halfSideBlocks);
		}
		return new SweepPath(centerX, centerZ, halfSideBlocks);
	}

	public double length() {
		return 8 * halfSide;
	}

	public boolean isComplete(double distance) {
		return distance >= length();
	}

	/**
	 * The distance of the next stop after {@code distance}: {@code step} further
	 * on, but never past the next corner. The player is only checked where it
	 * stops, and a corner's outer chunks are only inside the wait square of a
	 * stop on the corner itself.
	 */
	public double nextStop(double distance, double step) {
		double side = 2 * halfSide;
		if (side == 0) {
			return distance + step;
		}
		double nextCorner = (Math.floor(distance / side) + 1) * side;
		return Math.min(distance + step, nextCorner);
	}

	/** Position {x, z} after travelling {@code distance} blocks; clamped to the path. */
	public double[] positionAt(double distance) {
		double side = 2 * halfSide;
		if (side == 0) {
			return new double[] {centerX, centerZ};
		}
		double d = Math.max(0, Math.min(distance, length()));
		double west = centerX - halfSide;
		double east = centerX + halfSide;
		double north = centerZ - halfSide;
		double south = centerZ + halfSide;
		if (d <= side) {
			return new double[] {west + d, north};
		}
		if (d <= 2 * side) {
			return new double[] {east, north + (d - side)};
		}
		if (d <= 3 * side) {
			return new double[] {east - (d - 2 * side), south};
		}
		return new double[] {west, south - (d - 3 * side)};
	}
}
