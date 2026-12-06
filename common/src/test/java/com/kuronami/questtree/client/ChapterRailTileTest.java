package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The pinned chapter tiles at the top of the open rail: how they wrap and which one a point hits. */
class ChapterRailTileTest {

    /** A rail wide enough for five tiles (5 * 24 + 4 * 4 = 136). */
    private static final int WIDE = 160;

    @Test
    void noTilesTakeNoRoom() {
        assertEquals(0, PinnedTiles.rows(WIDE, 0));
        assertEquals(0, PinnedTiles.height(WIDE, 0));
        assertEquals(-1, PinnedTiles.indexAt(0, 0, 0, 0, WIDE, 0));
    }

    @Test
    void oneTileIsOneLine() {
        assertEquals(1, PinnedTiles.rows(WIDE, 1));
        assertEquals(PinnedTiles.TILE, PinnedTiles.height(WIDE, 1));
        assertEquals(0, PinnedTiles.x(0, WIDE));
        assertEquals(0, PinnedTiles.y(0, WIDE));
    }

    @Test
    void fourTilesStayOnOneLine() {
        assertEquals(PinnedTiles.MAX_COLUMNS, PinnedTiles.columns(WIDE));
        assertEquals(1, PinnedTiles.rows(WIDE, 4));
        assertEquals(PinnedTiles.TILE, PinnedTiles.height(WIDE, 4));
        // the fourth tile sits three steps to the right, still on the first line
        assertEquals(3 * (PinnedTiles.TILE + PinnedTiles.GAP), PinnedTiles.x(3, WIDE));
        assertEquals(0, PinnedTiles.y(3, WIDE));
    }

    @Test
    void sixTilesWrapToASecondLine() {
        assertEquals(2, PinnedTiles.rows(WIDE, 6));
        assertEquals(2 * PinnedTiles.TILE + PinnedTiles.GAP, PinnedTiles.height(WIDE, 6));
        // the sixth tile is the first of the second line: it starts over at the left edge
        assertEquals(0, PinnedTiles.x(5, WIDE));
        assertEquals(PinnedTiles.TILE + PinnedTiles.GAP, PinnedTiles.y(5, WIDE));
    }

    @Test
    void aPointOnATileHitsIt() {
        int x0 = 8;
        int y0 = 12;
        int first = PinnedTiles.indexAt(x0 + 2, y0 + 2, x0, y0, WIDE, 6);
        assertEquals(0, first);
        int last = PinnedTiles.indexAt(x0, y0 + PinnedTiles.TILE + PinnedTiles.GAP + 1, x0, y0, WIDE, 6);
        assertEquals(5, last);
    }

    @Test
    void theGapAndTheEmptyTailHitNothing() {
        int x0 = 8;
        int y0 = 12;
        // the four pixels between the first and the second tile
        assertEquals(-1, PinnedTiles.indexAt(x0 + PinnedTiles.TILE + 1, y0 + 2, x0, y0, WIDE, 6));
        // right of the last tile on the second line (only one tile there)
        assertEquals(-1, PinnedTiles.indexAt(x0 + PinnedTiles.TILE + PinnedTiles.GAP + 2,
                y0 + PinnedTiles.TILE + PinnedTiles.GAP + 2, x0, y0, WIDE, 6));
        // left of or above the strip
        assertEquals(-1, PinnedTiles.indexAt(x0 - 1, y0 + 2, x0, y0, WIDE, 6));
        assertEquals(-1, PinnedTiles.indexAt(x0 + 2, y0 - 1, x0, y0, WIDE, 6));
    }

    @Test
    void aNarrowRailStillPlacesOneTilePerLine() {
        assertEquals(1, PinnedTiles.columns(20));
        assertEquals(3, PinnedTiles.rows(20, 3));
        assertEquals(3 * PinnedTiles.TILE + 2 * PinnedTiles.GAP, PinnedTiles.height(20, 3));
    }
}
