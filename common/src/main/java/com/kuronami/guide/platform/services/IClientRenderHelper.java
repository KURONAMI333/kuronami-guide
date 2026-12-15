package com.kuronami.guide.platform.services;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Client-only render queries a drawn scene needs but whose answer differs per loader: a block model can carry
 * several render types (a NeoForge model JSON may name a {@code "render_type"}, and one block can span layers),
 * and batched rendering takes the layer explicitly there. Behind an interface so a dedicated server never loads
 * the client classes: the scene asks {@code ClientServices}, which falls back to the vanilla behaviour when no
 * loader implementation is present (tests, plain environments).
 */
public interface IClientRenderHelper {

    /** Every render type {@code state} draws its model quads into at {@code random}; never empty. */
    List<RenderType> blockRenderTypes(BlockState state, RandomSource random);

    /** Draws one block's model into {@code consumer} under {@code renderType}, as the loader's chunk path does. */
    void renderBatchedBlock(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos,
                            BlockAndTintGetter level, PoseStack pose, VertexConsumer consumer,
                            boolean checkSides, RandomSource random, RenderType renderType);
}
