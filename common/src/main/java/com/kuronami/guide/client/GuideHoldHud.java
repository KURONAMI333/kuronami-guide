package com.kuronami.guide.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * The guide key's hold ring: a compact, thick circular gauge that sweeps clockwise while the key is held down, so the
 * player can read remaining hold time right beside the pointer or crosshair without covering the screen.
 */
public final class GuideHoldHud {

    /** Inner and outer radii of the gauge stroke, in GUI px (diameter 17px, stroke thickness 4px). */
    private static final float INNER_R = 4.5f;
    private static final float OUTER_R = 8.5f;
    /** Dark contrast halo around the ring so it stays crisp against bright sky, parchment, and dark stone alike. */
    private static final float BACK_PAD = 0.9f;
    /** Smooth arc subdivision; 48 wedges keep the circle seamless at every GUI scale. */
    private static final int SEGMENTS = 48;
    /** Above the screens' own overlays ({@code Tiles.OVERLAY_Z} and the confirm card). */
    private static final int Z = 600;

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
    public static void renderWorld(GuiGraphics g) {
        if (Minecraft.getInstance().screen == null) {
            if (tourProgress >= 0f) {
                renderAt(g, crosshairCenter(g.guiWidth()), crosshairCenter(g.guiHeight()), tourProgress);
            } else if (ClientProgress.holdActive()) {
                render(g, crosshairCenter(g.guiWidth()), crosshairCenter(g.guiHeight()));
            }
        }
    }

    /** The ring around the pointer, for a hold inside another screen (an inventory, the recipe viewer). */
    public static void renderScreen(GuiGraphics g, int mouseX, int mouseY) {
        if (ClientProgress.holdActive()) {
            render(g, mouseX, mouseY);
        }
    }

    private static void render(GuiGraphics g, float cx, float cy) {
        renderAt(g, cx, cy, ClientProgress.holdProgress(Util.getMillis()));
    }

    /** Draws the ring at a given progress (0..1); exposed package-private for visual tests. */
    static void renderAt(GuiGraphics g, int cx, int cy, float progress) {
        renderAt(g, cx + 0f, cy + 0f, progress);
    }

    /** Draws the ring at a given progress (0..1); exposed package-private for visual tests. */
    static void renderAt(GuiGraphics g, float cx, float cy, float progress) {
        int margin = (int) Math.ceil(OUTER_R + BACK_PAD) + 3;
        float x = Mth.clamp(cx, margin, Math.max(margin, g.guiWidth() - margin));
        float y = Mth.clamp(cy, margin, Math.max(margin, g.guiHeight() - margin));
        float done = Mth.clamp(progress, 0f, 1f);
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        Matrix4f pose = g.pose().last().pose();
        VertexConsumer buf = g.bufferSource().getBuffer(RenderType.gui());
        // Soft dark ring behind the track so both empty and filled arcs read cleanly over any world or UI surface
        drawArc(buf, pose, x, y, INNER_R - BACK_PAD, OUTER_R + BACK_PAD, 0f, 1f, BACK_COLOR);
        drawArc(buf, pose, x, y, INNER_R, OUTER_R, 0f, 1f, TRACK_COLOR);
        if (done > 0.001f) {
            drawArc(buf, pose, x, y, INNER_R, OUTER_R, 0f, done, FILL_COLOR);
        }
        g.flush();
        g.pose().popPose();
    }

    /** Draws a clockwise annular arc starting from twelve o'clock ({@code -PI/2}). */
    private static void drawArc(VertexConsumer buf, Matrix4f pose, float cx, float cy, float innerR, float outerR,
                                float fromTurn, float toTurn, int color) {
        float span = toTurn - fromTurn;
        if (span <= 0f) {
            return;
        }
        int steps = Math.max(1, (int) Math.ceil(SEGMENTS * span));
        float startRad = (float) (-Math.PI * 0.5 + fromTurn * Math.PI * 2.0);
        float sweepRad = (float) (span * Math.PI * 2.0);
        for (int i = 0; i < steps; i++) {
            float a0 = startRad + sweepRad * (i / (float) steps);
            float a1 = startRad + sweepRad * ((i + 1) / (float) steps);
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            // Counter-clockwise quad winding in screen Y-down space so it renders regardless of cull state
            buf.addVertex(pose, cx + c0 * outerR, cy + s0 * outerR, 0f).setColor(color);
            buf.addVertex(pose, cx + c0 * innerR, cy + s0 * innerR, 0f).setColor(color);
            buf.addVertex(pose, cx + c1 * innerR, cy + s1 * innerR, 0f).setColor(color);
            buf.addVertex(pose, cx + c1 * outerR, cy + s1 * outerR, 0f).setColor(color);
        }
    }
}
