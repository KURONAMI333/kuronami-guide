package com.kuronami.guide.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.GuideDataValidator;
import com.kuronami.questtree.data.FileSettings;
import com.kuronami.questtree.data.ProgressModel;
import com.kuronami.questtree.progress.PlayerProgress;
import com.kuronami.questtree.progress.ProgressRules;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuideBundleMapperTest {

    private static final String BOOK = """
            {"values": {"skill": {"owner": "team", "per_level": 100}},
             "features": {"hud": false, "reveal": "all"},
             "settings": {"wiki_url": "https://example.invalid"}}
            """;

    private static GuideBundleMapper.Result map(String chapter) {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", BOOK),
                Map.of("chapters/p1.json", chapter));
        return GuideBundleMapper.map(data, new JsonObject());
    }

    private static GuideBundleMapper.Result mapWithBook(String book, String chapter) {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", book),
                Map.of("chapters/p1.json", chapter));
        return GuideBundleMapper.map(data, new JsonObject());
    }

    private static JsonObject bundleChapter(GuideBundleMapper.Result mapped) {
        return mapped.bundle().getAsJsonObject("chapters").getAsJsonObject("test:p1");
    }

    private static JsonObject node(GuideBundleMapper.Result mapped, String id) {
        return bundleChapter(mapped).getAsJsonObject("nodes").getAsJsonObject(id);
    }

    @Test
    void stageZeroCarriesTasksRewardsRepeatAndPresentation() {
        GuideBundleMapper.Result mapped = map("""
                {"book": "test:main", "points": {"pool": "skill"}, "layout": "research",
                 "items": {"a": {"x": 2, "y": 0, "icon": {"id": "minecraft:book"},
                   "tasks": [{"type": "checkmark"}],
                   "rewards": [{"type": "item", "item": {"id": "minecraft:apple"}}],
                   "lifetime": {"reset_after": 10, "max": 3, "reset": "weekly"},
                   "page": "local_page", "summary": "short"}}}
                """);
        JsonObject chapter = bundleChapter(mapped);
        JsonObject a = node(mapped, "a");

        assertEquals("research", chapter.get("layout").getAsString());
        assertEquals("test:main", chapter.get("group").getAsString());
        assertEquals(100, chapter.getAsJsonObject("points").get("per_level").getAsInt());
        assertFalse(chapter.getAsJsonObject("points").has("owner"));
        assertEquals("https://example.invalid",
                mapped.bundle().getAsJsonObject("settings").get("wiki_url").getAsString());
        assertEquals("test:main", mapped.bundle().getAsJsonArray("groups").get(0)
                .getAsJsonObject().get("id").getAsString());
        assertTrue(mapped.bundle().getAsJsonArray("restrictions").isEmpty());

        assertEquals(1, a.getAsJsonArray("tasks").size());
        assertEquals(1, a.getAsJsonArray("rewards").size());
        assertEquals(10, a.getAsJsonObject("repeat").get("cooldown").getAsLong());
        assertEquals(3, a.getAsJsonObject("repeat").get("max").getAsInt());
        assertEquals("weekly", a.getAsJsonObject("repeat").get("reset").getAsString());
        assertEquals("local_page", a.get("page").getAsString());
        assertEquals("short", a.get("summary").getAsString());
        assertFalse(a.has("guide_page"));
        assertFalse(a.getAsJsonObject("features").get("hud").getAsBoolean());
    }

    @Test
    void itemStageMinOneBecomesARequiresNode() {
        GuideBundleMapper.Result mapped = map("""
                {"items": {"a": {"tasks": [{"type": "checkmark"}]},
                           "b": {"visible": {"type": "item_stage", "item": "a", "min": 1},
                                 "opens": {"all": [{"type": "item_stage", "item": "a", "min": 1},
                                                   {"type": "mod_loaded", "mod": "create"}]}}}}
                """);
        JsonObject req = node(mapped, "b").getAsJsonObject("requires");
        assertEquals("all", req.get("mode").getAsString());
        assertEquals("p1/a", req.getAsJsonArray("nodes").get(0).getAsString());
        assertEquals("create", req.getAsJsonArray("mods").get(0).getAsString());
        assertTrue(mapped.problems().stream().noneMatch(p -> p.path().contains(".opens")));
    }

    @Test
    void anyGateKeepsItsModeAndTheV1EngineReadsIt() {
        GuideBundleMapper.Result mapped = map("""
                {"items": {"a": {"tasks": [{"type": "checkmark"}]},
                           "b": {"tasks": [{"type": "checkmark"}]},
                           "c": {"opens": {"any": [{"type": "item_stage", "item": "a", "min": 1},
                                                   {"type": "item_stage", "item": "b", "min": 1}]}}}}
                """);
        JsonObject req = node(mapped, "c").getAsJsonObject("requires");
        assertEquals("any", req.get("mode").getAsString());
        assertEquals(1, req.get("min").getAsInt());

        ProgressModel model = ProgressModel.of(mapped.bundle());
        ProgressRules rules = new ProgressRules(model);
        PlayerProgress p = new PlayerProgress();
        assertFalse(rules.reachable(p, model.nodes.get("test:p1/c")));
        p.completed.add("test:p1/a");
        assertTrue(rules.reachable(p, model.nodes.get("test:p1/c")));
        assertEquals(ProgressRules.State.OPEN, rules.state(p, model.nodes.get("test:p1/c")));
    }

    @Test
    void combiningTwoGatesDoesNotLoosenEitherAllSide() {
        GuideBundleMapper.Result mapped = map("""
                {"items": {"a": {"tasks": [{"type": "checkmark"}]},
                           "b": {"tasks": [{"type": "checkmark"}]},
                           "c": {"tasks": [{"type": "checkmark"}]},
                           "d": {"visible": {"all": [{"type": "item_stage", "item": "a", "min": 1},
                                                     {"type": "item_stage", "item": "b", "min": 1}], "min": 1},
                                 "opens": {"all": [{"type": "item_stage", "item": "b", "min": 1},
                                                   {"type": "item_stage", "item": "c", "min": 1}], "min": 1}}}}
                """);
        JsonObject req = node(mapped, "d").getAsJsonObject("requires");
        assertEquals(3, req.getAsJsonArray("nodes").size());
        assertEquals(2, req.get("min").getAsInt(), "both 'one of these' sides are still required");
    }

    @Test
    void conditionsV1CannotExpressStayClosed() {
        String[] gates = {
                "{\"type\": \"value\", \"value\": \"skill\", \"min\": 5}",
                "{\"type\": \"item_stage\", \"item\": \"a\", \"min\": 2}",
                "{\"all\": [{\"type\": \"item_stage\", \"item\": \"a\", \"min\": 1},"
                        + "{\"type\": \"value\", \"value\": \"skill\", \"min\": 1}]}",
                "{\"any\": [{\"type\": \"item_stage\", \"item\": \"a\", \"min\": 1},"
                        + "{\"type\": \"mod_loaded\", \"mod\": \"create\"}]}",
                "{\"not\": {\"type\": \"item_stage\", \"item\": \"a\", \"min\": 1}}"
        };
        for (String gate : gates) {
            GuideBundleMapper.Result mapped = map("""
                    {"items": {"a": {"tasks": [{"type": "checkmark"}]},
                               "b": {"opens": %s, "tasks": [{"type": "checkmark"}]}}}
                    """.formatted(gate));
            JsonObject req = node(mapped, "b").getAsJsonObject("requires");
            assertEquals(GuideBundleMapper.UNKNOWN_GATE_MOD, req.getAsJsonArray("mods").get(0).getAsString(),
                    gate);
            assertEquals(Integer.MAX_VALUE, req.get("points").getAsInt(), gate);
            assertTrue(mapped.problems().stream().anyMatch(p -> p.path().endsWith(".opens")), gate);

            ProgressModel model = ProgressModel.of(mapped.bundle());
            ProgressRules rules = new ProgressRules(model);
            PlayerProgress p = new PlayerProgress();
            assertFalse(rules.unlocked(p, model.nodes.get("test:p1/b")), gate);
            assertEquals(ProgressRules.State.LOCKED, rules.state(p, model.nodes.get("test:p1/b")), gate);
        }
    }

    @Test
    void laterStagesBecomeRanksAndWhatRanksCannotHoldIsReported() {
        GuideBundleMapper.Result mapped = map("""
                {"items": {"a": {"stages": [
                  {"tasks": [{"type": "checkmark"}], "rewards": [{"type": "item", "item": {"id": "minecraft:apple"}}]},
                  {"opens": {"type": "item_stage", "item": "a", "min": 1},
                   "tasks": [{"type": "checkmark"}],
                   "rewards": [{"type": "item", "item": {"id": "minecraft:diamond"}}],
                   "page": "later"}]}}}
                """);
        JsonObject a = node(mapped, "a");
        assertEquals(2, a.getAsJsonArray("ranks").size());
        // ranks[0] = stage 0 (cost + rewards only)
        JsonObject rank0 = a.getAsJsonArray("ranks").get(0).getAsJsonObject();
        assertEquals(a.get("cost"), rank0.get("cost"), "rank 0 costs what stage 0 costs");
        assertEquals(a.get("rewards"), rank0.get("rewards"), "rank 0 pays what stage 0 pays");
        assertFalse(rank0.has("page"));
        assertFalse(rank0.has("tasks"), "stage 0's tasks stay on the node only");
        assertTrue(rank0.get(GuideBundleMapper.NODE_STAGE).getAsBoolean(), "rank 0 is marked as the node's own stage");
        // ranks[1] = stage 1 (cost + rewards only, unsupported fields warned)
        JsonObject rank1 = a.getAsJsonArray("ranks").get(1).getAsJsonObject();
        assertEquals(0, rank1.get("cost").getAsInt());
        assertEquals("minecraft:diamond", rank1.getAsJsonArray("rewards").get(0).getAsJsonObject()
                .getAsJsonObject("item").get("id").getAsString());
        assertEquals("later", rank1.get("page").getAsString());
        assertTrue(mapped.problems().stream().anyMatch(p -> p.message().contains("v1 ranks cannot hold")
                && p.message().contains("opens") && p.message().contains("tasks")));
        assertEquals(ProgressRules.State.OPEN,
                new ProgressRules(ProgressModel.of(mapped.bundle()))
                        .state(new PlayerProgress(), ProgressModel.of(mapped.bundle()).nodes.get("test:p1/a")));
    }

    @Test
    void twoStageSkillMapsToTwoRanksWithCorrectRewards() {
        GuideBundleMapper.Result mapped = map("""
                {"points": {"pool": "skill"},
                 "items": {"a": {"stages": [
                   {"cost": [{"type": "value", "value": "skill", "amount": 1}],
                    "rewards": [{"type": "attribute", "attribute": "minecraft:generic.max_health", "value": 2, "operation": "addition"}]},
                   {"cost": [{"type": "value", "value": "skill", "amount": 1}],
                    "rewards": [{"type": "attribute", "attribute": "minecraft:generic.armor", "value": 1, "operation": "addition"}]}]}}}
                """);
        JsonObject a = node(mapped, "a");
        assertEquals(2, a.getAsJsonArray("ranks").size(), "2-stage skill should have 2 ranks");
        
        ProgressModel model = ProgressModel.of(mapped.bundle());
        ProgressModel.Node n = model.nodes.get("test:p1/a");
        assertEquals(2, n.ranks, "ProgressModel n.ranks should be 2");
        
        ProgressRules rules = new ProgressRules(model);
        List<JsonObject> rank0Rewards = rules.rewardsOfRank(n, 0);
        List<JsonObject> rank1Rewards = rules.rewardsOfRank(n, 1);
        
        assertEquals(1, rank0Rewards.size(), "rank 0 should have 1 reward");
        assertEquals("attribute", rank0Rewards.get(0).get("type").getAsString());
        assertEquals("minecraft:generic.max_health", rank0Rewards.get(0).get("attribute").getAsString());
        
        assertEquals(1, rank1Rewards.size(), "rank 1 should have 1 reward");
        assertEquals("attribute", rank1Rewards.get(0).get("type").getAsString());
        assertEquals("minecraft:generic.armor", rank1Rewards.get(0).get("attribute").getAsString());

    }

    @Test
    void costsUseTheChapterValueAndOtherCostsStayInTheBundle() {
        GuideBundleMapper.Result mapped = map("""
                {"points": {"pool": "skill"},
                 "items": {"a": {"cost": [{"type": "value", "value": "skill", "amount": 3}]},
                           "b": {"cost": [{"type": "value", "value": "insight", "amount": 2}]}}}
                """);
        assertEquals(3, node(mapped, "a").get("cost").getAsInt());
        assertTrue(node(mapped, "b").get("cost").isJsonArray());
        assertTrue(mapped.problems().stream().anyMatch(p -> p.path().endsWith(".cost")));
    }

    @Test
    void pageBecomesGuidePageOnlyForAnExternalReference() {
        GuideBundleMapper.Result mapped = map("""
                {"items": {"a": {"page": "patchouli:book/page"},
                           "b": {"page": "local_page"}}}
                """);
        assertEquals("patchouli:book/page", node(mapped, "a").get("guide_page").getAsString());
        assertEquals("local_page", node(mapped, "b").get("page").getAsString());
        assertFalse(node(mapped, "b").has("guide_page"));
    }

    @Test
    void theShippedTestDatapackIsValidAndOpensItsFirstQuest() throws IOException {
        String root = "/fixtures/kuronami_guide_testpack/";
        GuideData data = GuideDataReader.read("kuronami_fi",
                Map.of("books/main.json", fixture(root + "data/kuronami_fi/kuronami_guide/books/main.json")),
                Map.of(
                        "chapters/basics.json", fixture(root + "data/kuronami_fi/kuronami_guide/chapters/basics.json"),
                        "chapters/machines.json", fixture(root + "data/kuronami_fi/kuronami_guide/chapters/machines.json")));
        GuideDataValidator.Result checked = GuideDataValidator.validate(data, Set.of(
                "basics/first", "basics/second", "basics/daily",
                "machines/press_basics", "machines/press_tungsten", "machines/press_summary", "machines/gated"));
        assertEquals(0, checked.errors(), checked.problems.toString());

        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        ProgressModel model = ProgressModel.of(mapped.bundle());
        assertEquals(5, model.nodes.size());
        ProgressRules rules = new ProgressRules(model);
        PlayerProgress p = new PlayerProgress();
        assertEquals(ProgressRules.State.OPEN, rules.state(p, model.nodes.get("kuronami_fi:basics/first")));
        assertEquals(ProgressRules.State.LOCKED, rules.state(p, model.nodes.get("kuronami_fi:machines/gated")));
    }

    @Test
    void bookAutoClaimBecomesTheV1FileSetting() {
        String chapter = "{\"items\": {\"a\": {\"tasks\": [{\"type\": \"checkmark\"}]}}}";
        GuideBundleMapper.Result enabled = mapWithBook("{\"features\": {}}", chapter);
        assertEquals("enabled", enabled.bundle().getAsJsonObject("settings")
                .get("default_autoclaim_rewards").getAsString());
        assertTrue(FileSettings.of(enabled.bundle().getAsJsonObject("settings")).auto(new JsonObject()));

        GuideBundleMapper.Result disabled = mapWithBook("{\"features\": {\"auto_claim\": false}}", chapter);
        assertEquals("disabled", disabled.bundle().getAsJsonObject("settings")
                .get("default_autoclaim_rewards").getAsString());
        assertFalse(FileSettings.of(disabled.bundle().getAsJsonObject("settings")).auto(new JsonObject()));
    }

    @Test
    void eachBookKeepsItsOwnSettingsAndAutoClaim() {
        // LinkedHashMap keeps the read order fixed, so "the first book" is main here as it is for a real pack
        Map<String, String> books = new LinkedHashMap<>();
        books.put("books/main.json", """
                {"features": {"auto_claim": true}, "settings": {"wiki_url": "https://a.invalid"}}
                """);
        books.put("books/second.json", """
                {"features": {"auto_claim": false}, "settings": {"wiki_url": "https://b.invalid"}}
                """);
        GuideData data = GuideDataReader.read("test", books,
                Map.of("chapters/a.json", """
                                {"book": "test:main", "items": {"x": {"tasks": [{"type": "checkmark"}]}}}
                                """,
                        "chapters/b.json", """
                                {"book": "test:second", "items": {"y": {"tasks": [{"type": "checkmark"}]}}}
                                """));
        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());

        JsonObject bookSettings = mapped.bundle().getAsJsonObject("book_settings");
        JsonObject main = bookSettings.getAsJsonObject("test:main");
        JsonObject second = bookSettings.getAsJsonObject("test:second");
        assertEquals("enabled", main.get("default_autoclaim_rewards").getAsString());
        assertEquals("disabled", second.get("default_autoclaim_rewards").getAsString());
        assertTrue(main.getAsJsonObject("features").get("auto_claim").getAsBoolean());
        assertFalse(second.getAsJsonObject("features").get("auto_claim").getAsBoolean());
        assertEquals("https://a.invalid", main.get("wiki_url").getAsString());
        assertEquals("https://b.invalid", second.get("wiki_url").getAsString(),
                "the second book's own settings are not overwritten by the first");

        JsonObject chapters = mapped.bundle().getAsJsonObject("chapters");
        assertTrue(chapters.getAsJsonObject("test:a").getAsJsonObject("features")
                .get("auto_claim").getAsBoolean());
        assertFalse(chapters.getAsJsonObject("test:b").getAsJsonObject("features")
                .get("auto_claim").getAsBoolean());

        // the v1 compatibility copy still comes from the first book, unchanged
        assertEquals("enabled", mapped.bundle().getAsJsonObject("settings")
                .get("default_autoclaim_rewards").getAsString());
        assertEquals("https://a.invalid",
                mapped.bundle().getAsJsonObject("settings").get("wiki_url").getAsString());
        assertFalse(mapped.bundle().getAsJsonObject("settings").has("features"),
                "the compatibility copy keeps its old shape");
    }

    @Test
    void testPackMetadataHasTheWrapperMinecraftReads() throws IOException {
        JsonObject meta = JsonParser.parseString(fixture("/fixtures/kuronami_guide_testpack/pack.mcmeta"))
                .getAsJsonObject();
        assertTrue(meta.has("pack"));
        assertEquals(48, meta.getAsJsonObject("pack").get("pack_format").getAsInt());
    }

    @Test
    void anUnsupportedGateCombinedWithAPointGateStaysUnsupported() {
        GuideBundleMapper.Result mapped = map("""
                {"book":"test:main","items":{"a":{
                  "visible":{"not":{"type":"item_stage","item":"test:p1/a","min":1}},
                  "stages":[{"opens":{"type":"value","value":"test:skill","min":2}}]}}}
                """);
        JsonObject requires = node(mapped, "a").getAsJsonObject("requires");
        assertTrue(requires.getAsJsonArray("mods").toString().contains(GuideBundleMapper.UNKNOWN_GATE_MOD));
        assertEquals(Integer.MAX_VALUE, requires.get("points").getAsInt(),
                "the point lock must not be dropped when an unsupported gate is combined");
    }

    @Test
    void anEmptyAllGateWithAPositiveThresholdStaysClosed() {
        GuideBundleMapper.Result mapped = map("""
                {"book":"test:main","items":{"a":{
                  "visible":{"all":[],"min":1},"stages":[{}]}}}
                """);
        JsonObject requires = node(mapped, "a").getAsJsonObject("requires");
        assertTrue(requires.getAsJsonArray("mods").toString().contains(GuideBundleMapper.UNKNOWN_GATE_MOD));
    }

    private static String fixture(String path) throws IOException {
        try (InputStream in = GuideBundleMapperTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
