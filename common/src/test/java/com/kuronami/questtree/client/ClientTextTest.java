package com.kuronami.questtree.client;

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
}
