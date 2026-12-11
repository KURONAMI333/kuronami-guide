package com.kuronami.guide.network;

import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: what a crate just gave, so the opening screen can show the same icons FTB Quests shows. The table
 * id lets that screen read the chance each icon had from the crate's own table.
 */
public record CrateLootPayload(List<ItemStack> items, String tableId) implements GuidePayload {


    public CrateLootPayload {
        items = items == null ? List.of() : List.copyOf(items);
        tableId = tableId == null ? "" : tableId;
    }
    @Override
    public ResourceLocation id() {
        return new ResourceLocation(Constants.MOD_ID, "crate_loot");
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(items().size());
        for (net.minecraft.world.item.ItemStack s : items()) buf.writeItem(s);
        buf.writeUtf(tableId() == null ? "" : tableId(), 32767);
    }

    public static CrateLootPayload decode(FriendlyByteBuf buf) {
        java.util.List<net.minecraft.world.item.ItemStack> items = new java.util.ArrayList<>();
        int itemsCount = buf.readVarInt();
        if (itemsCount < 0 || itemsCount > 256) throw new IllegalArgumentException("bad list size");
        for (int i = 0; i < itemsCount; i++) items.add(buf.readItem());
        String tableId = buf.readUtf(32767);
        return new CrateLootPayload(items, tableId);
    }

}
