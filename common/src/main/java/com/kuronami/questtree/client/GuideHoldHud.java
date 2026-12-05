package com.kuronami.questtree.client;

import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * The guide key's hold ring: a small circle of ticks that fills while the key is down, so the player can see how much
 * is left before the page opens and read a cancelled hold as nothing. Drawn near the pointer in a screen and at the
 * middle of the screen over the world, always above what the screen or HUD drew that frame.
 */
public final class GuideHoldHud {

    /** Distance from the middle to the ticks, in GUI px. */
    private static final int RADIUS = 13;
    /** Ticks around the ring; the filled share of them is the hold's progress. */
    private static final int TICKS = 40;
    /** Above the screens' own overlays ({@code Tiles.OVERLAY_Z} and the confirm card). */
    private static final int Z = 600;

    private GuideHoldHud() {
    }

    /** The ring at the middle of the screen, for a hold over the world (never doubles up while a screen is open). */
    public static void renderWorld(GuiGraphics g) {
        if (Minecraft.getInstance().screen == null && ClientProgress.holdActive()) {
            render(g, g.guiWidth() / 2, g.guiHeight() / 2);
        }
    }

    /** The ring around the pointer, for a hold inside another screen (an inventory, the recipe viewer). */
    public static void renderScreen(GuiGraphics g, int mouseX, int mouseY) {
        if (ClientProgress.holdActive()) {
            render(g, mouseX, mouseY);
        }
    }

    private static void render(GuiGraphics g, int cx, int cy) {
        int margin = RADIUS + 4;
        int x = Mth.clamp(cx, margin, Math.max(margin, g.guiWidth() - margin));
        int y = Mth.clamp(cy, margin, Math.max(margin, g.guiHeight() - margin));
        float done = ClientProgress.holdProgress(Util.getMillis());
        int lit = Math.round(TICKS * done);
        g.pose().pushPose();
        g.pose().translate(0, 0, Z);
        for (int i = 0; i < TICKS; i++) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            // rotation 0 points at the top, so the ring fills clockwise from twelve o'clock
            g.pose().mulPose(Axis.ZP.rotationDegrees(i * (360f / TICKS)));
            g.fill(-1, -RADIUS - 1, 1, -RADIUS + 1, i < lit ? Ui.ACCENT : Ui.HAIRLINE);
            g.pose().popPose();
        }
        g.pose().popPose();
    }
}
