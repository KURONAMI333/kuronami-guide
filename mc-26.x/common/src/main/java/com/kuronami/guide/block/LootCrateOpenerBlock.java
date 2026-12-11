package com.kuronami.guide.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Opens loot crates for the player who placed it. Items come out of the front; the owner must be online, so a machine
 * cannot drain crates for someone who is away.
 */
public class LootCrateOpenerBlock extends BaseEntityBlock {

    // Wave X2: BaseEntityBlock.codec() is abstract on 26.1.2/26.2 and removed in 26.3;
    // this plain method satisfies the early versions (real codec from BlockCodecs)
    // and is inert on 26.3+.
    public LootCrateOpenerBlock(Properties properties) {
        super(properties);
    }

    protected MapCodec<? extends BaseEntityBlock> codec() {
        return BlockCodecs.LOOT_CRATE_OPENER;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LootCrateOpenerBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof Player player && level.getBlockEntity(pos) instanceof LootCrateOpenerBlockEntity opener) {
            opener.setOwner(player.getUUID());
        }
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = super.getDrops(state, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof LootCrateOpenerBlockEntity opener) {
            drops.addAll(opener.takeOutputs());
        }
        return drops;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof LootCrateOpenerBlockEntity opener) {
            player.sendOverlayMessage(Component.translatable(
                    "block.kuronami_guide.loot_crate_opener.stored", opener.stored()));
        }
        return InteractionResult.SUCCESS;
    }
}
