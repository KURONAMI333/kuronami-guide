package com.kuronami.guide.api.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * One frame draw, handed to a {@link BookFrameRenderer}: where the frame is on screen, which book and layout it
 * belongs to, where the mouse is and how long the screen has been open. Everything is in screen (GUI) coordinates,
 * so a renderer draws where it reads and a press agrees with what it drew.
 *
 * @param graphics      the screen's drawing surface; null on a press ({@code mouseClicked}), where nothing is drawn
 * @param bookId        the book being read, or null when the page is not inside a book
 * @param layout        the frame layout in use: {@code single}, {@code spread} or {@code split}
 * @param screenKind    which screen asked: {@code page} for the page screen, {@code index} for the spread index
 * @param screenWidth   the whole GUI width
 * @param screenHeight  the whole GUI height
 * @param frameX        the frame's left
 * @param frameY        the frame's top
 * @param frameW        the frame's width
 * @param frameH        the frame's height
 * @param mouseX        the mouse's GUI x
 * @param mouseY        the mouse's GUI y
 * @param partialTick   the render partial tick
 * @param elapsedSeconds seconds since the screen opened, for drift and pulse
 */
public record FrameRenderContext(GuiGraphicsExtractor graphics, String bookId, String layout, String screenKind,
                                 int screenWidth, int screenHeight, int frameX, int frameY, int frameW, int frameH,
                                 int mouseX, int mouseY, float partialTick, double elapsedSeconds) {

    public FrameRenderContext {
        bookId = bookId == null ? "" : bookId;
        layout = layout == null ? "single" : layout;
        screenKind = screenKind == null ? "page" : screenKind;
        frameW = Math.max(0, frameW);
        frameH = Math.max(0, frameH);
        elapsedSeconds = Double.isFinite(elapsedSeconds) ? Math.max(0, elapsedSeconds) : 0;
    }

    /** The frame's right edge. */
    public int frameRight() {
        return frameX + frameW;
    }

    /** The frame's bottom edge. */
    public int frameBottom() {
        return frameY + frameH;
    }

    /** Whether a GUI point is inside the frame. */
    public boolean insideFrame(int x, int y) {
        return x >= frameX && x < frameX + frameW && y >= frameY && y < frameY + frameH;
    }
}
