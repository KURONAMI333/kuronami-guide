package com.kuronami.guide.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The small {@code < 1/N >} row under a carousel (recipe embeds, image albums), shared by the page screen's blocks
 * and the reusable widgets so both draw and hit the same buttons. Coordinates are GUI pixels.
 */
public final class GuideCarousel {

    /** How tall the carousel row is, under the drawing it belongs to. */
    public static final int PAGER_H = 16;
    private static final int BUTTON_W = 16;
    private static final int BUTTON_H = 14;
    private static final int GAP = 4;

    private GuideCarousel() {
    }

    /**
     * Draws the row centred in {@code x .. x+w} at {@code y} and returns its two button rectangles as
     * {@code {prev, next}}, each {@code {x, y, w, h}}; a single candidate draws nothing and returns null.
     * {@code shown} is the 1-based number of the candidate on screen.
     */
    public static int[][] drawPager(GuiGraphicsExtractor g, Font font, int x, int y, int w, int shown, int count,
                                    int mouseX, int mouseY) {
        if (count < 2) {
            return null;
        }
        String counter = shown + "/" + count;
        int counterW = font.width(counter) + 2;
        int totalW = BUTTON_W + GAP + counterW + GAP + BUTTON_W;
        int px = x + Math.max(0, (w - totalW) / 2);
        int py = y + 1;
        int[] prev = {px, py, BUTTON_W, BUTTON_H};
        int[] next = {px + BUTTON_W + GAP + counterW + GAP, py, BUTTON_W, BUTTON_H};
        button(g, font, "<", prev, mouseX, mouseY);
        button(g, font, ">", next, mouseX, mouseY);
        int counterX = prev[0] + prev[2] + GAP;
        Ui.text(g, font, counter, counterX + (counterW - font.width(counter)) / 2, py + 3, Ui.DIM);
        return new int[][] {prev, next};
    }

    private static void button(GuiGraphicsExtractor g, Font font, String glyph, int[] r, int mouseX, int mouseY) {
        boolean over = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3];
        if (over) {
            Ui.surface(g, r[0], r[1], r[2], r[3], Ui.R2, Ui.OVERLAY_1);
        }
        int glyphW = font.width(glyph);
        Ui.text(g, font, glyph, r[0] + (r[2] - glyphW) / 2, r[1] + (r[3] - 8) / 2, over ? Ui.BRIGHT : Ui.MUTED);
    }
}
