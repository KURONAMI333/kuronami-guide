package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java layout engine for the multi-book library hub ({@link BookLibraryScreen}): computes responsive 2–3 column
 * handbook grids, full-width {@code featured} hero banner cards, optional {@code category} section dividers, header
 * chrome buttons (back + cross-book search), and scrollable viewport bounds without needing a Minecraft client.
 */
final class BookLibraryLayout {

    static final int GAP = 8;
    static final int MIN_CARD_W = 168;
    static final int MAX_CARD_W = 196;
    static final int FEATURED_H = 74;
    static final int FEATURED_COMPACT_H = 60;
    static final int HANDBOOK_SUMMARY_H = 68;
    static final int HANDBOOK_COMPACT_H = 56;
    static final int CATEGORY_H = 18;
    static final int HEADER_BTN = 18;
    static final int SEARCH_BAR_H = 18;
    static final int SEARCH_BAR_MAX_W = 220;

    private BookLibraryLayout() {
    }

    /** Minimal pure description of one book offered in the library. */
    record BookSpec(String bookId, boolean featured, @Nullable String category,
                    boolean hasSummary, boolean hasSoftNext) {
    }

    /** One placed card in content coordinates (add {@code contentOriginY - scroll} for screen Y). */
    record PlacedCard(String bookId, boolean featured, GuidePageLayout.Rect rect) {
    }

    /** One category section heading placed above a group of handbook cards (in content coordinates). */
    record PlacedCategory(String label, GuidePageLayout.Rect rect) {
    }

    /** Full computed layout of one library screen frame. */
    record Plan(int screenW, int screenH, int viewTop, int viewBottom, int gridX, int gridW,
                int columns, int cardW, int contentH, int contentOriginY,
                @Nullable GuidePageLayout.Rect backButton, GuidePageLayout.Rect searchButton,
                List<PlacedCard> cards, List<PlacedCategory> categories) {
        int viewHeight() {
            return Math.max(1, viewBottom - viewTop);
        }

        int maxScroll() {
            return Math.max(0, contentH - viewHeight());
        }
    }

    /** Computes the library hub layout for the given screen dimensions and book specs. */
    static Plan layout(int screenW, int screenH, boolean hasParent, boolean hasSubtitle, List<BookSpec> books) {
        int sw = Math.max(200, screenW);
        int sh = Math.max(160, screenH);
        int searchBarY = hasSubtitle ? 36 : 26;
        int viewTop = searchBarY + SEARCH_BAR_H + 8;
        int viewBottom = Math.max(viewTop + 48, sh - 12);

        List<BookSpec> safeBooks = books == null ? List.of() : books;
        List<BookSpec> featured = new ArrayList<>();
        List<BookSpec> handbooks = new ArrayList<>();
        boolean anyHandbookSummary = false;
        boolean anyCategory = false;
        for (BookSpec b : safeBooks) {
            if (b == null) {
                continue;
            }
            if (b.featured()) {
                featured.add(b);
            } else {
                handbooks.add(b);
                if (b.hasSummary()) {
                    anyHandbookSummary = true;
                }
                if (b.category() != null && !b.category().isBlank()) {
                    anyCategory = true;
                }
            }
        }

        int availW = Math.max(150, sw - 24);
        int cols;
        if (availW >= 3 * MIN_CARD_W + 2 * GAP) {
            cols = 3;
        } else if (availW >= 2 * MIN_CARD_W + GAP) {
            cols = 2;
        } else {
            cols = 1;
        }
        if (featured.isEmpty() && !handbooks.isEmpty() && handbooks.size() < cols) {
            cols = handbooks.size();
        }
        int cardW = Math.max(140, Math.min(MAX_CARD_W, (availW - (cols - 1) * GAP) / cols));
        int gridW = cols * cardW + (cols - 1) * GAP;
        int gridX = (sw - gridW) / 2;
        GuidePageLayout.Rect backBtn = hasParent
                ? new GuidePageLayout.Rect(Math.max(10, gridX), 10, HEADER_BTN, HEADER_BTN) : null;
        // Independent full-text search trigger row aligned to gridX below title/subtitle (zero center-title collision even at 427x240)
        int searchBarW = Math.min(gridW, SEARCH_BAR_MAX_W);
        GuidePageLayout.Rect searchBtn = new GuidePageLayout.Rect(gridX, searchBarY, searchBarW, SEARCH_BAR_H);

        List<PlacedCard> placedCards = new ArrayList<>(safeBooks.size());
        List<PlacedCategory> placedCategories = new ArrayList<>();
        int y = 0;

        // 1. Featured hero banner cards (full grid width)
        for (int i = 0; i < featured.size(); i++) {
            BookSpec b = featured.get(i);
            int h = (b.hasSummary() || b.hasSoftNext()) ? FEATURED_H : FEATURED_COMPACT_H;
            placedCards.add(new PlacedCard(b.bookId(), true, new GuidePageLayout.Rect(gridX, y, gridW, h)));
            y += h + GAP;
        }
        if (!featured.isEmpty() && !handbooks.isEmpty()) {
            y += anyCategory ? 2 : 4;
        }

        // 2. Handbook cards (optionally grouped under category section headings)
        int handbookH = anyHandbookSummary ? HANDBOOK_SUMMARY_H : HANDBOOK_COMPACT_H;
        if (anyCategory) {
            Map<String, List<BookSpec>> byCat = new LinkedHashMap<>();
            for (BookSpec b : handbooks) {
                String cat = b.category() == null ? "" : b.category().trim();
                byCat.computeIfAbsent(cat, k -> new ArrayList<>()).add(b);
            }
            boolean firstGroup = true;
            for (Map.Entry<String, List<BookSpec>> entry : byCat.entrySet()) {
                if (!firstGroup) {
                    y += 4;
                }
                firstGroup = false;
                String label = entry.getKey();
                if (!label.isEmpty()) {
                    placedCategories.add(new PlacedCategory(label,
                            new GuidePageLayout.Rect(gridX, y, gridW, CATEGORY_H)));
                    y += CATEGORY_H + 2;
                }
                y = placeGrid(entry.getValue(), cols, gridX, cardW, handbookH, y, placedCards);
            }
        } else if (!handbooks.isEmpty()) {
            y = placeGrid(handbooks, cols, gridX, cardW, handbookH, y, placedCards);
        }

        int contentH = Math.max(0, y > 0 ? y - GAP : 0);
        int viewH = Math.max(1, viewBottom - viewTop);
        int originY = contentH < viewH ? viewTop + Math.min(20, (viewH - contentH) / 3) : viewTop;
        return new Plan(sw, sh, viewTop, viewBottom, gridX, gridW, cols, cardW, contentH, originY,
                backBtn, searchBtn, List.copyOf(placedCards), List.copyOf(placedCategories));
    }

    private static int placeGrid(List<BookSpec> items, int cols, int gridX, int cardW, int cardH,
                                 int startY, List<PlacedCard> out) {
        int y = startY;
        int col = 0;
        for (BookSpec b : items) {
            int cx = gridX + col * (cardW + GAP);
            out.add(new PlacedCard(b.bookId(), false, new GuidePageLayout.Rect(cx, y, cardW, cardH)));
            col++;
            if (col >= cols) {
                col = 0;
                y += cardH + GAP;
            }
        }
        if (col > 0) {
            y += cardH + GAP;
        }
        return y;
    }
}
