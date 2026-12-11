package com.kuronami.guide.server;

import com.kuronami.guide.Constants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;

/** Runs a command as the player (position, @s) with a given permission level. */
final class ServerCommands {

    private ServerCommands() {
    }

    /** Returns the command's result (0 when it failed or was rejected). */
    static int run(ServerPlayer player, String command, int permission, boolean silent) {
        CommandSourceStack src = player.createCommandSourceStack().withPermission(switch (Math.max(0, Math.min(4, permission))) {
            case 4 -> LevelBasedPermissionSet.OWNER;
            case 3 -> LevelBasedPermissionSet.ADMIN;
            case 2 -> LevelBasedPermissionSet.GAMEMASTER;
            case 1 -> LevelBasedPermissionSet.MODERATOR;
            default -> LevelBasedPermissionSet.ALL;
        });
        if (silent) {
            src = src.withSuppressedOutput();
        }
        int[] result = {0};
        src = src.withCallback((ok, value) -> result[0] = ok ? value : 0);
        try {
            player.level().getServer().getCommands().performPrefixedCommand(src, command);
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Command '{}' failed: {}", command, ex.toString());
            return 0;
        }
        return result[0];
    }
}
