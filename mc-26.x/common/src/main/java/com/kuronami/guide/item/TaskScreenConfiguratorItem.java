package com.kuronami.guide.item;

import java.util.function.Consumer;

import net.minecraft.world.item.component.TooltipDisplay;

import com.kuronami.guide.server.TaskScreenService;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

import java.util.List;

/**
 * Links a task to a screen (2026-10-22, FTB Quests' configurator). Using it on a screen opens the same task picker as
 * an empty hand; the server checks that the player owns the screen or is in the owner's team.
 */
public class TaskScreenConfiguratorItem extends Item {

    public TaskScreenConfiguratorItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            TaskScreenService.requestOpen(player, context.getClickedPos());
        }
        return context.getLevel().isClientSide() ? InteractionResult.SUCCESS : InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltip, flag);
        tooltip.accept(Component.translatable("item.kuronami_guide.task_screen_configurator.desc")
                .withStyle(ChatFormatting.GRAY));
    }
}
