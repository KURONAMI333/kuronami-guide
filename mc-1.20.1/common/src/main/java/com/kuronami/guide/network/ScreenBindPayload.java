package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: link the task screen at {@code pos} to one task, or unlink it when {@code node} is empty
 * (2026-10-22, FTB Quests parity).
 */
public record ScreenBindPayload(BlockPos pos, String node, int index) implements GuidePayload {
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "screen_bind");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos());
        buf.writeUtf(node() == null ? "" : node(), 256);
        buf.writeVarInt(index());
    }

    public static ScreenBindPayload decode(FriendlyByteBuf buf) {
        net.minecraft.core.BlockPos pos = buf.readBlockPos();
        String node = buf.readUtf(256);
        int index = buf.readVarInt();
        return new ScreenBindPayload(pos, node, index);
    }

}
