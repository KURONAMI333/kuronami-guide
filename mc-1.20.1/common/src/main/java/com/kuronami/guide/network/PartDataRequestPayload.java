package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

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
        implements GuidePayload {

    public PartDataRequestPayload {
        origin = origin == null ? Optional.empty() : origin;
    }

    /** A request with no generation (0): used by tests; the client always sends its opening's generation. */
    public PartDataRequestPayload(String page, List<Entry> parts, Optional<BlockPos> origin) {
        this(page, 0, parts, origin);
    }

    /** One requested piece: its id and its page arguments as tag bytes. */
    public record Entry(String id, byte[] args) {

        public void encode(FriendlyByteBuf buf) {
            buf.writeUtf(id() == null ? "" : id(), 256);
            buf.writeByteArray(args() == null ? new byte[0] : args());
        }

        public static Entry decode(FriendlyByteBuf buf) {
            return new Entry(buf.readUtf(256), buf.readByteArray(PartTagBytes.MAX_ARGS_BYTES));
        }
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "part_data_request");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(page() == null ? "" : page(), 512);
        buf.writeVarLong(generation());
        buf.writeVarInt(parts().size());
        for (Entry e : parts()) e.encode(buf);
        buf.writeBoolean(origin().isPresent());
        if (origin().isPresent()) buf.writeBlockPos(origin().get());
    }

    public static PartDataRequestPayload decode(FriendlyByteBuf buf) {
        String page = buf.readUtf(512);
        long generation = buf.readVarLong();
        java.util.List<Entry> parts = new java.util.ArrayList<>();
        int partsCount = buf.readVarInt();
        if (partsCount < 0 || partsCount > 16) throw new IllegalArgumentException("bad list size");
        for (int i = 0; i < partsCount; i++) parts.add(Entry.decode(buf));
        java.util.Optional<net.minecraft.core.BlockPos> origin = buf.readBoolean() ? java.util.Optional.of(buf.readBlockPos()) : java.util.Optional.empty();
        return new PartDataRequestPayload(page, generation, parts, origin);
    }

}
