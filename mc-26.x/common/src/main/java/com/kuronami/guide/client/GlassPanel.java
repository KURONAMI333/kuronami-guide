package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The glass panels of the screen's controls and navigation: the chapter list, the details sheet, the search
 * field, the zoom buttons and the minimap. Two variants, as Apple's:
 * <ul>
 *     <li>{@link Kind#REGULAR}: a translucent dark tint, so text on it stays legible. For the panels with text.</li>
 *     <li>{@link Kind#CLEAR}: a light translucent tint, sharp and see-through, for a small control over a busy
 *     picture (the minimap over the map).</li>
 * </ul>
 * The 26.x GUI pipeline extracts render state instead of drawing immediately, so there is no background copy to
 * blur or bend behind the panel the way the 1.21.1 framebuffer pass did; the glass here is the tint itself, drawn
 * as a rounded panel whose rim still catches a light from the top left and eases around the rim as the pointer
 * moves near it. All colours come from the palette.
 */
public final class GlassPanel {

    enum Kind { REGULAR, CLEAR }

    /** One place on the screen, kept so its rim light persists from one panel to the next. */
    static final class Slot {
        private Slot() {
        }
    }

    static final Slot RAIL = new Slot();
    static final Slot SHEET = new Slot();
    static final Slot SEARCH = new Slot();
    static final Slot ZOOM = new Slot();
    static final Slot MINIMAP = new Slot();
    static final Slot HEADER = new Slot();

    /** How far from the panel the pointer still pulls the light, in GUI pixels. */
    private static final double REACH = 48.0;
    /** Time constant of the light easing towards the pointer, in milliseconds. */
    private static final double LIGHT_MS = 90.0;

    private static final Map<Slot, double[]> RIMS = new IdentityHashMap<>();
    private static final Map<Slot, Long> RIM_AT = new IdentityHashMap<>();

    private GlassPanel() {
    }

    /** The glass is on unless the player turned it off; off draws the flat panels instead. */
    static boolean on() {
        // the pixel look keeps its edges in whole pixels; the glass softens and tints what is behind its rim
        return ClientConfig.glass() && !Ui.PIXEL;
    }

    /**
     * Draws the glass at {@code x, y, w, h} (GUI coordinates under the current pose, which may only translate)
     * with corner radius {@code radius}. Draw it after everything it floats over and before what sits on it.
     */
    static void render(GuiGraphicsExtractor g, Slot slot, Kind kind, int x, int y, int w, int h,
                       int radius, int mouseX, int mouseY) {
        if (w <= 2 || h <= 2) {
            return;
        }
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        int base = kind == Kind.CLEAR ? 0x4DFFFFFF : Ui.PANEL_TRANSLUCENT;
        fillRounded(g, x, y, w, h, r, base);

        double[] side = rimLight(slot, x, y, w, h, mouseX, mouseY);
        // the rim: one pixel inside the edge, lit per side, brighter towards the pointer and the top left
        int top = rimColor(side[0] + 0.18);
        int bottom = rimColor(side[1] + 0.05);
        int left = rimColor(side[2] + 0.10);
        int right = rimColor(side[3] + 0.05);
        int inset = Math.min(r, Math.max(1, Math.min(w, h) / 4));
        g.fill(x + inset, y, x + w - inset, y + 1, top);
        g.fill(x + inset, y + h - 1, x + w - inset, y + h, bottom);
        g.fill(x, y + inset, x + 1, y + h - inset, left);
        g.fill(x + w - 1, y + inset, x + w, y + h - inset, right);
    }

    /** Fills the rounded rect row by row: straight rows in one fill, corner rows inset by the circle. */
    private static void fillRounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.fill(x, y + r, x + w, y + h - r, color);
        for (int row = 0; row < r; row++) {
            double dy = r - 0.5 - row;
            int dx = (int) Math.ceil(r - Math.sqrt(Math.max(0.0, (double) r * r - dy * dy)));
            dx = Math.max(0, Math.min(r, dx));
            g.fill(x + dx, y + row, x + w - dx, y + row + 1, color);
            g.fill(x + dx, y + h - 1 - row, x + w - dx, y + h - row, color);
        }
    }

    /** White at an alpha driven by the side's light (0..1), from a faint sheen to an opaque glint. */
    private static int rimColor(double light) {
        int alpha = (int) Math.round(0x26 + 0xC9 * Math.max(0.0, Math.min(1.0, light)));
        return (alpha << 24) | 0xFFFFFF;
    }

    /**
     * One panel's rim light kept between frames: a brightness per side (top, bottom, left, right), eased towards
     * where the pointer is, so circling the pointer over a panel swings the light around the rim instead of
     * snapping the nearest side alight.
     */
    private static double[] rimLight(Slot slot, int x, int y, int w, int h, int mouseX, int mouseY) {
        double[] side = RIMS.computeIfAbsent(slot, k -> new double[4]);
        long now = Util.getMillis();
        Long at = RIM_AT.put(slot, now);
        if (at == null) {
            return side;
        }
        double cx = x + w / 2.0;
        double cy = y + h / 2.0;
        double dx = mouseX - cx;
        double dy = mouseY - cy;
        double dist = Math.hypot(dx, dy);
        double[] target = new double[4];
        if (dist > 1e-6 && dist <= Math.max(w, h) / 2.0 + REACH) {
            double ux = dx / dist;
            double uy = dy / dist;
            target[0] = Math.pow(Math.max(0.0, -uy), 3.0);
            target[1] = Math.pow(Math.max(0.0, uy), 3.0);
            target[2] = Math.pow(Math.max(0.0, -ux), 3.0);
            target[3] = Math.pow(Math.max(0.0, ux), 3.0);
        }
        double blend = 1.0 - Math.exp(-Math.max(0L, now - at) / LIGHT_MS);
        for (int i = 0; i < 4; i++) {
            side[i] += (target[i] - side[i]) * blend;
        }
        return side;
    }

    public static void release() {
    }
}
