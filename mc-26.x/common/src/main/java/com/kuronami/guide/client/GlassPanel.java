package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Wave X3A stand-in: the glass blur needs the framebuffer blit the 26.x GUI pipeline no longer exposes, so
 * the panels draw nothing here and callers fall back to their flat fills. The real glass returns with the
 * render-pearl reimplementation in a later wave.
 */
public final class GlassPanel {

    enum Kind { REGULAR, CLEAR }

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

    private GlassPanel() {
    }

    static boolean on() {
        return false;
    }

    static void render(GuiGraphicsExtractor g, Slot slot, Kind kind, int x, int y, int w, int h,
                       int radius, int mouseX, int mouseY) {
    }

    public static void release() {
    }
}
