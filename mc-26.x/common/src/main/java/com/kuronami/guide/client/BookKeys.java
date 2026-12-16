package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Every key the book itself uses (2026-10-22, FTB Quests parity). Only the keys a player presses while playing are
 * vanilla {@link KeyMapping}s, registered so they can be rebound in the controls screen: {@link #GUIDE_FROM_VIEWER}.
 * The rest belong to the book's screens and are handled while a screen is open, so they stay out of the controls
 * screen and cannot collide with vanilla's movement and inventory keys (2026-12-16).
 *
 * <p>Modifiers are not part of a {@link ScreenKey} either, so the control keys keep the modifier the book has always
 * asked for: {@link #ctrl} for search, preferences and the editor's clipboard actions, and {@link #shift} for the
 * previous chapter.
 *
 * <p>26.x: key codes are SDL {@code InputConstants.KEY_*} codes and the category is a {@link KeyMapping.Category}.
 * The keyboard {@code Type} enum is named differently across 26.1.2-26.4 ({@code KEYSYM} vs {@code KEYBOARD}), so
 * {@link #matchesKey} reads the resolved key's type name instead of the enum constant.
 */
public final class BookKeys {

    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("kuronami_guide", "guide"));

    /** Over an item in the recipe viewer or an inventory, opens that item's guide page. Rebindable in Controls. */
    public static final KeyMapping GUIDE_FROM_VIEWER = key("guide_from_viewer", InputConstants.KEY_G);

    /** A key one of the book's screens reads in its own {@code keyPressed}: no vanilla mapping, no controls entry. */
    public record ScreenKey(int keyCode, String label) {

        public boolean matches(int key, int scan) {
            return key >= 0 && key == keyCode;
        }

        public Component displayName() {
            return Component.literal(label);
        }
    }

    public static final ScreenKey SEARCH = new ScreenKey(InputConstants.KEY_F, "F");
    /** Ctrl+this opens the search that reads every page's body, not only the tree's titles and tasks. */
    public static final ScreenKey FULL_SEARCH = new ScreenKey(InputConstants.KEY_K, "K");
    public static final ScreenKey PREFS = new ScreenKey(InputConstants.KEY_P, "P");
    public static final ScreenKey RECENTER = new ScreenKey(InputConstants.KEY_SPACE, "Space");
    public static final ScreenKey ZOOM_IN = new ScreenKey(InputConstants.KEY_EQUALS, "=");
    public static final ScreenKey ZOOM_OUT = new ScreenKey(InputConstants.KEY_MINUS, "-");
    public static final ScreenKey ZOOM_RESET = new ScreenKey(InputConstants.KEY_0, "0");
    public static final ScreenKey INFO = new ScreenKey(InputConstants.KEY_F1, "F1");
    public static final ScreenKey NEXT_CHAPTER = new ScreenKey(InputConstants.KEY_TAB, "Tab");
    public static final ScreenKey PREV_CHAPTER = new ScreenKey(InputConstants.KEY_TAB, "Tab");

    public static final ScreenKey UNDO = new ScreenKey(InputConstants.KEY_Z, "Z");
    public static final ScreenKey REDO = new ScreenKey(InputConstants.KEY_Y, "Y");
    public static final ScreenKey SELECT_ALL = new ScreenKey(InputConstants.KEY_A, "A");
    public static final ScreenKey COPY = new ScreenKey(InputConstants.KEY_C, "C");
    public static final ScreenKey PASTE = new ScreenKey(InputConstants.KEY_V, "V");
    public static final ScreenKey DUPLICATE = new ScreenKey(InputConstants.KEY_D, "D");
    public static final ScreenKey DELETE = new ScreenKey(InputConstants.KEY_DELETE, "Delete");
    public static final ScreenKey LINK = new ScreenKey(InputConstants.KEY_L, "L");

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

    /** The key, with Ctrl held (a plain press does not count). */
    public static boolean ctrl(ScreenKey mapping, int key, int scan) {
        return GuiCompat.controlDown() && mapping.matches(key, scan);
    }

    /** The key, with Shift held. */
    public static boolean shift(ScreenKey mapping, int key, int scan) {
        return GuiCompat.shiftDown() && mapping.matches(key, scan);
    }

    /** The key with neither Ctrl nor Shift, for actions a modifier would change. */
    public static boolean plain(ScreenKey mapping, int key, int scan) {
        return !GuiCompat.controlDown() && !GuiCompat.shiftDown() && mapping.matches(key, scan);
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
