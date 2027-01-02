package com.kuronami.guide.client;

import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.api.client.GuideEntityWidget;
import com.kuronami.guide.api.client.GuidePageWidget;
import com.kuronami.guide.api.client.GuideRecipeWidget;
import com.kuronami.guide.api.client.GuideSceneWidget;
import com.kuronami.guide.api.client.PartContext;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A book drawn entirely from its own vessel: the {@code backdrop}, the {@code frame} and the {@code slots} placed on
 * it, with no fixed header band, back row or single sheet. It opens when the book's effective layout is
 * {@code "canvas"} and its frame places at least one slot (see {@link #openIfCanvas}); every other book keeps the
 * standard page, index and tree screens.
 * <p>
 * Each slot is placed by {@link CanvasLayout}, backed by its own surface ({@link FrameDraw#drawSurface}) and clipped
 * to its padded content rectangle. What it holds is chosen by its {@code kind}: the standard page body, a 3D scene,
 * a recipe embed, the entry's title, one of five navigations, tasks and rewards, related entries, a search field,
 * control buttons, an image, a template text, or a registered page piece. A frame may place several slots of one
 * kind, so one screen can hold a body, a tree beside it and a tab bar under it at once.
 * <p>
 * The screen owns nothing global: it applies its book's palette and click sound in {@code init} and puts the
 * player's own look back in {@code removed}, so another mod's book (or the HUD) never keeps this book's colours.
 */
final class CanvasBookScreen extends GuideScreen implements com.kuronami.guide.api.client.ExpandedSceneParent {

    private static final int ROW_H = 18;
    private static final int ENTRY_H = 16;
    private static final int PILL_H = 14;
    private static final int NAV_STEP = 18;
    private static final int GRID_CELL_H = 42;

    private final Screen parent;
    private final String bookIdParam;
    private final String chapterIdParam;
    @Nullable
    private String nodeKey;

    private ClientModel model;
    private ClientModel.Node node;
    private ClientModel.Chapter chapter;
    private String bookId;
    private String chapterId = "";
    private ClientModel.BookMeta bookMeta;
    /** Set for the hop to the full-screen scene viewer: that visit must not tear this screen down. */
    private boolean openingExpandedScene;
    private BookShell shell = BookShell.EMPTY;
    private BookShell.FrameSpec frameSpec = BookShell.FrameSpec.EMPTY;
    private GuidePageLayout.Rect frameRect = new GuidePageLayout.Rect(0, 0, 0, 0);

    private long openedAtNanos;
    private boolean playedOpenSound;
    private GuideSearchOverlay search;
    private String builtFor;
    private String builtForBook;
    private final Map<Integer, Integer> savedStripScroll = new HashMap<>();
    private final Map<Integer, String> savedStripSelected = new HashMap<>();
    private final Set<String> expandedChapters = new LinkedHashSet<>();
    private final List<Slot> slots = new ArrayList<>();
    private final List<Tip> tips = new ArrayList<>();

    private CanvasBookScreen(Screen parent, @Nullable String bookId, @Nullable String chapterId,
                             @Nullable String nodeKey) {
        super(Component.literal(""));
        this.parent = parent;
        this.bookIdParam = bookId;
        this.chapterIdParam = chapterId;
        this.nodeKey = nodeKey;
    }

    /**
     * Opens the canvas screen when the book's effective layout is {@code "canvas"} ({@code frame.layout} or
     * {@code features.page_layout}) and its frame places at least one slot; otherwise nothing happens and the
     * caller keeps its standard route (an empty canvas is a plain page, never a blank screen). Whether it opened.
     */
    static boolean openIfCanvas(@Nullable Screen parent, @Nullable String bookId, @Nullable String chapterId,
                                @Nullable String nodeKey) {
        ClientModel m = ClientProgress.model();
        if (m == null || bookId == null || bookId.isEmpty()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientModel.BookMeta meta = m.bookMeta(bookId);
        BookShell shell = meta == null ? BookShell.EMPTY
                : meta.shell().resolved(mc == null ? null : mc.getResourceManager());
        if (!isCanvas(meta, shell) || mc == null) {
            return false;
        }
        GuiCompat.setScreen(mc, new CanvasBookScreen(parent, bookId, chapterId, nodeKey));
        return true;
    }

    /** Whether a book draws itself from a canvas: its layout is {@code "canvas"} and its frame places slots. */
    static boolean isCanvas(@Nullable ClientModel.BookMeta meta, BookShell shell) {
        BookShell.FrameSpec frame = shell == null ? BookShell.FrameSpec.EMPTY : shell.frame();
        boolean canvas = "canvas".equals(frame.layout()) || (meta != null && "canvas".equals(meta.pageLayout()));
        return canvas && !frame.slots().isEmpty();
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void init() {
        PendingToasts.clearSuspend();
        resolveEntry();
        applyBookContext();
        if (nodeKey != null) {
            BookReadState.get().markRead(nodeKey);
        }
        if (!playedOpenSound) {
            String open = shell.sounds().open();
            if (open != null) {
                ProgressFeedback.bookOpen(open);
            }
            playedOpenSound = true;
        }
        ensureSlots();
        if (openedAtNanos == 0) {
            openedAtNanos = System.nanoTime();
        }
    }

    @Override
    public void markOpeningExpandedScene() {
        openingExpandedScene = true;
    }

    @Override
    public void removed() {
        super.removed();
        if (openingExpandedScene) {
            openingExpandedScene = false;
            PendingToasts.flushIfNotSuspended(() -> {
            });
            return;
        }
        // the book's look and click sound never outlive this screen: another mod's book or the HUD
        // opened next applies its own, so restoring here is always safe
        Ui.applyBookLook((ClientModel.BookMeta) null);
        ProgressFeedback.setClickSoundOverride(null);
        PendingToasts.flushIfNotSuspended(() -> {
            QuestToast.flushPending();
            ExperienceToast.flushPending();
            RewardToast.flushPending();
        });
        if (nodeKey != null) {
            PartClient.forgetPage(nodeKey);
        }
    }

    /** Escape on the canvas book itself closes straight to the game; one level back is Backspace (or the back button). */
    private void closeToGame() {
        String close = shell.sounds().close();
        if (close != null) {
            ProgressFeedback.bookOpen(close);
        } else {
            ProgressFeedback.click();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            GuiCompat.setScreen(mc, null);
        }
    }

    @Override
    public void onClose() {
        String close = shell.sounds().close();
        if (close != null) {
            ProgressFeedback.bookOpen(close);
        } else {
            ProgressFeedback.click();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            GuiCompat.setScreen(mc, parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        if (bookMeta != null && bookMeta.pauseGameOverride() != null) {
            return bookMeta.pauseGameOverride();
        }
        return model != null && bookId != null && model.fileSettingsFor(bookId).pauseGame;
    }

    /** A live bundle or resource change: re-read the entry, rebuild the slots and their widgets, keep the scroll. */
    void onHotReload() {
        builtFor = null;
        search = null;
        resolveEntry();
        applyBookContext();
        ensureSlots();
        if (node == null) {
            onClose();
        }
    }

    // ------------------------------------------------------------------ entry resolution and switching

    private void resolveEntry() {
        model = ClientProgress.model();
        node = null;
        chapter = null;
        if (model == null) {
            nodeKey = null;
            return;
        }
        if (nodeKey != null) {
            ClientModel.Node wanted = model.nodesByKey.get(nodeKey);
            if (wanted != null) {
                node = wanted;
                chapter = model.chapterOf.get(nodeKey);
            }
        }
        if (node == null) {
            ClientModel.Chapter start = chapterById(model, chapterIdParam);
            node = firstVisible(start);
            if (node == null) {
                for (ClientModel.Chapter c : BookIndexLogic.chaptersOf(model, bookIdParam, chapterIdParam)) {
                    node = firstVisible(c);
                    if (node != null) {
                        break;
                    }
                }
            }
            nodeKey = node == null ? null : node.key;
            chapter = node == null ? null : model.chapterOf.get(nodeKey);
        }
        chapterId = chapter == null ? (chapterIdParam == null ? "" : chapterIdParam) : chapter.id;
        if (chapterId != null && !chapterId.isEmpty()) {
            expandedChapters.add(chapterId);
        }
    }

    @Nullable
    private static ClientModel.Node firstVisible(@Nullable ClientModel.Chapter c) {
        if (c == null) {
            return null;
        }
        for (ClientModel.Node n : c.nodes.values()) {
            if (ClientProgress.visible(n.key)) {
                return n;
            }
        }
        return null;
    }

    private void applyBookContext() {
        bookId = chapter == null ? bookIdParam : BookIndexLogic.effectiveBookId(chapter);
        bookMeta = model == null || bookId == null ? null : model.bookMeta(bookId);
        Ui.applyBookLook(bookMeta);
        Minecraft mc = Minecraft.getInstance();
        shell = bookMeta == null ? BookShell.EMPTY
                : bookMeta.shell().resolved(mc == null ? null : mc.getResourceManager());
        frameSpec = shell.frame();
        frameRect = FrameDraw.computeFrameRect(width, height, frameSpec, false);
        ProgressFeedback.setClickSoundOverride(shell.sounds().click());
    }

    /** Goes to another entry in place (a link, a pill, a nav row, a search hit): the book stays open. */
    private void switchEntry(@Nullable String targetKey) {
        if (targetKey == null || targetKey.isEmpty() || targetKey.equals(nodeKey)) {
            return;
        }
        ClientModel m = ClientProgress.model();
        ClientModel.Node target = m == null ? null : m.nodesByKey.get(targetKey);
        if (target == null || !ClientProgress.visible(targetKey)) {
            return;
        }
        if (ProgressScreen.refused()) {
            return;
        }
        if (ProgressScreen.refusesDetails(target)) {
            ProgressFeedback.locked();
            return;
        }
        // a link may cross into another book: when that book is not a canvas, the standard page draws it
        ClientModel.Chapter targetChapter = m.chapterOf.get(targetKey);
        String targetBook = BookIndexLogic.effectiveBookId(targetChapter);
        ClientModel.BookMeta targetMeta = targetBook == null ? null : m.bookMeta(targetBook);
        Minecraft mc = Minecraft.getInstance();
        BookShell targetShell = targetMeta == null ? BookShell.EMPTY
                : targetMeta.shell().resolved(mc == null ? null : mc.getResourceManager());
        if (!isCanvas(targetMeta, targetShell)) {
            GuidePageScreen.open(parent, targetKey);
            return;
        }
        if (nodeKey != null) {
            PartClient.forgetPage(nodeKey);
        }
        nodeKey = targetKey;
        node = target;
        model = m;
        chapter = targetChapter;
        chapterId = chapter == null ? chapterId : chapter.id;
        if (chapterId != null && !chapterId.isEmpty()) {
            expandedChapters.add(chapterId);
        }
        BookReadState.get().markRead(targetKey);
        ProgressFeedback.bookFlip(shell.sounds().flip());
        applyBookContext();
        ensureSlots();
    }

    /** The visible entries of the book in reading order, for the arrow keys. */
    private List<String> entryOrder() {
        List<String> out = new ArrayList<>();
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return out;
        }
        for (ClientModel.Chapter c : BookIndexLogic.chaptersOf(m, bookId, chapterId)) {
            for (ClientModel.Node n : c.nodes.values()) {
                if (ClientProgress.visible(n.key)) {
                    out.add(n.key);
                }
            }
        }
        return out;
    }

    private void stepEntry(int dir) {
        List<String> order = entryOrder();
        int at = order.indexOf(nodeKey);
        if (at < 0 || order.size() < 2) {
            return;
        }
        switchEntry(order.get(Math.floorMod(at + dir, order.size())));
    }

    // ------------------------------------------------------------------ widgets

    private static final class Slot {
        final BookShell.SlotSpec spec;
        GuidePageLayout.Rect outer = new GuidePageLayout.Rect(0, 0, 0, 0);
        GuidePageLayout.Rect inner = new GuidePageLayout.Rect(0, 0, 0, 0);
        GuidePageWidget body;
        GuideSceneWidget scene;
        GuideRecipeWidget recipe;
        GuideEntityWidget entity;
        com.kuronami.guide.api.client.GuideModelWidget modelView;
        int scroll;
        int maxScroll;
        final List<Hit> hits = new ArrayList<>();
        // B-4 horizontal strip drag & auto-follow state
        GuidePageLayout.Rect stripTrack = new GuidePageLayout.Rect(0, 0, 0, 0);
        final List<Hit> stripArrowHits = new ArrayList<>();
        boolean stripDragging;
        boolean stripDragMoved;
        double stripDragStartX;
        int stripScrollStart;
        String stripLastSelected;

        Slot(BookShell.SlotSpec spec) {
            this.spec = spec;
        }
    }

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record Tip(List<Component> lines, int x, int y) {
    }

    /** Makes (or keeps) one runtime slot per written slot; rebuilt only when the entry or book changed. */
    private void ensureSlots() {
        String key = nodeKey + "|" + bookId;
        if (key.equals(builtFor)) {
            return;
        }
        if (Objects.equals(bookId, builtForBook)) {
            for (int i = 0; i < slots.size(); i++) {
                Slot prev = slots.get(i);
                if ("nav".equals(prev.spec.kind()) && "strip".equalsIgnoreCase(prev.spec.mode())) {
                    savedStripScroll.put(i, prev.scroll);
                    if (prev.stripLastSelected != null) {
                        savedStripSelected.put(i, prev.stripLastSelected);
                    }
                }
            }
        } else {
            savedStripScroll.clear();
            savedStripSelected.clear();
            builtForBook = bookId;
        }
        builtFor = key;
        slots.clear();
        List<BookShell.SlotSpec> specs = frameSpec.slots();
        for (int idx = 0; idx < specs.size(); idx++) {
            BookShell.SlotSpec spec = specs.get(idx);
            Slot slot = new Slot(spec);
            if ("nav".equals(spec.kind()) && "strip".equalsIgnoreCase(spec.mode())) {
                Integer prevScroll = savedStripScroll.get(idx);
                if (prevScroll != null) {
                    slot.scroll = prevScroll;
                }
                slot.stripLastSelected = savedStripSelected.get(idx);
            }
            switch (spec.kind()) {
                case "body" -> slot.body = GuidePageWidget.forEntry(nodeKey)
                        .excludeKinds(new LinkedHashSet<>(spec.exclude()))
                        .showHeader(false)
                        .showTasks(false)
                        .showFooter(false)
                        .requestPartsItself(false)
                        .setDeferTooltips(true)
                        .onNavigate(this::switchEntry);
                case "scene" -> {
                    slot.scene = spec.target() != null
                            ? GuideSceneWidget.forTarget(spec.target())
                            : GuideSceneWidget.forEntry(nodeKey, spec.index());
                    slot.scene.setDeferTooltips(true);
                    ClientModel.BookFeatures bf = bookMeta == null ? null : bookMeta.features();
                    slot.scene.setBookSceneSwitches(
                            bf == null ? null : bf.sceneControls(), bf == null ? null : bf.sceneMaterials(),
                            bf == null ? null : bf.sceneLayers(), bf == null ? null : bf.sceneReset(),
                            bf == null ? null : bf.sceneTooltip(), bf == null ? null : bf.sceneRotate(),
                            bf == null ? null : bf.sceneExpand());
                }
                case "recipe" -> {
                    slot.recipe = spec.target() != null
                            ? GuideRecipeWidget.forSpec(spec.target())
                            : GuideRecipeWidget.forEntry(nodeKey, spec.index());
                    slot.recipe.setDeferTooltips(true);
                }
                case "entity" -> {
                    slot.entity = spec.target() != null
                            ? GuideEntityWidget.forTarget(spec.target())
                            : GuideEntityWidget.forEntry(nodeKey, spec.index());
                    applyEntityProps(slot.entity, spec);
                }
                case "model_view" -> {
                    slot.modelView = spec.target() != null
                            ? com.kuronami.guide.api.client.GuideModelWidget.forTarget(spec.target())
                            : com.kuronami.guide.api.client.GuideModelWidget.forEntry(nodeKey, spec.index());
                    applyModelProps(slot.modelView, spec);
                }
                default -> {
                }
            }
            slots.add(slot);
        }
        requestAllParts();
    }

    /** Asks once for every page piece: the part slots and the {@code {part:}} rows inside the body. */
    private void requestAllParts() {
        if (nodeKey == null) {
            return;
        }
        List<PageDoc.PartRow> parts = new ArrayList<>();
        for (Slot slot : slots) {
            if ("part".equals(slot.spec.kind()) && slot.spec.target() != null) {
                parts.add(new PageDoc.PartRow(slot.spec.target(), slot.spec.props()));
            }
        }
        if (node != null && node.description != null) {
            GuidePageView.collectParts(PageDoc.parse(node.description), parts);
        }
        if (!parts.isEmpty()) {
            PartClient.requestPage(nodeKey, parts, null);
        }
    }

    @Nullable
    private PartContext partContext(BookShell.SlotSpec spec) {
        String target = spec.target();
        if (target == null || nodeKey == null) {
            return null;
        }
        Identifier id = Identifier.tryParse(target);
        if (id == null) {
            return null;
        }
        return new PartContext(nodeKey, id, spec.props(), PartClient.dataFor(nodeKey, target, spec.props()));
    }

    private GuideSearchOverlay searchOverlay() {
        if (search == null) {
            search = new GuideSearchOverlay(font, this::switchEntry);
        }
        return search;
    }

    // ------------------------------------------------------------------ rendering

    private double elapsedSeconds() {
        return openedAtNanos == 0 ? 0 : (System.nanoTime() - openedAtNanos) / 1e9;
    }

    private FrameRenderContext frameContext(@Nullable GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        return new FrameRenderContext(g, bookId, "canvas", "page", width, height,
                frameRect.x(), frameRect.y(), frameRect.w(), frameRect.h(), mouseX, mouseY, partialTick,
                elapsedSeconds());
    }

    private FrameRenderContext pressFrameContext(int mouseX, int mouseY) {
        GuidePageLayout.Rect r = FrameDraw.computeFrameRect(width, height, frameSpec, false);
        return new FrameRenderContext(null, bookId, "canvas", "page", width, height,
                r.x(), r.y(), r.w(), r.h(), mouseX, mouseY, 0f, elapsedSeconds());
    }

    @Override
    public void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        tips.clear();
        boolean searchOpen = searchOverlay().isOpen();
        int slotMouseX = searchOpen ? -1 : mouseX;
        int slotMouseY = searchOpen ? -1 : mouseY;
        FrameRenderContext ctx = frameContext(g, mouseX, mouseY, partialTick);
        FrameDraw.drawBackdrop(g, width, height, shell, ctx, () -> renderBlurredBackground(partialTick));
        // the frame is the book's own: with no surface written nothing is drawn around the slots
        FrameDraw.drawFrame(g, frameSpec, ctx, null);
        for (Slot slot : slots) {
            drawSlot(g, slot, slotMouseX, slotMouseY, partialTick);
        }
        FrameDraw.drawForeground(g, frameSpec, ctx);
        if (!searchOpen) {
            // deferred widget tooltips go last: above every slot's scissor and surface, front slot first
            for (int i = slots.size() - 1; i >= 0; i--) {
                drawWidgetTooltips(slots.get(i), g, mouseX, mouseY);
            }
            for (Tip tip : tips) {
                Ui.tooltip(g, font, tip.lines(), tip.x(), tip.y());
            }
        }
        if (searchOpen) {
            searchOverlay().render(g, width, height, mouseX, mouseY);
        }
    }

    private void drawWidgetTooltips(Slot slot, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (slot.body != null) {
            slot.body.renderTooltips(g, mouseX, mouseY);
        }
        if (slot.scene != null) {
            slot.scene.renderTooltips(g, mouseX, mouseY);
        }
        if (slot.recipe != null) {
            RecipePanelStyle.pushBook(bookMeta);
            try {
                slot.recipe.renderTooltips(g, mouseX, mouseY);
            } finally {
                RecipePanelStyle.popBook();
            }
        }
    }

    private void drawSlot(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, float partialTick) {
        slot.outer = CanvasLayout.resolveSlot(slot.spec, frameRect, width, height);
        slot.inner = new GuidePageLayout.Rect(0, 0, 0, 0);
        slot.hits.clear();
        slot.stripArrowHits.clear();
        slot.maxScroll = 0;
        if (slot.outer.w() <= 0 || slot.outer.h() <= 0 || hidden(slot)) {
            slot.outer = new GuidePageLayout.Rect(0, 0, 0, 0);
            return;
        }
        FrameDraw.drawSurface(g, slot.outer.x(), slot.outer.y(), slot.outer.w(), slot.outer.h(),
                slot.spec.surface());
        slot.inner = CanvasLayout.innerRect(slot.outer, slot.spec.padding());
        GuidePageLayout.Rect inner = slot.inner;
        g.enableScissor(inner.x(), inner.y(), inner.right(), inner.bottom());
        try {
            switch (slot.spec.kind()) {
                case "body" -> {
                    if (slot.body != null) {
                        slot.body.render(g, inner.x(), inner.y(), inner.w(), inner.h(), mouseX, mouseY,
                                partialTick);
                    }
                    if (node != null) {
                        ClientProgress.drawPageCornerStamp(g, node, inner.x(), inner.y(), inner.w(), inner.h(), 4);
                    }
                }
                case "scene" -> {
                    if (slot.scene != null) {
                        com.kuronami.guide.scene.GuideScene.setThemeAccent(Ui.ACCENT);
                        slot.scene.render(g, inner.x(), inner.y(), inner.w(), inner.h(), mouseX, mouseY,
                                partialTick);
                    }
                }
                case "entity" -> {
                    if (slot.entity != null) {
                        slot.entity.render(g, inner.x(), inner.y(), inner.w(), inner.h(), mouseX, mouseY,
                                partialTick);
                    }
                }
                case "model_view" -> {
                    if (slot.modelView != null) {
                        slot.modelView.render(g, inner.x(), inner.y(), inner.w(), inner.h(), mouseX, mouseY,
                                partialTick);
                    }
                }
                case "recipe" -> drawRecipe(g, slot, mouseX, mouseY, partialTick);
                case "title" -> drawTitle(g, slot);
                case "nav" -> drawNav(g, slot, mouseX, mouseY);
                case "tasks" -> drawTasks(g, slot, mouseX, mouseY);
                case "related" -> drawRelated(g, slot, mouseX, mouseY);
                case "search" -> drawSearch(g, slot, mouseX, mouseY);
                case "controls" -> drawControls(g, slot, mouseX, mouseY);
                case "image" -> drawImage(g, slot);
                case "text" -> drawText(g, slot);
                case "part" -> {
                    PartContext context = partContext(slot.spec);
                    if (context != null) {
                        GuideClientApi.renderPart(context, g, inner.x(), inner.y(), inner.w(), mouseX, mouseY);
                    }
                }
                default -> {
                }
            }
        } finally {
            g.disableScissor();
        }
    }

    /** Whether a slot's {@code when} expression is false or {@code hide_when_empty} has nothing to show. */
    private boolean hidden(Slot slot) {
        String when = slot.spec.when();
        if (when != null && !when.isBlank() && !PageTargets.conditionHolds(nodeKey, when)) {
            return true;
        }
        if (!propBool(slot.spec, "hide_when_empty", false)) {
            return false;
        }
        return switch (slot.spec.kind()) {
            case "scene" -> slot.scene == null || !slot.scene.isAvailable();
            case "entity" -> slot.entity == null || !slot.entity.isAvailable();
            case "model_view" -> slot.modelView == null || !slot.modelView.isAvailable();
            case "recipe" -> slot.recipe == null || !slot.recipe.isAvailable();
            case "tasks" -> node == null || (node.tasks.isEmpty() && node.rewards.isEmpty());
            case "related" -> relatedNext().isEmpty() && relatedRequires().isEmpty();
            default -> false;
        };
    }

    private static void applyEntityProps(GuideEntityWidget widget, BookShell.SlotSpec spec) {
        String style = spec.props().get("style");
        boolean sil = propBool(spec, "silhouette", false);
        if ((style != null && !style.isBlank()) || sil) {
            widget.setStyle(PageTargets.normalizeEntityStyle(style, sil));
        }
        Integer tint = PageTargets.parseColor(spec.props().get("tint"));
        if (tint != null) {
            widget.setTint(tint);
        }
        if (spec.props().containsKey("scale")) {
            widget.setScale(propFloat(spec, "scale", 1.0f));
        }
        if (spec.props().containsKey("offset")) {
            widget.setOffset(propFloat(spec, "offset", 0.0f));
        }
        if (spec.props().containsKey("rotate")) {
            widget.setAutoRotate(propBool(spec, "rotate", true));
        }
        String nbt = spec.props().get("nbt");
        if (nbt != null && !nbt.isBlank()) {
            widget.setNbt(nbt);
        }
    }

    private void applyModelProps(com.kuronami.guide.api.client.GuideModelWidget widget, BookShell.SlotSpec spec) {
        Map<String, String> p = spec.props();
        if (p.containsKey("mode")) {
            widget.setMode(p.get("mode"));
        }
        String style = p.get("style");
        boolean sil = propBool(spec, "silhouette", false);
        String effectiveStyle = (style != null && !style.isBlank()) || sil
                ? PageTargets.normalizeEntityStyle(style, sil) : "normal";
        widget.setStyle(effectiveStyle);
        Integer tint = PageTargets.parseColor(p.get("tint"));
        if (tint != null) {
            widget.setTint(tint);
        }
        if (p.containsKey("scale") && !ModelStageMath.isAutoScale(p.get("scale"))) {
            widget.setScale(propFloat(spec, "scale", 1.0f));
        }
        if (p.containsKey("rotate")) {
            widget.setAutoRotate(propBool(spec, "rotate", true));
        }
        if (p.containsKey("yaw")) {
            widget.setYaw(propFloat(spec, "yaw", -35f));
        }
        if (p.containsKey("pitch")) {
            widget.setPitch(propFloat(spec, "pitch", 18f));
        }
        if (p.containsKey("block_state")) {
            widget.setBlockState(p.get("block_state"));
        }
        if (p.containsKey("nbt")) {
            widget.setNbt(p.get("nbt"));
        }
        widget.setEquipment(p.get("head"), p.get("chest"), p.get("legs"), p.get("feet"),
                p.get("mainhand"), p.get("offhand"));
        boolean unlocked = nodeKey == null || ClientProgress.isGuideReached(nodeKey)
                || !ClientProgress.isUnknownActive(node);
        widget.setContext(new com.kuronami.guide.api.client.EntityPreviewContext(
                bookId, chapterId, nodeKey, effectiveStyle, unlocked));
    }

    private void drawRecipe(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (slot.recipe == null || slot.inner.w() <= 0 || slot.inner.h() <= 0) {
            return;
        }
        RecipePanelStyle.pushBook(bookMeta);
        try {
            slot.recipe.render(g, slot.inner.x(), slot.inner.y(), slot.inner.w(), slot.inner.h(), mouseX,
                    mouseY, partialTick);
        } finally {
            RecipePanelStyle.popBook();
        }
    }

    // ------------------------------------------------------------------ title

    private void drawTitle(GuiGraphicsExtractor g, Slot slot) {
        if (node == null) {
            return;
        }
        GuidePageLayout.Rect r = slot.inner;
        boolean center = "center".equalsIgnoreCase(slot.spec.mode());
        boolean showIcon = propBool(slot.spec, "show_icon", true);
        boolean showSubtitle = propBool(slot.spec, "show_subtitle", true);
        boolean showChapter = propBool(slot.spec, "show_chapter", false);
        float scale = Math.max(0.5f, Math.min(3f, propFloat(slot.spec, "scale", 1.1f)));
        String title = entryTitle();
        String subtitle = node.subtitle == null ? "" : node.subtitle.getString();
        String chapterName = chapterTitle();
        int titleH = Math.max(9, Math.round(9 * scale));
        int rows = 1 + (showSubtitle && !subtitle.isEmpty() ? 1 : 0) + (showChapter && !chapterName.isEmpty() ? 1 : 0);
        int totalH = titleH + (rows - 1) * 11;
        int y = r.y() + Math.max(0, (r.h() - totalH) / 2);
        boolean icon = showIcon && hasDisplayNodeIcon(node) && r.h() >= 16;
        int iconW = icon ? 20 : 0;
        int titleW = Ui.textWidthScaled(font, title, scale);
        int subtitleW = showSubtitle && !subtitle.isEmpty() ? font.width(subtitle) : 0;
        int chapterW = showChapter && !chapterName.isEmpty() ? font.width(chapterName) : 0;
        int textW = Math.max(4, Math.min(Math.max(4, r.w() - iconW), Math.max(titleW, Math.max(subtitleW, chapterW))));
        int blockW = iconW + textW;
        int blockX = center ? r.x() + Math.max(0, (r.w() - blockW) / 2) : r.x();
        if (icon) {
            drawNodeIcon(g, node, blockX, r.y() + Math.max(0, (r.h() - 16) / 2));
        }
        int textX = blockX + iconW;
        GuidePageLayout.Rect textBounds = center
                ? new GuidePageLayout.Rect(textX, r.y(), textW, r.h()) : r;
        drawFitted(g, title, textX, y, Math.max(4, r.right() - textX), scale, Ui.TEXT, center, textBounds);
        y += titleH + 1;
        if (showSubtitle && !subtitle.isEmpty()) {
            drawFitted(g, subtitle, textX, y, Math.max(4, r.right() - textX), 1f, Ui.MUTED, center, textBounds);
            y += 10;
        }
        if (showChapter && !chapterName.isEmpty()) {
            drawFitted(g, chapterName, textX, y, Math.max(4, r.right() - textX), 1f, Ui.DIM, center, textBounds);
        }
    }

    private void drawFitted(GuiGraphicsExtractor g, String text, int x, int y, int maxW, float scale, int color,
                            boolean center, GuidePageLayout.Rect bounds) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int scaledMax = Math.max(1, Math.round(maxW / Math.max(0.01f, scale)));
        String shown = trimToWidth(text, scaledMax);
        int drawn = Ui.textWidthScaled(font, shown, scale);
        int dx = center ? bounds.x() + Math.max(0, (bounds.w() - drawn) / 2) : x;
        Ui.textScaled(g, font, shown, dx, y, scale, color);
    }

    /** {@code text} cut to {@code maxPx} (unscaled font pixels), ending in an ellipsis when something was dropped. */
    private String trimToWidth(String text, int maxPx) {
        if (text == null || text.isEmpty() || font.width(text) <= maxPx) {
            return text == null ? "" : text;
        }
        String ellipsis = "…";
        int ellipsisW = font.width(ellipsis);
        if (ellipsisW >= maxPx) {
            return font.plainSubstrByWidth(text, maxPx);
        }
        return font.plainSubstrByWidth(text, maxPx - ellipsisW) + ellipsis;
    }

    // ------------------------------------------------------------------ navigation

    private List<ClientModel.Chapter> navChapters() {
        ClientModel m = ClientProgress.model();
        return m == null ? List.of() : BookIndexLogic.chaptersOf(m, bookId, chapterId);
    }

    /** One chapter by its id ({@code chapterOf} is keyed by entry key, not by chapter id). */
    @Nullable
    private static ClientModel.Chapter chapterById(@Nullable ClientModel m, @Nullable String id) {
        if (m == null || id == null || id.isEmpty()) {
            return null;
        }
        for (ClientModel.Chapter c : m.chapters) {
            if (id.equals(c.id)) {
                return c;
            }
        }
        return null;
    }

    private List<ClientModel.Node> navEntries() {
        List<ClientModel.Node> out = new ArrayList<>();
        ClientModel m = ClientProgress.model();
        ClientModel.Chapter c = chapterById(m, chapterId);
        if (c == null) {
            return out;
        }
        for (ClientModel.Node n : c.nodes.values()) {
            if (ClientProgress.visible(n.key)) {
                out.add(n);
            }
        }
        return out;
    }

    private void openChapter(ClientModel.Chapter c) {
        ClientModel.Node first = firstVisible(c);
        if (first != null) {
            switchEntry(first.key);
        }
    }

    private void drawNav(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        String mode = slot.spec.mode() == null ? "tree_list" : slot.spec.mode().toLowerCase(Locale.ROOT);
        switch (mode) {
            case "chapters" -> drawNavChapters(g, slot, mouseX, mouseY);
            case "entries" -> drawNavEntries(g, slot, mouseX, mouseY);
            case "grid" -> drawNavGrid(g, slot, mouseX, mouseY);
            case "tabs" -> drawNavTabs(g, slot, mouseX, mouseY);
            case "strip" -> drawNavStrip(g, slot, mouseX, mouseY);
            default -> drawNavTree(g, slot, mouseX, mouseY);
        }
    }

    private List<ClientModel.Node> allNavEntries() {
        List<ClientModel.Node> out = new ArrayList<>();
        for (ClientModel.Chapter c : navChapters()) {
            for (ClientModel.Node n : c.nodes.values()) {
                if (ClientProgress.visible(n.key)) {
                    out.add(n);
                }
            }
        }
        return out;
    }

    /** B-4 horizontal scroll-strip navigation (scroll-emaki ribbon). */
    private void drawNavStrip(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        String scope = slot.spec.props().getOrDefault("scope", "entries").trim().toLowerCase(Locale.ROOT);
        boolean chapters = "chapters".equals(scope);
        List<ClientModel.Chapter> chapterItems = chapters ? navChapters() : List.of();
        List<ClientModel.Node> nodeItems = chapters ? List.of()
                : "all_entries".equals(scope) ? allNavEntries() : navEntries();
        int count = chapters ? chapterItems.size() : nodeItems.size();
        if (count == 0) {
            slot.stripTrack = new GuidePageLayout.Rect(0, 0, 0, 0);
            return;
        }
        int cardW = propInt(slot.spec, "card_w", 56);
        Integer cardHProp = propInt(slot.spec, "card_h", null);
        int gap = propInt(slot.spec, "gap", 6);
        boolean showLabels = propBool(slot.spec, "show_labels", true);
        boolean showArrows = propBool(slot.spec, "show_arrows", true);

        EntryCodex.StripMetrics m = EntryCodex.stripMetrics(slot.inner.x(), slot.inner.w(), slot.inner.h(),
                count, cardW, cardHProp, gap, showArrows);
        slot.stripTrack = new GuidePageLayout.Rect(m.trackX(), slot.inner.y(), m.trackW(), slot.inner.h());

        int selectedIdx = -1;
        String currentSel = chapters ? chapterId : nodeKey;
        for (int i = 0; i < count; i++) {
            boolean sel = chapters ? chapterItems.get(i).id.equals(chapterId)
                    : nodeItems.get(i).key.equals(nodeKey);
            if (sel) {
                selectedIdx = i;
                break;
            }
        }
        if (currentSel != null && !currentSel.equals(slot.stripLastSelected)) {
            slot.stripLastSelected = currentSel;
            slot.scroll = m.scrollToInclude(selectedIdx, slot.scroll);
        }
        slot.maxScroll = m.maxScroll();
        slot.scroll = m.clampScroll(slot.scroll);

        boolean soft = bookMeta != null && bookMeta.softProgress();
        BookIndexLogic.SoftGuideState softState = soft ? ClientProgress.softGuideState(bookId) : null;
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);

        int cardY = slot.inner.y() + Math.max(0, (slot.inner.h() - m.cardH()) / 2);
        g.enableScissor(m.trackX(), slot.inner.y(), m.trackX() + m.trackW(), slot.inner.bottom());
        try {
            for (int i = 0; i < count; i++) {
                int cx = m.cardX(i, slot.scroll);
                if (cx + m.cardW() < m.trackX() || cx > m.trackX() + m.trackW()) {
                    continue;
                }
                GuidePageLayout.Rect card = new GuidePageLayout.Rect(cx, cardY, m.cardW(), m.cardH());
                GuidePageLayout.Rect hit = clipped(card, slot.stripTrack);
                boolean over = hit != null && hit.contains(mouseX, mouseY);
                boolean selected = i == selectedIdx;
                boolean isSoftCur = false;
                boolean isSoftReached = false;
                if (soft && !chapters && softState != null) {
                    String k = nodeItems.get(i).key;
                    isSoftCur = k.equals(softState.currentKey());
                    isSoftReached = ClientProgress.isGuideReached(k);
                }
                int bg = over ? Ui.OVERLAY_1
                        : isSoftCur ? Tiles.withAlpha(Ui.ACCENT, light ? 0.14f : 0.13f)
                        : Ui.OVERLAY_0;
                Ui.surface(g, card.x(), card.y(), card.w(), card.h(), Ui.R2, bg);
                if (selected) {
                    Ui.outline(g, card.x(), card.y(), card.w(), card.h(), Ui.R2, Ui.ACCENT);
                } else {
                    Ui.outline(g, card.x(), card.y(), card.w(), card.h(), Ui.R2, Ui.HAIRLINE);
                }
                int iconY = showLabels && m.cardH() >= 30
                        ? card.y() + Math.max(3, (m.cardH() - 28) / 2)
                        : card.y() + Math.max(2, (m.cardH() - 16) / 2);
                int iconX = card.x() + (card.w() - 16) / 2;
                String label;
                if (chapters) {
                    ClientModel.Chapter c = chapterItems.get(i);
                    drawChapterIcon(g, c, iconX, iconY);
                    label = chapterName(c);
                } else {
                    ClientModel.Node n = nodeItems.get(i);
                    drawNodeIcon(g, n, iconX, iconY);
                    label = entryName(n);
                    ClientProgress.drawEntryStamp(g, n, card.x(), card.y(), card.w(), card.h(), 2);
                    if (soft) {
                        if (isSoftCur) {
                            Ui.text(g, font, "\u25b8", card.x() + 3, card.y() + 2, Ui.ACCENT);
                        } else if (isSoftReached) {
                            Tiles.icon(g, "tick", card.x() + 3, card.y() + 2, 8, Tiles.softReachedInk(light));
                        }
                    }
                }
                if (showLabels && m.cardH() >= 28) {
                    String shown = trimToWidth(label, Math.max(4, card.w() - 6));
                    int labelY = Math.min(card.bottom() - 10, iconY + 19);
                    Ui.textCenter(g, font, shown, card.x() + card.w() / 2, labelY,
                            selected ? Ui.ACCENT : over ? Ui.BRIGHT : Ui.TEXT);
                    if (over && !shown.equals(label)) {
                        tips.add(new Tip(List.of(Component.literal(label)), mouseX, mouseY));
                    }
                } else if (over) {
                    tips.add(new Tip(List.of(Component.literal(label)), mouseX, mouseY));
                }
                if (hit != null) {
                    int idx = i;
                    slot.hits.add(new Hit(hit.x(), hit.y(), hit.w(), hit.h(), () -> {
                        if (chapters) {
                            openChapter(chapterItems.get(idx));
                        } else {
                            switchEntry(nodeItems.get(idx).key);
                        }
                    }));
                }
            }
        } finally {
            g.disableScissor();
        }
        if (m.arrowW() > 0) {
            int step = Math.max(24, (m.cardW() + m.gap()) * 2);
            boolean canLeft = slot.scroll > 0;
            boolean canRight = slot.scroll < slot.maxScroll;
            GuidePageLayout.Rect leftBtn = new GuidePageLayout.Rect(slot.inner.x(), slot.inner.y(),
                    m.arrowW() - 1, slot.inner.h());
            GuidePageLayout.Rect rightBtn = new GuidePageLayout.Rect(slot.inner.right() - m.arrowW() + 1,
                    slot.inner.y(), m.arrowW() - 1, slot.inner.h());
            boolean overL = canLeft && leftBtn.contains(mouseX, mouseY);
            boolean overR = canRight && rightBtn.contains(mouseX, mouseY);
            if (overL) {
                Ui.surface(g, leftBtn.x(), leftBtn.y(), leftBtn.w(), leftBtn.h(), Ui.R2, Ui.OVERLAY_1);
            }
            Ui.textCenter(g, font, "<", leftBtn.x() + leftBtn.w() / 2, leftBtn.y() + (leftBtn.h() - 8) / 2,
                    canLeft ? (overL ? Ui.BRIGHT : Ui.TEXT) : Ui.DIM);
            if (canLeft) {
                slot.stripArrowHits.add(new Hit(leftBtn.x(), leftBtn.y(), leftBtn.w(), leftBtn.h(), () -> {
                    ProgressFeedback.click();
                    slot.scroll = m.clampScroll(slot.scroll - step);
                }));
            }
            if (overR) {
                Ui.surface(g, rightBtn.x(), rightBtn.y(), rightBtn.w(), rightBtn.h(), Ui.R2, Ui.OVERLAY_1);
            }
            Ui.textCenter(g, font, ">", rightBtn.x() + rightBtn.w() / 2, rightBtn.y() + (rightBtn.h() - 8) / 2,
                    canRight ? (overR ? Ui.BRIGHT : Ui.TEXT) : Ui.DIM);
            if (canRight) {
                slot.stripArrowHits.add(new Hit(rightBtn.x(), rightBtn.y(), rightBtn.w(), rightBtn.h(), () -> {
                    ProgressFeedback.click();
                    slot.scroll = m.clampScroll(slot.scroll + step);
                }));
            }
        }
    }

    private void drawNavTree(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        int x = slot.inner.x();
        int w = slot.inner.w();
        List<ClientModel.Chapter> chapters = navChapters();
        int contentH = 0;
        for (ClientModel.Chapter c : chapters) {
            contentH += ROW_H;
            if (expandedChapters.contains(c.id)) {
                for (ClientModel.Node n : c.nodes.values()) {
                    if (ClientProgress.visible(n.key)) {
                        contentH += ENTRY_H;
                    }
                }
            }
        }
        slot.maxScroll = Math.max(0, contentH - slot.inner.h());
        slot.scroll = Math.max(0, Math.min(slot.scroll, slot.maxScroll));
        int rowY = slot.inner.y() - slot.scroll;
        int cursor = 0;
        for (ClientModel.Chapter c : chapters) {
            GuidePageLayout.Rect row = new GuidePageLayout.Rect(x, rowY + cursor, w, ROW_H);
            cursor += ROW_H;
            boolean open = expandedChapters.contains(c.id);
            drawRowBase(g, slot, row, mouseX, mouseY, false);
            Tiles.icon(g, open ? "fold" : "chevron_right", row.x() + 3, row.y() + (ROW_H - 11) / 2f, 11, Ui.MUTED);
            Ui.text(g, font, font.plainSubstrByWidth(chapterName(c), Math.max(4, w - 24)), row.x() + 18,
                    row.y() + 5, Ui.TEXT);
            addRowHit(slot, row, () -> {
                ProgressFeedback.click();
                if (open) {
                    expandedChapters.remove(c.id);
                } else {
                    expandedChapters.add(c.id);
                }
            });
            if (!open) {
                continue;
            }
            for (ClientModel.Node n : c.nodes.values()) {
                if (!ClientProgress.visible(n.key)) {
                    continue;
                }
                GuidePageLayout.Rect row2 = new GuidePageLayout.Rect(x + 12, rowY + cursor,
                        Math.max(1, w - 12), ENTRY_H);
                cursor += ENTRY_H;
                boolean selected = n.key.equals(nodeKey);
                drawRowBase(g, slot, row2, mouseX, mouseY, selected);
                String label = entryName(n);
                Ui.text(g, font, font.plainSubstrByWidth(label, Math.max(4, row2.w() - 18)), row2.x() + 6,
                        row2.y() + 4, selected ? Ui.ACCENT : Ui.TEXT);
                ClientProgress.drawEntryStamp(g, n, row2.x(), row2.y(), row2.w(), row2.h(), 2);
                addRowHit(slot, row2, () -> switchEntry(n.key));
            }
        }
    }

    private void drawNavChapters(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        int x = slot.inner.x();
        int w = slot.inner.w();
        List<ClientModel.Chapter> chapters = navChapters();
        int contentH = chapters.size() * 20;
        slot.maxScroll = Math.max(0, contentH - slot.inner.h());
        slot.scroll = Math.max(0, Math.min(slot.scroll, slot.maxScroll));
        int rowY = slot.inner.y() - slot.scroll;
        int cursor = 0;
        for (ClientModel.Chapter c : chapters) {
            GuidePageLayout.Rect row = new GuidePageLayout.Rect(x, rowY + cursor, w, 20);
            cursor += 20;
            boolean selected = c.id.equals(chapterId);
            drawRowBase(g, slot, row, mouseX, mouseY, selected);
            drawChapterIcon(g, c, row.x() + 3, row.y() + 2);
            Ui.text(g, font, font.plainSubstrByWidth(chapterName(c), Math.max(4, w - 26)), row.x() + 22,
                    row.y() + 6, selected ? Ui.ACCENT : Ui.TEXT);
            addRowHit(slot, row, () -> openChapter(c));
        }
    }

    private void drawNavEntries(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        int x = slot.inner.x();
        int w = slot.inner.w();
        List<ClientModel.Node> entries = navEntries();
        int contentH = entries.size() * ROW_H;
        slot.maxScroll = Math.max(0, contentH - slot.inner.h());
        slot.scroll = Math.max(0, Math.min(slot.scroll, slot.maxScroll));
        int rowY = slot.inner.y() - slot.scroll;
        int cursor = 0;
        for (ClientModel.Node n : entries) {
            GuidePageLayout.Rect row = new GuidePageLayout.Rect(x, rowY + cursor, w, ROW_H);
            cursor += ROW_H;
            boolean selected = n.key.equals(nodeKey);
            drawRowBase(g, slot, row, mouseX, mouseY, selected);
            drawNodeIcon(g, n, row.x() + 3, row.y() + 1);
            Ui.text(g, font, font.plainSubstrByWidth(entryName(n), Math.max(4, w - 34)), row.x() + 22,
                    row.y() + 5, selected ? Ui.ACCENT : Ui.TEXT);
            ClientProgress.drawEntryStamp(g, n, row.x(), row.y(), row.w(), row.h(), 2);
            addRowHit(slot, row, () -> switchEntry(n.key));
        }
    }

    private void drawNavGrid(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        boolean chapters = "chapters".equalsIgnoreCase(slot.spec.props().get("scope"));
        List<ClientModel.Chapter> chapterItems = chapters ? navChapters() : List.of();
        List<ClientModel.Node> nodeItems = chapters ? List.of() : navEntries();
        int count = chapters ? chapterItems.size() : nodeItems.size();
        if (count == 0) {
            return;
        }
        int cellW = Math.max(36, Math.min(64, slot.inner.w() / 3));
        int cols = Math.max(1, slot.inner.w() / cellW);
        int rows = (count + cols - 1) / cols;
        int contentH = rows * GRID_CELL_H;
        slot.maxScroll = Math.max(0, contentH - slot.inner.h());
        slot.scroll = Math.max(0, Math.min(slot.scroll, slot.maxScroll));
        int top = slot.inner.y() - slot.scroll;
        for (int i = 0; i < count; i++) {
            int cx = slot.inner.x() + (i % cols) * cellW;
            int cy = top + (i / cols) * GRID_CELL_H;
            GuidePageLayout.Rect cell = new GuidePageLayout.Rect(cx, cy, cellW, GRID_CELL_H - 2);
            GuidePageLayout.Rect hit = clipped(cell, slot.inner);
            boolean over = hit != null && hit.contains(mouseX, mouseY);
            boolean selected = chapters ? chapterItems.get(i).id.equals(chapterId)
                    : nodeItems.get(i).key.equals(nodeKey);
            if (over) {
                Ui.surface(g, cell.x(), cell.y(), cell.w(), cell.h(), Ui.R2, Ui.OVERLAY_1);
            }
            if (selected) {
                Ui.outline(g, cell.x(), cell.y(), cell.w(), cell.h(), Ui.R2, Ui.ACCENT);
            }
            String label;
            if (chapters) {
                ClientModel.Chapter c = chapterItems.get(i);
                drawChapterIcon(g, c, cell.x() + (cell.w() - 16) / 2, cell.y() + 6);
                label = chapterName(c);
            } else {
                ClientModel.Node n = nodeItems.get(i);
                drawNodeIcon(g, n, cell.x() + (cell.w() - 16) / 2, cell.y() + 6);
                ClientProgress.drawEntryStamp(g, n, cell.x(), cell.y(), cell.w(), cell.h(), 2);
                label = entryName(n);
            }
            String shown = trimToWidth(label, Math.max(1, cell.w() - 4));
            Ui.textCenter(g, font, shown, cell.x() + cell.w() / 2, cell.y() + 26,
                    selected ? Ui.ACCENT : Ui.MUTED);
            if (over && !shown.equals(label)) {
                tips.add(new Tip(List.of(Component.literal(label)), mouseX, mouseY));
            }
            if (hit != null) {
                int index = i;
                slot.hits.add(new Hit(hit.x(), hit.y(), hit.w(), hit.h(), () -> {
                    if (chapters) {
                        openChapter(chapterItems.get(index));
                    } else {
                        switchEntry(nodeItems.get(index).key);
                    }
                }));
            }
        }
    }

    private void drawNavTabs(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        boolean chapters = !"entries".equalsIgnoreCase(slot.spec.props().get("scope"));
        List<ClientModel.Chapter> chapterItems = chapters ? navChapters() : List.of();
        List<ClientModel.Node> nodeItems = chapters ? List.of() : navEntries();
        int count = chapters ? chapterItems.size() : nodeItems.size();
        if (count == 0) {
            return;
        }
        int left = slot.inner.x();
        int width = slot.inner.w();
        int height = slot.inner.h();
        for (int i = 0; i < count; i++) {
            int x1 = left + width * i / count;
            int x2 = left + width * (i + 1) / count;
            GuidePageLayout.Rect tab = new GuidePageLayout.Rect(x1, slot.inner.y(), Math.max(1, x2 - x1), height);
            boolean selected = chapters ? chapterItems.get(i).id.equals(chapterId)
                    : nodeItems.get(i).key.equals(nodeKey);
            boolean over = tab.contains(mouseX, mouseY);
            if (over) {
                Ui.surface(g, tab.x(), tab.y(), tab.w(), tab.h(), 0, Ui.OVERLAY_1);
            }
            String label;
            if (chapters) {
                ClientModel.Chapter c = chapterItems.get(i);
                if (tab.w() >= 18) {
                    drawChapterIcon(g, c, tab.x() + (tab.w() - 16) / 2, tab.y() + 3);
                }
                label = chapterName(c);
            } else {
                ClientModel.Node n = nodeItems.get(i);
                if (tab.w() >= 18) {
                    drawNodeIcon(g, n, tab.x() + (tab.w() - 16) / 2, tab.y() + 3);
                }
                label = entryName(n);
            }
            if (height >= 28) {
                String shown = trimToWidth(label, Math.max(1, tab.w() - 4));
                Ui.textCenter(g, font, shown, tab.x() + tab.w() / 2, tab.y() + 21,
                        selected ? Ui.ACCENT : Ui.MUTED);
                if (over && !shown.equals(label)) {
                    tips.add(new Tip(List.of(Component.literal(label)), mouseX, mouseY));
                }
            } else if (over) {
                tips.add(new Tip(List.of(Component.literal(label)), mouseX, mouseY));
            }
            if (selected) {
                g.fill(tab.x(), tab.y() + tab.h() - 2, tab.x() + tab.w(), tab.y() + tab.h(), Ui.ACCENT);
            }
            int index = i;
            slot.hits.add(new Hit(tab.x(), tab.y(), tab.w(), tab.h(), () -> {
                if (chapters) {
                    openChapter(chapterItems.get(index));
                } else {
                    switchEntry(nodeItems.get(index).key);
                }
            }));
        }
    }

    private void drawRowBase(GuiGraphicsExtractor g, Slot slot, GuidePageLayout.Rect row, int mouseX, int mouseY,
                             boolean selected) {
        GuidePageLayout.Rect hit = clipped(row, slot.inner);
        boolean over = hit != null && hit.contains(mouseX, mouseY);
        if (over) {
            Ui.surface(g, row.x(), row.y(), row.w(), row.h(), Ui.R2, Ui.OVERLAY_1);
        }
        if (selected) {
            g.fill(row.x(), row.y(), row.x() + 2, row.y() + row.h(), Ui.ACCENT);
        }
    }

    private void addRowHit(Slot slot, GuidePageLayout.Rect row, Runnable action) {
        GuidePageLayout.Rect hit = clipped(row, slot.inner);
        if (hit != null) {
            slot.hits.add(new Hit(hit.x(), hit.y(), hit.w(), hit.h(), action));
        }
    }

    @Nullable
    private static GuidePageLayout.Rect clipped(GuidePageLayout.Rect r, GuidePageLayout.Rect bounds) {
        int x1 = Math.max(r.x(), bounds.x());
        int y1 = Math.max(r.y(), bounds.y());
        int x2 = Math.min(r.right(), bounds.right());
        int y2 = Math.min(r.bottom(), bounds.bottom());
        return x2 <= x1 || y2 <= y1 ? null : new GuidePageLayout.Rect(x1, y1, x2 - x1, y2 - y1);
    }

    // ------------------------------------------------------------------ tasks and related entries

    private void drawTasks(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        if (node == null) {
            return;
        }
        GuidePageLayout.Rect r = slot.inner;
        State state = nodeKey == null ? null : ClientProgress.state(nodeKey);
        int y = r.y();
        for (int i = 0; i < node.tasks.size(); i++) {
            ClientModel.Task task = node.tasks.get(i);
            if (task.skipped) {
                continue;
            }
            if (y + 16 > r.bottom()) {
                break;
            }
            ItemStack icon = task.icon();
            if (!icon.isEmpty()) {
                g.item(icon, r.x(), y);
            }
            String name = task.name() == null ? task.type : task.name().getString();
            long have = nodeKey == null ? 0 : ClientProgress.progress().task(nodeKey, i);
            String count = task.count > 1 ? Math.min(have, task.count) + "/" + task.count : "";
            int countW = count.isEmpty() ? 0 : Ui.textWidth(font, count) + 4;
            Ui.text(g, font, font.plainSubstrByWidth(name, Math.max(4, r.w() - 18 - countW)), r.x() + 18,
                    y + 4, Ui.TEXT);
            if (!count.isEmpty()) {
                Ui.textRight(g, font, count, r.right(), y + 4, Ui.MUTED);
            }
            y += 18;
        }
        if (!node.rewards.isEmpty() && y + 16 <= r.bottom()) {
            y += 2;
            int rx = r.x();
            for (ItemStack reward : node.rewards) {
                if (rx + 16 > r.right() || y + 16 > r.bottom()) {
                    break;
                }
                g.item(reward, rx, y);
                if (!reward.isEmpty() && mouseX >= rx && mouseX < rx + 16 && mouseY >= y && mouseY < y + 16) {
                    tips.add(new Tip(List.of(reward.getHoverName()), mouseX, mouseY));
                }
                rx += 18;
            }
            y += 20;
        }
        if (state == State.CLAIM && y + 14 <= r.bottom()) {
            String label = Component.translatable("screen.kuronami_guide.book_claim").getString();
            int bw = Ui.textWidth(font, label) + 10;
            boolean over = mouseX >= r.x() && mouseX < r.x() + bw && mouseY >= y && mouseY < y + 14;
            Ui.surface(g, r.x(), y, bw, 14, Ui.R2, over ? Ui.OVERLAY_1 : Ui.BADGE);
            Ui.text(g, font, label, r.x() + 5, y + 3, over ? Ui.BRIGHT : Ui.BADGE_TEXT);
            slot.hits.add(new Hit(r.x(), y, bw, 14, () -> {
                ProgressFeedback.click();
                ClientProgress.send("claim", nodeKey, -1);
            }));
        } else if (state == State.DONE && y + 10 <= r.bottom()) {
            Tiles.icon(g, "tick", r.x(), y + 1, 10, Tiles.GREEN_TEXT);
        }
    }

    private List<ClientModel.Node> relatedNext() {
        List<ClientModel.Node> out = new ArrayList<>();
        if (model == null || nodeKey == null) {
            return out;
        }
        for (ClientModel.Node dep : model.dependants.getOrDefault(nodeKey, List.of())) {
            if (ClientProgress.visible(dep.key)) {
                out.add(dep);
            }
        }
        return out;
    }

    private List<ClientModel.Node> relatedRequires() {
        List<ClientModel.Node> out = new ArrayList<>();
        if (model == null || node == null) {
            return out;
        }
        for (String key : node.requireKeys) {
            ClientModel.Node req = model.nodesByKey.get(key);
            if (req != null && ClientProgress.visible(key)) {
                out.add(req);
            }
        }
        return out;
    }

    private void drawRelated(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        int y = slot.inner.y();
        List<ClientModel.Node> requires = relatedRequires();
        if (!requires.isEmpty() && y < slot.inner.bottom()) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.requires"), slot.inner.x(), y,
                    Ui.DIM);
            y += 11;
            y = drawPills(g, slot, requires, y, mouseX, mouseY);
        }
        List<ClientModel.Node> next = relatedNext();
        if (!next.isEmpty() && y < slot.inner.bottom()) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.page.next"), slot.inner.x(), y,
                    Ui.DIM);
            y += 11;
            drawPills(g, slot, next, y, mouseX, mouseY);
        }
    }

    private int drawPills(GuiGraphicsExtractor g, Slot slot, List<ClientModel.Node> nodes, int y, int mouseX, int mouseY) {
        int x = slot.inner.x();
        int width = slot.inner.w();
        for (ClientModel.Node n : nodes) {
            String title = entryName(n);
            int pw = Math.min(width, Ui.textWidth(font, title) + 10);
            if (x > slot.inner.x() && x + pw > slot.inner.x() + width) {
                x = slot.inner.x();
                y += PILL_H + 4;
            }
            if (y + PILL_H > slot.inner.bottom()) {
                return y;
            }
            boolean over = mouseX >= x && mouseX < x + pw && mouseY >= y && mouseY < y + PILL_H;
            Ui.surface(g, x, y, pw, PILL_H, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PAGE_HEADER);
            Ui.outline(g, x, y, pw, PILL_H, Ui.R2, Ui.HAIRLINE);
            Ui.text(g, font, font.plainSubstrByWidth(title, Math.max(4, pw - 8)), x + 4, y + 3,
                    over ? Ui.BRIGHT : Ui.TEXT);
            int px = x;
            int py = y;
            slot.hits.add(new Hit(px, py, pw, PILL_H, () -> switchEntry(n.key)));
            x += pw + 4;
        }
        return y + PILL_H;
    }

    // ------------------------------------------------------------------ search and controls

    private void drawSearch(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        GuidePageLayout.Rect r = slot.inner;
        int barH = Math.min(r.h(), 18);
        boolean over = mouseX >= r.x() && mouseX < r.right() && mouseY >= r.y() && mouseY < r.y() + barH;
        Ui.surface(g, r.x(), r.y(), r.w(), barH, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PAGE_HEADER);
        Ui.outline(g, r.x(), r.y(), r.w(), barH, Ui.R2, Ui.HAIRLINE);
        Tiles.icon(g, "search", r.x() + 3, r.y() + (barH - 11) / 2f, 11, over ? Ui.BRIGHT : Ui.MUTED);
        String hint = Component.translatable("screen.kuronami_guide.book_search").getString();
        Ui.text(g, font, font.plainSubstrByWidth(hint, Math.max(0, r.w() - 22)), r.x() + 19,
                r.y() + (barH - 8) / 2, Ui.MUTED);
        slot.hits.add(new Hit(r.x(), r.y(), r.w(), barH, () -> {
            ProgressFeedback.click();
            searchOverlay().open(this);
        }));
    }

    private void drawControls(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY) {
        List<String> buttons = slot.spec.buttons();
        if (buttons.isEmpty()) {
            return;
        }
        GuidePageLayout.Rect r = slot.inner;
        int gap = 2;
        int maxByWidth = (r.w() - (buttons.size() - 1) * gap) / buttons.size();
        int size = Math.max(1, Math.min(r.h(), Math.min(18, maxByWidth)));
        int totalW = buttons.size() * size + (buttons.size() - 1) * gap;
        int x = r.x() + Math.max(0, (r.w() - totalW) / 2);
        int y = r.y() + Math.max(0, (r.h() - size) / 2);
        for (String button : buttons) {
            boolean over = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
            if (over) {
                Ui.surface(g, x, y, size, size, Ui.R2, Ui.OVERLAY_1);
            }
            Tiles.icon(g, iconOf(button), x + (size - 11) / 2f, y + (size - 11) / 2f, 11,
                    over ? Ui.BRIGHT : Ui.MUTED);
            if (over) {
                tips.add(new Tip(List.of(Component.translatable(labelOf(button))), mouseX, mouseY));
            }
            int bx = x;
            int by = y;
            int bs = size;
            slot.hits.add(new Hit(bx, by, bs, bs, () -> runControl(button)));
            x += size + gap;
        }
    }

    private static String iconOf(String button) {
        return switch (button) {
            case "back" -> "back";
            case "library" -> "book";
            case "search" -> "search";
            case "close" -> "cross";
            case "prev" -> "scene_back";
            case "next" -> "scene_next";
            case "tree" -> "fold";
            default -> "dot";
        };
    }

    private static String labelOf(String button) {
        return switch (button) {
            case "back" -> "screen.kuronami_guide.keys.back";
            case "library" -> "screen.kuronami_guide.book_library";
            case "search" -> "screen.kuronami_guide.keys.search";
            case "close" -> "screen.kuronami_guide.keys.close";
            case "prev" -> "screen.kuronami_guide.keys.prev";
            case "next" -> "screen.kuronami_guide.page.next";
            case "tree" -> "screen.kuronami_guide.book_index";
            default -> button;
        };
    }

    private void runControl(String button) {
        switch (button) {
            case "back" -> back();
            case "library" -> ProgressScreen.openLibrary();
            case "search" -> {
                ProgressFeedback.click();
                searchOverlay().open(this);
            }
            case "close" -> onClose();
            case "prev" -> stepEntry(-1);
            case "next" -> stepEntry(1);
            case "tree" -> {
                if (bookId != null && chapterId != null && !chapterId.isEmpty()) {
                    ProgressScreen.openTree(bookId, chapterId);
                } else {
                    back();
                }
            }
            default -> {
            }
        }
    }

    private void back() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        if (parent != null) {
            ProgressFeedback.click();
            PendingToasts.suspendOnce();
            GuiCompat.setScreen(mc, parent);
        } else if (!ProgressScreen.refused() && bookId != null && chapterId != null && !chapterId.isEmpty()) {
            ProgressScreen.openTree(bookId, chapterId);
        } else {
            ProgressFeedback.click();
            GuiCompat.setScreen(mc, null);
        }
    }

    // ------------------------------------------------------------------ image, text and part

    private void drawImage(GuiGraphicsExtractor g, Slot slot) {
        String target = slot.spec.target();
        if (target == null) {
            return;
        }
        Identifier id = Identifier.tryParse(target);
        if (id == null) {
            return;
        }
        GuidePageLayout.Rect r = slot.inner;
        String mode = slot.spec.mode() == null ? "stretch" : slot.spec.mode().toLowerCase(Locale.ROOT);
        int[] size = Tiles.textureSize(id);
        if (size == null || size[0] <= 0 || size[1] <= 0) {
            return;
        }
        if ("stretch".equals(mode) || "nine_slice".equals(mode)) {
            String kind = "nine_slice".equals(mode) ? "nine_slice" : "stretch";
            BookShell.SurfaceSpec surface = new BookShell.SurfaceSpec(kind, target,
                    propInt(slot.spec, "corner", null), slot.spec.props().get("tint"), null, null);
            FrameDraw.drawSurface(g, r.x(), r.y(), r.w(), r.h(), surface);
            return;
        }
        int dw = Math.min(r.w(), size[0]);
        int dh = Math.min(r.h(), size[1]);
        int dx = r.x() + (r.w() - dw) / 2;
        int dy = r.y() + (r.h() - dh) / 2;
        Integer tint = FrameDraw.color(slot.spec.props().get("tint"));
        GuiCompat.blitTinted(g, id, dx, dy, (size[0] - dw) / 2f, (size[1] - dh) / 2f, dw, dh,
                dw, dh, size[0], size[1], tint == null ? 0xFFFFFFFF : tint);
    }

    private void drawText(GuiGraphicsExtractor g, Slot slot) {
        Minecraft mc = Minecraft.getInstance();
        long dayTime = mc != null && mc.level != null ? mc.level.getOverworldClockTime() : 0L;
        String text = CanvasLayout.expandTemplate(slot.spec.target(), bookTitle(), chapterTitle(),
                entryTitle(), dayTime);
        if (text.isEmpty()) {
            return;
        }
        int color = propColor(slot.spec, "color", Ui.TEXT);
        float scale = Math.max(0.5f, Math.min(3f, propFloat(slot.spec, "scale", 1f)));
        String mode = slot.spec.mode() == null ? "left" : slot.spec.mode().toLowerCase(Locale.ROOT);
        int lineH = Math.max(9, Math.round(9 * scale)) + 1;
        int y = slot.inner.y();
        for (String line : text.split("\\n", -1)) {
            if (y > slot.inner.bottom()) {
                break;
            }
            int maxW = Math.max(1, Math.round(slot.inner.w() / Math.max(0.01f, scale)));
            String shown = font.plainSubstrByWidth(line, maxW);
            int drawn = Ui.textWidthScaled(font, shown, scale);
            int x = switch (mode) {
                case "center" -> slot.inner.x() + Math.max(0, (slot.inner.w() - drawn) / 2);
                case "right" -> slot.inner.right() - drawn;
                default -> slot.inner.x();
            };
            Ui.textScaled(g, font, shown, x, y, scale, color);
            y += lineH;
        }
    }

    // ------------------------------------------------------------------ names

    private String bookTitle() {
        return bookMeta == null || bookMeta.title() == null || bookMeta.title().isEmpty() ? bookId : bookMeta.title();
    }

    private String chapterTitle() {
        return chapter == null || chapter.title == null ? chapterId : chapter.title.getString();
    }

    private String entryTitle() {
        if (node == null) {
            return nodeKey == null ? "" : nodeKey;
        }
        return ClientProgress.displayTitle(node).getString();
    }

    private static String chapterName(ClientModel.Chapter c) {
        return c.title == null ? c.id : c.title.getString();
    }

    private static String entryName(ClientModel.Node n) {
        return ClientProgress.displayTitle(n).getString();
    }

    private static void drawChapterIcon(GuiGraphicsExtractor g, ClientModel.Chapter c, int x, int y) {
        if (!c.icon.isEmpty()) {
            g.item(c.icon, x, y);
        } else if (c.iconTexture != null) {
            Tiles.textureIcon(g, c.iconTexture, x, y, 16);
        }
    }

    private static boolean hasDisplayNodeIcon(ClientModel.Node n) {
        if (n == null) {
            return false;
        }
        if (ClientProgress.isUnknownActive(n)
                && (!n.unknownIcon.isEmpty() || n.unknownIconTexture != null || n.unknownIconEntity != null)) {
            return true;
        }
        return !n.icon.isEmpty() || n.iconTexture != null || n.iconEntity != null;
    }

    private static void drawNodeIcon(GuiGraphicsExtractor g, ClientModel.Node n, int x, int y) {
        if (ClientProgress.isUnknownActive(n)) {
            if (n.unknownIconTexture != null) {
                Tiles.textureIcon(g, n.unknownIconTexture, x, y, 16);
                return;
            }
            if (n.unknownIconEntity != null) {
                Tiles.textureIcon(g, n.unknownIconEntity, x, y, 16);
                return;
            }
            if (!n.unknownIcon.isEmpty()) {
                g.item(n.unknownIcon, x, y);
                return;
            }
        }
        if (!n.icon.isEmpty()) {
            g.item(n.icon, x, y);
        } else if (n.iconTexture != null) {
            Tiles.textureIcon(g, n.iconTexture, x, y, 16);
        } else if (n.iconEntity != null) {
            Tiles.textureIcon(g, n.iconEntity, x, y, 16);
        }
    }

    // ------------------------------------------------------------------ props

    private static boolean propBool(BookShell.SlotSpec spec, String key, boolean fallback) {
        String value = spec.props().get(key);
        if (value == null) {
            return fallback;
        }
        if ("true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value) || "0".equals(value) || "no".equalsIgnoreCase(value)) {
            return false;
        }
        return fallback;
    }

    private static float propFloat(BookShell.SlotSpec spec, String key, float fallback) {
        String value = spec.props().get(key);
        if (value == null) {
            return fallback;
        }
        try {
            float f = Float.parseFloat(value.trim());
            return Float.isFinite(f) ? f : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    @Nullable
    private static Integer propInt(BookShell.SlotSpec spec, String key, @Nullable Integer fallback) {
        String value = spec.props().get(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static int propColor(BookShell.SlotSpec spec, String key, int fallback) {
        Integer color = FrameDraw.color(spec.props().get(key));
        return color == null ? fallback : color;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchOverlay().isOpen()) {
            searchOverlay().mouseClicked(mouseX, mouseY, button);
            return true;
        }
        FrameRenderContext ctx = pressFrameContext((int) mouseX, (int) mouseY);
        if (GuideClientApi.clickFrame(frameSpec.renderer(), ctx, mouseX, mouseY, button)) {
            return true;
        }
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot slot = slots.get(i);
            if (slot.outer.w() <= 0 || slot.outer.h() <= 0
                    || !slot.outer.contains((int) mouseX, (int) mouseY)) {
                continue;
            }
            if (clickSlot(slot, mouseX, mouseY, button)) {
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * The R/U keys over an embedded recipe: the slot the pointer hovered last frame opens its recipes
     * ({@code uses} false) or its uses. Every slot is offered because each widget keeps only its own hover.
     */
    private boolean openHoveredLookup(boolean uses) {
        for (Slot slot : slots) {
            switch (slot.spec.kind()) {
                case "recipe" -> {
                    if (slot.recipe == null) {
                        continue;
                    }
                    RecipePanelStyle.pushBook(bookMeta);
                    try {
                        if (slot.recipe.openHoveredLookup(uses)) {
                            return true;
                        }
                    } finally {
                        RecipePanelStyle.popBook();
                    }
                }
                case "body" -> {
                    if (slot.body != null && slot.body.openHoveredEmbedLookup(uses)) {
                        return true;
                    }
                }
                default -> {
                }
            }
        }
        return false;
    }

    private boolean clickSlot(Slot slot, double mouseX, double mouseY, int button) {
        switch (slot.spec.kind()) {
            case "body" -> {
                return slot.body != null && slot.body.mouseClicked(mouseX, mouseY, button);
            }
            case "scene" -> {
                return slot.scene != null && slot.scene.mouseClicked(mouseX, mouseY, button);
            }
            case "entity" -> {
                return slot.entity != null && slot.entity.mouseClicked(mouseX, mouseY, button);
            }
            case "model_view" -> {
                return slot.modelView != null && slot.modelView.mouseClicked(mouseX, mouseY, button);
            }
            case "nav" -> {
                if ("strip".equalsIgnoreCase(slot.spec.mode()) && button == 0) {
                    int mx = (int) mouseX;
                    int my = (int) mouseY;
                    for (int i = slot.stripArrowHits.size() - 1; i >= 0; i--) {
                        Hit hit = slot.stripArrowHits.get(i);
                        if (hit.contains(mx, my)) {
                            hit.action().run();
                            return true;
                        }
                    }
                    if (slot.stripTrack.contains(mx, my)) {
                        slot.stripDragging = true;
                        slot.stripDragMoved = false;
                        slot.stripDragStartX = mouseX;
                        slot.stripScrollStart = slot.scroll;
                        return true;
                    }
                }
            }
            case "recipe" -> {
                if (slot.recipe == null) {
                    return false;
                }
                RecipePanelStyle.pushBook(bookMeta);
                try {
                    return slot.recipe.mouseClicked(mouseX, mouseY, button);
                } finally {
                    RecipePanelStyle.popBook();
                }
            }
            case "part" -> {
                PartContext context = partContext(slot.spec);
                if (context != null
                        && GuideClientApi.clickPart(context, mouseX - slot.inner.x(),
                        mouseY - slot.inner.y(), button)) {
                    return true;
                }
            }
            default -> {
            }
        }
        int mx = (int) mouseX;
        int my = (int) mouseY;
        for (int i = slot.hits.size() - 1; i >= 0; i--) {
            Hit hit = slot.hits.get(i);
            if (hit.contains(mx, my)) {
                hit.action().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (searchOverlay().isOpen()) {
            return true;
        }
        boolean handled = false;
        for (Slot slot : slots) {
            if (slot.body != null) {
                handled |= slot.body.mouseDragged(mouseX, mouseY, button, dragX, dragY);
            }
            if (slot.scene != null) {
                handled |= slot.scene.mouseDragged(mouseX, mouseY, button, dragX, dragY);
            }
            if (slot.entity != null) {
                handled |= slot.entity.mouseDragged(mouseX, mouseY, button, dragX, dragY);
            }
            if (slot.modelView != null) {
                handled |= slot.modelView.mouseDragged(mouseX, mouseY, button, dragX, dragY);
            }
            if (slot.stripDragging && button == 0) {
                double dx = mouseX - slot.stripDragStartX;
                if (Math.abs(dx) > 3.5) {
                    slot.stripDragMoved = true;
                }
                if (slot.stripDragMoved) {
                    slot.scroll = Math.max(0, Math.min(slot.maxScroll,
                            slot.stripScrollStart - (int) Math.round(dx)));
                }
                handled = true;
            }
        }
        return handled || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (searchOverlay().isOpen()) {
            return true;
        }
        boolean handled = false;
        Runnable pendingAction = null;
        for (Slot slot : List.copyOf(slots)) {
            if (slot.body != null) {
                handled |= slot.body.mouseReleased(mouseX, mouseY, button);
            }
            if (slot.scene != null) {
                handled |= slot.scene.mouseReleased(mouseX, mouseY, button);
            }
            if (slot.entity != null) {
                handled |= slot.entity.mouseReleased(mouseX, mouseY, button);
            }
            if (slot.modelView != null) {
                handled |= slot.modelView.mouseReleased(mouseX, mouseY, button);
            }
            if (slot.stripDragging && button == 0) {
                boolean wasMoved = slot.stripDragMoved || Math.abs(mouseX - slot.stripDragStartX) > 3.5;
                slot.stripDragging = false;
                slot.stripDragMoved = false;
                if (!wasMoved && pendingAction == null) {
                    int mx = (int) mouseX;
                    int my = (int) mouseY;
                    for (int i = slot.hits.size() - 1; i >= 0; i--) {
                        Hit hit = slot.hits.get(i);
                        if (hit.contains(mx, my)) {
                            pendingAction = hit.action();
                            break;
                        }
                    }
                }
                handled = true;
            }
        }
        if (pendingAction != null) {
            pendingAction.run();
        }
        return handled || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (searchOverlay().isOpen()) {
            searchOverlay().mouseScrolled(mouseX, mouseY, deltaY);
            return true;
        }
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot slot = slots.get(i);
            if (!slot.inner.contains((int) mouseX, (int) mouseY)) {
                continue;
            }
            if ("body".equals(slot.spec.kind()) && slot.body != null) {
                if (slot.body.mouseScrolled(mouseX, mouseY, deltaY)) {
                    return true;
                }
                continue;
            }
            if ("nav".equals(slot.spec.kind())) {
                if ("strip".equalsIgnoreCase(slot.spec.mode())) {
                    double delta = Math.abs(deltaX) > 0.01 ? deltaX : deltaY;
                    int clampedCardW = Math.max(28, Math.min(160, propInt(slot.spec, "card_w", 56)));
                    int step = Math.max(24, clampedCardW / 2);
                    slot.scroll = Math.max(0, Math.min(slot.maxScroll,
                            slot.scroll - (int) Math.round(delta * step)));
                    return true;
                }
                slot.scroll = Math.max(0, Math.min(slot.maxScroll,
                        slot.scroll - (int) Math.round(deltaY * NAV_STEP)));
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (searchOverlay().isOpen()) {
            searchOverlay().charTyped(c, modifiers);
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (BookKeys.ctrl(BookKeys.FULL_SEARCH, keyCode, scanCode)) {
            ProgressFeedback.click();
            if (searchOverlay().isOpen()) {
                searchOverlay().close();
            } else {
                searchOverlay().open(this);
            }
            return true;
        }
        if (searchOverlay().isOpen()) {
            searchOverlay().keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode == InputConstants.KEY_ESCAPE) {
            closeToGame();
            return true;
        }
        if (keyCode == InputConstants.KEY_BACKSPACE) {
            onClose();
            return true;
        }
        if (!GuiCompat.controlDown() && !GuiCompat.altDown()
                && (keyCode == InputConstants.KEY_R || keyCode == InputConstants.KEY_U)) {
            if (openHoveredLookup(keyCode == InputConstants.KEY_U)) {
                return true;
            }
        }
        if (keyCode == InputConstants.KEY_LEFT) {
            stepEntry(-1);
            return true;
        }
        if (keyCode == InputConstants.KEY_RIGHT) {
            stepEntry(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
