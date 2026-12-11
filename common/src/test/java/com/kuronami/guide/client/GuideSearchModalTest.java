package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page finder's list and snippet, checked without Minecraft. */
class GuideSearchModalTest {

    /** Builds an entry the way the overlay does: folded haystack, readable body. */
    private static GuideSearchModal.Entry page(String key, String title, String chapter, String body) {
        return new GuideSearchModal.Entry(key, title, chapter,
                GuideSearch.flatten(title + " " + body), GuideSearch.plain(body));
    }

    @Test
    void aBodyWordTheTitleLacksIsFoundWithItsSnippet() {
        List<GuideSearchModal.Entry> pages = List.of(
                page("intro/steel", "鋼の時代", "序章", "鉄インゴットを熔かして鋼を作る。"),
                page("intro/copper", "銅の時代", "序章", "銅は電線とブロックになる。"));
        List<GuideSearchModal.Hit> hits = GuideSearchModal.search(pages, "電線");
        assertEquals(1, hits.size());
        assertEquals("intro/copper", hits.get(0).key());
        assertEquals("銅の時代", hits.get(0).title());
        assertEquals("序章", hits.get(0).chapter());
        assertTrue(hits.get(0).snippet().contains("電線"), hits.get(0).snippet());
    }

    @Test
    void caseAndWidthAreFoldedOnBothSides() {
        List<GuideSearchModal.Entry> pages = List.of(
                page("machines/press", "Hydraulic Press", "Machines", "The press squeezes Ingots into Plates."));
        assertFalse(GuideSearchModal.search(pages, "ｐｒｅｓｓ").isEmpty());
        assertFalse(GuideSearchModal.search(pages, "INGOTS").isEmpty());
        assertTrue(GuideSearchModal.search(pages, "missing").isEmpty());
    }

    @Test
    void aBlankQueryFindsNothing() {
        List<GuideSearchModal.Entry> pages = List.of(page("a/b", "A", "C", "body"));
        assertTrue(GuideSearchModal.search(pages, "").isEmpty());
        assertTrue(GuideSearchModal.search(pages, "   ").isEmpty());
        assertTrue(GuideSearchModal.search(null, "a").isEmpty());
        assertTrue(GuideSearchModal.search(pages, null).isEmpty());
    }

    @Test
    void theListKeepsThePageOrderAndStopsAtTheLimit() {
        List<GuideSearchModal.Entry> pages = new ArrayList<>();
        for (int i = 0; i < GuideSearchModal.LIMIT + 7; i++) {
            pages.add(page("chapter/page" + i, "Page " + i, "Chapter", "page body " + i));
        }
        List<GuideSearchModal.Hit> hits = GuideSearchModal.search(pages, "page");
        assertEquals(GuideSearchModal.LIMIT, hits.size());
        assertEquals("chapter/page0", hits.get(0).key());
        assertEquals("chapter/page" + (GuideSearchModal.LIMIT - 1), hits.get(hits.size() - 1).key());
    }

    @Test
    void theSnippetSitsOnTheMatchAndMarksWhatWasCut() {
        String body = "a".repeat(40) + " target " + "b".repeat(40);
        String snippet = GuideSearchModal.snippet(body, "target");
        assertTrue(snippet.startsWith("…"), snippet);
        assertTrue(snippet.contains("target"), snippet);
        assertTrue(snippet.endsWith("…"), snippet);
    }

    @Test
    void aTitleOnlyMatchShowsTheBodyFromItsStart() {
        String body = "A short body with no word for it.";
        String snippet = GuideSearchModal.snippet(body, "unrelated");
        assertEquals(body, snippet);
    }

    @Test
    void aMissingBodyIsAnEmptySnippet() {
        assertEquals("", GuideSearchModal.snippet(null, "x"));
        assertEquals("", GuideSearchModal.snippet("   ", "x"));
    }

    @Test
    void titleMatchesRankAheadOfBodyMatchesAndSupportMultiWordAnd() {
        List<GuideSearchModal.Entry> pages = List.of(
                page("basics/ores", "基本鉱石", "序章", "溶かし器で銅インゴットを精錬する。"),
                page("machines/melter", "最初の溶かし器", "基礎工業", "燃料で結晶を溶かす入門設備。"));
        List<GuideSearchModal.Hit> hits = GuideSearchModal.search(pages, "溶かし器");
        assertEquals(2, hits.size());
        assertEquals("machines/melter", hits.get(0).key());
        assertEquals("basics/ores", hits.get(1).key());

        List<GuideSearchModal.Hit> multi = GuideSearchModal.search(pages, "銅 溶かし器");
        assertEquals(1, multi.size());
        assertEquals("basics/ores", multi.get(0).key());
    }

    @Test
    void searchResultReportsOverflowAndHandlesNullHaystack() {
        List<GuideSearchModal.Entry> pages = new ArrayList<>();
        pages.add(new GuideSearchModal.Entry("null/item", "Null Safe", "Chapter", null, null));
        for (int i = 0; i < 6; i++) {
            pages.add(page("c/p" + i, "Item " + i, "Chapter", "common term " + i));
        }
        GuideSearchModal.Result result = GuideSearchModal.searchResult(pages, "common", 4);
        assertEquals(4, result.hits().size());
        assertEquals(6, result.totalMatches());
        assertEquals(2, result.overflow());
    }

    @Test
    void operatorsWorkInTheModal() {
        List<GuideSearchModal.Entry> pages = List.of(
                page("a/iron", "Iron", "C", "an iron sword"),
                page("a/steel", "Steel", "C", "a steel shield"),
                page("a/copper", "Copper", "C", "a copper plate"));
        // OR groups find either page
        List<GuideSearchModal.Hit> hits = GuideSearchModal.search(pages, "iron | steel");
        assertEquals(2, hits.size());
        hits = GuideSearchModal.search(pages, "iron OR steel");
        assertEquals(2, hits.size());
        // an exclusion can empty the list
        assertTrue(GuideSearchModal.search(pages, "sword -iron").isEmpty());
        // a phrase needs the whole run
        hits = GuideSearchModal.search(pages, "\"iron sword\"");
        assertEquals(1, hits.size());
        assertEquals("a/iron", hits.get(0).key());
        // exclusions alone look for nothing in the modal, though the bare matcher matches all
        assertTrue(GuideSearchModal.search(pages, "-iron").isEmpty());
    }

    @Test
    void markdownMarkersAreStrippedFromPlainSnippets() {
        String raw = "## 構造\n- **鉄鉱石** を `溶鉱炉` で溶かす\n> 注意点";
        String plain = GuideSearch.plain(raw);
        assertFalse(plain.contains("**"), plain);
        assertFalse(plain.contains("`"), plain);
        assertFalse(plain.contains("##"), plain);
        assertTrue(plain.contains("鉄鉱石"), plain);
        assertTrue(plain.contains("溶鉱炉"), plain);
        assertTrue(plain.contains("注意点"), plain);
    }
}
