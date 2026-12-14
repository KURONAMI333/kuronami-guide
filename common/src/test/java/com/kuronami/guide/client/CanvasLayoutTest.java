package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The canvas frame's slot arithmetic: placement, padding and the text templates, without a client. */
class CanvasLayoutTest {

    private static BookShell.SlotSpec slot(String anchor, BookShell.Coord x, BookShell.Coord y,
                                           BookShell.Coord w, BookShell.Coord h) {
        return new BookShell.SlotSpec(null, "body", x, y, w, h, anchor, BookShell.SurfaceSpec.EMPTY,
                BookShell.PaddingSpec.EMPTY, List.of(), null, 0, null, List.of(), Map.of());
    }

    private static final GuidePageLayout.Rect FRAME = new GuidePageLayout.Rect(100, 50, 200, 100);

    // ------------------------------------------------------------------ resolveSlot

    @Test
    void aFrameAnchoredSlotResolvesAgainstTheFrame() {
        GuidePageLayout.Rect r = CanvasLayout.resolveSlot(slot("frame",
                new BookShell.Coord(0.1f, true), new BookShell.Coord(0.5f, true),
                new BookShell.Coord(100f, false), new BookShell.Coord(0.25f, true)), FRAME, 400, 300);
        assertEquals(new GuidePageLayout.Rect(120, 100, 100, 25), r);
    }

    @Test
    void aScreenAnchoredSlotResolvesAgainstTheScreen() {
        GuidePageLayout.Rect r = CanvasLayout.resolveSlot(slot("screen",
                new BookShell.Coord(0.5f, true), new BookShell.Coord(0.25f, true),
                new BookShell.Coord(0.5f, true), new BookShell.Coord(50f, false)), FRAME, 400, 300);
        assertEquals(new GuidePageLayout.Rect(200, 75, 200, 50), r);
    }

    @Test
    void theSameSlotMovesWithItsAnchor() {
        BookShell.SlotSpec s = slot("frame", new BookShell.Coord(0.5f, true), BookShell.Coord.ZERO,
                new BookShell.Coord(0.5f, true), new BookShell.Coord(10f, false));
        GuidePageLayout.Rect onFrame = CanvasLayout.resolveSlot(s, FRAME, 400, 300);
        GuidePageLayout.Rect onScreen = CanvasLayout.resolveSlot(
                slot("screen", new BookShell.Coord(0.5f, true), BookShell.Coord.ZERO,
                        new BookShell.Coord(0.5f, true), new BookShell.Coord(10f, false)), FRAME, 400, 300);
        assertEquals(new GuidePageLayout.Rect(200, 50, 100, 10), onFrame);
        assertEquals(new GuidePageLayout.Rect(200, 0, 200, 10), onScreen);
    }

    @Test
    void aSlotPastTheEdgeIsClampedIntoTheScreen() {
        GuidePageLayout.Rect r = CanvasLayout.resolveSlot(slot("screen",
                new BookShell.Coord(500f, false), new BookShell.Coord(400f, false),
                new BookShell.Coord(80f, false), new BookShell.Coord(20f, false)), FRAME, 400, 300);
        assertEquals(new GuidePageLayout.Rect(400, 300, 0, 0), r);
    }

    @Test
    void aSlotCrossingTheEdgeIsCutAtIt() {
        GuidePageLayout.Rect r = CanvasLayout.resolveSlot(slot("screen",
                new BookShell.Coord(300f, false), new BookShell.Coord(250f, false),
                new BookShell.Coord(200f, false), new BookShell.Coord(200f, false)), FRAME, 400, 300);
        assertEquals(new GuidePageLayout.Rect(300, 250, 100, 50), r);
    }

