package com.kuronami.guide.data;

import com.google.gson.JsonObject;
import com.kuronami.guide.bridge.GuideBundleMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontmatterGuideLoadTest {

    private static JsonObject bundle(GuideDataReader.ReadResult read) {
        return GuideBundleMapper.map(read.data(), new JsonObject()).bundle();
    }

    private static final String MELTER_PAGE = """
            ---
            title: Melter
            subtitle: Turns ore into liquid metal
            icon: {"item": "minecraft:furnace"}
            x: 2
            y: 3
            requires:
              - mine/iron
            tasks:
              - type: item
                item: "minecraft:iron_ore"
                count: 4
            rewards:
              - type: item
                item: "minecraft:iron_ingot"
            ---

            Melt ore into liquid metal.

            Keep the heat steady.
            """;

    @Test
    void frontmatterPageCreatesItsChapterAndItem() {
        Map<String, String> md = new LinkedHashMap<>();
        md.put("machines/melter", MELTER_PAGE);

        GuideDataReader.ReadResult read = GuideDataReader.readWithPages(
                "kuronami", Map.of(), Map.of(), md);
        assertTrue(read.problems().isEmpty(), read.problems().toString());

        JsonObject chapters = bundle(read).getAsJsonObject("chapters");
        JsonObject chapter = chapters.getAsJsonObject("kuronami:machines");
        assertNotNull(chapter, chapters.toString());
        assertEquals("machines", chapter.get("title").getAsString());
        JsonObject node = chapter.getAsJsonObject("nodes").getAsJsonObject("melter");
        assertEquals("Melter", node.get("title").getAsString());
        assertEquals("Turns ore into liquid metal", node.get("subtitle").getAsString());
        assertEquals("minecraft:furnace", node.getAsJsonObject("icon").get("item").getAsString());
        assertEquals(2, node.get("x").getAsLong());
        assertEquals(3, node.get("y").getAsLong());
        assertEquals("Melt ore into liquid metal.\n\nKeep the heat steady.",
                node.get("description").getAsString());
        // ProgressModel resolves a slash ref against the node's namespace, so the mapper emits it unqualified
        assertEquals("mine/iron", node.getAsJsonObject("requires")
                .getAsJsonArray("nodes").get(0).getAsString());
        assertEquals(1, node.getAsJsonArray("tasks").size());
        assertEquals("minecraft:iron_ore", node.getAsJsonArray("tasks").get(0)
                .getAsJsonObject().get("item").getAsString());
        assertEquals(1, node.getAsJsonArray("rewards").size());
        assertEquals("minecraft:iron_ingot", node.getAsJsonArray("rewards").get(0)
                .getAsJsonObject().get("item").getAsString());
    }

    @Test
    void jsonItemWinsOnDuplicateIdAndKeepsTheBodyAsDescription() {
        Map<String, String> md = new LinkedHashMap<>();
        md.put("machines/melter", """
                ---
                title: Page Melter
                x: 9
                ---

                Page body text.
                """);

        GuideDataReader.ReadResult read = GuideDataReader.readWithPages("kuronami",
                Map.of("books/main.json", "{\"chapters\": [\"machines\"]}"),
                Map.of("chapters/machines.json", """
                        {"book": "machines", "title": "Machines",
                         "items": {"melter": {"title": "JSON Melter", "x": 1, "y": 1}}}
                        """),
                md);
        assertEquals(1, read.problems().size(), read.problems().toString());
        assertEquals(GuideDataValidator.Severity.WARNING, read.problems().get(0).severity());
        assertEquals("pages/machines/melter.md", read.problems().get(0).file());

        JsonObject node = bundle(read).getAsJsonObject("chapters")
                .getAsJsonObject("kuronami:machines").getAsJsonObject("nodes")
                .getAsJsonObject("melter");
        assertEquals("JSON Melter", node.get("title").getAsString());
        assertEquals(1, node.get("x").getAsLong());
        assertEquals("Page body text.", node.get("description").getAsString());
    }

    @Test
    void bodyOnlyPageFillsTheDescriptionOfItsItem() {
        Map<String, String> md = new LinkedHashMap<>();
        md.put("machines/melter", "Melt ore into liquid metal.");
        md.put("machines/press", "A description the JSON already has wins.");
        md.put("machines/mixer", "Identity match fills this one.");

        GuideDataReader.ReadResult read = GuideDataReader.readWithPages("kuronami", Map.of(),
                Map.of("chapters/machines.json", """
                        {"book": "machines", "items": {
                          "melter": {"title": "Melter", "page": "machines/melter"},
                          "press": {"title": "Press", "description": "Kept text"},
                          "mixer": {"title": "Mixer"}
                        }}
                        """), md);
        assertTrue(read.problems().isEmpty(), read.problems().toString());

        JsonObject nodes = bundle(read).getAsJsonObject("chapters")
                .getAsJsonObject("kuronami:machines").getAsJsonObject("nodes");
        assertEquals("Melt ore into liquid metal.",
                nodes.getAsJsonObject("melter").get("description").getAsString());
        assertEquals("Kept text",
                nodes.getAsJsonObject("press").get("description").getAsString());
        assertEquals("Identity match fills this one.",
                nodes.getAsJsonObject("mixer").get("description").getAsString());
    }

    @Test
    void brokenFrontmatterReportsAnErrorAndKeepsTheOtherPages() {
        Map<String, String> md = new LinkedHashMap<>();
        md.put("machines/broken", """
                ---
                title: Unclosed
                """);
        md.put("machines/fine", """
                ---
                title: Fine
                ---
                Works.
                """);

        GuideDataReader.ReadResult read = GuideDataReader.readWithPages("kuronami", Map.of(), Map.of(), md);
        assertEquals(1, read.problems().size(), read.problems().toString());
        assertEquals(GuideDataValidator.Severity.ERROR, read.problems().get(0).severity());
        assertEquals("pages/machines/broken.md", read.problems().get(0).file());

        JsonObject nodes = bundle(read).getAsJsonObject("chapters")
                .getAsJsonObject("kuronami:machines").getAsJsonObject("nodes");
        assertNotNull(nodes.getAsJsonObject("fine"));
        assertNull(nodes.get("broken"));
    }

    @Test
    void pageChapterJoinsTheFirstBookUnlessItNamesOne() {
        Map<String, String> md = new LinkedHashMap<>();
        md.put("machines/melter", """
                ---
                title: Melter
                ---
                Body.
                """);
        md.put("tools/wrench", """
                ---
                title: Wrench
                book: extra
                ---
                Body.
                """);

        GuideDataReader.ReadResult read = GuideDataReader.readWithPages("kuronami",
                Map.of("books/main.json", "{\"icon\": {\"item\": \"minecraft:book\"}, \"chapters\": []}"),
                Map.of(), md);

        JsonObject chapters = bundle(read).getAsJsonObject("chapters");
        assertEquals("kuronami:main",
                chapters.getAsJsonObject("kuronami:machines").get("group").getAsString());
        assertEquals("kuronami:extra",
                chapters.getAsJsonObject("kuronami:tools").get("group").getAsString());
    }
}
