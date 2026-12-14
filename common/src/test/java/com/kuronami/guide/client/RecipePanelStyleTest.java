package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The recipe panel's string rules: colours, the native/clear words, texture order and the per-book stack. */
class RecipePanelStyleTest {

    private static final int FALLBACK_PANEL = 0xFF112233;
    private static final int FALLBACK_EDGE = 0x44AABBCC;

    private static ClientModel.BookMeta book(String panel, String edge, String texture) {
        return new ClientModel.BookMeta("test:main", "T", null, null, null, null, null, null, null, null, null,
                null, Map.of(), panel, edge, texture);
    }

    @Test
    void coloursParseWithOrWithoutTheHash() {
        assertEquals(0xFFFF0000, RecipePanelStyle.parseColor("#FF0000"));
        assertEquals(0x80FF0000, RecipePanelStyle.parseColor("#80FF0000"));
        assertEquals(0xFFFF0000, RecipePanelStyle.parseColor("FF0000"));
        assertEquals(0x80FF0000, RecipePanelStyle.parseColor(" 80ff0000 "));
        assertNull(RecipePanelStyle.parseColor(null));
        assertNull(RecipePanelStyle.parseColor(""));
        assertNull(RecipePanelStyle.parseColor("#FFF"));
        assertNull(RecipePanelStyle.parseColor("#GGGGGG"));
        assertNull(RecipePanelStyle.parseColor("native"));
    }

    @Test
    void aPanelIsNativeClearColouredOrTheFallback() {
        assertTrue(RecipePanelStyle.isNative("native"));
        assertTrue(RecipePanelStyle.isNative("VIEWER"));
        assertFalse(RecipePanelStyle.isNative("transparent"));
        assertFalse(RecipePanelStyle.isNative(null));

        assertEquals(0x00000000, RecipePanelStyle.panelColor("transparent", FALLBACK_PANEL));
        assertEquals(0x00000000, RecipePanelStyle.panelColor("NONE", FALLBACK_PANEL));
        assertEquals(0xCC123456, RecipePanelStyle.panelColor("#CC123456", FALLBACK_PANEL));
        assertEquals(FALLBACK_PANEL, RecipePanelStyle.panelColor(null, FALLBACK_PANEL));
        assertEquals(FALLBACK_PANEL, RecipePanelStyle.panelColor("", FALLBACK_PANEL));
        assertEquals(FALLBACK_PANEL, RecipePanelStyle.panelColor("not a colour", FALLBACK_PANEL));
        assertEquals(FALLBACK_PANEL, RecipePanelStyle.panelColor("native", FALLBACK_PANEL));
    }

    @Test
    void aClearedPanelDropsTheEdgeUnlessOneIsNamed() {
        assertEquals(0x00000000, RecipePanelStyle.edgeColor(null, "transparent", FALLBACK_EDGE));
        assertEquals(0x00000000, RecipePanelStyle.edgeColor("transparent", "none", FALLBACK_EDGE));
        assertEquals(0x00000000, RecipePanelStyle.edgeColor("none", null, FALLBACK_EDGE));
        assertEquals(0x00000000, RecipePanelStyle.edgeColor("transparent", " ", FALLBACK_EDGE));
        assertEquals(0xFF00FF00, RecipePanelStyle.edgeColor("transparent", "#00FF00", FALLBACK_EDGE));
        assertEquals(FALLBACK_EDGE, RecipePanelStyle.edgeColor(null, null, FALLBACK_EDGE));
        assertEquals(FALLBACK_EDGE, RecipePanelStyle.edgeColor("#123456", null, FALLBACK_EDGE));
        assertEquals(FALLBACK_EDGE, RecipePanelStyle.edgeColor(null, "bogus", FALLBACK_EDGE));
    }

    @Test
    void theBooksTextureComesBeforeTheThemeAndTheMods() {
        assertEquals("mypack:textures/gui/panel.png", RecipePanelStyle.texturePath("mypack:gui/panel"));
        assertEquals("mypack:gui/panel.png", RecipePanelStyle.texturePath("mypack:gui/panel.png"));
        assertEquals("kuronami_guide:textures/gui/panel.png", RecipePanelStyle.texturePath("gui/panel"));
        assertNull(RecipePanelStyle.texturePath(null));
        assertNull(RecipePanelStyle.texturePath(" "));

        assertEquals(List.of("mypack:textures/gui/panel.png",
                        "kuronami_guide:themes/paper/textures/gui/recipe_panel.png",
                        "kuronami_guide:textures/gui/recipe_panel.png"),
                RecipePanelStyle.textureCandidates("mypack:gui/panel", "paper"));
        assertEquals(List.of("kuronami_guide:textures/gui/recipe_panel.png"),
                RecipePanelStyle.textureCandidates(null, "default"));
        assertEquals(List.of("mypack:textures/gui/panel.png",
                        "kuronami_guide:textures/gui/recipe_panel.png"),
                RecipePanelStyle.textureCandidates("mypack:gui/panel", "no_such_theme"));
    }

    @Test
    void aResourceReloadClearsTheTextureCacheSafely() {
        RecipePanelStyle.onResourceReload();
        RecipePanelStyle.onResourceReload();
    }

    @Test
    void theBookStackReturnsToTheOuterBook() {
        ClientModel.BookMeta outer = book("#111111", null, null);
        ClientModel.BookMeta inner = book("native", "#222222", "mypack:gui/panel");
        assertNull(RecipePanelStyle.currentBook());
        RecipePanelStyle.pushBook(outer);
        assertSame(outer, RecipePanelStyle.currentBook());
        RecipePanelStyle.pushBook(inner);
        assertSame(inner, RecipePanelStyle.currentBook());
        RecipePanelStyle.popBook();
        assertSame(outer, RecipePanelStyle.currentBook());
        RecipePanelStyle.popBook();
        assertNull(RecipePanelStyle.currentBook());
        RecipePanelStyle.popBook();
        assertNull(RecipePanelStyle.currentBook());
    }
}
