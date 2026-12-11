package com.kuronami.guide.block;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Version adapter (26.4): {@code BlockEntity.saveWithoutMetadata} takes a
 * {@code HolderGetter.Provider} from 26.4; earlier versions take a
 * {@code HolderLookup.Provider} (see the mcPre264 copy).
 */
public final class UpdateTags {

    private UpdateTags() {
    }

    /** The block entity's update tag: its saved data without the x/y/z/id metadata. */
    public static CompoundTag save(BlockEntity blockEntity, HolderGetter.Provider registries) {
        return blockEntity.saveWithoutMetadata(registries);
    }
}
