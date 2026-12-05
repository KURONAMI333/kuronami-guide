package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontmatterParserTest {

    private static FrontmatterParser.Result parse(String text) {
        return FrontmatterParser.parse("pages/test.md", text);
    }

    @Test
    void readsScalarValues() {
        FrontmatterParser.Result r = parse("""
                ---
                title: Melter
                count: 42
                ratio: 1.5
                enabled: true
                disabled: false
                missing: null
                ---
                body
                """);
        assertTrue(r.hasFrontmatter());
        assertEquals("Melter", r.meta().get("title").getAsString());
        assertEquals(42, r.meta().get("count").getAsLong());
        assertEquals(1.5, r.meta().get("ratio").getAsDouble());
        assertTrue(r.meta().get("enabled").getAsBoolean());
        assertFalse(r.meta().get("disabled").getAsBoolean());
        assertTrue(r.meta().get("missing").isJsonNull());
        assertEquals("body", r.body());
        assertTrue(r.problems().isEmpty());
    }

    @Test
    void keepsQuotedStringsLiteral() {
        FrontmatterParser.Result r = parse("""
                ---
                subtitle: "Turn: ore"
                note: 'it''s ready'
                quotedNumber: "42"
                ---
                """);
        assertEquals("Turn: ore", r.meta().get("subtitle").getAsString());
        assertEquals("it's ready", r.meta().get("note").getAsString());
        assertTrue(r.meta().get("quotedNumber").getAsJsonPrimitive().isString());
        assertEquals("42", r.meta().get("quotedNumber").getAsString());
        assertTrue(r.problems().isEmpty());
    }

    @Test
    void ignoresCommentsAndBlankLines() {
        FrontmatterParser.Result r = parse("""
                ---
                # page metadata
                title: Melter

                x: 2 # column
                subtitle: "a # inside quotes"
                ---
                """);
        assertEquals("Melter", r.meta().get("title").getAsString());
        assertEquals(2, r.meta().get("x").getAsLong());
        assertEquals("a # inside quotes", r.meta().get("subtitle").getAsString());
        assertEquals(3, r.meta().size());
    }

    @Test
    void readsBlockArrayOfScalars() {
        FrontmatterParser.Result r = parse("""
                ---
                tags:
                  - smelting
                  - "metals"
                ---
                """);
        JsonArray tags = r.meta().getAsJsonArray("tags");
        assertEquals(2, tags.size());
        assertEquals("smelting", tags.get(0).getAsString());
        assertEquals("metals", tags.get(1).getAsString());
    }

    @Test
    void readsBlockArrayOfObjects() {
        FrontmatterParser.Result r = parse("""
                ---
                tasks:
                  - type: item
                    item: "minecraft:iron_ore"
                    count: 4
                  - type: smelt
                    item: "minecraft:iron_ingot"
                ---
                """);
        JsonArray tasks = r.meta().getAsJsonArray("tasks");
        assertEquals(2, tasks.size());
        JsonObject first = tasks.get(0).getAsJsonObject();
        assertEquals("item", first.get("type").getAsString());
        assertEquals("minecraft:iron_ore", first.get("item").getAsString());
        assertEquals(4, first.get("count").getAsLong());
        assertEquals("smelt", tasks.get(1).getAsJsonObject().get("type").getAsString());
    }

    @Test
    void readsInlineJsonValues() {
        FrontmatterParser.Result r = parse("""
                ---
                icon: {"item": "minecraft:furnace"}
                offsets: [1, 2, 3]
                ---
                """);
        JsonObject icon = r.meta().getAsJsonObject("icon");
        assertEquals("minecraft:furnace", icon.get("item").getAsString());
        JsonArray offsets = r.meta().getAsJsonArray("offsets");
        assertEquals(3, offsets.size());
        assertEquals(2, offsets.get(1).getAsLong());
    }

    @Test
    void readsNestedMap() {
        FrontmatterParser.Result r = parse("""
                ---
                points:
                  pool: machines
                  per: 2
                ---
                """);
        JsonObject points = r.meta().getAsJsonObject("points");
        assertEquals("machines", points.get("pool").getAsString());
        assertEquals(2, points.get("per").getAsLong());
    }

    @Test
    void normalizesRequiresShortList() {
        FrontmatterParser.Result r = parse("""
                ---
                requires:
                  - mine/iron
                  - mine/coal
                ---
                """);
        JsonArray nodes = r.meta().getAsJsonObject("requires").getAsJsonArray("nodes");
        assertEquals(2, nodes.size());
        assertEquals("mine/iron", nodes.get(0).getAsString());
        assertEquals("mine/coal", nodes.get(1).getAsString());
    }

    @Test
    void normalizesInlineRequiresList() {
        FrontmatterParser.Result r = parse("""
                ---
                requires: ["mine/iron"]
                ---
                """);
        assertEquals("mine/iron", r.meta().getAsJsonObject("requires")
                .getAsJsonArray("nodes").get(0).getAsString());
    }

    @Test
    void leavesBodyHorizontalRulesAlone() {
        FrontmatterParser.Result r = parse("""
                ---
                title: Melter
                ---

                First part.

                ---

                more: text
                """);
        assertEquals("Melter", r.meta().get("title").getAsString());
        assertEquals(1, r.meta().size());
        assertEquals("First part.\n\n---\n\nmore: text", r.body());
    }

    @Test
    void stripsBomAndNormalizesCrlf() {
        FrontmatterParser.Result r = FrontmatterParser.parse("pages/win.md",
                "\uFEFF---\r\ntitle: Melter\r\n---\r\n\r\nBody line.\r\n");
        assertTrue(r.hasFrontmatter());
        assertEquals("Melter", r.meta().get("title").getAsString());
        assertEquals("Body line.", r.body());
        assertFalse(r.body().contains("\r"));
    }

    @Test
    void treatsAFileWithoutFenceAsBodyOnly() {
        FrontmatterParser.Result r = parse("""
                # Melter

                Melt ore into metal.
                """);
        assertFalse(r.hasFrontmatter());
        assertEquals(0, r.meta().size());
        assertEquals("# Melter\n\nMelt ore into metal.", r.body());
        assertTrue(r.problems().isEmpty());
    }

    @Test
    void allowsAnEmptyFrontmatterBlock() {
        FrontmatterParser.Result r = parse("""
                ---
                ---
                Text.
                """);
        assertTrue(r.hasFrontmatter());
        assertEquals(0, r.meta().size());
        assertEquals("Text.", r.body());
        assertTrue(r.problems().isEmpty());
    }

    @Test
    void reportsAnUnclosedFence() {
        FrontmatterParser.Result r = parse("""
                ---
                title: Melter
                """);
        assertFalse(r.hasFrontmatter());
        assertEquals(1, r.problems().size());
        assertEquals(GuideDataValidator.Severity.ERROR, r.problems().get(0).severity());
        assertTrue(r.problems().get(0).message().contains("not closed"));
        assertEquals("line 1", r.problems().get(0).path());
    }

    @Test
    void reportsTabIndentation() {
        FrontmatterParser.Result r = parse("---\ntitle: Melter\n\tx: 2\n---\nbody");
        assertTrue(r.hasFrontmatter());
        assertEquals(1, r.problems().size());
        assertEquals(GuideDataValidator.Severity.ERROR, r.problems().get(0).severity());
        assertTrue(r.problems().get(0).message().contains("tab"));
        assertEquals("line 3", r.problems().get(0).path());
    }

    @Test
    void reportsAMalformedLine() {
        FrontmatterParser.Result r = parse("""
                ---
                title Melter
                ---
                body
                """);
        assertTrue(r.hasFrontmatter());
        assertEquals(1, r.problems().size());
        assertTrue(r.problems().get(0).message().contains("key: value"));
        assertEquals("line 2", r.problems().get(0).path());
    }

    @Test
    void keepsNamespacedIdsInRequiresArrayAndInlineFlowObjects() {
        FrontmatterParser.Result r = parse("""
                ---
                requires:
                  - kuronami_fi:fieldcraft/missing_prereq_demo
                  - minecraft:iron_ingot
                tasks:
                  - { type: item, item: minecraft:raw_iron, count: 2 }
                ---
                body
                """);
        assertTrue(r.problems().isEmpty(), () -> r.problems().toString());
        var nodes = r.meta().getAsJsonObject("requires").getAsJsonArray("nodes");
        assertEquals("kuronami_fi:fieldcraft/missing_prereq_demo", nodes.get(0).getAsString());
        assertEquals("minecraft:iron_ingot", nodes.get(1).getAsString());
        var task = r.meta().getAsJsonArray("tasks").get(0).getAsJsonObject();
        assertEquals("item", task.get("type").getAsString());
        assertEquals("minecraft:raw_iron", task.get("item").getAsString());
        assertEquals(2, task.get("count").getAsInt());
    }

    @Test
    void stripsCommentsAfterQuotedScalarsAndApostrophes() {
        FrontmatterParser.Result r = parse("""
                ---
                title: 'Alloy' # trailing note
                subtitle: it's ready # second note
                ---
                body
                """);
        assertTrue(r.problems().isEmpty(), () -> r.problems().toString());
        assertEquals("Alloy", r.meta().get("title").getAsString());
        assertEquals("it's ready", r.meta().get("subtitle").getAsString());
    }

    @Test
    void unclosedFenceReturnsEmptyBody() {
        FrontmatterParser.Result r = parse("---\ntitle: Broken\nstill frontmatter");
        assertEquals("", r.body());
        assertEquals(1, r.problems().size());
    }

    @Test
    void excessiveInlineNestingReportsProblemWithoutStackOverflow() {
        String deep = "[".repeat(64) + "1" + "]".repeat(64);
        FrontmatterParser.Result r = parse("---\nfoo: " + deep + "\n---\nbody");
        assertEquals(1, r.problems().size());
        assertEquals(GuideDataValidator.Severity.ERROR, r.problems().get(0).severity());
        assertTrue(r.problems().get(0).message().contains("depth"));
    }
}
