package com.kuronami.guide.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The slot under the pointer in an inventory screen, so the open key over an item can open the quest that wants it. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {

    @Accessor("hoveredSlot")
    Slot kGuide$hoveredSlot();

    @Accessor("leftPos")
    int kGuide$leftPos();

    @Accessor("topPos")
    int kGuide$topPos();

    @Accessor("imageWidth")
    int kGuide$imageWidth();

    default ItemStack kGuide$hoveredStack() {
        Slot slot = kGuide$hoveredSlot();
        return slot != null && slot.hasItem() ? slot.getItem() : ItemStack.EMPTY;
    }
}
