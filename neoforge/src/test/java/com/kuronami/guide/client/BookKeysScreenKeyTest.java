package com.kuronami.guide.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import net.minecraft.network.chat.Component;

/**
 * The screen-local shortcuts (2026-12-16): plain key codes the book's screens read themselves, so they never enter
 * the controls screen. This needs Minecraft types, so it lives here rather than in the pure-Java {@code :common:test}
 * suite (the source-level checks are in the common {@code BookKeysTest}).
 */
class BookKeysScreenKeyTest {

    @Test
    void matchesOnlyItsOwnCode() {
        BookKeys.ScreenKey key = new BookKeys.ScreenKey(GLFW.GLFW_KEY_D, "D");
        assertTrue(key.matches(GLFW.GLFW_KEY_D, 0), "the same key code matches, whatever the scan code");
        assertFalse(key.matches(GLFW.GLFW_KEY_E, 0), "another key code does not match");
        assertFalse(key.matches(-1, 0), "a negative key (no key) never matches");
    }

    @Test
    void displayNameIsTheLiteralLabel() {
        assertEquals(Component.literal("Space"), BookKeys.RECENTER.displayName());
        assertEquals(Component.literal("Delete"), BookKeys.DELETE.displayName());
    }

    @Test
    void theShortcutsAreScreenKeysAndTheViewerKeyIsTheOnlyMapping() {
        BookKeys.ScreenKey search = BookKeys.SEARCH;
        BookKeys.ScreenKey duplicate = BookKeys.DUPLICATE;
        assertTrue(search.matches(GLFW.GLFW_KEY_F, 0));
        assertTrue(duplicate.matches(GLFW.GLFW_KEY_D, 0));
        assertEquals(GLFW.GLFW_KEY_G, BookKeys.GUIDE_FROM_VIEWER.getDefaultKey().getValue(),
                "the only global mapping keeps G");
        assertEquals("key.categories.kuronami_guide", BookKeys.GUIDE_FROM_VIEWER.getCategory());
    }
}
