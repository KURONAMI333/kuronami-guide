package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * The state wording, colours and marks the recipe viewers share. A viewer entry is drawn on JEI's, EMI's or REI's own
 * panel, so the text colours here are the standard light-panel greys rather than the book's palette: the book's light
 * text vanished on those panels (2026-10-23), and a dark viewer theme is the viewer's own to colour.
 */
public final class QuestViewerStyle {

    /** Body text on a light viewer panel: vanilla/JEI's standard dark grey. */
    private static final int TEXT = 0xFF404040;
    /** Supporting text (a chapter, a table id, a remainder count), one step below {@link #TEXT}. */
    private static final int DIM = 0xFF666666;
    /** A title that opens something: a calm blue, darker while hovered so the press reads. */
    private static final int LINK = 0xFF2B4C7E;
    private static final int LINK_HOVER = 0xFF1A5296;

    private QuestViewerStyle() {
    }

    public static Component stateLabel(ProgressRules.State state) {
        return switch (state) {
            case DONE, CLAIM -> Component.translatable("kuronami_guide.viewer.state.done");
            case LOCKED, EXCLUDED -> Component.translatable("kuronami_guide.viewer.state.locked");
            default -> Component.translatable("kuronami_guide.viewer.state.open");
        };
    }

    public static int stateColor(ProgressRules.State state) {
        return switch (state) {
            case DONE, CLAIM -> Tiles.GREEN_SETTLED;
            case PROGRESS -> Tiles.GREEN;
            case LOCKED, EXCLUDED -> Tiles.TILE_LOCKED;
            default -> Tiles.GREY;
        };
    }

    /** The state label's own colour: settled green, in-progress blue, quiet grey when closed, plain text otherwise. */
    public static int stateTextColor(ProgressRules.State state) {
        return switch (state) {
            case DONE, CLAIM -> 0xFF2D6E32;
            case PROGRESS -> 0xFF2B5B84;
            case LOCKED, EXCLUDED -> 0xFF707070;
            default -> TEXT;
        };
    }

    public static int textColor() {
        return TEXT;
    }

    public static int dimColor() {
        return DIM;
    }

    /** A title that opens a screen: the resting link blue, or a darker one under the pointer. */
    public static int linkColor(boolean hovered) {
        return hovered ? LINK_HOVER : LINK;
    }

    /** A small tinted dot before the state label. */
    public static void mark(GuiGraphics graphics, ProgressRules.State state, float x, float y, float size) {
        RenderSystem.enableBlend();
        Tiles.icon(graphics, "dot", x, y, size, stateColor(state));
    }

    /** A vanilla-style 2px groove separator: a dark upper line and a light lower line on a light panel. */
    public static void groove(GuiGraphics graphics, int x, int y, int w) {
        graphics.fill(x, y, x + w, y + 1, 0xFF9E9E9E);
        graphics.fill(x, y + 1, x + w, y + 2, 0xFFE8E8E8);
    }
}
