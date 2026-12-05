package com.kuronami.questtree.client.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The optional external Ponder viewer, reached without a compile-time dependency: every lookup is a reflective
 * string resolved once and cached, and every failure (not installed, entry point moved, linkage error) leaves
 * the bridge closed and the button unshown. {@link #canOpen(ItemStack)} is true only when an entry point that
 * opens a scene by id actually resolved; the class being present is never enough on its own. The scene id asked
 * for is the item's own id, so an item with no scene registered over there simply does nothing.
 */
public final class PonderBridge {

    private static final Logger LOG = LogUtils.getLogger();
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    /** Classes that may carry the scene-opening entry point, in the order they are tried. */
    private static final String[] ENTRY_CLASSES = {
            "net.createmod.ponder.PonderUI",
            "net.createmod.ponder.ui.PonderUI",
            "net.createmod.ponder.Ponder",
    };

    /** Entry point names that open a scene by its id. */
    private static final String[] ENTRY_METHODS = {
            "openScene", "showScene", "displayScene", "open",
    };

    private static volatile Boolean presentCache;
    private static volatile Method openMethod;
    private static volatile boolean resolved;

    private PonderBridge() {
    }

    /** Whether an external Ponder is on the classpath at all. Resolved once and cached. */
    public static boolean present() {
        resolve();
        return Boolean.TRUE.equals(presentCache);
    }

    /** Whether a scene for this item can be opened: Ponder is there and an entry point resolved for it. */
    public static boolean canOpen(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        resolve();
        return openMethod != null;
    }

    /** Opens the scene registered for this item's id, if the bridge resolved an entry point for it. */
    public static boolean open(ItemStack stack) {
        if (!canOpen(stack)) {
            return false;
        }
        try {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null) {
                return false;
            }
            Object argument = openMethod.getParameterTypes()[0] == String.class ? id.toString() : id;
            openMethod.invoke(null, argument);
            return true;
        } catch (Throwable ex) {
            if (WARNED.compareAndSet(false, true)) {
                LOG.warn("External Ponder is present but its scene could not be opened", ex);
            }
            return false;
        }
    }

    private static void resolve() {
        if (resolved) {
            return;
        }
        synchronized (PonderBridge.class) {
            if (resolved) {
                return;
            }
            Method found = null;
            boolean present = false;
            try {
                for (String className : ENTRY_CLASSES) {
                    Class<?> type;
                    try {
                        type = Class.forName(className);
                    } catch (Throwable ignored) {
                        continue;
                    }
                    present = true;
                    if (found == null) {
                        found = entryPoint(type);
                    }
                }
                if (!present) {
                    try {
                        Class.forName("net.createmod.ponder.Ponder");
                        present = true;
                    } catch (Throwable ignored) {
                        present = false;
                    }
                }
            } catch (Throwable ignored) {
                present = false;
                found = null;
            }
            presentCache = present;
            openMethod = found;
            resolved = true;
        }
    }

    /** The first static scene-opening method of {@code type} taking one id argument, or null. */
    private static Method entryPoint(Class<?> type) {
        for (String name : ENTRY_METHODS) {
            for (Class<?> parameter : new Class<?>[]{ResourceLocation.class, String.class}) {
                try {
                    Method method = type.getMethod(name, parameter);
                    if (Modifier.isStatic(method.getModifiers())) {
                        return method;
                    }
                } catch (Throwable ignored) {
                    // try the next name / parameter shape
                }
            }
        }
        return null;
    }
}
