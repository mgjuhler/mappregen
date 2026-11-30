package io.github.mgjuhler.mappregen.server;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Progress for one dimension, stored inside the world so it travels with the
 * save. Callers change the public fields and then call {@link #setDirty()}.
 */
public final class ProgressData extends SavedData {
	/** Where and how to put the player back when a sweep ends, pauses or is interrupted. */
	public record ReturnPoint(String gameMode, String dimension, double x, double y, double z, float yaw, float pitch) {
		static final Codec<ReturnPoint> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.STRING.fieldOf("game_mode").forGetter(ReturnPoint::gameMode),
				Codec.STRING.fieldOf("dimension").forGetter(ReturnPoint::dimension),
				Codec.DOUBLE.fieldOf("x").forGetter(ReturnPoint::x),
				Codec.DOUBLE.fieldOf("y").forGetter(ReturnPoint::y),
				Codec.DOUBLE.fieldOf("z").forGetter(ReturnPoint::z),
				Codec.FLOAT.fieldOf("yaw").forGetter(ReturnPoint::yaw),
				Codec.FLOAT.fieldOf("pitch").forGetter(ReturnPoint::pitch)
		).apply(i, ReturnPoint::new));
	}

	// Geometry the counters below are valid for. bandWidth 0 = never started.
	public int centerChunkX;
	public int centerChunkZ;
	public int bandWidth;

	// How far the generator got: whole bands plus the index into the current band's chunk list.
	public int generatedBands;
	public int generatedIndexInBand;

	// How far the flying player got: whole bands plus blocks travelled along the current band's path.
	public int sweptBands;
	public double sweptDistanceInBand;

	// The run in progress, if any. mode "" = no run.
	public String mode = "";
	public boolean paused;
	public int radiusBlocks;
	public Optional<UUID> playerId = Optional.empty();
	public Optional<ReturnPoint> returnPoint = Optional.empty();

	public long lastRunChunks;
	public long lastRunNanos;
	/** Steps of the last sweep that moved on before all chunks had arrived; more than 0 means possible map holes. */
	public int lastRunTimeouts;
	/** Chunks the last run really generated, as opposed to found complete on disk. */
	public long lastRunNewChunks;

	public static final Codec<ProgressData> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.INT.optionalFieldOf("center_chunk_x", 0).forGetter(d -> d.centerChunkX),
			Codec.INT.optionalFieldOf("center_chunk_z", 0).forGetter(d -> d.centerChunkZ),
			Codec.INT.optionalFieldOf("band_width", 0).forGetter(d -> d.bandWidth),
			Codec.INT.optionalFieldOf("generated_bands", 0).forGetter(d -> d.generatedBands),
			Codec.INT.optionalFieldOf("generated_index_in_band", 0).forGetter(d -> d.generatedIndexInBand),
			Codec.INT.optionalFieldOf("swept_bands", 0).forGetter(d -> d.sweptBands),
			Codec.DOUBLE.optionalFieldOf("swept_distance_in_band", 0.0).forGetter(d -> d.sweptDistanceInBand),
			Codec.STRING.optionalFieldOf("mode", "").forGetter(d -> d.mode),
			Codec.BOOL.optionalFieldOf("paused", false).forGetter(d -> d.paused),
			Codec.INT.optionalFieldOf("radius_blocks", 0).forGetter(d -> d.radiusBlocks),
			UUIDUtil.STRING_CODEC.optionalFieldOf("player").forGetter(d -> d.playerId),
			ReturnPoint.CODEC.optionalFieldOf("return_point").forGetter(d -> d.returnPoint),
			Codec.LONG.optionalFieldOf("last_run_chunks", 0L).forGetter(d -> d.lastRunChunks),
			Codec.LONG.optionalFieldOf("last_run_nanos", 0L).forGetter(d -> d.lastRunNanos),
			Codec.INT.optionalFieldOf("last_run_timeouts", 0).forGetter(d -> d.lastRunTimeouts),
			Codec.LONG.optionalFieldOf("last_run_new_chunks", 0L).forGetter(d -> d.lastRunNewChunks)
	).apply(i, ProgressData::new));

	// No data fixer type: this is mod data. Fabric API lets saved data pass null here.
	public static final SavedDataType<ProgressData> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath("mappregen", "progress"), ProgressData::new, CODEC, null);

	public ProgressData() {
	}

	private ProgressData(int centerChunkX, int centerChunkZ, int bandWidth, int generatedBands,
			int generatedIndexInBand, int sweptBands, double sweptDistanceInBand, String mode, boolean paused,
			int radiusBlocks, Optional<UUID> playerId, Optional<ReturnPoint> returnPoint, long lastRunChunks,
			long lastRunNanos, int lastRunTimeouts, long lastRunNewChunks) {
		this.centerChunkX = centerChunkX;
		this.centerChunkZ = centerChunkZ;
		this.bandWidth = bandWidth;
		this.generatedBands = generatedBands;
		this.generatedIndexInBand = generatedIndexInBand;
		this.sweptBands = sweptBands;
		this.sweptDistanceInBand = sweptDistanceInBand;
		this.mode = mode;
		this.paused = paused;
		this.radiusBlocks = radiusBlocks;
		this.playerId = playerId;
		this.returnPoint = returnPoint;
		this.lastRunChunks = lastRunChunks;
		this.lastRunNanos = lastRunNanos;
		this.lastRunTimeouts = lastRunTimeouts;
		this.lastRunNewChunks = lastRunNewChunks;
	}

	public static ProgressData get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public boolean geometryMatches(int cx, int cz, int bw) {
		return bandWidth == bw && centerChunkX == cx && centerChunkZ == cz;
	}

	/** Starts over for a new centre or band width. Chunks on disk are untouched. */
	public void resetGeometry(int cx, int cz, int bw) {
		centerChunkX = cx;
		centerChunkZ = cz;
		bandWidth = bw;
		generatedBands = 0;
		generatedIndexInBand = 0;
		sweptBands = 0;
		sweptDistanceInBand = 0;
		setDirty();
	}

	public boolean hasRun() {
		return !mode.isEmpty();
	}

	/**
	 * Forgets the run in progress; the progress counters stay. A return point
	 * that was never applied (the player was offline) is kept together with
	 * the player id, so the player is still put back at the next join.
	 */
	public void clearRun() {
		mode = "";
		paused = false;
		if (returnPoint.isEmpty()) {
			playerId = Optional.empty();
		}
		setDirty();
	}

	/** Wait radius the stored geometry was made with. */
	public int waitRadius() {
		return (bandWidth - 1) / 2;
	}
}
