package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * Client to server: the pieces on the page that just opened (or one explicit re-request), each with the arguments
 * its page line wrote. The server evaluates the matching {@code PartDataProvider} for the opening player and
 * answers with {@link PartDataPayload}. Page and part ids are strings so the wire form carries nothing but the
 * page's own text; the server parses and caps everything it is handed.
 *
 * @param page  the opened page's id, echoed in the answer so a late reply can be told from a fresh one
 * @param generation the opening's generation: the client bumps it every time the page opens, so an answer to an
 *               older opening (a slow reply landing after the page was reopened at another block) is dropped
 * @param parts the requested pieces: id and arguments (as {@link PartTagBytes} of a string-entry tag)
 * @param origin the block the page was opened from, when the guide key opened it at one; the server keeps it only
 *               when that block is loaded and near the player
 */
public record PartDataRequestPayload(String page, long generation, List<Entry> parts, Optional<BlockPos> origin)
        implements CustomPacketPayload {

    public PartDataRequestPayload {
        origin = origin == null ? Optional.empty() : origin;
    }

    /** A request with no generation (0): used by tests; the client always sends its opening's generation. */
    public PartDataRequestPayload(String page, List<Entry> parts, Optional<BlockPos> origin) {
        this(page, 0, parts, origin);
    }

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
            ByteBufCodecs.VAR_LONG, PartDataRequestPayload::generation,
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list(PartTagBytes.MAX_PARTS)), PartDataRequestPayload::parts,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), PartDataRequestPayload::origin,
            PartDataRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
