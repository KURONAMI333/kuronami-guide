package com.kuronami.guide.item;

import com.kuronami.guide.server.LootCrates;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * A crate that rolls its reward table when opened (FTB Quests' {@code LootCrateItem}). Sneaking opens the whole held
 * stack; the stack carries the table id, so the name, colour and glow come from the pack's table data.
 */
public class LootCrateItem extends Item {

    public LootCrateItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        String table = stack.get(ModDataComponents.lootCrate());
        if (table == null || table.isEmpty()) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        int count = player.isShiftKeyDown() ? stack.getCount() : 1;
        if (count <= 0 || !LootCrates.open(serverPlayer, table, count)) {
            return InteractionResult.PASS;
        }
        stack.shrink(count);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8F, 0.8F + level.getRandom().nextFloat() * 0.4F);
        return InteractionResult.CONSUME;
    }
}
