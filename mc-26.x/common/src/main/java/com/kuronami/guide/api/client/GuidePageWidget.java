package com.kuronami.guide.api.client;

import com.kuronami.guide.client.GuidePageView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.function.Consumer;

/**
 * One entry's guide page as a reusable widget: the same title band, body, scenes, recipe embeds, page pieces,
 * scrolling and tooltips the page screen shows, laid out inside any rectangle and drawn without a screen of its
 * own. It is the page screen's own layout engine wrapped ({@link GuidePageView}), so a canvas book, a split pane or
 * an overlay draws a page exactly as the standard screen would.
 * <h2>Making one</h2>
 * {@link #forEntry(String)} takes a node key ({@code <chapter id>/<node id>}). The page is read lazily, so a widget
 * built before the guide data arrived draws once it has. {@link #setEntry} points it at another entry.
 * <h2>Options</h2>
 * {@link #excludeKinds} drops block kinds from the body ({@code "scene"}, {@code "embed"}, {@code "part"},
 * {@code "image"}, {@code "items"}, ...), which is how a canvas book puts the 3D scene or the recipe in its own
 * slot instead of the text column. {@link #showHeader}, {@link #showTasks} and {@link #showFooter} turn the title
 * band, quest-card blocks and related-entries footer off.
 * <h2>Using one</h2>
 * Call {@link #render} each frame and pass the pointer events through the {@code mouse*} methods: presses on links,
 * scenes, recipe carousels and pieces are taken inside the rectangle, the wheel scrolls the body. A link to
 * another entry does not open a screen by itself; it is handed to the consumer set with {@link #onNavigate}, so the
 * host decides where it goes.
 * <h2>Loading</h2>
 * Client only: nothing on a dedicated server refers to this class.
 */
public final class GuidePageWidget {

    private final GuidePageView view;

    private GuidePageWidget(@Nullable String nodeKey) {
        this.view = new GuidePageView(nodeKey);
    }

    /** A widget over one entry's page. */
    public static GuidePageWidget forEntry(@Nullable String nodeKey) {
        return new GuidePageWidget(nodeKey);
    }

    /** Points the widget at another entry, dropping the old layout and scroll. */
    public GuidePageWidget setEntry(@Nullable String nodeKey) {
        view.setEntry(nodeKey);
        return this;
    }

    /** Leaves blocks of these kinds out of the body ({@code "scene"}, {@code "embed"}, ...); null clears them. */
    public GuidePageWidget excludeKinds(@Nullable Set<String> kinds) {
        view.excludeKinds(kinds);
        return this;
    }

    /** Whether the title band is drawn (default true). */
    public GuidePageWidget showHeader(boolean show) {
        view.showHeader(show);
        return this;
    }

    /** Whether quest-card blocks are drawn (default true). */
    public GuidePageWidget showTasks(boolean show) {
        view.showTasks(show);
        return this;
    }

    /** Whether the related-entries footer is drawn (default true). */
    public GuidePageWidget showFooter(boolean show) {
        view.showFooter(show);
        return this;
    }

    /** Where a link to another entry goes; null clears it. */
    public GuidePageWidget onNavigate(@Nullable Consumer<String> consumer) {
        view.onNavigate(consumer);
        return this;
    }

    /** Whether the entry is in the synced guide data, so there is something to draw. */
    public boolean isAvailable() {
        return view.isAvailable();
    }

    /** Draws the page into {@code x, y, w, h}; the pointer position lights hovers and opens tooltips. */
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        view.render(g, x, y, w, h, mouseX, mouseY, partialTick);
    }

    /** Whether tooltips are held for {@link #renderTooltips} (a host drawing under a scissor) instead of drawn now. */
    public GuidePageWidget setDeferTooltips(boolean defer) {
        view.setDeferTooltips(defer);
        return this;
    }

    /** Whether the widget asks for its page's part data itself; a host that aggregates every slot turns this off. */
    public GuidePageWidget requestPartsItself(boolean request) {
        view.requestPartsItself(request);
        return this;
    }

    /** Draws the tooltip the last {@link #render} held back, above the host's scissor. */
    public void renderTooltips(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        view.renderTooltips(g, mouseX, mouseY);
    }

    /** Offers a press inside the page; whether it was taken (link, scene, recipe, piece, scrollbar). */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return view.mouseClicked(mouseX, mouseY, button);
    }

    /** The R/U keys over an embed: the hovered slot opens its recipes ({@code uses} false) or its uses. */
    public boolean openHoveredEmbedLookup(boolean uses) {
        return view.openHoveredEmbedLookup(uses);
    }

    /** Offers a drag while the press is held; turns a scene or drags the scrollbar. */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return view.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /** Ends a scene turn or scrollbar drag. */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return view.mouseReleased(mouseX, mouseY, button);
    }

    /** Scrolls the body by the wheel when the pointer is over the page. */
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaY) {
        return view.mouseScrolled(mouseX, mouseY, deltaY);
    }
}
