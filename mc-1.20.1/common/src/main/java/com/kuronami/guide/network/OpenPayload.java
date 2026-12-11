package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: open the book on this quest or chapter, because the player clicked a quest giver. The target is
 * in {@link com.kuronami.guide.giver.GiverTarget#encode()} form ({@code node|...} or {@code chapter|...}); an
 * empty target opens the book where it would normally open. The client applies its own hidden and locked rules, so a
 * link never shows a quest the player may not see.
 */
public record OpenPayload(String target) implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "open");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(target() == null ? "" : target(), 512);
    }

    public static OpenPayload decode(FriendlyByteBuf buf) {
        String target = buf.readUtf(512);
        return new OpenPayload(target);
    }

}
