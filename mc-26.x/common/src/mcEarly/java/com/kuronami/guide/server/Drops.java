package com.kuronami.guide.server;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Drops a stack at a player. Wave X2 version adapter for 26.1.2/26.2, where Player.drop has no Prediction parameter. */
public final class Drops {

    private Drops() {
    }

    public static void drop(Player player, ItemStack stack, boolean thrown) {
        player.drop(stack, thrown);
    }
}
