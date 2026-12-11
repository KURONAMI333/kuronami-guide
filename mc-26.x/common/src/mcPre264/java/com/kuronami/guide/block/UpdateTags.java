package com.kuronami.guide.block;

import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Version adapter (26.1.2-26.3): {@code BlockEntity.saveWithoutMetadata} takes a
 * {@code HolderLookup.Provider} there; 26.4 widened it to {@code HolderGetter.Provider}
 * (see the mc264 copy).
 */
public final class UpdateTags {

    private UpdateTags() {
    }

    /** The block entity's update tag: its saved data without the x/y/z/id metadata. */
    public static CompoundTag save(BlockEntity blockEntity, HolderGetter.Provider registries) {
        return blockEntity.saveWithoutMetadata((HolderLookup.Provider) registries);
    }
}
