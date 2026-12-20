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
    /** A chapter is never blown up past this: a handful of nodes would otherwise fill the page as giants. */
    static final double MAX_FIT_ZOOM = 1.10;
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
        int x = Math.min(left.x(), right.x());
        int rightEdge = Math.max(left.right(), right.right());
        int top = Math.max(left.y(), right.y()) + Math.max(0, topBarH);
        int bottom = Math.min(left.bottom(), right.bottom());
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

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
