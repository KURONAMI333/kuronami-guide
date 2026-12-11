package com.kuronami.guide.importer;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guide Wave 2A importer conversions: Patchouli's wider codes and macro carry-over, GuideME's inline tags. */
class GuideWave2ImportTest {

    @Test
    void patchouliDecorationsBecomeGuideMarkup() {
        assertEquals("*it*", PatchouliImporter.patchouliText("$(o)it$(/o)"));
        assertEquals("*it*", PatchouliImporter.patchouliText("$(italic)it$()"));
        assertEquals("*it*", PatchouliImporter.patchouliText("$(i)it$(/i)"));
        assertEquals("__u__", PatchouliImporter.patchouliText("$(n)u$(/n)"));
        assertEquals("__u__", PatchouliImporter.patchouliText("$(underline)u$(/underline)"));
        assertEquals("~~s~~", PatchouliImporter.patchouliText("$(m)s$(/m)"));
        assertEquals("~~s~~", PatchouliImporter.patchouliText("$(strike)s$(/strike)"));
        assertEquals("**b**", PatchouliImporter.patchouliText("$(b)b$(/b)"));
        assertEquals("**open**", PatchouliImporter.patchouliText("$(bold)open"));
    }

    @Test
    void patchouliColoursBecomeLegacyCodes() {
        assertEquals("&2red&r", PatchouliImporter.patchouliText("$(2)red$(/2)"));
        assertEquals("&fred&r", PatchouliImporter.patchouliText("$(f)red$()"));
    }

    @Test
    void patchouliKeyTooltipAndCommandBecomeTokens() {
        assertEquals("{key:key.jump}", PatchouliImporter.patchouliText("$(k:key.jump)"));
        assertEquals("{tip:label|the tip}", PatchouliImporter.patchouliText("$(t:the tip)label$(/t)"));
        assertEquals("{command:say hi|Say}", PatchouliImporter.patchouliText("$(c:say hi)Say$(/c)"));
        assertEquals("{command:say hi|Say}", PatchouliImporter.patchouliText("$(command:say hi)Say$(/command)"));
    }

    @Test
    void patchouliBookMacrosAreWrittenThroughNotReported() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\","
                        + "\"macros\":{\"brand\":\"K\",\"long\":\"" + "x".repeat(2000) + "\"}}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"icon\":\"minecraft:apple\",\"category\":\"basics\","
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"Hi\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        assertFalse(out.unmapped.containsKey("patchouli_book.macros"), out.unmapped.toString());
        var macros = out.books.get("guide").getAsJsonObject("macros");
        assertEquals("K", macros.get("brand").getAsString());
        assertEquals(1024, macros.get("long").getAsString().length());
    }

    @Test
    void patchouliSpotlightBracesInAttributesDoNotCutTheToken() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:apple\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        files.put("data/kuronami_test/patchouli_books/guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"icon\":\"minecraft:apple\",\"category\":\"basics\","
                        + "\"pages\":[{\"type\":\"spotlight\",\"item\":\"minecraft:apple\","
                        + "\"item_title\":\"Use {item} now\",\"text\":\"Caption {toc} here\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        PatchouliImporter.convert(files, out);

        String page = out.pages.get("basics/welcome");
        assertTrue(page.contains("title=\"Use (item) now\""), page);
        assertTrue(page.contains("text=\"Caption (toc) here\""), page);
        assertFalse(page.contains("{item}"), page);
        assertFalse(page.contains("{toc}"), page);
    }

    @Test
    void modonomiconSpotlightBracesInAttributesDoNotCutTheToken() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/kuronami_test/modonomicon/books/test/book.json",
                "{\"name\":\"Test Book\",\"icon\":{\"item\":\"minecraft:book\"}}");
        files.put("data/kuronami_test/modonomicon/books/test/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":{\"item\":\"minecraft:apple\"},\"sort_number\":1}");
        files.put("data/kuronami_test/modonomicon/books/test/entries/basics/root.json",
                "{\"name\":\"Root\",\"icon\":{\"item\":\"minecraft:apple\"},\"x\":0,\"y\":0,"
                        + "\"pages\":[{\"type\":\"modonomicon:spotlight\",\"item_id\":\"minecraft:apple\","
                        + "\"item_title\":\"Use {item} now\",\"text\":\"Caption {toc} here\"}]}");
        ImportOutput out = new ImportOutput("kuronami_test");
        ModonomiconImporter.convert(files, out);

        String page = out.pages.get("basics/root");
        assertTrue(page.contains("title=\"Use (item) now\""), page);
        assertTrue(page.contains("text=\"Caption (toc) here\""), page);
        assertFalse(page.contains("{item}"), page);
        assertFalse(page.contains("{toc}"), page);
    }

    @Test
    void guideMeCommandBracesDoNotCutTheToken() {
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

                <CommandLink command="say {hi}">Say {x}</CommandLink>
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        String page = out.pages.get("basics/welcome");
        assertTrue(page.contains("{command:say (hi)|Say (x)}"), page);
        assertFalse(page.contains("{command:say {hi}"), page);
    }

    @Test
    void guideMeInlineTagsBecomeGuideMarkupAndTokens() {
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

                <strong>bold</strong> <em>it</em> <u>under</u> <s>gone</s> <code>code</code> <KeyBind id="key.jump"/> <CommandLink command="say hi">Say</CommandLink>
                <CategoryIndex/> <SubPages category="basics"/>
                """);
        ImportOutput out = new ImportOutput("kuronami_test");
        GuideMeImporter.convert(files, out);

        String page = out.pages.get("basics/welcome");
        assertTrue(page.contains("**bold**"), page);
        assertTrue(page.contains("*it*"), page);
        assertTrue(page.contains("__under__"), page);
        assertTrue(page.contains("~~gone~~"), page);
        assertTrue(page.contains("`code`"), page);
        assertTrue(page.contains("{key:key.jump}"), page);
        assertTrue(page.contains("{command:say hi|Say}"), page);
        assertTrue(page.contains("{subpages}"), page);
        assertTrue(page.contains("{subpages:basics}"), page);
        assertFalse(out.unmapped.keySet().stream().anyMatch(k -> k.startsWith("guideme_tag")),
                out.unmapped.toString());
    }
}
