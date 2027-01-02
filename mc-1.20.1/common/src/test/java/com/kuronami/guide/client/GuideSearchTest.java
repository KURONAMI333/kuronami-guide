package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Body-text search, including Japanese substrings and markup that must not be searchable. */
class GuideSearchTest {

    @Test
    void japaneseSubstringMatches() {
        String body = "鉄インゴットを熔かして鋼を作る。&a鋼は工具の材料です。";
        assertTrue(GuideSearch.descriptionMatches(body, "鋼"));
        assertTrue(GuideSearch.descriptionMatches(body, "熔かして"));
        assertTrue(GuideSearch.descriptionMatches(body, "工具の材料"));
        assertFalse(GuideSearch.descriptionMatches(body, "金インゴット"));
    }

    @Test
    void markupIsNotSearchableButLinkLabelsAre() {
        String body = "&a{item:minecraft:iron_ingot} を {quest:two/iron 鉄の時代} で使う\\n{embed:mod:press}";
        String flat = GuideSearch.flatten(body);
        assertTrue(flat.contains("鉄の時代"), flat);
        assertFalse(flat.contains("embed:"), flat);
        assertFalse(flat.contains("item:"), flat);
        assertFalse(flat.contains("quest:"), flat);
        assertFalse(flat.contains("&a"), flat);
        assertFalse(flat.contains("\\n"), "escaped newlines become spaces: " + flat);
    }

    @Test
    void flattenIsCaseInsensitive() {
        assertEquals("abc iron age", GuideSearch.flatten("ABC {quest:x Iron Age}"));
        assertTrue(GuideSearch.descriptionMatches("Iron Age", "iron"));
    }

    @Test
    void anEmptyQueryMatchesEverything() {
        assertTrue(GuideSearch.descriptionMatches("anything", ""));
    }

    @Test
    void fullWidthQueryAndDescriptionMatchAfterNfkc() {
        assertTrue(GuideSearch.descriptionMatches("これはｉｒｏｎです", "iron"));
        assertTrue(GuideSearch.descriptionMatches("IRON", "ｉｒON"));
        assertEquals("これはironです", GuideSearch.flatten("これはｉｒｏｎです"));
        assertTrue(GuideSearch.descriptionMatches("鉄 インゴット", "　鉄　インゴット　"));
    }

    @Test
    void queryLanguageGroupsAndExcludes() {
        // space-separated terms are ANDed inside a group
        assertTrue(GuideSearch.parseQuery("iron sword").matches("an iron sword"));
        assertFalse(GuideSearch.parseQuery("iron sword").matches("iron shield"));
        // | and OR start a new group
        assertTrue(GuideSearch.parseQuery("iron | steel").matches("steel plate"));
        assertFalse(GuideSearch.parseQuery("iron | steel").matches("copper plate"));
        assertTrue(GuideSearch.parseQuery("iron OR steel").matches("steel plate"));
        assertFalse(GuideSearch.parseQuery("iron OR steel").matches("copper"));
        // a leading - excludes the next term, quoted or not
        assertTrue(GuideSearch.parseQuery("iron -sword").matches("iron shield"));
        assertFalse(GuideSearch.parseQuery("iron -sword").matches("iron sword"));
        assertTrue(GuideSearch.parseQuery("-sword").matches("iron shield"));
        assertFalse(GuideSearch.parseQuery("-sword").matches("iron sword"));
        assertTrue(GuideSearch.parseQuery("-\"iron sword\" iron").matches("iron shield"));
        assertFalse(GuideSearch.parseQuery("-\"iron sword\" iron").matches("iron sword"));
        // an empty query matches everything, as before
        assertTrue(GuideSearch.parseQuery("").matches("anything"));
        assertTrue(GuideSearch.parseQuery(null).matches("anything"));
        assertTrue(GuideSearch.parseQuery("   ").matches("anything"));
    }

    @Test
    void phrasesNeedTheWholeRunOfText() {
        assertTrue(GuideSearch.parseQuery("\"iron sword\"").matches("an iron sword"));
        assertFalse(GuideSearch.parseQuery("\"iron sword\"").matches("iron big sword"));
        assertTrue(GuideSearch.parseQuery("\"iron sword\" steel").matches("iron sword, steel plate"));
        assertFalse(GuideSearch.parseQuery("\"iron sword\" steel").matches("iron sword, copper plate"));
        // a hyphen inside a word is part of the term, not an exclusion
        assertTrue(GuideSearch.parseQuery("atm-x").matches("the atm-x machine"));
        assertFalse(GuideSearch.parseQuery("atm-x").matches("the atm machine"));
    }

    @Test
    void stemsFoldPluralsAndVerbEndingsBothWays() {
        assertEquals("furnace", GuideSearch.stem("furnaces"));
        assertEquals("smelt", GuideSearch.stem("smelting"));
        assertEquals("smelt", GuideSearch.stem("smelted"));
        assertEquals("story", GuideSearch.stem("stories"));
        assertEquals("watch", GuideSearch.stem("watches"));
        assertEquals("class", GuideSearch.stem("classes"));
        assertEquals(null, GuideSearch.stem("gas"));
        assertEquals(null, GuideSearch.stem("boss"));
        assertEquals(null, GuideSearch.stem("鋼鉄"));

        assertTrue(GuideSearch.parseQuery("furnaces").matches("a furnace"));
        assertTrue(GuideSearch.parseQuery("furnace").matches("two furnaces"));
        assertTrue(GuideSearch.parseQuery("smelting").matches("smelt ore"));
        assertTrue(GuideSearch.parseQuery("smelted").matches("smelting ore"));
        assertTrue(GuideSearch.parseQuery("stories").matches("one story"));
    }

