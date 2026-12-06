package com.kuronami.questtree.client;

/**
 * The pinned chapters drawn as a row of icon tiles at the top of the open chapter rail (Arc/Zen's favourites strip).
 * The placement and hit test are plain arithmetic on the rail's inner width, so the drawing code and the click code
 * read the same numbers and a unit test covers 0, 1, 4 and 6 tiles without a running client.
 */
final class PinnedTiles {

    /** One tile: a 16px chapter icon with four pixels of air on every side. */
    static final int TILE = 24;
    /** Space between two tiles, on both axes. */
    static final int GAP = 4;
    /** The strip stays a readable short row: never more than five tiles across, even on a wide rail. */
    static final int MAX_COLUMNS = 5;

    private PinnedTiles() {
    }

    /** How many tiles fit on one line of an inner width; at least one, at most {@link #MAX_COLUMNS}. */
    static int columns(int width) {
        int fit = (width + GAP) / (TILE + GAP);
        return Math.max(1, Math.min(MAX_COLUMNS, fit));
    }

    /** How many lines {@code count} tiles take at this width. */
    static int rows(int width, int count) {
        if (count <= 0) {
            return 0;
        }
        int columns = columns(width);
        return (count + columns - 1) / columns;
    }

    /** The height of the tiles alone, without the divider under them. */
    static int height(int width, int count) {
        int rows = rows(width, count);
        return rows == 0 ? 0 : rows * TILE + (rows - 1) * GAP;
    }

    /** The left offset of tile {@code index} from the strip's left edge. */
    static int x(int index, int width) {
        return Math.floorMod(index, columns(width)) * (TILE + GAP);
    }

    /** The top offset of tile {@code index} from the strip's top edge. */
    static int y(int index, int width) {
        return (index / columns(width)) * (TILE + GAP);
    }

    /**
     * The tile under a point, or -1. {@code x0}/{@code y0} are the strip's top-left corner, {@code width} its inner
     * width and {@code count} the tiles laid out. The gaps between tiles are not part of any tile.
     */
    static int indexAt(int mx, int my, int x0, int y0, int width, int count) {
        if (count <= 0 || mx < x0 || my < y0) {
            return -1;
        }
        int columns = columns(width);
        int relX = mx - x0;
        int relY = my - y0;
        int column = relX / (TILE + GAP);
        int row = relY / (TILE + GAP);
        if (column >= columns) {
            return -1;
        }
        if (relX - column * (TILE + GAP) >= TILE || relY - row * (TILE + GAP) >= TILE) {
            return -1;
        }
        int index = row * columns + column;
        return index < count ? index : -1;
    }
}
