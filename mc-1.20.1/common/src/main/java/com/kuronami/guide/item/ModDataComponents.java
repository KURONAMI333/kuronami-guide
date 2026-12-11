package com.kuronami.guide.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/**
 * The loot crate's table id (the only thing a crate stack carries). On 1.21.1 this is a registered
 * {@code DataComponentType<String>}; 1.20.1 has no data components, so the id rides the stack's tag under one
 * key and the loaders no longer register anything for it.
 */
public final class ModDataComponents {

    /** The stack tag key holding the loot table id a crate rolls. */
    public static final String LOOT_CRATE_KEY = "kuronami_guide:loot_crate";

    private ModDataComponents() {
    }

    /** The table id on {@code stack}, or null when the stack carries none. */
    public static String lootCrateOf(ItemStack stack) {
        if (stack == null) {
            return null;
        }
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(LOOT_CRATE_KEY, Tag.TAG_STRING)) {
            return null;
        }
        String id = tag.getString(LOOT_CRATE_KEY);
        return id == null || id.isEmpty() ? null : id;
    }

    /** Whether {@code stack} carries a loot table id. */
    public static boolean hasLootCrate(ItemStack stack) {
        return lootCrateOf(stack) != null;
    }

    /** Puts {@code tableId} on {@code stack}; a null or empty id removes it. */
    public static void setLootCrate(ItemStack stack, String tableId) {
        if (stack == null) {
            return;
        }
        if (tableId == null || tableId.isEmpty()) {
            CompoundTag tag = stack.getTag();
            if (tag != null) {
                tag.remove(LOOT_CRATE_KEY);
            }
            return;
        }
        stack.getOrCreateTag().putString(LOOT_CRATE_KEY, tableId);
    }

    /** Replaces {@code stack}'s tag with {@code tag} (the 1.20.1 form of setting {@code CUSTOM_DATA}). */
    public static void setCustomData(ItemStack stack, CompoundTag tag) {
        if (stack != null) {
            stack.setTag(tag);
        }
    }
}
