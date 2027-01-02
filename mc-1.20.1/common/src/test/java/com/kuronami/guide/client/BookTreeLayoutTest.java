package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The book-tree map's pure half: its canvas, its scaled scissor, the camera and the chapter tab strip. */
class BookTreeLayoutTest {

    private static final double EPS = 1e-9;

    private static BookTreeLayout.NodeBox node(String key, double gx, double gy) {
        return new BookTreeLayout.NodeBox(key, gx, gy, 1, "rsquare");
    }

    // ------------------------------------------------------------------ canvas

    @Test
    void spreadCanvasRunsFromTheLeftPageToTheRightPage() {
        GuidePageLayout.Rect left = new GuidePageLayout.Rect(10, 20, 100, 80);
        GuidePageLayout.Rect right = new GuidePageLayout.Rect(120, 20, 100, 80);
        GuidePageLayout.Rect canvas = BookTreeLayout.spreadCanvas(left, right, 20);
        assertEquals(10, canvas.x());
        assertEquals(40, canvas.y());
        assertEquals(210, canvas.w());
        assertEquals(60, canvas.h());
    }

    @Test
    void spreadCanvasTakesThePagesSharedInside() {
        // pages that disagree on their box: the canvas never leaves either page
        GuidePageLayout.Rect left = new GuidePageLayout.Rect(10, 20, 100, 80);
        GuidePageLayout.Rect right = new GuidePageLayout.Rect(120, 25, 100, 60);
        GuidePageLayout.Rect canvas = BookTreeLayout.spreadCanvas(left, right, 20);
        assertEquals(10, canvas.x());
        assertEquals(45, canvas.y());
        assertEquals(210, canvas.w());
        assertEquals(40, canvas.h());
    }

    // ------------------------------------------------------------------ scissor

    @Test
    void scissorAtNaturalSizeIsTheRectangleItself() {
        GuidePageLayout.Rect r = new GuidePageLayout.Rect(301, 201, 199, 99);
        int[] sc = BookTreeLayout.toScreenScissor(r, 800, 600, 1f);
        assertEquals(301, sc[0]);
        assertEquals(201, sc[1]);
        assertEquals(500, sc[2]);
        assertEquals(300, sc[3]);
    }

    @Test
    void scissorScalesAroundTheScreenCentreLikeTheSpread() {
        // the content is drawn scaled around the screen centre: the clip maps the same corners
        int[] sc = BookTreeLayout.toScreenScissor(new GuidePageLayout.Rect(300, 200, 200, 100), 800, 600, 1.25f);
        assertEquals(275, sc[0]);
        assertEquals(175, sc[1]);
        assertEquals(525, sc[2]);
        assertEquals(300, sc[3]);
    }

    @Test
    void scissorFloorsTheLowCornerAndCeilsTheHighOneAtAnyScale() {
        int[] sc = BookTreeLayout.toScreenScissor(new GuidePageLayout.Rect(301, 201, 199, 99), 800, 600, 1.45f);
        assertEquals(256, sc[0]);
        assertEquals(156, sc[1]);
        assertEquals(545, sc[2]);
        assertEquals(300, sc[3]);

        int[] shrunk = BookTreeLayout.toScreenScissor(new GuidePageLayout.Rect(100, 100, 100, 50), 800, 600, 0.5f);
        assertEquals(250, shrunk[0]);
        assertEquals(200, shrunk[1]);
        assertEquals(300, shrunk[2]);
        assertEquals(225, shrunk[3]);
    }

    @Test
    void scissorAndDrawAgreeOnTheScaledCorner() {
        GuidePageLayout.Rect r = new GuidePageLayout.Rect(37, 51, 211, 87);
        float scale = 1.45f;
        int[] sc = BookTreeLayout.toScreenScissor(r, 640, 480, scale);
        float cx = 320;
        float cy = 240;
        assertTrue(sc[0] <= cx + (r.x() - cx) * scale);
        assertTrue(sc[1] <= cy + (r.y() - cy) * scale);
        assertTrue(sc[2] >= cx + (r.right() - cx) * scale);
        assertTrue(sc[3] >= cy + (r.bottom() - cy) * scale);
    }

    // ------------------------------------------------------------------ fit

