package com.kuronami.guide.platform;

import com.kuronami.guide.platform.services.IClientRenderHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Fabric has no per-model render-type list, so a block draws under its one chunk render type, as vanilla does. */
public class FabricClientRenderHelper implements IClientRenderHelper {

    @Override
    public List<RenderType> blockRenderTypes(BlockState state, RandomSource random) {
        return List.of(ItemBlockRenderTypes.getChunkRenderType(state));
    }

    @Override
    public void renderBatchedBlock(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos,
                                   BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer,
                                   boolean checkSides, RandomSource random, RenderType renderType) {
        dispatcher.renderBatched(state, pos, level, pose, consumer, checkSides, random);
    }
}
