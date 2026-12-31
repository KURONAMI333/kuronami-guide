package com.kuronami.guide.client;

/**
 * Where the inventory guide book button goes: centred on the player preview (x 26..75 in the 176-wide panel) and at
 * the very top of the screen. Not right above the panel: other mods put tabs there (2026-10-22, the player). Kept as plain arithmetic so the position can be tested without a screen.
 */
final class InventoryButtonLayout {

    static final int WIDTH = 20;
    static final int HEIGHT = 18;
    /** The player preview's centre (26..75) minus half the button width. */
    private static final int PREVIEW_CENTRE = 40;
    /** Two GUI pixels from the top of the screen. */
    private static final int TOP = 2;
    /** Room kept free between the button and the panel for other mods' tabs. */
    private static final int TABS = 28;

    private InventoryButtonLayout() {
    }

    static int x(int leftPos) {
        return leftPos + PREVIEW_CENTRE;
    }

    static int y(int topPos) {
        return TOP;
    }

    /** False on a screen too short to keep the tab room free; the button hides rather than sit on other mods' tabs. */
    static boolean fits(int topPos) {
        return TOP + HEIGHT + TABS <= topPos;
    }

    // Creative inventory: the preview-centred spot is taken by the item list, so the button goes at the
    // panel's top-left corner when the tab room is free, else just left of the panel.

    static int creativeX(int leftPos, int topPos) {
        // NeoForge's creative arrows occupy leftPos..leftPos+20 at the top; with less room the button
        // steps right of them, and with almost none it hides (creativeFits) instead of covering a tab
        return topPos >= 70 ? leftPos + 4 : leftPos + 24;
    }

    static int creativeY(int leftPos, int topPos) {
        return TOP;
    }

    /** False below 48px of top room: the button would sit on the panel's tabs, so it hides. */
    static boolean creativeFits(int leftPos, int topPos) {
        return topPos >= 48;
    }

    // Inventory shelf: a compact grid at the left edge, below FTB Library's sidebar when it is installed.
    static final int SHELF_SIZE = 20;
    static final int SHELF_GAP = 2;
    static final int SHELF_MARGIN = 4;
    static final int SHELF_COLS = 4;

    static int shelfX(int index) {
        return SHELF_MARGIN + (index % SHELF_COLS) * (SHELF_SIZE + SHELF_GAP);
    }

    /** Pure shelf button count rule (KG-M6): 1 when {@code settings.library.inventory_button == "library"} with 2+ books. */
    static int shelfButtonCount(int shelfBookCount, boolean libraryInventoryButton, boolean hasUnboundChapters) {
        if (shelfBookCount > 0) {
            return (libraryInventoryButton && shelfBookCount >= 2) ? 1 : shelfBookCount;
        }
        return hasUnboundChapters ? 1 : 0;
    }

    static int shelfY(int index, boolean ftbSidebarLoaded) {
        int top = ftbSidebarLoaded ? 26 : SHELF_MARGIN;
        return top + (index / SHELF_COLS) * (SHELF_SIZE + SHELF_GAP);
    }

    static final int RECIPE_BOOK_WIDTH = 151;
    private static final int SURVIVAL_PANEL_WIDTH = 176;

    /**
     * Leftmost x occupied by the inventory UI (panel, or recipe book when open and shifting the survival panel right).
     */
    static int availableLeft(int screenWidth, int leftPos, boolean survivalInventory) {
        if (survivalInventory && leftPos > (screenWidth - SURVIVAL_PANEL_WIDTH) / 2 + 20) {
            return Math.max(0, leftPos - RECIPE_BOOK_WIDTH);
        }
        return leftPos;
    }

    /** False when the shelf would overlap the panel's left edge, such as while the recipe book is open. */
    static boolean shelfFits(int x, int leftPos) {
        return x + SHELF_SIZE <= leftPos - 2;
    }

    /**
     * Screen-edge bounding box {@code [x, y, width, height]} occupied by the visible shelf buttons for JEI/EMI
     * exclusion areas, or {@code null} when no button fits. Anchored at {@code x = 0} (matching FTB Library's
     * sidebar convention) so JEI keeps the full bookmark column width available below or beside the shelf.
     */
    static int[] shelfExclusionBounds(int buttonCount, int screenWidth, int leftPos,
                                      boolean survivalInventory, boolean ftbSidebarLoaded) {
        if (buttonCount <= 0) {
            return null;
        }
        int availLeft = availableLeft(screenWidth, leftPos, survivalInventory);
        int maxRight = -1;
        int maxBottom = -1;
        int minY = Integer.MAX_VALUE;
        for (int i = 0; i < buttonCount; i++) {
            int bx = shelfX(i);
            if (!shelfFits(bx, availLeft)) {
                continue;
            }
            int by = shelfY(i, ftbSidebarLoaded);
            if (bx + SHELF_SIZE > maxRight) {
                maxRight = bx + SHELF_SIZE;
            }
            if (by + SHELF_SIZE > maxBottom) {
                maxBottom = by + SHELF_SIZE;
            }
            if (by < minY) {
                minY = by;
            }
        }
        if (maxRight < 0) {
            return null;
        }
        int top = ftbSidebarLoaded ? Math.max(0, minY - 2) : 0;
        int width = maxRight + 2;
        int height = (maxBottom + 2) - top;
        return new int[]{0, top, width, height};
    }
}
