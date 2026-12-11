package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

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
public record PartDataPayload(String page, long generation, List<Entry> parts) implements GuidePayload {

    /** An answer with no generation (0): used by tests; the server always echoes the request's generation. */
    public PartDataPayload(String page, List<Entry> parts) {
        this(page, 0, parts);
    }

    /** One answered piece: id, echoed arguments and data snapshot, as tag bytes. */
    public record Entry(String id, byte[] args, byte[] data) {

        public void encode(FriendlyByteBuf buf) {
            buf.writeUtf(id() == null ? "" : id(), 256);
            buf.writeByteArray(args() == null ? new byte[0] : args());
            buf.writeByteArray(data() == null ? new byte[0] : data());
        }

        public static Entry decode(FriendlyByteBuf buf) {
            return new Entry(buf.readUtf(256), buf.readByteArray(PartTagBytes.MAX_ARGS_BYTES),
                    buf.readByteArray(PartTagBytes.MAX_DATA_BYTES));
        }
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "part_data");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(page() == null ? "" : page(), 512);
        buf.writeVarLong(generation());
        buf.writeVarInt(parts().size());
        for (Entry e : parts()) e.encode(buf);
    }

    public static PartDataPayload decode(FriendlyByteBuf buf) {
        String page = buf.readUtf(512);
        long generation = buf.readVarLong();
        java.util.List<Entry> parts = new java.util.ArrayList<>();
        int partsCount = buf.readVarInt();
        if (partsCount < 0 || partsCount > 16) throw new IllegalArgumentException("bad list size");
        for (int i = 0; i < partsCount; i++) parts.add(Entry.decode(buf));
        return new PartDataPayload(page, generation, parts);
    }

}
