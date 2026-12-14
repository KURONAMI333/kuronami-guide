package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lv.1 palette isolation: applying book A, then book B, then no book must swap every colour exactly, with nothing
 * of the previous book left behind.
 */
class BookPaletteIsolationTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static int[] colours() {
        return Ui.COLOR_SLOTS.stream().mapToInt(s -> s.get().getAsInt()).toArray();
    }

    @Test
    void switchingBooksSwapsEveryColourAndNullRestoresThePlayerLook() {
        Ui.applyBookLook((ClientModel.BookMeta) null);
        int[] baseline = colours();
        int baselineCorner = Ui.CORNER;

        ClientModel.BookMeta blue = ClientModel.bookMeta("mod_a:guide", json("""
                {"palette": {"colors": {"panel": "#FF0000FF", "ground": "#FF000080",
                                        "accent": "#FF3399FF"}, "corner_radius": 4, "pixel_style": true}}
                """), "Blue");
        Ui.applyBookLook(blue);
        assertEquals(0xFF0000FF, Ui.PANEL);
        assertEquals(0xFF000080, Ui.GROUND);
        assertEquals(0xFF3399FF, Ui.ACCENT);
        assertEquals(4, Ui.CORNER);
        assertTrue(Ui.PIXEL);
        int[] blueColours = colours();

        ClientModel.BookMeta red = ClientModel.bookMeta("mod_b:guide", json("""
                {"palette": {"colors": {"panel": "#FFFF0000", "ground": "#FF800000",
                                        "accent": "#FFFF3333"}, "corner_radius": 0, "pixel_style": false}}
                """), "Red");
        Ui.applyBookLook(red);
        assertEquals(0xFFFF0000, Ui.PANEL);
        assertEquals(0xFF800000, Ui.GROUND);
        assertEquals(0xFFFF3333, Ui.ACCENT);
        assertEquals(0, Ui.CORNER);
        assertFalse(Ui.PIXEL);
        int[] redColours = colours();
        for (int i = 0; i < blueColours.length; i++) {
            if (blueColours[i] != baseline[i]) {
                assertNotEquals(blueColours[i], redColours[i], Ui.COLOR_SLOTS.get(i).name());
            }
        }

        Ui.applyBookLook((ClientModel.BookMeta) null);
        assertArrayEquals(baseline, colours());
        assertEquals(baselineCorner, Ui.CORNER);
        assertFalse(Ui.PIXEL);
    }

    @Test
    void aSecondBookOnTheSameThemeStillSwapsItsPalette() {
        ClientModel.BookMeta blue = ClientModel.bookMeta("mod_a:guide", json("""
                {"theme": "dark", "palette": {"colors": {"panel": "#FF0000FF"}}}
                """), "Blue");
        ClientModel.BookMeta red = ClientModel.bookMeta("mod_b:guide", json("""
                {"theme": "dark", "palette": {"colors": {"panel": "#FFFF0000"}}}
                """), "Red");
        Ui.applyBookLook(blue);
        assertEquals(0xFF0000FF, Ui.PANEL);
        // the same theme name must not memo-hit the first book's palette
        Ui.applyBookLook(red);
        assertEquals(0xFFFF0000, Ui.PANEL);
        Ui.applyBookLook((ClientModel.BookMeta) null);
    }
}
