package com.kuronami.guide.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

/**
 * Palette-backed drawing helpers for the scene layer row and materials card, shared by the page screen and the
 * reusable scene widget. The colours come from {@link Ui} and {@link Tiles}, so a resource pack recolours the
 * widget exactly like the page; the widget must not hard-code its own tones. Only plain ints and geometry cross
 * this boundary, so no screen-internal type leaks into the public widget API.
 */
public final class SceneControlsDraw {

    /** Padding inside the materials card, in GUI pixels. */
    public static final int CARD_PAD = 5;
    /** Height of one materials row, in GUI pixels. */
    public static final int CARD_ROW_H = 13;

    private SceneControlsDraw() {
    }

    /** Where the materials card sits over a scene frame and how many rows it shows. */
    public record MaterialsLayout(int cardX, int cardY, int cardW, int cardH, int cols, int show, int extra,
                                  int rows, int cellW, boolean extraRow, boolean fits) {
    }

    /**
     * Lays the materials card for {@code total} block kinds over a frame at {@code (x, y)} of width {@code w} and
     * height {@code fh}. Rows per column start at six, clamped to what the frame height can hold, then the shown
     * count shrinks until the card fits inside the frame; the "+N more" row is the last thing dropped, and a card
     * that still does not fit reports {@code fits} false instead of spilling past the frame.
     */
    public static MaterialsLayout materialsLayout(int total, int x, int y, int w, int fh) {
        int cols = w >= 170 ? 2 : 1;
        int cardW = Math.max(1, Math.min(Math.max(1, w - 8), cols == 2 ? 230 : 160));
        int cardX = x + Math.max(0, (w - cardW) / 2);
        int perCol = Math.min(6, Math.max(1, (fh - 14) / CARD_ROW_H));
        int show = Math.min(Math.max(0, total), cols * perCol);
        int extra;
        int rows;
        int cardH;
        boolean extraRow;
        while (true) {
            extra = total - show;
            extraRow = extra > 0;
            rows = showRows(show, cols) + (extraRow ? 1 : 0);
            cardH = CARD_PAD * 2 + rows * CARD_ROW_H;
            if (cardH <= fh - 4 || show == 0) {
                break;
            }
            show--;
        }
        if (cardH > fh - 4 && extraRow) {
            extraRow = false;
            rows = showRows(show, cols);
            cardH = CARD_PAD * 2 + rows * CARD_ROW_H;
        }
        boolean fits = cardH <= fh - 4;
        int cardY = y + Math.max(0, fh - cardH - 4);
        int cellW = Math.max(1, (cardW - CARD_PAD * 2) / cols);
        return new MaterialsLayout(cardX, cardY, cardW, cardH, cols, show, extra, rows, cellW, extraRow, fits);
    }

    private static int showRows(int show, int cols) {
        return show <= 0 ? 0 : (show + cols - 1) / cols;
    }

    /** How many of a stack's item the player carries (main inventory, off hand and armour). */
    public static int heldCount(ItemStack stack) {
        if (stack == null || stack.isEmpty() || Minecraft.getInstance() == null
                || Minecraft.getInstance().player == null) {
            return 0;
        }
        var inventory = Minecraft.getInstance().player.getInventory();
        int held = 0;
        for (ItemStack carried : inventory.items) {
            if (carried.is(stack.getItem())) {
                held += carried.getCount();
            }
        }
        if (inventory.offhand != null) {
            for (ItemStack carried : inventory.offhand) {
                if (carried.is(stack.getItem())) {
                    held += carried.getCount();
                }
            }
        }
        if (inventory.armor != null) {
            for (ItemStack carried : inventory.armor) {
                if (carried.is(stack.getItem())) {
                    held += carried.getCount();
                }
            }
        }
        return held;
    }

    /** The chip fill: selected while its panel is open, brighter under the pointer, the resting overlay otherwise. */
    public static int chipFill(boolean active, boolean over) {
        return active ? Ui.OVERLAY_2 : over ? Ui.OVERLAY_1 : Ui.OVERLAY_0;
    }

    /** The 1px edge around a chip or card. */
    public static int chipEdge() {
        return Ui.HAIRLINE;
    }

    /** The chip's words: dimmed while the button cannot act, bright while active or hovered, muted otherwise. */
    public static int chipText(boolean active, boolean over, boolean dimmed) {
        if (dimmed) {
            return Ui.DIM;
        }
        return active || over ? Ui.BRIGHT : Ui.MUTED;
    }

    /** The materials card's ground. */
    public static int panelFill() {
        return Ui.PANEL;
    }

    /** The "enough held" green. */
    public static int heldText() {
        return Tiles.GREEN_TEXT;
    }

    /** The main text tone. */
    public static int plainText() {
        return Ui.TEXT;
    }

    /** The supporting text tone. */
    public static int mutedText() {
        return Ui.MUTED;
    }

    /** A flat chip: its fill with 1px hairline edges on all four sides. */
    public static void chipFrame(GuiGraphics g, int x, int y, int w, int h, int fill) {
        if (g == null || w <= 0 || h <= 0) {
            return;
        }
        if ((fill >>> 24) != 0) {
            g.fill(x, y, x + w, y + h, fill);
        }
        hairlineFrame(g, x, y, w, h);
    }

    /** Only the 1px hairline edges, for a card whose ground arrives separately. */
    public static void hairlineFrame(GuiGraphics g, int x, int y, int w, int h) {
        if (g == null || w <= 0 || h <= 0) {
            return;
        }
        int edge = chipEdge();
        g.fill(x, y, x + w, y + 1, edge);
        g.fill(x, y + h - 1, x + w, y + h, edge);
        g.fill(x, y, x + 1, y + h, edge);
        g.fill(x + w - 1, y, x + w, y + h, edge);
    }

    /** A tile icon drawn centred in a chip-sized box, in the given ink: the bridge the scene widget crosses
     *  to reach {@link Tiles} without borrowing its package-private drawing. */
    public static void iconChip(GuiGraphics g, int x, int y, int size, String icon, int color) {
        if (g == null || size <= 0 || icon == null) {
            return;
        }
        Tiles.icon(g, icon, x + (size - 11) / 2f, y + (size - 11) / 2f, 11, color);
    }

    /** Whether a point sits inside a rectangle. */
    public static boolean contains(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }
}
