package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Imported reading books leave lang keys in their text; the model resolves them without touching ordinary prose. */
class ClientTextTest {

    private static final Map<String, String> LANG = Map.of(
            "patchouli.book.example.entry.welcome.name", "Welcome",
            "modonomicon.example.entry.intro.name", "Introduction",
            "modonomicon.example.text.hello", "Hello there");

    private static String lang(String key) {
        return LANG.get(key);
    }

    @Test
    void aWholeTranslationKeyIsResolved() {
        assertEquals("Welcome", ClientText.resolveKeyOrLiteral("patchouli.book.example.entry.welcome.name", ClientTextTest::lang));
        assertNull(ClientText.resolveKeyOrLiteral(null, ClientTextTest::lang));
    }

    @Test
    void ordinaryTextAndNumbersStayAsWritten() {
        assertEquals("Welcome to the guide", ClientText.resolveKeyOrLiteral("Welcome to the guide", ClientTextTest::lang));
        assertEquals("1.5", ClientText.resolveKeyOrLiteral("1.5", ClientTextTest::lang));
        assertEquals("minecraft:apple", ClientText.resolveKeyOrLiteral("minecraft:apple", ClientTextTest::lang));
        assertEquals("unknown.key.not.in.lang", ClientText.resolveKeyOrLiteral("unknown.key.not.in.lang", ClientTextTest::lang));
    }

    @Test
    void inlineLangTokensAreResolvedAndCommandsAreLeft() {
        assertEquals("Welcome - click here",
                ClientText.resolveMarkdownLangKeys(
                        "$(patchouli.book.example.entry.welcome.name) - click here", ClientTextTest::lang));
        assertEquals("See $(l:basics/welcome)Welcome$(/l)",
                ClientText.resolveMarkdownLangKeys("See $(l:basics/welcome)Welcome$(/l)", ClientTextTest::lang));
        assertEquals("a$(br)b", ClientText.resolveMarkdownLangKeys("a$(br)b", ClientTextTest::lang));
        assertEquals("outside $(not.a.key) stays",
                ClientText.resolveMarkdownLangKeys("outside $(not.a.key) stays", ClientTextTest::lang));
    }

    @Test
    void blockLinesAndOtherLinesAreKeptSeparate() {
        String body = "First line\n{item:minecraft:apple}\n{scene:test:press}\n$(modonomicon.example.text.hello)";
        String expected = "First line\n{item:minecraft:apple}\n{scene:test:press}\nHello there";
        assertEquals(expected, ClientText.resolveMarkdownLangKeys(body, ClientTextTest::lang));
    }

    @Test
    void aJsonComponentLineIsNotTouched() {
        String line = "{\"translate\":\"modonomicon.example.text.hello\",\"fallback\":\"Hello\"}";
        assertEquals(line, ClientText.resolveMarkdownLangKeys(line, ClientTextTest::lang));
    }

    @Test
    void bareHeadingAndParagraphKeysAreResolved() {
        String body = "## modonomicon.example.entry.intro.name\n\nmodonomicon.example.text.hello\n\n> patchouli.book.example.entry.welcome.name";
        String expected = "## Introduction\n\nHello there\n\n> Welcome";
        assertEquals(expected, ClientText.resolveMarkdownLangKeys(body, ClientTextTest::lang));
    }

    @Test
    void firstSummaryLineExtractsCleanPlainTextFromNewDecorationsAndCards() {
        String body = """
                :::card icon=minecraft:iron_ingot title="かまど" tag="調理器具" tone=accent
                {badge:基本 tone=accent} の ==薪をくべて== `右クリック` と __弱火__ で炊く。
                :::
                """;
        String summary = ClientText.firstSummaryLine(body, 64);
        assertEquals("基本 の 薪をくべて 右クリック と 弱火 で炊く。", summary);

        String markOnly = "{mark:焦げ注意 tone=warn} の扱いと foo__bar を確認する。";
        assertEquals("焦げ注意 の扱いと foo__bar を確認する。", ClientText.firstSummaryLine(markOnly, 64));

        // Card with no body prose falls back cleanly to its title without leaking card syntax
        String headerOnly = ":::card icon=minecraft:iron_ingot title=\"かまど\" tag=\"基本\" style=box\n{item_grid:minecraft:iron_ingot}\n:::";
        assertEquals("かまど", ClientText.firstSummaryLine(headerOnly, 48));
    }
}
