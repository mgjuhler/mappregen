package io.github.mgjuhler.mappregen.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server to client: a sweep started (report chunks within waitRadius) or ended. */
public record SweepStatePayload(boolean sweeping, int waitRadius) implements CustomPacketPayload {
	public static final Type<SweepStatePayload> TYPE =
			new Type<>(Identifier.fromNamespaceAndPath("mappregen", "sweep_state"));
	public static final StreamCodec<ByteBuf, SweepStatePayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, SweepStatePayload::sweeping,
			ByteBufCodecs.VAR_INT, SweepStatePayload::waitRadius,
			SweepStatePayload::new);

	@Override
	public Type<SweepStatePayload> type() {
		return TYPE;
	}
}
