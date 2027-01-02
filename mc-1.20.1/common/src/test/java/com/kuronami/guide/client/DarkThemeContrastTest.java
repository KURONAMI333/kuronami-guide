package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that every built-in dark theme palette meets the v3.0.0 WCAG readability targets:
 * body text >= 7.0:1, muted & heading text >= 4.5:1, dim text >= 3.8:1 against its panel surface.
 */
final class DarkThemeContrastTest {

    private static final List<String> DARK_PALETTES = List.of(
            "assets/kuronami_guide/gui/palette.json",
            "assets/kuronami_guide/themes/forge/palette.json",
            "assets/kuronami_guide/themes/arcane/palette.json",
            "assets/kuronami_guide/themes/verdant/palette.json"
    );

    @Test
    void allDarkThemePalettesMeetHighContrastTargets() throws Exception {
        ClassLoader cl = DarkThemeContrastTest.class.getClassLoader();
        for (String path : DARK_PALETTES) {
            try (InputStream in = cl.getResourceAsStream(path)) {
                assertNotNull(in, "palette resource missing: " + path);
                JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                int panel = parseHex(json.get("panel").getAsString());
                int panelOpaque = 0xFF000000 | (panel & 0xFFFFFF);
                int text = parseHex(json.get("text").getAsString());
                int muted = parseHex(json.get("text_muted").getAsString());
                int dim = parseHex(json.get("text_dim").getAsString());
                int heading = parseHex(json.get("page_heading").getAsString());

                double bodyRatio = TextContrast.contrast(text, panelOpaque);
                double mutedRatio = TextContrast.contrast(muted, panelOpaque);
                double dimRatio = TextContrast.contrast(dim, panelOpaque);
                double headingRatio = TextContrast.contrast(heading, panelOpaque);

                assertTrue(bodyRatio >= 7.0,
                        path + " body contrast < 7.0: " + String.format("%.2f", bodyRatio));
                assertTrue(mutedRatio >= 4.5,
                        path + " text_muted contrast < 4.5: " + String.format("%.2f", mutedRatio));
                assertTrue(dimRatio >= 3.8,
                        path + " text_dim contrast < 3.8: " + String.format("%.2f", dimRatio));
                assertTrue(headingRatio >= 4.5,
                        path + " page_heading contrast < 4.5: " + String.format("%.2f", headingRatio));
            }
        }
    }

    private static int parseHex(String raw) {
        String s = raw.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        long v = Long.parseLong(s, 16);
        return (int) (s.length() == 6 ? (0xFF000000L | v) : v);
    }
}
