package com.kuronami.guide.block;

import com.kuronami.guide.giver.GiverTarget;
import com.kuronami.guide.item.ModDataComponents;
import com.kuronami.guide.server.GiverService;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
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

import java.util.List;

/**
 * A block that opens one quest or chapter, so a pack can put a quest on a wall, in a shop, or at the end of a corridor.
 * The target is stored in the block entity and copied from the item that placed it; the screen's own buttons submit
 * tasks. The server reads the target and asks the client to open it, so the block follows the same hidden and locked
 * rules as every other way into the book (2026-10-22, G3).
 */
public class QuestTaskBlock extends BaseEntityBlock {


    public QuestTaskBlock(Properties properties) {
        super(properties);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new QuestTaskBlockEntity(pos, state);
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = super.getDrops(state, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof QuestTaskBlockEntity be) {
            GiverTarget target = be.target();
            for (ItemStack drop : drops) {
                if (drop.is(asItem()) && target != null) {
                    ModDataComponents.setCustomData(drop, keyTag(
                            target.chapter() ? QuestNodeKey.CHAPTER_KEY : QuestNodeKey.KEY, target.id()));
                }
            }
        }
        return drops;
    }

    private static net.minecraft.nbt.CompoundTag keyTag(String name, String value) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putString(name, value);
        return tag;
    }

    /** Opens what this block holds for the player who clicked it. */
    private static void openFor(Level level, BlockPos pos, Player player) {
        if (level.isClientSide || !(player instanceof ServerPlayer sp)) {
            return;
        }
        GiverTarget target = level.getBlockEntity(pos) instanceof QuestTaskBlockEntity be ? be.target() : null;
        if (target == null) {
            GiverService.openDefault(sp);
        } else {
            GiverService.openTarget(sp, target);
        }
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
                                 BlockHitResult hit) {
        openFor(level, pos, player);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level.getBlockEntity(pos) instanceof QuestTaskBlockEntity be)) {
            return;
        }
        CompoundTag data = stack.getTag();
        if (data != null) {
            var tag = data;
            String chapter = tag.getString(QuestNodeKey.CHAPTER_KEY);
            if (!chapter.isEmpty()) {
                be.setTarget(GiverTarget.chapter(chapter));
            } else {
                be.setNode(QuestNodeKey.read(tag::contains, tag::getString));
            }
        }
        if (!level.isClientSide) {
            level.sendBlockUpdated(pos, state, state, 3);
        }
    }
}
