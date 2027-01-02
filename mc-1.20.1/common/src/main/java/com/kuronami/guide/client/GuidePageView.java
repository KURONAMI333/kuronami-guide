package com.kuronami.guide.client;

import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.api.client.GuideRecipeWidget;
import com.kuronami.guide.api.client.GuideSceneWidget;
import com.kuronami.guide.api.client.PartContext;
import com.kuronami.guide.scene.GuideScene;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The game-side engine under {@code api.client.GuidePageWidget}: lays one entry's page out inside any rectangle with
 * the page screen's own {@link GuidePageLayout#layoutIn} and draws it with the shared widgets for scenes and recipe
 * embeds. It lives in this package because the page blocks, the layout and the drawing helpers are this package's
 * own model; the public widget is a thin wrapper over it.
 * <p>
 * Scrolling, link presses ({@code quest}, {@code recipe}, item), scene turns, recipe carousels, page pieces and
 * tooltips all work inside the rectangle. A link to another entry is handed to the navigation callback instead of
 * opening a screen, so the host decides what "go to that entry" means.
 */
public final class GuidePageView {

    private String nodeKey;
    private final Set<String> excludeKinds = new LinkedHashSet<>();
    private boolean showHeader = true;
    private boolean showBreadcrumb = true;
    private boolean showTasks = true;
    private boolean showFooter = true;
    private Consumer<String> onNavigate = key -> { };

    private int x;
    private int y;
    private int w;
    private int h;
    private int scroll;
    private GuidePageLayout.Page page;
    private String laidOutFor;
    private long laidOutRevision = Long.MIN_VALUE;
    private int laidOutX = -1;
    private int laidOutY = -1;
    private int laidOutW = -1;
    private int laidOutH = -1;
    private boolean laidOutHeader = true;
    private boolean laidOutBreadcrumb = true;
    private boolean laidOutViewer;

    private final Map<String, Optional<GuideScene>> scenes = new HashMap<>();
    private long scenesRevision = Long.MIN_VALUE;
    private final Map<String, GuideSceneWidget> sceneCache = new HashMap<>();
    private final Map<String, GuideRecipeWidget> recipeCache = new HashMap<>();
    private final Map<String, Integer> sceneOccurrences = new HashMap<>();
    private final Map<String, Integer> recipeOccurrences = new HashMap<>();
    private final Map<List<String>, Integer> imageIndices = new LinkedHashMap<>();
    private final List<Click> clicks = new ArrayList<>();
    private final List<PartHit> partHits = new ArrayList<>();
    private final List<GuideSceneWidget> sceneWidgets = new ArrayList<>();
    private final List<GuideRecipeWidget> recipeWidgets = new ArrayList<>();
    private final List<ModelHit> modelHits = new ArrayList<>();
    private final Map<GuidePageLayout.PlacedModelView, GuidePageLayout.EntitySpin> modelSpins = new LinkedHashMap<>();
    private GuidePageLayout.PlacedModelView dragModel;
    private double modelDragLastX;
    private GuideSceneWidget dragScene;
    private boolean draggingScroll;
    private boolean deferTooltips;
    private float uiScaleRatio = 1f;
    private boolean requestPartsItself = true;
    private String partsRequestedFor;

    private ItemStack hoverStack = ItemStack.EMPTY;
    private List<Component> hoverTip;

    private record Click(int x, int y, int w, int h, Runnable action) {
    }

    private record PartHit(PartContext context, int x, int y, int w, int h, int originY) {
    }

    private record ModelHit(GuidePageLayout.PlacedModelView view, int x, int y, int w, int h) {
    }

    /** One view over one entry; the widget makes it on the first draw. */
    public GuidePageView(@Nullable String nodeKey) {
        this.nodeKey = nodeKey;
    }

    /** Whether the entry is in the synced model, so there is something to draw. */
    public boolean isAvailable() {
        ClientModel model = ClientProgress.model();
        return model != null && nodeKey != null && model.nodesByKey.containsKey(nodeKey);
    }

    /** Points the view at another entry, dropping the old layout, scroll and widget caches. */
    public void setEntry(@Nullable String nodeKey) {
        if (java.util.Objects.equals(this.nodeKey, nodeKey)) {
            return;
        }
        if (this.nodeKey != null) {
            PartClient.forgetPage(this.nodeKey);
        }
        this.nodeKey = nodeKey;
        this.page = null;
        this.scroll = 0;
        this.partsRequestedFor = null;
        this.sceneCache.clear();
        this.recipeCache.clear();
        this.modelSpins.clear();
        this.dragModel = null;
        this.dragScene = null;
    }

    /** The entry this view shows. */
    public String entry() {
        return nodeKey;
    }

