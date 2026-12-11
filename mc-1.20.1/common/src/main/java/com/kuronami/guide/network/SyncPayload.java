package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * One slice of the gzip-compressed progression bundle (chapters, groups, translations) sent from server to client.
 * Large packs (ATM10: 66 chapters, 4,790 quests, 15 locales) exceed the custom payload size limit, so the bundle is
 * split into parts and reassembled on the client by {@code generation}.
 */
public record SyncPayload(int generation, int part, int total, byte[] data) implements GuidePayload {


    /** Bytes per part. Clientbound custom payloads are limited to 1 MiB; leave headroom for the header. */
    public static final int MAX_PART = 900 * 1024;
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "sync");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(generation());
        buf.writeVarInt(part());
        buf.writeVarInt(total());
        buf.writeByteArray(data() == null ? new byte[0] : data());
    }

    public static SyncPayload decode(FriendlyByteBuf buf) {
        int generation = buf.readVarInt();
        int part = buf.readVarInt();
        int total = buf.readVarInt();
        byte[] data = buf.readByteArray(MAX_PART);
        return new SyncPayload(generation, part, total, data);
    }

}
