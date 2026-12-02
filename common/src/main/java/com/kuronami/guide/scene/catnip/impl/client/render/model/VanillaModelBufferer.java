// Adapted from Ponder (https://github.com/Creators-of-Create/Ponder) 1.21.1 branch, commit 43a97d7,
// neoforge/src/main/java/net/createmod/catnip/impl/client/render/model/BakedModelBuffererImpl.java and UniversalMeshEmitter.java,
// rewritten against the vanilla block renderer so that neither Flywheel nor loader model data is needed.
// Copyright (c) 2022 The Create Team. MIT License, see licenses/ponder/LICENSE.
// Parts originate from Flywheel (https://github.com/Engine-Room/Flywheel), Copyright (c) 2021-2024 Jozufozu, MIT License, see licenses/flywheel/LICENSE.
package com.kuronami.guide.scene.catnip.impl.client.render.model;

import java.util.Iterator;

import org.jetbrains.annotations.Nullable;

import com.kuronami.guide.scene.catnip.client.render.model.ShadeSeparatedBufferSource;
import com.kuronami.guide.scene.catnip.client.render.model.ShadeSeparatedResultConsumer;
import com.kuronami.guide.scene.catnip.impl.client.render.TransformingVertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Bakes the blocks of a scene into shade-separated buffers with the vanilla block renderer (one render layer per block). */
public final class VanillaModelBufferer {
	private static final ThreadLocal<Objects> OBJECTS = ThreadLocal.withInitial(Objects::new);

	private VanillaModelBufferer() {
	}

	public static void bufferModel(BakedModel model, BlockPos pos, BlockAndTintGetter level, BlockState state, @Nullable PoseStack poseStack, ShadeSeparatedBufferSource bufferSource) {
		Objects objects = OBJECTS.get();
		if (poseStack == null) {
			poseStack = objects.identityPoseStack;
		}
		long seed = state.getSeed(pos);
		RenderType renderType = ItemBlockRenderTypes.getChunkRenderType(state);
		objects.emitter.prepare(bufferSource, renderType);
		poseStack.pushPose();
		Minecraft.getInstance().getBlockRenderer().getModelRenderer()
			.tesselateBlock(level, model, state, pos, poseStack, objects.emitter, false, objects.random, seed, OverlayTexture.NO_OVERLAY);
		poseStack.popPose();
		objects.emitter.clear();
	}

	public static void bufferModel(BakedModel model, BlockPos pos, BlockAndTintGetter level, BlockState state, @Nullable PoseStack poseStack, ShadeSeparatedResultConsumer resultConsumer) {
		DefaultShadeSeparatedBufferSource bufferSource = OBJECTS.get().defaultBufferSource;
		bufferSource.prepare(resultConsumer);
		bufferModel(model, pos, level, state, poseStack, bufferSource);
		bufferSource.end();
	}

	public static void bufferBlocks(Iterator<BlockPos> posIterator, BlockAndTintGetter level, @Nullable PoseStack poseStack, boolean renderFluids, ShadeSeparatedBufferSource bufferSource) {
		Objects objects = OBJECTS.get();
		if (poseStack == null) {
			poseStack = objects.identityPoseStack;
		}
		BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
		ModelBlockRenderer blockRenderer = dispatcher.getModelRenderer();
		ModelBlockRenderer.enableCaching();

		while (posIterator.hasNext()) {
			BlockPos pos = posIterator.next();
			BlockState state = level.getBlockState(pos);

			if (renderFluids) {
				FluidState fluidState = state.getFluidState();
				if (!fluidState.isEmpty()) {
					RenderType renderType = ItemBlockRenderTypes.getRenderLayer(fluidState);
					objects.transformingWrapper.prepare(bufferSource.getBuffer(renderType, true), poseStack);
					poseStack.pushPose();
					poseStack.translate(pos.getX() - (pos.getX() & 0xF), pos.getY() - (pos.getY() & 0xF), pos.getZ() - (pos.getZ() & 0xF));
					dispatcher.renderLiquid(pos, level, objects.transformingWrapper, state, fluidState);
					poseStack.popPose();
				}
			}

			if (state.getRenderShape() == RenderShape.MODEL) {
				long seed = state.getSeed(pos);
				BakedModel model = dispatcher.getBlockModel(state);
				objects.emitter.prepare(bufferSource, ItemBlockRenderTypes.getChunkRenderType(state));
				poseStack.pushPose();
				poseStack.translate(pos.getX(), pos.getY(), pos.getZ());
				blockRenderer.tesselateBlock(level, model, state, pos, poseStack, objects.emitter, true, objects.random, seed, OverlayTexture.NO_OVERLAY);
				poseStack.popPose();
			}
		}

		ModelBlockRenderer.clearCache();
		objects.transformingWrapper.clear();
		objects.emitter.clear();
	}

	public static void bufferBlocks(Iterator<BlockPos> posIterator, BlockAndTintGetter level, @Nullable PoseStack poseStack, boolean renderFluids, ShadeSeparatedResultConsumer resultConsumer) {
		DefaultShadeSeparatedBufferSource bufferSource = OBJECTS.get().defaultBufferSource;
		bufferSource.prepare(resultConsumer);
		bufferBlocks(posIterator, level, poseStack, renderFluids, bufferSource);
		bufferSource.end();
	}

	/** Routes each baked quad to the shaded or unshaded buffer of the current layer. */
	private static final class Emitter implements VertexConsumer {
		@Nullable
		private ShadeSeparatedBufferSource bufferSource;
		@Nullable
		private RenderType layer;

		void prepare(ShadeSeparatedBufferSource bufferSource, RenderType layer) {
			this.bufferSource = bufferSource;
			this.layer = layer;
		}

		void clear() {
			bufferSource = null;
		}

		@Override
		public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float red, float green, float blue, float alpha, int light, int overlay) {
			bufferSource.getBuffer(layer, quad.isShade()).putBulkData(pose, quad, red, green, blue, alpha, light, overlay);
		}

		@Override
		public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue, float alpha, int[] lights, int overlay, boolean readExistingColor) {
			bufferSource.getBuffer(layer, quad.isShade()).putBulkData(pose, quad, brightness, red, green, blue, alpha, lights, overlay, readExistingColor);
		}

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			throw new UnsupportedOperationException("only putBulkData is supported");
		}

		@Override
		public VertexConsumer setColor(int red, int green, int blue, int alpha) {
			throw new UnsupportedOperationException("only putBulkData is supported");
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			throw new UnsupportedOperationException("only putBulkData is supported");
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			throw new UnsupportedOperationException("only putBulkData is supported");
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			throw new UnsupportedOperationException("only putBulkData is supported");
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			throw new UnsupportedOperationException("only putBulkData is supported");
		}
	}

	private static final class Objects {
		final PoseStack identityPoseStack = new PoseStack();
		final RandomSource random = RandomSource.createNewThreadLocalInstance();
		final DefaultShadeSeparatedBufferSource defaultBufferSource = new DefaultShadeSeparatedBufferSource();
		final Emitter emitter = new Emitter();
		final TransformingVertexConsumer transformingWrapper = new TransformingVertexConsumer();
	}
}
