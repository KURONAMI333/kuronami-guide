package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Pure-Java unit tests for v2.5.0 book_tree guide improvements (KG-B1 through KG-B4). */
final class BookTreeGuideTest {

    @Test
    void spreadCanvasFourArgReservesBottomBarAndThreeArgDelegates() {
        GuidePageLayout.Rect left = new GuidePageLayout.Rect(20, 16, 150, 180);
        GuidePageLayout.Rect right = new GuidePageLayout.Rect(184, 16, 150, 180);

        GuidePageLayout.Rect threeArg = BookTreeLayout.spreadCanvas(left, right, 20);
        GuidePageLayout.Rect fourArgZero = BookTreeLayout.spreadCanvas(left, right, 20, 0);
        assertEquals(threeArg, fourArgZero);

        GuidePageLayout.Rect withBar = BookTreeLayout.spreadCanvas(left, right, 30, 19);
        assertEquals(20, withBar.x());
        assertEquals(46, withBar.y());
        assertEquals(314, withBar.w());
        assertEquals(180 - 30 - 19, withBar.h());
        assertEquals(left.bottom() - 19, withBar.bottom());
    }

    @Test
    void rightEdgeRibbonsPinToggleCoordinateAndStayClearOfBookmarksOnCompactBook() {
        int bookX = 40;
        int bookY = 12;
        int bookW = 360;
        int bookH = 216; // 854x480 compact height

        List<BookTreeLayout.RightRibbon> treeRibbons = BookTreeLayout.rightEdgeRibbons(
                bookX, bookY, bookW, bookH, true, true, true);
        assertEquals(3, treeRibbons.size());
        assertEquals("settings", treeRibbons.get(0).kind());
        assertEquals("search", treeRibbons.get(1).kind());
        assertEquals("toggle", treeRibbons.get(2).kind());

        // Strict vertical ordering above the lower fore-edge margin (bookY + bookH - 14)
        int bottomEdge = bookY + bookH - 14;
        assertEquals(bottomEdge - BookTreeLayout.RIBBON_H, treeRibbons.get(0).y());
        assertTrue(treeRibbons.get(0).y() + treeRibbons.get(0).h() <= bottomEdge);
        assertEquals(treeRibbons.get(0).y() - BookTreeLayout.RIBBON_GAP - BookTreeLayout.RIBBON_H,
                treeRibbons.get(1).y());
        assertEquals(treeRibbons.get(1).y() - BookTreeLayout.RIBBON_GAP - BookTreeLayout.RIBBON_H,
                treeRibbons.get(2).y());

        // Same flags in spread mode give the exact same toggle coordinate for 1-click round-trip
        BookTreeLayout.RightRibbon spreadToggle = BookTreeLayout.rightEdgeRibbons(
                bookX, bookY, bookW, bookH, true, true, true).stream()
                .filter(r -> "toggle".equals(r.kind())).findFirst().orElseThrow();
        assertEquals(treeRibbons.get(2).x(), spreadToggle.x());
        assertEquals(treeRibbons.get(2).y(), spreadToggle.y());

        // Bookmarks capped 6px above top right ribbon never overlap
        int topRibbonY = treeRibbons.stream().mapToInt(BookTreeLayout.RightRibbon::y).min().orElseThrow();
        int capBottom = topRibbonY - 6;
        int bookmarkStartY = bookY + 20;
        int itemH = 16;
        int count = 5;
        int gap = BookTreeLayout.bookmarkGapForHeight(capBottom - bookmarkStartY, itemH, 4, count);
        int lastBottom = bookmarkStartY + (count - 1) * (itemH + gap) + itemH;
        assertTrue(lastBottom <= capBottom,
                "Bookmarks (" + lastBottom + ") must stay above right ribbons cap (" + capBottom + ")");
    }

