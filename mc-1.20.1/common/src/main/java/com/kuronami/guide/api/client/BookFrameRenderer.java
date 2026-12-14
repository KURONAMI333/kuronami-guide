package com.kuronami.guide.api.client;

/**
 * A book frame another mod draws itself, around and under the page. Register it once on the client with
 * {@link GuideClientApi#registerFrameRenderer}, and a book names the id in its {@code frame.renderer}.
 * <p>
 * The book still lays out and draws its page; this only adds what a pack cannot express as a picture: a backdrop
 * under everything, a frame of its own instead of the book's surface, decoration over the content, and presses on
 * that decoration.
 * <p>
 * When this renderer throws, the draw is dropped (the book's own frame is drawn instead) and the renderer is not
 * asked again for the rest of the session; the first failure is logged once.
 */
public interface BookFrameRenderer {

    /** Draws under the book: after the world blur and scrim, before the frame and the page. */
    default void renderBackdrop(FrameRenderContext context) {
    }

    /**
     * Draws the frame itself. Return true when it drew one: the book then skips its own surface. Return false (or
     * throw) and the book draws its surface as usual.
     */
    default boolean renderFrame(FrameRenderContext context) {
        return false;
    }

    /** Draws over the page content, inside the frame's scissor. */
    default void renderForeground(FrameRenderContext context) {
    }

    /**
     * A press landed at screen {@code mouseX}/{@code mouseY}. Return true when the renderer took it. The context
     * carries no drawing surface here: {@link FrameRenderContext#graphics()} is null on a press.
     */
    default boolean mouseClicked(FrameRenderContext context, double mouseX, double mouseY, int button) {
        return false;
    }
}
