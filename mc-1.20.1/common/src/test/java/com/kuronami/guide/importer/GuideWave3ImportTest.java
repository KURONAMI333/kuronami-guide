package com.kuronami.guide.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.kuronami.guide.scene.SceneSpec;

/** Wave3: Patchouli quest 変換と GuideME の GameScene/scene 注釈取り込みの検証。 */
class GuideWave3ImportTest {

    private static String allPages(ImportOutput out) {
        return String.join("\n", out.pages.values());
    }

    private static ImportOutput patchouli(String pageJson) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/quest_entry.json",
                "{\"name\":\"Quest entry\",\"icon\":\"minecraft:apple\",\"category\":\"basics\","
                        + "\"pages\":[" + pageJson + "]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);
        return out;
    }

    @Test
    void patchouliQuestPageBecomesQuestCard() {
        ImportOutput out = patchouli(
                "{\"type\":\"quest\",\"trigger\":\"kuronami_test:first_task\","
                        + "\"title\":\"First task\",\"text\":\"Do work.\"}");
        String body = allPages(out);
        assertTrue(body.contains("{quest_card:kuronami_test:first_task title=\"First task\"}"), body);
        assertTrue(body.contains("Do work."), body);
        assertFalse(out.unmapped.containsKey("patchouli_page.quest"), out.unmapped.toString());
    }

    @Test
    void patchouliQuestWithoutTriggerKeepsTextOnly() {
        ImportOutput out = patchouli("{\"type\":\"quest\",\"title\":\"No trigger\",\"text\":\"Just text.\"}");
        String body = allPages(out);
        assertFalse(body.contains("{quest_card:"), body);
        assertTrue(body.contains("Just text."), body);
        assertFalse(out.unmapped.containsKey("patchouli_page.quest"), out.unmapped.toString());
    }

    private static ImportOutput guideMe(String welcomeBody) {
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
                """ + welcomeBody);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);
        return out;
    }

    @Test
    void gameSceneBecomesSpecWithIsometricAndAnnotations() {
        ImportOutput out = guideMe("""
                # Machine

                <GameScene id="first_machine" title="First machine">
                <Block id="minecraft:stone_bricks" x="0" y="0" z="0"/>
                <Block id="stone" x="1" y="0" z="0"/>
                <IsometricCamera/>
                <DiamondAnnotation x="0.5" y="1.5" z="0.5" color="#ffd700" tooltip="kr.first.top"/>
                <BoxAnnotation from="0,0,0" to="1,1,1" tooltip="kr.first.box"/>
                </GameScene>
                """);
        String page = out.pages.get("basics/welcome");
        assertNotNull(page, out.pages.keySet().toString());
        assertTrue(page.contains("{scene:kuronami_test:first_machine}"), page);
        JsonObject scene = out.scenes.get("first_machine");
        assertNotNull(scene, "GameScene が scenes に入る");
        SceneSpec.Result result = SceneSpec.parse(scene);
        assertTrue(result.ok(), result.errors().toString());
        SceneSpec spec = result.spec();
        assertEquals("isometric", spec.projection());
        assertTrue(spec.isIsometric());
        assertEquals(2, spec.blocks().size());
        assertEquals(2, spec.annotations().size());
        assertTrue(spec.annotations().stream().anyMatch(a -> a instanceof SceneSpec.DiamondAnnotation d
                && d.pos().x() == 0.5 && "#ffd700".equals(d.color())));
        assertTrue(spec.annotations().stream().anyMatch(a -> a instanceof SceneSpec.BoxAnnotation b
                && "kr.first.box".equals(b.tooltip())));
    }

    @Test
    void gameSceneWithPerspectiveCameraAndLineAnnotation() {
        ImportOutput out = guideMe("""
                <GameScene id="lit" title="Lit">
                <Block id="minecraft:stone" x="0" y="0" z="0"/>
                <PerspectiveCamera/>
                <LineAnnotation from="0,0,1" to="1,1,1" color="#00ff00"/>
                </GameScene>
                """);
        SceneSpec.Result result = SceneSpec.parse(out.scenes.get("lit"));
        assertTrue(result.ok(), result.errors().toString());
        assertEquals("perspective", result.spec().projection());
        assertEquals(1, result.spec().annotations().size());
        assertTrue(result.spec().annotations().get(0) instanceof SceneSpec.LineAnnotation);
        assertEquals("#00ff00", ((SceneSpec.LineAnnotation) result.spec().annotations().get(0)).color());
    }

    @Test
    void multiblockShapeBecomesScene() {
        ImportOutput out = guideMe("""
                <MultiblockShape id="big" title="Big">
                <Block id="minecraft:iron_block" x="0" y="0" z="0"/>
                </MultiblockShape>
                """);
        assertTrue(out.pages.get("basics/welcome").contains("{scene:kuronami_test:big}"));
        assertTrue(out.scenes.containsKey("big"));
    }

    @Test
    void importStructureBecomesStructureScene() {
        ImportOutput out = guideMe("""
                <ImportStructure id="example:broken_machine" title="Broken machine"/>
                """);
        assertTrue(out.pages.get("basics/welcome").contains("{scene:kuronami_test:broken_machine}"));
        SceneSpec.Result result = SceneSpec.parse(out.scenes.get("broken_machine"));
        assertTrue(result.ok(), result.errors().toString());
        assertTrue(result.spec().hasStructure());
        assertEquals("example:broken_machine", result.spec().structure());
    }

    @Test
    void emptyGameSceneIsUnknownAndLeavesNoToken() {
        ImportOutput out = guideMe("""
                <GameScene id="hollow" title="Hollow"/>
                """);
        assertFalse(out.scenes.containsKey("hollow"));
        assertTrue(out.unmapped.containsKey("guideme_scene.gamescene"), out.unmapped.toString());
        assertFalse(out.pages.get("basics/welcome").contains("{scene:kuronami_test:hollow}"));
    }

    private static ImportOutput patchouliEntry(String entryJson, String categoriesJson) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json", categoriesJson);
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/entry.json", entryJson);
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);
        return out;
    }

    @Test
    void patchouliParentCategoryBecomesChapterGroup() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/root.json",
                "{\"name\":\"Root\",\"icon\":\"minecraft:book\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/child.json",
                "{\"name\":\"Child\",\"icon\":\"minecraft:book\",\"parent\":\"root\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/child/e.json",
                "{\"name\":\"E\",\"icon\":\"minecraft:apple\",\"category\":\"child\",\"pages\":[{\"type\":\"text\",\"text\":\"Hi.\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);
        JsonObject child = null;
        for (JsonObject ch : out.chapters.values()) {
            if ("Child".equals(ch.has("title") ? ch.get("title").getAsString() : "")) {
                child = ch;
            }
        }
        assertNotNull(child, out.chapters.toString());
        assertTrue(child.has("group"), child.toString());
        assertFalse(out.unmapped.keySet().stream().anyMatch(k -> k.contains("parent")), out.unmapped.toString());
    }

    @Test
    void patchouliAdvancementFlagTurninAndReadByDefaultConvert() {
        ImportOutput modFlag = patchouliEntry(
                "{\"name\":\"E\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"flag\":\"mod:jei\","
                        + "\"advancement\":\"kuronami_test:first\",\"turnin\":\"kuronami_test:done\","
                        + "\"read_by_default\":true,\"pages\":[{\"type\":\"text\",\"text\":\"Hi.\"}]}",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        String page = String.join("\n", modFlag.pages.values());
        assertTrue(page.contains("\"mod_loaded\""), page);
        assertTrue(page.contains("\"jei\""), page);
        assertTrue(page.contains("\"advancement\""), page);
        assertTrue(page.contains("kuronami_test:first"), page);
        assertTrue(page.contains("kuronami_test:done"), page);
        assertTrue(page.contains("read_by_default"), page);
        assertTrue(modFlag.unmapped.keySet().stream()
                .noneMatch(k -> k.contains("advancement") || k.contains("flag") || k.contains("turnin")
                        || k.contains("read_by_default")), modFlag.unmapped.toString());

        ImportOutput negated = patchouliEntry(
                "{\"name\":\"E\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"flag\":\"!mod:jei\","
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"Hi.\"}]}",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        String negPage = String.join("\n", negated.pages.values());
        assertTrue(negPage.contains("\"not\""), negPage);
        assertTrue(negPage.contains("\"jei\""), negPage);

        ImportOutput custom = patchouliEntry(
                "{\"name\":\"E\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"flag\":\"seen_intro\","
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"Hi.\"}]}",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        String customPage = String.join("\n", custom.pages.values());
        assertTrue(customPage.contains("flag_seen_intro"), customPage);
    }

    @Test
    void recipesForExpandsEveryIdOnItsOwnLine() {
        ImportOutput out = guideMe("""
                <RecipesFor id="minecraft:apple, minecraft:stick"/>
                """);
        String page = out.pages.get("basics/welcome");
        assertTrue(page.contains("{embed:minecraft:apple}\n{embed:minecraft:stick}"), page);

        ImportOutput byIds = guideMe("""
                <RecipesFor ids="minecraft:apple minecraft:stick"/>
                """);
        assertTrue(byIds.pages.get("basics/welcome")
                .contains("{embed:minecraft:apple}\n{embed:minecraft:stick}"), byIds.pages.get("basics/welcome"));

        ImportOutput single = guideMe("""
                <RecipesFor id="minecraft:apple"/>
                """);
        assertTrue(single.pages.get("basics/welcome").contains("{embed:minecraft:apple}"),
                single.pages.get("basics/welcome"));
        assertFalse(single.pages.get("basics/welcome").contains("{embed:minecraft:apple}\n{embed:"),
                single.pages.get("basics/welcome"));
    }
}
