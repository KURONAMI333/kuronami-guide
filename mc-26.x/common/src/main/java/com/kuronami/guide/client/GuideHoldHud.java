package com.kuronami.guide.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;

/**
 * The guide key's hold ring: a compact, thick circular gauge that sweeps clockwise while the key is held down, so the
 * player can read remaining hold time right beside the pointer or crosshair without covering the screen.
 * <p>
 * 26.x extracts GUI render state instead of drawing vertices immediately, so the ring is filled pixel by pixel:
 * each GUI pixel inside the ring's bounds takes the halo, track or fill colour its radius and angle ask for.
 */
public final class GuideHoldHud {

    /** Inner and outer radii of the gauge stroke, in GUI px (diameter 17px, stroke thickness 4px). */
    private static final float INNER_R = 4.5f;
    private static final float OUTER_R = 8.5f;
    /** Dark contrast halo around the ring so it stays crisp against bright sky, parchment, and dark stone alike. */
    private static final float BACK_PAD = 0.9f;

    private static final int BACK_COLOR = 0xA8121212;
    private static final int TRACK_COLOR = 0x48FFFFFF;
    private static final int FILL_COLOR = 0xFFF4F4F4;
    /** Dev tour only: fixed hold progress (0..1) to capture the ring without holding a physical key, or negative when off. */
    private static float tourProgress = -1f;

    private GuideHoldHud() {
    }

    /** Dev tour only: pins the world ring at {@code percent} (0..100), or clears the preview when negative. */
    public static void tourPreview(int percent) {
        tourProgress = percent < 0 ? -1f : Math.min(100, percent) / 100f;
    }

    static float crosshairCenter(int size) { return ((size - 15) / 2) + 7.5f; }

    /** The ring at the middle of the screen, for a hold over the world (never doubles up while a screen is open). */
    public static void renderWorld(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && GuiCompat.screen(mc) == null) {
            if (tourProgress >= 0f) {
                renderAt(g, crosshairCenter(g.guiWidth()), crosshairCenter(g.guiHeight()), tourProgress);
            } else if (ClientProgress.holdActive()) {
                render(g, crosshairCenter(g.guiWidth()), crosshairCenter(g.guiHeight()));
            }
        }
    }

    /** The ring around the pointer, for a hold inside another screen (an inventory, the recipe viewer). */
    public static void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (ClientProgress.holdActive()) {
            render(g, mouseX, mouseY);
        }
    }

    private static void render(GuiGraphicsExtractor g, float cx, float cy) {
        renderAt(g, cx, cy, ClientProgress.holdProgress(Util.getMillis()));
    }

    /** Draws the ring at a given progress (0..1); exposed package-private for visual tests. */
    static void renderAt(GuiGraphicsExtractor g, int cx, int cy, float progress) {
        renderAt(g, cx + 0f, cy + 0f, progress);
    }

    /** Draws the ring at a given progress (0..1); exposed package-private for visual tests. */
    static void renderAt(GuiGraphicsExtractor g, float cx, float cy, float progress) {
        int margin = (int) Math.ceil(OUTER_R + BACK_PAD) + 3;
        float x = Math.max(margin, Math.min(cx, Math.max(margin, g.guiWidth() - margin)));
        float y = Math.max(margin, Math.min(cy, Math.max(margin, g.guiHeight() - margin)));
        float done = Math.max(0f, Math.min(progress, 1f));
        int reach = (int) Math.ceil(OUTER_R + BACK_PAD);
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        for (int py = iy - reach; py <= iy + reach; py++) {
            for (int px = ix - reach; px <= ix + reach; px++) {
                double dx = px + 0.5 - x;
                double dy = py + 0.5 - y;
                double r = Math.hypot(dx, dy);
                int color;
                if (r >= INNER_R && r <= OUTER_R) {
                    // clockwise from twelve o'clock, as the swept vertex arc drew it
                    double turn = (Math.atan2(dy, dx) + Math.PI / 2.0) / (Math.PI * 2.0);
                    turn -= Math.floor(turn);
                    color = turn <= done ? FILL_COLOR : TRACK_COLOR;
                } else if (r >= INNER_R - BACK_PAD && r <= OUTER_R + BACK_PAD) {
                    color = BACK_COLOR;
                } else {
                    continue;
                }
                g.fill(px, py, px + 1, py + 1, color);
            }
        }
    }
}
