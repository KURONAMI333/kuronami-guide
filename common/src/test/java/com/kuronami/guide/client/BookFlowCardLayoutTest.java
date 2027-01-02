package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-Java unit tests for v4.0.0 Pillar 6A horizontal step-card layout ({@link BookFlowCardLayout}). */
class BookFlowCardLayoutTest {

    @Test
    void simpleThreeColumnChapterActivatesEqualWidthFlowCardsWithArrows() {
        // Deliberately huge X gaps in source coordinates (0, 6, 12) must be normalized cleanly
        List<BookFlowCardLayout.FlowNode> nodes = List.of(
                new BookFlowCardLayout.FlowNode("a", 0.0, 0.0, List.of()),
                new BookFlowCardLayout.FlowNode("b", 6.0, 0.0, List.of("a")),
                new BookFlowCardLayout.FlowNode("c", 12.0, 0.0, List.of("b"))
        );
        BookFlowCardLayout.FlowPlan plan = BookFlowCardLayout.layout(nodes, 20, 40, 420, 180, "auto");
        assertTrue(plan.active());
        assertEquals(3, plan.cols());
        assertEquals(1, plan.rows());
        assertEquals(BookFlowCardLayout.CARD_H, plan.cardH());
        assertTrue(plan.cardW() >= BookFlowCardLayout.CARD_MIN_W && plan.cardW() <= BookFlowCardLayout.CARD_MAX_W);
        assertEquals(3, plan.cards().size());
        assertEquals(2, plan.edges().size());
        // Cards are ordered left-to-right with zero overlap and centered inside canvas
        GuidePageLayout.Rect r0 = plan.cards().get(0).rect();
        GuidePageLayout.Rect r1 = plan.cards().get(1).rect();
        GuidePageLayout.Rect r2 = plan.cards().get(2).rect();
        assertTrue(r0.right() < r1.x() && r1.right() < r2.x());
        assertTrue(r0.x() >= 20 && r2.right() <= 440);
    }

    @Test
    void fourColumnOrFiveNodeOrNarrowCanvasFallsBackToNodeMap() {
        List<BookFlowCardLayout.FlowNode> fourCols = List.of(
                new BookFlowCardLayout.FlowNode("a", 0, 0, List.of()),
                new BookFlowCardLayout.FlowNode("b", 2, 0, List.of("a")),
                new BookFlowCardLayout.FlowNode("c", 4, 0, List.of("b")),
                new BookFlowCardLayout.FlowNode("d", 6, 0, List.of("c"))
        );
        assertFalse(BookFlowCardLayout.layout(fourCols, 0, 0, 420, 180, "auto").active());

        List<BookFlowCardLayout.FlowNode> fiveNodes = List.of(
                new BookFlowCardLayout.FlowNode("a", 0, 0, List.of()),
                new BookFlowCardLayout.FlowNode("b", 2, -1, List.of("a")),
                new BookFlowCardLayout.FlowNode("c", 2, 1, List.of("a")),
                new BookFlowCardLayout.FlowNode("d", 4, -1, List.of("b")),
                new BookFlowCardLayout.FlowNode("e", 4, 1, List.of("c"))
        );
        assertFalse(BookFlowCardLayout.layout(fiveNodes, 0, 0, 420, 180, "auto").active());

        List<BookFlowCardLayout.FlowNode> threeNodes = List.of(
                new BookFlowCardLayout.FlowNode("a", 0, 0, List.of()),
                new BookFlowCardLayout.FlowNode("b", 2, 0, List.of("a")),
                new BookFlowCardLayout.FlowNode("c", 4, 0, List.of("b"))
        );
        // Narrow canvas below 280px stays standard node map
        assertFalse(BookFlowCardLayout.layout(threeNodes, 0, 0, 260, 180, "auto").active());
        // Explicit "nodes" disables flow cards
        assertFalse(BookFlowCardLayout.layout(threeNodes, 0, 0, 420, 180, "nodes").active());
    }

    @Test
    void twoRowFourNodeDiamondActivatesFlowCardsCleanly() {
        List<BookFlowCardLayout.FlowNode> diamond = List.of(
                new BookFlowCardLayout.FlowNode("root", 0, 0, List.of()),
                new BookFlowCardLayout.FlowNode("top", 2, -1, List.of("root")),
                new BookFlowCardLayout.FlowNode("bot", 2, 1, List.of("root")),
                new BookFlowCardLayout.FlowNode("end", 4, 0, List.of("top", "bot"))
        );
        // 3 unique Y rows (-1, 0, 1) exceeds MAX_AUTO_ROWS (2) -> stays node map!
        assertFalse(BookFlowCardLayout.layout(diamond, 0, 0, 420, 180, "auto").active());

        List<BookFlowCardLayout.FlowNode> twoRowFour = List.of(
                new BookFlowCardLayout.FlowNode("a", 0, 0, List.of()),
                new BookFlowCardLayout.FlowNode("b", 2, 0, List.of("a")),
                new BookFlowCardLayout.FlowNode("c", 0, 2, List.of("a")),
                new BookFlowCardLayout.FlowNode("d", 2, 2, List.of("b", "c"))
        );
        BookFlowCardLayout.FlowPlan plan = BookFlowCardLayout.layout(twoRowFour, 0, 0, 420, 180, "auto");
        assertTrue(plan.active());
        assertEquals(2, plan.cols());
        assertEquals(2, plan.rows());
        assertEquals(4, plan.cards().size());
        assertEquals(4, plan.edges().size());
    }

    @Test
    void bookShellParsesTreeCardMode() {
        BookShell cards = BookShell.fromJson(JsonParser.parseString(
                "{\"tree\":{\"card_mode\":\"cards\"}}").getAsJsonObject());
        assertEquals("cards", cards.treeCardMode());

        BookShell nodes = BookShell.fromJson(JsonParser.parseString(
                "{\"tree\":{\"card_mode\":\"nodes\"}}").getAsJsonObject());
        assertEquals("nodes", nodes.treeCardMode());

        assertEquals("auto", BookShell.EMPTY.treeCardMode());
    }
}
