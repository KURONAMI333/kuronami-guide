package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/**
 * Every key the book itself uses, registered so the player can rebind it in vanilla's controls screen (2026-10-22,
 * FTB Quests parity). Modifiers are not part of a vanilla {@link KeyMapping}, so the control keys keep the modifier
 * the book has always asked for: {@link #ctrl} for search, preferences and the editor's clipboard actions, and
 * {@link #shift} for the previous chapter. Rebind the letter and the modifier stays the same.
 *
 * <p>Wave X3A (26.x): GLFW key codes became SDL {@code InputConstants.KEY_*} codes and the category string became an
 * {@link KeyMapping.Category}. The keyboard {@code Type} enum is named differently across 26.1.2-26.4
 * ({@code KEYSYM} vs {@code KEYBOARD}), so matching reads the resolved key's type name instead of the enum constant.
 */
public final class BookKeys {

    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("kuronami_guide", "guide"));

    public static final KeyMapping SEARCH = key("search", InputConstants.KEY_F);
    /** Ctrl+this opens the search that reads every page's body, not only the tree's titles and tasks. */
    public static final KeyMapping FULL_SEARCH = key("full_search", InputConstants.KEY_K);
    public static final KeyMapping PREFS = key("prefs", InputConstants.KEY_P);
    public static final KeyMapping RECENTER = key("recenter", InputConstants.KEY_SPACE);
    public static final KeyMapping ZOOM_IN = key("zoom_in", InputConstants.KEY_EQUALS);
    public static final KeyMapping ZOOM_OUT = key("zoom_out", InputConstants.KEY_MINUS);
    public static final KeyMapping ZOOM_RESET = key("zoom_reset", InputConstants.KEY_0);
    public static final KeyMapping INFO = key("info", InputConstants.KEY_F1);
    /** Over an item in the recipe viewer or an inventory, opens that item's guide page. Rebindable in Controls. */
    public static final KeyMapping GUIDE_FROM_VIEWER = key("guide_from_viewer", InputConstants.KEY_G);
    public static final KeyMapping NEXT_CHAPTER = key("next_chapter", InputConstants.KEY_TAB);
    public static final KeyMapping PREV_CHAPTER = key("prev_chapter", InputConstants.KEY_TAB);

    public static final KeyMapping UNDO = key("editor_undo", InputConstants.KEY_Z);
    public static final KeyMapping REDO = key("editor_redo", InputConstants.KEY_Y);
    public static final KeyMapping SELECT_ALL = key("editor_select_all", InputConstants.KEY_A);
    public static final KeyMapping COPY = key("editor_copy", InputConstants.KEY_C);
    public static final KeyMapping PASTE = key("editor_paste", InputConstants.KEY_V);
    public static final KeyMapping DUPLICATE = key("editor_duplicate", InputConstants.KEY_D);
    public static final KeyMapping DELETE = key("editor_delete", InputConstants.KEY_DELETE);
    public static final KeyMapping LINK = key("editor_link", InputConstants.KEY_L);

    private BookKeys() {
    }

    private static KeyMapping key(String name, int code) {
        return new KeyMapping("key.kuronami_guide." + name, code, CATEGORY);
    }

    /**
     * Whether an event's key/scan pair matches the mapping. 26.x has no {@code matches(int, int)}: a keysym-bound
     * mapping compares against the key code, a scancode-bound one (unknown keysym) against the scan code, mirroring
     * what {@code KeyMapping.matches(KeyEvent)} does per version. The type enum's name differs across versions, so
     * it is compared as a string.
     */
    public static boolean matchesKey(KeyMapping mapping, int key, int scan) {
        InputConstants.Key resolved = InputConstants.getKey(mapping.saveString());
        if (resolved.getValue() < 0) {
            return false;
        }
        if ("SCANCODE".equals(resolved.getType().name())) {
            return resolved.getValue() == scan;
        }
        if ("MOUSE".equals(resolved.getType().name())) {
            return false;
        }
        return key >= 0 && resolved.getValue() == key;
    }

    /** The mapping's key, with Ctrl held (a plain press does not count). */
    public static boolean ctrl(KeyMapping mapping, int key, int scan) {
        return GuiCompat.controlDown() && matchesKey(mapping, key, scan);
    }

    /** The mapping's key, with Shift held. */
    public static boolean shift(KeyMapping mapping, int key, int scan) {
        return GuiCompat.shiftDown() && matchesKey(mapping, key, scan);
    }

    /** The mapping's key with neither Ctrl nor Shift, for actions a modifier would change. */
    public static boolean plain(KeyMapping mapping, int key, int scan) {
        return !GuiCompat.controlDown() && !GuiCompat.shiftDown() && matchesKey(mapping, key, scan);
    }

    /**
     * Whether the mapping's key is down right now, in a screen as well as in the world. Vanilla updates a mapping only
     * while no screen is open, so a hold that has to work over an inventory reads the key itself. The key is resolved
     * through its saved name because {@link KeyMapping} itself does not expose it on vanilla mappings. A mouse-bound
     * mapping (a rebind the book never ships) falls back to {@link KeyMapping#isDown()} in 26.x, where the GLFW
     * mouse poll no longer exists.
     */
    public static boolean down(KeyMapping mapping) {
        InputConstants.Key key = InputConstants.getKey(mapping.saveString());
        if (key.getValue() < 0) {
            return mapping.isDown();
        }
        String type = key.getType().name();
        if ("KEYSYM".equals(type) || "KEYBOARD".equals(type)) {
            return GuiCompat.keyDown(key.getValue());
        }
        return mapping.isDown();
    }
}
