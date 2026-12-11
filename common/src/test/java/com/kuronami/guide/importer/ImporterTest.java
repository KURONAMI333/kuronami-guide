package com.kuronami.guide.importer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImporterTest {

    private static Path fixture(String p) throws Exception {
        return Path.of(ImporterTest.class.getResource("/fixtures/" + p).toURI());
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

    @Test
    void ftbQuestsTaskScreenOnlySurvives(@TempDir Path tmp) throws Exception {
        Path chapters = Files.createDirectories(tmp.resolve("chapters"));
        Files.writeString(chapters.resolve("c.snbt"), """
                {
                    id: "1000000000000001"
                    filename: "c"
                    quests: [
                        {
                            id: "1000000000000002"
                            x: 0.0d
                            y: 0.0d
                            tasks: [
                                {
                                    id: "1000000000000003"
                                    type: "item"
                                    item: "minecraft:stone"
                                    count: 2
                                    task_screen_only: true
                                }
                            ]
                        }
                    ]
                }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp, out);
        JsonObject task = out.chapters.get("c").getAsJsonObject("nodes")
                .getAsJsonObject().entrySet().iterator().next().getValue().getAsJsonObject()
                .getAsJsonArray("tasks").get(0).getAsJsonObject();
        assertTrue(task.has("task_screen_only"));
        assertTrue(task.get("task_screen_only").getAsBoolean());
    }

    @Test
    void aTypeNoHandlerKnowsIsKeptWithItsOwnFields(@TempDir Path tmp) throws Exception {
        Path chapters = Files.createDirectories(tmp.resolve("chapters"));
        Files.writeString(chapters.resolve("c.snbt"), """
                {
                    id: "1000000000000001"
                    filename: "c"
                    quests: [
                        {
                            id: "1000000000000002"
                            x: 0.0d
                            y: 0.0d
                            tasks: [
                                {
                                    id: "1000000000000003"
                                    type: "ftbmoney:money"
                                    amount: 250
                                    optional_task: true
                                }
                                {
                                    id: "1000000000000004"
                                    type: "no_namespace_kind"
                                }
                            ]
                            rewards: [
                                {
                                    id: "1000000000000005"
                                    type: "ftbmoney:money"
                                    amount: 100
                                }
                            ]
                        }
                    ]
                }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp, out);
        JsonObject node = out.chapters.get("c").getAsJsonObject("nodes")
                .entrySet().iterator().next().getValue().getAsJsonObject();
        JsonObject task = node.getAsJsonArray("tasks").get(0).getAsJsonObject();
        assertEquals("ftbmoney:money", task.get("type").getAsString());
        assertEquals(250, task.get("amount").getAsInt());
        assertTrue(task.get("imported_unmapped").getAsBoolean());
        // a key both kinds share is still converted as before
        assertTrue(task.get("optional").getAsBoolean());
        // a type written without a namespace is one of FTB Quests' own
        JsonObject bare = node.getAsJsonArray("tasks").get(1).getAsJsonObject();
        assertEquals("ftbquests:no_namespace_kind", bare.get("type").getAsString());
        assertTrue(bare.get("imported_unmapped").getAsBoolean());
        JsonObject reward = node.getAsJsonArray("rewards").get(0).getAsJsonObject();
        assertEquals("ftbmoney:money", reward.get("type").getAsString());
        assertEquals(100, reward.get("amount").getAsInt());
        assertTrue(reward.get("imported_unmapped").getAsBoolean());
        // the report says a mod is needed, instead of listing the type as an unknown key
        assertTrue(out.notes.keySet().stream().anyMatch(n -> n.contains("ftbmoney:money")), out.notes.toString());
        assertTrue(out.unmapped.keySet().stream().noneMatch(k -> k.contains("ftbmoney")), out.unmapped.toString());
    }

    @Test
    void snbtReadsPrettyFormat() {
        JsonObject o = Snbt.parse("{\n\tid: \"A\"\n\tx: 1.5d\n\tn: 5L\n\tlist: [I; 1, 2]\n\tflag: true\n\tnested: { k: \"v\" }\n}").getAsJsonObject();
        assertEquals("A", o.get("id").getAsString());
        assertEquals(1.5, o.get("x").getAsDouble());
        assertEquals(5, o.get("n").getAsLong());
        assertEquals(2, o.getAsJsonArray("list").size());
        assertTrue(o.get("flag").getAsBoolean());
        assertEquals("v", o.getAsJsonObject("nested").get("k").getAsString());
    }

    @Test
    void ftbQuestsBookConvertsCompletely(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(fixture("ftbquests/quests"), out);
        assertEquals(2, out.counts.get("chapters"));
        // imported chapters keep their shapes instead of taking the shape of each quest's role
        for (Map.Entry<String, JsonObject> ch : out.chapters.entrySet()) {
            assertTrue(ch.getValue().getAsJsonObject("defaults").has("shape"), ch.getKey() + " has no default shape");
        }
        assertEquals(196, out.counts.get("nodes"));
        assertEquals(1, out.counts.get("reward_tables"));
        assertEquals(1, out.counts.get("cross_chapter_dependencies"));
        assertTrue(out.unmapped.isEmpty(), "unmapped: " + out.unmapped);
        // translations from per-chapter lang files, in both locales
        assertEquals("Basics", out.lang.get("en_us").get("progression.test.basics.title").getAsString());
        assertEquals("基本", out.lang.get("ja_jp").get("progression.test.basics.title").getAsString());
        // an image that appears after a quest keeps that link
        JsonObject api = out.chapters.get("apiculture");
        JsonObject late = api.getAsJsonArray("decorations").get(1).getAsJsonObject();
        assertTrue(late.has("visible_after"));
        // FTB Quests' old image click string and its text-on-image settings survive
        JsonObject first = api.getAsJsonArray("decorations").get(0).getAsJsonObject();
        assertEquals("run_command", first.getAsJsonObject("click").get("type").getAsString());
        assertEquals("say hej", first.getAsJsonObject("click").get("target").getAsString());
        assertTrue(first.get("text_on_image").getAsBoolean());
        assertEquals("left", first.get("text_h_align").getAsString());
        assertEquals("top", first.get("text_v_align").getAsString());
        assertEquals(3, first.get("text_inset").getAsInt());
        assertTrue(first.get("text_shadow").getAsBoolean());
        // a newer open_quest action is remapped from FTB Quests' hex id to our node key
        String action = late.get("click_action").getAsString();
        assertTrue(action.startsWith("open_quest:basics/"), action);
        assertFalse(action.contains("1000000000001EEF"), action);
        // no FTB Quests condition block survives anywhere in the converted output
        out.chapters.values().forEach(ch -> assertNoKey(ch, "conditions"));
        out.patches.values().forEach(ch -> assertNoKey(ch, "conditions"));
        out.tables.values().forEach(ch -> assertNoKey(ch, "conditions"));
        out.groups.forEach(ch -> assertNoKey(ch, "conditions"));
        out.lang.values().forEach(ch -> assertNoKey(ch, "conditions"));
        assertNoKey(out.settings, "conditions");
        // random reward points at the converted table
        out.writeTo(tmp);
        assertTrue(Files.exists(tmp.resolve("data/test/progression/chapters/apiculture.json")));
        assertTrue(Files.exists(tmp.resolve("data/test/progression/lang/ja_jp.json")));
        assertTrue(Files.exists(tmp.resolve("pack.mcmeta")));
    }

    private static void assertNoKey(JsonElement e, String key) {
        if (e == null) {
            return;
        }
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            assertFalse(o.has(key), "converted output still has '" + key + "': " + o);
            o.entrySet().forEach(en -> assertNoKey(en.getValue(), key));
        } else if (e.isJsonArray()) {
            e.getAsJsonArray().forEach(v -> assertNoKey(v, key));
        }
    }

    @Test
    void reimportRemovesStaleChapters(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(fixture("ftbquests/quests"), out);
        out.writeTo(tmp);
        Path stale = tmp.resolve("data/test/progression/chapters/deleted_in_ftb.json");
        Files.writeString(stale, "{}");
        out.writeTo(tmp);
        assertTrue(Files.notExists(stale));
        assertTrue(out.settings != null && out.settings.has("version"));
    }

    /** Writes both fixtures as one data pack under build/ for the in-game check (copied into the dev world by hand). */
    @Test
    void writesFixturePack() throws Exception {
        ImportOutput out = new ImportOutput("fixture");
        FtbQuestsImporter.convert(fixture("ftbquests/quests"), out);
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(fixture("puffish/mining"))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        PuffishImporter.convert("ftb/mining", files, out);
        Path dir = Path.of("build/fixture-pack");
        out.writeTo(dir);
        assertTrue(Files.exists(dir.resolve("data/fixture/progression/chapters/skill_ftb_mining.json")));
    }

    /**
     * Dev tool: converts a real pack's FTB Quests folder into a data pack without starting the game. Runs only when
     * -Dqt.importDir=<.../config/ftbquests/quests> is given; writes to build/import-pack with namespace qt.importNs.
     */
    @Test
    void importsExternalPackWhenAsked() throws Exception {
        String dir = System.getProperty("qt.importDir");
        if (dir == null || dir.isBlank()) {
            return;
        }
        ImportOutput out = new ImportOutput(System.getProperty("qt.importNs", "pack"));
        FtbQuestsImporter.convert(Path.of(dir), out);
        out.writeTo(Path.of("build/import-pack"));
        System.out.println("IMPORT counts=" + out.counts + " unmapped=" + out.unmapped);
    }

    @Test
    void foreignConditionsKeyIsReportedAndNotWritten(@TempDir Path tmp) throws Exception {
        Path chapters = tmp.resolve("quests/chapters");
        Files.createDirectories(chapters);
        Files.writeString(chapters.resolve("x.snbt"), """
                { id: "1000000000000001" filename: "x" quests: [ {
                  id: "1000000000000002" conditions: { fake: true } } ] }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp.resolve("quests"), out);
        JsonObject node = out.chapters.get("x").getAsJsonObject("nodes").getAsJsonObject("1000000000000002");
        assertFalse(node.has("conditions"));
        assertTrue(out.unmapped.containsKey("quest.conditions"), out.unmapped.toString());
    }

    @Test
    void puffishCategoryConverts() throws Exception {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(fixture("puffish/mining"))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("ftb/mining", files, out);
        JsonObject ch = out.chapters.get("skill_ftb_mining");
        assertEquals(7, ch.getAsJsonObject("nodes").size());
        assertTrue(ch.getAsJsonObject("points").has("per_level"));
        assertEquals(1, out.counts.get("skill_exclusive_pairs"));
        assertTrue(out.unmapped.isEmpty(), "unmapped: " + out.unmapped);
        assertEquals("any", ch.getAsJsonObject("nodes").getAsJsonObject("s0").getAsJsonObject("requires").get("mode").getAsString());
    }

    /** One category whose shape is wrong is noted, and the other categories still convert (2026-10-24 review). */
    @Test
    void aBrokenPuffishCategoryIsNotedAndTheRestStillConvert() throws Exception {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(fixture("puffish/mining"))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        Map<String, Map<String, JsonElement>> categories = new LinkedHashMap<>();
        categories.put("ftb/mining", files);
        categories.put("broken/mining", Map.of("skills.json", JsonParser.parseString("{\"s0\": 1}")));
        ImportOutput out = new ImportOutput("test");

        PuffishImporter.convertAll(categories, out);

        assertTrue(out.chapters.containsKey("skill_ftb_mining"));
        assertTrue(out.notes.keySet().stream().anyMatch(n -> n.startsWith("category skipped (broken/mining)")),
                out.notes.toString());
    }

    /** An optional reward type that is not installed becomes Pufferfish's dummy; a required one stays reported. */
    @Test
    void puffishOptionalUnknownRewardBecomesDummy() throws Exception {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(fixture("puffish/mining"))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        JsonArray rewards = files.get("definitions.json").getAsJsonObject().getAsJsonObject("s0").getAsJsonArray("rewards");
        JsonObject optional = new JsonObject();
        optional.addProperty("type", "puffish_skills:missing_mod:optional");
        optional.addProperty("required", false);
        rewards.add(optional);
        JsonObject required = new JsonObject();
        required.addProperty("type", "puffish_skills:missing_mod:required");
        required.addProperty("required", true);
        rewards.add(required);
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("ftb/mining", files, out);
        JsonArray converted = out.chapters.get("skill_ftb_mining").getAsJsonObject("nodes").getAsJsonObject("s0").getAsJsonArray("rewards");
        JsonObject dummy = converted.get(converted.size() - 2).getAsJsonObject();
        assertEquals("dummy", dummy.get("type").getAsString());
        assertEquals("puffish_skills:missing_mod:optional", dummy.get("original_type").getAsString());
        assertEquals("puffish_skills:missing_mod:required", converted.get(converted.size() - 1).getAsJsonObject().get("type").getAsString());
        assertTrue(out.unmapped.containsKey("skill_reward_type.puffish_skills:missing_mod:required"), out.unmapped.toString());
        assertTrue(out.unmapped.containsKey("skill_reward_type_optional.puffish_skills:missing_mod:optional"), out.unmapped.toString());
        assertFalse(out.unmapped.containsKey("skill_reward_type.puffish_skills:missing_mod:optional"), out.unmapped.toString());
    }

    /** A Pufferfish points reward names its amount and category differently; both are carried over. */
    @Test
    void puffishPointsRewardKeepsItsAmount() throws Exception {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(fixture("puffish/mining"))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        JsonArray rewards = files.get("definitions.json").getAsJsonObject().getAsJsonObject("s0").getAsJsonArray("rewards");
        JsonObject points = new JsonObject();
        points.addProperty("type", "puffish_skills:points");
        JsonObject data = new JsonObject();
        data.addProperty("category", "puffish:mining");
        data.addProperty("points", 3);
        points.add("data", data);
        rewards.add(points);
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("puffish/mining", files, out);
        JsonArray converted = out.chapters.get("skill_puffish_mining").getAsJsonObject("nodes").getAsJsonObject("s0").getAsJsonArray("rewards");
        JsonObject reward = converted.get(converted.size() - 1).getAsJsonObject();
        assertEquals("points", reward.get("type").getAsString());
        assertEquals(3, reward.get("amount").getAsInt());
        assertFalse(reward.has("points"), "the PS field name does not leak into our data");
        assertFalse(reward.has("category"), "the node's own chapter is the default target");
    }

    /** The block, fluid, forge_energy and observation tasks each keep their own counter field after conversion. */
    @Test
    void taskTypesConvertToTheirOwnCounters() throws Exception {
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(fixture("ftbquests_tasks/quests"), out);
        JsonArray tasks = out.chapters.get("tasks").getAsJsonObject("nodes").getAsJsonObject("2000000000000001").getAsJsonArray("tasks");
        JsonObject brk = tasks.get(0).getAsJsonObject();
        assertEquals("break", brk.get("type").getAsString(), "FTB block task should become break");
        assertEquals("minecraft:stone", brk.get("block").getAsString());
        assertEquals(4, brk.get("count").getAsInt());
        JsonObject fluid = tasks.get(1).getAsJsonObject();
        assertEquals("fluid", fluid.get("type").getAsString());
        assertEquals("minecraft:water", fluid.get("fluid").getAsString());
        assertEquals(1000, fluid.get("amount").getAsInt());
        JsonObject energy = tasks.get(2).getAsJsonObject();
        assertEquals("energy", energy.get("type").getAsString(), "FTB forge_energy should become energy");
        assertEquals(5000, energy.get("amount").getAsInt(), "FTB value should become amount");
        JsonObject obs = tasks.get(3).getAsJsonObject();
        assertEquals("observation", obs.get("type").getAsString());
        assertEquals("minecraft:stone", obs.get("target").getAsString(), "FTB to_observe should become target");
        assertEquals(20, obs.get("ticks").getAsInt(), "FTB timer should become ticks");
        assertTrue(out.unmapped.isEmpty(), "unmapped: " + out.unmapped);
    }

    /**
     * A chapter's {@code require_sequential_tasks} becomes the chapter default; a quest that sets its own false keeps
     * it, and a quest without a value inherits (FTB Quests' Tristate, 2026-10-20).
     */
    @Test
    void chapterSequentialDefaultIsImported(@TempDir Path tmp) throws Exception {
        Path chapters = tmp.resolve("chapters");
        Files.createDirectories(chapters);
        Files.writeString(chapters.resolve("seq.snbt"), """
                {
                  filename: "seq"
                  require_sequential_tasks: true
                  quests: [
                    {id: "1", tasks: [{id: "11", type: "checkmark"}, {id: "12", type: "checkmark"}]}
                    {id: "2", require_sequential_tasks: false, tasks: [{id: "21", type: "checkmark"}, {id: "22", type: "checkmark"}]}
                  ]
                }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp, out);
        JsonObject ch = out.chapters.get("seq");
        assertTrue(ch.getAsJsonObject("defaults").get("sequential_tasks").getAsBoolean());
        JsonObject nodes = ch.getAsJsonObject("nodes");
        assertFalse(nodes.getAsJsonObject("1").has("sequential_tasks"), "no own value: inherits the chapter");
        assertFalse(nodes.getAsJsonObject("2").get("sequential_tasks").getAsBoolean(), "explicit false overrides");
    }

    /**
     * A 1.20.1 book (2026-10-20): dependencies may still be an int array, items use vanilla NBT ({@code Count},
     * {@code tag}) instead of {@code count}/{@code components}, and the two old NBT flags become one match mode.
     */
    @Test
    void olderFtbQuestsFormatConverts(@TempDir Path tmp) throws Exception {
        Path chapters = tmp.resolve("chapters");
        Files.createDirectories(chapters);
        Files.writeString(chapters.resolve("legacy.snbt"), """
                {
                  filename: "legacy"
                  title: "Legacy"
                  default_quest_shape: "default"
                  quests: [
                    {id: "1", shape: "default", title: "Old", description: ["first", "second"], tasks: [{id: "11", type: "item",
                      item: {id: "minecraft:diamond_sword", Count: 3, tag: {
                        Damage: 5,
                        display: {Name: "{\\"text\\":\\"Old Blade\\"}", Lore: ["{\\"text\\":\\"line\\"}"]},
                        Enchantments: [{id: "minecraft:sharpness", lvl: 2}]
                      }},
                      match_nbt: true, weak_nbt_match: true}]}
                    {id: "2", dependencies: [I; 1], tasks: [{id: "21", type: "item",
                      item: {id: "minecraft:stone", Count: 1}, match_nbt: true}]}
                  ]
                }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp, out);
        JsonObject chapter = out.chapters.get("legacy");
        assertEquals("square", chapter.getAsJsonObject("defaults").get("shape").getAsString(),
                "a legacy \"default\" chapter shape must fall back to square");
        assertEquals("Legacy", out.lang.get("en_us").get("progression.test.legacy.title").getAsString());
        assertEquals("first\nsecond", out.lang.get("en_us").get("progression.test.legacy.1.desc").getAsString());
        JsonObject nodes = chapter.getAsJsonObject("nodes");
        assertFalse(nodes.getAsJsonObject("1").has("shape"), "a legacy \"default\" quest shape must use the chapter default");
        JsonArray first = nodes.getAsJsonObject("1").getAsJsonArray("tasks");
        JsonObject item = first.get(0).getAsJsonObject();
        assertEquals(3, item.getAsJsonObject("item").get("count").getAsInt(), "Count must become count");
        assertEquals("fuzzy", item.get("match_components").getAsString(), "weak_nbt_match must become fuzzy");
        JsonObject comps = item.getAsJsonObject("item").getAsJsonObject("components");
        assertEquals(5, comps.get("minecraft:damage").getAsInt());
        assertEquals("Old Blade", comps.getAsJsonObject("minecraft:custom_name").get("text").getAsString());
        assertTrue(comps.has("minecraft:enchantments"), "old Enchantments must become the enchantments component");
        JsonArray second = nodes.getAsJsonObject("2").getAsJsonArray("tasks");
        assertEquals("strict", second.get(0).getAsJsonObject().get("match_components").getAsString(),
                "match_nbt without weak_nbt_match must become strict");
        assertEquals("1", nodes.getAsJsonObject("2").getAsJsonObject("requires").getAsJsonArray("nodes").get(0).getAsString(),
                "an int-array dependency must resolve to the quest");
        assertTrue(out.unmapped.isEmpty(), "unmapped: " + out.unmapped);
    }

    /** FTB Quests points at reward tables by a decimal long; the table files carry the same id as 16 hex digits. */    @org.junit.jupiter.api.Test
    void tableIdMatchesTheTableFileName() {
        org.junit.jupiter.api.Assertions.assertEquals("611a165b35847a5a", FtbQuestsImporter.tableId("6996929552069196378"));
        org.junit.jupiter.api.Assertions.assertEquals("611a165b35847a5a", FtbQuestsImporter.tableId("6996929552069196378L"));
        org.junit.jupiter.api.Assertions.assertEquals("ffffffffffffffff", FtbQuestsImporter.tableId("-1"));
        org.junit.jupiter.api.Assertions.assertEquals("611a165b35847a5a", FtbQuestsImporter.tableId("611A165B35847A5A"));
    }
    /** 11. exchange.json's level_limit and cost_per_level are carried into points.exchange unchanged. */
    @Test
    void puffishExchangeConverts() throws Exception {
        Map<String, JsonElement> files = puffishFiles();
        files.put("exchange.json", JsonParser.parseString("""
                {"level_limit": 3,
                 "cost_per_level": {"type": "values", "data": {"values": [5, 10, 20]}}}
                """));
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("puffish/mining", files, out);
        JsonObject exchange = out.chapters.get("skill_puffish_mining").getAsJsonObject("points").getAsJsonObject("exchange");
        assertEquals(3, exchange.get("level_limit").getAsInt());
        assertEquals(5, exchange.getAsJsonObject("cost_per_level").getAsJsonObject("data")
                .getAsJsonArray("values").get(0).getAsInt());
        assertTrue(out.unmapped.isEmpty(), out.unmapped.toString());
    }
    /** 10. Pufferfish's required_* fields keep their meaning in our requires block; required_skills 0 is a root. */
    @Test
    void puffishReturnRequirementsConvert() throws Exception {
        Map<String, JsonElement> files = puffishFiles();
        JsonObject def = files.get("definitions.json").getAsJsonObject().getAsJsonObject("s0");
        def.addProperty("required_skills", 0);
        def.addProperty("required_points", 2);
        def.addProperty("required_spent_points", 1);
        def.addProperty("required_exclusions", 2);
        JsonArray mods = new JsonArray();
        mods.add("minecraft");
        def.add("required_mods", mods);
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("puffish/mining", files, out);
        JsonObject node = out.chapters.get("skill_puffish_mining").getAsJsonObject("nodes").getAsJsonObject("s0");
        assertTrue(node.get("root").getAsBoolean());
        JsonObject requires = node.getAsJsonObject("requires");
        assertEquals(2, requires.get("points").getAsInt());
        assertEquals(1, requires.get("spent_points").getAsInt());
        assertEquals(2, requires.get("exclusions").getAsInt());
        assertEquals("minecraft", requires.getAsJsonArray("mods").get(0).getAsString());
    }
    /** 3. A points reward for another category names the chapter the importer writes for it. */
    @Test
    void puffishPointsRewardToAnotherCategoryNamesItsChapter() throws Exception {
        Map<String, JsonElement> files = puffishFiles();
        JsonArray rewards = files.get("definitions.json").getAsJsonObject().getAsJsonObject("s0").getAsJsonArray("rewards");
        JsonObject points = new JsonObject();
        points.addProperty("type", "puffish_skills:points");
        JsonObject data = new JsonObject();
        data.addProperty("category", "puffish:farming");
        data.addProperty("points", 4);
        points.add("data", data);
        rewards.add(points);
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("puffish/mining", files, out);
        JsonObject reward = out.chapters.get("skill_puffish_mining").getAsJsonObject("nodes").getAsJsonObject("s0")
                .getAsJsonArray("rewards").get(rewards.size() - 1).getAsJsonObject();
        assertEquals(4, reward.get("amount").getAsInt());
        assertEquals("test:skill_puffish_farming", reward.get("chapter").getAsString());
        assertFalse(reward.has("category"));
        assertTrue(out.notes.containsKey("points_reward_chapter puffish:farming"), out.notes.toString());
    }

    /** A same-named category in another namespace is not this chapter (2026-10-22 review). */
    @Test
    void puffishPointsRewardWithTheSameShortNameInAnotherNamespaceIsAnotherChapter() throws Exception {
        Map<String, JsonElement> files = puffishFiles();
        JsonArray rewards = files.get("definitions.json").getAsJsonObject().getAsJsonObject("s0").getAsJsonArray("rewards");
        JsonObject points = new JsonObject();
        points.addProperty("type", "puffish_skills:points");
        JsonObject data = new JsonObject();
        data.addProperty("category", "other:mining");
        data.addProperty("points", 2);
        points.add("data", data);
        rewards.add(points);
        ImportOutput out = new ImportOutput("test");
        PuffishImporter.convert("puffish/mining", files, out);
        JsonObject reward = out.chapters.get("skill_puffish_mining").getAsJsonObject("nodes").getAsJsonObject("s0")
                .getAsJsonArray("rewards").get(rewards.size() - 1).getAsJsonObject();
        assertEquals("test:skill_other_mining", reward.get("chapter").getAsString());
        assertFalse(reward.has("category"));
        assertTrue(out.notes.containsKey("points_reward_chapter other:mining"), out.notes.toString());
    }

    @Test
    void ftbQuestsAppearanceKeysSurvive(@TempDir Path tmp) throws Exception {
        Path chapters = Files.createDirectories(tmp.resolve("chapters"));
        Files.writeString(chapters.resolve("c.snbt"), """
                {
                    id: "1000000000000001"
                    filename: "c"
                    autofocus_id: "1000000000000002"
                    preset: "goal"
                    icon: { id: "ftbquests:custom_icon", components: { "ftbquests:icon": "pack:textures/gui/chapter.png" } }
                    quests: [
                        {
                            id: "1000000000000002"
                            x: 1.0d
                            y: 2.0d
                            icon_scale: 1.4d
                            min_width: 240
                            hide_lock_icon: true
                            disable_recipe_mod: true
                            guide_page: "pack:guide/start"
                            preset: "info"
                            icon: { id: "ftbquests:custom_icon", components: { "ftbquests:entity_face": "minecraft:zombie" } }
                        }
                    ]
                }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp, out);
        JsonObject chapter = out.chapters.get("c");
        assertEquals("1000000000000002", chapter.get("autofocus").getAsString());
        assertEquals("goal", chapter.get("preset").getAsString());
        assertEquals("texture", chapter.getAsJsonObject("icon").get("type").getAsString());
        JsonObject quest = chapter.getAsJsonObject("nodes").getAsJsonObject().entrySet().iterator().next()
                .getValue().getAsJsonObject();
        assertEquals(1.4, quest.get("icon_scale").getAsDouble(), 0.0001);
        assertEquals(240, quest.get("detail_width").getAsInt());
        assertTrue(quest.getAsJsonObject("visibility").get("hide_lock_icon").getAsBoolean());
        assertTrue(quest.get("hide_from_recipe_viewer").getAsBoolean());
        assertEquals("pack:guide/start", quest.get("guide_page").getAsString());
        assertEquals("info", quest.get("preset").getAsString());
        assertEquals("entity", quest.getAsJsonObject("icon").get("type").getAsString());
        assertEquals("minecraft:zombie", quest.getAsJsonObject("icon").get("entity").getAsString());
    }

    @Test
    void ftbInteractionTasksGainTheServerActionField(@TempDir Path tmp) throws Exception {
        Path chapters = Files.createDirectories(tmp.resolve("chapters"));
        Files.writeString(chapters.resolve("c.snbt"), """
                {
                    id: "1000000000000001"
                    filename: "c"
                    quests: [
                        {
                            id: "1000000000000002"
                            x: 0.0d
                            y: 0.0d
                            tasks: [
                                {
                                    id: "1000000000000003"
                                    type: "interaction"
                                    interaction_type: "block"
                                    to_interact: "minecraft:lever"
                                }
                                {
                                    id: "1000000000000004"
                                    type: "interaction"
                                    interaction_type: 4
                                    to_interact: "minecraft:undead"
                                }
                            ]
                            rewards: [
                                {
                                    id: "1000000000000005"
                                    type: "loot"
                                    table_id: "42"
                                }
                            ]
                        }
                    ]
                }
                """);
        Path tables = Files.createDirectories(tmp.resolve("reward_tables"));
        Files.writeString(tables.resolve("crate_table.snbt"), """
                {
                    id: "000000000000002a"
                    loot_size: 1
                    loot_crate: {}
                    rewards: [
                        {
                            id: "1000000000000006"
                            type: "item"
                            item: "minecraft:apple"
                            count: 1
                        }
                    ]
                }
                """);
        Files.writeString(tables.resolve("plain_table.snbt"), """
                {
                    id: "000000000000002b"
                    loot_size: 1
                    rewards: [
                        {
                            id: "1000000000000007"
                            type: "item"
                            item: "minecraft:apple"
                            count: 1
                        }
                    ]
                }
                """);
        ImportOutput out = new ImportOutput("test");
        FtbQuestsImporter.convert(tmp, out);
        JsonObject node = out.chapters.get("c").getAsJsonObject("nodes")
                .getAsJsonObject().entrySet().iterator().next().getValue().getAsJsonObject();
        JsonObject blockTask = node.getAsJsonArray("tasks").get(0).getAsJsonObject();
        assertEquals("interaction", blockTask.get("type").getAsString());
        assertEquals("right_click_block", blockTask.get("action").getAsString());
        assertEquals("minecraft:lever", blockTask.get("block").getAsString());
        assertFalse(blockTask.has("interaction_type"));
        assertFalse(blockTask.has("to_interact"));
        // ordinal 4 is entity_type_tag in FTB Quests' enum
        JsonObject entityTask = node.getAsJsonArray("tasks").get(1).getAsJsonObject();
        assertEquals("interact_entity", entityTask.get("action").getAsString());
        assertEquals("#minecraft:undead", entityTask.get("entity_tag").getAsString());
        assertFalse(out.unmapped.containsKey("task[interaction]"), out.unmapped.toString());
        // a loot reward whose table carries crate settings pays the crate item, not its contents
        JsonObject reward = node.getAsJsonArray("rewards").get(0).getAsJsonObject();
        assertEquals("loot", reward.get("mode").getAsString());
        assertTrue(reward.has("as_crate") && reward.get("as_crate").getAsBoolean(), reward.toString());
        assertTrue(out.tables.values().stream().anyMatch(t -> t.has("loot_crate")), out.tables.toString());
        assertTrue(out.tables.values().stream().anyMatch(t -> !t.has("loot_crate")), out.tables.toString());
    }
}
