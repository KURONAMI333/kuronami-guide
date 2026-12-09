package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: the data snapshots answering one {@link PartDataRequestPayload}. Each entry echoes the piece
 * id and its arguments (so the client files it under the occurrence that asked) beside the snapshot the provider
 * returned — an empty tag when the piece has no provider, the provider failed, or the snapshot was over the size
 * cap. Unarrived data is not an error on the client: the piece is drawn with an empty tag until its answer lands.
 *
 * @param page  the page id the request named
 * @param generation the request's generation, echoed so the client can drop an answer to an older opening
 * @param parts the answered pieces: id, echoed arguments and data snapshot, all as {@link PartTagBytes}
 */
public record PartDataPayload(String page, long generation, List<Entry> parts) implements CustomPacketPayload {

    /** An answer with no generation (0): used by tests; the server always echoes the request's generation. */
    public PartDataPayload(String page, List<Entry> parts) {
        this(page, 0, parts);
    }

    /** One answered piece: id, echoed arguments and data snapshot, as tag bytes. */
    public record Entry(String id, byte[] args, byte[] data) {

        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), Entry::id,
                ByteBufCodecs.byteArray(PartTagBytes.MAX_ARGS_BYTES), Entry::args,
                ByteBufCodecs.byteArray(PartTagBytes.MAX_DATA_BYTES), Entry::data,
                Entry::new);
    }

    public static final Type<PartDataPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "part_data"));

    public static final StreamCodec<ByteBuf, PartDataPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(512), PartDataPayload::page,
            ByteBufCodecs.VAR_LONG, PartDataPayload::generation,
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list(PartTagBytes.MAX_PARTS)), PartDataPayload::parts,
            PartDataPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