    @Test
    void currentNodePillPrefersBelowFlipsAboveOnClipOrCollisionAndClampsHorizontally() {
        int canvasW = 300;
        int canvasH = 160;
        int pillW = 80;
        int pillH = 13;

        // Open centre -> below tile
        GuidePageLayout.Rect below = BookTreeLayout.currentNodePill(
                140, 60, 20, pillW, pillH, canvasW, canvasH, List.of());
        assertEquals(60 + 20 + 3, below.y());
        assertEquals(150 - pillW / 2, below.x());

        // Near bottom edge -> flips above tile
        GuidePageLayout.Rect nearBottom = BookTreeLayout.currentNodePill(
                140, 134, 20, pillW, pillH, canvasW, canvasH, List.of());
        assertEquals(134 - 3 - pillH, nearBottom.y());

        // Other tile directly below -> flips above tile
        GuidePageLayout.Rect blocker = new GuidePageLayout.Rect(140, 82, 20, 20);
        GuidePageLayout.Rect avoidsOther = BookTreeLayout.currentNodePill(
                140, 60, 20, pillW, pillH, canvasW, canvasH, List.of(blocker));
        assertEquals(60 - 3 - pillH, avoidsOther.y());

        // Near left & right edges -> clamped inside [3, canvasW - pillW - 3]
        GuidePageLayout.Rect nearLeft = BookTreeLayout.currentNodePill(
                4, 60, 20, pillW, pillH, canvasW, canvasH, List.of());
        assertEquals(3, nearLeft.x());
        GuidePageLayout.Rect nearRight = BookTreeLayout.currentNodePill(
                280, 60, 20, pillW, pillH, canvasW, canvasH, List.of());
        assertEquals(canvasW - pillW - 3, nearRight.x());

        // Top-edge tile with another tile directly below -> neither below nor above is clear -> slides to right side
        GuidePageLayout.Rect topBlocker = new GuidePageLayout.Rect(140, 32, 20, 20);
        GuidePageLayout.Rect sideAvoid = BookTreeLayout.currentNodePill(
                140, 10, 20, pillW, pillH, canvasW, canvasH, List.of(topBlocker));
        assertEquals(140 + 20 + 3, sideAvoid.x());
        assertTrue(sideAvoid.right() <= canvasW - 2);
    }

    @Test
    void chapterSubtitleResolutionHonorsInlineKeyFallbackAndBlankSuppression() {
        Map<String, String> lang = Map.of(
                "progression.example.foundry.subtitle", "Build your first furnace",
                "guide.example.custom_sub", "Custom localized subtitle",
                "guide.example.inline_word", "smelting"
        );

        // 1. Explicit inline literal wins over auto lang key
        assertEquals("Literal goal", ClientText.resolveChapterSubtitle(
                "Literal goal", false, "example", "foundry", lang::get));

        // 2. Explicit inline translation key resolves via lang
        assertEquals("Custom localized subtitle", ClientText.resolveChapterSubtitle(
                "guide.example.custom_sub", false, "example", "foundry", lang::get));

        // 3. Inline $(key) token expands cleanly
        assertEquals("Learn smelting basics", ClientText.resolveChapterSubtitle(
                "Learn $(guide.example.inline_word) basics", false, "example", "foundry", lang::get));

        // 4. Omitted inline falls back to progression.<ns>.<path>.subtitle
        assertEquals("Build your first furnace", ClientText.resolveChapterSubtitle(
                null, false, "example", "foundry", lang::get));

        // 5. Missing both inline and lang key -> null
        assertNull(ClientText.resolveChapterSubtitle(
                null, false, "example", "unknown_ch", lang::get));

        // 6. Explicit blank string suppresses fallback -> null
        assertNull(ClientText.resolveChapterSubtitle(
                "", true, "example", "foundry", lang::get));
    }

    private record StubNode(String key, double x, double y, List<String> reqs) {
    }

    @Test
    void orderNodesPlacesTreeRootBeforeUpperBranchAndGuidesSoftProgressFromRoot() {
        StubNode root = new StubNode("ch:root", 0.0, 0.0, List.of());
        StubNode upper = new StubNode("ch:upper", 2.5, -1.1, List.of("ch:root"));
        StubNode lower = new StubNode("ch:lower", 2.5, 1.1, List.of("ch:root"));
        StubNode merge = new StubNode("ch:merge", 5.0, 0.0, List.of("ch:upper", "ch:lower"));

        // Shuffled input with upper branch first (smaller y than root)
        List<StubNode> ordered = BookIndexLogic.orderNodes(
                List.of(upper, merge, lower, root),
                StubNode::key, StubNode::x, StubNode::y, StubNode::reqs);
        assertEquals(List.of("ch:root", "ch:upper", "ch:lower", "ch:merge"),
                ordered.stream().map(StubNode::key).toList());

        // Soft guide selects root first, then upper branch, then lower, then merge
        List<BookIndexLogic.SoftGuideEntry> guideEntries = ordered.stream()
                .map(n -> new BookIndexLogic.SoftGuideEntry(n.key(), "ch", true))
                .toList();
        assertEquals("ch:root", BookIndexLogic.softGuideCurrent(guideEntries, k -> false).currentKey());
        assertEquals("ch:upper", BookIndexLogic.softGuideCurrent(guideEntries, "ch:root"::equals).currentKey());
        assertEquals("ch:lower", BookIndexLogic.softGuideCurrent(guideEntries,
                k -> "ch:root".equals(k) || "ch:upper".equals(k)).currentKey());
        assertEquals("ch:merge", BookIndexLogic.softGuideCurrent(guideEntries,
                k -> !"ch:merge".equals(k)).currentKey());
    }

