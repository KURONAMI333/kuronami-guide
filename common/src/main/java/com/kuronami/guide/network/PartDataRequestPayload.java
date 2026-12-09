package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Client to server: the pieces on the page that just opened (or one explicit re-request), each with the arguments
 * its page line wrote. The server evaluates the matching {@code PartDataProvider} for the opening player and
 * answers with {@link PartDataPayload}. Page and part ids are strings so the wire form carries nothing but the
 * page's own text; the server parses and caps everything it is handed.
 *
 * @param page  the opened page's id, echoed in the answer so a late reply can be told from a fresh one
 * @param parts the requested pieces: id and arguments (as {@link PartTagBytes} of a string-entry tag)
 */
public record PartDataRequestPayload(String page, List<Entry> parts) implements CustomPacketPayload {

    /** One requested piece: its id and its page arguments as tag bytes. */
    public record Entry(String id, byte[] args) {

        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), Entry::id,
                ByteBufCodecs.byteArray(PartTagBytes.MAX_ARGS_BYTES), Entry::args,
                Entry::new);
    }

    public static final Type<PartDataRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "part_data_request"));

    public static final StreamCodec<ByteBuf, PartDataRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(512), PartDataRequestPayload::page,
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list(PartTagBytes.MAX_PARTS)), PartDataRequestPayload::parts,
            PartDataRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
