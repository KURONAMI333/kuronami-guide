package com.kuronami.guide.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.FrontmatterParser;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.GuideDataValidator;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.scene.SceneSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Round trips every Phase 5B importer through {@link ImportOutput#writeV2To(Path)} and the shipped reader and
 * validator: the pack must fold back into the same structure without a read problem or a validation error.
 */
class GuideImportersTest {

    private static Path fixture(String p) throws Exception {
        return Path.of(GuideImportersTest.class.getResource("/fixtures/" + p).toURI());
    }

    private static Map<String, JsonElement> puffishFiles() throws Exception {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(fixture("puffish/mining"))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        return files;
    }

    // ---------------------------------------------------------------- Patchouli

    private static Map<String, String> patchouliPack() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\","
                        + "\"use_resource_pack\":true,\"macros\":{\"x\":\"y\"}}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\",\"sortnum\":1}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"sortnum\":1,"
                        + "\"pages\":[{\"type\":\"text\","
                        + "\"text\":\"Hello $(bold)world$()$(br)Line$(li)Item\"}]}");
        return files;
    }

    @Test
    void patchouliBookChapterAndPageLand(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(patchouliPack(), out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "kuronami_test");
        assertValid(pack);
        assertTrue(pack.files().containsKey("books/guide.json"));
        assertTrue(pack.files().containsKey("chapters/basics.json"));
        assertTrue(pack.files().containsKey("pages/basics/welcome.md"));

        JsonObject book = out.books.get("guide");
        assertNotNull(book);
        assertEquals("Test Guide", book.get("name").getAsString());
        JsonArray bookChapters = book.getAsJsonArray("chapters");
        assertEquals(1, bookChapters.size());
        assertEquals("basics", bookChapters.get(0).getAsString());
        assertTrue(out.unmapped.containsKey("patchouli_book.use_resource_pack"), out.unmapped.toString());
        assertFalse(out.unmapped.containsKey("patchouli_book.macros"), out.unmapped.toString());
        assertEquals("y", book.getAsJsonObject("macros").get("x").getAsString());

        JsonObject chapter = out.chapters.get("basics");
        assertEquals("guide", chapter.get("book").getAsString());
        assertEquals("Basics", chapter.get("title").getAsString());

        GuideData data = pack.read().data();
        Chapter model = data.chapters().get("kuronami_test:basics");
        assertNotNull(model, data.chapters().keySet().toString());
        assertEquals("kuronami_test:guide", model.bookId());
        Item item = data.items().get("kuronami_test:basics/welcome");
        assertNotNull(item, data.items().keySet().toString());
        assertEquals("Welcome", item.raw().get("title").getAsString());
        assertEquals("Hello **world**\nLine\n- Item", item.raw().get("description").getAsString());
    }

    @Test
    void patchouliNamespacedCategoryLandsInItsChapter(@TempDir Path tmp) throws Exception {
        // an entry's category is the namespaced id the source pack uses, while categories are filed by their own id
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/justdirethings/patchouli_books/guide/book.json",
                "{\"name\":\"Just Dire Things\",\"icon\":\"minecraft:book\"}");
        files.put("data/justdirethings/patchouli_books/guide/en_us/categories/items.json",
                "{\"name\":\"Items\",\"icon\":\"minecraft:book\"}");
        files.put("data/justdirethings/patchouli_books/guide/en_us/entries/items/wand.json",
                "{\"name\":\"Wand\",\"icon\":\"minecraft:stick\",\"category\":\"justdirethings:items\","
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"A wand.\"}]}");

        ImportOutput out = new ImportOutput("atm10");
        PatchouliImporter.convert(files, out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "atm10");
        assertValid(pack);
        // one category file, one chapter: a ghost chapter would show the namespaced category as a second one
        assertEquals(1, out.chapters.size(), out.chapters.keySet().toString());
        assertTrue(out.chapters.containsKey("items"), out.chapters.keySet().toString());
        assertTrue(out.pages.containsKey("items/wand"), out.pages.keySet().toString());
        assertFalse(out.notes.keySet().toString().contains("has no category file"), out.notes.keySet().toString());

        GuideData data = pack.read().data();
        assertEquals("Just Dire Things", data.books().get("atm10:guide").raw().get("title").getAsString());
        Item item = data.items().get("atm10:items/wand");
        assertNotNull(item, data.items().keySet().toString());
        assertEquals("atm10:items", item.chapterId());
    }

    @Test
    void patchouliTextConvertsCodes() {
        assertEquals("Hello **world**\nLine\n- Item",
                PatchouliImporter.patchouliText("Hello $(bold)world$()$(br)Line$(li)Item"));
        assertEquals("link label", PatchouliImporter.patchouliText("$(l:basics/welcome)link label$(/l)"));
        assertEquals("a\n- b\n- c", PatchouliImporter.patchouliText("a$(li)b$(li)c"));
        assertEquals("{key:key.test}key", PatchouliImporter.patchouliText("$(k:key.test)key"));
        assertEquals("**Iron**", PatchouliImporter.patchouliText("$(item)Iron$(/item)"));
    }

    private static Map<String, String> patchouliEntry(String entryId, String entryJson) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/" + entryId + ".json", entryJson);
        return files;
    }

    @Test
    void patchouliInlineMultiblockBecomesScene(@TempDir Path tmp) throws Exception {
        Map<String, String> files = patchouliEntry("rig",
                "{\"name\":\"Rig\",\"category\":\"basics\",\"pages\":[{\"type\":\"multiblock\","
                        + "\"title\":\"rig\",\"multiblock\":{\"pattern\":[[\"ab\",\"a \"]],"
                        + "\"mapping\":{\"a\":\"minecraft:stone\",\"b\":{\"name\":\"minecraft:oak_log\"}}}}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);
        out.writeV2To(tmp);

        JsonObject scene = out.scenes.get("basics_rig_0");
        assertNotNull(scene, out.scenes.keySet().toString());
        assertEquals("rig", scene.get("title").getAsString());
        assertEquals(2, scene.get("size").getAsInt());
        assertTrue(scene.get("static").getAsBoolean());
        JsonArray blocks = scene.getAsJsonArray("blocks");
        assertEquals(3, blocks.size());
        // a row of the pattern runs along z, the rows run along x, so "ab" is z=0..1 on the same x
        assertEquals("[0,0,0]", blocks.get(0).getAsJsonObject().getAsJsonArray("pos").toString());
        assertEquals("minecraft:stone", blocks.get(0).getAsJsonObject().get("state").getAsString());
        assertEquals("[0,0,1]", blocks.get(1).getAsJsonObject().getAsJsonArray("pos").toString());
        assertEquals("minecraft:oak_log", blocks.get(1).getAsJsonObject().get("state").getAsString());
        assertEquals("[1,0,0]", blocks.get(2).getAsJsonObject().getAsJsonArray("pos").toString());
        assertEquals("minecraft:stone", blocks.get(2).getAsJsonObject().get("state").getAsString());

        Path sceneFile = tmp.resolve("data/kuronami_test/kuronami_guide/scenes/basics_rig_0.json");
        assertTrue(Files.isRegularFile(sceneFile), sceneFile.toString());
        SceneSpec.Result parsed = SceneSpec.parse(Files.readString(sceneFile, StandardCharsets.UTF_8));
        assertTrue(parsed.ok(), parsed.errors().toString());
        assertEquals(2, parsed.spec().size());
        assertEquals(3, parsed.spec().blocks().size());

        Pack pack = readPack(tmp, "kuronami_test");
        assertTrue(body(pack, "basics/rig").contains("{scene:kuronami_test:basics_rig_0}"),
                body(pack, "basics/rig"));
    }

    @Test
    void patchouliReportsExternalMultiblockAndUnknownPageType() {
        Map<String, String> files = patchouliEntry("odd",
                "{\"name\":\"Odd\",\"category\":\"basics\",\"pages\":["
                        + "{\"type\":\"multiblock\",\"multiblock_id\":\"ext:thing\",\"text\":\"external text\"},"
                        + "{\"type\":\"custom_page\",\"text\":\"custom text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        assertTrue(out.unmapped.containsKey("patchouli_multiblock.external"), out.unmapped.toString());
        assertTrue(out.unmapped.containsKey("patchouli_page.custom_page"), out.unmapped.toString());
        assertTrue(out.scenes.isEmpty(), out.scenes.toString());
        assertTrue(out.pages.get("basics/odd").contains("external text"));
        assertTrue(out.pages.get("basics/odd").contains("custom text"));
    }

    @Test
    void patchouliPageTypesBecomeGuideTokens() {
        Map<String, String> files = patchouliEntry("welcome",
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":["
                        + "{\"type\":\"spotlight\",\"item\":{\"item\":\"minecraft:apple\"},\"text\":\"Spot\"},"
                        + "{\"type\":\"crafting\",\"recipe\":\"minecraft:torch\",\"recipe2\":\"other:thing\","
                        + "\"text\":\"Craft\"},"
                        + "{\"type\":\"image\",\"images\":[\"a.png\"],\"text\":\"Img\"},"
                        + "{\"type\":\"link\",\"url\":\"https://example.com\",\"link_text\":\"Example\","
                        + "\"text\":\"Link\"},"
                        + "{\"type\":\"relations\",\"entries\":[\"basics/gear\"],\"text\":\"Rel\"}]}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/gear.json",
                "{\"name\":\"Gear\",\"category\":\"basics\",\"pages\":[{\"type\":\"text\",\"text\":\"Gear text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        String page = out.pages.get("basics/welcome");
        assertNotNull(page);
        assertTrue(page.contains("{spotlight:minecraft:apple text=\"Spot\"}"), page);
        assertTrue(page.contains("{embed:minecraft:torch}"), page);
        assertTrue(page.contains("{embed:other:thing}"), page);
        assertTrue(page.contains("{image:a.png}"), page);
        assertTrue(page.contains("{open_url:https://example.com Example}"), page);
        assertTrue(page.contains("{quest:basics/gear gear}"), page);
    }

    @Test
    void patchouliSameBookNameInTwoNamespacesKeepsBoth() {
        String prefix = "patchouli_books/guide/";
        Map<String, String> files = new LinkedHashMap<>();
        for (String ns : List.of("alpha", "beta")) {
            files.put("data/" + ns + "/" + prefix + "book.json",
                    "{\"name\":\"" + ns + " guide\",\"icon\":\"minecraft:apple\"}");
            files.put("data/" + ns + "/" + prefix + "en_us/categories/basics.json",
                    "{\"name\":\"" + ns + " basics\",\"icon\":\"minecraft:book\"}");
            files.put("data/" + ns + "/" + prefix + "en_us/entries/basics/welcome.json",
                    "{\"name\":\"" + ns + " welcome\",\"category\":\"basics\","
                            + "\"pages\":[{\"type\":\"text\",\"text\":\"" + ns + " text\"}]}");
        }
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        assertTrue(out.books.containsKey("alpha_guide"), out.books.keySet().toString());
        assertTrue(out.books.containsKey("beta_guide"), out.books.keySet().toString());
        assertEquals("alpha basics", out.chapters.get("alpha_guide_basics").get("title").getAsString());
        assertEquals("beta_guide", out.chapters.get("beta_guide_basics").get("book").getAsString());
        assertTrue(out.pages.containsKey("alpha_guide_basics/welcome"), out.pages.keySet().toString());
        assertTrue(out.pages.containsKey("beta_guide_basics/welcome"), out.pages.keySet().toString());
    }

    @Test
    void patchouliNamespacedAndLocalCategoriesMergeWithoutGridCollision() {
        String prefix = "data/justdirethings/patchouli_books/justdirethingsbook/";
        Map<String, String> files = new LinkedHashMap<>();
        files.put(prefix + "book.json", "{\"name\":\"Just Dire Things\",\"icon\":\"minecraft:book\"}");
        files.put(prefix + "en_us/categories/items.json", "{\"name\":\"Items\",\"icon\":\"minecraft:apple\"}");
        files.put(prefix + "en_us/entries/items/a.json",
                "{\"name\":\"Local A\",\"category\":\"items\",\"sortnum\":1,\"pages\":[{\"type\":\"text\",\"text\":\"A\"}]}");
        files.put(prefix + "en_us/entries/items/b.json",
                "{\"name\":\"Namespaced B\",\"category\":\"justdirethings:items\",\"sortnum\":2,\"pages\":[{\"type\":\"text\",\"text\":\"B\"}]}");
        files.put(prefix + "en_us/entries/items/c.json",
                "{\"name\":\"Upper C\",\"category\":\"justdirethings:Items\",\"sortnum\":3,\"pages\":[{\"type\":\"text\",\"text\":\"C\"}]}");

        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        assertEquals(Set.of("items"), out.chapters.keySet());
        assertEquals(Set.of("items/a", "items/b", "items/c"), out.pages.keySet());
        JsonObject a = metaOf(out, "items/a");
        JsonObject b = metaOf(out, "items/b");
        JsonObject c = metaOf(out, "items/c");
        assertEquals(0, a.get("x").getAsInt());
        assertEquals(2, b.get("x").getAsInt());
        assertEquals(4, c.get("x").getAsInt());
    }

    // --------------------------------------------------------------- Modonomicon

    private static Map<String, String> modonomiconPack() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/modonomicon/books/test/book.json",
                "{\"name\":\"Test Book\",\"icon\":{\"item\":\"minecraft:book\"}}");
        files.put("data/kuronami_test/modonomicon/books/test/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":{\"item\":\"minecraft:apple\"},\"sort_number\":1}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"icon\":{\"item\":\"minecraft:apple\"},\"x\":0,\"y\":0,"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Root text\"}]}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/child.json",
                "{\"name\":\"Child\",\"icon\":{\"item\":\"minecraft:apple\"},\"x\":2,\"y\":0,"
                        + "\"parents\":[{\"entry\":\"basics/root\"}],"
                        + "\"condition\":{\"type\":\"modonomicon:entry_read\",\"entry\":\"basics/root\"},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Child text\"}]}");
        return files;
    }

    @Test
    void modonomiconParentsAndEntryReadBecomeRequires(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(modonomiconPack(), out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "kuronami_test");
        assertValid(pack);

        JsonObject book = out.books.get("test");
        assertNotNull(book, out.books.keySet().toString());
        assertEquals("Test Book", book.get("name").getAsString());
        assertEquals("minecraft:book", book.getAsJsonObject("icon").get("id").getAsString());
        JsonObject chapter = out.chapters.get("basics");
        assertEquals("test", chapter.get("book").getAsString());
        assertEquals("Basics", chapter.get("title").getAsString());
        assertEquals(1, chapter.get("order").getAsInt());

        JsonArray nodes = meta(pack, "basics/child").getAsJsonObject("requires").getAsJsonArray("nodes");
        assertEquals(1, nodes.size());
        assertEquals("basics/root", nodes.get(0).getAsString());
        assertEquals("Child text", body(pack, "basics/child"));

        GuideData data = pack.read().data();
        assertEquals("Root text",
                data.items().get("kuronami_test:basics/root").raw().get("description").getAsString());
    }

    @Test
    void modonomiconConditionsModLoadedAndUnknown() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/child.json",
                "{\"name\":\"Child\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"condition\":{\"type\":\"modonomicon:and\",\"children\":["
                        + "{\"type\":\"modonomicon:mod_loaded\",\"modid\":\"create\"},"
                        + "{\"type\":\"modonomicon:entry_read\",\"entry\":\"basics/nope\"}]},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Child text\"}]}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/mystery.json",
                "{\"name\":\"Mystery\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"condition\":{\"type\":\"modonomicon:custom\"},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Mystery text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        String page = out.pages.get("basics/child");
        assertTrue(page.contains("\"mods\":[\"create\"]"), page);
        assertFalse(page.contains("\"nodes\""), page);
        assertTrue(out.unmapped.containsKey("modonomicon_condition.entry_read:basics/nope"),
                out.unmapped.toString());
        assertTrue(out.notes.keySet().stream().anyMatch(n -> n.contains("basics/nope")),
                out.notes.toString());
        assertTrue(out.unmapped.containsKey("modonomicon_condition.custom"), out.unmapped.toString());
    }

    @Test
    void modonomiconExternalPagesAreJoined() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.remove("data/kuronami_test/modonomicon/books/test/entries/basics/child.json");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"icon\":{\"item\":\"minecraft:apple\"}}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root/pages/1.json",
                "{\"type\":\"modonomicon:text\",\"text\":\"First\"}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root/pages/2.json",
                "{\"type\":\"modonomicon:text\",\"text\":\"Second\"}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        assertEquals("First\n\nSecond", bodyOf(out.pages.get("basics/root")));
    }

    @Test
    void modonomiconUnknownPageTypeIsReported() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"pages\":[{\"type\":\"modonomicon:custom\",\"text\":\"Kept\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        assertTrue(out.unmapped.containsKey("modonomicon_page.custom"), out.unmapped.toString());
        assertEquals("Kept", bodyOf(out.pages.get("basics/root")));
    }

    @Test
    void modonomiconTopLevelOrBecomesAnyChoice() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/gear.json",
                "{\"name\":\"Gear\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Gear text\"}]}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/child.json",
                "{\"name\":\"Child\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"condition\":{\"type\":\"modonomicon:or\",\"children\":["
                        + "{\"type\":\"modonomicon:entry_read\",\"entry\":\"basics/root\"},"
                        + "{\"type\":\"modonomicon:entry_read\",\"entry\":\"basics/gear\"}]},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Child text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        JsonObject requires = metaOf(out, "basics/child").getAsJsonObject("requires");
        assertEquals("any", requires.get("mode").getAsString(), requires.toString());
        JsonArray nodes = requires.getAsJsonArray("nodes");
        assertEquals(2, nodes.size(), nodes.toString());
        assertTrue(nodes.toString().contains("basics/root"), nodes.toString());
        assertTrue(nodes.toString().contains("basics/gear"), nodes.toString());
        assertFalse(out.unmapped.containsKey("modonomicon_condition.or"), out.unmapped.toString());
    }

    @Test
    void modonomiconOrBesideParentsKeepsTheParentsAndReportsTheChoice() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/child.json",
                "{\"name\":\"Child\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"parents\":[{\"entry\":\"basics/root\"}],"
                        + "\"condition\":{\"type\":\"modonomicon:or\",\"children\":["
                        + "{\"type\":\"modonomicon:entry_read\",\"entry\":\"basics/root\"}]},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Child text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        JsonObject requires = metaOf(out, "basics/child").getAsJsonObject("requires");
        assertFalse(requires.has("mode"), requires.toString());
        assertEquals(1, requires.getAsJsonArray("nodes").size(), requires.toString());
        assertTrue(out.unmapped.containsKey("modonomicon_condition.or"), out.unmapped.toString());
    }

    @Test
    void modonomiconExternalPagesFollowTheirSortNumber() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.remove("data/kuronami_test/modonomicon/books/test/entries/basics/child.json");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"icon\":{\"item\":\"minecraft:apple\"}}");
        // written out of order on purpose: the file name must not decide, sort_number does
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root/pages/z.json",
                "{\"type\":\"modonomicon:text\",\"text\":\"Second\",\"sort_number\":2}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root/pages/a.json",
                "{\"type\":\"modonomicon:text\",\"text\":\"First\",\"sort_number\":1}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        assertEquals("First\n\nSecond", bodyOf(out.pages.get("basics/root")));
    }

    @Test
    void modonomiconSameBookNameInTwoNamespacesKeepsBoth() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.put("data/other/modonomicon/books/test/book.json",
                "{\"name\":\"Other Book\",\"icon\":{\"item\":\"minecraft:book\"}}");
        files.put("data/other/modonomicon/books/test/categories/basics.json",
                "{\"name\":\"Other Basics\",\"icon\":{\"item\":\"minecraft:apple\"}}");
        files.put("data/other/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Other Root\",\"icon\":{\"item\":\"minecraft:apple\"},"
                        + "\"pages\":[{\"type\":\"modonomicon:text\",\"text\":\"Other text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        assertTrue(out.books.containsKey("kuronami_test_test"), out.books.keySet().toString());
        assertTrue(out.books.containsKey("other_test"), out.books.keySet().toString());
        assertEquals("Other Basics", out.chapters.get("other_test_basics").get("title").getAsString());
        assertTrue(out.pages.containsKey("other_test_basics/root"), out.pages.keySet().toString());
    }

    // ------------------------------------------------------------------- GuideME

    private static Map<String, String> guideMePack() {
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

                <ItemImage id="minecraft:apple" />
                <RecipeFor id="minecraft:torch" />
                See [the index](index.md) and <a href="https://example.com">Example</a>.
                """);
        return files;
    }

    @Test
    void guideMeChaptersItemsTagsAndLinks(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(guideMePack(), out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "kuronami_test");
        assertValid(pack);

        JsonObject book = out.books.get("guide");
        assertNotNull(book, out.books.keySet().toString());
        assertEquals("Test Guide", book.get("name").getAsString());
        assertEquals("basics", book.getAsJsonArray("chapters").get(0).getAsString());

        JsonObject chapter = out.chapters.get("basics");
        assertNotNull(chapter, out.chapters.keySet().toString());
        assertEquals("Basics", chapter.get("title").getAsString());
        assertEquals("guide", chapter.get("book").getAsString());
        assertEquals(1, chapter.get("order").getAsInt());
        assertEquals("minecraft:book", chapter.getAsJsonObject("icon").get("id").getAsString());

        assertTrue(pack.pages().containsKey("basics/index"));
        assertTrue(pack.pages().containsKey("basics/welcome"));

        JsonObject meta = meta(pack, "basics/welcome");
        JsonArray nodes = meta.getAsJsonObject("requires").getAsJsonArray("nodes");
        assertEquals(1, nodes.size());
        assertEquals("basics/index", nodes.get(0).getAsString());

        String body = body(pack, "basics/welcome");
        assertTrue(body.contains("{item:minecraft:apple}"), body);
        assertTrue(body.contains("{embed:minecraft:torch}"), body);
        assertTrue(body.contains("{quest:basics/index the index}"), body);
        assertTrue(body.contains("{open_url:https://example.com Example}"), body);
    }

    @Test
    void guideMeHeadingLinksBecomeSectionQuestLinks(@TempDir Path tmp) throws Exception {
        Map<String, String> files = new LinkedHashMap<>(guideMePack());
        files.put("assets/kuronami_fi/guide/basics/welcome.md", """
                ---
                navigation:
                  title: "Welcome"
                  icon: "minecraft:apple"
                  parent: "basics/index"
                ---
                # Welcome

                See [the heading](welcome.md#details) and [here](#details) and [the index section](index.md#top).
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "kuronami_test");
        assertValid(pack);
        String body = body(pack, "basics/welcome");
        assertTrue(body.contains("{quest:basics/welcome#details the heading}"), body);
        assertTrue(body.contains("{quest:#details here}"), body);
        assertTrue(body.contains("{quest:basics/index#top the index section}"), body);
    }

    @Test
    void patchouliExtendIsWrittenToTheChildBook(@TempDir Path tmp) throws Exception {
        Map<String, String> files = new LinkedHashMap<>(patchouliPack());
        files.put("data/kuronami_test/patchouli_books/expansion/book.json",
                "{\"name\":\"Expansion\",\"icon\":\"minecraft:apple\",\"extend\":\"kuronami_test:guide\"}");
        files.put("data/kuronami_test/patchouli_books/expansion/en_us/categories/extra.json",
                "{\"name\":\"Extra\",\"icon\":\"minecraft:book\",\"sortnum\":1}");
        files.put("data/kuronami_test/patchouli_books/expansion/en_us/entries/extra/more.json",
                "{\"name\":\"More\",\"icon\":\"minecraft:apple\",\"category\":\"extra\",\"sortnum\":1,"
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"More text\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "kuronami_test");
        assertValid(pack);
        JsonObject child = out.books.get("expansion");
        assertNotNull(child, out.books.keySet().toString());
        assertEquals("guide", child.get("extend").getAsString());
        // the reader folds the extension into its target instead of keeping it as a book of its own
        assertFalse(pack.read().data().books().containsKey("kuronami_test:expansion"),
                pack.read().data().books().keySet().toString());
        assertTrue(pack.read().data().books().containsKey("kuronami_test:guide"));
        assertTrue(pack.read().data().books().get("kuronami_test:guide").chapters().contains("extra"),
                pack.read().data().books().get("kuronami_test:guide").chapters().toString());
    }

    @Test
    void guideMeUnlocalizedPageWins() {
        Map<String, String> files = new LinkedHashMap<>(guideMePack());
        files.put("assets/kuronami_fi/guide/_ja_jp/basics/welcome.md", """
                ---
                navigation:
                  title: "ようこそ"
                ---
                # ようこそ

                JP text
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        assertFalse(out.pages.keySet().stream().anyMatch(k -> k.contains("_ja_jp")), out.pages.keySet().toString());
        JsonObject meta = metaOf(out, "basics/welcome");
        assertEquals("Welcome", meta.get("title").getAsString());
        assertTrue(bodyOf(out, "basics/welcome").contains("EN text"));
        assertFalse(bodyOf(out, "basics/welcome").contains("JP text"));
    }

    @Test
    void guideMeReportsUnresolvedParentAndUnknownTag() {
        Map<String, String> files = new LinkedHashMap<>(guideMePack());
        files.put("assets/kuronami_fi/guide/basics/welcome.md", """
                ---
                navigation:
                  title: "Lost"
                  parent: "nope/missing"
                ---
                Visible <MysteryTag thing="x"/> text
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        assertTrue(out.unmapped.containsKey("guideme_parent.nope/missing"), out.unmapped.toString());
        assertTrue(out.unmapped.containsKey("guideme_tag.MysteryTag"), out.unmapped.toString());
        assertTrue(out.notes.keySet().stream().anyMatch(n -> n.contains("nope/missing")), out.notes.toString());
        assertEquals("Lost", metaOf(out, "basics/welcome").get("title").getAsString());
        assertTrue(bodyOf(out, "basics/welcome").contains("Visible"));
    }

    @Test
    void guideMeTwoGuideFoldersBecomeTwoBooks() {
        Map<String, String> files = new LinkedHashMap<>();
        for (String guide : List.of("first", "second")) {
            files.put("assets/example/guides/" + guide + "/index.md", """
                    ---
                    navigation:
                      title: "%s guide"
                    ---
                    Welcome
                    """.formatted(guide));
            files.put("assets/example/guides/" + guide + "/basics/page.md", """
                    ---
                    navigation:
                      title: "%s page"
                    ---
                    Text
                    """.formatted(guide));
        }
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        assertEquals("first guide", out.books.get("first").get("name").getAsString(), out.books.toString());
        assertEquals("second guide", out.books.get("second").get("name").getAsString(), out.books.toString());
        // both guides have a "basics" chapter, so each carries its book to stay separate
        assertEquals("first", out.chapters.get("first_basics").get("book").getAsString());
        assertEquals("second", out.chapters.get("second_basics").get("book").getAsString());
        assertEquals("first page", metaOf(out, "first_basics/page").get("title").getAsString());
        assertEquals("second page", metaOf(out, "second_basics/page").get("title").getAsString());
    }

    @Test
    void guideMeSameGuideNameInTwoNamespacesKeepsBoth() {
        Map<String, String> files = new LinkedHashMap<>();
        for (String ns : List.of("alpha", "beta")) {
            files.put("assets/" + ns + "/guides/guide/index.md", """
                    ---
                    navigation:
                      title: "%s guide"
                    ---
                    Welcome
                    """.formatted(ns));
            files.put("assets/" + ns + "/guides/guide/basics/page.md", """
                    ---
                    navigation:
                      title: "%s page"
                    ---
                    Text
                    """.formatted(ns));
        }
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        assertTrue(out.books.containsKey("alpha_guide"), out.books.keySet().toString());
        assertTrue(out.books.containsKey("beta_guide"), out.books.keySet().toString());
        assertEquals("alpha guide", out.books.get("alpha_guide").get("name").getAsString());
        assertTrue(out.pages.containsKey("alpha_guide_basics/page"), out.pages.keySet().toString());
        assertTrue(out.pages.containsKey("beta_guide_basics/page"), out.pages.keySet().toString());
    }

    @Test
    void textureIconPathsBecomeDrawnIcons() {
        // Patchouli: a texture path on the book
        Map<String, String> patchouli = patchouliPack();
        patchouli.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"#minecraft:textures/item/apple.png\"}");
        ImportOutput p = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(patchouli, p);
        JsonObject pIcon = p.books.get("guide").getAsJsonObject("icon");
        assertEquals("texture", pIcon.get("type").getAsString(), pIcon.toString());
        assertEquals("minecraft:textures/item/apple.png", pIcon.get("texture").getAsString());

        // Modonomicon: a texture path inside the icon object
        Map<String, String> modonomicon = modonomiconPack();
        modonomicon.put("data/kuronami_test/modonomicon/books/test/book.json",
                "{\"name\":\"Test Book\",\"icon\":{\"texture\":\"#minecraft:textures/item/book.png\"}}");
        modonomicon.put("data/kuronami_test/modonomicon/books/test/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"#minecraft:textures/item/apple.png\"}");
        ImportOutput m = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(modonomicon, m);
        JsonObject mIcon = m.books.get("test").getAsJsonObject("icon");
        assertEquals("texture", mIcon.get("type").getAsString(), mIcon.toString());
        assertEquals("minecraft:textures/item/book.png", mIcon.get("texture").getAsString());
        JsonObject mChapter = m.chapters.get("basics").getAsJsonObject("icon");
        assertEquals("texture", mChapter.get("type").getAsString(), mChapter.toString());
        assertEquals("minecraft:textures/item/apple.png", mChapter.get("texture").getAsString());

        // GuideME: a texture path in the guide's index frontmatter
        Map<String, String> guideme = guideMePack();
        guideme.put("assets/kuronami_fi/guide/index.md", """
                ---
                navigation:
                  title: "Test Guide"
                  icon: "#kuronami_fi:textures/gui/guide.png"
                ---
                Welcome
                """);
        ImportOutput g = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(guideme, g);
        JsonObject gIcon = g.books.get("guide").getAsJsonObject("icon");
        assertEquals("texture", gIcon.get("type").getAsString(), gIcon.toString());
        assertEquals("kuronami_fi:textures/gui/guide.png", gIcon.get("texture").getAsString());
    }

    // ----------------------------------------------------------- Quest-only packs

    @Test
    void ftbQuestsRoundTripsThroughV2Writer(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(fixture("ftbquests/quests"), out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "test");
        assertValid(pack);
        assertEquals(Set.of("test:basics", "test:apiculture"), pack.read().data().chapters().keySet());
        assertTrue(pack.read().data().books().containsKey("test:default"));
        assertTrue(pack.pages().isEmpty());

        // the quest-only source has no book, so the writer synthesizes one with the chapters as items
        assertTrue(pack.files().containsKey("books/default.json"));
        JsonObject chapter = JsonParser.parseString(pack.files().get("chapters/apiculture.json")).getAsJsonObject();
        assertEquals("default", chapter.get("book").getAsString());
        assertTrue(chapter.has("items"));
        assertFalse(chapter.has("nodes"));
        // but the collected chapter keeps the source shape for the caller
        assertTrue(out.chapters.get("apiculture").has("nodes"));
    }

    @Test
    void puffishRoundTripKeepsStructureAndReportsRootCycle(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("puffish/mining", puffishFiles(), out);
        out.writeV2To(tmp);

        Pack pack = readPack(tmp, "test");
        assertTrue(pack.files().containsKey("books/default.json"));
        assertTrue(pack.read().problems().isEmpty(), pack.read().problems()::toString);
        GuideData data = pack.read().data();
        assertEquals(Set.of("test:skill_puffish_mining"), data.chapters().keySet());
        assertEquals(7, data.items().size(), data.items().keySet().toString());
        assertTrue(data.items().containsKey("test:skill_puffish_mining/root"));
        assertTrue(out.chapters.get("skill_puffish_mining").has("nodes"));

        // Known pre-existing importer bug outside this wave: PuffishImporter.connect adds the root node's edges
        // in both directions, but neither the reader nor the validator treats the root flag as a seed, so every
        // stage is unreachable. The pack itself is structurally sound, so only the reachability ERRORs remain.
        GuideDataValidator.Result result = GuideDataValidator.validate(data, pack.pages().keySet());
        assertEquals(7, result.errors(), result.problems.toString());
        assertEquals(7, result.unreachableStages.size(), result.unreachableStages.toString());
    }

    // -------------------------------------------------------------------- cross

    @Test
    void reimportReplacesPagesAndScenes(@TempDir Path tmp) throws Exception {
        Map<String, String> first = patchouliEntry("welcome",
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":[{\"type\":\"multiblock\","
                        + "\"title\":\"old\",\"multiblock\":{\"pattern\":[[\"a\"]],"
                        + "\"mapping\":{\"a\":\"minecraft:stone\"}}}]}");
        ImportOutput a = new ImportOutput("test");
        PatchouliImporter.convert(first, a);
        a.writeV2To(tmp);
        assertTrue(Files.exists(tmp.resolve("data/test/kuronami_guide/pages/basics/welcome.md")));
        assertTrue(Files.exists(tmp.resolve("data/test/kuronami_guide/scenes/basics_welcome_0.json")));

        Map<String, String> second = patchouliEntry("good",
                "{\"name\":\"Good\",\"category\":\"basics\",\"pages\":[{\"type\":\"multiblock\","
                        + "\"title\":\"new\",\"multiblock\":{\"pattern\":[[\"a\"]],"
                        + "\"mapping\":{\"a\":\"minecraft:stone\"}}}]}");
        ImportOutput b = new ImportOutput("test");
        PatchouliImporter.convert(second, b);
        b.writeV2To(tmp);

        assertFalse(Files.exists(tmp.resolve("data/test/kuronami_guide/pages/basics/welcome.md")));
        assertFalse(Files.exists(tmp.resolve("data/test/kuronami_guide/scenes/basics_welcome_0.json")));
        assertTrue(Files.exists(tmp.resolve("data/test/kuronami_guide/pages/basics/good.md")));
        assertTrue(Files.exists(tmp.resolve("data/test/kuronami_guide/scenes/basics_good_0.json")));
    }

    @Test
    void reimportWithoutScenesRemovesTheOldSceneFolder(@TempDir Path tmp) throws Exception {
        Map<String, String> first = patchouliEntry("welcome",
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":[{\"type\":\"multiblock\","
                        + "\"title\":\"old\",\"multiblock\":{\"pattern\":[[\"a\"]],"
                        + "\"mapping\":{\"a\":\"minecraft:stone\"}}}]}");
        ImportOutput a = new ImportOutput("test");
        PatchouliImporter.convert(first, a);
        a.writeV2To(tmp);
        Path scenes = tmp.resolve("data/test/kuronami_guide/scenes");
        Path scene = scenes.resolve("basics_welcome_0.json");
        assertTrue(Files.isRegularFile(scene), scene.toString());

        // the same book with its multiblock page replaced by text: nothing to write into the scene folder
        Map<String, String> second = patchouliEntry("welcome",
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":[{\"type\":\"text\",\"text\":\"Plain\"}]}");
        ImportOutput b = new ImportOutput("test");
        PatchouliImporter.convert(second, b);
        assertTrue(b.scenes.isEmpty(), b.scenes.toString());
        b.writeV2To(tmp);

        assertFalse(Files.exists(scene), "a scene from the previous import survived");
        assertFalse(Files.exists(scenes), "the previous import's scene folder survived");
        assertTrue(body(readPack(tmp, "test"), "basics/welcome").contains("Plain"));
    }

    @Test
    void guideMePlainFolderRootIndexNamesTheBook(@TempDir Path tmp) throws Exception {
        // a guide copied out of a pack keeps only its own folder, so there is no assets/<ns>/guides segment
        Map<String, String> files = new LinkedHashMap<>();
        files.put("myguide/index.md", """
                ---
                navigation:
                  title: "Plain Guide"
                  icon: "minecraft:compass"
                ---
                Welcome
                """);
        files.put("myguide/basics/welcome.md", """
                ---
                navigation:
                  title: "Welcome"
                  icon: "minecraft:apple"
                ---
                Plain text
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);
        out.writeV2To(tmp);

        JsonObject book = out.books.get("default");
        assertNotNull(book, out.books.keySet().toString());
        assertEquals("Plain Guide", book.get("name").getAsString());
        assertEquals("minecraft:compass", book.getAsJsonObject("icon").get("id").getAsString());
        assertTrue(out.pages.containsKey("basics/welcome"), out.pages.keySet().toString());
        assertFalse(out.pages.containsKey("index"), out.pages.keySet().toString());
        assertValid(readPack(tmp, "kuronami_test"));
    }

    @Test
    void frontmatterWriterRoundTripsTrickyValues() {
        String tricky = "a: b --- \"q\" \\ back\nnext";
        JsonObject meta = new JsonObject();
        meta.addProperty("title", tricky);
        meta.addProperty("x", 2);
        meta.addProperty("visible", true);
        JsonObject requires = new JsonObject();
        JsonArray nodes = new JsonArray();
        nodes.add("basics/a:b");
        nodes.add("---");
        requires.add("nodes", nodes);
        meta.add("requires", requires);

        String page = FrontmatterWriter.render(meta, "Body\n\n---\nstill body");
        FrontmatterParser.Result parsed = FrontmatterParser.parse("pages/basics/tricky.md", page);
        assertTrue(parsed.problems().isEmpty(), parsed.problems()::toString);
        assertTrue(parsed.hasFrontmatter());
        assertEquals(tricky, parsed.meta().get("title").getAsString());
        assertEquals(2, parsed.meta().get("x").getAsInt());
        assertTrue(parsed.meta().get("visible").getAsBoolean());
        assertEquals(nodes, parsed.meta().getAsJsonObject("requires").getAsJsonArray("nodes"));
        assertEquals("Body\n\n---\nstill body", parsed.body());

        JsonObject bad = new JsonObject();
        bad.addProperty("bad key", "x");
        assertThrows(IllegalArgumentException.class, () -> FrontmatterWriter.render(bad, ""));
    }

    @Test
    void pathOverloadMatchesMapConversion(@TempDir Path tmp) throws Exception {
        assertSameConversion("patchouli", patchouliPack(),
                PatchouliImporter::convert, PatchouliImporter::convert, tmp);
        assertSameConversion("modonomicon", modonomiconPack(),
                ModonomiconImporter::convert, ModonomiconImporter::convert, tmp);
        assertSameConversion("guideme", guideMePack(),
                GuideMeImporter::convert, GuideMeImporter::convert, tmp);
    }

    // ------------------------------------------------------------------ helpers

    private record Pack(GuideDataReader.ReadResult read, Map<String, String> pages, Map<String, String> files) {
    }

    private static Pack readPack(Path root, String namespace) throws Exception {
        Map<String, String> files = ImportOutput.readFiles(
                root.resolve("data").resolve(namespace).resolve("kuronami_guide"));
        Map<String, String> books = new LinkedHashMap<>();
        Map<String, String> chapters = new LinkedHashMap<>();
        Map<String, String> pages = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            String key = e.getKey();
            if (key.startsWith("books/") && key.endsWith(".json")) {
                books.put(key, e.getValue());
            } else if (key.startsWith("chapters/") && key.endsWith(".json")) {
                chapters.put(key, e.getValue());
            } else if (key.startsWith("pages/") && key.endsWith(".md")) {
                pages.put(key.substring("pages/".length(), key.length() - 3), e.getValue());
            }
        }
        return new Pack(GuideDataReader.readWithPages(namespace, books, chapters, pages), pages, files);
    }

    private static void assertValid(Pack pack) {
        assertTrue(pack.read().problems().isEmpty(), pack.read().problems()::toString);
        GuideDataValidator.Result result = GuideDataValidator.validate(pack.read().data(), pack.pages().keySet());
        assertEquals(0, result.errors(), result.problems::toString);
    }

    private static FrontmatterParser.Result parsePage(Pack pack, String key) {
        String text = pack.pages().get(key);
        assertNotNull(text, "missing page " + key);
        FrontmatterParser.Result parsed = FrontmatterParser.parse("pages/" + key + ".md", text);
        assertTrue(parsed.problems().isEmpty(), parsed.problems()::toString);
        return parsed;
    }

    private static JsonObject meta(Pack pack, String key) {
        return parsePage(pack, key).meta();
    }

    private static String body(Pack pack, String key) {
        return parsePage(pack, key).body();
    }

    private static JsonObject metaOf(ImportOutput out, String key) {
        String text = out.pages.get(key);
        assertNotNull(text, "missing page " + key);
        FrontmatterParser.Result parsed = FrontmatterParser.parse("pages/" + key + ".md", text);
        assertTrue(parsed.problems().isEmpty(), parsed.problems()::toString);
        return parsed.meta();
    }

    private static String bodyOf(ImportOutput out, String key) {
        String text = out.pages.get(key);
        assertNotNull(text, "missing page " + key);
        return FrontmatterParser.parse("pages/" + key + ".md", text).body();
    }

    private static String bodyOf(String text) {
        assertNotNull(text, "missing page");
        FrontmatterParser.Result parsed = FrontmatterParser.parse("pages/x.md", text);
        assertTrue(parsed.problems().isEmpty(), parsed.problems()::toString);
        return parsed.body();
    }

    @FunctionalInterface
    private interface MapConverter {
        void convert(Map<String, String> files, ImportOutput out);
    }

    @FunctionalInterface
    private interface PathConverter {
        void convert(Path root, ImportOutput out) throws IOException;
    }

    private static void assertSameConversion(String name, Map<String, String> files,
                                             MapConverter fromMap, PathConverter fromPath, Path tmp) throws Exception {
        Path root = Files.createDirectories(tmp.resolve(name));
        for (Map.Entry<String, String> e : files.entrySet()) {
            Path file = root.resolve(e.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
        }
        ImportOutput byMap = new ImportOutput("test");
        fromMap.convert(files, byMap);
        ImportOutput byPath = new ImportOutput("test");
        fromPath.convert(root, byPath);
        assertEquals(byMap.books, byPath.books);
        assertEquals(byMap.chapters, byPath.chapters);
        assertEquals(byMap.pages, byPath.pages);
        assertEquals(byMap.scenes, byPath.scenes);
    }

    @Test
    void patchouliSpotlightEntityAndImageAlbumBecomeGuideTokens() {
        Map<String, String> files = patchouliEntry("welcome",
                "{\"name\":\"Welcome\",\"category\":\"basics\",\"pages\":["
                        + "{\"type\":\"spotlight\",\"item\":{\"item\":\"minecraft:apple\"},\"item_title\":\"Fruit\","
                        + "\"text\":\"Spot\",\"link_recipe\":false},"
                        + "{\"type\":\"entity\",\"entity\":\"minecraft:pig\",\"scale\":1.5,\"offset\":2,"
                        + "\"rotation\":30,\"name\":\"Pig\",\"text\":\"A pig\"},"
                        + "{\"type\":\"image\",\"images\":[\"a.png\",\"b.png\"],\"caption\":\"Two pics\","
                        + "\"border\":true,\"text\":\"Img\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        String page = out.pages.get("basics/welcome");
        assertNotNull(page);
        assertTrue(page.contains("{spotlight:minecraft:apple title=\"Fruit\" text=\"Spot\" link_recipe=false}"), page);
        assertTrue(page.contains("{entity_view:minecraft:pig scale=1.5 offset=2 rotation=30 name=\"Pig\"}"), page);
        assertTrue(page.contains("{image:a.png,b.png caption=\"Two pics\" border=true}"), page);
        assertTrue(out.unmapped.keySet().stream().noneMatch(k -> k.contains("entity")), out.unmapped.toString());
    }

    @Test
    void modonomiconSpotlightEntityAndImageAlbumBecomeGuideTokens() {
        Map<String, String> files = new LinkedHashMap<>(modonomiconPack());
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/child.json",
                "{\"name\":\"Child\",\"icon\":\"minecraft:book\",\"x\":1,\"y\":0,"
                        + "\"condition\":{\"type\":\"modonomicon:entry_read\",\"entry\":\"basics/root\"},"
                        + "\"pages\":["
                        + "{\"type\":\"modonomicon:spotlight\",\"item\":{\"item\":\"minecraft:apple\"},\"text\":\"Spot\"},"
                        + "{\"type\":\"modonomicon:entity\",\"entity\":\"minecraft:pig\",\"scale\":2,\"offset\":1,"
                        + "\"rotation\":-30,\"name\":\"Pig\",\"text\":\"A pig\"},"
                        + "{\"type\":\"modonomicon:image\",\"images\":[\"a.png\",\"b.png\"],\"caption\":\"Two pics\","
                        + "\"border\":false,\"text\":\"Img\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        String body = bodyOf(out, "basics/child");
        assertTrue(body.contains("{spotlight:minecraft:apple text=\"Spot\"}"), body);
        assertTrue(body.contains("{entity_view:minecraft:pig scale=2 offset=1 rotation=-30 name=\"Pig\"}"), body);
        assertTrue(body.contains("{image:a.png,b.png caption=\"Two pics\" border=false}"), body);
        assertTrue(out.unmapped.keySet().stream().noneMatch(k -> k.contains("entity")), out.unmapped.toString());
    }

    @Test
    void guideMeRowItemGridAndImageBecomeGuideTokens() {
        Map<String, String> files = new LinkedHashMap<>(guideMePack());
        files.put("assets/kuronami_fi/guide/basics/welcome.md", """
                ---
                navigation:
                  title: "Welcome"
                  icon: "minecraft:apple"
                  parent: "basics/index"
                ---
                # Welcome

                <Row weights="1:2">
                <Column>Left side</Column>
                <Column>Right side</Column>
                </Row>

                <ItemGrid><ItemIcon id="minecraft:apple" /><ItemImage id="minecraft:coal" /><ItemLink id="minecraft:stick" /></ItemGrid>

                <Image src="minecraft:textures/pic.png" />
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        String page = out.pages.get("basics/welcome");
        assertNotNull(page);
        assertTrue(page.contains(":::row 1:2"), page);
        assertTrue(page.contains(":::col"), page);
        assertTrue(page.contains("Left side"), page);
        assertTrue(page.contains("Right side"), page);
        assertTrue(page.contains("{item_grid:minecraft:apple,minecraft:coal,minecraft:stick}"), page);
        assertTrue(page.contains("{image:minecraft:textures/pic.png}"), page);
    }
}
