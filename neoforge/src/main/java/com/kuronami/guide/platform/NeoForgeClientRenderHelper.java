package com.kuronami.guide.platform;

import com.kuronami.guide.platform.services.IClientRenderHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.List;

public class NeoForgeClientRenderHelper implements IClientRenderHelper {

    @Override
    public List<RenderType> blockRenderTypes(BlockState state, RandomSource random) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return fallback(state);
            }
            BakedModel model = mc.getBlockRenderer().getBlockModel(state);
            if (model == null) {
                return fallback(state);
            }
            List<RenderType> types = model.getRenderTypes(state, random, ModelData.EMPTY).asList();
            if (types == null || types.isEmpty()) {
                return fallback(state);
            }
            return types;
        } catch (RuntimeException ex) {
            return fallback(state);
        }
    }

    @Override
    public void renderBatchedBlock(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos,
                                   BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer,
                                   boolean checkSides, RandomSource random, RenderType renderType) {
        dispatcher.renderBatched(state, pos, level, pose, consumer, checkSides, random, ModelData.EMPTY, renderType);
    }

    private static List<RenderType> fallback(BlockState state) {
        return List.of(ItemBlockRenderTypes.getChunkRenderType(state));
    }
}