    @Test
    void fitOfNothingIsTheIdentityCamera() {
        assertEquals(new BookTreeLayout.Camera(0, 0, 1.0),
                BookTreeLayout.fit(List.of(), 300, 200, 10));
    }

    @Test
    void fitCentresTheChapterAndNeverBlowsItUpPastTheCap() {
        // one small node: the fit would be 9x, the cap keeps it at 1.10
        BookTreeLayout.Camera one = BookTreeLayout.fit(List.of(node("a", 0, 0)), 300, 200, 10);
        assertEquals(0, one.panX(), EPS);
        assertEquals(0, one.panY(), EPS);
        assertEquals(BookTreeLayout.MAX_FIT_ZOOM, one.zoom(), EPS);
        // a lone node off the origin still centres on itself
        BookTreeLayout.Camera off = BookTreeLayout.fit(List.of(node("a", 1, 1)), 300, 200, 10);
        assertEquals(24, off.panX(), EPS);
        assertEquals(24, off.panY(), EPS);
    }

    @Test
    void fitShowsTheMoltaChapterWholly() {
        List<BookTreeLayout.NodeBox> nodes = moltaLike();
        BookTreeLayout.Camera cam = BookTreeLayout.fit(nodes, 328, 156, 10);
        // x spans -10..202 (world 0..192 plus a tile), y spans -100..100
        assertEquals(96, cam.panX(), EPS);
        assertEquals(0, cam.panY(), EPS);
        assertEquals(136 / 200.0, cam.zoom(), EPS);
        // every node's centre lands inside the canvas
        for (BookTreeLayout.NodeBox n : nodes) {
            double sx = BookTreeLayout.screenX(cam, 328, n.worldX());
            double sy = BookTreeLayout.screenY(cam, 156, n.worldY());
            assertTrue(sx >= 0 && sx <= 328, "x of " + n.key());
            assertTrue(sy >= 0 && sy <= 156, "y of " + n.key());
        }
    }

    @Test
    void fitKeepsTheFloorForAWideChapter() {
        BookTreeLayout.Camera cam = BookTreeLayout.fit(List.of(node("a", 0, 0), node("b", 1000, 0)), 100, 100, 0);
        assertEquals(BookTreeLayout.MIN_FIT_ZOOM, cam.zoom(), EPS);
        assertEquals(12000, cam.panX(), EPS);
    }

    @Test
    void fitDrawsADiamondAtItsDrawnSize() {
        // a diamond covers 1.25x its box, so its fit is smaller than a square's would be
        BookTreeLayout.Camera cam = BookTreeLayout.fit(
                List.of(new BookTreeLayout.NodeBox("d", 0, 0, 1, "diamond")), 25, 25, 0);
        assertEquals(1.0, cam.zoom(), EPS);
    }

    @Test
    void fitOfEightAndThreeNodesStaysReadable() {
        List<BookTreeLayout.NodeBox> eight = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            eight.add(node("n" + i, i, 0));
        }
        BookTreeLayout.Camera cam8 = BookTreeLayout.fit(eight, 300, 200, 10);
        assertTrue(cam8.zoom() > 1.10 && cam8.zoom() <= BookTreeLayout.MAX_FIT_ZOOM);
        assertEquals(84, cam8.panX(), EPS);

