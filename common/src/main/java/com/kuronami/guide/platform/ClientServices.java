package com.kuronami.guide.platform;

import com.kuronami.guide.Constants;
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
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/**
 * The loader's {@link IClientRenderHelper}, found through {@link ServiceLoader} like {@link Services}. Where no
 * implementation is registered (unit tests, other environments) the vanilla behaviour stands in: one chunk
 * render type per block and the seven-argument batched render.
 */
public final class ClientServices {

    public static final IClientRenderHelper CLIENT_RENDER = load();

    private ClientServices() {
    }

    private static IClientRenderHelper load() {
        try {
            IClientRenderHelper loaded = ServiceLoader.load(IClientRenderHelper.class).findFirst().orElse(null);
            if (loaded != null) {
                Constants.LOG.debug("Loaded {} for service {}", loaded, IClientRenderHelper.class);
                return loaded;
            }
        } catch (RuntimeException | ServiceConfigurationError ex) {
            Constants.LOG.debug("No client render helper registered ({}); using the vanilla defaults", ex.toString());
        }
        return new VanillaClientRenderHelper();
    }

    /** The vanilla stand-in: a block's chunk render type, and its batched render without an explicit layer. */
    static final class VanillaClientRenderHelper implements IClientRenderHelper {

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
}
