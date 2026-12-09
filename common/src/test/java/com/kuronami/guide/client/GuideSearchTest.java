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
    void aFullWidthTitleMatchesBothWidthsInTheCachedNodeText() {
        String text = GuideSearch.nodeSearchText("ＡＴＭ", List.of("鉄インゴット"), List.of("ダイヤモンド"),
                List.of(), "本文");
        assertTrue(GuideSearch.matches(text, "ＡＴＭ"));
        assertTrue(GuideSearch.matches(text, "atm"));
        assertTrue(text.contains("atm"));
        assertFalse(GuideSearch.matches(text, "ATM-X"));
    }
}