    @Test
    void orderNodesHandlesCyclesDeterministicallyWithoutDroppingEntries() {
        StubNode entry = new StubNode("ch:entry", -2.0, 0.0, List.of());
        StubNode a = new StubNode("ch:a", 0.0, 0.0, List.of("ch:b"));
        StubNode b = new StubNode("ch:b", 2.0, 0.0, List.of("ch:a"));
        StubNode tail = new StubNode("ch:tail", 4.0, 0.0, List.of("ch:b"));

        List<StubNode> ordered = BookIndexLogic.orderNodes(
                List.of(tail, b, a, entry),
                StubNode::key, StubNode::x, StubNode::y, StubNode::reqs);
        assertEquals(List.of("ch:entry", "ch:a", "ch:b", "ch:tail"),
                ordered.stream().map(StubNode::key).toList());
    }

    @Test
    void orderNodesPreservesRowMajorOrderForCatalogGridWithoutInChapterEdges() {
        StubNode r0c0 = new StubNode("cat:a", 0.0, 0.0, List.of("other_ch:prereq"));
        StubNode r0c1 = new StubNode("cat:b", 1.0, 0.0, List.of("cat:b")); // self-loop ignored
        StubNode r1c0 = new StubNode("cat:c", 0.0, 1.0, List.of());
        StubNode r1c1 = new StubNode("cat:d", 1.0, 1.0, List.of());

        List<StubNode> ordered = BookIndexLogic.orderNodes(
                List.of(r1c1, r0c1, r1c0, r0c0),
                StubNode::key, StubNode::x, StubNode::y, StubNode::reqs);
        assertEquals(List.of("cat:a", "cat:b", "cat:c", "cat:d"),
                ordered.stream().map(StubNode::key).toList());
    }

    @Test
    void currentNodePillPrefersWiderClearanceAboveUpperBranchAndAppliesFourPxMargin() {
        int canvasW = 300;
        int canvasH = 160;
        int pillW = 72;
        int pillH = 13;

        // Upper-branch tile at y=50: another tile sits in the diamond centre below (y=78, clear by 12px for below pill,
        // while space above has >40px clearance). Both below and above pass 4px pad, so wider clearance chooses above.
        GuidePageLayout.Rect lowerBranch = new GuidePageLayout.Rect(140, 96, 20, 20);
        GuidePageLayout.Rect leftRoot = new GuidePageLayout.Rect(92, 72, 20, 20);
        GuidePageLayout.Rect pill = BookTreeLayout.currentNodePill(
                140, 50, 20, pillW, pillH, canvasW, canvasH, List.of(lowerBranch, leftRoot));
        assertEquals(50 - 3 - pillH, pill.y(), "Upper branch should prefer wider open space above");

        // Tight neighbour within 4px margin below (gap = 2px) -> rejected by 4px padding, flips above
        GuidePageLayout.Rect nearBelow = new GuidePageLayout.Rect(140, 88, 20, 20);
        GuidePageLayout.Rect padded = BookTreeLayout.currentNodePill(
                140, 50, 20, pillW, pillH, canvasW, canvasH, List.of(nearBelow));
        assertEquals(50 - 3 - pillH, padded.y());

        // Equal/no neighbours -> still prefers below
        GuidePageLayout.Rect open = BookTreeLayout.currentNodePill(
                140, 60, 20, pillW, pillH, canvasW, canvasH, List.of());
        assertEquals(60 + 20 + 3, open.y());
    }
}
