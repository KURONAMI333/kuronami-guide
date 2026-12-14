package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A page laid out inside a given sheet: the same page as before, and everything inside the sheet. */
class SplitLayoutTest {

    private static final int CHAR = 6;

    private static GuidePageLayout.Page layout(int w, int h, List<PageDoc.Block> blocks) {
        return GuidePageLayout.layout(w, h, true, true, "Machines", "The Steam Press", "A press that steams",
                "Back (Esc)", blocks, 0, List.of(), List.of(), new Fake());
    }

    private static GuidePageLayout.Page layoutIn(GuidePageLayout.Rect sheet, BookShell.PaddingSpec pad,
                                                 List<PageDoc.Block> blocks) {
        return GuidePageLayout.layoutIn(sheet, pad, true, true, "Machines", "The Steam Press", "A press that steams",
                "Back (Esc)", blocks, 0, List.of(), List.of(), new Fake(), false, List.of(), null, null, true);
    }

    private static List<PageDoc.Block> blocks() {
        List<PageDoc.Block> blocks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            blocks.add(new PageDoc.Paragraph(List.of(FtbText.Token.text(
                    "A long line of prose that should wrap several times inside a narrow column, line " + i + ".")),
                    false));
        }
        return blocks;
    }

    @Test
    void layingOutInTheOldSheetIsTheOldPage() {
        for (int[] size : new int[][]{{854, 480}, {960, 540}, {427, 240}, {320, 240}}) {
            GuidePageLayout.Page old = layout(size[0], size[1], blocks());
            GuidePageLayout.Page same = layoutIn(old.sheet(), BookShell.PaddingSpec.EMPTY, blocks());
            assertEquals(old, same, "layoutIn changed the page at " + size[0] + "x" + size[1]);
        }
    }

    @Test
    void aSplitSheetIsFullyHeld() {
        BookShell.FrameSpec frame = new BookShell.FrameSpec(null, "split", BookShell.SizeSpec.EMPTY,
                BookShell.SizeSpec.EMPTY, null, null, null, BookShell.PaddingSpec.EMPTY,
                BookShell.SurfaceSpec.EMPTY, List.of(), BookShell.ChromeSpec.EMPTY, null);
        GuidePageLayout.Rect sheet = FrameDraw.computeFrameRect(854, 480, frame, true);
        GuidePageLayout.Page page = layoutIn(sheet, new BookShell.PaddingSpec(10, 10, 12, 12), blocks());

        assertEquals(sheet, page.sheet(), "the page moved off the sheet it was given");
        assertTrue(page.contentX() >= sheet.x(), "content starts left of the sheet");
        assertTrue(page.contentW() > 0, "content has no width");
        assertTrue(page.contentBottom() > page.contentTop(), "the body has no height");
        assertTrue(page.header().back().right() <= sheet.right(), "the header runs past the sheet");
        assertTrue(page.contentX() + page.contentW() <= sheet.right(), "the content column runs past the sheet");
    }

    @Test
    void writtenMarginsAreHonoured() {
        GuidePageLayout.Rect sheet = new GuidePageLayout.Rect(100, 50, 400, 400);
        GuidePageLayout.Page page = layoutIn(sheet, new BookShell.PaddingSpec(6, 8, 10, 20), blocks());
        assertEquals(10, page.padX());
        assertEquals(6, page.padTop());
        assertEquals(sheet.x() + 10, page.contentX());
        assertEquals(sheet.y() + sheet.h() - 8, page.contentBottom());
        assertEquals(400 - 10 - 20, page.contentW());
    }

    @Test
    void aNarrowSheetKeepsTheContentInside() {
        GuidePageLayout.Rect sheet = new GuidePageLayout.Rect(10, 10, 96, 120);
        GuidePageLayout.Page page = layoutIn(sheet, BookShell.PaddingSpec.EMPTY, blocks());
        assertEquals(sheet, page.sheet());
        assertTrue(page.contentW() > 0, "content has no width");
        assertTrue(page.contentX() >= sheet.x(), "content starts left of the sheet");
        assertTrue(page.contentX() + page.contentW() <= sheet.right(), "the content column runs past the sheet");
    }

    /** A measurer that draws every character 6px wide and every line 10px tall at 1x. */
    private static final class Fake implements GuidePageLayout.Measurer {
        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            return Math.round((text == null ? 0 : text.length()) * CHAR * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            List<String> out = new ArrayList<>();
            if (text == null || text.isEmpty()) {
                return out;
            }
            int per = Math.max(1, Math.round(CHAR * scale));
            int room = Math.max(per, firstWidth);
            StringBuilder line = new StringBuilder();
            int used = 0;
            for (String word : text.split(" ")) {
                int wordW = word.length() * per;
                if (used > 0 && used + per + wordW > room) {
                    out.add(line.toString());
                    line.setLength(0);
                    used = 0;
                    room = Math.max(per, width);
                }
                if (used > 0) {
                    line.append(' ');
                    used += per;
                }
                line.append(word);
                used += wordW;
            }
            if (line.length() > 0) {
                out.add(line.toString());
            }
            return out;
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
