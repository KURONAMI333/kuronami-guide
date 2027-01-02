package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The book-tree index's pure half: where the spread's tree canvas sits, how a book-space rectangle converts to the
 * screen's scissor under the spread's centre scale, the camera that fits a chapter's map into the canvas, and the
 * chapter tab strip's paging. No Minecraft classes, so the rules are unit-testable and the screen and the tests read
 * the same numbers.
 * <p>
 * A node's map position is in grid units (FTB Quests coordinates), the same ones the quest map uses: one unit is
 * {@link #UNIT} design pixels and a size-1 tile is {@link #NODE} pixels across. The camera keeps the world point under
 * the canvas centre in {@code panX/panY}, so zooming can hold the point under the cursor still.
 */
final class BookTreeLayout {

    /** Design pixels per grid unit, the quest map's own scale. */
    static final double UNIT = 24;
    /** Design pixels of a size-1 node, the quest map's own tile. */
    static final double NODE = 20;
    /** A chapter is never blown up past this: keeps 4+ col branching trees crisp and legible without giant tiles. */
    static final double MAX_FIT_ZOOM = 1.65;
    /** A wide chapter is never shrunk past this, so its tiles stay recognisable. */
    static final double MIN_FIT_ZOOM = 0.35;
    /** How much of a panned tree must stay on the canvas, in canvas pixels. */
    static final double KEEP_VISIBLE = 24;
    /** A diamond in the same box has half a square's area and is drawn 1.25x larger (Tiles.drawnSize). */
    private static final double DIAMOND_GROW = 1.25;

    private BookTreeLayout() {
    }

    /** One drawable node: its key, its grid position, its FTB size and its shape. */
    record NodeBox(String key, double gx, double gy, double size, String shape) {
        double worldX() {
            return gx * UNIT;
        }

        double worldY() {
            return gy * UNIT;
        }

        /** The half-extent the tile actually covers on the map, diamond included. */
        double radius() {
            double r = Math.max(0.1, size) * NODE / 2;
            return "diamond".equals(Tiles.shapeOf(shape)) ? r * DIAMOND_GROW : r;
        }
    }

    /** The map view: the world point at the canvas centre and how many pixels one world unit takes. */
    record Camera(double panX, double panY, double zoom) {
    }

    /** The bounding box of the nodes in world units: {minX, minY, maxX, maxY}. */
    private static double[] bounds(List<NodeBox> nodes) {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (NodeBox n : nodes) {
            double r = n.radius();
            minX = Math.min(minX, n.worldX() - r);
            minY = Math.min(minY, n.worldY() - r);
            maxX = Math.max(maxX, n.worldX() + r);
            maxY = Math.max(maxY, n.worldY() + r);
        }
        return new double[] {minX, minY, maxX, maxY};
    }

    /**
     * One canvas over the whole spread: from the left page's outer edge to the right page's outer edge, starting
     * under the header bar and ending at the pages' foot. The spine between the pages is part of the canvas, so a
     * tree crosses it in one piece.
     */
    static GuidePageLayout.Rect spreadCanvas(GuidePageLayout.Rect left, GuidePageLayout.Rect right, int topBarH) {
        return spreadCanvas(left, right, topBarH, 0);
    }

    /**
     * Same spread canvas with an optional reserved strip along the foot ({@code bottomBarH}, e.g. for the soft-guide
     * next bar), so auto-fit and the view-reset chip stay cleanly above it.
     */
    static GuidePageLayout.Rect spreadCanvas(GuidePageLayout.Rect left, GuidePageLayout.Rect right, int topBarH,
                                             int bottomBarH) {
        int x = Math.min(left.x(), right.x());
        int rightEdge = Math.max(left.right(), right.right());
        int top = Math.max(left.y(), right.y()) + Math.max(0, topBarH);
        int bottom = Math.min(left.bottom(), right.bottom()) - Math.max(0, bottomBarH);
        return new GuidePageLayout.Rect(x, top, Math.max(1, rightEdge - x), Math.max(1, bottom - top));
    }

    /**
     * A book-space rectangle as the screen scissor that clips exactly what the spread draws: the screen scales the
     * whole book around its centre by {@code spreadScale}, so the corners are mapped the same way (floor for the low
     * edge, ceil for the high one, so the clip never cuts a pixel of the content).
     */
    static int[] toScreenScissor(GuidePageLayout.Rect bookRect, int screenW, int screenH, float spreadScale) {
        if (spreadScale == 1f) {
            return new int[] {bookRect.x(), bookRect.y(), bookRect.right(), bookRect.bottom()};
        }
        float cx = screenW / 2f;
        float cy = screenH / 2f;
        int x1 = (int) Math.floor(cx + (bookRect.x() - cx) * spreadScale);
        int y1 = (int) Math.floor(cy + (bookRect.y() - cy) * spreadScale);
        int x2 = (int) Math.ceil(cx + (bookRect.right() - cx) * spreadScale);
        int y2 = (int) Math.ceil(cy + (bookRect.bottom() - cy) * spreadScale);
        return new int[] {x1, y1, x2, y2};
    }

    static double screenX(Camera cam, int canvasW, double worldX) {
        return canvasW / 2.0 + (worldX - cam.panX()) * cam.zoom();
    }

    static double screenY(Camera cam, int canvasH, double worldY) {
        return canvasH / 2.0 + (worldY - cam.panY()) * cam.zoom();
    }

    static double worldAtX(Camera cam, int canvasW, double localX) {
        return cam.panX() + (localX - canvasW / 2.0) / cam.zoom();
    }

    static double worldAtY(Camera cam, int canvasH, double localY) {
        return cam.panY() + (localY - canvasH / 2.0) / cam.zoom();
    }

    /**
     * The camera that shows every node: the nodes' bounding box (tile extents included) centred on the canvas, scaled
     * to fit inside {@code padding}, between {@link #MIN_FIT_ZOOM} and {@link #MAX_FIT_ZOOM}. An empty chapter keeps
     * the identity camera.
     */
    static Camera fit(List<NodeBox> nodes, int canvasW, int canvasH, int padding) {
        if (nodes == null || nodes.isEmpty()) {
            return new Camera(0, 0, 1.0);
        }
        double[] b = bounds(nodes);
        double spanX = Math.max(1, b[2] - b[0]);
        double spanY = Math.max(1, b[3] - b[1]);
        double availW = Math.max(1, canvasW - 2.0 * Math.max(0, padding));
        double availH = Math.max(1, canvasH - 2.0 * Math.max(0, padding));
        double zoom = Math.min(availW / spanX, availH / spanY);
        zoom = clamp(zoom, MIN_FIT_ZOOM, MAX_FIT_ZOOM);
        return new Camera((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, zoom);
    }

    /**
     * Zooms by {@code factor} around the canvas point under the cursor: the world point under it stays under it. The
     * zoom is clamped to {@code minZoom..maxZoom} first, so a wheel at the limit neither moves nor scales the map.
     */
    static Camera zoomAt(Camera cam, int canvasW, int canvasH, double cursorLocalX, double cursorLocalY,
                         double factor, double minZoom, double maxZoom) {
        double z = clamp(cam.zoom() * factor, Math.min(minZoom, maxZoom), Math.max(minZoom, maxZoom));
        if (z == cam.zoom()) {
            return cam;
        }
        double wx = worldAtX(cam, canvasW, cursorLocalX);
        double wy = worldAtY(cam, canvasH, cursorLocalY);
        return new Camera(wx - (cursorLocalX - canvasW / 2.0) / z, wy - (cursorLocalY - canvasH / 2.0) / z, z);
    }

    /**
     * Keeps the tree from being panned entirely off the canvas: at least {@link #KEEP_VISIBLE} pixels of its bounding
     * box stay inside on each axis. A tree that already fits may still be moved, but never out of sight.
     */
    static Camera clampPan(Camera cam, List<NodeBox> nodes, int canvasW, int canvasH) {
        if (nodes == null || nodes.isEmpty()) {
            return cam;
        }
        double[] b = bounds(nodes);
        double z = Math.max(1e-6, cam.zoom());
        double halfW = Math.max(0, canvasW / 2.0 - Math.min(KEEP_VISIBLE, canvasW / 2.0));
        double halfH = Math.max(0, canvasH / 2.0 - Math.min(KEEP_VISIBLE, canvasH / 2.0));
        double loX = b[0] - halfW / z;
        double hiX = b[2] + halfW / z;
        double loY = b[1] - halfH / z;
        double hiY = b[3] + halfH / z;
        return new Camera(clamp(cam.panX(), loX, hiX), clamp(cam.panY(), loY, hiY), cam.zoom());
    }

    /**
     * The node under the pointer, or null. The pointer is in the canvas's parent space (book pixels); the canvas
     * starts at {@code canvasX/canvasY}. A hit needs the pointer inside the canvas and inside the node's drawn
     * radius; overlapping nodes give the one whose centre is nearest.
     */
    static String hitTest(List<NodeBox> nodes, Camera cam, int canvasX, int canvasY, int canvasW, int canvasH,
                          double mouseX, double mouseY) {
        double lx = mouseX - canvasX;
        double ly = mouseY - canvasY;
        if (lx < 0 || ly < 0 || lx >= canvasW || ly >= canvasH) {
            return null;
        }
        String best = null;
        double bestDist = Double.MAX_VALUE;
        for (NodeBox n : nodes) {
            double dx = lx - screenX(cam, canvasW, n.worldX());
            double dy = ly - screenY(cam, canvasH, n.worldY());
            double reach = n.radius() * cam.zoom() + 2.5;
            double dist = dx * dx + dy * dy;
            if (dist <= reach * reach && dist < bestDist) {
                bestDist = dist;
                best = n.key();
            }
        }
        return best;
    }

    /** One chapter tab: the chapter's position in the book and the box it is drawn in. */
    record Tab(int index, int x, int y, int w, int h) {
    }

    /** One ribbon bookmark on the book's left edge: the chapter's position and the box it is drawn in. */
    record Ribbon(int index, int x, int y, int w, int h) {
    }

    /**
     * A page of the left chapter ribbons: the ribbons drawn, the paging arrows (null when every chapter fits), the
     * page in force, how many ribbons one page holds, and optional section divider Y positions between groups.
     */
    record RibbonBar(List<Ribbon> ribbons, GuidePageLayout.Rect upArrow, GuidePageLayout.Rect downArrow,
                     int page, int pages, int perPage, List<Integer> dividerYs) {
        RibbonBar(List<Ribbon> ribbons, GuidePageLayout.Rect upArrow, GuidePageLayout.Rect downArrow,
                  int page, int pages, int perPage) {
            this(ribbons, upArrow, downArrow, page, pages, perPage, List.of());
        }

        boolean paged() {
            return upArrow != null;
        }
    }

    /** Ribbon bookmark sizes on the book's left edge: height, gap, resting width, selected width, arrow height. */
    static final int RIBBON_H = 18;
    static final int RIBBON_GAP = 3;
    static final int RIBBON_SECTION_EXTRA = 5;
    static final int RIBBON_W = 22;
    static final int RIBBON_SELECTED_W = 26;
    static final int RIBBON_ARROW_H = 12;
    /** How far a ribbon's right end reaches into the book, past its left edge. */
    static final int RIBBON_OVERLAP = 2;

    /**
     * Lays out the chapter ribbons on the book's left edge: every chapter centred when they fit, else as many as the
     * space between two {@link #RIBBON_ARROW_H}-tall paging arrows holds, the page's group centred, with the page
     * clamped to the pages that exist. A selected ribbon is {@link #RIBBON_SELECTED_W} wide (four pixels longer, so it
     * stands out to the left) and every ribbon reaches {@link #RIBBON_OVERLAP} pixels into the book.
     */
    static RibbonBar leftChapterRibbons(int bookX, int bookY, int bookH, int chapterCount, int page,
                                       int selectedIndex) {
        return leftChapterRibbons(bookX, bookY, bookH, chapterCount, page, selectedIndex, null);
    }

    /**
     * Same as {@link #leftChapterRibbons(int, int, int, int, int, int)} with optional visual section breaks before
     * marked chapters ({@code dividerBefore[i] == true} inserts an extra {@value #RIBBON_SECTION_EXTRA}px breathing gap
     * and records a divider tick Y coordinate between the preceding ribbon and ribbon {@code i}).
     */
    static RibbonBar leftChapterRibbons(int bookX, int bookY, int bookH, int chapterCount, int page,
                                       int selectedIndex, @Nullable boolean[] dividerBefore) {
        if (chapterCount <= 0 || bookH <= 0) {
            return new RibbonBar(List.of(), null, null, 0, 0, 0, List.of());
        }
        int top = bookY + 16;
        int bottom = bookY + bookH - 16;
        int room = Math.max(0, bottom - top);
        if (room < RIBBON_H) {
            return new RibbonBar(List.of(), null, null, 0, 0, 0, List.of());
        }
        int extraDividers = 0;
        if (dividerBefore != null) {
            for (int i = 1; i < Math.min(chapterCount, dividerBefore.length); i++) {
                if (dividerBefore[i]) {
                    extraDividers++;
                }
            }
        }
        int full = chapterCount * (RIBBON_H + RIBBON_GAP) - RIBBON_GAP + extraDividers * RIBBON_SECTION_EXTRA;
        if (full <= room) {
            List<Ribbon> ribbons = new ArrayList<>(chapterCount);
            List<Integer> dividerYs = new ArrayList<>(extraDividers);
            int y = top + (room - full) / 2;
            for (int i = 0; i < chapterCount; i++) {
                if (i > 0 && dividerBefore != null && i < dividerBefore.length && dividerBefore[i]) {
                    dividerYs.add(y + (RIBBON_SECTION_EXTRA - RIBBON_GAP) / 2);
                    y += RIBBON_SECTION_EXTRA;
                }
                int w = i == selectedIndex ? RIBBON_SELECTED_W : RIBBON_W;
                ribbons.add(new Ribbon(i, bookX - w + RIBBON_OVERLAP, y, w, RIBBON_H));
                y += RIBBON_H + RIBBON_GAP;
            }
            return new RibbonBar(List.copyOf(ribbons), null, null, 0, 1, chapterCount, List.copyOf(dividerYs));
        }
        int inner = room - 2 * (RIBBON_ARROW_H + RIBBON_GAP);
        boolean arrows = inner >= RIBBON_H;
        if (!arrows) {
            // too short for two arrows and a ribbon: page without them, the selection still follows
            inner = room;
        }
        int per = Math.max(1, (inner + RIBBON_GAP) / (RIBBON_H + RIBBON_GAP));
        int pages = (chapterCount + per - 1) / per;
        int p = Math.max(0, Math.min(page, pages - 1));
        int start = p * per;
        int shown = Math.min(per, chapterCount - start);
        int pageDividers = 0;
        if (dividerBefore != null) {
            for (int i = 1; i < shown; i++) {
                int idx = start + i;
                if (idx < dividerBefore.length && dividerBefore[idx]) {
                    pageDividers++;
                }
            }
        }
        int groupH = shown * (RIBBON_H + RIBBON_GAP) - RIBBON_GAP + pageDividers * RIBBON_SECTION_EXTRA;
        while (shown > 1 && groupH > inner) {
            shown--;
            pageDividers = 0;
            if (dividerBefore != null) {
                for (int i = 1; i < shown; i++) {
                    int idx = start + i;
                    if (idx < dividerBefore.length && dividerBefore[idx]) {
                        pageDividers++;
                    }
                }
            }
            groupH = shown * (RIBBON_H + RIBBON_GAP) - RIBBON_GAP + pageDividers * RIBBON_SECTION_EXTRA;
        }
        int y = top + (arrows ? RIBBON_ARROW_H + RIBBON_GAP : 0) + Math.max(0, (inner - groupH) / 2);
        List<Ribbon> ribbons = new ArrayList<>(shown);
        List<Integer> dividerYs = new ArrayList<>(pageDividers);
        for (int i = 0; i < shown; i++) {
            int index = start + i;
            if (i > 0 && dividerBefore != null && index < dividerBefore.length && dividerBefore[index]) {
                dividerYs.add(y + (RIBBON_SECTION_EXTRA - RIBBON_GAP) / 2);
                y += RIBBON_SECTION_EXTRA;
            }
            int w = index == selectedIndex ? RIBBON_SELECTED_W : RIBBON_W;
            ribbons.add(new Ribbon(index, bookX - w + RIBBON_OVERLAP, y, w, RIBBON_H));
            y += RIBBON_H + RIBBON_GAP;
        }
        return new RibbonBar(List.copyOf(ribbons),
                arrows ? new GuidePageLayout.Rect(bookX - RIBBON_W + RIBBON_OVERLAP, top, RIBBON_W, RIBBON_ARROW_H) : null,
                arrows ? new GuidePageLayout.Rect(bookX - RIBBON_W + RIBBON_OVERLAP, bottom - RIBBON_ARROW_H, RIBBON_W,
                        RIBBON_ARROW_H) : null,
                p, pages, per, List.copyOf(dividerYs));
    }

    /** One right-edge utility ribbon ({@code "settings"}, {@code "search"}, {@code "toggle"}) and its box. */
    record RightRibbon(String kind, int x, int y, int w, int h) {
    }

    /**
     * Lays out the right-edge utility ribbons from bottom to top near the lower fore-edge:
     * {@code settings}, then {@code search}, then {@code toggle}.
     */
    static List<RightRibbon> rightEdgeRibbons(int bookX, int bookY, int bookW, int bookH,
                                              boolean showSettings, boolean showSearch, boolean showToggle) {
        List<RightRibbon> out = new ArrayList<>(3);
        int rx = bookX + bookW - RIBBON_OVERLAP;
        int cursorBottom = bookY + bookH - 14;
        if (showSettings) {
            int y = cursorBottom - RIBBON_H;
            out.add(new RightRibbon("settings", rx, y, RIBBON_W, RIBBON_H));
            cursorBottom = y - RIBBON_GAP;
        }
        if (showSearch) {
            int y = cursorBottom - RIBBON_H;
            out.add(new RightRibbon("search", rx, y, RIBBON_W, RIBBON_H));
            cursorBottom = y - RIBBON_GAP;
        }
        if (showToggle) {
            int y = cursorBottom - RIBBON_H;
            out.add(new RightRibbon("toggle", rx, y, RIBBON_W, RIBBON_H));
        }
        return List.copyOf(out);
    }

    /**
     * Tightens the vertical gap between {@code count} right-edge bookmark strips (each {@code itemH} tall) so they fit
     * inside {@code availH} without intruding into the right-edge ribbons below them; never exceeds {@code maxGap} and
     * never drops below 0.
     */
    static int bookmarkGapForHeight(int availH, int itemH, int maxGap, int count) {
        if (count <= 1 || itemH <= 0) {
            return Math.max(0, maxGap);
        }
        int usable = availH - itemH;
        if (usable <= 0) {
            return 0;
        }
        int fit = usable / (count - 1) - itemH;
        return Math.max(0, Math.min(maxGap, fit));
    }

    private static final int PILL_OTHER_PAD = 4;

    /**
     * Places the single current-node pill (soft-progress recommended entry) inside a canvas of size
     * {@code canvasW x canvasH}: centred horizontally on the tile (clamped to {@code [3, canvasW - pillW - 3]}),
     * preferring below/above with a {@value #PILL_OTHER_PAD}px clearance margin around neighbouring tiles. When both
     * below and above are clear, chooses the side with larger minimum clearance to neighbouring tiles (below on ties),
     * falling back to right/left clear slots before unpadded or clamped placement.
     */
    static GuidePageLayout.Rect currentNodePill(int tileX, int tileY, int tileSize, int pillW, int pillH,
                                                int canvasW, int canvasH,
                                                List<GuidePageLayout.Rect> otherTileBoxes) {
        int pw = Math.max(1, Math.min(pillW, Math.max(1, canvasW - 4)));
        int ph = Math.max(1, pillH);
        int cx = tileX + tileSize / 2;
        int maxX = Math.max(3, canvasW - pw - 3);
        int x = Math.max(3, Math.min(cx - pw / 2, maxX));
        GuidePageLayout.Rect below = new GuidePageLayout.Rect(x, tileY + tileSize + 3, pw, ph);
        GuidePageLayout.Rect above = new GuidePageLayout.Rect(x, tileY - 3 - ph, pw, ph);
        int sideY = Math.max(2, Math.min(tileY + (tileSize - ph) / 2, Math.max(2, canvasH - ph - 2)));
        GuidePageLayout.Rect right = new GuidePageLayout.Rect(tileX + tileSize + 3, sideY, pw, ph);
        GuidePageLayout.Rect left = new GuidePageLayout.Rect(tileX - 3 - pw, sideY, pw, ph);
        boolean belowIn = below.y() >= 2 && below.bottom() <= canvasH - 2;
        boolean aboveIn = above.y() >= 2 && above.bottom() <= canvasH - 2;
        boolean rightIn = right.x() >= 2 && right.right() <= canvasW - 2
                && right.y() >= 2 && right.bottom() <= canvasH - 2;
        boolean leftIn = left.x() >= 2 && left.right() <= canvasW - 2
                && left.y() >= 2 && left.bottom() <= canvasH - 2;

        boolean belowPadClear = belowIn && !intersectsAny(below, otherTileBoxes, PILL_OTHER_PAD);
        boolean abovePadClear = aboveIn && !intersectsAny(above, otherTileBoxes, PILL_OTHER_PAD);
        if (belowPadClear && abovePadClear) {
            return minClearance(above, otherTileBoxes) > minClearance(below, otherTileBoxes) ? above : below;
        }
        if (belowPadClear) {
            return below;
        }
        if (abovePadClear) {
            return above;
        }
        boolean rightPadClear = rightIn && !intersectsAny(right, otherTileBoxes, PILL_OTHER_PAD);
        boolean leftPadClear = leftIn && !intersectsAny(left, otherTileBoxes, PILL_OTHER_PAD);
        if (rightPadClear && leftPadClear) {
            return minClearance(left, otherTileBoxes) > minClearance(right, otherTileBoxes) ? left : right;
        }
        if (rightPadClear) {
            return right;
        }
        if (leftPadClear) {
            return left;
        }

        // Relaxed pass without extra 4px margin when the layout is very tight
        if (belowIn && !intersectsAny(below, otherTileBoxes, 0)) {
            return below;
        }
        if (aboveIn && !intersectsAny(above, otherTileBoxes, 0)) {
            return above;
        }
        if (rightIn && !intersectsAny(right, otherTileBoxes, 0)) {
            return right;
        }
        if (leftIn && !intersectsAny(left, otherTileBoxes, 0)) {
            return left;
        }
        if (belowIn) {
            return below;
        }
        if (aboveIn) {
            return above;
        }
        int clampedY = Math.max(2, Math.min(below.y(), Math.max(2, canvasH - ph - 2)));
        return new GuidePageLayout.Rect(x, clampedY, pw, ph);
    }

    private static boolean intersectsAny(GuidePageLayout.Rect r, @Nullable List<GuidePageLayout.Rect> others, int pad) {
        if (others == null || others.isEmpty()) {
            return false;
        }
        for (GuidePageLayout.Rect o : others) {
            if (o != null && r.x() < o.right() + pad && r.right() > o.x() - pad
                    && r.y() < o.bottom() + pad && r.bottom() > o.y() - pad) {
                return true;
            }
        }
        return false;
    }

    private static double minClearance(GuidePageLayout.Rect r, @Nullable List<GuidePageLayout.Rect> others) {
        if (others == null || others.isEmpty()) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        for (GuidePageLayout.Rect o : others) {
            if (o == null) {
                continue;
            }
            double dx = Math.max(0.0, Math.max(o.x() - r.right(), r.x() - o.right()));
            double dy = Math.max(0.0, Math.max(o.y() - r.bottom(), r.y() - o.bottom()));
            double dist = Math.hypot(dx, dy);
            if (dist < best) {
                best = dist;
            }
        }
        return best;
    }

    /** Minimum camera zoom at which secondary (non-current) tree node labels are drawn. */
    static final double MIN_SECONDARY_LABEL_ZOOM = 0.65;

    /** One candidate node asking for a subtle static label under or above its tile. */
    record LabelCandidate(String key, GuidePageLayout.Rect tileRect, int labelW, int labelH) {
    }

    /** One non-overlapping secondary label placed in canvas-local coordinates. */
    record PlacedLabel(String key, GuidePageLayout.Rect rect) {
    }

    /**
     * Places quiet secondary labels for milestone / labelled tree nodes without ever overlapping the primary
     * {@code currentPillRect}, any visible tile, or any earlier placed label. Returns empty when zoomed out below
     * {@value #MIN_SECONDARY_LABEL_ZOOM} so dense overviews stay uncluttered.
     */
    static List<PlacedLabel> secondaryLabels(List<LabelCandidate> candidates,
                                             List<GuidePageLayout.Rect> allTileRects,
                                             @Nullable GuidePageLayout.Rect currentPillRect,
                                             int canvasW, int canvasH, double zoom) {
        if (zoom < MIN_SECONDARY_LABEL_ZOOM || candidates == null || candidates.isEmpty()
                || canvasW <= 8 || canvasH <= 8) {
            return List.of();
        }
        List<PlacedLabel> placed = new ArrayList<>();
        List<GuidePageLayout.Rect> occupiedLabels = new ArrayList<>();
        if (currentPillRect != null) {
            occupiedLabels.add(currentPillRect);
        }
        for (LabelCandidate c : candidates) {
            if (c == null || c.tileRect() == null || c.labelW() <= 0 || c.labelH() <= 0) {
                continue;
            }
            GuidePageLayout.Rect t = c.tileRect();
            if (t.right() <= 0 || t.bottom() <= 0 || t.x() >= canvasW || t.y() >= canvasH) {
                continue;
            }
            int lw = Math.min(c.labelW(), Math.max(1, canvasW - 4));
            int lh = c.labelH();
            int cx = t.x() + t.w() / 2;
            int lx = Math.max(2, Math.min(cx - lw / 2, Math.max(2, canvasW - lw - 2)));
            GuidePageLayout.Rect below = new GuidePageLayout.Rect(lx, t.bottom() + 2, lw, lh);
            GuidePageLayout.Rect above = new GuidePageLayout.Rect(lx, t.y() - 2 - lh, lw, lh);
            GuidePageLayout.Rect chosen = null;
            if (fitsSecondary(below, canvasW, canvasH, allTileRects, occupiedLabels)) {
                chosen = below;
            } else if (fitsSecondary(above, canvasW, canvasH, allTileRects, occupiedLabels)) {
                chosen = above;
            }
            if (chosen != null) {
                placed.add(new PlacedLabel(c.key(), chosen));
                occupiedLabels.add(chosen);
            }
        }
        return List.copyOf(placed);
    }

    private static boolean fitsSecondary(GuidePageLayout.Rect r, int canvasW, int canvasH,
                                         List<GuidePageLayout.Rect> allTiles,
                                         List<GuidePageLayout.Rect> occupiedLabels) {
        if (r.x() < 2 || r.y() < 2 || r.right() > canvasW - 2 || r.bottom() > canvasH - 2) {
            return false;
        }
        if (intersectsAny(r, allTiles, 1)) {
            return false;
        }
        return !intersectsAny(r, occupiedLabels, 2);
    }

    /** A point of an edge's polyline, in canvas pixels. */
    record Pt(double x, double y) {
    }

    /** A drawn edge: its polyline, the arrowhead's tip and the direction it points in (radians). */
    record EdgePath(List<Pt> points, @Nullable Pt arrowTip, double arrowAngle) {
        boolean empty() {
            return points.size() < 2 || arrowTip == null;
        }
    }

    private static final EdgePath NO_EDGE = new EdgePath(List.of(), null, 0);

    /**
     * The path from one node's centre to another's: a clean straight line when the two are nearly level or plumb, else
     * a smooth cubic S curve that leaves and arrives level (wide trees) or plumb (tall branches), sampled in 16 steps.
     * The polyline is trimmed to start {@code r1 + 2} from the first centre and end {@code r2 + 3.5} short of the
     * second, so the line meets the tile frames instead of running under them, and the arrowhead points at the
     * second node. Nodes on top of each other (a self loop) draw nothing.
     */
    static EdgePath edgePath(double x1, double y1, double r1, double x2, double y2, double r2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        if (Math.hypot(dx, dy) < 1e-6) {
            return NO_EDGE;
        }
        List<Pt> raw = new ArrayList<>(17);
        if (Math.abs(dy) < 1.5 || Math.abs(dx) < 1.5) {
            raw.add(new Pt(x1, y1));
            raw.add(new Pt(x2, y2));
        } else if (Math.abs(dx) + 1.0 >= Math.abs(dy)) {
            double c1x = x1 + dx * 0.55;
            double c2x = x2 - dx * 0.55;
            for (int i = 0; i <= 16; i++) {
                raw.add(cubic(x1, y1, c1x, y1, c2x, y2, x2, y2, i / 16.0));
            }
        } else {
            double c1y = y1 + dy * 0.55;
            double c2y = y2 - dy * 0.55;
            for (int i = 0; i <= 16; i++) {
                raw.add(cubic(x1, y1, x1, c1y, x2, c2y, x2, y2, i / 16.0));
            }
        }
        List<Pt> points = trim(raw, x1, y1, Math.max(0, r1) + 2.0, x2, y2, Math.max(0, r2) + 3.5);
        if (points.size() < 2) {
            return NO_EDGE;
        }
        Pt tip = points.get(points.size() - 1);
        Pt before = points.get(points.size() - 2);
        double angle = Math.atan2(tip.y() - before.y(), tip.x() - before.x());
        return new EdgePath(List.copyOf(points), tip, angle);
    }

    /**
     * Trims {@code cut} pixels of arc length off the tail of {@code points}, so the line shaft terminates neatly inside
     * the arrowhead's base instead of poking through the tip. Returns an empty list when the whole polyline is shorter
     * than {@code cut}.
     */
    static List<Pt> shortenTail(List<Pt> points, double cut) {
        if (points == null || points.size() < 2) {
            return List.of();
        }
        if (cut <= 0) {
            return points;
        }
        double left = cut;
        for (int i = points.size() - 1; i >= 1; i--) {
            Pt b = points.get(i);
            Pt a = points.get(i - 1);
            double seg = Math.hypot(b.x() - a.x(), b.y() - a.y());
            if (seg <= 1e-9) {
                continue;
            }
            if (left < seg - 1e-6) {
                double t = (seg - left) / seg;
                Pt end = new Pt(a.x() + (b.x() - a.x()) * t, a.y() + (b.y() - a.y()) * t);
                List<Pt> out = new ArrayList<>(i + 1);
                for (int j = 0; j < i; j++) {
                    out.add(points.get(j));
                }
                out.add(end);
                return List.copyOf(out);
            }
            left -= seg;
        }
        return List.of();
    }

    private static Pt cubic(double x0, double y0, double x1, double y1, double x2, double y2, double x3, double y3,
                            double t) {
        double u = 1 - t;
        double a = u * u * u;
        double b = 3 * u * u * t;
        double c = 3 * u * t * t;
        double d = t * t * t;
        return new Pt(a * x0 + b * x1 + c * x2 + d * x3, a * y0 + b * y1 + c * y2 + d * y3);
    }

    /** Keeps the part of the polyline whose distance from the first centre is at least {@code startCut} and from
     *  the second at least {@code endCut}, cutting both ends exactly where the radius is crossed. */
    private static List<Pt> trim(List<Pt> raw, double x1, double y1, double startCut, double x2, double y2,
                                double endCut) {
        List<Pt> forward = new ArrayList<>(raw.size());
        Pt prev = raw.get(0);
        boolean started = false;
        for (Pt cur : raw) {
            if (started) {
                forward.add(cur);
            } else if (Math.hypot(cur.x() - x1, cur.y() - y1) >= startCut) {
                forward.add(atDistance(prev, cur, x1, y1, startCut));
                forward.add(cur);
                started = true;
            }
            prev = cur;
        }
        if (!started) {
            return List.of();
        }
        List<Pt> backward = new ArrayList<>(forward.size());
        prev = forward.get(forward.size() - 1);
        started = false;
        for (int i = forward.size() - 1; i >= 0; i--) {
            Pt cur = forward.get(i);
            if (started) {
                backward.add(cur);
            } else if (Math.hypot(cur.x() - x2, cur.y() - y2) >= endCut) {
                backward.add(atDistance(prev, cur, x2, y2, endCut));
                backward.add(cur);
                started = true;
            }
            prev = cur;
        }
        if (!started) {
            return List.of();
        }
        java.util.Collections.reverse(backward);
        return backward;
    }

    /** The point on the segment {@code inside}-{@code outside} at exactly {@code target} from the centre. */
    private static Pt atDistance(Pt inside, Pt outside, double cx, double cy, double target) {
        double lo = 0;
        double hi = 1;
        for (int i = 0; i < 24; i++) {
            double mid = (lo + hi) / 2;
            double d = Math.hypot(inside.x() + (outside.x() - inside.x()) * mid - cx,
                    inside.y() + (outside.y() - inside.y()) * mid - cy);
            if (d < target) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double t = (lo + hi) / 2;
        return new Pt(inside.x() + (outside.x() - inside.x()) * t, inside.y() + (outside.y() - inside.y()) * t);
    }

    /**
     * Whether the book's palette is a light paper one: decided by the luminance of the background against the text,
     * so a resource pack or a new theme needs no list of names. A light background with dark ink is paper; a dark
     * background with light ink is the forge-like default.
     */
    static boolean isLightPaperTheme(int backgroundArgb, int textArgb) {
        return luminance(backgroundArgb) > luminance(textArgb);
    }

    private static double luminance(int argb) {
        double r = linear(((argb >> 16) & 255) / 255.0);
        double g = linear(((argb >> 8) & 255) / 255.0);
        double b = linear((argb & 255) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linear(double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /**
     * A page of the chapter tab strip: the tabs drawn, the paging arrows (null when every tab fits), the page in
     * force and how many tabs one page holds.
     */
    record TabBar(List<Tab> tabs, GuidePageLayout.Rect leftArrow, GuidePageLayout.Rect rightArrow,
                  int page, int pages, int perPage) {
        boolean paged() {
            return leftArrow != null;
        }
    }

    /**
     * Lays out the chapter tabs in a bar of {@code w} pixels: all of them centred when they fit, else as many as the
     * space between two {@code arrowW}-wide paging arrows holds, the page's group centred, with the page clamped to
     * the pages that exist.
     */
    static TabBar chapterTabs(int x, int y, int w, int count, int tabW, int tabH, int gap, int arrowW, int page) {
        if (count <= 0 || tabW <= 0 || w <= 0) {
            return new TabBar(List.of(), null, null, 0, 0, 0);
        }
        int full = count * tabW + (count - 1) * gap;
        if (full <= w) {
            List<Tab> tabs = new ArrayList<>(count);
            int start = x + (w - full) / 2;
            for (int i = 0; i < count; i++) {
                tabs.add(new Tab(i, start + i * (tabW + gap), y, tabW, tabH));
            }
            return new TabBar(List.copyOf(tabs), null, null, 0, 1, count);
        }
        int inner = w - 2 * arrowW - 2 * gap;
        if (inner < tabW) {
            // not even one tab fits between the arrows: draw neither, so no tab ever sits under an arrow
            return new TabBar(List.of(), null, null, 0, 0, 0);
        }
        int per = Math.max(1, (inner + gap) / (tabW + gap));
        int pages = (count + per - 1) / per;
        int p = Math.max(0, Math.min(page, pages - 1));
        int shown = Math.min(per, count - p * per);
        int groupW = shown * tabW + (shown - 1) * gap;
        int start = x + arrowW + gap + Math.max(0, (inner - groupW) / 2);
        List<Tab> tabs = new ArrayList<>(shown);
        for (int i = 0; i < shown; i++) {
            tabs.add(new Tab(p * per + i, start + i * (tabW + gap), y, tabW, tabH));
        }
        return new TabBar(List.copyOf(tabs), new GuidePageLayout.Rect(x, y, arrowW, tabH),
                new GuidePageLayout.Rect(x + w - arrowW, y, arrowW, tabH), p, pages, per);
    }

    /**
     * The tab page to draw: when the selected chapter changed since it was last followed, the page holding it; else
     * the page in force (the arrows') clamped to the pages that exist, so paging away from the selected tab holds.
     */
    static int followTabPage(int currentPage, @Nullable String followedChapterId, @Nullable String selectedChapterId,
                             int selectedIndex, int perPage, int totalChapters) {
        if (perPage <= 0 || totalChapters <= 0) {
            return 0;
        }
        int pageCount = (totalChapters + perPage - 1) / perPage;
        int max = pageCount - 1;
        if (selectedChapterId != null && selectedChapterId.equals(followedChapterId)) {
            return Math.max(0, Math.min(currentPage, max));
        }
        return Math.max(0, Math.min(selectedIndex / perPage, max));
    }

    /**
     * Uniformly dilated outer halo alpha on a {@code (n + 2*pad)} square canvas: Euclidean distance from the shape's
     * own inside pixels (never from the canvas border), falling off smoothly over {@code radius} pixels and reaching
     * zero before the padded edge. Pure Java so unit tests cover it without Minecraft client classes.
     */
    static float[] haloMask(boolean[] in, int n, int pad, float radius) {
        int pn = n + pad * 2;
        float[] f = new float[pn * pn];
        java.util.Arrays.fill(f, 1e9f);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (in[y * n + x]) {
                    f[(y + pad) * pn + (x + pad)] = 0f;
                }
            }
        }
        float[] col = new float[pn];
        float[] out = new float[pn];
        for (int x = 0; x < pn; x++) {
            for (int y = 0; y < pn; y++) {
                col[y] = f[y * pn + x];
            }
            edt1(col, out, pn);
            for (int y = 0; y < pn; y++) {
                f[y * pn + x] = out[y];
            }
        }
        float[] alpha = new float[pn * pn];
        for (int y = 0; y < pn; y++) {
            System.arraycopy(f, y * pn, col, 0, pn);
            edt1(col, out, pn);
            for (int x = 0; x < pn; x++) {
                float dist = (float) Math.sqrt(out[x]);
                float t = Math.max(0f, Math.min(1f, 1f - dist / radius));
                alpha[y * pn + x] = t <= 0 ? 0f : (float) Math.pow(t, 1.8f);
            }
        }
        return alpha;
    }

    private static void edt1(float[] f, float[] d, int n) {
        int[] v = new int[n];
        float[] z = new float[n + 1];
        int k = 0;
        z[0] = -Float.MAX_VALUE;
        z[1] = Float.MAX_VALUE;
        for (int q = 1; q < n; q++) {
            float s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * q - 2f * v[k]);
            while (s <= z[k]) {
                k--;
                s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * q - 2f * v[k]);
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = Float.MAX_VALUE;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) {
                k++;
            }
            d[q] = (q - v[k]) * (q - v[k]) + f[v[k]];
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
