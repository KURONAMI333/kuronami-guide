package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreeLayoutTest {

    /** Screen sizes the tree is played at: full HD at two GUI scales, and two windowed sizes. */
    private static final int[][] SIZES = {{960, 540}, {854, 480}, {427, 240}, {320, 240}};

    @Test
    void shortCardFitsOnScreenAndStaysClearOfTheRail() {
        for (int[] size : SIZES) {
            int screenW = size[0];
            int screenH = size[1];
            TreeLayout.Card card = TreeLayout.quickCard(screenW, screenH, TreeLayout.railClosedWidth(), 40, 30, 20, 1f);
            assertEquals(40 + 30 + 20, card.bounds().h(), "short content keeps its natural height at " + screenW);
            assertTrue(card.bounds().x() >= TreeLayout.railClosedWidth() + 8,
                    "card clears the closed rail at " + screenW);
            assertTrue(card.bounds().right() <= screenW - 8, "card right edge on screen at " + screenW);
            assertTrue(card.bounds().y() >= 0 && card.bounds().bottom() <= screenH,
                    "card inside the screen height at " + screenH);
            assertFalse(card.scrollable(), "short content does not scroll at " + screenW);
            assertTrue(card.contentBottom() >= card.contentTop(), "body run is not inverted at " + screenW);
        }
    }

    @Test
    void longContentScrollsInsideAHeightClampedCard() {
        for (int[] size : SIZES) {
            int screenW = size[0];
            int screenH = size[1];
            TreeLayout.Card card = TreeLayout.quickCard(screenW, screenH, TreeLayout.railClosedWidth(), 40, 1000, 20, 1f);
            assertTrue(card.scrollable(), "long content scrolls at " + screenH);
            int cardTop = screenH >= 320 ? 38 : 30;
            assertEquals(Math.max(60, screenH - cardTop - 40), card.bounds().h(),
                    "card height clamped at " + screenH);
            assertTrue(card.bounds().bottom() <= screenH - 40, "card bottom clears the stationary bottom-right zoom bar at " + screenH);
            assertTrue(card.contentBottom() >= card.contentTop(), "body run not inverted when clamped at " + screenH);
            assertEquals(card.bounds().bottom() - 20, card.footerTop(), "footer pinned to the card bottom");
        }
    }

    @Test
    void tallScreensStartBelowTheToastStrip() {
        for (int[] size : SIZES) {
            TreeLayout.Card card = TreeLayout.quickCard(size[0], size[1], TreeLayout.railClosedWidth(), 40, 30, 0, 1f);
            if (size[1] >= 320) {
                assertTrue(card.bounds().y() >= 38, "card top clears the toast strip at height " + size[1]);
            } else {
                assertEquals(30, card.bounds().y(), "short screen gives the room to the card at height " + size[1]);
            }
        }
    }

    @Test
    void narrowScreenCardClearsTheChapterHeaderBand() {
        // the header band runs y=8, h=18 (bottom 26); at 427x240 the card top at 30 keeps clear of its
        // pin, search and claim buttons instead of starting at 8 under them
        TreeLayout.Card card = TreeLayout.quickCard(427, 240, TreeLayout.railClosedWidth(), 40, 30, 20, 1f);
        assertTrue(card.bounds().y() >= 30, "427x240 card top clears the 26px header band");
        assertEquals(30, card.bounds().y(), "427x240 is a short screen, so the card takes the short-screen top");
    }

    @Test
    void openRailNeverExceedsHalfTheScreen() {
        for (int[] size : SIZES) {
            int open = TreeLayout.railOpenWidth(size[0], 500, 28, 12);
            assertTrue(open <= size[0] / 2, "open rail within half the screen at width " + size[0]);
            assertTrue(open >= 120, "open rail keeps its minimum at width " + size[0]);
        }
        assertEquals(120, TreeLayout.railOpenWidth(960, 10, 28, 12), "a short name keeps the minimum width");
        assertEquals(220, TreeLayout.railOpenWidth(960, 500, 28, 12), "a wide screen caps the rail at 220");
    }

    @Test
    void slideRunsFromOffScreenToTheRestingEdge() {
        TreeLayout.Card hidden = TreeLayout.quickCard(960, 540, 24, 40, 30, 20, 0f);
        assertEquals(960, hidden.bounds().x(), "at rest-invisible the card sits past the right edge");
        TreeLayout.Card shown = TreeLayout.quickCard(960, 540, 24, 40, 30, 20, 1f);
        assertTrue(shown.bounds().x() < hidden.bounds().x(), "the card slides in");
        assertEquals(shown.bounds().x(), TreeLayout.quickCard(960, 540, 24, 40, 30, 20, 2f).bounds().x(),
                "an overshot slide stays at the resting edge");
    }

    @Test
    void cardInvariantsHold() {
        TreeLayout.Card card = TreeLayout.quickCard(854, 480, 24, 52, 300, 33, 1f);
        assertEquals(12, card.padX());
        assertEquals(card.bounds().x() + 12, card.contentX());
        assertEquals(Math.max(80, card.bounds().w() - 24), card.contentW());
        assertEquals(card.bounds().y() + 52, card.contentTop());
        assertEquals(card.bounds().bottom() - 33, card.footerTop());
        assertTrue(card.bounds().contains(card.bounds().x(), card.bounds().y()));
        assertFalse(card.bounds().contains(card.bounds().right(), card.bounds().y()));
        assertEquals(24, TreeLayout.railClosedWidth());
    }
}
