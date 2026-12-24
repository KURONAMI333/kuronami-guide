package com.kuronami.guide.server;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.Permission;

import java.util.function.Predicate;

/**
 * Version adapter for {@code requires}: 26.1.2-26.3 accept any predicate. The {@code mc264} copy returns
 * a {@code PermissionProviderCheck}, which 26.4 demands when the command tree is converted.
 */
public final class Require {

    private Require() {
    }

    public static Predicate<CommandSourceStack> permission(Permission check) {
        return s -> s.permissions().hasPermission(check);
    }
}
