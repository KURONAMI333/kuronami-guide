package com.kuronami.guide.importer;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A real-world Patchouli book as shipped by Iron's Spells: en_us plus a ja_jp translation, a dressed armor stand,
 *  a pamphlet landing page with an outside link, and the page kinds the importer used to drop or break. */
class PatchouliImporterLocaleNbtTest {

    private static final String STAND =
            "minecraft:armor_stand{ArmorItems:[{id:\"minecraft:iron_helmet\",Count:1b}],NoBasePlate:1b}";

    private static String lang(ImportOutput out, String locale, String key) {
        JsonObject entries = out.lang.get(locale);
        assertNotNull(entries, "no lang file for " + locale + " in " + out.lang.keySet());
        assertTrue(entries.has(key), locale + " lang lacks " + key + ": " + entries.keySet());
        return entries.get(key).getAsString();
    }

    private static Map<String, String> multiLocalePack() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/testns/patchouli_books/guide/book.json",
                "{\"name\":\"Iron Guide\",\"icon\":\"minecraft:book\",\"pamphlet\":true,\"show_progress\":false,"
                        + "\"landing_text\":\"Welcome. $(l:https://example.com/wiki)Wiki$(/l)\"}");
        files.put("data/testns/patchouli_books/guide/ja_jp/book.json",
                "{\"name\":\"鉄のガイド\",\"icon\":\"minecraft:book\",\"pamphlet\":true,\"show_progress\":false,"
                        + "\"landing_text\":\"ようこそ。$(l:https://example.com/wiki)Wiki$(/l)\"}");
        files.put("data/testns/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        files.put("data/testns/patchouli_books/guide/ja_jp/categories/basics.json",
                "{\"name\":\"基本\",\"icon\":\"minecraft:book\"}");
        files.put("data/testns/patchouli_books/guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"pages\":["
                        + "{\"type\":\"text\",\"title\":\"Start\","
                        + "\"text\":\"Hello $(l:basics/other)Other page$(/l) world\"},"
                        + "{\"type\":\"spotlight\",\"item\":\"minecraft:apple\",\"item_title\":\"Apple Title\","
                        + "\"text\":\"Tasty$(br2)treat\"},"
                        + "{\"type\":\"patchouli:entity\",\"entity\":\"" + STAND.replace("\"", "\\\"")
                        + "\",\"name\":\"Dressed Stand\"},"
                        + "{\"type\":\"patchouli:empty\",\"title\":\"Blank\",\"text\":\"should vanish\"},"
                        + "{\"type\":\"text\",\"text\":\"Only English\"}]}");
        files.put("data/testns/patchouli_books/guide/ja_jp/entries/basics/welcome.json",
                "{\"name\":\"ようこそ\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"pages\":["
                        + "{\"type\":\"text\",\"title\":\"開始\","
                        + "\"text\":\"こんにちは$(l:basics/other)別のページ$(/l)世界\"},"
                        + "{\"type\":\"spotlight\",\"item\":\"minecraft:apple\",\"item_title\":\"りんご\","
                        + "\"text\":\"おいしい$(br2)おやつ\"},"
                        + "{\"type\":\"patchouli:entity\",\"entity\":\"" + STAND.replace("\"", "\\\"")
                        + "\",\"name\":\"装備スタンド\"}]}");
        files.put("data/testns/patchouli_books/guide/en_us/entries/basics/other.json",
                "{\"name\":\"Other\",\"icon\":\"minecraft:book\",\"category\":\"basics\","
                        + "\"pages\":[{\"type\":\"text\",\"text\":\"Other text\"}]}");
        return files;
    }

    @Test
    void multiLocaleBookWritesEveryLocaleToLangAndKeysToData() {
        ImportOutput out = new ImportOutput("testns");
        PatchouliImporter.convert(multiLocalePack(), out);

        // both locales are written under one key set; the data files carry the keys, not one locale's wording
        assertEquals("Iron Guide", lang(out, "en_us", "patchouli.testns.guide.name"));
        assertEquals("鉄のガイド", lang(out, "ja_jp", "patchouli.testns.guide.name"));
        assertEquals("基本", lang(out, "ja_jp", "patchouli.testns.guide.category.basics.name"));
        assertEquals("ようこそ", lang(out, "ja_jp", "patchouli.testns.guide.entry.welcome.name"));
        assertEquals("開始", lang(out, "ja_jp", "patchouli.testns.guide.entry.welcome.page.0.title"));
        assertEquals("こんにちは{quest:basics/other 別のページ}世界",
                lang(out, "ja_jp", "patchouli.testns.guide.entry.welcome.page.0.text"));
        assertEquals("Hello {quest:basics/other Other page} world",
                lang(out, "en_us", "patchouli.testns.guide.entry.welcome.page.0.text"));
        assertEquals("おいしい おやつ",
                lang(out, "ja_jp", "patchouli.testns.guide.entry.welcome.page.1.text"));
        assertEquals("装備スタンド",
                lang(out, "ja_jp", "patchouli.testns.guide.entry.welcome.page.2.name"));
        // a page the translation lacks falls back to the base wording in that locale's file too
        assertEquals("Only English", lang(out, "ja_jp", "patchouli.testns.guide.entry.welcome.page.4.text"));

        String landingJa = lang(out, "ja_jp", "patchouli.testns.guide.landing_text");
        assertTrue(landingJa.contains("ようこそ") && landingJa.contains("Wiki"), landingJa);
        assertFalse(landingJa.contains("$("), landingJa);

        JsonObject book = out.books.get("guide");
        assertNotNull(book, out.books.keySet().toString());
        assertEquals("patchouli.testns.guide.name", book.get("name").getAsString());
        assertEquals("patchouli.testns.guide.name", book.get("title").getAsString());
        assertEquals("$(patchouli.testns.guide.landing_text)", book.get("landing_text").getAsString());
        assertEquals("index", book.getAsJsonObject("features").get("index_layout").getAsString());
        assertEquals("spread", book.getAsJsonObject("features").get("page_layout").getAsString());
        assertTrue(out.unmapped.containsKey("patchouli_book.show_progress"), out.unmapped.toString());
        assertFalse(out.unmapped.containsKey("patchouli_page.empty"), out.unmapped.toString());

        assertEquals("patchouli.testns.guide.category.basics.name",
                out.chapters.get("basics").get("title").getAsString());

        String page = out.pages.get("basics/welcome");
        assertNotNull(page, out.pages.keySet().toString());
        assertTrue(page.contains("patchouli.testns.guide.entry.welcome.name"), page);
        assertTrue(page.contains("## $(patchouli.testns.guide.entry.welcome.page.0.title)"), page);
        assertTrue(page.contains("{spotlight:minecraft:apple "
                + "title=\"$(patchouli.testns.guide.entry.welcome.page.1.item_title)\" "
                + "text=\"$(patchouli.testns.guide.entry.welcome.page.1.text)\"}"), page);
        assertTrue(page.contains("{entity_view:minecraft:armor_stand "
                + "nbt=\"{ArmorItems:[{id:\\\"minecraft:iron_helmet\\\",Count:1b}],NoBasePlate:1b}\" "
                + "name=\"$(patchouli.testns.guide.entry.welcome.page.2.name)\"}"), page);
        assertFalse(page.contains("should vanish"), page);
        assertFalse(page.contains("$(l:"), page);
    }

    @Test
    void singleLocaleBookStaysDirectWording() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("data/testns/patchouli_books/guide/book.json",
                "{\"name\":\"Test Guide\",\"icon\":\"minecraft:book\","
                        + "\"landing_text\":\"Landing $(l:https://example.com)Wiki$(/l)\"}");
        files.put("data/testns/patchouli_books/guide/en_us/categories/basics.json",
                "{\"name\":\"Basics\",\"icon\":\"minecraft:book\"}");
        files.put("data/testns/patchouli_books/guide/en_us/entries/basics/welcome.json",
                "{\"name\":\"Welcome\",\"icon\":\"minecraft:apple\",\"category\":\"basics\",\"pages\":["
                        + "{\"type\":\"entity\",\"entity\":\"minecraft:pig\",\"scale\":1.5,\"offset\":2,"
                        + "\"rotation\":30,\"name\":\"Pig\"},"
                        + "{\"type\":\"text\",\"text\":\"$(l:https://example.com)Outside$(/l) link\"}]}");
        ImportOutput out = new ImportOutput("testns");
        PatchouliImporter.convert(files, out);

        assertTrue(out.lang.isEmpty(), out.lang.toString());
        JsonObject book = out.books.get("guide");
        assertEquals("Test Guide", book.get("name").getAsString());
        assertEquals("Landing Wiki", book.get("landing_text").getAsString());
        assertEquals("spread", book.getAsJsonObject("features").get("index_layout").getAsString());
        assertFalse(out.unmapped.containsKey("patchouli_book.show_progress"), out.unmapped.toString());

        String page = out.pages.get("basics/welcome");
        assertTrue(page.contains("{entity_view:minecraft:pig scale=1.5 offset=2 rotation=30 name=\"Pig\"}"), page);
        assertTrue(page.contains("Outside"), page);
        assertFalse(page.contains("patchouli.testns"), page);
        assertFalse(page.contains("$(l:"), page);
    }

    @Test
    void langKeyCodesSurviveTextConversionAndBareLinksKeepTheirLabel() {
        assertEquals("Say $(patchouli.testns.guide.name) now",
                PatchouliImporter.patchouliText("Say $(patchouli.testns.guide.name) now"));
        assertEquals("Other", PatchouliImporter.patchouliText("$(l:basics/other)Other$(/l)"));
        assertEquals("Wiki", PatchouliImporter.patchouliText("$(l:https://example.com)Wiki$(/l)"));
    }
}
