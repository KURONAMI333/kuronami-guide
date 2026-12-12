package com.kuronami.guide.client;

import com.kuronami.guide.mixin.AbstractContainerScreenAccessor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** The item in the slot under the pointer of an inventory screen; from 26.4 the hovered slot is a widget. */
public final class HoveredStack {

    private HoveredStack() {
    }

    public static ItemStack from(AbstractContainerScreenAccessor accessor) {
        SlotWidget widget = accessor.kGuide$hoveredWidget();
        if (widget == null) {
            return ItemStack.EMPTY;
        }
        Slot slot = widget.slot();
        return slot != null && slot.hasItem() ? slot.getItem() : ItemStack.EMPTY;
    }
}
