package com.kuronami.questtree.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every shipped non-default theme has to carry a complete palette, and {@code paper} (2026-10-31) also carries the two
 * pictures that make it a paper surface. A missing key would silently keep the default dark colour, and a wrongly
 * sized picture would be stretched or skipped, so both are checked from the classpath the game reads.
 */
class ThemeAssetsTest {

    private static final String ASSETS = "/assets/kuronami_quest_tree/";
    private static final String PAPER = ASSETS + "themes/paper/";
    private static final java.util.List<String> THEMES = java.util.List.of("paper", "arcane", "forge", "verdant");

    private static JsonObject palette(String path) throws Exception {
        try (InputStream in = ThemeAssetsTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path + " is missing from the classpath");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void everyThemePaletteCarriesEveryKeyOfTheShippedPalette() throws Exception {
        JsonObject shipped = palette(ASSETS + "gui/palette.json");

        for (String theme : THEMES) {
            JsonObject themed = palette(ASSETS + "themes/" + theme + "/palette.json");
            for (Map.Entry<String, JsonElement> e : shipped.entrySet()) {
                assertTrue(themed.has(e.getKey()), theme + "/palette.json is missing " + e.getKey());
            }
            assertTrue(themed.has("corner_radius"), theme + "/palette.json is missing corner_radius");
        }
    }

    @Test
    void everyThemePaletteValueIsAColourOrTheRadius() throws Exception {
        for (String theme : THEMES) {
            JsonObject themed = palette(ASSETS + "themes/" + theme + "/palette.json");
            for (Map.Entry<String, JsonElement> e : themed.entrySet()) {
                if (e.getKey().equals("corner_radius")) {
                    assertEquals(1, e.getValue().getAsInt(), theme + " corners are 1 pixel");
                    continue;
                }
                String value = e.getValue().getAsString();
                assertTrue(value.matches("#(?:[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})"),
                        theme + " " + e.getKey() + " is not #RRGGBB or #AARRGGBB: " + value);
            }
        }
    }

    @Test
    void thePaperGroundIsA64PixelTilingPicture() throws Exception {
        assertPicture(PAPER + "textures/gui/ground.png", 64, 64);
    }

    @Test
    void thePaperTileFaceIsA32PixelPicture() throws Exception {
        assertPicture(PAPER + "textures/gui/patch/tile.png", 32, 32);
    }

    private static void assertPicture(String path, int width, int height) throws Exception {
        try (InputStream in = ThemeAssetsTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path + " is missing from the classpath");
            BufferedImage image = ImageIO.read(in);
            assertNotNull(image, path + " is not a readable picture");
            assertEquals(width, image.getWidth(), path + " width");
            assertEquals(height, image.getHeight(), path + " height");
        }
    }
}
