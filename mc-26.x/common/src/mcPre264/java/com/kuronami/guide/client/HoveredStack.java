package com.kuronami.guide.client;

import com.kuronami.guide.mixin.AbstractContainerScreenAccessor;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** The item in the slot under the pointer of an inventory screen, before 26.4 removed the hoveredSlot field. */
public final class HoveredStack {

    private HoveredStack() {
    }

    public static ItemStack from(AbstractContainerScreenAccessor accessor) {
        Slot slot = accessor.kGuide$hoveredSlot();
        return slot != null && slot.hasItem() ? slot.getItem() : ItemStack.EMPTY;
    }
}
