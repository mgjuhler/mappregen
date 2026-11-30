package io.github.mgjuhler.mappregen.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client to server: whether every chunk within the wait radius of this chunk has arrived. */
public record ChunkReadyPayload(int centerChunkX, int centerChunkZ, boolean allPresent) implements CustomPacketPayload {
	public static final Type<ChunkReadyPayload> TYPE =
			new Type<>(Identifier.fromNamespaceAndPath("mappregen", "chunk_ready"));
	public static final StreamCodec<ByteBuf, ChunkReadyPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.INT, ChunkReadyPayload::centerChunkX,
			ByteBufCodecs.INT, ChunkReadyPayload::centerChunkZ,
			ByteBufCodecs.BOOL, ChunkReadyPayload::allPresent,
			ChunkReadyPayload::new);

	@Override
	public Type<ChunkReadyPayload> type() {
		return TYPE;
	}
}