    /** Leaves blocks of these kinds out of the body ({@code scene}, {@code embed}, {@code part}, ...). */
    public GuidePageView excludeKinds(@Nullable Set<String> kinds) {
        Set<String> next = new LinkedHashSet<>();
        if (kinds != null) {
            for (String kind : kinds) {
                if (kind != null && !kind.isBlank()) {
                    next.add(kind.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
        }
        if (next.equals(excludeKinds)) {
            return this;
        }
        excludeKinds.clear();
        excludeKinds.addAll(next);
        page = null;
        sceneCache.clear();
        recipeCache.clear();
        return this;
    }

    /** Whether the title band above the body is drawn. */
    public GuidePageView showHeader(boolean show) {
        if (showHeader != show) {
            showHeader = show;
            page = null;
            sceneCache.clear();
            recipeCache.clear();
        }
        return this;
    }

    /** Whether the chapter breadcrumb line inside the title band is drawn (hosts with their own top bar hide it). */
    public GuidePageView showBreadcrumb(boolean show) {
        if (showBreadcrumb != show) {
            showBreadcrumb = show;
            page = null;
        }
        return this;
    }

    /** Whether quest-card blocks (other entries' strips) are drawn. */
    public GuidePageView showTasks(boolean show) {
        if (showTasks != show) {
            showTasks = show;
            page = null;
            sceneCache.clear();
            recipeCache.clear();
        }
        return this;
    }

    /** Whether the related-entries footer under the body is drawn. */
    public GuidePageView showFooter(boolean show) {
        showFooter = show;
        return this;
    }

    /** Where a link to another entry goes; null clears it. */
    public GuidePageView onNavigate(@Nullable Consumer<String> consumer) {
        onNavigate = consumer == null ? key -> { } : consumer;
        return this;
    }

    /** Whether tooltips are held for {@link #renderTooltips} instead of drawn inside the scissored render pass. */
    public GuidePageView setDeferTooltips(boolean defer) {
        this.deferTooltips = defer;
        return this;
    }

    /** Sets the parent screen's active {@link GuideUiScale} ratio so internal scissor rectangles stay aligned. */
    public GuidePageView setUiScaleRatio(float ratio) {
        this.uiScaleRatio = (Float.isFinite(ratio) && ratio > 0f) ? ratio : 1f;
        return this;
    }

    /** Draws the tooltip the last {@link #render} held back, above the host's scissor. */
    public void renderTooltips(GuiGraphics g, int mouseX, int mouseY) {
        if (g == null) {
            return;
        }
        for (int i = sceneWidgets.size() - 1; i >= 0; i--) {
            sceneWidgets.get(i).renderTooltips(g, mouseX, mouseY);
        }
        RecipePanelStyle.pushBook(bookMeta());
        try {
            for (int i = recipeWidgets.size() - 1; i >= 0; i--) {
                recipeWidgets.get(i).renderTooltips(g, mouseX, mouseY);
            }
        } finally {
            RecipePanelStyle.popBook();
        }
        Font font = Minecraft.getInstance().font;
        if (!hoverStack.isEmpty()) {
            g.renderTooltip(font, hoverStack, mouseX, mouseY);
        } else if (hoverTip != null && !hoverTip.isEmpty()) {
            g.renderComponentTooltip(font, hoverTip, mouseX, mouseY);
        }
    }

    /** Whether this view asks for its page's part data itself (a canvas host aggregates every slot instead). */
    public void requestPartsItself(boolean request) {
        this.requestPartsItself = request;
    }

    // ------------------------------------------------------------------ layout

    private ClientModel.Node node() {
        ClientModel model = ClientProgress.model();
        return model == null || nodeKey == null ? null : model.nodesByKey.get(nodeKey);
    }

    private String chapterId() {
        if (nodeKey == null) {
            return null;
        }
        int slash = nodeKey.lastIndexOf('/');
        return slash < 0 ? null : nodeKey.substring(0, slash);
    }

    private @Nullable ClientModel.BookMeta bookMeta() {
        ClientModel model = ClientProgress.model();
        if (model == null) {
            return null;
        }
        ClientModel.Chapter chapter = chapterById(model, chapterId());
        return chapter == null ? null : model.bookMeta(chapter.bookId);
    }

    private @Nullable ClientModel.BookFeatures bookFeatures() {
        ClientModel.BookMeta meta = bookMeta();
        return meta == null ? null : meta.features();
    }

    private BookShell.ChromeSpec chromeSpec() {
        ClientModel.BookMeta meta = bookMeta();
        return meta == null ? BookShell.ChromeSpec.EMPTY : meta.shell().frame().chrome();
    }

    private boolean recipeEmbedsOn() {
        ClientModel.BookFeatures features = bookFeatures();
        return features == null || features.recipeEmbeds();
    }

    private void ensureLayout(int width, int height) {
        long revision = ClientProgress.revision();
        boolean viewerReady = RecipeViewer.Holder.get() != null;
        if (page != null && java.util.Objects.equals(laidOutFor, nodeKey) && laidOutX == x && laidOutY == y
                && laidOutW == width && laidOutH == height && laidOutHeader == showHeader
                && laidOutBreadcrumb == showBreadcrumb
                && laidOutRevision == revision && laidOutViewer == viewerReady) {
            return;
        }
        ClientModel.Node node = node();
        if (node == null) {
            page = null;
            laidOutFor = nodeKey;
            laidOutX = x;
            laidOutY = y;
            laidOutW = width;
            laidOutH = height;
            laidOutHeader = showHeader;
            laidOutBreadcrumb = showBreadcrumb;
            laidOutRevision = revision;
            return;
        }
        ClientModel model = ClientProgress.model();
        ClientModel.Chapter chapter = chapterById(model, chapterId());
        List<PageDoc.Block> blocks = PageTargets.blocks(nodeKey);
        if (!excludeKinds.isEmpty()) {
            blocks = filter(blocks);
        }
        boolean hasIcon = !node.icon.isEmpty();
        boolean hasViewer = viewerReady;
        String chapterTitle = (!showBreadcrumb || chapter == null || chapter.title == null) ? "" : chapter.title.getString();
        String title = ClientProgress.displayTitle(node).getString();
        String subtitle = node.subtitle == null ? "" : node.subtitle.getString();
        String flavor = node.flavor == null ? null : node.flavor.getString();
        String flavorBy = node.flavorBy == null ? null : node.flavorBy.getString();
        GuidePageLayout.Rect sheet = new GuidePageLayout.Rect(x, y, Math.max(1, width), Math.max(1, height));
        page = GuidePageLayout.layoutIn(sheet, new BookShell.PaddingSpec(0, 0, 0, 0), hasIcon, hasViewer,
                chapterTitle, title, subtitle, "", blocks, 0, List.of(), List.of(), new WidgetMeasurer(), false,
                List.of(), flavor, flavorBy, showHeader, chromeSpec());
        // Phase 2 Micro-Polish: PaddingSpec order is (top, bottom, left, right). When scrolling is needed,
        // reserve 10px on the right so card borders never collide with the 3px scrollbar track at page.scrollbarX().
        if (page != null && page.maxScroll() > 0 && width > 40) {
            page = GuidePageLayout.layoutIn(sheet, new BookShell.PaddingSpec(0, 0, 0, 10), hasIcon, hasViewer,
                    chapterTitle, title, subtitle, "", blocks, 0, List.of(), List.of(), new WidgetMeasurer(), false,
                    List.of(), flavor, flavorBy, showHeader, chromeSpec());
        }
        laidOutFor = nodeKey;
        laidOutX = x;
        laidOutY = y;
        laidOutW = width;
        laidOutH = height;
        laidOutHeader = showHeader;
        laidOutBreadcrumb = showBreadcrumb;
        laidOutRevision = revision;
        laidOutViewer = viewerReady;
        scroll = Math.max(0, Math.min(scroll, page.maxScroll()));
        if (requestPartsItself && !java.util.Objects.equals(partsRequestedFor, nodeKey)) {
            partsRequestedFor = nodeKey;
            List<PageDoc.PartRow> parts = new ArrayList<>();
            collectParts(blocks, parts);
            if (!parts.isEmpty()) {
                PartClient.requestPage(nodeKey, parts, null);
            }
        }
    }

    /** Every {@code {part:...}} piece in these blocks, including those inside rows and conditionals. */
    static void collectParts(List<PageDoc.Block> blocks, List<PageDoc.PartRow> out) {
        for (PageDoc.Block block : blocks) {
            if (block instanceof PageDoc.PartRow part) {
                out.add(part);
            } else if (block instanceof PageDoc.Row row) {
                for (List<PageDoc.Block> column : row.columns()) {
                    collectParts(column, out);
                }
            } else if (block instanceof PageDoc.Conditional conditional) {
                collectParts(conditional.thenBlocks(), out);
                collectParts(conditional.elseBlocks(), out);
            } else if (block instanceof PageDoc.Card card) {
                collectParts(card.blocks(), out);
            } else if (block instanceof PageDoc.SpreadSplit spread) {
                collectParts(spread.leftBlocks(), out);
                collectParts(spread.rightBlocks(), out);
            }
        }
    }

    @Nullable
    private static ClientModel.Chapter chapterById(@Nullable ClientModel model, @Nullable String id) {
        if (model == null || id == null || id.isEmpty()) {
            return null;
        }
        for (ClientModel.Chapter c : model.chapters) {
            if (id.equals(c.id)) {
                return c;
            }
        }
        return null;
    }

    /** The page's blocks with the excluded kinds dropped, rows keeping their remaining columns. */
    private List<PageDoc.Block> filter(List<PageDoc.Block> blocks) {
        List<PageDoc.Block> out = new ArrayList<>();
        for (PageDoc.Block block : blocks) {
            String kind = kindOf(block);
            if (kind != null && excludeKinds.contains(kind)) {
                continue;
            }
            if (block instanceof PageDoc.Row row) {
                List<List<PageDoc.Block>> columns = new ArrayList<>();
                for (List<PageDoc.Block> column : row.columns()) {
                    List<PageDoc.Block> kept = filter(column);
                    if (!kept.isEmpty()) {
                        columns.add(kept);
                    }
                }
                if (!columns.isEmpty()) {
                    out.add(new PageDoc.Row(columns, row.weights()));
                }
                continue;
            }
            if (block instanceof PageDoc.Conditional conditional) {
                out.add(new PageDoc.Conditional(conditional.condition(), filter(conditional.thenBlocks()),
                        filter(conditional.elseBlocks())));
                continue;
            }
            if (block instanceof PageDoc.Card card) {
                List<PageDoc.Block> kept = filter(card.blocks());
                if (!kept.isEmpty() || !card.icon().isEmpty() || !card.title().isEmpty() || !card.tag().isEmpty()) {
                    out.add(new PageDoc.Card(card.icon(), card.title(), card.tag(), card.tone(), card.style(), kept));
                }
                continue;
            }
            if (block instanceof PageDoc.SpreadSplit spread) {
                List<PageDoc.Block> keptLeft = filter(spread.leftBlocks());
                List<PageDoc.Block> keptRight = filter(spread.rightBlocks());
                if (!keptLeft.isEmpty() || !keptRight.isEmpty()) {
                    out.add(new PageDoc.SpreadSplit(keptLeft, keptRight));
                }
                continue;
            }
            out.add(block);
        }
        return List.copyOf(out);
    }

    @Nullable
    private static String kindOf(PageDoc.Block block) {
        if (block instanceof PageDoc.Scene) {
            return "scene";
        }
        if (block instanceof PageDoc.RecipeRow) {
            return "embed";
        }
        if (block instanceof PageDoc.PartRow) {
            return "part";
        }
        if (block instanceof PageDoc.Image) {
            return "image";
        }
        if (block instanceof PageDoc.EntityView) {
            return "entity";
        }
        if (block instanceof PageDoc.ModelView) {
            return "model_view";
        }
        if (block instanceof PageDoc.Drops) {
            return "drops";
        }
        if (block instanceof PageDoc.Stamp) {
            return "stamp";
        }
        if (block instanceof PageDoc.ItemGrid) {
            return "items";
        }
        if (block instanceof PageDoc.Spotlight) {
            return "spotlight";
        }
        if (block instanceof PageDoc.Table) {
            return "table";
        }
        if (block instanceof PageDoc.Toc) {
            return "toc";
        }
        if (block instanceof PageDoc.SubPages) {
            return "subpages";
        }
        if (block instanceof PageDoc.QuestCard) {
            return "quest";
        }
        if (block instanceof PageDoc.ActionButton) {
            return "button";
        }
        if (block instanceof PageDoc.Flavor) {
            return "flavor";
        }
        if (block instanceof PageDoc.Card) {
            return "card";
        }
        return null;
    }

    // ------------------------------------------------------------------ drawing

    /**
     * Draws the page in {@code x, y, w, h}: the title band (when shown), the clipped scrolling body, the
     * scrollbar and the related-entries footer (when shown).
     */
    public void render(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        this.x = x;
        this.y = y;
        this.w = Math.max(1, w);
        this.h = Math.max(1, h);
        hoverStack = ItemStack.EMPTY;
        hoverTip = null;
        clicks.clear();
        partHits.clear();
        modelHits.clear();
        sceneWidgets.clear();
        recipeWidgets.clear();
        sceneOccurrences.clear();
        recipeOccurrences.clear();
        ensureLayout(this.w, this.h);
        if (page == null || g == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        GuidePageLayout.Header header = page.header();
        if (showHeader) {
            ClientModel.Node node = node();
            if (header.heroIcon() != null && node != null && !node.icon.isEmpty()) {
                float iconScale = header.heroIcon().w() / 16f;
                g.pose().pushPose();
                g.pose().translate(header.heroIcon().x(), header.heroIcon().y(), 0);
                g.pose().scale(iconScale, iconScale, 1f);
                g.renderItem(node.icon, 0, 0);
                g.pose().popPose();
            }
            if (showBreadcrumb && header.breadcrumb() != null && header.breadcrumb().w() > 0) {
                ClientModel.Chapter chapter = chapterById(ClientProgress.model(), chapterId());
                String crumb = chapter == null || chapter.title == null ? "" : chapter.title.getString();
                while (!crumb.isEmpty() && Ui.textWidth(font, crumb + "…") > header.breadcrumb().w()) {
                    crumb = crumb.substring(0, crumb.length() - 1);
                }
                Ui.text(g, font, crumb, header.breadcrumb().x(), header.breadcrumb().y() + 5, Ui.DIM);
            }
            drawLines(g, wrapHeader(header), 0, 1f, Ui.PAGE_HEADING, mouseX, mouseY, false, false);
            if (header.dividerY() > 0) {
                g.fill(page.contentX(), header.dividerY(), page.contentX() + page.contentW(),
                        header.dividerY() + 1, 0x33FFFFFF);
            }
        }
        int top = page.contentTop();
        int bottom = page.contentBottom();
        int scissorX1 = Math.max(this.x, page.contentX() - 1);
        int scissorY1 = Math.max(this.y, top);
        int scissorX2 = Math.min(this.x + this.w, page.contentX() + page.contentW() + 1);
        int scissorY2 = Math.min(this.y + this.h, bottom);
        if (bottom > top && scissorX2 > scissorX1 && scissorY2 > scissorY1) {
            int[] sc = GuideUiScale.toMcScissor(scissorX1, scissorY1, scissorX2, scissorY2, uiScaleRatio);
            g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
            try {
                int off = -scroll;
                for (GuidePageLayout.Placed placed : page.blocks()) {
                    drawBlock(g, placed, off, mouseX, mouseY);
                }
                if (page.flavor() != null) {
                    drawFlavorSection(g, page.flavor(), off);
                }
                if (page.problemCard() != null) {
                    drawProblemCard(g, page.problemCard(), off);
                }
                if (showFooter && page.footer() != null) {
                    drawFooter(g, page.footer(), off, mouseX, mouseY);
                }
            } finally {
                g.disableScissor();
            }
            drawScrollbar(g, mouseX, mouseY);
        }
        if (!deferTooltips) {
            renderTooltips(g, mouseX, mouseY);
        }
    }

    /** The header's title and subtitle as drawable lines, so both go through the same text path as the body. */
    private List<GuidePageLayout.Line> wrapHeader(GuidePageLayout.Header header) {
        List<GuidePageLayout.Line> lines = new ArrayList<>();
        int y = header.titleY();
        if (header.titleH() > 0) {
            String title = node() == null ? "" : "§l" + ClientProgress.displayTitle(node()).getString();
            List<String> wrapped = pageWidthLines(title, header.titleW(), header.titleScale());
            for (String line : wrapped) {
                lines.add(textLine(line, header.titleX(), y, header.titleScale()));
                y += Math.round(9 * header.titleScale()) + 2;
            }
        }
        if (header.subtitleH() > 0 && node() != null && node().subtitle != null) {
            String sub = node().subtitle.getString();
            int sy = header.subtitleY();
            for (String line : pageWidthLines(sub, header.subtitleW(), 1f)) {
                lines.add(textLine(line, header.subtitleX(), sy, 1f));
                sy += 11;
            }
        }
        return lines;
    }

    private List<String> pageWidthLines(String text, int width, float scale) {
        return GuidePageLayout.wrapLines(text, width, width, s -> Ui.textWidthScaled(Minecraft.getInstance().font, s, scale));
    }

    private GuidePageLayout.Line textLine(String text, int x, int y, float scale) {
        int lineH = Math.max(1, Math.round(9 * scale));
        return new GuidePageLayout.Line(y, lineH, List.of(new GuidePageLayout.Piece(FtbText.Token.text(text),
                text, x, y, Ui.textWidthScaled(Minecraft.getInstance().font, text, scale), lineH, false)));
    }

    private void drawBlock(GuiGraphics g, GuidePageLayout.Placed placed, int off, int mouseX, int mouseY) {
        if (placed instanceof GuidePageLayout.PlacedHeading h) {
            float scale = h.level() >= 3 ? 1f : 1.25f;
            drawLines(g, h.lines(), off, scale, Ui.PAGE_HEADING, mouseX, mouseY);
            if (h.level() <= 2) {
                int ruleY = h.y() + off + h.h() + 3;
                g.fill(h.x(), ruleY, h.x() + h.w(), ruleY + 1, 0x38FFFFFF);
            }
        } else if (placed instanceof GuidePageLayout.PlacedParagraph p) {
            drawLines(g, p.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedBullet b) {
            g.fill(b.dotX(), b.dotY() + off, b.dotX() + 2, b.dotY() + off + 2, Ui.PAGE_HEADING);
            drawLines(g, b.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedCallout c) {
            int cy = c.y() + off;
            g.fill(c.x(), cy, c.x() + c.w(), cy + c.h(), c.warning() ? Ui.PAGE_CALLOUT_WARN : Ui.PAGE_CALLOUT);
            g.fill(c.barX(), cy, c.barX() + 2, cy + c.h(), c.warning() ? Ui.CALLOUT_WARN : Ui.ACCENT);
            drawLines(g, c.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedRule r) {
            Ui.divider(g, r.x(), r.y() + off, r.w());
        } else if (placed instanceof GuidePageLayout.PlacedFlavor f) {
            int ruleColor = (Ui.ACCENT & 0x00FFFFFF) | 0x55000000;
            g.fill(f.ruleX(), f.topRuleY() + off, f.ruleX() + f.ruleW(), f.topRuleY() + off + 1, ruleColor);
            g.fill(f.ruleX(), f.bottomRuleY() + off, f.ruleX() + f.ruleW(), f.bottomRuleY() + off + 1, ruleColor);
            drawLines(g, f.lines(), off, 1f, Ui.FLAVOR_TEXT, mouseX, mouseY, true, true);
            drawLines(g, f.attributionLines(), off, 1f, Ui.DIM, mouseX, mouseY, true, true);
        } else if (placed instanceof GuidePageLayout.PlacedScene s) {
            drawScene(g, s, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedRecipeEmbed row) {
            drawRecipe(g, row, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedPart row) {
            drawPart(g, row, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedImage img) {
            drawImage(g, img, off);
        } else if (placed instanceof GuidePageLayout.PlacedSpotlight s) {
            drawLines(g, s.titleLines(), off, 1f, Ui.PAGE_HEADING, mouseX, mouseY);
            if (!s.items().isEmpty()) {
                ItemStack stack = stack(s.items().get(0));
                if (!stack.isEmpty()) {
                    int itemSize = Math.max(16, s.boxW() - 4);
                    int ix = s.boxX() + (s.boxW() - itemSize) / 2;
                    int iy = s.boxY() + off + (s.boxH() - itemSize) / 2;
                    float itemScale = itemSize / 16f;
                    g.pose().pushPose();
                    g.pose().translate(ix, iy, 0);
                    g.pose().scale(itemScale, itemScale, 1f);
                    g.renderItem(stack, 0, 0);
                    g.pose().popPose();
                    if (hit(mouseX, mouseY, ix, iy, itemSize, itemSize)) {
                        hoverStack = stack;
                    }
                    addClick(ix, iy, itemSize, itemSize, () -> showRecipes(stack));
                }
            }
            drawLines(g, s.captionLines(), off, 1f, Ui.DIM, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedItemGrid grid) {
            Font font = Minecraft.getInstance().font;
            int i = 0;
            int cell = grid.cell();
            int itemSize = Math.max(8, cell - 2);
            float itemScale = itemSize / 16f;
            int labelLineH = Math.max(7, new WidgetMeasurer().lineHeight(GuidePageLayout.ITEM_GRID_LABEL_SCALE));
            for (PageDoc.ItemSlot slot : grid.items()) {
                int sx = grid.x() + (i % grid.cols()) * grid.colPitch();
                int sy = grid.y() + off + (i / grid.cols()) * grid.rowPitch();
                int cx = sx + Math.max(0, (grid.slotW() - cell) / 2);
                int cy = sy;
                boolean over = hit(mouseX, mouseY, sx, sy, grid.slotW(), grid.rowH());
                ItemStack stack = stack(slot.target());
                if (!stack.isEmpty()) {
                    stack = stack.copyWithCount(Math.max(1, Math.min(stack.getMaxStackSize(), slot.count())));
                    g.pose().pushPose();
                    g.pose().translate(cx + 1, cy + 1, 0);
                    g.pose().scale(itemScale, itemScale, 1f);
                    g.renderItem(stack, 0, 0);
                    g.renderItemDecorations(font, stack, 0, 0);
                    g.pose().popPose();
                    if (over) {
                        hoverStack = stack;
                    }
                }
                if (grid.labels()) {
                    String target = slot.target() == null ? "" : slot.target();
                    String name = stack.isEmpty() ? target : stack.getHoverName().getString();
                    List<String> lines = GuidePageLayout.itemGridLabelLines(name, grid.slotW(),
                            s -> Ui.textWidthScaled(font, s, GuidePageLayout.ITEM_GRID_LABEL_SCALE));
                    for (int li = 0; li < lines.size(); li++) {
                        String text = lines.get(li);
                        int lw = Ui.textWidthScaled(font, text, GuidePageLayout.ITEM_GRID_LABEL_SCALE);
                        int lx = sx + Math.max(0, (grid.slotW() - lw) / 2);
                        Ui.textScaled(g, font, text, lx, cy + cell + 3 + li * labelLineH,
                                GuidePageLayout.ITEM_GRID_LABEL_SCALE, over ? Ui.ACCENT : Ui.TEXT);
                    }
                }
                i++;
            }
        } else if (placed instanceof GuidePageLayout.PlacedTable t) {
            if (!t.rows().isEmpty()) {
                int bottom = t.y() + off + t.h();
                int headerRule = Tiles.withAlpha(Ui.HAIRLINE, 0.90f);
                int rowRule = Tiles.withAlpha(Ui.HAIRLINE, 0.32f);
                int zebraTint = (Ui.HAIRLINE & 0x00FFFFFF) | 0x0A000000;
                int dataRow = 0;
                for (GuidePageLayout.TableRow row : t.rows()) {
                    int ry = row.y() + off;
                    if (row.header()) {
                        if ((Ui.PAGE_HEADER >>> 24) > 0) {
                            g.fill(t.x(), ry, t.x() + t.w(), ry + row.h(), Ui.PAGE_HEADER);
                        }
                    } else {
                        if ((dataRow & 1) == 1) {
                            g.fill(t.x(), ry, t.x() + t.w(), ry + row.h(), zebraTint);
                        }
                        dataRow++;
                    }
                }
                for (GuidePageLayout.TableRow row : t.rows()) {
                    for (GuidePageLayout.TableCell cell : row.cells()) {
                        drawLines(g, cell.lines(), off, 1f, row.header() ? Ui.PAGE_HEADING : Ui.TEXT,
                                mouseX, mouseY);
                    }
                }
                for (int i = 0; i < t.rows().size(); i++) {
                    GuidePageLayout.TableRow row = t.rows().get(i);
                    int ry = row.y() + off;
                    if (row.header()) {
                        g.fill(t.x(), ry + row.h(), t.x() + t.w(), ry + row.h() + 1, headerRule);
                    } else if (i > 1) {
                        g.fill(t.x(), ry - 1, t.x() + t.w(), ry, rowRule);
                    }
                }
                g.fill(t.x(), bottom, t.x() + t.w(), bottom + 1, rowRule);
            }
        } else if (placed instanceof GuidePageLayout.PlacedToc t) {
            for (GuidePageLayout.TocRow row : t.rows()) {
                drawLines(g, row.lines(), off, 1f, Ui.TEXT, mouseX, mouseY);
            }
        } else if (placed instanceof GuidePageLayout.PlacedSubPages s) {
            for (GuidePageLayout.SubRow row : s.rows()) {
                int ry = row.y() + off;
                boolean over = hit(mouseX, mouseY, s.x(), ry, s.w(), row.h());
                Ui.text(g, Minecraft.getInstance().font, row.title(), s.x() + 2, ry + (row.h() - 8) / 2,
                        over ? Ui.BRIGHT : Ui.TEXT);
                addClick(s.x(), ry, s.w(), row.h(), () -> navigate(row.key()));
            }
        } else if (placed instanceof GuidePageLayout.PlacedEntityView e) {
            int by = e.boxY() + off;
            Ui.surface(g, e.boxX(), by, e.boxW(), e.boxH(), Ui.R2, Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, e.boxX(), by, e.boxW(), e.boxH(), Ui.R2, Ui.HAIRLINE);
            net.minecraft.world.entity.Entity entity = GuideEntityPreview.entityFor(e.entityId(), e.nbt());
            if (entity != null) {
                float rot = e.defaultRotation()
                        + (e.rotate() ? (System.currentTimeMillis() % 12000L) / 1000f * 30f : 0f);
                int[] entScissor = GuideUiScale.toMcScissor(
                        e.boxX(), by, e.boxX() + e.boxW(), by + e.boxH(), uiScaleRatio);
                GuideEntityPreview.render(g, entity, GuideEntityPreview.cacheKey(e.entityId(), e.nbt()),
                        e.boxX(), by, e.boxW(), e.boxH(), e.scale(), rot, e.offset(), entScissor,
                        e.style(), e.tint(), previewContext(e.style()));
            }
            if (!e.nameLines().isEmpty()) {
                drawLines(g, e.nameLines(), off, 1f, Ui.DIM, mouseX, mouseY);
            } else if (entity != null) {
                Component display = entity.getDisplayName();
                String caption = GuideDecorStyle.defaultEntityCaption(e.style(),
                        display == null ? null : display.getString());
                if (!caption.isEmpty()) {
                    Ui.textCenter(g, Minecraft.getInstance().font, caption,
                            e.boxX() + e.boxW() / 2, by + e.boxH() + 3, Ui.DIM);
                }
            }
        } else if (placed instanceof GuidePageLayout.PlacedModelView mv) {
            int by = mv.boxY() + off;
            Ui.surface(g, mv.boxX(), by, mv.boxW(), mv.boxH(), Ui.R2, Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, mv.boxX(), by, mv.boxW(), mv.boxH(), Ui.R2, Ui.HAIRLINE);
            int[] sc = GuideUiScale.toMcScissor(
                    mv.boxX(), by, mv.boxX() + mv.boxW(), by + mv.boxH(), uiScaleRatio);
            PageDoc.ModelView s = mv.spec();
            PageTargets.ModelSpec mSpec = new PageTargets.ModelSpec(s.target(), s.mode(), s.autoScale(),
                    s.scale(), s.rotate(), s.yaw(), s.pitch(), s.style(), s.tint(),
                    s.head(), s.chest(), s.legs(), s.feet(), s.mainhand(), s.offhand(),
                    s.blockState(), s.nbt());
            GuideModelStage.render(g, mSpec, mv.boxX(), by, mv.boxW(), mv.boxH(),
                    modelRotation(mv), s.pitch(), sc, previewContext(s.style()));
            if (!mv.nameLines().isEmpty()) {
                drawLines(g, mv.nameLines(), off, 1f, Ui.DIM, mouseX, mouseY);
            }
            if (page != null) {
                int top = Math.max(by, page.contentTop());
                int bot = Math.min(by + mv.boxH(), page.contentBottom());
                if (bot > top) {
                    modelHits.add(new ModelHit(mv, mv.boxX(), top, mv.boxW(), bot - top));
                }
            }
        } else if (placed instanceof GuidePageLayout.PlacedDrops dr) {
            drawDrops(g, dr, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedStamp st) {
            ResourceLocation tex = ResourceLocation.tryParse(st.texture());
            if (tex != null) {
                Tiles.textureIcon(g, tex, st.drawX(), st.drawY() + off, st.size());
            }
        } else if (placed instanceof GuidePageLayout.PlacedRow row) {
            for (GuidePageLayout.RowColumn column : row.columns()) {
                for (GuidePageLayout.Placed block : column.blocks()) {
                    drawBlock(g, block, off, mouseX, mouseY);
                }
            }
        } else if (placed instanceof GuidePageLayout.PlacedCard card) {
            drawCard(g, card, off, mouseX, mouseY);
        } else if (placed instanceof GuidePageLayout.PlacedActionButton b) {
            int by = b.y() + off;
            Ui.surface(g, b.x(), by, b.w(), b.h(), Ui.R2, b.done() ? Ui.PANEL_TRANSLUCENT : Ui.ACCENT);
            Ui.outline(g, b.x(), by, b.w(), b.h(), Ui.R2, Ui.HAIRLINE);
            Ui.textCenter(g, Minecraft.getInstance().font,
                    Component.translatable(b.shownLabel()).getString(), b.x() + b.w() / 2,
                    by + (b.h() - 8) / 2, b.done() ? Ui.DIM : 0xFF141518);
            if (!b.done()) {
                addClick(b.x(), by, b.w(), b.h(), () -> {
                    ResourceLocation id = ResourceLocation.tryParse(b.eventId());
                    if (id != null) {
                        GuideClientApi.sendEvent(id);
                    }
                });
            }
        } else if (placed instanceof GuidePageLayout.PlacedQuestCard q) {
            if (!showTasks) {
                return;
            }
            String resolved = GuideLinks.resolveQuestTarget(q.target(), chapterId());
            ClientModel model = ClientProgress.model();
            ClientModel.Node target = model == null ? null : model.nodesByKey.get(resolved);
            if (target == null) {
                return;
            }
            int qy = q.y() + off;
            String shown = q.title() == null || q.title().isBlank()
                    ? (target.title == null ? target.id : target.title.getString()) : q.title();
            boolean over = hit(mouseX, mouseY, q.x(), qy, q.w(), 10);
            Ui.text(g, Minecraft.getInstance().font, Component.translatable(shown).getString(), q.x(), qy,
                    over ? Ui.BRIGHT : Ui.PAGE_HEADING);
            addClick(q.x(), qy, q.w(), 10, () -> navigate(resolved));
        }
    }

    private void drawCard(GuiGraphics g, GuidePageLayout.PlacedCard card, int off, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        int cy = card.y() + off;
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        GuideDecorStyle.CardColors cc = GuideDecorStyle.cardColors(
                card.tone(), card.style(), light, false,
                Ui.PANEL, Ui.TEXT, Ui.HAIRLINE, Ui.DIVIDER,
                Ui.ACCENT, Ui.PAGE_HEADING, Ui.PAGE_CALLOUT_WARN, Ui.CALLOUT_WARN,
                Ui.OVERLAY_0, Ui.GLASS_PAGE_CALLOUT_WARN);
        boolean framed = PageDoc.isCardFramed(card.style());
        boolean leftStripe = PageDoc.hasCardLeftStripe(card.style(), card.tone());
        if (framed) {
            if ((cc.bg() >>> 24) > 0) {
                Ui.surface(g, card.x(), cy, card.w(), card.h(), Ui.R2, cc.bg());
            }
            if ((cc.border() >>> 24) > 0) {
                Ui.outline(g, card.x(), cy, card.w(), card.h(), Ui.R2, cc.border());
            }
            if (leftStripe) {
                g.fill(card.x() + 1, cy + 2, card.x() + 3, cy + card.h() - 2, cc.bar());
            }
        } else if (leftStripe) {
            g.fill(card.x(), cy + 1, card.x() + 2, cy + card.h() - 1, cc.bar());
        }
        if (card.iconRect() != null && !card.icon().isEmpty()) {
            GuidePageLayout.Rect ir = card.iconRect();
            int iy = ir.y() + off;
            FtbText.Token iconTok = FtbText.Token.item(card.icon(), 1);
            ItemStack stack = GuidePageScreen.stackOf(iconTok);
            if (!stack.isEmpty()) {
                float iconScale = ir.w() / 16f;
                g.pose().pushPose();
                g.pose().translate(ir.x(), iy, 0);
                g.pose().scale(iconScale, iconScale, 1f);
                g.renderItem(stack, 0, 0);
                g.pose().popPose();
                if (hit(mouseX, mouseY, ir.x(), iy, ir.w(), ir.h())) {
                    if (GuidePageScreen.isTagToken(iconTok)) {
                        hoverTip = List.of(stack.getHoverName(), Component.literal(card.icon()));
                    } else {
                        hoverStack = stack;
                    }
                }
                addClick(ir.x(), iy, ir.w(), ir.h(), () -> showRecipes(stack));
            }
        }
        if (!card.titleLines().isEmpty()) {
            drawLines(g, card.titleLines(), off, 1f, cc.headerText(), mouseX, mouseY, false, false);
        }
        if (card.tagRect() != null && !card.tag().isEmpty()) {
            GuidePageLayout.Rect tr = card.tagRect();
            int ty = tr.y() + off;
            int effBg = (cc.bg() >>> 24) > 0 ? GuideDecorStyle.compositeOver(cc.bg(), Ui.PANEL) : Ui.PANEL;
            int tagInk = GuideDecorStyle.cardTagColor(card.tone(), effBg, Ui.MUTED, Ui.PAGE_HEADING, Ui.CALLOUT_WARN);
            String drawn = Ui.trimStyled(font, card.tag(), Math.max(4, tr.w()), false, 1f);
            int lh = Math.max(1, Math.round(9f * ClientConfig.textScale()));
            Ui.text(g, font, drawn, tr.x(), ty + Math.max(0, (tr.h() - lh) / 2), tagInk);
        }
        if (card.headerRuleY() >= 0) {
            int padLeft = framed ? (leftStripe ? 10 : 8) : (leftStripe ? 8 : 2);
            int padRight = framed ? 8 : 2;
            int innerX = card.x() + padLeft;
            int innerRight = card.x() + card.w() - padRight;
            g.fill(innerX, card.headerRuleY() + off, innerRight, card.headerRuleY() + off + 1, cc.divider());
        }
        for (GuidePageLayout.Placed child : card.blocks()) {
            drawBlock(g, child, off, mouseX, mouseY);
        }
    }

    private void drawScene(GuiGraphics g, GuidePageLayout.PlacedScene s, int off, int mouseX, int mouseY) {
        String target = String.valueOf(s.target());
        int occurrence = sceneOccurrences.merge(target, 1, Integer::sum) - 1;
        int sy = s.y() + off;
        if (sy + s.h() < page.contentTop() || sy > page.contentBottom()) {
            return;
        }
        GuideSceneWidget widget = sceneCache.computeIfAbsent(target + "#" + occurrence,
                key -> GuideSceneWidget.forTarget(s.target()));
        ClientModel.BookFeatures bf = bookFeatures();
        widget.setBookSceneSwitches(
                bf == null ? null : bf.sceneControls(), bf == null ? null : bf.sceneMaterials(),
                bf == null ? null : bf.sceneLayers(), bf == null ? null : bf.sceneReset(),
                bf == null ? null : bf.sceneTooltip(), bf == null ? null : bf.sceneRotate(),
                bf == null ? null : bf.sceneExpand());
        widget.setDeferTooltips(true);
        widget.setUiScaleRatio(uiScaleRatio);
        com.kuronami.guide.scene.GuideScene.setThemeStyle(Ui.ACCENT,
                BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT));
        widget.render(g, s.x(), sy, s.w(), s.h(), mouseX, mouseY, 0f);
        sceneWidgets.add(widget);
    }

    private void drawRecipe(GuiGraphics g, GuidePageLayout.PlacedRecipeEmbed row, int off, int mouseX, int mouseY) {
        if (!recipeEmbedsOn()) {
            return;
        }
        String target = String.valueOf(row.target());
        int occurrence = recipeOccurrences.merge(target, 1, Integer::sum) - 1;
        int ry = row.y() + off;
        if (ry + row.h() < page.contentTop() || ry > page.contentBottom()) {
            return;
        }
        GuideRecipeWidget widget = recipeCache.computeIfAbsent(target + "#" + occurrence,
                key -> GuideRecipeWidget.forSpec(row.target()));
        widget.setDeferTooltips(true);
        ClientModel model = ClientProgress.model();
        ClientModel.Chapter chapter = chapterById(model, chapterId());
        RecipePanelStyle.pushBook(chapter == null || model == null ? null : model.bookMeta(chapter.bookId));
        try {
            widget.render(g, row.x(), ry, row.w(), row.h(), mouseX, mouseY, 0f);
        } finally {
            RecipePanelStyle.popBook();
        }
        recipeWidgets.add(widget);
    }

    private void drawPart(GuiGraphics g, GuidePageLayout.PlacedPart row, int off, int mouseX, int mouseY) {
        int py = row.y() + off;
        ResourceLocation id = ResourceLocation.tryParse(row.target());
        if (id == null) {
            return;
        }
        PartContext context = new PartContext(nodeKey, id, row.args(),
                PartClient.dataFor(nodeKey, row.target(), row.args()));
        boolean drawn = GuideClientApi.renderPart(context, g, row.x(), py, row.w(), mouseX, mouseY);
        if (!drawn) {
            Ui.outline(g, row.x(), py, row.w(), row.h(), Ui.R2, Ui.HAIRLINE);
        }
        partHits.add(new PartHit(context, row.x(), py, row.w(), row.h(), py));
    }

    private void drawImage(GuiGraphics g, GuidePageLayout.PlacedImage img, int off) {
        if (img.targets().isEmpty() || img.imageW() <= 0 || img.imageH() <= 0) {
            return;
        }
        int index = Math.floorMod(imageIndices.getOrDefault(img.targets(), 0), img.targets().size());
        ResourceLocation tex = ResourceLocation.tryParse(img.targets().get(index));
        if (tex == null) {
            return;
        }
        int iy = img.imageY() + off;
        int[] size = Tiles.textureSize(tex);
        int dx = img.imageX();
        int dy = iy;
        int dw = img.imageW();
        int dh = img.imageH();
        if (size[0] > 0 && size[1] > 0) {
            float fit = Math.min(img.imageW() / (float) size[0], img.imageH() / (float) size[1]);
            dw = Math.max(1, Math.round(size[0] * fit));
            dh = Math.max(1, Math.round(size[1] * fit));
            dx = img.imageX() + Math.max(0, (img.imageW() - dw) / 2);
            dy = iy + Math.max(0, (img.imageH() - dh) / 2);
            g.blit(tex, dx, dy, dw, dh, 0, 0, size[0], size[1], size[0], size[1]);
        } else {
            g.blit(tex, dx, dy, dw, dh, 0, 0, dw, dh, dw, dh);
        }
        GuidePageLayout.Rect prev = img.prevButton();
        GuidePageLayout.Rect next = img.nextButton();
        if (prev != null && next != null && img.targets().size() > 1) {
            albumButton(g, prev, off, "<");
            albumButton(g, next, off, ">");
            Font font = Minecraft.getInstance().font;
            String counter = (index + 1) + "/" + img.targets().size();
            Ui.textCenter(g, font, counter, (prev.x() + prev.w() + next.x()) / 2, prev.y() + off + 3, Ui.DIM);
            List<String> targets = img.targets();
            addClick(prev.x(), prev.y() + off, prev.w(), prev.h(),
                    () -> imageIndices.put(targets, Math.floorMod(index - 1, targets.size())));
            addClick(next.x(), next.y() + off, next.w(), next.h(),
                    () -> imageIndices.put(targets, Math.floorMod(index + 1, targets.size())));
        }
        drawLines(g, img.captionLines(), off, 1f, Ui.DIM, -1, -1);
    }

    private void albumButton(GuiGraphics g, GuidePageLayout.Rect button, int off, String glyph) {
        int by = button.y() + off;
        Ui.surface(g, button.x(), by, button.w(), button.h(), Ui.R2, Ui.PAGE_HEADER);
        Ui.outline(g, button.x(), by, button.w(), button.h(), Ui.R2, Ui.HAIRLINE);
        Ui.textCenter(g, Minecraft.getInstance().font, glyph, button.x() + button.w() / 2, by + 3, Ui.TEXT);
    }

    private void drawFlavorSection(GuiGraphics g, GuidePageLayout.FlavorSection fs, int off) {
        int ruleColor = (Ui.ACCENT & 0x00FFFFFF) | 0x55000000;
        g.fill(fs.ruleX(), fs.ruleY() + off, fs.ruleX() + fs.ruleW(), fs.ruleY() + off + 1, ruleColor);
        Font font = Minecraft.getInstance().font;
        int advance = Math.max(1, Math.round(9 * ClientConfig.textScale())) + 4;
        for (int i = 0; i < fs.lines().size(); i++) {
            int fy = fs.textY() + off + i * advance;
            if (fs.centered()) {
                Ui.textCenter(g, font, Ui.italic(fs.lines().get(i)), fs.textX() + fs.textW() / 2, fy, Ui.FLAVOR_TEXT);
            } else {
                Ui.text(g, font, Ui.italic(fs.lines().get(i)), fs.textX(), fy, Ui.FLAVOR_TEXT);
            }
        }
        for (int i = 0; i < fs.attributionLines().size(); i++) {
            int fy = fs.attrY() + off + i * advance;
            Ui.textRight(g, font, Ui.italic(fs.attributionLines().get(i)), fs.textX() + fs.textW(), fy, Ui.DIM);
        }
    }

    private void drawProblemCard(GuiGraphics g, GuidePageLayout.ProblemCard card, int off) {
        Font font = Minecraft.getInstance().font;
        for (GuidePageLayout.ProblemLine line : card.lines()) {
            int color = line.source() ? Ui.DIM : line.error() ? Ui.TEXT_ERROR : Ui.CALLOUT_WARN;
            Ui.text(g, font, line.text(), line.x(), line.y() + off, color);
        }
    }

    private void drawFooter(GuiGraphics g, GuidePageLayout.Footer footer, int off, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        if (footer.dividerY() > 0) {
            Ui.divider(g, page.contentX(), footer.dividerY() + off, page.contentW());
        }
        if (footer.nextLabelY() > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.next"), page.contentX(),
                    footer.nextLabelY() + off, Ui.DIM);
        }
        drawPills(g, footer.next(), off, mouseX, mouseY);
        if (footer.requiresLabelY() > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.requires"), page.contentX(),
                    footer.requiresLabelY() + off, Ui.DIM);
        }
        drawPills(g, footer.requires(), off, mouseX, mouseY);
    }

    private void drawPills(GuiGraphics g, List<GuidePageLayout.Pill> pills, int off, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        for (GuidePageLayout.Pill pill : pills) {
            int py = pill.y() + off;
            boolean over = hit(mouseX, mouseY, pill.x(), py, pill.w(), pill.h());
            Ui.surface(g, pill.x(), py, pill.w(), pill.h(), Ui.R2, over ? Ui.OVERLAY_1 : Ui.PAGE_HEADER);
            Ui.outline(g, pill.x(), py, pill.w(), pill.h(), Ui.R2, Ui.HAIRLINE);
            Ui.text(g, font, pill.title(), pill.x() + 4, py + (pill.h() - 8) / 2, over ? Ui.BRIGHT : Ui.TEXT);
            addClick(pill.x(), py, pill.w(), pill.h(), () -> navigate(pill.key()));
        }
    }

    private void drawScrollbar(GuiGraphics g, int mouseX, int mouseY) {
        if (page.maxScroll() <= 0) {
            return;
        }
        int viewH = page.contentBottom() - page.contentTop();
        int thumb = Math.max(16, viewH * viewH / Math.max(1, viewH + page.maxScroll()));
        int travel = Math.max(1, viewH - thumb);
        int ty = page.contentTop() + (int) Math.round(travel * (scroll / (double) page.maxScroll()));
        int sx = page.scrollbarX();
        g.fill(sx, page.contentTop(), sx + 3, page.contentBottom(), 0x22FFFFFF);
        boolean over = mouseX >= sx - 2 && mouseX <= sx + 5 && mouseY >= ty && mouseY < ty + thumb;
        g.fill(sx, ty, sx + 3, ty + thumb, over || draggingScroll ? 0xAAFFFFFF : 0x66FFFFFF);
    }

    private com.kuronami.guide.api.client.EntityPreviewContext previewContext(String style) {
        ClientModel.BookMeta bm = bookMeta();
        String bid = bm == null ? null : bm.id();
        String cid = chapterId();
        boolean unlocked = nodeKey == null || ClientProgress.isGuideReached(nodeKey)
                || !ClientProgress.isUnknownActive(node());
        return new com.kuronami.guide.api.client.EntityPreviewContext(bid, cid, nodeKey, style, unlocked);
    }

    private float modelRotation(GuidePageLayout.PlacedModelView mv) {
        GuidePageLayout.EntitySpin spin = modelSpins.get(mv);
        if (spin != null) {
            return spin.yawAt(System.currentTimeMillis(), mv.spec().rotate());
        }
        return ModelStageMath.spinYaw(mv.spec().yaw(), mv.spec().rotate(), false, false, 0f, 0L,
                System.currentTimeMillis());
    }

    private void drawDrops(GuiGraphics g, GuidePageLayout.PlacedDrops drops, int off, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        int curY = drops.y() + off;
        if (!drops.title().isEmpty()) {
            Ui.text(g, font, drops.title(), drops.x(), curY, Ui.MUTED);
            curY += drops.titleH();
        }
        int cols = Math.max(1, drops.cols());
        int cw = drops.chipW();
        int ch = drops.chipH();
        int gap = drops.gap();
        for (int i = 0; i < drops.entries().size(); i++) {
            PageDoc.DropEntry entry = drops.entries().get(i);
            int cx = drops.x() + (i % cols) * (cw + gap);
            int cy = curY + (i / cols) * (ch + gap);
            boolean over = hit(mouseX, mouseY, cx, cy, cw, ch);
            Ui.surface(g, cx, cy, cw, ch, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, cx, cy, cw, ch, Ui.R2, over ? Ui.ACCENT : Ui.HAIRLINE);
            FtbText.Token tok = FtbText.Token.item(entry.target(), entry.count());
            ItemStack stack = GuidePageScreen.stackOf(tok);
            if (!stack.isEmpty()) {
                int ix = cx + (cw - 16) / 2;
                int iy = entry.chance().isEmpty() ? cy + (ch - 16) / 2 : cy + 2;
                g.renderItem(stack, ix, iy);
                if (entry.count() > 1) {
                    g.renderItemDecorations(font, stack, ix, iy, String.valueOf(entry.count()));
                }
                if (over) {
                    if (!entry.chance().isEmpty()) {
                        hoverTip = List.of(stack.getHoverName(),
                                Component.literal(entry.chance()).withStyle(net.minecraft.ChatFormatting.GRAY));
                    } else {
                        hoverStack = stack;
                    }
                }
                ItemStack clicked = stack.copy();
                addClick(cx, cy, cw, ch, () -> showRecipes(clicked));
            }
            if (!entry.chance().isEmpty()) {
                String lbl = Ui.trimStyled(font, entry.chance(), cw - 4, false, 0.8f);
                Ui.textCenter(g, font, lbl, cx + cw / 2, cy + ch - 10, Ui.MUTED);
            }
        }
    }

    private void drawLines(GuiGraphics g, List<GuidePageLayout.Line> lines, int off, float scale, int baseColor,
                           int mouseX, int mouseY) {
        drawLines(g, lines, off, scale, baseColor, mouseX, mouseY, false, true);
    }

    private void drawLines(GuiGraphics g, List<GuidePageLayout.Line> lines, int off, float scale, int baseColor,
                           int mouseX, int mouseY, boolean italic, boolean boldTint) {
        Font font = Minecraft.getInstance().font;
        for (GuidePageLayout.Line line : lines) {
            for (GuidePageLayout.Piece piece : line.pieces()) {
                int px = piece.x();
                int py = piece.y() + off;
                int pw = piece.w();
                int ph = piece.h();
                boolean over = mouseX >= px && mouseX < px + pw && mouseY >= py && mouseY < py + ph
                        && py + ph > page.contentTop() && py < page.contentBottom();
                FtbText.Token token = piece.token();
                if (piece.icon()) {
                    ItemStack stack = tokenStack(token);
                    if (!stack.isEmpty()) {
                        float iconScale = Math.min(piece.w(), piece.h()) / 16f;
                        if (iconScale > 0f && iconScale < 1f) {
                            g.pose().pushPose();
                            g.pose().translate(px, py, 0);
                            g.pose().scale(iconScale, iconScale, 1f);
                            g.renderItem(stack, 0, 0);
                            g.pose().popPose();
                        } else {
                            g.renderItem(stack, px, py);
                        }
                        if (over) {
                            if (GuidePageScreen.isTagToken(token)) {
                                hoverTip = List.of(stack.getHoverName(), Component.literal(token.target()));
                            } else {
                                hoverStack = stack;
                            }
                        }
                        addClick(px, py, 12, 12, () -> showRecipes(stack));
                    }
                    continue;
                }
                if (token.kind() == FtbText.Token.Kind.KEYBIND) {
                    Ui.surface(g, px, py, pw, ph, Ui.R2, Ui.PAGE_HEADER);
                    Ui.outline(g, px, py, pw, ph, Ui.R2, Ui.HAIRLINE);
                    Ui.textScaled(g, font, piece.text(), px + 4, py, scale, Ui.TEXT);
                    continue;
                }
                if (token.kind() == FtbText.Token.Kind.BADGE) {
                    GuideDecorStyle.BadgeColors bc = GuideDecorStyle.badgeColors(token.badgeTone(),
                            Ui.PANEL, Ui.PAGE_HEADER, Ui.HAIRLINE, Ui.TEXT,
                            Ui.ACCENT, Ui.PAGE_HEADING, Ui.PAGE_CALLOUT_WARN, Ui.CALLOUT_WARN,
                            Tiles.GREEN, Tiles.GREEN_TEXT);
                    Ui.surface(g, px, py, pw, ph, Ui.R2, bc.bg());
                    Ui.outline(g, px, py, pw, ph, Ui.R2, bc.border());
                    String drawn = Ui.trimStyled(font, piece.text(), Math.max(4, pw - 8), bc.bold(), scale);
                    Ui.textScaled(g, font, drawn, px + 4, py, scale, bc.text());
                    continue;
                }
                if (token.kind() == FtbText.Token.Kind.ITEM && token.hasItemBadge()) {
                    GuideDecorStyle.BadgeColors bc = GuideDecorStyle.badgeColors(token.itemBadgeTone(),
                            Ui.PANEL, Ui.PAGE_HEADER, Ui.HAIRLINE, Ui.TEXT,
                            Ui.ACCENT, Ui.PAGE_HEADING, Ui.PAGE_CALLOUT_WARN, Ui.CALLOUT_WARN,
                            Tiles.GREEN, Tiles.GREEN_TEXT);
                    Ui.surface(g, px, py, pw, ph, Ui.R2, bc.bg());
                    Ui.outline(g, px, py, pw, ph, Ui.R2, over ? Ui.ACCENT : bc.border());
                    ItemStack stack = tokenStack(token);
                    if (!stack.isEmpty()) {
                        float iconScale = 12f / 16f;
                        g.pose().pushPose();
                        g.pose().translate(px + 3, py + Math.max(0, (ph - 12) / 2), 0);
                        g.pose().scale(iconScale, iconScale, 1f);
                        g.renderItem(stack, 0, 0);
                        g.pose().popPose();
                    }
                    int lh = Math.max(1, Math.round(9f * scale * ClientConfig.textScale()));
                    String drawn = Ui.trimStyled(font, piece.text(), Math.max(4, pw - 21), bc.bold(), scale);
                    Ui.textScaled(g, font, drawn, px + 17, py + Math.max(0, (ph - lh) / 2), scale, bc.text());
                    if (!stack.isEmpty()) {
                        if (over) {
                            if (GuidePageScreen.isTagToken(token)) {
                                hoverTip = List.of(stack.getHoverName(), Component.literal(token.target()));
                            } else {
                                hoverStack = stack;
                            }
                        }
                        addClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> showRecipes(stack));
                    }
                    continue;
                }
                int textX = px;
                int textW = pw;
                if (token.kind() == FtbText.Token.Kind.TOOLTIP && piece.tipIcon()) {
                    int iconSize = GuidePageLayout.tipIconSize(scale);
                    ResourceLocation tex = ResourceLocation.tryParse(token.tooltipIcon());
                    if (tex != null) {
                        int[] dims = Tiles.textureSize(tex);
                        if (dims[0] > 0 && dims[1] > 0) {
                            g.blit(tex, px, py + (ph - iconSize) / 2, iconSize, iconSize, 0, 0, dims[0], dims[1], dims[0], dims[1]);
                        }
                    }
                    textX = px + iconSize + GuidePageLayout.TIP_ICON_GAP;
                    textW = Math.max(0, pw - iconSize - GuidePageLayout.TIP_ICON_GAP);
                }
                boolean link = token.kind() == FtbText.Token.Kind.QUEST
                        || token.kind() == FtbText.Token.Kind.RECIPE
                        || token.kind() == FtbText.Token.Kind.OPEN_URL;
                int color = link || token.kind() == FtbText.Token.Kind.COMMAND ? Ui.ACCENT : baseColor;
                if (token.kind() == FtbText.Token.Kind.MARK) {
                    GuideDecorStyle.MarkColors mc = GuideDecorStyle.markColors(token.markTone(),
                            Ui.PANEL, Ui.ACCENT, Ui.CALLOUT_WARN, color);
                    int bandH = Math.max(3, Math.round(ph * 0.45f));
                    int bandY = py + ph - bandH;
                    g.fill(px, bandY, px + pw, bandY + bandH, mc.band());
                    color = mc.text();
                }
                if (italic) {
                    Ui.textScaled(g, font, Ui.italic(piece.text()), textX, py, scale, color);
                } else if (boldTint && !link && (piece.text().indexOf("§l") >= 0 || piece.text().indexOf("§L") >= 0)) {
                    Ui.textScaled(g, font, piece.text(), textX, py, scale, color);
                } else {
                    Ui.textScaled(g, font, piece.text(), textX, py, scale, color);
                }
                if (token.kind() == FtbText.Token.Kind.UNDERLINE) {
                    g.fill(px, py + ph - 1, px + pw, py + ph, GuideDecorStyle.underlineColor(Ui.PAGE_HEADING));
                }
                if (token.kind() == FtbText.Token.Kind.TOOLTIP) {
                    g.fill(textX, py + ph - 1, textX + textW, py + ph, Ui.DIM);
                    if (over) {
                        hoverTip = List.of(Component.literal(FtbText.legacyColors(token.target())));
                    }
                }
                if (link) {
                    int lineColor = over ? Ui.ACCENT : Tiles.withAlpha(Ui.ACCENT, 0.42f);
                    g.fill(px, py + ph, px + pw, py + ph + 1, lineColor);
                    addClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> activate(token));
                } else if (token.kind() == FtbText.Token.Kind.ITEM
                        || token.kind() == FtbText.Token.Kind.ENTITY
                        || token.kind() == FtbText.Token.Kind.ITEM_NAME) {
                    ItemStack stack = tokenStack(token);
                    if (!stack.isEmpty()) {
                        if (over) {
                            if (GuidePageScreen.isTagToken(token)) {
                                hoverTip = List.of(stack.getHoverName(), Component.literal(token.target()));
                            } else {
                                hoverStack = stack;
                            }
                        }
                        addClick(px, py, Math.max(1, pw), Math.max(1, ph), () -> showRecipes(stack));
                    }
                }
            }
        }
    }

    private void addClick(int x, int y, int w, int h, Runnable action) {
        int y1 = y;
        int y2 = y + h;
        if (page != null) {
            y1 = Math.max(y1, page.contentTop());
            y2 = Math.min(y2, page.contentBottom());
        }
        if (w <= 0 || y2 <= y1) {
            return;
        }
        clicks.add(new Click(x, y1, w, y2 - y1, action));
    }

    // ------------------------------------------------------------------ actions

    private void navigate(String key) {
        if (key != null && !key.isBlank()) {
            onNavigate.accept(key);
        }
    }

    private void activate(FtbText.Token token) {
        switch (token.kind()) {
            case QUEST -> {
                ClientModel m = ClientProgress.model();
                GuideLinks.ResolvedLink resolved = GuideLinks.resolveTarget(token.target(), chapterId(),
                        k -> m != null && m.nodesByKey.containsKey(k),
                        c -> m != null && m.chapters.stream().anyMatch(ch -> ch.id.equals(c)),
                        b -> m != null && BookIndexLogic.visibleBooks(m).stream().anyMatch(vb -> vb.bookId().equals(b)));
                switch (resolved.kind()) {
                    case NODE -> navigate(resolved.id());
                    case CHAPTER -> {
                        if (m != null) {
                            ClientModel.Chapter ch = m.chapters.stream()
                                    .filter(c -> c.id.equals(resolved.id())).findFirst().orElse(null);
                            if (ch != null) {
                                BookSpreadIndexScreen.open(net.minecraft.client.Minecraft.getInstance().screen,
                                        BookIndexLogic.effectiveBookId(ch), ch.id);
                            }
                        }
                    }
                    case BOOK -> BookSpreadIndexScreen.open(net.minecraft.client.Minecraft.getInstance().screen,
                            resolved.id(), null);
                    default -> {
                    }
                }
            }
            case RECIPE, ITEM -> {
                ItemStack stack = tokenStack(token);
                if (!stack.isEmpty()) {
                    showRecipes(stack);
                }
            }
            default -> {
                // urls and commands are the host screen's to open; a widget only reports its own entries
            }
        }
    }

    private static void showRecipes(ItemStack stack) {
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer != null && stack != null && !stack.isEmpty()) {
            viewer.showRecipes(stack);
        }
    }

    private ItemStack tokenStack(FtbText.Token token) {
        if (token.kind() == FtbText.Token.Kind.RECIPE) {
            ItemStack direct = stack(token.target());
            return direct.isEmpty() ? RecipeItems.resultStack(token.target()) : direct;
        }
        if (token.kind() == FtbText.Token.Kind.ITEM || token.kind() == FtbText.Token.Kind.ENTITY
                || token.kind() == FtbText.Token.Kind.ITEM_NAME) {
            return GuidePageScreen.stackOf(token);
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack stack(String id) {
        if (GuideItems.isTagRef(id)) {
            return GuidePageScreen.resolveTag(id);
        }
        ResourceLocation rl = id == null ? null : ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    // ------------------------------------------------------------------ input

    /**
     * The R/U keys over an embed: the slot under the pointer opens its recipes ({@code uses} false) or its uses.
     * Tries the embeds from the top of the draw order down, under this page's book panel.
     */
    public boolean openHoveredEmbedLookup(boolean uses) {
        if (recipeWidgets.isEmpty()) {
            return false;
        }
        RecipePanelStyle.pushBook(bookMeta());
        try {
            for (int i = recipeWidgets.size() - 1; i >= 0; i--) {
                if (recipeWidgets.get(i).openHoveredLookup(uses)) {
                    return true;
                }
            }
        } finally {
            RecipePanelStyle.popBook();
        }
        return false;
    }

    /** Offers a press inside the page; the widgets take theirs first, then links and album rows. */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
            return false;
        }
        boolean inBody = page != null && mouseY >= page.contentTop() && mouseY < page.contentBottom();
        if (!inBody) {
            return false;
        }
        for (GuideSceneWidget widget : sceneWidgets) {
            if (widget.mouseClicked(mouseX, mouseY, button)) {
                dragScene = widget;
                return true;
            }
        }
        for (GuideRecipeWidget widget : recipeWidgets) {
            if (widget.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
        }
        for (PartHit hit : partHits) {
            if (mouseX >= hit.x() && mouseX < hit.x() + hit.w()
                    && mouseY >= hit.y() && mouseY < hit.y() + hit.h()
                    && GuideClientApi.clickPart(hit.context(), mouseX - hit.x(), mouseY - hit.originY(), button)) {
                return true;
            }
        }
        if (button != 0) {
            return false;
        }
        for (ModelHit mh : modelHits) {
            if (mouseX >= mh.x() && mouseX < mh.x() + mh.w()
                    && mouseY >= mh.y() && mouseY < mh.y() + mh.h()) {
                float curYaw = modelRotation(mh.view());
                modelSpins.put(mh.view(), new GuidePageLayout.EntitySpin(curYaw, true, 0L));
                dragModel = mh.view();
                modelDragLastX = mouseX;
                return true;
            }
        }
        int scrollBarX = page != null ? page.scrollbarX() : (x + w - 6);
        if (page != null && mouseX >= scrollBarX - 2 && mouseX <= scrollBarX + 5
                && mouseY >= page.contentTop() && mouseY < page.contentBottom() && page.maxScroll() > 0) {
            draggingScroll = true;
            dragScrollTo(mouseY);
            return true;
        }
        for (Click click : clicks) {
            if (mouseX >= click.x() && mouseX < click.x() + click.w()
                    && mouseY >= click.y() && mouseY < click.y() + click.h()) {
                click.action().run();
                return true;
            }
        }
        return false;
    }

    /** Turns a dragged scene or 3D model stage, drags the scrollbar, or does nothing. */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragModel != null) {
            double delta = mouseX - modelDragLastX;
            modelDragLastX = mouseX;
            GuidePageLayout.EntitySpin spin = modelSpins.get(dragModel);
            if (spin == null) {
                spin = new GuidePageLayout.EntitySpin(modelRotation(dragModel), true, 0L);
                modelSpins.put(dragModel, spin);
            }
            spin.angle += (float) delta * 0.7f;
            return true;
        }
        if (dragScene != null) {
            return dragScene.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        if (draggingScroll) {
            dragScrollTo(mouseY);
            return true;
        }
        return false;
    }

    /** Ends a scene/model turn or a scrollbar drag. */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean was = dragModel != null || dragScene != null || draggingScroll;
        if (dragModel != null) {
            GuidePageLayout.EntitySpin spin = modelSpins.get(dragModel);
            if (spin != null) {
                spin.dragging = false;
                spin.releasedAtMs = System.currentTimeMillis();
            }
            dragModel = null;
        }
        if (dragScene != null) {
            dragScene.mouseReleased(mouseX, mouseY, button);
            dragScene = null;
        }
        draggingScroll = false;
        return was;
    }

    /** Scrolls the body by the wheel when the pointer is over the page. */
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaY) {
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h || page == null) {
            return false;
        }
        if (net.minecraft.client.gui.screens.Screen.hasControlDown()) {
            for (GuideSceneWidget widget : sceneWidgets) {
                if (widget.mouseScrolled(mouseX, mouseY, deltaY)) {
                    return true;
                }
            }
        }
        if (page.maxScroll() <= 0) {
            return false;
        }
        scroll = (int) Math.max(0, Math.min(page.maxScroll(), scroll - deltaY * 18));
        return true;
    }

    private void dragScrollTo(double mouseY) {
        if (page == null) {
            return;
        }
        int viewH = page.contentBottom() - page.contentTop();
        int thumb = Math.max(16, viewH * viewH / Math.max(1, viewH + page.maxScroll()));
        int travel = Math.max(1, viewH - thumb);
        double ratio = (mouseY - page.contentTop() - thumb / 2.0) / travel;
        scroll = (int) Math.round(Math.max(0, Math.min(1, ratio)) * page.maxScroll());
    }

    // ------------------------------------------------------------------ measurer

    /** What only the game can answer, for the widget's rectangle: the page screen's own rules, without a screen. */
    private final class WidgetMeasurer implements GuidePageLayout.Measurer {

        @Override
        public int lineHeight(float scale) {
            return Math.max(1, Math.round(9f * scale * ClientConfig.textScale()));
        }

        @Override
        public int width(String text, float scale) {
            return Ui.textWidthScaled(Minecraft.getInstance().font, text, scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return GuidePageLayout.wrapLines(text, firstWidth, width,
                    s -> Ui.textWidthScaled(Minecraft.getInstance().font, s, scale));
        }

        @Override
        public String display(FtbText.Token token) {
            ItemStack stack = tokenStack(token);
            return stack.isEmpty() ? token.text() : stack.getHoverName().getString();
        }

        @Override
        public int sceneHeight(String target, int width) {
            Optional<GuideScene> loaded = scene(target);
            if (loaded.isEmpty()) {
                return 0;
            }
            GuideScene scene = loaded.get();
            return scene.frameHeight() + sceneControlsHeight(target);
        }

        @Override
        public int sceneControlsHeight(String target) {
            Optional<GuideScene> loaded = scene(target);
            if (loaded.isEmpty()) {
                return 0;
            }
            GuideScene scene = loaded.get();
            boolean row = com.kuronami.guide.scene.SceneOptions.resolve(scene.spec(), bookFeatures())
                    .unifiedBarShown(scene.hasLayers(), scene.hasInteractiveAnnotations(), true);
            return row ? GuideScene.CONTROLS : 0;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth) {
            ResourceLocation rl = ResourceLocation.tryParse(target);
            int[] size = rl == null ? new int[] {0, 0} : Tiles.textureSize(rl);
            int iw = declaredWidth > 0 ? declaredWidth : size[0];
            int ih = declaredHeight > 0 ? declaredHeight : size[1];
            if (iw <= 0 || ih <= 0) {
                return new GuidePageLayout.Size(0, 0);
            }
            if (iw > maxWidth) {
                ih = (int) Math.max(1, Math.round((double) ih * maxWidth / iw));
                iw = maxWidth;
            }
            return new GuidePageLayout.Size(iw, ih);
        }

        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            if (!recipeEmbedsOn()) {
                return new GuidePageLayout.Size(0, 0);
            }
            List<EmbeddedRecipe> all = PageTargets.embedAll(target);
            return all.isEmpty() ? new GuidePageLayout.Size(0, 0)
                    : new GuidePageLayout.Size(all.get(0).width(), all.get(0).height());
        }

        @Override
        public GuidePageLayout.EmbedLayout embedLayout(String target) {
            if (!recipeEmbedsOn()) {
                return new GuidePageLayout.EmbedLayout(0, 0, 0);
            }
            List<EmbeddedRecipe> all = PageTargets.embedAll(target);
            if (all.isEmpty()) {
                return new GuidePageLayout.EmbedLayout(0, 0, 0);
            }
            int ew = 0;
            int eh = 0;
            for (EmbeddedRecipe recipe : all) {
                ew = Math.max(ew, recipe.width());
                eh = Math.max(eh, recipe.height());
            }
            return new GuidePageLayout.EmbedLayout(ew, eh, all.size());
        }

        @Override
        public int partHeight(String target, Map<String, String> args, int maxWidth) {
            if (!GuideClientApi.hasPart(target)) {
                return 0;
            }
            ResourceLocation id = ResourceLocation.tryParse(target);
            if (id == null) {
                return 0;
            }
            PartContext context = new PartContext(nodeKey, id, args, PartClient.dataFor(nodeKey, target, args));
            return GuideClientApi.measurePart(context, maxWidth);
        }

        @Override
        public String keybindText(String target) {
            return "[" + Component.keybind(target == null ? "" : target).getString() + "]";
        }

        @Override
        public List<GuidePageLayout.Related> subPages(String chapterId) {
            ClientModel model = ClientProgress.model();
            if (model == null) {
                return List.of();
            }
            String id = chapterId == null || chapterId.isEmpty() ? GuidePageView.this.chapterId() : chapterId;
            String current = GuidePageView.this.chapterId();
            if (id != null && id.indexOf(':') < 0 && id.indexOf('/') < 0 && current != null
                    && current.indexOf(':') >= 0) {
                id = current.substring(0, current.indexOf(':')) + ":" + id;
            }
            ClientModel.Chapter chapter = chapterById(model, id);
            if (chapter == null) {
                return List.of();
            }
            List<GuidePageLayout.Related> out = new ArrayList<>();
            for (ClientModel.Node entry : chapter.nodes.values()) {
                if (ClientProgress.visible(entry.key)) {
                    out.add(new GuidePageLayout.Related(entry.key,
                            entry.title == null ? entry.id : entry.title.getString()));
                }
            }
            return out;
        }

        @Override
        public int questCardHeight(String target, String title, int width) {
            // the widget shows a quest card as its title row (a link to that entry); the full strip is the
            // standard screen's quest band, which a headless page does not own
            if (!showTasks) {
                return 0;
            }
            ClientModel model = ClientProgress.model();
            if (model == null || target == null || target.isBlank()) {
                return 0;
            }
            String resolved = GuideLinks.resolveQuestTarget(target, chapterId());
            if (resolved.equals(nodeKey)) {
                return 0;
            }
            ClientModel.Node found = model.nodesByKey.get(resolved);
            if (found == null) {
                return 0;
            }
            ClientModel.Chapter chapter = model.chapterOf.get(resolved);
            if (chapter != null && ClientProgress.chapterAlwaysHidden(chapter.id)) {
                return 0;
            }
            if (!ClientProgress.visible(resolved)) {
                return 0;
            }
            return lineHeight(1f) + 6;
        }

        @Override
        public boolean conditionTrue(String condition) {
            return PageTargets.conditionHolds(nodeKey, condition);
        }

        @Override
        public boolean buttonDone(String eventId, String when) {
            return when != null && PageTargets.conditionHolds(nodeKey, when);
        }
    }

    private Optional<GuideScene> scene(String target) {
        long revision = ClientProgress.revision();
        if (revision != scenesRevision) {
            scenesRevision = revision;
            scenes.clear();
        }
        return scenes.computeIfAbsent(target, PageTargets::scene);
    }

    /** A hit inside the rectangle, and inside the body band so a block scrolled under the header is not hovered. */
    private boolean hit(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h
                && (page == null || (mouseY >= page.contentTop() && mouseY < page.contentBottom()));
    }
}
