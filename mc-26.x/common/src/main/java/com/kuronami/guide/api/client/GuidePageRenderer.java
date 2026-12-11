package com.kuronami.guide.api.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * One whole guide page that another mod draws itself, instead of the book's own body text. Register it once on the
 * client with {@link GuideClientApi#registerPageRenderer}; a node (or a page head) then names the id in its
 * {@code page_type} (see {@link PageRenderContext}), and the page screen draws, presses and keys through here
 * while the book keeps its header, bookmarks and close button.
 * <p>
 * When no renderer is registered under the id, or this renderer throws, the page draws its ordinary body text, so
 * a missing or broken addon never leaves a blank page. The first failure of one renderer type is logged once.
 */
public interface GuidePageRenderer {

    /**
     * Draws the whole page body inside {@code context}'s rectangle, under the page's scissor, at screen mouse
     * coordinates ({@code mouseX}/{@code mouseY} are in the same space the renderer draws in, so a spread book's
     * pressed mouse agrees with the page it drew).
     */
    void render(GuiGraphicsExtractor graphics, PageRenderContext context, int mouseX, int mouseY, float partialTick);

    /** A press landed on the page at screen {@code x}/{@code y}. Return true when the renderer took it. */
    default boolean mouseClicked(PageRenderContext context, double x, double y, int button) {
        return false;
    }

    /** A drag moved over the page. Return true when the renderer took it. */
    default boolean mouseDragged(PageRenderContext context, double mouseX, double mouseY, int button,
                                 double dragX, double dragY) {
        return false;
    }

    /** A press was released over the page. Return true when the renderer took it. */
    default boolean mouseReleased(PageRenderContext context, double mouseX, double mouseY, int button) {
        return false;
    }

    /** The wheel turned over the page. Return true when the renderer took it. */
    default boolean mouseScrolled(PageRenderContext context, double mouseX, double mouseY, double deltaX,
                                  double deltaY) {
        return false;
    }

    /** A key was pressed while the page was open. Return true when the renderer took it. */
    default boolean keyPressed(PageRenderContext context, int keyCode, int scanCode, int modifiers) {
        return false;
    }
}
