package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: a page piece fired one named event (a button press). The payload carries the event id as a
 * string and nothing else — no amount: the server counts a client event as exactly 1, and only when the event's
 * spec allows a client origin (see {@code GuideApi.registerEvent}); anything else is dropped.
 */
public record PartEventPayload(String event) implements CustomPacketPayload {

    public static final Type<PartEventPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "part_event"));

    public static final StreamCodec<ByteBuf, PartEventPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), PartEventPayload::event,
            PartEventPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
