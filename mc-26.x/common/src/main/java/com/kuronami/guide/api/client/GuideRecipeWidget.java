package com.kuronami.guide.api.client;

import com.kuronami.guide.client.EmbeddedRecipe;
import com.kuronami.guide.client.GuideCarousel;
import com.kuronami.guide.client.PageTargets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * One recipe embed from a guide page as a reusable widget: the installed recipe viewer's own drawing of the recipe,
 * scaled into any rectangle, with its {@code < 1/N >} carousel, slot clicks and tooltips. It wraps the same
 * {@code RecipeViewer} and panel style the page screen uses, so a canvas book shows exactly what the page shows.
 * <h2>Making one</h2>
 * {@link #forSpec(String)} takes the spec a {@code {embed:...}} token carries (a recipe id, an item, a {@code #tag}
 * or {@code type:<category>}); {@link #forEntry(String, int)} takes the {@code index}-th embed of one entry's page.
 * Both read lazily, so a widget built before the viewer or the guide data is ready starts working once they are.
 * <h2>Using one</h2>
 * Call {@link #render} each frame, then hand presses to {@link #mouseClicked}. Only a press inside the rectangle is
 * taken: the carousel buttons turn the list, a press on the recipe goes to the viewer's own slot handling.
 * {@link #count()} and {@link #index()} tell the host what the carousel shows; {@link #next()} and {@link #prev()}
 * turn it (wrapping at both ends). The recipe is ticked at most once per 50 ms, like the page's embed.
 * <h2>Loading</h2>
 * Client only: nothing on a dedicated server refers to this class.
 */
public final class GuideRecipeWidget {

    /** How often the shown recipe may be ticked, in milliseconds: the viewer's own tick rate, not the frame rate. */
    private static final long TICK_MS = 50;

    private final Supplier<String> spec;
    @Nullable
    private final String entryNodeKey;
    @Nullable
    private String explicitBookId;
    @Nullable
    private String explicitThemeId;
    @Nullable
    private Integer explicitPanelBg;
    @Nullable
    private Integer explicitPanelEdge;
    private String loadedSpec;
    private long loadedRevision = Long.MIN_VALUE;
    private com.kuronami.guide.client.RecipeViewer loadedViewer;
    private List<EmbeddedRecipe> loaded = List.of();
    private int index;
    private long lastTickAt;
    private boolean deferTooltips;
    private List<Component> pendingTip;
    private int pendingMouseX;
    private int pendingMouseY;
    /** The viewer overlay (tooltip and slot highlight) the last {@link #render} held back, with its pointer. */
    private EmbeddedRecipe pendingOverlay;
    private int pendingLocalX;
    private int pendingLocalY;
    private float pendingPartialTick;
    /** The recipe under the pointer in the last frame with the pointer in its own space, kept whether or not
     *  tooltips were deferred, so the R/U keys can look up the hovered slot. */
    private EmbeddedRecipe hoveredRecipe;
    private int hoveredLocalX;
    private int hoveredLocalY;

    private int x;
    private int y;
    private int w;
    private int h;
    private float scale = 1f;
    private int drawnX;
    private int drawnY;
    private int drawnW;
    private int drawnH;
    private int[] prevRect;
    private int[] nextRect;

    private GuideRecipeWidget(Supplier<String> spec, @Nullable String entryNodeKey) {
        this.spec = spec;
        this.entryNodeKey = entryNodeKey;
    }

    /** A widget for one embed spec, as a {@code {embed:...}} token writes it. */
    public static GuideRecipeWidget forSpec(@Nullable String embedSpec) {
        String fixed = embedSpec;
        return new GuideRecipeWidget(() -> fixed, null);
    }

    /** A widget for the {@code index}-th embed of one entry's page; empty while the page has no such embed. */
    public static GuideRecipeWidget forEntry(@Nullable String nodeKey, int index) {
        int wanted = Math.max(0, index);
        return new GuideRecipeWidget(() -> {
            List<String> specs = PageTargets.embedSpecs(nodeKey);
            return wanted < specs.size() ? specs.get(wanted) : null;
        }, nodeKey);
    }

    /** Binds this widget to a specific book's theme and recipe panel settings. */
    public GuideRecipeWidget forBook(@Nullable String bookId) {
        this.explicitBookId = (bookId == null || bookId.isBlank()) ? null : bookId.trim();
        return this;
    }

    /** Applies a named theme ({@code "paper"}, {@code "dark"}, {@code "forge"}, etc.) to the recipe panel. */
    public GuideRecipeWidget setTheme(@Nullable String themeId) {
        this.explicitThemeId = (themeId == null || themeId.isBlank()) ? null : themeId.trim();
        return this;
    }

    /** Explicitly overrides the recipe panel's background and hairline border ARGB colours. */
    public GuideRecipeWidget setPanelColors(int bgArgb, int edgeArgb) {
        this.explicitPanelBg = bgArgb;
        this.explicitPanelEdge = edgeArgb;
        return this;
    }

    private List<EmbeddedRecipe> recipes() {
        String wanted = spec.get();
        com.kuronami.guide.client.RecipeViewer viewer = com.kuronami.guide.client.RecipeViewer.Holder.get();
        long revision = com.kuronami.guide.client.ClientProgress.revision();
        if (wanted == null || wanted.isBlank()) {
            loadedSpec = null;
            loadedRevision = revision;
            loadedViewer = viewer;
            loaded = List.of();
            return loaded;
        }
        if (!wanted.equals(loadedSpec) || revision != loadedRevision || viewer != loadedViewer) {
            loadedSpec = wanted;
            loadedRevision = revision;
            loadedViewer = viewer;
            loaded = PageTargets.embedAll(wanted);
            index = 0;
        }
        return loaded;
    }

    /** Whether the viewer resolves this spec to at least one recipe. */
    public boolean isAvailable() {
        return !recipes().isEmpty();
    }

    /** How many recipes the carousel holds. */
    public int count() {
        return recipes().size();
    }

    /** Which recipe the carousel shows, from 0. */
    public int index() {
        int count = count();
        return count == 0 ? 0 : Math.floorMod(index, count);
    }

    /** Turns to the next recipe, wrapping at the end. */
    public void next() {
        int count = count();
        if (count > 0) {
            index = Math.floorMod(index + 1, count);
        }
    }

    /** Turns to the previous recipe, wrapping at the start. */
    public void prev() {
        int count = count();
        if (count > 0) {
            index = Math.floorMod(index - 1, count);
        }
    }

    /**
     * Draws the shown recipe into {@code x, y, w, h} (the carousel row takes the bottom 16 pixels when there is more
     * than one recipe), with the viewer's tooltip under the pointer.
     */
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        this.x = x;
        this.y = y;
        this.w = Math.max(1, w);
        this.h = Math.max(1, h);
        pendingTip = null;
        pendingOverlay = null;
        hoveredRecipe = null;
        prevRect = null;
        nextRect = null;
        List<EmbeddedRecipe> all = recipes();
        if (all.isEmpty() || g == null) {
            return;
        }
        EmbeddedRecipe recipe = all.get(index());
        int pagerH = all.size() >= 2 ? GuideCarousel.PAGER_H : 0;
        int boxH = Math.max(1, this.h - pagerH);
        scale = Math.min(1f, Math.min(this.w / (float) Math.max(1, recipe.width()),
                boxH / (float) Math.max(1, recipe.height())));
        if (!Float.isFinite(scale) || scale <= 0f) {
            scale = 1f;
        }
        drawnW = Math.max(1, Math.round(recipe.width() * scale));
        drawnH = Math.max(1, Math.round(recipe.height() * scale));
        drawnX = this.x + Math.max(0, (this.w - drawnW) / 2);
        drawnY = this.y + Math.max(0, (boxH - drawnH) / 2);
        int localX = local(mouseX, drawnX);
        int localY = local(mouseY, drawnY);
        long now = System.currentTimeMillis();
        if (now - lastTickAt >= TICK_MS) {
            lastTickAt = now;
            recipe.tick();
        }
        g.pose().pushMatrix();
        g.pose().translate(drawnX, drawnY);
        g.pose().scale(scale, scale);
        boolean pushedBook = false;
        boolean pushedOverride = false;
        com.kuronami.guide.client.ClientModel model = com.kuronami.guide.client.ClientProgress.model();
        String resolvedBookId = resolveBookId(model);
        if (resolvedBookId != null && model != null
                && (explicitBookId != null || com.kuronami.guide.client.RecipePanelStyle.currentBook() == null)) {
            com.kuronami.guide.client.RecipePanelStyle.pushBook(model.bookMeta(resolvedBookId));
            pushedBook = true;
        }
        if (explicitThemeId != null || explicitPanelBg != null || explicitPanelEdge != null) {
            com.kuronami.guide.client.RecipePanelStyle.pushOverride(explicitThemeId, explicitPanelBg, explicitPanelEdge);
            pushedOverride = true;
        }
        try {
            recipe.render(g, 0, 0, localX, localY, partialTick);
        } finally {
            if (pushedOverride) {
                com.kuronami.guide.client.RecipePanelStyle.popOverride();
            }
            if (pushedBook) {
                com.kuronami.guide.client.RecipePanelStyle.popBook();
            }
            g.pose().popMatrix();
        }
        Font font = Minecraft.getInstance().font;
        if (mouseX >= drawnX && mouseX < drawnX + drawnW && mouseY >= drawnY && mouseY < drawnY + drawnH) {
            hoveredRecipe = recipe;
            hoveredLocalX = localX;
            hoveredLocalY = localY;
            if (deferTooltips) {
                pendingOverlay = recipe;
                pendingLocalX = localX;
                pendingLocalY = localY;
                pendingPartialTick = partialTick;
            } else {
                drawOverlay(g, recipe, localX, localY, partialTick);
            }
            List<Component> tip = recipe.tooltip(localX, localY);
            if (tip != null && !tip.isEmpty()) {
                if (deferTooltips) {
                    pendingTip = tip;
                    pendingMouseX = mouseX;
                    pendingMouseY = mouseY;
                } else {
                    g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mouseX, mouseY);
                }
            }
        }
        if (all.size() >= 2) {
            int[][] pager = GuideCarousel.drawPager(g, font, this.x, this.y + boxH, this.w, index() + 1,
                    all.size(), mouseX, mouseY);
            if (pager != null) {
                prevRect = pager[0];
                nextRect = pager[1];
            }
        }
    }

    /** Resolves which book's theme/panel style applies: explicit bookId, entry's book, or active custom screen's book. */
    @Nullable
    private String resolveBookId(@Nullable com.kuronami.guide.client.ClientModel model) {
        if (explicitBookId != null) {
            return explicitBookId;
        }
        if (entryNodeKey != null && model != null) {
            com.kuronami.guide.client.ClientModel.Chapter ch = model.chapterOf.get(entryNodeKey);
            if (ch != null) {
                String bid = ch.bookId != null ? ch.bookId : ch.group;
                if (bid != null && !bid.isBlank()) {
                    return bid;
                }
            }
        }
        Minecraft mc = Minecraft.getInstance();
        return mc == null ? null : GuideClientApi.bookIdOfScreen(com.kuronami.guide.client.GuiCompat.screen(mc));
    }

    /** Whether tooltips are held for {@link #renderTooltips} (a host drawing under a scissor) instead of drawn now. */
    public GuideRecipeWidget setDeferTooltips(boolean defer) {
        this.deferTooltips = defer;
        return this;
    }

    /** Draws the tooltip and slot highlight the last {@link #render} held back, above the host's scissor. */
    public void renderTooltips(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (g == null) {
            return;
        }
        if (pendingOverlay != null) {
            drawOverlay(g, pendingOverlay, pendingLocalX, pendingLocalY, pendingPartialTick);
        }
        if (pendingTip == null || pendingTip.isEmpty()) {
            return;
        }
        int tx = pendingMouseX == 0 && pendingMouseY == 0 ? mouseX : pendingMouseX;
        int ty = pendingMouseX == 0 && pendingMouseY == 0 ? mouseY : pendingMouseY;
        g.setTooltipForNextFrame(Minecraft.getInstance().font, pendingTip, java.util.Optional.empty(), tx, ty);
    }

    /**
     * Opens the viewer's lookup for the slot under the pointer in the last drawn frame: the recipes that make it
     * ({@code uses} false, the R key) or that use it ({@code uses} true, the U key). Whether a hovered slot took it.
     */
    public boolean openHoveredLookup(boolean uses) {
        EmbeddedRecipe recipe = hoveredRecipe != null ? hoveredRecipe : pendingOverlay;
        if (recipe == null) {
            return false;
        }
        int localX = hoveredRecipe != null ? hoveredLocalX : pendingLocalX;
        int localY = hoveredRecipe != null ? hoveredLocalY : pendingLocalY;
        return recipe.openSlotLookup(localX, localY, uses);
    }

    /** Runs the viewer's overlay at the recipe's drawn origin and scale, the pose the recipe itself was drawn on. */
    private void drawOverlay(GuiGraphicsExtractor g, EmbeddedRecipe recipe, int localX, int localY,
            float partialTick) {
        g.pose().pushMatrix();
        g.pose().translate(drawnX, drawnY);
        g.pose().scale(scale, scale);
        try {
            recipe.renderOverlay(g, 0, 0, localX, localY, partialTick);
        } finally {
            g.pose().popMatrix();
        }
    }

    /**
     * Offers one press: the carousel buttons turn the list, a press on the recipe goes to the viewer's own slots.
     * Whether it was taken.
     */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
            return false;
        }
        if (button == 0 && prevRect != null && inside(prevRect, mouseX, mouseY)) {
            prev();
            return true;
        }
        if (button == 0 && nextRect != null && inside(nextRect, mouseX, mouseY)) {
            next();
            return true;
        }
        List<EmbeddedRecipe> all = recipes();
        if (all.isEmpty() || mouseX < drawnX || mouseX >= drawnX + drawnW
                || mouseY < drawnY || mouseY >= drawnY + drawnH) {
            return false;
        }
        EmbeddedRecipe recipe = all.get(index());
        return recipe.mouseClicked(local((int) mouseX, drawnX), local((int) mouseY, drawnY), button);
    }

    private static boolean inside(int[] rect, double mouseX, double mouseY) {
        return mouseX >= rect[0] && mouseX < rect[0] + rect[2] && mouseY >= rect[1] && mouseY < rect[1] + rect[3];
    }

    private int local(int mouse, int origin) {
        return scale <= 0f ? mouse - origin : Math.round((mouse - origin) / scale);
    }
}
