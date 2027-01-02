package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-Java unit tests for v4.0.0 Pillar 6B {@link TreeSmartFocus} (smart focus, rail docking, next chip). */
class TreeSmartFocusTest {

    @Test
    void computeFocusPrioritizesClaimThenOpenThenRootAndClampsZoom() {
        List<TreeSmartFocus.FocusNode> withClaim = List.of(
                new TreeSmartFocus.FocusNode("root", 0, 0, 1, TreeSmartFocus.TIER_ROOT),
                new TreeSmartFocus.FocusNode("open", 4, 0, 1, TreeSmartFocus.TIER_OPEN),
                new TreeSmartFocus.FocusNode("claim", 8, 2, 1, TreeSmartFocus.TIER_CLAIM)
        );
        TreeSmartFocus.FocusResult r1 = TreeSmartFocus.computeFocus(withClaim, 140, 30, 460, 260, 24, 20);
        assertNotNull(r1);
        assertEquals(TreeSmartFocus.TIER_CLAIM, r1.tier());
        assertTrue(r1.zoom() >= TreeSmartFocus.FOCUS_MIN_ZOOM && r1.zoom() <= TreeSmartFocus.FOCUS_MAX_ZOOM);

        List<TreeSmartFocus.FocusNode> openPair = List.of(
                new TreeSmartFocus.FocusNode("root", 0, 0, 1, TreeSmartFocus.TIER_ROOT),
                new TreeSmartFocus.FocusNode("openA", 2, -1, 1, TreeSmartFocus.TIER_OPEN),
                new TreeSmartFocus.FocusNode("openB", 6, 1, 1, TreeSmartFocus.TIER_OPEN)
        );
        TreeSmartFocus.FocusResult r2 = TreeSmartFocus.computeFocus(openPair, 140, 30, 460, 260, 24, 20);
        assertNotNull(r2);
        assertEquals(TreeSmartFocus.TIER_OPEN, r2.tier());
        assertEquals(2, r2.matchedCount());
        assertTrue(r2.zoom() >= TreeSmartFocus.FOCUS_MIN_ZOOM && r2.zoom() <= TreeSmartFocus.FOCUS_MAX_ZOOM);

        // Near-view detection allows 2nd press to toggle back to full fit
        assertTrue(TreeSmartFocus.isNearView(r2.toView(), new float[]{r2.panX() + 5f, r2.panY() - 4f, r2.zoom()}));
        assertFalse(TreeSmartFocus.isNearView(r2.toView(), new float[]{r2.panX() + 80f, r2.panY(), r2.zoom()}));
    }

    @Test
    void exclusiveDockingRulesAutoPinAbove640AndYieldBelow720WhenQuickCardOpens() {
        // Default (unset preference): auto-dock >= 640px, hover-only < 640px
        assertTrue(TreeSmartFocus.shouldDefaultDockRail(640, false, false));
        assertTrue(TreeSmartFocus.shouldDefaultDockRail(960, false, false));
        assertFalse(TreeSmartFocus.shouldDefaultDockRail(569, false, false));
        assertFalse(TreeSmartFocus.shouldDefaultDockRail(427, false, false));

        // Explicit user preference always wins
        assertFalse(TreeSmartFocus.shouldDefaultDockRail(960, true, false));
        assertTrue(TreeSmartFocus.shouldDefaultDockRail(569, true, true));

        // QuickCard yields docked rail below 720px, keeps it >= 720px
        assertTrue(TreeSmartFocus.shouldYieldRailForQuickCard(569, true));
        assertTrue(TreeSmartFocus.shouldYieldRailForQuickCard(640, true));
        assertFalse(TreeSmartFocus.shouldYieldRailForQuickCard(640, false));
        assertFalse(TreeSmartFocus.shouldYieldRailForQuickCard(720, true));

        // Reserved left edge shifts cleanly when docked vs yielded
        int docked = TreeSmartFocus.reservedLeftEdge(640, true, false, 140, 24);
        int yielded = TreeSmartFocus.reservedLeftEdge(640, true, true, 140, 24);
        assertEquals(148, docked);
        assertEquals(32, yielded);
    }

    @Test
    void pickNextActionNodeSelectsClaimBeforeOpenAndNullWhenAllDone() {
        List<TreeSmartFocus.FocusNode> mixed = List.of(
                new TreeSmartFocus.FocusNode("done", 0, 0, 1, TreeSmartFocus.TIER_OTHER),
                new TreeSmartFocus.FocusNode("open", 2, 0, 1, TreeSmartFocus.TIER_OPEN),
                new TreeSmartFocus.FocusNode("claim", 4, 0, 1, TreeSmartFocus.TIER_CLAIM)
        );
        TreeSmartFocus.FocusNode best = TreeSmartFocus.pickNextActionNode(mixed);
        assertNotNull(best);
        assertEquals("claim", best.key());

        List<TreeSmartFocus.FocusNode> doneOnly = List.of(
                new TreeSmartFocus.FocusNode("done", 0, 0, 1, TreeSmartFocus.TIER_OTHER),
                new TreeSmartFocus.FocusNode("root", 2, 0, 1, TreeSmartFocus.TIER_ROOT)
        );
        assertNull(TreeSmartFocus.pickNextActionNode(doneOnly));
    }
}
