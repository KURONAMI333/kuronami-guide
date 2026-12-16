package com.kuronami.guide.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Every key the book itself uses (2026-10-22, FTB Quests parity). Only the keys a player presses while playing are
 * vanilla {@link KeyMapping}s, registered so they can be rebound in the controls screen: {@link #GUIDE_FROM_VIEWER}.
 * The rest belong to the book's screens and are handled while a screen is open, so they stay out of the controls
 * screen and cannot collide with vanilla's movement and inventory keys (2026-12-16).
 *
 * <p>Modifiers are not part of a {@link ScreenKey} either, so the control keys keep the modifier the book has always
 * asked for: {@link #ctrl} for search, preferences and the editor's clipboard actions, and {@link #shift} for the
 * previous chapter.
 */
public final class BookKeys {

    private static final String CATEGORY = "key.categories.kuronami_guide";

    /** Over an item in the recipe viewer or an inventory, opens that item's guide page. Rebindable in Controls. */
    public static final KeyMapping GUIDE_FROM_VIEWER = key("guide_from_viewer", GLFW.GLFW_KEY_G);

    /** A key one of the book's screens reads in its own {@code keyPressed}: no vanilla mapping, no controls entry. */
    public record ScreenKey(int keyCode, String label) {

        public boolean matches(int key, int scan) {
            return key >= 0 && key == keyCode;
        }

        public Component displayName() {
            return Component.literal(label);
        }
    }

    public static final ScreenKey SEARCH = new ScreenKey(GLFW.GLFW_KEY_F, "F");
    /** Ctrl+this opens the search that reads every page's body, not only the tree's titles and tasks. */
    public static final ScreenKey FULL_SEARCH = new ScreenKey(GLFW.GLFW_KEY_K, "K");
    public static final ScreenKey PREFS = new ScreenKey(GLFW.GLFW_KEY_P, "P");
    public static final ScreenKey RECENTER = new ScreenKey(GLFW.GLFW_KEY_SPACE, "Space");
    public static final ScreenKey ZOOM_IN = new ScreenKey(GLFW.GLFW_KEY_EQUAL, "=");
    public static final ScreenKey ZOOM_OUT = new ScreenKey(GLFW.GLFW_KEY_MINUS, "-");
    public static final ScreenKey ZOOM_RESET = new ScreenKey(GLFW.GLFW_KEY_0, "0");
    public static final ScreenKey INFO = new ScreenKey(GLFW.GLFW_KEY_F1, "F1");
    public static final ScreenKey NEXT_CHAPTER = new ScreenKey(GLFW.GLFW_KEY_TAB, "Tab");
    public static final ScreenKey PREV_CHAPTER = new ScreenKey(GLFW.GLFW_KEY_TAB, "Tab");

    public static final ScreenKey UNDO = new ScreenKey(GLFW.GLFW_KEY_Z, "Z");
    public static final ScreenKey REDO = new ScreenKey(GLFW.GLFW_KEY_Y, "Y");
    public static final ScreenKey SELECT_ALL = new ScreenKey(GLFW.GLFW_KEY_A, "A");
    public static final ScreenKey COPY = new ScreenKey(GLFW.GLFW_KEY_C, "C");
    public static final ScreenKey PASTE = new ScreenKey(GLFW.GLFW_KEY_V, "V");
    public static final ScreenKey DUPLICATE = new ScreenKey(GLFW.GLFW_KEY_D, "D");
    public static final ScreenKey DELETE = new ScreenKey(GLFW.GLFW_KEY_DELETE, "Delete");
    public static final ScreenKey LINK = new ScreenKey(GLFW.GLFW_KEY_L, "L");

    private BookKeys() {
    }

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key.kuronami_guide." + name, com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM,
                code, CATEGORY);
    }

    /** The key, with Ctrl held (a plain press does not count). */
    public static boolean ctrl(ScreenKey mapping, int key, int scan) {
        return Screen.hasControlDown() && mapping.matches(key, scan);
    }

    /** The key, with Shift held. */
    public static boolean shift(ScreenKey mapping, int key, int scan) {
        return Screen.hasShiftDown() && mapping.matches(key, scan);
    }

    /** The key with neither Ctrl nor Shift, for actions a modifier would change. */
    public static boolean plain(ScreenKey mapping, int key, int scan) {
        return !Screen.hasControlDown() && !Screen.hasShiftDown() && mapping.matches(key, scan);
    }

    /**
     * Whether the mapping's key is down right now, in a screen as well as in the world. Vanilla updates a mapping only
     * while no screen is open, so a hold that has to work over an inventory reads the key itself. The key is resolved
     * through its saved name because {@link KeyMapping} itself does not expose it on vanilla mappings.
     */
    public static boolean down(KeyMapping mapping) {
        com.mojang.blaze3d.platform.InputConstants.Key key =
                com.mojang.blaze3d.platform.InputConstants.getKey(mapping.saveString());
        var window = net.minecraft.client.Minecraft.getInstance().getWindow();
        long handle = window == null ? 0L : window.getWindow();
        if (handle == 0L || key.getValue() < 0) {
            return mapping.isDown();
        }
        if (key.getType() == com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM) {
            return com.mojang.blaze3d.platform.InputConstants.isKeyDown(handle, key.getValue());
        }
        if (key.getType() == com.mojang.blaze3d.platform.InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(handle, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return mapping.isDown();
    }
}
