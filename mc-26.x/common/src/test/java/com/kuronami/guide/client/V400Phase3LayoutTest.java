package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-Java regression tests for v4.0.0 Phase 3 (book_tree zoom cap + library independent search row). */
class V400Phase3LayoutTest {

    @Test
    void bookTreeMaxFitZoomIsRaisedTo165ForBranchingTrees() {
        assertEquals(1.65, BookTreeLayout.MAX_FIT_ZOOM, 1e-6);
        List<BookTreeLayout.NodeBox> fourCol = List.of(
                new BookTreeLayout.NodeBox("a", 0, 0, 1, "square"),
                new BookTreeLayout.NodeBox("b", 2.5, -1, 1, "square"),
                new BookTreeLayout.NodeBox("c", 2.5, 1, 1, "square"),
                new BookTreeLayout.NodeBox("d", 5, 0, 1, "square")
        );
        BookTreeLayout.Camera cam = BookTreeLayout.fit(fourCol, 420, 220, 20);
        assertTrue(cam.zoom() > 1.25 && cam.zoom() <= 1.65,
                "4-col branching tree should zoom up crisply within [1.25, 1.65]: " + cam.zoom());
    }

    @Test
    void librarySearchBarSitsOnIndependentRowAlignedToGridXWithoutTitleCollision() {
        List<BookLibraryLayout.BookSpec> sevenBooks = List.of(
                new BookLibraryLayout.BookSpec("p:b1", false, "Core", true, true),
                new BookLibraryLayout.BookSpec("p:b2", false, "Core", true, false),
                new BookLibraryLayout.BookSpec("p:b3", false, "Core", true, false),
                new BookLibraryLayout.BookSpec("p:b4", false, "Extra", true, false),
                new BookLibraryLayout.BookSpec("p:b5", false, "Extra", true, false),
                new BookLibraryLayout.BookSpec("p:b6", false, "Extra", true, false),
                new BookLibraryLayout.BookSpec("p:b7", false, "Extra", true, false)
        );
        for (int[] vp : new int[][]{{569, 320}, {427, 240}, {640, 360}}) {
            BookLibraryLayout.Plan plan = BookLibraryLayout.layout(vp[0], vp[1], true, true, sevenBooks);
            GuidePageLayout.Rect sb = plan.searchButton();
            assertEquals(plan.gridX(), sb.x(), "Search bar must align with gridX at " + vp[0] + "x" + vp[1]);
            assertEquals(Math.min(plan.gridW(), BookLibraryLayout.SEARCH_BAR_MAX_W), sb.w());
            assertEquals(BookLibraryLayout.SEARCH_BAR_H, sb.h());
            // Title (y=10) + subtitle (y=23..32) stay completely above search bar (y=36)
            assertTrue(sb.y() >= 34, "Search bar must sit below subtitle band: y=" + sb.y());
            assertTrue(sb.bottom() < plan.viewTop(), "Search bar must sit above scrollable card grid");
        }
    }
}
