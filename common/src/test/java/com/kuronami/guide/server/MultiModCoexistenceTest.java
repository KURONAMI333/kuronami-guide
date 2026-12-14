package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Features;
import com.kuronami.guide.data.FileSettings;
import com.kuronami.guide.data.GuideData;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two MODs' guide books loaded side by side: their settings, palettes, frames and features stay their own, and the
 * merged book order is the same on every run.
 */
class MultiModCoexistenceTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static Book book(String id, JsonObject raw, JsonObject settings, String openWithoutBook) {
        JsonObject featuresJson = new JsonObject();
        featuresJson.addProperty("open_without_book", Boolean.parseBoolean(openWithoutBook));
        raw.add("features", featuresJson.deepCopy());
        return new Book(id, id.substring(0, id.indexOf(':')), id.replace(':', '/'),
                new JsonObject(), "0", Map.of(), Features.of(featuresJson), settings,
                List.of(), false, raw);
    }

    private static GuideData part(Book... books) {
        Map<String, Book> map = new LinkedHashMap<>();
        for (Book book : books) {
            map.put(book.id(), book);
        }
        return new GuideData(map, Map.of(), Map.of(), Map.of());
    }

    private static Book bookA() {
        JsonObject raw = json("""
                {"title": "Guide A", "theme": "dark", "palette": {"panel": "#101010"},
                 "frame": {"layout": "spread", "width": {"min": 300}}}
                """);
        JsonObject settings = json("""
                {"pause_game": true, "palette": {"panel": "#101010"}, "frame": {"layout": "spread"}}
                """);
        return book("mod_a:guide", raw, settings, "false");
    }

    private static Book bookB() {
        JsonObject raw = json("""
                {"title": "Guide B", "theme": "paper", "palette": {"panel": "#FF0000"},
                 "frame": {"layout": "split"}}
                """);
        JsonObject settings = json("""
                {"pause_game": false, "palette": {"panel": "#FF0000"}, "frame": {"layout": "split"}}
                """);
        return book("mod_b:guide", raw, settings, "true");
    }

    @Test
    void twoBooksKeepTheirOwnSettingsInTheBundle() {
        GuideBundleMapper.Result result = GuideBundleMapper.map(part(bookA(), bookB()), new JsonObject());
        JsonObject bundle = result.bundle();
        // no global fallback copy: v1's single settings object must not carry MOD A's pause_game into MOD B
        assertTrue(bundle.getAsJsonObject("settings").isEmpty());
        JsonObject perBook = bundle.getAsJsonObject("book_settings");
        JsonObject a = perBook.getAsJsonObject("mod_a:guide");
        JsonObject b = perBook.getAsJsonObject("mod_b:guide");
        assertTrue(a.get("pause_game").getAsBoolean());
        assertFalse(b.get("pause_game").getAsBoolean());
        assertEquals("#101010", a.getAsJsonObject("palette").get("panel").getAsString());
        assertEquals("#FF0000", b.getAsJsonObject("palette").get("panel").getAsString());
        assertEquals("spread", a.getAsJsonObject("frame").get("layout").getAsString());
        assertEquals("split", b.getAsJsonObject("frame").get("layout").getAsString());
        assertFalse(a.getAsJsonObject("features").get("open_without_book").getAsBoolean());
        assertTrue(b.getAsJsonObject("features").get("open_without_book").getAsBoolean());
        assertEquals("dark", a.get("theme").getAsString());
        assertEquals("paper", b.get("theme").getAsString());
        // order of the groups follows the model's book order
        assertEquals("mod_a:guide", bundle.getAsJsonArray("groups").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("mod_b:guide", bundle.getAsJsonArray("groups").get(1).getAsJsonObject().get("id").getAsString());
    }

    @Test
    void aSingleBookStillGetsTheV1CompatibilitySettings() {
        GuideBundleMapper.Result result = GuideBundleMapper.map(part(bookA()), new JsonObject());
        JsonObject settings = result.bundle().getAsJsonObject("settings");
        assertTrue(settings.get("pause_game").getAsBoolean());
        assertEquals("enabled", settings.get("default_autoclaim_rewards").getAsString());
    }

    @Test
    void mergedBookOrderIsDeterministic() {
        GuideData first = part(bookB(), bookA());
        GuideData second = part(bookA(), bookB());
        for (GuideData merged : List.of(BookMerge.merge(List.of(first)), BookMerge.merge(List.of(second)),
                BookMerge.merge(List.of(first, second)))) {
            assertEquals(List.of("mod_a:guide", "mod_b:guide"), List.copyOf(merged.books().keySet()));
        }
    }

    @Test
    void anExtendedBookKeepsItsAppearanceWhenTheTargetWroteNone() {
        JsonObject targetRaw = json("{\"title\": \"Target\", \"accent\": \"#111111\"}");
        Book target = book("mod_a:guide", targetRaw, new JsonObject(), "true");
        JsonObject extraRaw = json("""
                {"title": "Extra", "theme": "dark", "accent": "#999999",
                 "palette": {"panel": "#123456"}, "backdrop": {"blur": false},
                 "sounds": {"open": "x:open"}, "frame": {"layout": "column"},
                 "book_texture": "x:textures/gui/book.png", "filler_texture": "x:fill",
                 "open_sound": "x:open", "flip_sound": "x:flip",
                 "recipe_panel": "#202020", "recipe_panel_edge": "#303030",
                 "recipe_panel_texture": "x:panel"}
                """);
        Book extra = book("mod_a:guide", extraRaw, new JsonObject(), "true");
        Book merged = target.mergedWith(extra);
        for (String key : List.of("theme", "palette", "backdrop", "sounds", "frame", "book_texture",
                "filler_texture", "open_sound", "flip_sound", "recipe_panel", "recipe_panel_edge",
                "recipe_panel_texture")) {
            assertTrue(merged.raw().has(key), key);
        }
        // the target's own value still wins
        assertEquals("#111111", merged.raw().get("accent").getAsString());
    }

    @Test
    void aFoldedInBooksAppearanceDoesNotOverrideTheTargetsSettings() {
        Book target = book("mod_a:guide", json("{\"title\": \"Target\"}"),
                json("{\"palette\": {\"panel\": \"#111111\"}}"), "true");
        Book extra = book("mod_a:guide",
                json("{\"palette\": {\"panel\": \"#999999\"}, \"theme\": \"dark\"}"),
                json("{\"pause_game\": false}"), "true");
        Book merged = target.mergedWith(extra);
        // the target wrote its palette inside settings: the extra's top-level palette must not replace it
        assertEquals("#111111", merged.raw().getAsJsonObject("settings")
                .getAsJsonObject("palette").get("panel").getAsString());
        assertFalse(merged.raw().has("palette"), "the extra's top-level palette leaked into the merged book");
        // a key the target wrote nowhere is still filled from the extra
        assertEquals("dark", merged.raw().get("theme").getAsString());
    }

    @Test
    void eachBookReadsTheWholeFileUnderItsOwnOverrides() {
        JsonObject pack = json("""
                {"grid_scale": 0.5, "default_quest_shape": "circle", "lock_message": "pack locked"}
                """);
        JsonObject books = json("""
                {"mod_a:guide": {"grid_scale": 0.75, "lock_message": "A locked"},
                 "mod_b:guide": {"default_quest_shape": "diamond"}}
                """);
        // what ClientModel.fileSettingsFor(bookId) builds for each book
        FileSettings a = FileSettings.of(pack, books.getAsJsonObject("mod_a:guide"));
        FileSettings b = FileSettings.of(pack, books.getAsJsonObject("mod_b:guide"));
        // the book's own key wins over the pack's...
        assertEquals(0.75, a.gridScale, 0.0001);
        assertEquals("A locked", a.lockMessage);
        // ...a key the book did not write keeps the pack's base...
        assertEquals(0.5, b.gridScale, 0.0001);
        assertEquals("pack locked", b.lockMessage);
        // ...and one book's override never leaks into another
        assertEquals("circle", a.questShape);
        assertEquals("diamond", b.questShape);
        // a book with no entry (or no id at all) is the whole file
        assertEquals(0.5, FileSettings.of(pack, null).gridScale, 0.0001);
    }
}
