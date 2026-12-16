package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The book's keys (2026-12-16): only the keys pressed while playing are global
 * {@link net.minecraft.client.KeyMapping}s; the shortcuts the book's screens read are screen-local
 * {@link BookKeys.ScreenKey}s and never reach the controls screen. The registrations and constant shapes are read
 * from the sources here; {@code ScreenKey} itself is exercised in {@link BookKeysScreenKeyTest}.
 */
class BookKeysTest {

    private static final List<String> SCREEN_KEYS = List.of("SEARCH", "FULL_SEARCH", "PREFS", "RECENTER", "ZOOM_IN",
            "ZOOM_OUT", "ZOOM_RESET", "INFO", "NEXT_CHAPTER", "PREV_CHAPTER", "UNDO", "REDO", "SELECT_ALL", "COPY",
            "PASTE", "DUPLICATE", "DELETE", "LINK");

    @Test
    void screenShortcutsAreScreenKeysAndTheEditorAsksThem() throws IOException {
        String keys = source("common/src/main/java/com/kuronami/guide/client/BookKeys.java");
        for (String name : SCREEN_KEYS) {
            assertTrue(keys.contains("ScreenKey " + name + " = new ScreenKey("),
                    name + " must be a screen-local key, not a KeyMapping");
        }
        assertTrue(keys.contains("DUPLICATE = new ScreenKey(InputConstants.KEY_D, \"D\")"),
                "DUPLICATE must stay on D");
        assertTrue(keys.contains("public static final KeyMapping GUIDE_FROM_VIEWER = key("),
                "the guide-from-viewer key is the only global mapping in BookKeys");
        assertEquals(1, count(keys, "= key("), "exactly one KeyMapping is created from BookKeys");

        String screen = source("common/src/main/java/com/kuronami/guide/client/ProgressScreen.java");
        assertTrue(screen.contains("BookKeys.ctrl(BookKeys.DUPLICATE, key, scan)"),
                "the screen must ask the key");
        assertFalse(java.util.regex.Pattern.compile("InputConstants\\.KEY_D(?![A-Z_])").matcher(screen).find(),
                "no raw D is left in the duplicate path");
    }

    @Test
    void loadersRegisterOnlyTheTwoGlobalKeys() throws IOException {
        for (String path : List.of(
                "neoforge/src/mc264/java/com/kuronami/guide/GuideNeoForgeClient.java",
                "neoforge/src/mcPre264/java/com/kuronami/guide/GuideNeoForgeClient.java")) {
            String neo = source(path);
            assertTrue(neo.contains("event.register(ClientProgress.OPEN_KEY);"), path);
            assertTrue(neo.contains("event.register(BookKeys.GUIDE_FROM_VIEWER);"), path);
            assertEquals(2, count(neo, "event.register("),
                    path + ": the open key and the guide-from-viewer key, and nothing else");
            assertNoExtraKeys(neo);
        }

        String fabric = source("fabric/src/main/java/com/kuronami/guide/GuideFabricClient.java");
        assertTrue(fabric.contains("KeyMappingHelper.registerKeyMapping(ClientProgress.OPEN_KEY);"));
        assertTrue(fabric.contains("KeyMappingHelper.registerKeyMapping(BookKeys.GUIDE_FROM_VIEWER);"));
        assertEquals(2, count(fabric, "KeyMappingHelper.registerKeyMapping("),
                "the open key and the guide-from-viewer key, and nothing else");
        assertNoExtraKeys(fabric);
    }

    @Test
    void theTrackerKeyIsGone() throws IOException {
        assertFalse(source("common/src/main/java/com/kuronami/guide/client/ClientProgress.java").contains("TRACK_KEY"));
        assertFalse(source("common/src/main/java/com/kuronami/guide/client/ProgressHud.java").contains("toggleTracker"));
    }

    private static void assertNoExtraKeys(String source) {
        assertFalse(source.contains("TRACK_KEY"), "the tracker key was removed (the settings screen has the toggle)");
        for (String name : SCREEN_KEYS) {
            assertFalse(source.contains("BookKeys." + name), name + " is screen-local and must not be registered");
        }
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static String source(String relative) throws IOException {
        for (String base : List.of(".", "..")) {
            Path path = Path.of(base, relative);
            if (Files.isRegularFile(path)) {
                return Files.readString(path, StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("source not found: " + relative);
    }
}
