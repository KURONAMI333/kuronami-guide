package com.kuronami.guide.server;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;

/**
 * Version adapter for {@code requires}: 26.4 rejects plain predicates when the command tree is converted
 * ({@code CommandBox.convertNodePermissionCheck}) and only accepts a {@code PermissionProviderCheck}.
 */
public final class Require {

    private Require() {
    }

    public static PermissionProviderCheck<CommandSourceStack> permission(Permission check) {
        return Commands.hasPermission(new PermissionCheck.Require(check));
    }
}
