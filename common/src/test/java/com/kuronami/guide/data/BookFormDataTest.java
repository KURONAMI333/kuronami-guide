package com.kuronami.guide.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.importer.GuideMeImporter;
import com.kuronami.guide.importer.ImportOutput;
import com.kuronami.guide.importer.ModonomiconImporter;
import com.kuronami.guide.importer.PatchouliImporter;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** A book's form in the data: the layouts an author chooses, the bundle carrying them, and the importers writing them. */
class BookFormDataTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void layoutsOverlayAndUnknownNamesKeepTheValueInForce() {
        Features spread = Features.of(json("{\"page_layout\": \"spread\", \"index_layout\": \"index\"}"));
        assertEquals("spread", spread.pageLayout());
        assertEquals("index", spread.indexLayout());

        Features unknown = Features.DEFAULT.overlay(json(
                "{\"page_layout\": \"bogus\", \"index_layout\": \"bogus\"}"));
        assertEquals("column", unknown.pageLayout());
        assertEquals("tree", unknown.indexLayout());

        // the eleven-argument form predates layouts and still reads as the defaults
        Features older = new Features(true, true, true, true, false, true, "same_tier", true, true, true, true);
        assertEquals("column", older.pageLayout());
        assertEquals("tree", older.indexLayout());
    }

    private static GuideBundleMapper.Result mapWithBook(String book) {
        String chapter = """
                {"book": "test:main", "layout": "grid",
                 "items": {"a": {"x": 0, "y": 0, "icon": {"id": "minecraft:book"},
                   "tasks": [{"type": "checkmark"}]}}}
                """;
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", book),
                Map.of("chapters/p1.json", chapter));
        return GuideBundleMapper.map(data, new JsonObject());
    }

    @Test
    void theBundleCarriesTheLayoutsAndTheBookMeta() {
        GuideBundleMapper.Result mapped = mapWithBook("""
                {"features": {"page_layout": "spread", "index_layout": "index"},
                 "book_texture": "test:textures/gui/book.png", "filler_texture": "test:textures/gui/filler.png",
                 "open_sound": "test:open", "flip_sound": "test:flip", "landing_text": "Hello",
                 "book_model": "test:book_3d", "settings": {}}
                """);
        JsonObject settings = mapped.bundle().getAsJsonObject("book_settings").getAsJsonObject("test:main");

        JsonObject features = settings.getAsJsonObject("features");
        assertEquals("spread", features.get("page_layout").getAsString());
        assertEquals("index", features.get("index_layout").getAsString());
        assertEquals("test:textures/gui/book.png", settings.get("book_texture").getAsString());
        assertEquals("test:textures/gui/filler.png", settings.get("filler_texture").getAsString());
        assertEquals("test:open", settings.get("open_sound").getAsString());
        assertEquals("test:flip", settings.get("flip_sound").getAsString());
        assertEquals("Hello", settings.get("landing_text").getAsString());
        assertEquals("test:book_3d", settings.get("book_model").getAsString());
    }

    @Test
    void theBundleCarriesTheRecipePanelKeysFromTheBookOrItsSettings() {
        JsonObject top = mapWithBook("""
                {"recipe_panel": "#FF102030", "recipe_panel_texture": "mypack:gui/panel", "settings": {}}
                """).bundle().getAsJsonObject("book_settings").getAsJsonObject("test:main");
        assertEquals("#FF102030", top.get("recipe_panel").getAsString());
        assertEquals("mypack:gui/panel", top.get("recipe_panel_texture").getAsString());

        JsonObject fromSettings = mapWithBook("""
                {"settings": {"recipe_panel": "native", "recipe_panel_edge": "#80FFFFFF"}}
                """).bundle().getAsJsonObject("book_settings").getAsJsonObject("test:main");
        assertEquals("native", fromSettings.get("recipe_panel").getAsString());
        assertEquals("#80FFFFFF", fromSettings.get("recipe_panel_edge").getAsString());
    }

    @Test
    void theBundleCarriesTheBookIconIntoItsSettings() {
        JsonObject settings = mapWithBook("""
                {"icon": {"id": "minecraft:apple"}, "settings": {}}
                """).bundle().getAsJsonObject("book_settings").getAsJsonObject("test:main");

        assertNotNull(settings.get("icon"));
        assertEquals("minecraft:apple", settings.getAsJsonObject("icon").get("id").getAsString());

        JsonObject bare = mapWithBook("{\"settings\": {}}")
                .bundle().getAsJsonObject("book_settings").getAsJsonObject("test:main");
        assertFalse(bare.has("icon"));
    }

    @Test
    void theBundleReadsUnsetLayoutsAsTheDefaults() {
        JsonObject settings = mapWithBook("{\"settings\": {}}")
                .bundle().getAsJsonObject("book_settings").getAsJsonObject("test:main");
        JsonObject features = settings.getAsJsonObject("features");

        assertEquals("column", features.get("page_layout").getAsString());
        assertEquals("tree", features.get("index_layout").getAsString());
    }

    @Test
    void patchouliImportsAsASpreadBookCarryingItsForm() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\",\"model\":\"test:book_3d\","
                        + "\"landing_text\":\"Welcome\",\"book_texture\":\"test:textures/gui/book.png\","
                        + "\"filler_texture\":\"test:textures/gui/filler.png\","
                        + "\"open_sound\":\"test:open\",\"flip_sound\":\"test:flip\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\",\"sortnum\":1}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"sortnum\":1,"
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"Hello\"}]}");

        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);
        JsonObject book = out.books.get("guide");
        assertNotNull(book, out.books.keySet().toString());

        JsonObject features = book.getAsJsonObject("features");
        assertEquals("spread", features.get("page_layout").getAsString());
        assertEquals("spread", features.get("index_layout").getAsString());
        assertEquals("Welcome", book.get("landing_text").getAsString());
        assertEquals("test:textures/gui/book.png", book.get("book_texture").getAsString());
        assertEquals("test:textures/gui/filler.png", book.get("filler_texture").getAsString());
        assertEquals("test:open", book.get("open_sound").getAsString());
        assertEquals("test:flip", book.get("flip_sound").getAsString());
        assertEquals("test:book_3d", book.get("book_model").getAsString());
    }

    private static Map<String, String> modonomiconPack(String bookJson) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/modonomicon/books/test/book.json", bookJson);
        files.put("data/kuronami_test/modonomicon/books/test/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":{\"item\":\"minecraft:apple\"},\"sort_number\":1}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"icon\":{\"item\":\"minecraft:apple\"},\"x\":0,\"y\":0,"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Root text\"}]}");
        return files;
    }

    @Test
    void modonomiconImportsAsASpreadBookInItsOwnIndexForm() {
        ImportOutput index = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(modonomiconPack(
                "{\"name\":\"Test Book\",\"icon\":{\"item\":\"minecraft:book\"},"
                        + "\"display_mode\":\"index\",\"turn_page_sound\":\"test:turn\"}"), index);
        JsonObject book = index.books.get("test");
        assertNotNull(book, index.books.keySet().toString());
        assertEquals("spread", book.getAsJsonObject("features").get("page_layout").getAsString());
        assertEquals("index", book.getAsJsonObject("features").get("index_layout").getAsString());
        assertEquals("test:turn", book.get("flip_sound").getAsString());

        ImportOutput tree = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(modonomiconPack(
                "{\"name\":\"Test Book\",\"icon\":{\"item\":\"minecraft:book\"}}"), tree);
        assertEquals("tree", tree.books.get("test").getAsJsonObject("features")
                .get("index_layout").getAsString());
    }

    @Test
    void guidemeImportsAsAColumnBookWithAnIndex() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("assets/kuronami_fi/guide/index.md", """
                ---
                navigation:
                  title: "Test Guide"
                  icon: "minecraft:apple"
                ---
                Welcome
                """);
        files.put("assets/kuronami_fi/guide/basics/index.md", """
                ---
                navigation:
                  title: "Basics"
                  icon: "minecraft:book"
                  position: 1
                ---
                # Basics
                """);
        files.put("assets/kuronami_fi/guide/basics/welcome.md", """
                ---
                navigation:
                  title: "Welcome"
                  icon: "minecraft:apple"
                  parent: "basics/index"
                ---
                # Welcome

                EN text
                """);

        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);
        JsonObject book = out.books.get("guide");
        assertNotNull(book, out.books.keySet().toString());

        JsonObject features = book.getAsJsonObject("features");
        assertEquals("column", features.get("page_layout").getAsString());
        assertEquals("index", features.get("index_layout").getAsString());
    }
}