        List<BookTreeLayout.NodeBox> three = List.of(node("a", 0, 0), node("b", 2.5, 0), node("c", 5, 0));
        BookTreeLayout.Camera cam3 = BookTreeLayout.fit(three, 300, 200, 10);
        assertEquals(BookTreeLayout.MAX_FIT_ZOOM, cam3.zoom(), EPS);
        assertEquals(60, cam3.panX(), EPS);
    }

    // ------------------------------------------------------------------ zoom

    @Test
    void zoomHoldsThePointUnderTheCursorStill() {
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(96, 0, 0.68);
        double worldX = BookTreeLayout.worldAtX(cam, 328, 200);
        double worldY = BookTreeLayout.worldAtY(cam, 156, 60);
        BookTreeLayout.Camera after = BookTreeLayout.zoomAt(cam, 328, 156, 200, 60, 1.5, 0.442, 2.2);
        assertEquals(1.02, after.zoom(), EPS);
        assertEquals(200, BookTreeLayout.screenX(after, 328, worldX), EPS);
        assertEquals(60, BookTreeLayout.screenY(after, 156, worldY), EPS);
    }

    @Test
    void zoomClampsToItsRangeAndHoldsTheCursorThereToo() {
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(96, 0, 0.68);
        double worldX = BookTreeLayout.worldAtX(cam, 328, 180);
        BookTreeLayout.Camera far = BookTreeLayout.zoomAt(cam, 328, 156, 180, 40, 100, 0.442, 2.2);
        assertEquals(2.2, far.zoom(), EPS);
        assertEquals(180, BookTreeLayout.screenX(far, 328, worldX), EPS);

        BookTreeLayout.Camera near = BookTreeLayout.zoomAt(cam, 328, 156, 180, 40, 0.0001, 0.442, 2.2);
        assertEquals(0.442, near.zoom(), EPS);
        assertEquals(180, BookTreeLayout.screenX(near, 328, worldX), EPS);
    }

    @Test
    void zoomAtTheLimitChangesNothing() {
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(1, 2, 2.2);
        assertEquals(cam, BookTreeLayout.zoomAt(cam, 328, 156, 180, 40, 2.0, 0.442, 2.2));
    }

    // ------------------------------------------------------------------ pan clamp

    @Test
    void clampPanKeepsTheTreeOnTheCanvas() {
        List<BookTreeLayout.NodeBox> nodes = List.of(node("a", 0, 0));
        // one node spans -10..10: at zoom 1 the furthest pan keeps 24px of it on screen
        BookTreeLayout.Camera far = BookTreeLayout.clampPan(new BookTreeLayout.Camera(1000, 1000, 1), nodes, 200, 100);
        assertEquals(86, far.panX(), EPS);
        assertEquals(36, far.panY(), EPS);
        assertEquals(24, BookTreeLayout.screenX(far, 200, 10), EPS);

        BookTreeLayout.Camera back = BookTreeLayout.clampPan(new BookTreeLayout.Camera(-1000, -1000, 1), nodes, 200, 100);
        assertEquals(-86, back.panX(), EPS);
        assertEquals(-36, back.panY(), EPS);
    }

    @Test
    void clampPanLeavesAnInsideViewAlone() {
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(0, 0, 1);
        assertEquals(cam, BookTreeLayout.clampPan(cam, List.of(node("a", 0, 0)), 200, 100));
        assertEquals(cam, BookTreeLayout.clampPan(cam, List.of(), 200, 100));
    }

    @Test
    void clampPanFollowsTheZoom() {
        BookTreeLayout.Camera far = BookTreeLayout.clampPan(
                new BookTreeLayout.Camera(1000, 0, 0.5), List.of(node("a", 0, 0)), 200, 100);
        assertEquals(162, far.panX(), EPS);
    }

    // ------------------------------------------------------------------ hit test

    @Test
    void hitTestPicksTheNearestCentre() {
        List<BookTreeLayout.NodeBox> nodes = List.of(node("a", 0, 0), node("b", 0.5, 0));
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(0, 0, 1);
        // node a's centre is at local (100, 50), b's at (112, 50) on a 200x100 canvas at (50, 40)
        assertEquals("a", BookTreeLayout.hitTest(nodes, cam, 50, 40, 200, 100, 150, 90));
        assertEquals("b", BookTreeLayout.hitTest(nodes, cam, 50, 40, 200, 100, 157, 90));
        assertEquals("b", BookTreeLayout.hitTest(nodes, cam, 50, 40, 200, 100, 170, 90));
        assertNull(BookTreeLayout.hitTest(nodes, cam, 50, 40, 200, 100, 150, 104));
        assertNull(BookTreeLayout.hitTest(nodes, cam, 50, 40, 200, 100, 49, 90));
    }

    @Test
    void hitTestReachesToTheTilesEdge() {
        List<BookTreeLayout.NodeBox> nodes = List.of(node("a", 0, 0));
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(0, 0, 1);
        // the reach is the tile's radius (10) plus 2.5 of slack
        assertEquals("a", BookTreeLayout.hitTest(nodes, cam, 0, 0, 200, 100, 100 + 12, 50));
        assertNull(BookTreeLayout.hitTest(nodes, cam, 0, 0, 200, 100, 100 + 13, 50));
    }

    @Test
    void hitTestTracksTheCamera() {
        List<BookTreeLayout.NodeBox> nodes = List.of(node("a", 0, 0));
        BookTreeLayout.Camera cam = new BookTreeLayout.Camera(24, 0, 2);
        // pan 24 right then zoom 2: the node sits left of centre
        assertEquals("a", BookTreeLayout.hitTest(nodes, cam, 0, 0, 200, 100, 100 - 48, 50));
        assertNull(BookTreeLayout.hitTest(nodes, cam, 0, 0, 200, 100, 100, 50));
    }

    // ------------------------------------------------------------------ chapter tabs

    @Test
    void tabsAreCentredWhenTheyAllFit() {
        BookTreeLayout.TabBar bar = BookTreeLayout.chapterTabs(100, 10, 200, 5, 16, 16, 2, 10, 0);
        assertFalse(bar.paged());
        assertEquals(5, bar.tabs().size());
        assertEquals(1, bar.pages());
        assertEquals(5, bar.perPage());
        assertEquals(156, bar.tabs().get(0).x());
        assertEquals(228, bar.tabs().get(4).x());
        assertEquals(10, bar.tabs().get(0).y());
        assertEquals(16, bar.tabs().get(0).w());
    }

    @Test
    void tabsPageBetweenArrowsWhenTheBarIsShort() {
        BookTreeLayout.TabBar first = BookTreeLayout.chapterTabs(100, 10, 60, 5, 16, 16, 2, 10, 0);
        assertTrue(first.paged());
        assertNotNull(first.leftArrow());
        assertNotNull(first.rightArrow());
        assertEquals(3, first.pages());
        assertEquals(2, first.perPage());
        assertEquals(0, first.page());
        assertEquals(2, first.tabs().size());
        assertEquals(0, first.tabs().get(0).index());
        assertEquals(113, first.tabs().get(0).x());
        assertEquals(131, first.tabs().get(1).x());
        assertEquals(100, first.leftArrow().x());
        assertEquals(150, first.rightArrow().x());

        BookTreeLayout.TabBar second = BookTreeLayout.chapterTabs(100, 10, 60, 5, 16, 16, 2, 10, 1);
        assertEquals(1, second.page());
        assertEquals(2, second.tabs().get(0).index());

        // the last page holds the one tab left, centred in the inner run
        BookTreeLayout.TabBar last = BookTreeLayout.chapterTabs(100, 10, 60, 5, 16, 16, 2, 10, 99);
        assertEquals(2, last.page());
        assertEquals(1, last.tabs().size());
        assertEquals(4, last.tabs().get(0).index());
        assertEquals(122, last.tabs().get(0).x());
    }

    @Test
    void tabsOfNoChaptersAreEmpty() {
        BookTreeLayout.TabBar bar = BookTreeLayout.chapterTabs(100, 10, 200, 0, 16, 16, 2, 10, 0);
        assertEquals(List.of(), bar.tabs());
        assertNull(bar.leftArrow());
    }

    @Test
    void tabsTooNarrowForOneTabDrawNothingUnderTheArrows() {
        // narrower than two arrows, their gaps and one tab: no tab and no arrow is drawn, so nothing can overlap
        BookTreeLayout.TabBar bar = BookTreeLayout.chapterTabs(100, 10, 14, 5, 16, 16, 2, 10, 0);
        assertEquals(List.of(), bar.tabs());
        assertNull(bar.leftArrow());
        assertNull(bar.rightArrow());
        assertEquals(0, bar.perPage());
        // wide enough for the arrows but not for a tab between them: the same safe exit
        BookTreeLayout.TabBar tight = BookTreeLayout.chapterTabs(100, 10, 27, 5, 16, 16, 2, 10, 0);
        assertEquals(List.of(), tight.tabs());
        assertNull(tight.leftArrow());
        assertEquals(0, tight.perPage());
    }

    @Test
    void tabPageStaysWhereTheArrowsLeftItForTheSameChapter() {
        // chapter b sits on page 0, but the arrows moved to page 1: the same chapter never snaps it back
        assertEquals(1, BookTreeLayout.followTabPage(1, "ch-b", "ch-b", 0, 2, 9));
        assertEquals(2, BookTreeLayout.followTabPage(2, "ch-b", "ch-b", 0, 2, 9));
        // a page past the last one is clamped into the pages that exist (5 pages for 9 tabs of 2)
        assertEquals(4, BookTreeLayout.followTabPage(9, "ch-b", "ch-b", 0, 2, 9));
    }

    @Test
    void tabPageJumpsToANewlySelectedChapter() {
        // the selection changed since the last follow: the page holding it wins over the arrows' page
        assertEquals(2, BookTreeLayout.followTabPage(0, "ch-a", "ch-b", 5, 2, 9));
        assertEquals(1, BookTreeLayout.followTabPage(4, null, "ch-b", 3, 2, 9));
        // a chapter list shorter than the page asked is clamped to its last page
        assertEquals(0, BookTreeLayout.followTabPage(3, "ch-a", "ch-b", 1, 2, 2));
    }

    @Test
    void tabPageIsSafeWithoutChaptersOrRoom() {
        assertEquals(0, BookTreeLayout.followTabPage(3, "ch-a", "ch-b", 2, 0, 5));
        assertEquals(0, BookTreeLayout.followTabPage(3, "ch-a", "ch-b", 2, 2, 0));
    }

    // ------------------------------------------------------------------ left chapter ribbons

    @Test
    void ribbonsOfFiveChaptersFitWithoutPaging() {
        BookTreeLayout.RibbonBar bar = BookTreeLayout.leftChapterRibbons(100, 0, 220, 5, 0, 2);
        assertFalse(bar.paged());
        assertNull(bar.upArrow());
        assertNull(bar.downArrow());
        assertEquals(5, bar.ribbons().size());
        assertEquals(1, bar.pages());
        assertEquals(5, bar.perPage());
        for (BookTreeLayout.Ribbon ribbon : bar.ribbons()) {
            assertTrue(ribbon.y() >= 16, "ribbon stays below the top fitting");
            assertTrue(ribbon.y() + ribbon.h() <= 220 - 16, "ribbon stays above the bottom fitting");
            assertEquals(18, ribbon.h());
        }
        assertEquals(3, bar.ribbons().get(3).y() - (bar.ribbons().get(2).y() + bar.ribbons().get(2).h()));
    }

    @Test
    void theSelectedRibbonStandsFourPixelsFurtherOut() {
        BookTreeLayout.RibbonBar bar = BookTreeLayout.leftChapterRibbons(100, 0, 220, 5, 0, 2);
        BookTreeLayout.Ribbon selected = bar.ribbons().get(2);
        BookTreeLayout.Ribbon plain = bar.ribbons().get(1);
        assertEquals(BookTreeLayout.RIBBON_SELECTED_W, selected.w());
        assertEquals(BookTreeLayout.RIBBON_W, plain.w());
        assertEquals(BookTreeLayout.RIBBON_SELECTED_W - BookTreeLayout.RIBBON_W, plain.x() - selected.x());
        // both reach the same 2px into the book
        assertEquals(100 + BookTreeLayout.RIBBON_OVERLAP, selected.x() + selected.w());
        assertEquals(100 + BookTreeLayout.RIBBON_OVERLAP, plain.x() + plain.w());
    }

    @Test
    void twelveChaptersPageBetweenTwoArrows() {
        BookTreeLayout.RibbonBar first = BookTreeLayout.leftChapterRibbons(100, 0, 220, 12, 0, 0);
        assertTrue(first.paged());
        assertNotNull(first.upArrow());
        assertNotNull(first.downArrow());
        assertEquals(2, first.pages());
        assertEquals(7, first.perPage());
        assertEquals(7, first.ribbons().size());
        assertEquals(0, first.ribbons().get(0).index());
        assertEquals(16, first.upArrow().y());
        assertEquals(220 - 16 - BookTreeLayout.RIBBON_ARROW_H, first.downArrow().y());

        BookTreeLayout.RibbonBar second = BookTreeLayout.leftChapterRibbons(100, 0, 220, 12, 1, 0);
        assertEquals(1, second.page());
        assertEquals(5, second.ribbons().size());
        assertEquals(7, second.ribbons().get(0).index());

        // the selection changed: the page jumps to the one holding it, and only then
        assertEquals(1, BookTreeLayout.followTabPage(0, "ch-a", "ch-k", 10, first.perPage(), 12));
        assertEquals(0, BookTreeLayout.followTabPage(0, "ch-k", "ch-k", 10, first.perPage(), 12));
    }

    // ------------------------------------------------------------------ edge paths

    @Test
    void aLevelEdgeIsAStraightTrimmedLine() {
        BookTreeLayout.EdgePath path = BookTreeLayout.edgePath(0, 0, 10, 100, 0, 10);
        assertFalse(path.empty());
        assertEquals(2, path.points().size());
        assertEquals(12, path.points().get(0).x(), 1e-3);
        assertEquals(0, path.points().get(0).y(), 1e-3);
        assertEquals(100 - 13.5, path.points().get(1).x(), 1e-3);
        assertEquals(100 - 13.5, path.arrowTip().x(), 1e-3);
        assertEquals(0, path.arrowAngle(), 1e-6);
    }

    @Test
    void aPlumbEdgeIsAStraightTrimmedLine() {
        BookTreeLayout.EdgePath path = BookTreeLayout.edgePath(0, 0, 10, 0, 100, 10);
        assertEquals(2, path.points().size());
        assertEquals(12, path.points().get(0).y(), 1e-3);
        assertEquals(100 - 13.5, path.points().get(1).y(), 1e-3);
        assertEquals(Math.PI / 2, path.arrowAngle(), 1e-6);
    }

    @Test
    void aDiagonalEdgeIsASmoothSPlayingSixteenSteps() {
        BookTreeLayout.EdgePath path = BookTreeLayout.edgePath(0, 0, 10, 100, 50, 10);
        assertFalse(path.empty());
        assertTrue(path.points().size() >= 10, "the S keeps many of its sampled steps after trimming");
        double previous = Double.NEGATIVE_INFINITY;
        for (BookTreeLayout.Pt p : path.points()) {
            assertTrue(p.x() > previous, "the horizontal S moves forward monotonically");
            previous = p.x();
        }
        BookTreeLayout.Pt first = path.points().get(0);
        BookTreeLayout.Pt last = path.points().get(path.points().size() - 1);
        assertEquals(12, Math.hypot(first.x(), first.y()), 1e-3);
        assertEquals(13.5, Math.hypot(last.x() - 100, last.y() - 50), 1e-3);
        assertTrue(Math.cos(path.arrowAngle()) > 0.5, "the arrow points towards the second node");
        assertTrue(Math.sin(path.arrowAngle()) > 0, "and keeps the S's downward slant at the end");
    }

    @Test
    void aTallBranchLeavesAndArrivesPlumb() {
        BookTreeLayout.EdgePath path = BookTreeLayout.edgePath(0, 0, 10, 40, 200, 10);
        assertFalse(path.empty());
        BookTreeLayout.Pt first = path.points().get(0);
        assertTrue(Math.abs(first.x()) < 1, "the tall branch leaves plumb");
        assertEquals(12, Math.hypot(first.x(), first.y()), 1e-3);
        assertTrue(path.points().size() >= 10);
    }

    @Test
    void aSelfLoopDrawsNothing() {
        assertTrue(BookTreeLayout.edgePath(50, 50, 10, 50, 50, 10).empty());
        // overlapping nodes have no room for a line between the two frames either
        assertTrue(BookTreeLayout.edgePath(0, 0, 10, 15, 0, 10).empty());
    }

    @Test
    void fortyFiveDegreeBranchesAreVerticallySymmetric() {
        // Molta tier4-like: (0,0) -> (2.5, -2.5) and (0,0) -> (2.5, +2.5) at screen scale, even with sub-pixel ULP drift
        double d = 2.5 * BookTreeLayout.UNIT;
        BookTreeLayout.EdgePath up = BookTreeLayout.edgePath(0, 0, 10, d, -(d + 1e-4), 10);
        BookTreeLayout.EdgePath down = BookTreeLayout.edgePath(0, 0, 10, d, d, 10);
        assertFalse(up.empty());
        assertFalse(down.empty());
        assertEquals(up.points().size(), down.points().size());
        for (int i = 0; i < up.points().size(); i++) {
            assertEquals(up.points().get(i).x(), down.points().get(i).x(), 1e-3, "x symmetry at " + i);
            assertEquals(-up.points().get(i).y(), down.points().get(i).y(), 1e-3, "y symmetry at " + i);
        }
        assertEquals(up.arrowTip().x(), down.arrowTip().x(), 1e-3);
        assertEquals(-up.arrowTip().y(), down.arrowTip().y(), 1e-3);
        assertEquals(-up.arrowAngle(), down.arrowAngle(), 1e-3);
    }

    @Test
    void shortenTailTrimsPolylineByExactArcLength() {
        List<BookTreeLayout.Pt> line = List.of(new BookTreeLayout.Pt(0, 0), new BookTreeLayout.Pt(20, 0));
        List<BookTreeLayout.Pt> cut = BookTreeLayout.shortenTail(line, 4.5);
        assertEquals(2, cut.size());
        assertEquals(15.5, cut.get(1).x(), 1e-6);
        assertEquals(0, cut.get(1).y(), 1e-6);

        // across a corner: 10px right then 10px down, trim 12px -> stops at (8, 0)
        List<BookTreeLayout.Pt> bent = List.of(
                new BookTreeLayout.Pt(0, 0), new BookTreeLayout.Pt(10, 0), new BookTreeLayout.Pt(10, 10));
        List<BookTreeLayout.Pt> cutBent = BookTreeLayout.shortenTail(bent, 12.0);
        assertEquals(2, cutBent.size());
        assertEquals(8.0, cutBent.get(1).x(), 1e-6);
        assertEquals(0.0, cutBent.get(1).y(), 1e-6);

        assertTrue(BookTreeLayout.shortenTail(line, 25.0).isEmpty());
    }

    // ------------------------------------------------------------------ theme

    @Test
    void theThemeIsJudgedByBackgroundAgainstInk() {
        assertTrue(BookTreeLayout.isLightPaperTheme(0xFFEDE4D0, 0xFF3A3128), "paper: light sheet, dark ink");
        assertFalse(BookTreeLayout.isLightPaperTheme(0xFF141414, 0xFFDCDCDC), "forge: dark sheet, light ink");
        assertFalse(BookTreeLayout.isLightPaperTheme(0xFF1C1C1C, 0xFFF4F4F4));
    }

    // ------------------------------------------------------------------ tile halo distance field

    @Test
    void haloMaskDilatesNonConvexShapeUniformlyWithCleanBorder() {
        int n = 16;
        int pad = 6;
        float radius = 4f;
        boolean[] cross = new boolean[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                // a plus-shaped non-convex mask that touches every border of the 16x16 box
                cross[y * n + x] = (x >= 6 && x <= 9) || (y >= 6 && y <= 9);
            }
        }
        float[] halo = BookTreeLayout.haloMask(cross, n, pad, radius);
        int pn = n + pad * 2;
        assertEquals(pn * pn, halo.length);
        // inside stays 1, 1px outside an arm glows, and the concave corner glows too
        assertEquals(1f, halo[(pad + 7) * pn + (pad + 7)], 1e-6f);
        assertTrue(halo[(pad - 1) * pn + (pad + 7)] > 0.5f, "just outside top arm");
        assertTrue(halo[(pad + 5) * pn + (pad + 5)] > 0.3f, "inside concave notch");
        // the padded canvas border must stay strictly zero (no rectangular halo frame)
        for (int i = 0; i < pn; i++) {
            assertEquals(0f, halo[i], 1e-6f, "top border");
            assertEquals(0f, halo[(pn - 1) * pn + i], 1e-6f, "bottom border");
            assertEquals(0f, halo[i * pn], 1e-6f, "left border");
            assertEquals(0f, halo[i * pn + (pn - 1)], 1e-6f, "right border");
        }
    }

    @Test
    void haloMaskIsZeroForEmptyShape() {
        float[] halo = BookTreeLayout.haloMask(new boolean[8 * 8], 8, 4, 3f);
        for (float v : halo) {
            assertEquals(0f, v, 1e-6f);
        }
    }

    /** Fifteen nodes on the Molta chapter's grid: x 0..8 by steps of two, y -3.75/0/3.75. */
    private static List<BookTreeLayout.NodeBox> moltaLike() {
        List<BookTreeLayout.NodeBox> nodes = new ArrayList<>();
        int i = 0;
        for (double y = -3.75; y <= 3.75; y += 3.75) {
            for (double x = 0; x <= 8; x += 2) {
                nodes.add(node("n" + i++, x, y));
            }
        }
        assertEquals(15, nodes.size());
        return nodes;
    }
}
