package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The frame's pure arithmetic: the rectangle on screen, the split navigation width and the decoration pulse. */
class FrameDrawLayoutTest {

    private static BookShell.FrameSpec frame(Float aspect, BookShell.SizeSpec width, BookShell.SizeSpec height,
                                             Integer navWidth, Float navShare) {
        return new BookShell.FrameSpec(null, null, width, height, aspect, navWidth, navShare,
                BookShell.PaddingSpec.EMPTY, BookShell.SurfaceSpec.EMPTY, List.of(),
                BookShell.ChromeSpec.EMPTY, null);
    }

    private static void assertOnScreen(GuidePageLayout.Rect r, int w, int h) {
        assertTrue(r.x() >= 0, "starts left of the screen: " + r);
        assertTrue(r.y() >= 0, "starts above the screen: " + r);
        assertTrue(r.right() <= w, "ends right of the screen: " + r);
        assertTrue(r.bottom() <= h, "ends below the screen: " + r);
        assertTrue(r.w() > 0 && r.h() > 0, "has no area: " + r);
    }

    @Test
    void aTallAspectFitsTheScreenWithItsRatio() {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(854, 480,
                frame(0.58f, BookShell.SizeSpec.EMPTY, BookShell.SizeSpec.EMPTY, null, null), false);
        assertOnScreen(r, 854, 480);
        assertEquals(0.58, r.w() / (double) r.h(), 0.02);
        assertTrue(r.h() > r.w(), "a tall frame is taller than wide: " + r);
    }

    @Test
    void aSquareAspectIsSquare() {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(854, 480,
                frame(1.0f, BookShell.SizeSpec.EMPTY, BookShell.SizeSpec.EMPTY, null, null), false);
        assertOnScreen(r, 854, 480);
        assertEquals(r.w(), r.h(), "a square frame has equal sides: " + r);
    }

    @Test
    void aWideAspectIsWiderThanTall() {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(854, 480,
                frame(1.6f, BookShell.SizeSpec.EMPTY, BookShell.SizeSpec.EMPTY, null, null), false);
        assertOnScreen(r, 854, 480);
        assertEquals(1.6, r.w() / (double) r.h(), 0.03);
        assertTrue(r.w() > r.h(), "a wide frame is wider than tall: " + r);
    }

    @Test
    void aTinyScreenStillHoldsTheFrame() {
        for (float aspect : new float[]{0.58f, 1.0f, 1.6f}) {
            for (int[] size : new int[][]{{60, 40}, {120, 60}, {40, 30}}) {
                GuidePageLayout.Rect r = FrameDraw.computeFrameRect(size[0], size[1],
                        frame(aspect, BookShell.SizeSpec.EMPTY, BookShell.SizeSpec.EMPTY, null, null), true);
                assertOnScreen(r, size[0], size[1]);
            }
        }
    }

    @Test
    void aSingleFrameWithNothingWrittenIsTheOldSheet() {
        GuidePageLayout.Measurer measurer = new SmallMeasurer();
        for (int[] size : new int[][]{{854, 480}, {960, 540}, {427, 240}}) {
            GuidePageLayout.Page page = GuidePageLayout.layout(size[0], size[1], false, false, "", "Title", "",
                    "Back", List.of(), 0, List.of(), List.of(), measurer);
            GuidePageLayout.Rect r = FrameDraw.computeFrameRect(size[0], size[1], BookShell.FrameSpec.EMPTY, false);
            assertEquals(page.sheet(), r, "the frame moved the sheet at " + size[0] + "x" + size[1]);
        }
    }

    @Test
    void aSplitFrameTakesItsShareAndKeepsItsMargins() {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(854, 480, BookShell.FrameSpec.EMPTY, true);
        assertOnScreen(r, 854, 480);
        assertEquals(560, r.w(), "the default share is capped at 560");
        assertEquals(Math.round(480 * FrameDraw.SPLIT_H_SHARE), r.h());
    }

    @Test
    void splitNavigationIsClampedToTheFrame() {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(854, 480, BookShell.FrameSpec.EMPTY, true);
        int nav = FrameDraw.splitNavWidth(r.w(), BookShell.FrameSpec.EMPTY);
        assertTrue(nav >= FrameDraw.SPLIT_NAV_MIN, "navigation narrower than its minimum: " + nav);
        assertTrue(nav <= r.w() / 2, "navigation wider than half the frame: " + nav);

        int written = FrameDraw.splitNavWidth(500, frame(null, BookShell.SizeSpec.EMPTY,
                BookShell.SizeSpec.EMPTY, 400, null));
        assertEquals(250, written, "a fixed width is clamped to half the frame");

        int shared = FrameDraw.splitNavWidth(500, frame(null, BookShell.SizeSpec.EMPTY,
                BookShell.SizeSpec.EMPTY, null, 0.5f));
        assertEquals(250, shared);

        int tiny = FrameDraw.splitNavWidth(100, BookShell.FrameSpec.EMPTY);
        assertTrue(tiny <= 50, "a tiny frame keeps its half: " + tiny);
        assertTrue(tiny >= 1, "navigation keeps some width: " + tiny);
    }

    @Test
    void aTinyScreenStillHoldsASplitFrame() {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(256, 160, BookShell.FrameSpec.EMPTY, true);
        assertTrue(r.w() <= 256, "split frame wider than the screen: " + r);
        assertTrue(r.h() <= 160, "split frame taller than the screen: " + r);
        assertOnScreen(r, 256, 160);
        int nav = FrameDraw.splitNavWidth(r.w(), BookShell.FrameSpec.EMPTY);
        assertTrue(nav >= 1 && nav < r.w(), "navigation leaves no page pane: " + nav);
    }

    @Test
    void thePulseStaysBetweenItsBounds() {
        for (double t : new double[]{0, 0.1, 0.37, 1.5, 10, 123.4}) {
            float a = FrameDraw.pulseAlpha(0.5f, 0.2f, 0.9f, t);
            assertTrue(a >= 0.2f && a <= 0.9f, "pulse out of range at " + t + ": " + a);
        }
        assertEquals(0.9f, FrameDraw.pulseAlpha(0f, 0.2f, 0.9f, 3.0), 1e-6);
        assertEquals(1f, FrameDraw.pulseAlpha(1f, 1f, 1f, 3.0), 1e-6);
    }

    /** A measurer that draws every character 6px wide and every line 10px tall at 1x. */
    private static final class SmallMeasurer implements GuidePageLayout.Measurer {
        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            return Math.round((text == null ? 0 : text.length()) * 6 * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return text == null || text.isEmpty() ? List.of() : List.of(text);
        }

        @Override
        public String display(FtbText.Token token) {
            return token == null ? "" : token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 0;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight,
                                              int maxWidth) {
            return new GuidePageLayout.Size(0, 0);
        }
    }
}
