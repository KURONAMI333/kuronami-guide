package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Wave X3A stand-in: the hold ring was drawn through the immediate vertex API the 26.x GUI pipeline no
 * longer exposes. Its reimplementation returns in a later wave; the hold logic itself is untouched.
 */
public final class GuideHoldHud {

    private GuideHoldHud() {
    }

    public static void tourPreview(int percent) {
    }

    public static void renderWorld(GuiGraphicsExtractor g) {
    }

    public static void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
    }

    static void renderAt(GuiGraphicsExtractor g, int cx, int cy, float progress) {
    }
}
