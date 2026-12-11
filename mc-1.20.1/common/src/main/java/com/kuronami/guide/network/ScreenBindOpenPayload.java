package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: open the task picker for the screen at {@code pos} (2026-10-22). The server checks the permission;
 * the client only chooses which task the screen shows.
 */
public record ScreenBindOpenPayload(BlockPos pos) implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "screen_bind_open");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos());
    }

    public static ScreenBindOpenPayload decode(FriendlyByteBuf buf) {
        net.minecraft.core.BlockPos pos = buf.readBlockPos();
        return new ScreenBindOpenPayload(pos);
    }

}
