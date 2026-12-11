package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: a gameplay notice that must not use chat (2026-10-22). {@code kind} picks the client's presentation
 * and {@code a}/{@code b} carry only what that presentation needs (a language key and an icon, or a name).
 */
public record CuePayload(String kind, String a, String b) implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "cue");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(kind() == null ? "" : kind(), 32);
        buf.writeUtf(a() == null ? "" : a(), 256);
        buf.writeUtf(b() == null ? "" : b(), 256);
    }

    public static CuePayload decode(FriendlyByteBuf buf) {
        String kind = buf.readUtf(32);
        String a = buf.readUtf(256);
        String b = buf.readUtf(256);
        return new CuePayload(kind, a, b);
    }

}
