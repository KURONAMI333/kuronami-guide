package com.kuronami.questtree.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Named look themes (2026-10-31): the default reads no theme layer, a theme sits above the mod and below a pack. */
class ThemesTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void anUnknownOrMissingIdReadsAsDefault() {
        assertEquals(Themes.DEFAULT, Themes.normalize(null));
        assertEquals(Themes.DEFAULT, Themes.normalize(""));
        assertEquals(Themes.DEFAULT, Themes.normalize("no_such_theme"));
        // an old config saved "pixel" before the theme was retired; it must never throw
        assertEquals(Themes.DEFAULT, Themes.normalize("pixel"));
        assertEquals("paper", Themes.normalize("paper"));
    }

    @Test
    void theSettingsListWrapsRound() {
        assertEquals("paper", Themes.next("default"));
        assertEquals("arcane", Themes.next("paper"));
        assertEquals("forge", Themes.next("arcane"));
        assertEquals("verdant", Themes.next("forge"));
        assertEquals("default", Themes.next("verdant"));
        assertEquals("paper", Themes.next("no_such_theme"));
        assertEquals("paper", Themes.next("pixel"));
    }

    @Test
    void knownIdsAreTheSettingsListExactly() {
        assertTrue(Themes.isKnown("default"));
        assertTrue(Themes.isKnown("paper"));
        assertTrue(Themes.isKnown("arcane"));
        assertTrue(Themes.isKnown("forge"));
        assertTrue(Themes.isKnown("verdant"));
        assertTrue(!Themes.isKnown(null));
        assertTrue(!Themes.isKnown(""));
        assertTrue(!Themes.isKnown("no_such_theme"));
        assertTrue(!Themes.isKnown("pixel"));
        assertEquals(List.of("default", "paper", "arcane", "forge", "verdant"), Themes.ids());
    }

    @Test
    void blendRgbKeepsTheBaseAlphaAndMovesOnlyRgb() {
        // Ui.blendRgb delegates here: Ui itself cannot load in the test runtime (TextContrast's class note).
        // halfway from #102030 (alpha 0x80) towards #405060 lands on #283848 with the base's alpha kept
        assertEquals(0x80283848, TextContrast.blendRgb(0x80102030, 0xFF405060, 0.5f));
        assertEquals(0x80102030, TextContrast.blendRgb(0x80102030, 0xFF405060, 0f));
        assertEquals(0x80405060, TextContrast.blendRgb(0x80102030, 0xFF405060, 1f));
        // an amount outside 0..1 clamps instead of overshooting the tint
        assertEquals(0x80102030, TextContrast.blendRgb(0x80102030, 0xFF405060, -1f));
        assertEquals(0x80405060, TextContrast.blendRgb(0x80102030, 0xFF405060, 2f));
    }

    @Test
    void theDefaultThemeNamesNoFiles() {
        assertNull(Themes.palette("default"));
        assertNull(Themes.texture("default", "shape/rsquare"));
    }

    @Test
    void aThemeNamesItsOwnPaletteAndPictures() {
        assertEquals("themes/paper/palette.json", Themes.palette("paper"));
        assertEquals("themes/paper/textures/gui/shape/rsquare.png",
                Themes.texture("paper", "shape/rsquare"));
        assertEquals("themes/arcane/palette.json", Themes.palette("arcane"));
        assertEquals("themes/forge/palette.json", Themes.palette("forge"));
        assertEquals("themes/verdant/palette.json", Themes.palette("verdant"));
    }

    @Test
    void aPackBeatsAThemeAndAThemeBeatsTheFlatId() {
        assertEquals(Themes.Layer.PACK, Themes.layer(true, true));
        assertEquals(Themes.Layer.PACK, Themes.layer(true, false));
        assertEquals(Themes.Layer.THEME, Themes.layer(false, true));
        assertEquals(Themes.Layer.FLAT, Themes.layer(false, false));
    }

    @Test
    void thePaletteLayersAreModThenThemeThenPack() {
        JsonObject mod = json("""
                {"text": "#111111", "ground": "#222222"}
                """);
        JsonObject theme = json("""
                {"text": "#333333", "accent": "#444444"}
                """);
        JsonObject pack = json("""
                {"ground": "#555555"}
                """);

        JsonObject o = Themes.resolve(mod, "paper", theme, pack);

        assertEquals("#333333", o.get("text").getAsString());
        assertEquals("#555555", o.get("ground").getAsString());
        assertEquals("#444444", o.get("accent").getAsString());
    }

    @Test
    void theDefaultThemeSkipsTheThemeLayer() {
        JsonObject mod = json("""
                {"text": "#111111"}
                """);
        JsonObject theme = json("""
                {"text": "#333333"}
                """);

        JsonObject o = Themes.resolve(mod, "default", theme, null);

        assertEquals("#111111", o.get("text").getAsString());
    }

    @Test
    void aStackOfOnlyTheBuiltinHasNoPackLayer() {
        assertTrue(Themes.packResourceId(List.of("mod/kuronami_quest_tree"), "mod/kuronami_quest_tree").isEmpty());
    }

    @Test
    void aPackOnTopOfTheBuiltinIsThePackLayer() {
        assertEquals(Optional.of("file/mypack.zip"),
                Themes.packResourceId(List.of("mod/kuronami_quest_tree", "file/mypack.zip"), "mod/kuronami_quest_tree"));
    }

    @Test
    void anEmptyStackHasNoPackLayer() {
        assertTrue(Themes.packResourceId(List.of(), "mod/kuronami_quest_tree").isEmpty());
    }

    @Test
    void aMissingLayerChangesNothing() {
        JsonObject mod = json("""
                {"text": "#111111"}
                """);

        JsonObject o = Themes.resolve(mod, "paper", null, null);

        assertEquals("#111111", o.get("text").getAsString());
    }
}