    @Test
    void shortStemsDoNotFoldOntoUnrelatedWords() {
        // "uses" would stem to "us", a substring of unrelated words: no stem is offered under three letters
        assertEquals(null, GuideSearch.stem("uses"));
        assertFalse(GuideSearch.parseQuery("uses").matches("because it works"));
        assertTrue(GuideSearch.parseQuery("uses").matches("it uses coal"));
        // longer words still fold both ways
        assertTrue(GuideSearch.parseQuery("furnaces").matches("a furnace"));
        assertTrue(GuideSearch.parseQuery("smelting").matches("smelt ore"));
        assertEquals("furnace", GuideSearch.stem("furnaces"));
        assertEquals("smelt", GuideSearch.stem("smelting"));
    }

    @Test
    void japaneseQueriesStayPlainSubstrings() {
        assertTrue(GuideSearch.parseQuery("鋼").matches("鋼は工具の材料"));
        assertFalse(GuideSearch.parseQuery("鋼").matches("鉄の時代"));
        assertTrue(GuideSearch.parseQuery("鉄 インゴット").matches("鉄のインゴットと鋼"));
        assertTrue(GuideSearch.matches("鉄 インゴット", "　鉄　インゴット　"));
    }

    @Test
    void aFullWidthTitleMatchesBothWidthsInTheCachedNodeText() {
        String text = GuideSearch.nodeSearchText("ＡＴＭ", List.of("鉄インゴット"), List.of("ダイヤモンド"),
                List.of(), "本文");
        assertTrue(GuideSearch.matches(text, "ＡＴＭ"));
        assertTrue(GuideSearch.matches(text, "atm"));
        assertTrue(text.contains("atm"));
        assertFalse(GuideSearch.matches(text, "ATM-X"));
    }

    @Test
    void plainAndFlattenStripNewDecorationsAndExtractCardHeaderCleanly() {
        String raw = """
                :::card icon=washoku:kamado title="かまど" tag="調理器具" tone=accent style=box
                {badge:手順 tone=accent} を `右クリック` で ==加熱== して __弱火__ と {mark:注意 tone=warn} を確認。
                :::
                """;
        String plain = GuideSearch.plain(raw);
        assertTrue(plain.contains("かまど"), plain);
        assertTrue(plain.contains("調理器具"), plain);
        assertTrue(plain.contains("手順"), plain);
        assertTrue(plain.contains("右クリック"), plain);
        assertTrue(plain.contains("加熱"), plain);
        assertTrue(plain.contains("弱火"), plain);
        assertTrue(plain.contains("注意"), plain);
        assertFalse(plain.contains(":::"), plain);
        assertFalse(plain.contains("icon="), plain);
        assertFalse(plain.contains("tone="), plain);
        assertFalse(plain.contains("style="), plain);
        assertFalse(plain.contains("=="), plain);
        assertFalse(plain.contains("__"), plain);
        assertFalse(plain.contains("`"), plain);

        assertTrue(GuideSearch.descriptionMatches(raw, "かまど"));
        assertTrue(GuideSearch.descriptionMatches(raw, "加熱"));
        assertTrue(GuideSearch.descriptionMatches(raw, "注意"));
        assertFalse(GuideSearch.descriptionMatches(raw, "style=box"));
        assertFalse(GuideSearch.descriptionMatches(raw, "tone=warn"));
    }

    @Test
    void itemNameAndLabelledTokensExpandCleanlyWithoutSpuriousSpacesInJapanese() {
        java.util.Map<String, String> names = java.util.Map.of(
                "example:pressure_drum", "圧力ドラム",
                "example:steam_valve", "蒸気弁",
                "#example:copper_ores", "銅鉱石"
        );
        java.util.function.Function<String, String> resolver = names::get;

        String jp = "ボイラーや{item_name:example:pressure_drum}で充填して使います。";
        assertEquals("ボイラーや圧力ドラムで充填して使います。", GuideSearch.plain(jp, resolver));
        assertTrue(GuideSearch.flatten(jp, resolver).contains("ボイラーや圧力ドラムで充填して"));

        String labelled = "{item:example:steam_valve label}と{tag:example:copper_ores badge}を組み合わせます。";
        assertEquals("蒸気弁と銅鉱石を組み合わせます。", GuideSearch.plain(labelled, resolver));
        assertFalse(GuideSearch.plain(labelled, resolver).contains("{item:"));
        assertFalse(GuideSearch.plain(labelled, resolver).contains("{tag:"));

        // Null resolver or unknown item drops token cleanly without leaking raw syntax
        String fallback = GuideSearch.plain("装置は{item_name:example:unknown_part}で動きます。", null);
        assertFalse(fallback.contains("item_name"), fallback);
        assertFalse(fallback.contains("{"), fallback);
    }
}
