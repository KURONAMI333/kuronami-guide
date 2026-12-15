package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The book vessel model: every field parses, bad values fall back, and external files merge under inline ones. */
class BookShellTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void emptyAndNullReadAsTheSafeDefault() {
        BookShell none = BookShell.fromJson(null);
        assertEquals(BookShell.EMPTY, none);
        BookShell blank = BookShell.fromJson(new JsonObject());
        assertEquals(BookShell.EMPTY, blank);
        assertNull(blank.palette().resource());
        assertTrue(blank.palette().colors().isEmpty());
        assertNull(blank.backdrop().blur());
        assertTrue(blank.backdrop().blurOr(true));
        assertNull(blank.sounds().open());
        assertNull(blank.frame().layout());
        assertTrue(blank.frame().layers().isEmpty());
    }

    @Test
    void everyFieldParses() {
        BookShell shell = BookShell.fromJson(json("""
                {
                  "palette": {
                    "resource": "mymod:guide/palette.json",
                    "colors": {"panel": "#E00A1B26", "accent": "#7EB4CF"},
                    "corner_radius": 6,
                    "pixel_style": true
                  },
                  "backdrop": {"blur": false, "scrim": "#80101010"},
                  "sounds": {"open": "mymod:open", "close": "mymod:close", "flip": "mymod:flip",
                             "click": "mymod:click"},
                  "frame": {
                    "resource": "mymod:guide/frame.json",
                    "layout": "split",
                    "width": {"min": 360, "max": 640, "share": 0.8},
                    "height": {"min": 200, "share": 0.5},
                    "aspect": 1.55,
                    "nav_width": 120,
                    "nav_share": 0.3,
                    "padding": {"top": 8, "bottom": 6, "left": 4, "right": 2},
                    "surface": {"kind": "nine_slice", "texture": "mymod:textures/gui/frame.png",
                                "corner": 9, "tint": "#AABBCC", "fill": "#112233", "edge": "#445566"},
                    "layers": [
                      {"stage": "after_frame", "texture": "mymod:textures/gui/glow.png", "mode": "tile",
                       "corner": 3, "tint": "#FFFFFF", "scroll_x": 0.25, "scroll_y": -0.5,
                       "pulse_speed": 1.5, "pulse_min": 0.2, "pulse_max": 0.9}
                    ],
                    "chrome": {"bookmarks": true, "page_numbers": false, "arrows": true, "header": false,
                               "search": true, "size_toggle": true, "library_button": false,
                               "back_button": true},
                    "renderer": "mymod:hologram"
                  }
                }
                """));
        assertEquals("mymod:guide/palette.json", shell.palette().resource());
        assertEquals("#E00A1B26", shell.palette().colors().get("panel"));
        assertEquals(6, shell.palette().cornerRadius());
        assertEquals(Boolean.TRUE, shell.palette().pixelStyle());
        assertEquals(Boolean.FALSE, shell.backdrop().blur());
        assertEquals("#80101010", shell.backdrop().scrim());
        assertEquals("mymod:open", shell.sounds().open());
        assertEquals("mymod:click", shell.sounds().click());
        assertEquals("mymod:guide/frame.json", shell.frame().resource());
        assertEquals("split", shell.frame().layout());
        assertEquals(360, shell.frame().width().min());
        assertEquals(640, shell.frame().width().max());
        assertEquals(0.8f, shell.frame().width().share(), 0f);
        assertEquals(0.5f, shell.frame().height().share(), 0f);
        assertEquals(1.55f, shell.frame().aspect(), 0f);
        assertEquals(120, shell.frame().navWidth());
        assertEquals(0.3f, shell.frame().navShare(), 0f);
        assertEquals(8, shell.frame().padding().top());
        assertEquals(2, shell.frame().padding().right());
        assertEquals("nine_slice", shell.frame().surface().kind());
        assertEquals(9, shell.frame().surface().corner());
        assertEquals("#AABBCC", shell.frame().surface().tint());
        assertEquals(1, shell.frame().layers().size());
        BookShell.LayerSpec layer = shell.frame().layers().get(0);
        assertEquals("after_frame", layer.stage());
        assertEquals("tile", layer.mode());
        assertEquals(0.25f, layer.scrollX(), 0f);
        assertEquals(-0.5f, layer.scrollY(), 0f);
        assertEquals(1.5f, layer.pulseSpeed(), 0f);
        assertEquals(0.2f, layer.pulseMin(), 0f);
        assertEquals(0.9f, layer.pulseMax(), 0f);
        assertEquals(Boolean.TRUE, shell.frame().chrome().bookmarks());
        assertEquals(Boolean.FALSE, shell.frame().chrome().pageNumbers());
        assertEquals(Boolean.FALSE, shell.frame().chrome().libraryButton());
        assertEquals("mymod:hologram", shell.frame().renderer());
    }

    @Test
    void headerChromeSwitchesParseSnakeAndCamel() {
        BookShell shell = BookShell.fromJson(json("""
                {"frame": {"chrome": {"breadcrumb": false, "tree_button": false,
                                       "settingsButton": false, "viewer_buttons": true}}}
                """));
        BookShell.ChromeSpec chrome = shell.frame().chrome();
        assertEquals(Boolean.FALSE, chrome.breadcrumb());
        assertEquals(Boolean.FALSE, chrome.treeButton());
        assertEquals(Boolean.FALSE, chrome.settingsButton());
        assertEquals(Boolean.TRUE, chrome.viewerButtons());
        assertNull(chrome.bookmarks());
        // the eight-argument form keeps working and leaves the header pieces unset
        BookShell.ChromeSpec legacy = new BookShell.ChromeSpec(true, null, null, null, null, null, null, null);
        assertEquals(Boolean.TRUE, legacy.bookmarks());
        assertNull(legacy.breadcrumb());
        assertNull(legacy.viewerButtons());
        assertNotEquals(BookShell.ChromeSpec.EMPTY.signature(), chrome.signature());
        BookShell.ChromeSpec merged = legacy.overlay(chrome);
        assertEquals(Boolean.TRUE, merged.bookmarks(), "an unset inline switch keeps the file's value");
        assertEquals(Boolean.FALSE, merged.breadcrumb());
        assertEquals(Boolean.FALSE, merged.treeButton());
    }

    @Test
    void settingsInsideTheSettingsObjectAreRead() {
        BookShell shell = BookShell.fromJson(json("""
                {"settings": {"palette": {"colors": {"panel": "#010203"}},
                              "backdrop": {"blur": true},
                              "frame": {"layout": "column"}}}
                """));
        assertEquals("#010203", shell.palette().colors().get("panel"));
        assertEquals(Boolean.TRUE, shell.backdrop().blur());
        assertEquals("column", shell.frame().layout());
    }

    @Test
    void topLevelBeatsSettings() {
        BookShell shell = BookShell.fromJson(json("""
                {"frame": {"layout": "spread"}, "settings": {"frame": {"layout": "column"}}}
                """));
        assertEquals("spread", shell.frame().layout());
    }

    @Test
    void legacySoundsMergeWithTheNewOnesWinning() {
        BookShell legacy = BookShell.fromJson(json("""
                {"open_sound": "old:open", "flip_sound": "old:flip"}
                """));
        assertEquals("old:open", legacy.sounds().open());
        assertEquals("old:flip", legacy.sounds().flip());
        BookShell both = BookShell.fromJson(json("""
                {"open_sound": "old:open", "flip_sound": "old:flip",
                 "sounds": {"open": "new:open"}}
                """));
        assertEquals("new:open", both.sounds().open());
        assertEquals("old:flip", both.sounds().flip());
    }

    @Test
    void invalidValuesFallBackInsteadOfThrowing() {
        BookShell shell = BookShell.fromJson(json("""
                {"palette": {"colors": {"panel": 12}, "corner_radius": -9, "pixel_style": "yes"},
                 "backdrop": {"blur": "no", "scrim": "rainbow"},
                 "frame": {"layout": "diagonal", "aspect": -1,
                           "width": {"min": 500, "max": 100},
                           "nav_share": 4,
                           "surface": {"kind": "hologram", "corner": 999},
                           "layers": [{"texture": "a:b"}, {"stage": "later", "mode": "rotate", "texture": "a:c"}]}}
                """));
        assertTrue(shell.palette().colors().isEmpty());
        assertEquals(0, shell.palette().cornerRadius());
        assertNull(shell.palette().pixelStyle());
        assertNull(shell.backdrop().blur());
        assertNull(shell.backdrop().scrim());
        assertNull(shell.frame().layout());
        assertNull(shell.frame().aspect());
        assertNull(shell.frame().width().min());
        assertNull(shell.frame().width().max());
        assertEquals(1f, shell.frame().navShare(), 0f);
        assertEquals("solid", shell.frame().surface().kind());
        assertEquals(64, shell.frame().surface().corner());
        assertEquals(2, shell.frame().layers().size());
        assertEquals("after_frame", shell.frame().layers().get(1).stage());
        assertEquals("stretch", shell.frame().layers().get(1).mode());
    }

    @Test
    void layersAreCappedAtSixteen() {
        StringBuilder layers = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                layers.append(',');
            }
            layers.append("{\"texture\": \"a:l").append(i).append("\"}");
        }
        BookShell shell = BookShell.fromJson(json("{\"frame\": {\"layers\": [" + layers + "]}}"));
        assertEquals(BookShell.MAX_LAYERS, shell.frame().layers().size());
    }

    @Test
    void aResourceReferenceKeepsTheInlineValues() {
        BookShell shell = BookShell.fromJson(json("""
                {"palette": {"resource": "mymod:guide/palette.json", "colors": {"panel": "#111111"}}}
                """));
        assertEquals("mymod:guide/palette.json", shell.palette().resource());
        BookShell.PaletteSpec resolved = shell.palette().resolvedFrom(null);
        assertEquals("#111111", resolved.colors().get("panel"));
    }

    @Test
    void anExternalPaletteFileMergesUnderInlineColours() {
        BookShell.JsonReader files = id -> "mymod:guide/palette.json".equals(id) ? json("""
                {"colors": {"panel": "#222222", "ground": "#333333"}, "corner_radius": 5, "pixel_style": true}
                """) : null;
        BookShell shell = BookShell.fromJson(json("""
                {"palette": {"resource": "mymod:guide/palette.json", "colors": {"panel": "#111111"}}}
                """));
        BookShell.PaletteSpec resolved = shell.palette().resolvedFrom(files);
        assertEquals("#111111", resolved.colors().get("panel"));
        assertEquals("#333333", resolved.colors().get("ground"));
        assertEquals(5, resolved.cornerRadius());
        assertEquals(Boolean.TRUE, resolved.pixelStyle());
        // the inline radius wins over the file's
        BookShell inline = BookShell.fromJson(json("""
                {"palette": {"resource": "mymod:guide/palette.json", "corner_radius": 0}}
                """));
        assertEquals(0, inline.palette().resolvedFrom(files).cornerRadius());
    }

    @Test
    void aFlatExternalPaletteFileIsReadToo() {
        BookShell.JsonReader files = id -> "mymod:guide/flat.json".equals(id) ? json("""
                {"panel": "#444444", "corner_radius": 3}
                """) : null;
        BookShell shell = BookShell.fromJson(json("""
                {"palette": "mymod:guide/flat.json"}
                """));
        BookShell.PaletteSpec resolved = shell.palette().resolvedFrom(files);
        assertEquals("#444444", resolved.colors().get("panel"));
        assertEquals(3, resolved.cornerRadius());
    }

    @Test
    void anExternalFrameFileIsOverlaidByInlineFields() {
        BookShell.JsonReader files = id -> "mymod:guide/frame.json".equals(id) ? json("""
                {"layout": "split", "nav_width": 90, "surface": {"kind": "stretch", "texture": "a:b"},
                 "chrome": {"bookmarks": true}}
                """) : null;
        BookShell shell = BookShell.fromJson(json("""
                {"frame": {"resource": "mymod:guide/frame.json", "layout": "spread",
                           "chrome": {"bookmarks": false}}}
                """));
        BookShell.FrameSpec frame = shell.frame().resolvedFrom(files);
        assertEquals("spread", frame.layout());
        assertEquals(90, frame.navWidth());
        assertEquals("stretch", frame.surface().kind());
        assertEquals(Boolean.FALSE, frame.chrome().bookmarks());
        // a reader with nothing to give keeps the inline values
        assertEquals("spread", shell.frame().resolvedFrom(id -> null).layout());
    }

    @Test
    void missingResourceKeepsTheInlineValues() {
        BookShell shell = BookShell.fromJson(json("""
                {"palette": {"resource": "mymod:guide/none.json", "colors": {"panel": "#999999"}}}
                """));
        assertEquals("#999999", shell.palette().resolvedFrom(id -> null).colors().get("panel"));
    }

    @Test
    void anInlineSolidSurfaceOverridesAnExternalNineSlice() {
        BookShell.JsonReader files = id -> "mymod:guide/frame.json".equals(id) ? json("""
                {"surface": {"kind": "nine_slice", "texture": "mymod:textures/gui/frame.png", "corner": 12}}
                """) : null;
        BookShell shell = BookShell.fromJson(json("""
                {"frame": {"resource": "mymod:guide/frame.json",
                           "surface": {"kind": "solid", "fill": "#112233"}}}
                """));
        BookShell.SurfaceSpec surface = shell.frame().resolvedFrom(files).surface();
        assertEquals("solid", surface.kind(), "an explicit inline solid must win over the file's nine_slice");
        assertEquals("#112233", surface.fill());
        // an inline corner equal to the default is still an explicit one
        BookShell cornered = BookShell.fromJson(json("""
                {"frame": {"resource": "mymod:guide/frame.json", "surface": {"corner": 8}}}
                """));
        assertEquals(8, cornered.frame().resolvedFrom(files).surface().corner().intValue());
        // a surface that writes nothing keeps the file's
        BookShell silent = BookShell.fromJson(json("""
                {"frame": {"resource": "mymod:guide/frame.json"}}
                """));
        assertEquals("nine_slice", silent.frame().resolvedFrom(files).surface().kind());
    }

    @Test
    void signatureIsDeterministicAndChangesWithTheContent() {
        JsonObject one = json("""
                {"palette": {"colors": {"panel": "#111111", "text": "#FFFFFF"}, "corner_radius": 2}}
                """);
        JsonObject same = json("""
                {"palette": {"corner_radius": 2, "colors": {"text": "#FFFFFF", "panel": "#111111"}}}
                """);
        JsonObject other = json("""
                {"palette": {"colors": {"panel": "#222222"}}}
                """);
        assertEquals(BookShell.fromJson(one).palette().signature(),
                BookShell.fromJson(same).palette().signature());
        assertNotEquals(BookShell.fromJson(one).palette().signature(),
                BookShell.fromJson(other).palette().signature());
        assertEquals(BookShell.fromJson(one).signature(), BookShell.fromJson(one).signature());
    }
}