    @Test
    void aSlotStartingOffTheLeftEdgeKeepsItsVisibleWidth() {
        GuidePageLayout.Rect frame = new GuidePageLayout.Rect(-10, -5, 200, 100);
        GuidePageLayout.Rect r = CanvasLayout.resolveSlot(slot("frame",
                BookShell.Coord.ZERO, BookShell.Coord.ZERO,
                new BookShell.Coord(100f, false), new BookShell.Coord(50f, false)), frame, 400, 300);
        assertEquals(new GuidePageLayout.Rect(0, 0, 90, 45), r);
    }

    @Test
    void everyResolvedSlotStaysInsideTheScreenWithNoNegativeSize() {
        for (BookShell.Coord c : List.of(BookShell.Coord.ZERO, new BookShell.Coord(0.5f, true),
                new BookShell.Coord(999f, false))) {
            for (String anchor : List.of("frame", "screen")) {
                GuidePageLayout.Rect r = CanvasLayout.resolveSlot(slot(anchor, c, c, c, c), FRAME, 320, 180);
                assertTrue(r.x() >= 0 && r.y() >= 0, "off the screen: " + r);
                assertTrue(r.right() <= 320 && r.bottom() <= 180, "past the screen: " + r);
                assertTrue(r.w() >= 0 && r.h() >= 0, "negative size: " + r);
            }
        }
    }

    // ------------------------------------------------------------------ innerRect

    @Test
    void paddingShrinksTheSlotOnEverySide() {
        GuidePageLayout.Rect inner = CanvasLayout.innerRect(new GuidePageLayout.Rect(10, 20, 100, 50),
                new BookShell.PaddingSpec(2, 4, 5, 10));
        assertEquals(new GuidePageLayout.Rect(15, 22, 85, 44), inner);
    }

    @Test
    void noPaddingKeepsTheSlotAsItIs() {
        GuidePageLayout.Rect outer = new GuidePageLayout.Rect(3, 4, 30, 20);
        assertEquals(outer, CanvasLayout.innerRect(outer, BookShell.PaddingSpec.EMPTY));
        assertEquals(outer, CanvasLayout.innerRect(outer, null));
    }

    @Test
    void paddingPastTheSlotStillLeavesOnePixel() {
        GuidePageLayout.Rect inner = CanvasLayout.innerRect(new GuidePageLayout.Rect(0, 0, 10, 8),
                new BookShell.PaddingSpec(64, 64, 64, 64));
        assertEquals(1, inner.w());
        assertEquals(1, inner.h());
        assertTrue(inner.x() >= 0 && inner.x() < 10, "content kept inside the slot: " + inner);
        assertTrue(inner.y() >= 0 && inner.y() < 8, "content kept inside the slot: " + inner);
    }

    // ------------------------------------------------------------------ expandTemplate

    @Test
    void everyPlaceholderIsFilled() {
        assertEquals("A / B / C at 06:00",
                CanvasLayout.expandTemplate("{book} / {chapter} / {title} at {time}", "A", "B", "C", 0L));
    }

    @Test
    void theClockFollowsMinecraftsDay() {
        // dayTime 0 is sunrise, 6000 noon, 12000 dusk, 18000 midnight
        assertEquals("06:00", CanvasLayout.clock(0L));
        assertEquals("12:00", CanvasLayout.clock(6000L));
        assertEquals("18:00", CanvasLayout.clock(12000L));
        assertEquals("00:00", CanvasLayout.clock(18000L));
        // a saved world's time keeps counting past one day: it reads as its remainder
        assertEquals("06:00", CanvasLayout.clock(24000L));
        assertEquals("12:00", CanvasLayout.clock(30000L));
        assertEquals("06:15", CanvasLayout.clock(250L));
    }

    @Test
    void aNullPartReadsAsEmptyAndUnknownPlaceholdersStay() {
        assertEquals("", CanvasLayout.expandTemplate(null, "A", "B", "C", 0L));
        assertEquals("A {unknown}", CanvasLayout.expandTemplate("{book} {chapter}{unknown}", "A", null, null, 0L));
    }
}
