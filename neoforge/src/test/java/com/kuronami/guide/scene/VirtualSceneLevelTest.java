package com.kuronami.guide.scene;

import com.kuronami.guide.McBootstrap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The stage's block entities: created for entity blocks, filed with their structure NBT, and cut by layers. */
class VirtualSceneLevelTest {

    @BeforeAll
    static void bootstrap() {
        McBootstrap.ensure();
    }

    private static void ready() {
    }

    @Test
    void anEntityBlockGetsABlockEntityAndALayerCutHidesIt() {
        ready();
        VirtualSceneLevel level = new VirtualSceneLevel();
        BlockPos pos = new BlockPos(1, 5, 2);
        level.put(pos, Blocks.CHEST.defaultBlockState());
        assertNotNull(level.getBlockEntity(pos));
        assertTrue(level.blockEntities().containsKey(pos));
        level.setVisibleMaxY(4);
        assertNull(level.getBlockEntity(pos), "above the layer cut the entity reads as absent");
        level.showAllLayers();
        assertNotNull(level.getBlockEntity(pos));
        level.put(pos, Blocks.AIR.defaultBlockState());
        assertNull(level.getBlockEntity(pos), "clearing the cell clears its entity");
        assertTrue(level.blockEntities().isEmpty());
    }

    @Test
    void aPlainBlockHasNoBlockEntity() {
        ready();
        VirtualSceneLevel level = new VirtualSceneLevel();
        BlockPos pos = new BlockPos(0, 0, 0);
        level.put(pos, Blocks.STONE.defaultBlockState());
        assertNull(level.getBlockEntity(pos));
        assertTrue(level.blockEntities().isEmpty());
    }

    @Test
    void structureNbtIsFiledForItsBlockEntity() {
        ready();
        CompoundTag paletteEntry = new CompoundTag();
        paletteEntry.putString("Name", "minecraft:chest");
        ListTag palette = new ListTag();
        palette.add(paletteEntry);
        CompoundTag blockEntry = new CompoundTag();
        blockEntry.putIntArray("pos", new int[] {3, 1, 4});
        blockEntry.putInt("state", 0);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", "minecraft:chest");
        blockEntry.put("nbt", nbt);
        ListTag blocks = new ListTag();
        blocks.add(blockEntry);
        CompoundTag root = new CompoundTag();
        root.put("palette", palette);
        root.put("blocks", blocks);
        VirtualSceneLevel level = new VirtualSceneLevel();
        assertEquals(1, level.putStructure(root));
        BlockPos pos = new BlockPos(3, 1, 4);
        assertNotNull(level.getBlockEntity(pos));
        assertEquals(nbt, level.blockEntityTags().get(pos));
    }
}
