package com.kuronami.guide.server;

import net.minecraft.util.Prediction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Drops a stack at a player. Wave X2 version adapter for 26.3/26.4, where Player.drop takes a Prediction. */
public final class Drops {

    private Drops() {
    }

    public static void drop(Player player, ItemStack stack, boolean thrown) {
        player.drop(stack, thrown, Prediction.SERVER_ONLY);
    }
}
