package com.kuronami.guide.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/**
 * The screen-local shortcuts (2026-12-16): plain key codes the book's screens read themselves, so they never enter
 * the controls screen (the source-level checks are in {@link BookKeysTest}).
 */
class BookKeysScreenKeyTest {

    @Test
    void matchesOnlyItsOwnCode() {
        BookKeys.ScreenKey key = new BookKeys.ScreenKey(InputConstants.KEY_D, "D");
        assertTrue(key.matches(InputConstants.KEY_D, 0), "the same key code matches, whatever the scan code");
        assertFalse(key.matches(InputConstants.KEY_E, 0), "another key code does not match");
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
        assertTrue(search.matches(InputConstants.KEY_F, 0));
        assertTrue(duplicate.matches(InputConstants.KEY_D, 0));
        assertEquals(InputConstants.KEY_G, BookKeys.GUIDE_FROM_VIEWER.getDefaultKey().getValue(),
                "the only global mapping keeps G");
        assertEquals(Identifier.fromNamespaceAndPath("kuronami_guide", "guide"),
                BookKeys.GUIDE_FROM_VIEWER.getCategory().id());
    }
}
