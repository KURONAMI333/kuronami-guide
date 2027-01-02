package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V302HotfixTest {

    @Test
    void pickBoardChapterResolvesFallbackPriorityFromCatalogOrList() {
        List<String> chapters = List.of("gear_catalog", "basics_tree", "vehicles_tree", "showcase_gallery", "notes_list");
        Map<String, String> overviews = Map.of(
                "gear_catalog", "catalog",
                "basics_tree", "tree",
                "vehicles_tree", "tree",
                "showcase_gallery", "gallery",
                "notes_list", "list");

        // 1. Already on a board chapter -> keep it
        assertEquals("showcase_gallery", BookSpreadIndexScreen.pickBoardChapterId(
                chapters, overviews::get, "showcase_gallery", "vehicles_tree", "basics_tree"));
        // 2. On catalog -> prefer last viewed board chapter
        assertEquals("vehicles_tree", BookSpreadIndexScreen.pickBoardChapterId(
                chapters, overviews::get, "gear_catalog", "vehicles_tree", "basics_tree"));
        // 3. Invalid or non-board lastBoard -> prefer active soft-guide board chapter
        assertEquals("vehicles_tree", BookSpreadIndexScreen.pickBoardChapterId(
                chapters, overviews::get, "gear_catalog", "notes_list", "vehicles_tree"));
        // 4. Soft chapter is also catalog -> fall back to first tree chapter
        assertEquals("basics_tree", BookSpreadIndexScreen.pickBoardChapterId(
                chapters, overviews::get, "notes_list", null, "gear_catalog"));
        // 5. Book has only gallery + catalog -> fall back to first gallery chapter
        List<String> galleryOnly = List.of("gear_catalog", "showcase_gallery");
        assertEquals("showcase_gallery", BookSpreadIndexScreen.pickBoardChapterId(
                galleryOnly, overviews::get, "gear_catalog", null, null));
    }

    @Test
    void wholeBookSpreadSearchFindsOtherChapterJapaneseQueryAndProtectsUnknownSpoilers() {
        List<BookSpreadIndexScreen.SearchCandidate> candidates = List.of(
                new BookSpreadIndexScreen.SearchCandidate(
                        "gear_wrench", "gear_catalog", "装備と道具",
                        "モンキーレンチ", "配管の組み立て用工具",
                        "機械の向きを変えたり配管を接続する工具です。", "レンチ", null, false),
                new BookSpreadIndexScreen.SearchCandidate(
                        "desert_buggy", "vehicles_tree", "乗り物と移動",
                        "荒野バギー", "砂漠を高速走破する四輪車",
                        "燃料を積んで荒野を駆け抜けるバギーの組み立て手順。", "バギー", null, false),
                new BookSpreadIndexScreen.SearchCandidate(
                        "fuel_note", "basics_tree", "基礎知識",
                        "燃料の精製", "駆動系の基礎",
                        "バギーや発電機に使う燃料を精製炉で作ります。", "", null, false),
                new BookSpreadIndexScreen.SearchCandidate(
                        "secret_boss", "endgame_tree", "終盤の記録",
                        "???", "秘密のバギー守護者",
                        "バギーの試作機を守る隠しボスの詳細な攻略手順。", "隠しバギーコア", null, true));

        List<String> hits = BookSpreadIndexScreen.searchBookEntryKeys(candidates, "バギー");
        assertEquals(List.of("desert_buggy", "fuel_note"), hits);
        assertFalse(hits.contains("secret_boss"), "unknown_when entry must not leak spoiler subtitle/body/item matches");

        // Subtitle match from another chapter
        assertEquals(List.of("desert_buggy"), BookSpreadIndexScreen.searchBookEntryKeys(candidates, "四輪車"));
        // CJK 2-gram fallback
        assertTrue(BookSpreadIndexScreen.searchBookEntryKeys(candidates, "荒野走破四輪").contains("desert_buggy"));
    }

    @Test
    void tooltipMaxWidthAndWrappingKeepLongJapaneseLinesInside427x240Viewport() {
        int maxTextW = Ui.maxTooltipTextWidth(427, 1.0f);
        assertTrue(maxTextW >= 80 && maxTextW + 2 * Ui.S2 <= 220,
                "427px screen should cap tooltip box within 220px, got maxTextW=" + maxTextW);

        // Approximate MC glyph metrics: 9px per CJK char, 6px per ASCII char
        ToIntFunction<String> measure = s -> {
            int w = 0;
            for (int i = 0; i < s.length(); i++) {
                w += s.charAt(i) > 0x7F ? 9 : 6;
            }
            return w;
        };
        String longSummary = "砂漠や荒野を高速で駆け抜ける四輪車両です。燃料タンクへ精製油を補給し、予備タイヤと整備用レンチを携帯してから出発しましょう。";
        List<String> wrapped = Ui.wrapTooltipPlainLines(
                List.of("荒野バギー", longSummary), 427, 1.0f, measure);
        assertTrue(wrapped.size() >= 3, "long summary must wrap into multiple lines");
        assertEquals("荒野バギー", wrapped.get(0));
        int maxObservedW = 0;
        for (String line : wrapped) {
            int lw = measure.applyAsInt(line);
            assertTrue(lw <= maxTextW, "wrapped line exceeds maxTextW (" + lw + " > " + maxTextW + "): " + line);
            maxObservedW = Math.max(maxObservedW, lw);
        }
        int boxW = maxObservedW + 2 * Ui.S2;
        int boxH = wrapped.size() * 10 + 2 * Ui.S1 - 2;
        int[] clamped = Ui.clampTooltipBox(410, 225, boxW, boxH, 427, 240);
        assertTrue(clamped[0] >= 4 && clamped[0] + boxW <= 427 - 4);
        assertTrue(clamped[1] >= 4 && clamped[1] + boxH <= 240 - 4);
    }

    @Test
    void inventoryButtonSuppressesDuplicateModSubtitleWhenTitleMatchesModName() {
        assertFalse(InventoryQuestButton.shouldShowModSubtitle("Ironworks", "Ironworks"));
        assertFalse(InventoryQuestButton.shouldShowModSubtitle("  ironworks ", "Ironworks"));
        assertFalse(InventoryQuestButton.shouldShowModSubtitle("鍛冶の図録", null));
        assertFalse(InventoryQuestButton.shouldShowModSubtitle("鍛冶の図録", "   "));
        assertTrue(InventoryQuestButton.shouldShowModSubtitle("鍛冶の図録", "Ironworks"));
        assertTrue(InventoryQuestButton.shouldShowModSubtitle("Field Manual", "Ironworks"));
    }
}
