package com.kuronami.guide.server;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.CreativeModeTabs;

/**
 * Version adapter (26.4): {@code CommandSourceStack.registryAccess()} was removed;
 * {@code holderLookups()} now feeds {@code CreativeModeTabs.tryRebuildTabContents}
 * (see the mcPre264 copy).
 */
public final class CreativeTabRebuild {

    private CreativeTabRebuild() {
    }

    /** Rebuilds the creative inventory contents for this command source's features and permission level. */
    public static boolean rebuild(CommandSourceStack src) {
        return CreativeModeTabs.tryRebuildTabContents(src.getServer().getWorldData().enabledFeatures(),
                src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER), src.holderLookups());
    }
}
