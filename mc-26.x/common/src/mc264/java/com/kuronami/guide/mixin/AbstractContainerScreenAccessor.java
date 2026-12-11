package com.kuronami.guide.mixin;

import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 26.4 shape: the hoveredSlot field is gone (slots are widgets now), so the hovered slot comes
 * through the protected getHoveredSlot() invoker instead.
 */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {

    @Invoker("getHoveredSlot")
    SlotWidget kGuide$hoveredWidget();

    @Accessor("leftPos")
    int kGuide$leftPos();

    @Accessor("topPos")
    int kGuide$topPos();

    @Accessor("imageWidth")
    int kGuide$imageWidth();

    default ItemStack kGuide$hoveredStack() {
        SlotWidget widget = kGuide$hoveredWidget();
        if (widget == null) {
            return ItemStack.EMPTY;
        }
        Slot slot = widget.slot();
        return slot != null && slot.hasItem() ? slot.getItem() : ItemStack.EMPTY;
    }
}
