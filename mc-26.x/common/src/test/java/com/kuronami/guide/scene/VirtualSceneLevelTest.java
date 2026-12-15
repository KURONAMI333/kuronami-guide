package com.kuronami.guide.scene;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The stage's visible range: blocks outside it read as air (the 26.x stage keeps no block entities). */
class VirtualSceneLevelTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aVisibleRangeHidesBlocksBelowAndAboveIt() {
        VirtualSceneLevel level = new VirtualSceneLevel();
        BlockPos low = new BlockPos(0, 1, 0);
        BlockPos mid = new BlockPos(0, 2, 0);
        BlockPos high = new BlockPos(0, 3, 0);
        level.put(low, Blocks.STONE.defaultBlockState());
        level.put(mid, Blocks.CHEST.defaultBlockState());
        level.put(high, Blocks.STONE.defaultBlockState());
        level.setVisibleYRange(2, 2);
        assertEquals(Blocks.AIR, level.getBlockState(low).getBlock(), "below the range reads as air");
        assertEquals(Blocks.CHEST, level.getBlockState(mid).getBlock());
        assertEquals(Blocks.AIR, level.getBlockState(high).getBlock(), "above the range reads as air");
        assertNull(level.getBlockEntity(high), "outside the range no block entity is handed out");
        assertNull(level.getBlockEntity(mid));
        level.showAllLayers();
        assertEquals(Blocks.STONE, level.getBlockState(low).getBlock());
        assertEquals(Integer.MIN_VALUE, level.visibleMinY());
    }

    @Test
    void aPlainBlockReadsBackAndAirClearsIt() {
        VirtualSceneLevel level = new VirtualSceneLevel();
        BlockPos pos = new BlockPos(0, 0, 0);
        level.put(pos, Blocks.STONE.defaultBlockState());
        assertEquals(Blocks.STONE, level.getBlockState(pos).getBlock());
        assertNull(level.getBlockEntity(pos));
        level.put(pos, Blocks.AIR.defaultBlockState());
        assertEquals(Blocks.AIR, level.getBlockState(pos).getBlock());
        assertEquals(0, level.blocks().size());
    }

    @Test
    void structureBlocksArePlacedOnTheStage() {
        CompoundTag paletteEntry = new CompoundTag();
        paletteEntry.putString("Name", "minecraft:chest");
        ListTag palette = new ListTag();
        palette.add(paletteEntry);
        CompoundTag blockEntry = new CompoundTag();
        blockEntry.putIntArray("pos", new int[] {3, 1, 4});
        blockEntry.putInt("state", 0);
        ListTag blocks = new ListTag();
        blocks.add(blockEntry);
        CompoundTag root = new CompoundTag();
        root.put("palette", palette);
        root.put("blocks", blocks);
        VirtualSceneLevel level = new VirtualSceneLevel();
        assertEquals(1, level.putStructure(root));
        assertEquals(Blocks.CHEST, level.getBlockState(new BlockPos(3, 1, 4)).getBlock());
    }
}
