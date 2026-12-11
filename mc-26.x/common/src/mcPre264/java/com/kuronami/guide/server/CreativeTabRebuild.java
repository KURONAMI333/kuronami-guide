package com.kuronami.guide.server;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.CreativeModeTabs;

/**
 * Version adapter (26.1.2-26.3): {@code CommandSourceStack.registryAccess()} still exists
 * there and feeds {@code CreativeModeTabs.tryRebuildTabContents}; 26.4 removed it
 * (see the mc264 copy).
 */
public final class CreativeTabRebuild {

    private CreativeTabRebuild() {
    }

    /** Rebuilds the creative inventory contents for this command source's features and permission level. */
    public static boolean rebuild(CommandSourceStack src) {
        return CreativeModeTabs.tryRebuildTabContents(src.getServer().getWorldData().enabledFeatures(),
                src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER), src.registryAccess());
    }
}
