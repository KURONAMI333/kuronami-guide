package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: a page piece fired one named event (a button press). The payload carries the event id as a
 * string and nothing else — no amount: the server counts a client event as exactly 1, and only when the event's
 * spec allows a client origin (see {@code GuideApi.registerEvent}); anything else is dropped.
 */
public record PartEventPayload(String event) implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "part_event");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(event() == null ? "" : event(), 256);
    }

    public static PartEventPayload decode(FriendlyByteBuf buf) {
        String event = buf.readUtf(256);
        return new PartEventPayload(event);
    }

}
