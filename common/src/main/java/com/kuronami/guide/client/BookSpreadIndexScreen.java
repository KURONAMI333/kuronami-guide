package com.kuronami.guide.client;

import com.kuronami.guide.api.client.BookScreenFactory;
import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.progress.ProgressRules.State;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static com.kuronami.guide.client.BookIndexLogic.*;

/**
 * A book opened on its spread: the left page carries the book, its progress and its chapters, the right page the
 * chosen chapter's entries under a search field, and the fore-edge its bookmarks. A book whose index is a flat
 * list ({@code index}) shows every entry in one flow over the two pages instead. The pure half (paging,
 * badges, filtering, routing) lives in {@link BookIndexLogic} so it can be tested without a client.
 */
public final class BookSpreadIndexScreen extends Screen {

    private static final int ROW_H = 16;
    private static final int ROW_GAP = 2;
    private static final int FOOTER_H = 16;
    /** The book-tree map's header bar over the pages, and how much air the fitted chapter keeps inside its canvas. */
    private static final int TREE_HEADER_H = 20;
    private static final int TREE_HEADER_SUBTITLE_H = 32;
    private static final int TREE_SOFT_NEXT_H = 19;
    private static final int TREE_FIT_PADDING = 10;
    private static final float TREE_DRAG_THRESHOLD = 3.5f;
    private static final float TREE_MIN_ZOOM_OF_FIT = 0.65f;
    private static final float TREE_MAX_ZOOM = 2.2f;

    private final Screen parent;
    private final String bookIdParam;
    private final String chapterIdParam;
    private String bookId;
    private ClientModel.BookMeta meta;
    private BookAppearance.Resolved resolved;
    private List<ClientModel.Chapter> bookChapters = List.of();
    private String selectedChapterId;
    private String lastBoardChapterId;
    private boolean introMode;
    private boolean indexMode;
    private int chapterPage;
    private int entryPage;
    private int flatPage;
    private String query = "";
    private EditBox field;
    private GuideSearchOverlay search;
    private ItemStack hoverStack = ItemStack.EMPTY;
    private List<Component> hoverTip;
    private final List<Click> clicks = new ArrayList<>();
    // geometry of the last render, for presses that arrive between renders
    private int lastBookX;
    private int lastBookY;
    private int lastBookW;
    private int lastBookH;
    private int lastTabLeft;
    private int lastTabRight;
    private int lastTabTop;
    private GuidePageLayout.Rect lastLeft;
    private GuidePageLayout.Rect lastRight;
    /** Computed board navigation header & collapsible/pinnable full-chapter drawer state (v4.0.0 Pillar 1). */
    private BookNavLayout.HeaderPlan lastNavHeader;
    private BookNavLayout.DrawerPlan lastDrawerPlan;
    private boolean chapterDrawerOpen;
    private boolean chapterDrawerPinned;
    private float chapterDrawerScroll;
    private int chapterDrawerMaxScroll;
    /** The bookmark tabs drawn this render, with their node keys, for the right-click removal. */
    private final List<GuidePageLayout.Rect> bookmarkHits = new ArrayList<>();
    private final List<String> bookmarkHitKeys = new ArrayList<>();
    /** The scale the last frame was drawn at (the screen fit, or 1 in compact mode): presses convert back through it. */
    private float spreadScale = 1f;
    /** Effective pose scale ratio from {@link GuideUiScale} on the last render (1 when matching Minecraft's guiScale). */
    private float uiScaleRatio = 1f;
    private int uiWidth;
    private int uiHeight;
    /** When the screen first opened, for decoration drift and pulse (a resize's init keeps it). */
    private long openedAtNanos;
    /** The book-tree map ({@code index_layout: "book_tree"}) and its view of the chosen chapter. */
    private boolean supportsBookTree;
    private boolean bookTreeMode;
    private boolean userForcedSpreadIndex;
    private boolean viewInitialized;
    private float galleryScroll;
    private float galleryScrollTarget;
    private int galleryMaxScroll;
    private final GuideAtmosphere atmosphere = new GuideAtmosphere();
    private BookTreeLayout.Camera treeCamera;
    private String treeFitKey = "";
    private double treeFitZoom = 1.0;
    private boolean treeMoved;
    private BookFlowCardLayout.FlowPlan lastFlowPlan = BookFlowCardLayout.FlowPlan.INACTIVE;
    private int treeTabPage;
    /** The chapter the tab page last followed: a change of selection jumps to its page, the arrows keep theirs. */
    private String treeTabFollowId;
    private boolean treePressed;
    private boolean treeDragging;
    private double treePressX;
    private double treePressY;
    private BookTreeLayout.Camera treeDragStart;
    /** The chapter last opened per soft-progress book, so one book does not carry its memory into another. */
    private static final java.util.Map<String, String> LAST_SOFT_CHAPTER = new java.util.HashMap<>();

    /** Clears the soft-progress chapter memory when the player leaves the world. */
    static void clearSoftChapterMemory() {
        LAST_SOFT_CHAPTER.clear();
    }

    private record Click(int x, int y, int w, int h, Runnable action) {
    }

    private BookSpreadIndexScreen(Screen parent, String bookId, String chapterId) {
        super(Component.literal(""));
        this.parent = parent;
        this.bookIdParam = bookId;
        this.chapterIdParam = chapterId;
    }

    /** Opens a book's index on its chosen chapter (or its first); a book with no chapters stays closed. */
    public static void open(Screen parent, String bookId, String chapterId) {
        ClientModel m = ClientProgress.model();
        if (m == null || ProgressScreen.refused()) {
            return;
        }
        List<ClientModel.Chapter> chapters = chaptersOf(m, bookId, chapterId);
        if (chapters.isEmpty()) {
            return;
        }
        String wanted = effectiveBookId(chapters.get(0));
        ClientModel.BookMeta book = m.bookMeta(wanted);
        PendingToasts.suspendOnce();
        String wantedChapter = chapterId == null ? chapters.get(0).id : chapterId;
        // a book that names its own screen opens that instead of the standard index
        String screenId = book == null ? null : book.shell().screen();
        java.util.Optional<net.minecraft.client.gui.screens.Screen> bookScreen = GuideClientApi.createBookScreen(
                screenId,
                new BookScreenFactory.Context(parent, wanted, wantedChapter, null));
        if (bookScreen.isPresent()) {
            if (!GuideClientApi.bookScreenHandlesOpenSound(screenId)) {
                ProgressFeedback.bookOpening(book == null ? null : book.openSound());
            }
            Minecraft.getInstance().setScreen(bookScreen.get());
            return;
        }
        // a canvas book draws its own screen and plays its own opening sound there
        if (CanvasBookScreen.openIfCanvas(parent, wanted, wantedChapter, null)) {
            return;
        }
        if (book != null && "scroll".equals(book.shell().style())) {
            ScrollBookScreen.open(parent, wanted, wantedChapter, null);
            return;
        }
        if (book != null && "sidebar".equals(book.shell().style())) {
            SidebarBookScreen.open(parent, wanted, wantedChapter, null);
            return;
        }
        ProgressFeedback.bookOpening(book == null ? null : book.openSound());
        Minecraft.getInstance().setScreen(new BookSpreadIndexScreen(parent, bookId, chapterId));
    }

    @Override
    public boolean isPauseScreen() {
        ClientModel m = ClientProgress.model();
        if (meta != null && meta.pauseGameOverride() != null) {
            return meta.pauseGameOverride();
        }
        return m != null && m.fileSettingsFor(bookId).pauseGame;
    }

    /** Seconds since the screen opened, for the frame's drift and pulse. */
    private double elapsedSeconds() {
        return openedAtNanos == 0 ? 0 : (System.nanoTime() - openedAtNanos) / 1e9;
    }

    @Override
    protected void init() {
        PendingToasts.clearSuspend();
        ClientModel m = ClientProgress.model();
        bookChapters = m == null ? List.of() : chaptersOf(m, bookIdParam, chapterIdParam);
        bookId = bookChapters.isEmpty() ? bookIdParam : effectiveBookId(bookChapters.get(0));
        if (bookId == null) {
            bookId = bookIdParam;
        }
        meta = metaOf(m, bookId);
        // the book's own click sound, for every press on the index; cleared with the screen
        ProgressFeedback.setClickSoundOverride(resolvedShell().sounds().click());
        indexMode = meta != null && "index".equals(meta.indexLayout());
        supportsBookTree = meta != null && (isBookTree(meta.indexLayout()) || hasAnyBoardChapter());
        boolean hasLanding = meta != null && meta.landingText() != null && !meta.landingText().isBlank();
        boolean firstOpenCover = false;
        if (!viewInitialized) {
            boolean firstTime = bookId != null && !BookOpenHistory.get().hasOpenedBook(bookId);
            if (bookId != null) {
                BookOpenHistory.get().recordOpen(bookId);
            }
            firstOpenCover = supportsBookTree && firstTime && meta != null
                    && "cover".equals(meta.firstOpen()) && hasLanding;
            userForcedSpreadIndex = firstOpenCover;
            viewInitialized = true;
        }
        // a resize or a hot reload re-runs init on this same screen: keep the chapter and the page the player
        // was on, when they are still here and openable
        String previousSelected = selectedChapterId;
        boolean previousIntro = introMode;
        boolean previousKept = false;
        if (previousSelected != null && !ClientProgress.chapterAlwaysHidden(previousSelected)) {
            for (ClientModel.Chapter chapter : bookChapters) {
                if (chapter.id.equals(previousSelected)) {
                    previousKept = true;
                    break;
                }
            }
        }
        selectedChapterId = previousKept ? previousSelected : pickChapter(m);
        if (previousSelected == null || !previousSelected.equals(selectedChapterId)) {
            treeTabFollowId = null;
        }
        if (bookId != null && selectedChapterId != null) {
            ProgressScreen.rememberChapter(bookId, selectedChapterId);
        }
        syncOverviewModeForChapter();
        introMode = !isBoardMode()
                && (firstOpenCover || (previousSelected == null ? hasLanding && pureReading(m) : previousIntro && hasLanding));
        resolved = m == null ? null
                : BookAppearance.resolve(meta == null ? null : meta.bookTexture(), effectiveTheme(meta));
        if (field == null) {
            field = new EditBox(font, 0, 0, 100, 14,
                    Component.translatable("screen.kuronami_guide.book_search"));
            field.setBordered(false);
            field.setMaxLength(120);
            field.setTextColor(Ui.TEXT);
            field.setHint(Component.translatable("screen.kuronami_guide.book_search")
                    .withStyle(ChatFormatting.GRAY));
            field.setResponder(v -> {
                query = v;
                entryPage = 0;
                flatPage = 0;
            });
        }
        field.setTextColor(Ui.TEXT);
        syncSearchFieldVisibility();
        addWidget(field);
        Ui.applyBookLook(meta);
        atmosphere.setPreset(meta == null ? "none" : meta.shell().atmosphere());
        if (openedAtNanos == 0) {
            openedAtNanos = System.nanoTime();
        }
    }

    private boolean hasAnyBoardChapter() {
        if (meta != null && ("tree".equals(meta.overview()) || "gallery".equals(meta.overview()))) {
            return true;
        }
        for (ClientModel.Chapter ch : bookChapters) {
            String ov = meta == null ? ch.overview : meta.effectiveOverview(ch);
            if ("tree".equals(ov) || "gallery".equals(ov)) {
                return true;
            }
        }
        return false;
    }

    /** Whether an overview mode renders on the full-spread board (2D tree or specimen gallery). */
    static boolean isBoardOverview(@Nullable String overview) {
        return "tree".equals(overview) || "gallery".equals(overview);
    }

    /**
     * Picks the chapter to display when entering board view from the spread cover or index:
     * current chapter (if board-capable) -> last viewed board chapter -> active soft-guide chapter (if board-capable)
     * -> first {@code tree} chapter -> first {@code gallery} chapter.
     */
    @Nullable
    static String pickBoardChapterId(List<String> chapterIds, Function<String, String> overviewOf,
                                     @Nullable String selectedId, @Nullable String lastBoardId,
                                     @Nullable String softCurrentId) {
        if (chapterIds == null || chapterIds.isEmpty() || overviewOf == null) {
            return selectedId;
        }
        if (selectedId != null && chapterIds.contains(selectedId) && isBoardOverview(overviewOf.apply(selectedId))) {
            return selectedId;
        }
        if (lastBoardId != null && chapterIds.contains(lastBoardId) && isBoardOverview(overviewOf.apply(lastBoardId))) {
            return lastBoardId;
        }
        if (softCurrentId != null && chapterIds.contains(softCurrentId)
                && isBoardOverview(overviewOf.apply(softCurrentId))) {
            return softCurrentId;
        }
        for (String id : chapterIds) {
            if ("tree".equals(overviewOf.apply(id))) {
                return id;
            }
        }
        for (String id : chapterIds) {
            if ("gallery".equals(overviewOf.apply(id))) {
                return id;
            }
        }
        return selectedId;
    }

    private String chapterOverview(@Nullable ClientModel.Chapter chapter) {
        if (chapter == null) {
            return "list";
        }
        return meta == null ? (chapter.overview == null ? "list" : chapter.overview) : meta.effectiveOverview(chapter);
    }

    /** Active overview mode for the currently selected chapter, respecting cover/index toggle. */
    private String activeChapterOverview() {
        if (userForcedSpreadIndex || indexMode) {
            return "list";
        }
        if (meta == null) {
            return "list";
        }
        return meta.effectiveOverview(selectedChapter());
    }

    private boolean isBoardTreeMode() {
        return "tree".equals(activeChapterOverview());
    }

    private boolean isBoardGalleryMode() {
        return "gallery".equals(activeChapterOverview());
    }

    private boolean isBoardMode() {
        return isBoardTreeMode() || isBoardGalleryMode();
    }

    private void syncOverviewModeForChapter() {
        ClientModel.Chapter current = selectedChapter();
        if (current != null && isBoardOverview(chapterOverview(current))) {
            lastBoardChapterId = current.id;
        }
        bookTreeMode = isBoardTreeMode();
        float saved = OverviewConfig.rememberedScroll(bookId, selectedChapterId);
        galleryScroll = saved;
        galleryScrollTarget = saved;
        syncSearchFieldVisibility();
    }

    private void syncSearchFieldVisibility() {
        if (field == null) {
            return;
        }
        boolean show = !isBoardMode();
        field.setVisible(show);
        field.setEditable(show);
        field.active = show;
        if (!show) {
            field.setFocused(false);
        }
    }

    /** Switches a board-capable book cleanly between its board view (tree/gallery) and the spread cover/index view. */
    private void setBookTreeView(boolean board) {
        if (!supportsBookTree) {
            return;
        }
        userForcedSpreadIndex = !board;
        treePressed = false;
        treeDragging = false;
        treeDragStart = null;
        if (!board) {
            bookTreeMode = isBoardTreeMode();
            boolean hasLanding = meta != null && meta.landingText() != null && !meta.landingText().isBlank();
            introMode = hasLanding;
            entryPage = 0;
            chapterPage = 0;
        } else {
            List<ClientModel.Chapter> scope = tabChapters();
            if (scope.isEmpty()) {
                scope = bookChapters;
            }
            List<String> chapterIds = new ArrayList<>(scope.size());
            java.util.Map<String, ClientModel.Chapter> byId = new java.util.HashMap<>(scope.size() * 2);
            for (ClientModel.Chapter ch : scope) {
                chapterIds.add(ch.id);
                byId.put(ch.id, ch);
            }
            String softCur = softProgressActive() ? softGuide().currentChapterId() : null;
            String targetId = pickBoardChapterId(chapterIds, id -> chapterOverview(byId.get(id)),
                    selectedChapterId, lastBoardChapterId, softCur);
            if (targetId != null && !targetId.equals(selectedChapterId)) {
                selectedChapterId = targetId;
                treeTabFollowId = null;
                if (bookId != null) {
                    ProgressScreen.rememberChapter(bookId, selectedChapterId);
                }
                ClientModel.Chapter switched = byId.get(targetId);
                ClientModel m = ClientProgress.model();
                if (switched != null && m != null) {
                    Ui.applyBookLook(m.bookMeta(BookIndexLogic.effectiveBookId(switched)));
                }
            }
            treeFitKey = "";
            syncOverviewModeForChapter();
        }
        syncSearchFieldVisibility();
        ProgressFeedback.bookFlip(meta == null ? null : meta.flipSound());
    }

    /** A live bundle change: re-read the book; close when its chapters are gone. */
    void onHotReload() {
        // nodes may have moved: refit the map to the reloaded chapter instead of keeping the old camera
        treeFitKey = "";
        rebuildWidgets();
        if (bookChapters.isEmpty() && ClientProgress.model() != null) {
            Minecraft.getInstance().setScreen(parent);
        }
    }

    /** The chapter the index starts on: the named one when it is here, else the first the player may open. */
    private String pickChapter(ClientModel m) {
        if (m == null || bookChapters.isEmpty()) {
            return null;
        }
        if (softProgressActive()) {
            String book = effectiveBookId(bookChapters.get(0));
            List<String> ids = new ArrayList<>();
            for (ClientModel.Chapter chapter : bookChapters) {
                if (!ClientProgress.chapterAlwaysHidden(chapter.id)) {
                    ids.add(chapter.id);
                }
            }
            String currentSoftChapter = softGuide().currentChapterId();
            String picked = BookIndexLogic.pickSoftGuideChapter(chapterIdParam, LAST_SOFT_CHAPTER.get(book),
                    currentSoftChapter, ProgressScreen.rememberedChapter(book), ids);
            if (currentSoftChapter != null && book != null) {
                LAST_SOFT_CHAPTER.put(book, currentSoftChapter);
            }
            if (picked != null) {
                return picked;
            }
        }
        for (ClientModel.Chapter chapter : bookChapters) {
            if (chapter.id.equals(chapterIdParam) && !ClientProgress.chapterAlwaysHidden(chapter.id)) {
                return chapter.id;
            }
        }
        for (ClientModel.Chapter chapter : bookChapters) {
            if (!ClientProgress.chapterAlwaysHidden(chapter.id)
                    && !ClientProgress.chapterHidden(chapter.id) && !ClientProgress.chapterLocked(chapter.id)) {
                return chapter.id;
            }
        }
        return bookChapters.get(0).id;
    }

    private ClientModel.Chapter selectedChapter() {
        for (ClientModel.Chapter chapter : bookChapters) {
            if (chapter.id.equals(selectedChapterId)) {
                return chapter;
            }
        }
        return bookChapters.isEmpty() ? null : bookChapters.get(0);
    }

    /** A book with nothing to do but read: no node carries a task or a reward. */
    private boolean pureReading(ClientModel m) {
        if (m == null) {
            return false;
        }
        for (ClientModel.Chapter chapter : bookChapters) {
            for (ClientModel.Node node : chapter.nodes.values()) {
                if (!node.tasks.isEmpty() || !node.rewards.isEmpty() || !node.choice.isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ render

    private static boolean chromeOn(@Nullable Boolean value) {
        return value == null || value;
    }

    /** The frame without its surface: the index fills only the book's own rectangle, never the whole screen. */
    private static BookShell.FrameSpec noSurfaceCopy(BookShell.FrameSpec frame) {
        return new BookShell.FrameSpec(frame.resource(), frame.layout(), frame.width(), frame.height(),
                frame.aspect(), frame.navWidth(), frame.navShare(), frame.padding(),
                BookShell.SurfaceSpec.EMPTY, frame.layers(), frame.chrome(), frame.renderer(), frame.slots());
    }

    private BookShell resolvedShell() {
        return meta == null ? BookShell.EMPTY
                : meta.shell().resolved(Minecraft.getInstance().getResourceManager());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        clicks.clear();
        hoverStack = ItemStack.EMPTY;
        hoverTip = null;
        ClientModel m = ClientProgress.model();
        BookShell shell = resolvedShell();
        BookShell.FrameSpec frame = shell.frame();
        FrameRenderContext backdropCtx = new FrameRenderContext(g, bookId, "spread", "index", width, height,
                0, 0, width, height, mouseX, mouseY, partialTick, elapsedSeconds());
        FrameDraw.drawBackdrop(g, width, height, shell, backdropCtx, () -> renderBlurredBackground(partialTick));
        atmosphere.render(g, width, height, elapsedSeconds(), ClientConfig.reduceMotion());
        if (m == null || resolved == null) {
            FrameDraw.drawFrame(g, noSurfaceCopy(frame), backdropCtx, () -> { });
            return;
        }
        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        int lmx = (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));
        BookAppearance.Metrics baseMt = resolved.metrics();
        BookAppearance.Metrics mt = BookAppearance.responsive(uiWidth, uiHeight, baseMt, BookAppearance.compact(bookId));
        lastBookX = (uiWidth - mt.bookW()) / 2;
        lastBookY = (uiHeight - mt.bookH()) / 2;
        lastBookW = mt.bookW();
        lastBookH = mt.bookH();
        lastTabLeft = lastBookX;
        lastTabRight = lastBookX + mt.bookmarkX() + mt.bookmarks().w();
        lastTabTop = lastBookY;
        lastNavHeader = null;
        lastDrawerPlan = null;
        FrameRenderContext bookCtx = new FrameRenderContext(g, bookId, "spread", "index", width, height,
                lastBookX, lastBookY, lastBookW, lastBookH, mouseX, mouseY, partialTick, elapsedSeconds());
        FrameDraw.drawFrame(g, noSurfaceCopy(frame), bookCtx, () -> { });
        // the same responsive size the page spread uses, around the same centre, so this book is exactly as
        // large there as on a page; every press converts back through spreadScale
        spreadScale = BookAppearance.spreadScale(uiWidth, uiHeight, baseMt, BookAppearance.compact(bookId));
        int umx = spreadScale == 1f ? lmx
                : Math.round(uiWidth / 2f + (lmx - uiWidth / 2f) / spreadScale);
        int umy = spreadScale == 1f ? lmy
                : Math.round(uiHeight / 2f + (lmy - uiHeight / 2f) / spreadScale);
        GuidePageLayout.Rect leftPage = new GuidePageLayout.Rect(lastBookX + mt.leftPage().x(),
                lastBookY + mt.leftPage().y(), mt.leftPage().w(), mt.leftPage().h());
        GuidePageLayout.Rect rightPage = new GuidePageLayout.Rect(lastBookX + mt.rightPage().x(),
                lastBookY + mt.rightPage().y(), mt.rightPage().w(), mt.rightPage().h());
        lastLeft = contentOf(leftPage, mt, true);
        lastRight = contentOf(rightPage, mt, false);
        g.pose().pushPose();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio, 1f);
        }
        if (spreadScale != 1f) {
            g.pose().translate(uiWidth / 2f, uiHeight / 2f, 0);
            g.pose().scale(spreadScale, spreadScale, 1f);
            g.pose().translate(-uiWidth / 2f, -uiHeight / 2f, 0);
        }
        if (isBoardMode()) {
            boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
            lastNavHeader = computeBoardNavHeader(m, mt);
            if (lastNavHeader.mode() != BookNavLayout.Mode.DRAWER_SWITCHER) {
                chapterDrawerOpen = false;
                chapterDrawerPinned = false;
            }
            if (lastNavHeader.mode() == BookNavLayout.Mode.TOP_TABS) {
                drawOuterTopTabs(g, lastNavHeader, light, umx, umy);
                g.flush();
                RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            }
            // one seamless board: leather frame and corner fittings kept, the spine and its stitch left out
            BookAppearance.drawBoard(g, resolved, lastBookX, lastBookY, mt);
        } else {
            chapterDrawerOpen = false;
            BookAppearance.drawBook(g, resolved, lastBookX, lastBookY, mt);
        }

        if (isBoardTreeMode()) {
            drawBookTree(g, m, umx, umy);
        } else if (isBoardGalleryMode()) {
            drawBoardGallery(g, m, umx, umy);
        } else if (indexMode) {
            drawFlat(g, m, mt, umx, umy);
        } else {
            drawSpreadLeft(g, m, mt, umx, umy);
            drawSpreadRight(g, m, mt, umx, umy);
        }
        if (chromeOn(frame.chrome().bookmarks())) {
            drawBookmarks(g, m, mt, umx, umy);
        }
        g.pose().popPose();
        FrameDraw.drawForeground(g, frame, bookCtx);
        if (!searchOverlay().isOpen()) {
            if (!hoverStack.isEmpty()) {
                g.renderTooltip(font, hoverStack, mouseX, mouseY);
            } else if (hoverTip != null) {
                Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
            }
        }
        searchOverlay().render(g, width, height, mouseX, mouseY);
    }

    /** A page's inside: padding toward the fore-edge on the left page, toward the spine on the right. */
    private static GuidePageLayout.Rect contentOf(GuidePageLayout.Rect page, BookAppearance.Metrics mt, boolean left) {
        int x = page.x() + (left ? mt.padOuter() : mt.padInner());
        int w = Math.max(1, page.w() - mt.padOuter() - mt.padInner());
        int top = page.y() + mt.padTop();
        int h = Math.max(1, page.h() - mt.padTop() - mt.padBottom());
        return new GuidePageLayout.Rect(x, top, w, h);
    }

    private void drawSpreadLeft(GuiGraphics g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        GuidePageLayout.Rect c = lastLeft;
        int y = drawBookHeader(g, mt, c, mouseX, mouseY, true);
        int footerY = c.y() + c.h() - FOOTER_H;
        int lift = softNextShown() ? 20 : 0;
        if (introMode) {
            drawIntro(g, mt, c, y, footerY, mouseX, mouseY);
            drawBookProgress(g, m, c.x(), footerY - 22 - lift, c.w());
            drawSoftNext(g, m, c.x(), c.w(), footerY, mouseX, mouseY);
            return;
        }
        if (progressBarShown()) {
            drawBookProgress(g, m, c.x(), y, c.w());
            y += 22;
        }
        Ui.textCenter(g, font, boldLabel("screen.kuronami_guide.book_chapters"), c.x() + c.w() / 2, y, Ui.BRIGHT);
        BookAppearance.drawSeparator(g, resolved, c.x() + c.w() / 2, y + 9, c.w());
        y += 19;
        int cap = rowCapacity(y, footerY - lift, ROW_H, ROW_GAP);
        List<ChapterSlot> slots = buildChapterSlots(bookChapters);
        chapterPage = clampPage(chapterPage, slots.size(), cap);
        for (ChapterSlot slot : pageSlice(slots, chapterPage, cap)) {
            if (slot.chapter() != null) {
                drawChapterRow(g, m, slot.chapter(), c.x(), y, c.w(), mouseX, mouseY);
            } else {
                drawChapterSectionRow(g, slot.sectionLabel(), c.x(), y, c.w());
            }
            y += ROW_H + ROW_GAP;
        }
        drawPager(g, mt, c.x(), footerY + 1, c.w(), chapterPage, pageCount(slots.size(), cap),
                () -> chapterPage = clampPage(chapterPage - 1, slots.size(), cap), mouseX, mouseY,
                () -> chapterPage = clampPage(chapterPage + 1, slots.size(), cap));
        drawSoftNext(g, m, c.x(), c.w(), footerY, mouseX, mouseY);
    }

    private record ChapterSlot(@Nullable ClientModel.Chapter chapter, @Nullable String sectionLabel) {
    }

    private static List<ChapterSlot> buildChapterSlots(List<ClientModel.Chapter> chapters) {
        List<ChapterSlot> out = new ArrayList<>(chapters.size() + 4);
        String prevSection = null;
        for (int i = 0; i < chapters.size(); i++) {
            ClientModel.Chapter ch = chapters.get(i);
            String sec = ch.section == null ? null : ch.section.getString().trim();
            if (sec != null && sec.isEmpty()) {
                sec = null;
            }
            if (sec != null && !sec.equals(prevSection)) {
                out.add(new ChapterSlot(null, sec));
                prevSection = sec;
            } else if (i > 0 && ch.groupDivider) {
                out.add(new ChapterSlot(null, null));
            }
            out.add(new ChapterSlot(ch, null));
        }
        return out;
    }

    private void drawChapterSectionRow(GuiGraphics g, @Nullable String label, int x, int y, int w) {
        int lineY = y + ROW_H / 2;
        if (label == null || label.isBlank()) {
            Ui.divider(g, x + 2, lineY, Math.max(4, w - 4));
            return;
        }
        String shown = trim(label, Math.max(12, w - 16));
        int tw = Ui.textWidth(font, shown);
        Ui.text(g, font, shown, x + 2, y + 4, Ui.MUTED);
        int ruleX = x + 6 + tw;
        int ruleW = x + w - ruleX - 2;
        if (ruleW > 6) {
            Ui.divider(g, ruleX, y + 8, ruleW);
        }
    }

    private void drawIntro(GuiGraphics g, BookAppearance.Metrics mt, GuidePageLayout.Rect c, int y, int footerY,
                           int mouseX, int mouseY) {
        int ctaH = supportsBookTree ? 22 : 0;
        int limit = footerY - (softNextShown() ? 50 : 30) - ctaH;
        drawLandingText(g, meta == null || meta.landingText() == null ? "" : meta.landingText(),
                c.x(), y + 4, c.w(), limit);
        if (supportsBookTree) {
            int btnY = footerY - (softNextShown() ? 42 : 22);
            int btnH = 16;
            int btnX = c.x();
            int btnW = c.w();
            boolean over = mouseX >= btnX && mouseX < btnX + btnW && mouseY >= btnY && mouseY < btnY + btnH;
            Ui.surface(g, btnX, btnY, btnW, btnH, Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
            Ui.outline(g, btnX, btnY, btnW, btnH, Ui.R2,
                    over ? Ui.ACCENT : Tiles.withAlpha(Ui.ACCENT, 0.58f));
            g.fill(btnX + 1, btnY + 2, btnX + 3, btnY + btnH - 2, Ui.ACCENT);
            Tiles.icon(g, "tree", btnX + 7, btnY + 3, 10, Ui.ACCENT);
            String label = Component.translatable("screen.kuronami_guide.book_view_tree").getString();
            Ui.text(g, font, trim(label, Math.max(20, btnW - 32)), btnX + 21, btnY + 4, over ? Ui.BRIGHT : Ui.TEXT);
            softChevron(g, btnX + btnW - 9, btnY + 4, Ui.ACCENT);
            clicks.add(new Click(btnX, btnY, btnW, btnH, () -> setBookTreeView(true)));
        }
    }

    /** Wraps multi-paragraph landing text, honouring explicit newlines instead of drawing literal LF glyphs. */
    private void drawLandingText(GuiGraphics g, String raw, int x, int y, int w, int limit) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String[] paragraphs = raw.split("\\r?\\n", -1);
        for (String paragraph : paragraphs) {
            if (paragraph.isBlank()) {
                y += 6;
                if (y + 9 > limit) {
                    return;
                }
                continue;
            }
            for (String line : GuidePageLayout.wrapLines(paragraph, w, w, s -> Ui.textWidthScaled(font, s, 1f))) {
                if (y + 9 > limit) {
                    return;
                }
                Ui.text(g, font, line, x, y, Ui.TEXT);
                y += 13;
            }
        }
    }

    private void drawSpreadRight(GuiGraphics g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        GuidePageLayout.Rect c = lastRight;
        int footerY = c.y() + c.h() - FOOTER_H;
        drawSearchField(g, c, mouseX, mouseY);
        int y = c.y() + 18;
        boolean searching = query != null && !query.isBlank();
        ClientModel.Chapter activeCh = selectedChapter();
        List<ClientModel.Node> entries = searching
                ? searchBookEntries(m, query)
                : entriesOf(activeCh);
        String rightHeading = searching
                ? boldFit(Component.translatable("screen.kuronami_guide.search").getString()
                        + " (" + entries.size() + ")", c.w())
                : (introMode && activeCh != null
                        ? boldFit(activeCh.title.getString(), c.w())
                        : boldLabel("screen.kuronami_guide.book_entries"));
        Ui.textCenter(g, font, rightHeading, c.x() + c.w() / 2, y, Ui.BRIGHT);
        BookAppearance.drawSeparator(g, resolved, c.x() + c.w() / 2, y + 9, c.w());
        y += 19;
        int cap;
        if (!searching && "catalog".equals(activeChapterOverview())) {
            int availH = Math.max(40, footerY - y - 2);
            List<String> allKeys = new ArrayList<>(entries.size());
            for (ClientModel.Node n : entries) {
                allKeys.add(n.key);
            }
            OverviewGalleryLayout.GridPlan probe = OverviewGalleryLayout.layoutCatalog(c.x(), y, c.w(), availH, allKeys);
            int rowsPerPage = Math.max(1, (availH + OverviewGalleryLayout.GAP_Y) / (probe.cardH() + OverviewGalleryLayout.GAP_Y));
            cap = Math.max(1, rowsPerPage * probe.columns());
            entryPage = clampPage(entryPage, entries.size(), cap);
            List<ClientModel.Node> pageNodes = pageSlice(entries, entryPage, cap);
            List<String> pageKeys = new ArrayList<>(pageNodes.size());
            for (ClientModel.Node n : pageNodes) {
                pageKeys.add(n.key);
            }
            OverviewGalleryLayout.GridPlan pagePlan = OverviewGalleryLayout.layoutCatalog(c.x(), y, c.w(), availH, pageKeys);
            boolean soft = softProgressActive();
            String currentKey = soft ? softGuide().currentKey() : null;
            boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
            for (OverviewGalleryLayout.CardSlot slot : pagePlan.cards()) {
                ClientModel.Node node = pageNodes.get(slot.index());
                boolean over = mouseX >= slot.x() && mouseX < slot.x() + slot.w()
                        && mouseY >= slot.y() && mouseY < slot.y() + slot.h();
                boolean isCurrent = soft && node.key.equals(currentKey);
                boolean isReached = soft && ClientProgress.isGuideReached(node.key);
                OverviewCardRenderer.drawCatalogCard(g, font, node, slot.x(), slot.y(), slot.w(), slot.h(),
                        light, soft, isCurrent, isReached, over);
                if (over) {
                    boolean unk = ClientProgress.isUnknownActive(node);
                    String sub = OverviewGalleryLayout.oneLineSummary(
                            node.subtitle == null ? null : node.subtitle.getString(),
                            GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName), unk);
                    Component t = ClientProgress.displayTitle(node).copy().withStyle(ChatFormatting.BOLD);
                    hoverTip = sub.isEmpty() ? List.of(t)
                            : List.of(t, Component.literal(sub).withStyle(ChatFormatting.GRAY));
                }
                clicks.add(new Click(slot.x(), slot.y(), slot.w(), slot.h(), () -> {
                    if (!soft && ProgressScreen.refusesDetails(node)) {
                        ProgressFeedback.locked();
                    } else {
                        ClientModel.Chapter owner = m.chapterOf.get(node.key);
                        if (owner != null) {
                            ProgressScreen.rememberChapter(effectiveBookId(owner), owner.id);
                        }
                        GuidePageScreen.open(this, node.key);
                    }
                }));
            }
        } else {
            cap = rowCapacity(y, footerY, ROW_H, ROW_GAP);
            entryPage = clampPage(entryPage, entries.size(), cap);
            if (searching && entries.isEmpty()) {
                Ui.textCenter(g, font, Component.translatable("screen.kuronami_guide.search_empty"),
                        c.x() + c.w() / 2, y + 6, Ui.MUTED);
            } else {
                for (ClientModel.Node node : pageSlice(entries, entryPage, cap)) {
                    drawEntryRow(g, m, node, c.x(), y, c.w(), mouseX, mouseY, searching);
                    y += ROW_H + ROW_GAP;
                }
            }
        }
        List<String> keys = new ArrayList<>();
        java.util.Set<String> readByDefault = new java.util.HashSet<>();
        for (ClientModel.Node node : entriesOf(selectedChapter())) {
            keys.add(node.key);
            if (node.readByDefault) {
                readByDefault.add(node.key);
            }
        }
        drawPager(g, mt, c.x() + 20, footerY + 1, c.w() - 20, entryPage, pageCount(entries.size(), cap),
                () -> entryPage = clampPage(entryPage - 1, entries.size(), cap), mouseX, mouseY,
                () -> entryPage = clampPage(entryPage + 1, entries.size(), cap));
        markAllReadButton(g, c.x(), footerY + 1, mouseX, mouseY, keys, readByDefault);
    }

    /** The flat list ({@code index}): every entry of the book in one flow over the two pages. */
    private void drawFlat(GuiGraphics g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        GuidePageLayout.Rect left = lastLeft;
        GuidePageLayout.Rect right = lastRight;
        int footerY = left.y() + left.h() - FOOTER_H;
        int y = drawBookHeader(g, mt, left, mouseX, mouseY, true);
        List<ClientModel.Node> all = new ArrayList<>();
        for (ClientModel.Chapter chapter : bookChapters) {
            all.addAll(entriesOf(chapter));
        }
        List<ClientModel.Node> filtered = (query != null && !query.isBlank())
                ? searchBookEntries(m, query)
                : all;
        List<String> keys = new ArrayList<>();
        java.util.Set<String> readByDefault = new java.util.HashSet<>();
        for (ClientModel.Node node : all) {
            keys.add(node.key);
            if (node.readByDefault) {
                readByDefault.add(node.key);
            }
        }
        boolean landing = meta != null && meta.landingText() != null && !meta.landingText().isBlank()
                && (query == null || query.isBlank());
        if (landing) {
            // the pamphlet opening: the book's own words on the left page, the entries on the right
            int limit = footerY - (softNextShown() ? 50 : 30);
            drawLandingText(g, meta.landingText(), left.x(), y + 4, left.w(), limit);
            drawBookProgress(g, m, left.x(), footerY - 22 - (softNextShown() ? 20 : 0), left.w());
            drawSoftNext(g, m, left.x(), left.w(), footerY, mouseX, mouseY);
            drawSearchField(g, right, mouseX, mouseY);
            int rightY = right.y() + 18;
            Ui.textCenter(g, font, boldLabel("screen.kuronami_guide.book_entries"), right.x() + right.w() / 2, rightY, Ui.BRIGHT);
            BookAppearance.drawSeparator(g, resolved, right.x() + right.w() / 2, rightY + 9, right.w());
            rightY += 19;
            int cap = rowCapacity(rightY, footerY, ROW_H, ROW_GAP);
            flatPage = clampPage(flatPage, filtered.size(), cap);
            int from = flatPage * cap;
            for (int i = from; i < Math.min(filtered.size(), from + cap); i++) {
                drawEntryRow(g, m, filtered.get(i), right.x(), rightY, right.w(), mouseX, mouseY);
                rightY += ROW_H + ROW_GAP;
            }
            drawPager(g, mt, right.x() + 20, footerY + 1, right.w() - 20, flatPage, pageCount(filtered.size(), cap),
                    () -> flatPage = clampPage(flatPage - 1, filtered.size(), cap), mouseX, mouseY,
                    () -> flatPage = clampPage(flatPage + 1, filtered.size(), cap));
            markAllReadButton(g, right.x(), footerY + 1, mouseX, mouseY, keys, readByDefault);
            return;
        }
        if (progressBarShown()) {
            drawBookProgress(g, m, left.x(), y, left.w());
            y += 22;
        }
        Ui.textCenter(g, font, boldLabel("screen.kuronami_guide.book_entries"), left.x() + left.w() / 2, y, Ui.BRIGHT);
        BookAppearance.drawSeparator(g, resolved, left.x() + left.w() / 2, y + 9, left.w());
        y += 19;
        int lift = softNextShown() ? 20 : 0;
        int leftCap = rowCapacity(y, footerY - lift, ROW_H, ROW_GAP);
        int perSpread = leftCap + rowCapacity(right.y() + 37, footerY, ROW_H, ROW_GAP);
        flatPage = clampPage(flatPage, filtered.size(), perSpread);
        int from = flatPage * perSpread;
        int rowY = y;
        for (int i = from; i < Math.min(filtered.size(), from + leftCap); i++) {
            drawEntryRow(g, m, filtered.get(i), left.x(), rowY, left.w(), mouseX, mouseY);
            rowY += ROW_H + ROW_GAP;
        }
        drawSoftNext(g, m, left.x(), left.w(), footerY, mouseX, mouseY);
        drawSearchField(g, right, mouseX, mouseY);
        int rightY = right.y() + 18;
        boolean rightHas = from + leftCap < filtered.size();
        if (rightHas) {
            Ui.textCenter(g, font, boldLabel("screen.kuronami_guide.book_entries"), right.x() + right.w() / 2, rightY, Ui.BRIGHT);
            BookAppearance.drawSeparator(g, resolved, right.x() + right.w() / 2, rightY + 9, right.w());
            rightY += 19;
        }
        for (int i = from + leftCap; i < Math.min(filtered.size(), from + perSpread); i++) {
            drawEntryRow(g, m, filtered.get(i), right.x(), rightY, right.w(), mouseX, mouseY);
            rightY += ROW_H + ROW_GAP;
        }
        drawPager(g, mt, left.x(), footerY + 1, left.w(), flatPage, pageCount(filtered.size(), perSpread),
                () -> flatPage = clampPage(flatPage - 1, filtered.size(), perSpread), mouseX, mouseY,
                () -> flatPage = clampPage(flatPage + 1, filtered.size(), perSpread));
        markAllReadButton(g, right.x(), footerY + 1, mouseX, mouseY, keys, readByDefault);
    }

    /** The shared head row: back, the book's title, and (in the spread index) the intro and tree switches. */
    private int drawBookHeader(GuiGraphics g, BookAppearance.Metrics mt, GuidePageLayout.Rect c, int mouseX,
                               int mouseY, boolean switches) {
        int y = c.y();
        BookShell.FrameSpec frame = meta == null ? BookShell.FrameSpec.EMPTY : meta.shell().frame();
        if (chromeOn(frame.chrome().backButton())) {
            iconButton(g, "back", Ui.MUTED, c.x(), y, 18, 9,
                    List.of(Component.translatable("screen.kuronami_guide.page.back_tip")), mouseX, mouseY,
                    this::close);
        }
        // with several books, the way back to the library sits beside the back button
        ClientModel headerModel = ClientProgress.model();
        boolean showLibrary = chromeOn(frame.chrome().libraryButton())
                && headerModel != null && BookIndexLogic.visibleBooks(headerModel).size() >= 2;
        if (showLibrary) {
            iconButton(g, "library", Ui.MUTED, c.x() + 22, y, 18, 11,
                    List.of(Component.translatable("screen.kuronami_guide.book_library")), mouseX, mouseY,
                    () -> Minecraft.getInstance().setScreen(new BookLibraryScreen(this)));
        }
        String title = meta == null || meta.title() == null || meta.title().isBlank()
                ? Component.translatable("screen.kuronami_guide.book_index").getString() : meta.title();
        int right = c.x() + c.w();
        boolean showTree = switches && chromeOn(frame.chrome().treeButton())
                && (supportsBookTree || !(meta != null && !meta.openWithoutBook() && pureReading(headerModel)));
        boolean showSettings = chromeOn(frame.chrome().settingsButton());
        boolean showIntro = switches && meta != null && meta.landingText() != null && !meta.landingText().isBlank();
        // the switches stack leftwards from the right edge: tree, settings, then the intro
        int cursor = right;
        if (showTree) {
            int bx = cursor - 18;
            boolean over = mouseX >= bx && mouseX < bx + 18 && mouseY >= y && mouseY < y + 18;
            if (over) {
                Ui.surface(g, bx, y, 18, 18, Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable(supportsBookTree
                        ? "screen.kuronami_guide.book_view_tree"
                        : "screen.kuronami_guide.page_tree"));
            }
            Tiles.icon(g, "tree", bx + (18 - 11) / 2f, y + (18 - 11) / 2f, 11, over ? Ui.BRIGHT : Ui.MUTED);
            clicks.add(new Click(bx, y, 18, 18, supportsBookTree
                    ? () -> setBookTreeView(true)
                    : () -> ProgressScreen.openTree(bookId, selectedChapterId)));
            cursor -= 22;
        }
        if (showSettings) {
            int bx = cursor - 18;
            boolean over = mouseX >= bx && mouseX < bx + 18 && mouseY >= y && mouseY < y + 18;
            if (over) {
                Ui.surface(g, bx, y, 18, 18, Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.settings"));
            }
            Tiles.icon(g, "gear", bx + (18 - 11) / 2f, y + (18 - 11) / 2f, 11, over ? Ui.BRIGHT : Ui.MUTED);
            clicks.add(new Click(bx, y, 18, 18, () -> {
                ProgressFeedback.click();
                Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId));
            }));
            cursor -= 22;
        }
        if (showIntro) {
            int bx = cursor - 18;
            boolean over = mouseX >= bx && mouseX < bx + 18 && mouseY >= y && mouseY < y + 18;
            if (introMode || over) {
                Ui.surface(g, bx, y, 18, 18, Ui.R2, Ui.OVERLAY_1);
            }
            if (introMode) {
                g.fill(bx + 2, y + 17, bx + 16, y + 18, Ui.ACCENT);
            }
            if (over) {
                hoverTip = List.of(Component.translatable(introMode
                        ? "screen.kuronami_guide.book_chapters"
                        : "screen.kuronami_guide.book_intro"));
            }
            Ui.textCenter(g, font, "i", bx + 9, y + 5, (introMode || over) ? Ui.BRIGHT : Ui.MUTED);
            clicks.add(new Click(bx, y, 18, 18, () -> {
                introMode = !introMode;
                ProgressFeedback.click();
            }));
        }
        int titleY = y + 18;
        Ui.text(g, font, boldFit(title, Math.max(20, c.w() - 10)), c.x() + 6, titleY + 1, Ui.BRIGHT);
        BookAppearance.drawSeparator(g, resolved, c.x() + c.w() / 2, titleY + 10, c.w());
        return titleY + 20;
    }

    private boolean unreadMarksShown() {
        return !softProgressActive()
                && (meta == null || meta.features() == null || meta.features().unreadMarks());
    }

    private boolean progressBarShown() {
        return !softProgressActive()
                && (meta == null || meta.features() == null || meta.features().progressBar());
    }

    private boolean chapterProgressShown() {
        return !softProgressActive()
                && BookIndexLogic.chapterProgressShown(meta == null ? null : meta.features());
    }

    private boolean softProgressActive() {
        return meta != null && meta.softProgress();
    }

    private SoftGuideState cachedSoftGuide;
    private long cachedSoftRevision = Long.MIN_VALUE;
    private List<ClientModel.Chapter> cachedSoftChapters;

    private SoftGuideState softGuide() {
        ClientModel m = ClientProgress.model();
        if (m == null) {
            return new SoftGuideState(null, null, java.util.Map.of());
        }
        long rev = ClientProgress.revision();
        if (cachedSoftGuide != null && cachedSoftRevision == rev && cachedSoftChapters == bookChapters) {
            return cachedSoftGuide;
        }
        cachedSoftGuide = BookIndexLogic.softGuideOf(bookChapters, chapter -> entriesOf(chapter),
                ClientProgress::isGuideReached);
        cachedSoftRevision = rev;
        cachedSoftChapters = bookChapters;
        return cachedSoftGuide;
    }

    private boolean softNextShown() {
        return softProgressActive() && softGuide().currentKey() != null;
    }

    /** A small right-pointing chevron drawn pixel by pixel (the soft-progress "next" mark). */
    private static void softChevron(GuiGraphics g, int x, int y, int color) {
        for (int r = 0; r < 7; r++) {
            int w = r <= 3 ? r + 1 : 7 - r;
            g.fill(x, y + r, x + w, y + r + 1, color);
        }
    }

    private void drawSoftMark(GuiGraphics g, int x, int y, SoftChapterState state) {
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        if (state == SoftChapterState.CURRENT) {
            softChevron(g, x + 3, y, Ui.ACCENT);
        } else if (state == SoftChapterState.REACHED) {
            Tiles.icon(g, "tick", x, y, 10, Tiles.softReachedInk(light));
        }
    }

    /** The left page's quiet next-stop bar above the pager; shows only when the soft current stop is known. */
    private void drawSoftNext(GuiGraphics g, ClientModel m, int x, int w, int footerY, int mouseX, int mouseY) {
        if (!softProgressActive() || m == null) {
            return;
        }
        String key = softGuide().currentKey();
        if (key == null) {
            return;
        }
        ClientModel.Node node = m.nodesByKey.get(key);
        if (node == null) {
            return;
        }
        int barY = footerY - 18;
        int h = 16;
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= barY && mouseY < barY + h;
        Ui.surface(g, x, barY, w, h, Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, x, barY, w, h, Ui.R2, over ? Tiles.withAlpha(Ui.ACCENT, 0.75f) : Ui.HAIRLINE);
        softChevron(g, x + 6, barY + 4, Ui.ACCENT);
        String nextText = Component.translatable("screen.kuronami_guide.soft_next",
                ClientProgress.displayTitle(node).getString()).getString();
        String shown = trim(nextText, Math.max(12, w - 21));
        Ui.text(g, font, shown, x + 15, barY + 4, over ? Ui.BRIGHT : Ui.TEXT);
        if (over) {
            hoverTip = List.of(Component.literal("\u25b8 " + nextText));
        }
        clicks.add(new Click(x, barY, w, h, () -> {
            ClientModel.Chapter owner = m.chapterOf.get(node.key);
            if (owner != null) {
                ProgressScreen.rememberChapter(effectiveBookId(owner), owner.id);
            }
            ProgressFeedback.click();
            GuidePageScreen.open(this, node.key);
        }));
    }

    /** The book's progress: its label and value over the bar. */
    private void drawBookProgress(GuiGraphics g, ClientModel m, int x, int y, int w) {
        if (!progressBarShown()) {
            return;
        }
        int total = 0;
        int done = 0;
        for (ClientModel.Chapter chapter : bookChapters) {
            for (ClientModel.Node node : entriesOf(chapter)) {
                total++;
                if (ClientProgress.state(node.key) == State.DONE) {
                    done++;
                }
            }
        }
        String label = Component.translatable("screen.kuronami_guide.book_progress").getString()
                + " " + done + "/" + total;
        Ui.text(g, font, trim(label, w), x, y, Ui.MUTED);
        int barY = y + 10;
        float fraction = total == 0 ? 0f : done / (float) total;
        Ui.surface(g, x, barY, w, 6, 3, Ui.OVERLAY_1);
        int filled = Math.max(0, Math.min(w, Math.round(w * fraction)));
        if (filled > 0) {
            g.fill(x, barY, x + filled, barY + 6, Tiles.GREEN_TEXT);
        }
    }

    private void drawChapterRow(GuiGraphics g, ClientModel m, ClientModel.Chapter chapter, int x, int y, int w,
                                int mouseX, int mouseY) {
        boolean selected = chapter.id.equals(selectedChapterId);
        if (selected) {
            Ui.surface(g, x - 2, y, w + 4, ROW_H, Ui.R2, Ui.OVERLAY_1);
            g.fill(x - 2, y, x, y + ROW_H, Ui.ACCENT);
        }
        List<ClientModel.Node> nodes = entriesOf(chapter);
        List<State> states = new ArrayList<>(nodes.size());
        List<Boolean> read = new ArrayList<>(nodes.size());
        BookReadState store = BookReadState.get();
        for (ClientModel.Node node : nodes) {
            states.add(ClientProgress.state(node.key));
            read.add(store.isRead(node.key, node.readByDefault));
        }
        boolean soft = softProgressActive();
        SoftChapterState softState = soft ? softGuide().chapterState(chapter.id) : SoftChapterState.NONE;
        Stats stats = stats(states, read);
        ChapterBadge badge = badgeFor(stats);
        int badgeW = soft ? (softState == SoftChapterState.NONE ? 0 : 12) : badgeWidth(g, badge, stats);
        if (chapter.iconTexture != null) {
            Tiles.textureIcon(g, chapter.iconTexture, x, y + 2, 12);
        } else if (!chapter.icon.isEmpty()) {
            drawItem(g, chapter.icon, x, y + 2, 12);
        }
        int tx = x + 16;
        String title = trim(chapter.title.getString(), Math.max(12, w - 16 - badgeW - 4));
        boolean locked = !soft && ClientProgress.chapterLocked(chapter.id);
        Ui.text(g, font, selected && !locked ? boldFit(title, Math.max(12, w - 16 - badgeW - 4)) : title, tx, y + 4, locked ? Ui.DIM : selected ? Ui.BRIGHT : Ui.TEXT);
        if (soft) {
            drawSoftMark(g, x + w - 12, y + 4, softState);
        } else {
            drawChapterBadge(g, badge, stats, x + w - badgeW, y + 3, badgeW);
        }
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW_H;
        if (over && hasChapterSubtitle(chapter)) {
            hoverTip = List.of(
                    chapter.title.copy().withStyle(ChatFormatting.BOLD),
                    chapter.subtitle.copy().withStyle(ChatFormatting.GRAY));
        }
        clicks.add(new Click(x, y, w, ROW_H, () -> {
            selectedChapterId = chapter.id;
            ProgressScreen.rememberChapter(bookId, chapter.id);
            entryPage = 0;
            introMode = false;
            userForcedSpreadIndex = false;
            treeFitKey = "";
            treeTabFollowId = null;
            syncOverviewModeForChapter();
            Ui.applyBookLook(m.bookMeta(BookIndexLogic.effectiveBookId(chapter)));
            ProgressFeedback.click();
        }));
    }

    private void drawEntryRow(GuiGraphics g, ClientModel m, ClientModel.Node node, int x, int y, int w,
                              int mouseX, int mouseY) {
        drawEntryRow(g, m, node, x, y, w, mouseX, mouseY, false);
    }

    private void drawEntryRow(GuiGraphics g, ClientModel m, ClientModel.Node node, int x, int y, int w,
                              int mouseX, int mouseY, boolean showChapterHint) {
        boolean soft = softProgressActive();
        SoftGuideState guide = soft ? softGuide() : null;
        boolean current = soft && node.key.equals(guide.currentKey());
        boolean reached = soft && ClientProgress.isGuideReached(node.key);
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW_H;
        if (current) {
            g.fill(x, y, x + w, y + ROW_H, Tiles.withAlpha(Ui.ACCENT, light ? 0.14f : 0.13f));
        }
        boolean locked = !soft && ProgressScreen.refusesDetails(node);
        EntryBadge badge = entryBadge(ClientProgress.state(node.key), BookReadState.get().isRead(node.key, node.readByDefault));
        int badgeW = soft ? (current || reached ? 12 : 0) : entryBadgeWidth(g, badge);
        boolean unk = ClientProgress.isUnknownActive(node);
        if (unk && node.unknownIconTexture != null) {
            Tiles.textureIcon(g, node.unknownIconTexture, x, y + 2, 12);
        } else if (unk && node.unknownIconEntity != null) {
            Tiles.textureIcon(g, node.unknownIconEntity, x, y + 2, 12);
        } else if (unk && !node.unknownIcon.isEmpty()) {
            drawItem(g, node.unknownIcon, x, y + 2, 12);
        } else if (node.iconTexture != null) {
            Tiles.textureIcon(g, node.iconTexture, x, y + 2, 12);
        } else if (node.iconEntity != null) {
            Tiles.textureIcon(g, node.iconEntity, x, y + 2, 12);
        } else if (!node.icon.isEmpty()) {
            drawItem(g, node.icon, x, y + 2, 12);
        }
        EntryCodex.StampSpec stamp = ClientProgress.activeStamp(node);
        int stampReserve = stamp != null ? Math.min(stamp.size(), ROW_H - 4) + 3 : 0;
        ClientModel.Chapter owner = m.chapterOf.get(node.key);
        String chapterLabel = null;
        int chapterHintW = 0;
        if (showChapterHint && owner != null && w >= 112) {
            int maxChW = Math.max(24, Math.round(w * 0.34f));
            chapterLabel = trim(owner.title.getString(), maxChW);
            if (!chapterLabel.isEmpty()) {
                chapterHintW = Ui.textWidth(font, chapterLabel) + 6;
            }
        }
        int tx = x + 16;
        String title = trim(ClientProgress.displayTitle(node).getString(),
                Math.max(12, w - 16 - badgeW - stampReserve - chapterHintW - 4));
        Ui.text(g, font, title, tx, y + 4, locked ? Ui.DIM : over ? Ui.BRIGHT : Ui.TEXT);
        if (chapterLabel != null && !chapterLabel.isEmpty()) {
            Ui.textRight(g, font, chapterLabel, x + w - badgeW - stampReserve - 3, y + 4, Ui.MUTED);
        }
        if (stamp != null) {
            int sz = Math.min(stamp.size(), ROW_H - 4);
            net.minecraft.resources.ResourceLocation tex = net.minecraft.resources.ResourceLocation.tryParse(stamp.texture());
            if (tex != null) {
                int sx = x + w - badgeW - sz - 2;
                int sy = y + Math.max(0, (ROW_H - sz) / 2);
                Tiles.textureIcon(g, tex, sx, sy, sz);
            }
        }
        if (soft) {
            if (current) {
                softChevron(g, x + w - 11, y + 5, Ui.ACCENT);
            } else if (reached) {
                Tiles.icon(g, "tick", x + w - 10, y + 3, 10, Tiles.softReachedInk(light));
            }
        } else {
            drawEntryBadge(g, badge, node, x + w - badgeW, y + 2, badgeW);
        }
        if (over && showChapterHint && owner != null) {
            List<Component> tip = new ArrayList<>(3);
            tip.add(ClientProgress.displayTitle(node).copy().withStyle(ChatFormatting.BOLD));
            tip.add(owner.title.copy().withStyle(ChatFormatting.GRAY));
            if (!unk) {
                String sub = OverviewGalleryLayout.oneLineSummary(
                        node.subtitle == null ? null : node.subtitle.getString(),
                        GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName), false);
                if (!sub.isEmpty()) {
                    tip.add(Component.literal(sub).withStyle(ChatFormatting.DARK_GRAY));
                }
            }
            hoverTip = tip;
        }
        clicks.add(new Click(x, y, w, ROW_H, () -> {
            if (!soft && ProgressScreen.refusesDetails(node)) {
                ProgressFeedback.locked();
            } else {
                if (owner != null) {
                    if (!owner.id.equals(selectedChapterId)) {
                        selectedChapterId = owner.id;
                        treeFitKey = "";
                        treeTabFollowId = null;
                    }
                    ProgressScreen.rememberChapter(effectiveBookId(owner), owner.id);
                }
                GuidePageScreen.open(this, node.key);
            }
        }));
    }

    private int badgeWidth(GuiGraphics g, ChapterBadge badge, Stats stats) {
        if (badge == ChapterBadge.UNREAD && !unreadMarksShown()) {
            return 0;
        }
        if (badge != ChapterBadge.UNREAD && !chapterProgressShown()) {
            return 0;
        }
        return switch (badge) {
            case CLAIM -> Ui.textWidth(font, String.valueOf(Math.max(1, stats.claim())));
            case UNREAD -> 8 + 2 + Ui.textWidth(font, String.valueOf(Math.max(1, stats.unread())));
            case DONE -> 10;
            case PROGRESS -> Ui.textWidth(font, stats.done() + "/" + stats.total());
        };
    }

    private void drawChapterBadge(GuiGraphics g, ChapterBadge badge, Stats stats, int x, int y, int w) {
        if (badge == ChapterBadge.UNREAD && !unreadMarksShown()) {
            return;
        }
        if (badge != ChapterBadge.UNREAD && !chapterProgressShown()) {
            return;
        }
        switch (badge) {
            case CLAIM -> Ui.text(g, font, String.valueOf(stats.claim()), x + w - Ui.textWidth(font, String.valueOf(stats.claim())),
                    y + 1, Ui.BADGE);
            case UNREAD -> {
                diamond(g, x + 4, y + 5, 5, Ui.ACCENT);
                Ui.text(g, font, String.valueOf(stats.unread()), x + 10, y + 1, Ui.ACCENT);
            }
            case DONE -> Tiles.icon(g, "tick", x + w - 10, y, 10, Tiles.GREEN_TEXT);
            case PROGRESS -> Ui.textRight(g, font, stats.done() + "/" + stats.total(), x + w, y + 1, Ui.MUTED);
        }
    }

    private int entryBadgeWidth(GuiGraphics g, EntryBadge badge) {
        if (badge == EntryBadge.UNREAD && !unreadMarksShown()) {
            return 0;
        }
        if ((badge == EntryBadge.CLAIM || badge == EntryBadge.DONE) && !chapterProgressShown()) {
            return 0;
        }
        return switch (badge) {
            case CLAIM -> Ui.textWidth(font, Component.translatable("screen.kuronami_guide.book_claim").getString()) + 10;
            case DONE, LOCKED -> 10;
            case UNREAD -> 8;
            case NONE -> 0;
        };
    }

    private void drawEntryBadge(GuiGraphics g, EntryBadge badge, ClientModel.Node node, int x, int y, int w) {
        if (badge == EntryBadge.UNREAD && !unreadMarksShown()) {
            return;
        }
        if ((badge == EntryBadge.CLAIM || badge == EntryBadge.DONE) && !chapterProgressShown()) {
            return;
        }
        switch (badge) {
            case CLAIM -> {
                String label = Component.translatable("screen.kuronami_guide.book_claim").getString();
                Ui.surface(g, x, y, w, 12, Ui.R2, Ui.BADGE);
                Ui.text(g, font, label, x + (w - Ui.textWidth(font, label)) / 2, y + 2, Ui.BADGE_TEXT);
            }
            case DONE -> Tiles.icon(g, "tick", x + w - 10, y + 1, 10, Tiles.GREEN_TEXT);
            case LOCKED -> Tiles.icon(g, "lock", x + w - 10, y + 1, 10, Ui.DIM);
            case UNREAD -> diamond(g, x + 4, y + 6, 5, Ui.ACCENT);
            case NONE -> {
            }
        }
    }

    /** A small filled diamond (the unread mark), drawn pixel by pixel so no font glyph is needed. */
    static void diamond(GuiGraphics g, int cx, int cy, int size, int argb) {
        int half = Math.max(1, size / 2);
        for (int r = -half; r <= half; r++) {
            int width = (half - Math.abs(r)) * 2 + 1;
            width = Math.min(width, size);
            g.fill(cx - width / 2, cy + r, cx - width / 2 + width, cy + r + 1, argb);
        }
    }

    private void drawSearchField(GuiGraphics g, GuidePageLayout.Rect c, int mouseX, int mouseY) {
        Ui.surface(g, c.x() - 1, c.y() - 1, c.w() + 2, 16, Ui.R2, Ui.OVERLAY_1);
        field.setX(c.x() + 3);
        field.setY(c.y() + 2);
        field.setWidth(Math.max(20, c.w() - 6));
        field.render(g, mouseX, mouseY, 0);
    }

    /** The page-turn row: the sheet's own turn arrows each side (where there is a page to turn to) and the
     *  count between them. */
    private void drawPager(GuiGraphics g, BookAppearance.Metrics mt, int x, int y, int w, int page, int pages,
                           Runnable prev, int mouseX, int mouseY, Runnable next) {
        int count = Math.max(1, pages);
        BookShell.ChromeSpec chrome = meta == null ? BookShell.ChromeSpec.EMPTY : meta.shell().frame().chrome();
        boolean canPrev = page > 0;
        boolean canNext = page + 1 < count;
        if (chromeOn(chrome.arrows())) {
            if (canPrev) {
                pagerArrow(g, mt, mt.arrowLeft(), x, y, mouseX, mouseY, prev);
            }
            if (canNext) {
                pagerArrow(g, mt, mt.arrowRight(), x + w - 14, y, mouseX, mouseY, next);
            }
        }
        if (chromeOn(chrome.pageNumbers())) {
            int shown = Math.min(Math.max(1, page + 1), count);
            Ui.textCenter(g, font, shown + " / " + count, x + w / 2, y + 3, Ui.MUTED);
        }
    }

    /** One pager arrow: the sheet's picture where the sheet carries it, else the painted chevron. */
    private void pagerArrow(GuiGraphics g, BookAppearance.Metrics mt, BookAppearance.Arrow arrow, int x, int y,
                            int mouseX, int mouseY, Runnable action) {
        boolean over = mouseX >= x && mouseX < x + 14 && mouseY >= y && mouseY < y + 14;
        if (over) {
            Ui.surface(g, x, y, 14, 14, Ui.R2, Ui.OVERLAY_1);
        }
        if (mt.arrowInSheet(arrow)) {
            int u = over ? arrow.hoverU() : arrow.u();
            int v = over ? arrow.hoverV() : arrow.v();
            g.blit(resolved.texture(), x + (14 - arrow.w()) / 2, y + (14 - arrow.h()) / 2, u, v, arrow.w(),
                    arrow.h(), mt.sheetW(), mt.sheetH());
        } else {
            String icon = arrow == mt.arrowLeft() ? "back" : "chevron_right";
            Tiles.icon(g, icon, x + (14 - 11) / 2f, y + (14 - 11) / 2f, 11f, over ? Ui.BRIGHT : Ui.MUTED);
        }
        clicks.add(new Click(x, y, 14, 14, () -> {
            ProgressFeedback.click();
            action.run();
        }));
    }

    /** The mark-all-read tick: a quiet framed chip at the foot, shown only while something is still unread. */
    private void markAllReadButton(GuiGraphics g, int x, int y, int mouseX, int mouseY,
                                   List<String> keys, java.util.Set<String> readByDefault) {
        if (!unreadMarksShown() || softProgressActive()) {
            return;
        }
        boolean anyUnread = false;
        for (String key : keys) {
            if (!BookReadState.get().isRead(key, readByDefault.contains(key))) {
                anyUnread = true;
                break;
            }
        }
        if (!anyUnread) {
            return;
        }
        boolean over = mouseX >= x && mouseX < x + 14 && mouseY >= y && mouseY < y + 14;
        Ui.surface(g, x, y, 14, 14, Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, x, y, 14, 14, Ui.R2, Ui.HAIRLINE);
        Tiles.icon(g, "tick", x + (14 - 10) / 2f, y + (14 - 10) / 2f, 10, over ? Ui.BRIGHT : tilesColor());
        if (over) {
            hoverTip = List.of(Component.translatable("screen.kuronami_guide.book_mark_all_read"));
        }
        clicks.add(new Click(x, y, 14, 14, () -> {
            BookReadState.get().markAllRead(keys, readByDefault);
            ProgressFeedback.click();
        }));
    }

    /** A small icon button with a tooltip; the action plays its own sound where it has one. */
    private void iconButton(GuiGraphics g, String icon, int color, int x, int y, int size, int glyph,
                            List<Component> tip, int mouseX, int mouseY, Runnable action) {
        boolean over = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        if (over) {
            Ui.surface(g, x, y, size, size, Ui.R2, Ui.OVERLAY_1);
            hoverTip = tip;
        }
        Tiles.icon(g, icon, x + (size - glyph) / 2f, y + (size - glyph) / 2f, glyph, over ? Ui.BRIGHT : color);
        clicks.add(new Click(x, y, size, size, action));
    }

    private static int tilesColor() {
        return Ui.MUTED;
    }

    private void drawBookmarks(GuiGraphics g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        List<String> marks = BookBookmarks.get().list(bookId);
        BookAppearance.BookmarkStrip strip = mt.bookmarks();
        int capBottom = lastBookY + lastBookH;
        int gap = mt.bookmarkGapFor(BookBookmarks.MAX_BOOKMARKS);
        if (bookTreeMode && lastNavHeader != null && lastNavHeader.mode() == BookNavLayout.Mode.RIBBON) {
            BookShell.FrameSpec frame = meta == null ? BookShell.FrameSpec.EMPTY : meta.shell().frame();
            List<BookTreeLayout.RightRibbon> ribbons = BookTreeLayout.rightEdgeRibbons(
                    lastBookX, lastBookY, lastBookW, lastBookH,
                    chromeOn(frame.chrome().settingsButton()), true, true);
            int topY = lastBookY + lastBookH;
            for (BookTreeLayout.RightRibbon r : ribbons) {
                topY = Math.min(topY, r.y());
            }
            capBottom = topY - 6;
            int availH = Math.max(0, capBottom - (lastBookY + mt.bookmarkY()));
            gap = BookTreeLayout.bookmarkGapForHeight(availH, strip.h(), mt.bookmarkGap(),
                    Math.max(1, Math.min(marks.size(), BookBookmarks.MAX_BOOKMARKS)));
        }
        bookmarkHits.clear();
        bookmarkHitKeys.clear();
        int slot = 0;
        for (String key : marks) {
            ClientModel.Node node = m.nodesByKey.get(key);
            if (node == null) {
                continue;
            }
            int x = lastBookX + mt.bookmarkX();
            int y = lastBookY + mt.bookmarkY() + slot * (strip.h() + gap);
            if (supportsBookTree && y + strip.h() > capBottom) {
                break;
            }
            bookmarkHits.add(new GuidePageLayout.Rect(x, y, strip.w(), strip.h()));
            bookmarkHitKeys.add(key);
            boolean over = mouseX >= x && mouseX < x + strip.w() && mouseY >= y && mouseY < y + strip.h();
            if (mt.bookmarksInSheet()) {
                int u = over ? strip.hoverU() : strip.u();
                int v = strip.v() + BookBookmarks.colorIndex(slot) * strip.stepV();
                g.blit(resolved.texture(), x, y, u, v, strip.w(), strip.h(), mt.sheetW(), mt.sheetH());
            } else {
                int[] flat = {0xFFB0483E, 0xFF3E7CB0, 0xFFB08A3E, 0xFF5AA05A};
                Ui.surface(g, x, y, strip.w(), strip.h(), 0,
                        over ? Ui.OVERLAY_1 : flat[BookBookmarks.colorIndex(slot) % flat.length]);
            }
            boolean unk = ClientProgress.isUnknownActive(node);
            if (unk && node.unknownIconTexture != null) {
                Tiles.textureIcon(g, node.unknownIconTexture, x + (strip.w() - 12) / 2f, y + (strip.h() - 12) / 2f, 12);
            } else if (unk && node.unknownIconEntity != null) {
                Tiles.textureIcon(g, node.unknownIconEntity, x + (strip.w() - 12) / 2f, y + (strip.h() - 12) / 2f, 12);
            } else if (unk && !node.unknownIcon.isEmpty()) {
                drawItem(g, node.unknownIcon, x + (strip.w() - 12) / 2, y + (strip.h() - 12) / 2, 12);
            } else if (node.iconTexture != null) {
                Tiles.textureIcon(g, node.iconTexture, x + (strip.w() - 12) / 2f, y + (strip.h() - 12) / 2f, 12);
            } else if (!node.icon.isEmpty()) {
                drawItem(g, node.icon, x + (strip.w() - 12) / 2, y + (strip.h() - 12) / 2, 12);
            }
            if (over) {
                hoverTip = List.of(ClientProgress.displayTitle(node));
            }
            clicks.add(new Click(x, y, strip.w(), strip.h(), () -> GuidePageScreen.open(this, key)));
            slot++;
        }
    }

    private List<ClientModel.Node> entriesOf(ClientModel.Chapter chapter) {
        if (chapter == null) {
            return List.of();
        }
        List<ClientModel.Node> out = new ArrayList<>();
        for (ClientModel.Node node : chapter.nodes.values()) {
            if (ClientProgress.visible(node.key)) {
                out.add(node);
            }
        }
        return BookIndexLogic.orderChapterNodes(out);
    }

    /** Pure-Java searchable summary of one visible book entry for whole-book spread search. */
    record SearchCandidate(String key, String chapterId, String chapterTitle,
                           String displayTitle, @Nullable String subtitle,
                           @Nullable String descriptionText, @Nullable String itemText,
                           @Nullable String extraSearchText, boolean unknownActive) {
    }

    /**
     * Searches entries across every chapter in a book using {@link GuideSearchModal} (title, subtitle, item names,
     * chapter name, body text, and CJK 2-gram fallback), withholding spoiler body/subtitle/item text whenever
     * {@code unknownActive} is true.
     */
    static List<String> searchBookEntryKeys(List<SearchCandidate> candidates, @Nullable String rawQuery) {
        if (candidates == null || candidates.isEmpty() || rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        List<GuideSearchModal.Entry> entries = new ArrayList<>(candidates.size());
        for (SearchCandidate c : candidates) {
            String title = c.displayTitle() == null ? "" : c.displayTitle();
            String chTitle = c.chapterTitle() == null ? "" : c.chapterTitle();
            StringBuilder haystack = new StringBuilder();
            appendSearchFolded(haystack, title);
            appendSearchFolded(haystack, chTitle);
            if (c.unknownActive()) {
                entries.add(new GuideSearchModal.Entry(c.key(), title, chTitle, haystack.toString(), "", ""));
                continue;
            }
            if (c.subtitle() != null && !c.subtitle().isBlank()) {
                appendSearchFolded(haystack, c.subtitle());
            }
            String foldedItems = GuideSearch.normalizeQuery(c.itemText());
            if (!foldedItems.isEmpty()) {
                appendSearchFolded(haystack, foldedItems);
            }
            if (c.extraSearchText() != null && !c.extraSearchText().isBlank()) {
                if (!haystack.isEmpty()) {
                    haystack.append(' ');
                }
                haystack.append(c.extraSearchText());
            } else {
                String flatDesc = GuideSearch.flatten(c.descriptionText(), PageTargets::resolveLiveItemName);
                if (!flatDesc.isEmpty()) {
                    if (!haystack.isEmpty()) {
                        haystack.append(' ');
                    }
                    haystack.append(flatDesc);
                }
            }
            String body = GuideSearch.plain(c.descriptionText(), PageTargets::resolveLiveItemName);
            if (body.isEmpty() && c.subtitle() != null) {
                body = c.subtitle();
            }
            entries.add(new GuideSearchModal.Entry(c.key(), title, chTitle, haystack.toString(), body, foldedItems));
        }
        GuideSearchModal.Result result = GuideSearchModal.searchResult(entries, rawQuery, Integer.MAX_VALUE);
        List<String> keys = new ArrayList<>(result.hits().size());
        for (GuideSearchModal.Hit hit : result.hits()) {
            keys.add(hit.key());
        }
        return keys;
    }

    private static void appendSearchFolded(StringBuilder out, @Nullable String raw) {
        String folded = GuideSearch.normalizeQuery(raw);
        if (!folded.isEmpty()) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(folded);
        }
    }

    private List<ClientModel.Node> searchBookEntries(ClientModel m, String rawQuery) {
        if (m == null || rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        List<ClientModel.Chapter> scope = tabChapters();
        java.util.Map<String, ClientModel.Node> byKey = new java.util.LinkedHashMap<>();
        List<SearchCandidate> candidates = new ArrayList<>();
        for (ClientModel.Chapter ch : scope) {
            String chTitle = ch.title.getString();
            for (ClientModel.Node node : entriesOf(ch)) {
                if (byKey.putIfAbsent(node.key, node) != null) {
                    continue;
                }
                boolean unk = ClientProgress.isUnknownActive(node);
                String title = ClientProgress.displayTitle(node).getString();
                if (unk) {
                    candidates.add(new SearchCandidate(node.key, ch.id, chTitle, title, "", "", "", "", true));
                    continue;
                }
                StringBuilder itemNames = new StringBuilder();
                if (!node.icon.isEmpty()) {
                    appendSearchFolded(itemNames, node.icon.getHoverName().getString());
                }
                for (ClientModel.Task task : node.tasks) {
                    if (!task.skipped) {
                        appendSearchFolded(itemNames, task.itemSpec());
                    }
                }
                String sub = node.subtitle == null ? "" : node.subtitle.getString();
                candidates.add(new SearchCandidate(node.key, ch.id, chTitle, title, sub,
                        node.descriptionText, itemNames.toString(), node.searchText(), false));
            }
        }
        List<String> hitKeys = searchBookEntryKeys(candidates, rawQuery);
        List<ClientModel.Node> out = new ArrayList<>(hitKeys.size());
        for (String key : hitKeys) {
            ClientModel.Node n = byKey.get(key);
            if (n != null) {
                out.add(n);
            }
        }
        return out;
    }

    /** A short section label (chapters / entries) in bold bright ink, so the pane heads read as heads. */
    private String boldLabel(String key) {
        return "§l" + Component.translatable(key).getString();
    }

    /** Bold text trimmed to a pixel width measured with the bold code on, so it never spills its row. */
    private String boldFit(String text, int availPx) {
        if (text == null || availPx <= 0) {
            return "§l";
        }
        if (Ui.textWidth(font, "§l" + text) <= availPx) {
            return "§l" + text;
        }
        String t = font.plainSubstrByWidth(text,
                Math.max(0, Ui.textRoom(availPx) - font.width("…")));
        while (!t.isEmpty() && Ui.textWidth(font, "§l" + t + "…") > availPx) {
            t = t.substring(0, t.length() - 1);
        }
        return "§l" + t + "…";
    }

    /** Text cut to a pixel width, with an ellipsis standing in for whatever falls off the end. */
    private String trim(String text, int width) {
        if (text == null || width <= 0) {
            return "";
        }
        int room = Ui.textRoom(width);
        if (font.width(text) <= room) {
            return text;
        }
        String cut = font.plainSubstrByWidth(text, Math.max(0, room - font.width("…")));
        while (!cut.isEmpty() && font.width(cut + "…") > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private static void drawItem(GuiGraphics g, ItemStack stack, int x, int y, int size) {
        if (stack.isEmpty()) {
            return;
        }
        float scale = size / 16f;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private GuideSearchOverlay searchOverlay() {
        if (search == null) {
            search = new GuideSearchOverlay(font, key -> {
                ClientModel m = ClientProgress.model();
                ClientModel.Node n = m == null ? null : m.nodesByKey.get(key);
                if (n != null && NodeQuickCard.hasPageContent(n)) {
                    GuidePageScreen.open(this, key);
                } else {
                    ProgressScreen.openAt(key);
                }
            });
        }
        return search;
    }

    /** Escape on the index itself closes the book straight to the game; one level back is Backspace (or the back button). */
    private void closeToGame() {
        String close = resolvedShell().sounds().close();
        if (close != null) {
            ProgressFeedback.bookOpen(close);
        } else {
            ProgressFeedback.click();
        }
        Minecraft.getInstance().setScreen(null);
    }

    private void close() {
        if (parent != null) {
            if (parent instanceof ProgressScreen || parent instanceof GuidePageScreen
                    || parent instanceof BookSpreadIndexScreen) {
                PendingToasts.suspendOnce();
            }
            ProgressFeedback.click();
            Minecraft.getInstance().setScreen(parent);
        } else {
            ProgressFeedback.click();
            Minecraft.getInstance().setScreen(null);
        }
    }

    /** The size switch beside the book's bottom-right fore-edge, inside the fit bounds so it never clips at the
     *  screen top: minus while fitted, plus at natural size. Drawn in book coordinates under the same centre scale. */
    private void drawSizeToggle(GuiGraphics g, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        if (!BookAppearance.canEnlarge(width, height, resolved.metrics())) {
            return;
        }
        int size = 16;
        int x = lastBookX + mt.bookmarkX() + 2;
        int y = lastBookY + lastBookH - size - 6;
        boolean over = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        Ui.surface(g, x, y, size, size, Ui.R2, over ? Ui.OVERLAY_1 : Ui.FLOATING);
        if (over) {
            hoverTip = List.of(Component.translatable("screen.kuronami_guide.book_resize"));
        }
        Tiles.icon(g, BookAppearance.compact(bookId) ? "plus" : "minus", x + (size - 10) / 2f,
                y + (size - 10) / 2f, 10, over ? Ui.BRIGHT : Ui.MUTED);
        clicks.add(new Click(x, y, size, size, () -> {
            BookAppearance.toggleCompact(bookId);
            ProgressFeedback.click();
        }));
    }

    // ------------------------------------------------------------------ book tree

    private static boolean hasChapterSubtitle(@Nullable ClientModel.Chapter chapter) {
        return chapter != null && chapter.subtitle != null && !chapter.subtitle.getString().isBlank();
    }

    private int treeHeaderHeight() {
        return hasChapterSubtitle(selectedChapter()) ? TREE_HEADER_SUBTITLE_H : TREE_HEADER_H;
    }

    private int treeBottomBarHeight() {
        return (softNextShown() || !treeNodes().isEmpty()) ? TREE_SOFT_NEXT_H : 0;
    }

    /** Whether the wide-screen pinned chapter drawer is currently occupying the left side of the board canvas. */
    private boolean isDrawerPinnedActive() {
        return lastNavHeader != null
                && lastNavHeader.mode() == BookNavLayout.Mode.DRAWER_SWITCHER
                && chapterDrawerPinned
                && BookNavLayout.canPinDrawer(lastBookW, tabChapters().size());
    }

    /** Whether the non-pinned chapter drawer overlay is open and capturing board clicks/hovers. */
    private boolean isDrawerOverlayActive() {
        return lastNavHeader != null
                && lastNavHeader.mode() == BookNavLayout.Mode.DRAWER_SWITCHER
                && chapterDrawerOpen
                && !isDrawerPinnedActive();
    }

    /** Full un-shifted board canvas rectangle (used as the anchor for the chapter drawer). */
    @Nullable
    private GuidePageLayout.Rect fullBoardArea(int bottomBarH) {
        if (lastLeft == null || lastRight == null) {
            return null;
        }
        return BookTreeLayout.spreadCanvas(lastLeft, lastRight, treeHeaderHeight(), bottomBarH);
    }

    /** The map canvas over the spread (shifted right when the wide-screen drawer is pinned), or null before first render. */
    private GuidePageLayout.Rect treeCanvas() {
        GuidePageLayout.Rect full = fullBoardArea(treeBottomBarHeight());
        if (full == null) {
            return null;
        }
        if (isDrawerPinnedActive()) {
            BookNavLayout.DrawerPlan dp = BookNavLayout.layoutDrawer(
                    navChapterItems(tabChapters()), full.x(), full.y(), full.w(), full.h(), lastBookW);
            int shift = dp.w() + 4;
            if (full.w() - shift >= 80) {
                return new GuidePageLayout.Rect(full.x() + shift, full.y(), full.w() - shift, full.h());
            }
        }
        return full;
    }

    private List<ClientModel.Node> treeNodes() {
        return entriesOf(selectedChapter());
    }

    private static List<BookTreeLayout.NodeBox> treeBoxes(List<ClientModel.Node> nodes) {
        List<BookTreeLayout.NodeBox> boxes = new ArrayList<>(nodes.size());
        for (ClientModel.Node n : nodes) {
            boxes.add(new BookTreeLayout.NodeBox(n.key, n.x, n.y, n.size, n.shape));
        }
        return boxes;
    }

    /**
     * The camera the map draws with: fitted to the chapter on its first frame, on a chapter switch and on a resize
     * (the fit key carries the canvas size), else the one the player panned and zoomed.
     */
    private BookTreeLayout.Camera treeCamera(GuidePageLayout.Rect canvas) {
        String key = selectedChapterId + "@" + canvas.w() + "x" + canvas.h();
        if (treeCamera == null || !key.equals(treeFitKey)) {
            treeCamera = BookTreeLayout.fit(treeBoxes(treeNodes()), canvas.w(), canvas.h(), TREE_FIT_PADDING);
            treeFitZoom = treeCamera.zoom();
            treeFitKey = key;
            treeMoved = false;
        }
        return treeCamera;
    }

    private void drawBookTree(GuiGraphics g, ClientModel m, int mouseX, int mouseY) {
        GuidePageLayout.Rect canvas = treeCanvas();
        if (canvas == null) {
            return;
        }
        boolean overlayActive = isDrawerOverlayActive();
        int effMouseX = overlayActive ? Integer.MIN_VALUE : mouseX;
        int effMouseY = overlayActive ? Integer.MIN_VALUE : mouseY;
        drawTreeHeader(g, m, mouseX, mouseY);
        List<ClientModel.Node> nodes = treeNodes();
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);

        // Pillar 6A: simple <= 3-col chapters upgrade to equal-width 48px horizontal step cards
        String cardMode = meta == null ? "auto" : meta.effectiveTreeCardMode(selectedChapter());
        List<BookFlowCardLayout.FlowNode> flowInput = new ArrayList<>(nodes.size());
        for (ClientModel.Node n : nodes) {
            flowInput.add(new BookFlowCardLayout.FlowNode(n.key, n.x, n.y, n.requireKeys));
        }
        BookFlowCardLayout.FlowPlan flowPlan = BookFlowCardLayout.layout(
                flowInput, canvas.x(), canvas.y(), canvas.w(), canvas.h(), cardMode);
        lastFlowPlan = flowPlan;
        if (flowPlan.active()) {
            String hovered = null;
            if (!overlayActive && canvas.contains(effMouseX, effMouseY)) {
                for (BookFlowCardLayout.PlacedCard pc : flowPlan.cards()) {
                    if (pc.rect().contains(effMouseX, effMouseY)) {
                        hovered = pc.key();
                        break;
                    }
                }
            }
            int[] sc = BookTreeLayout.toScreenScissor(canvas, uiWidth, uiHeight, spreadScale);
            sc = GuideUiScale.toMcScissor(sc[0], sc[1], sc[2], sc[3], uiScaleRatio);
            g.flush();
            g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
            drawCanvasGround(g, canvas, new BookTreeLayout.Camera(0, 0, 1.0), light);
            drawFlowCardEdges(g, m, nodes, flowPlan, hovered, light);
            drawFlowCards(g, m, nodes, flowPlan, hovered, light);
            g.flush();
            g.disableScissor();
            RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            if (lastNavHeader != null && lastNavHeader.mode() == BookNavLayout.Mode.RIBBON) {
                drawTreeRibbons(g, mouseX, mouseY, light);
            }
            drawTreeSoftNext(g, m, canvas, hovered, effMouseX, effMouseY);
            drawChapterDrawerIfVisible(g, fullBoardArea(treeBottomBarHeight()), light, mouseX, mouseY);
            return;
        }

        List<BookTreeLayout.NodeBox> boxes = treeBoxes(nodes);
        BookTreeLayout.Camera cam = treeCamera(canvas);
        String hovered = (treeDragging || overlayActive) ? null
                : BookTreeLayout.hitTest(boxes, cam, canvas.x(), canvas.y(), canvas.w(), canvas.h(), mouseX, mouseY);
        int[] sc = BookTreeLayout.toScreenScissor(canvas, uiWidth, uiHeight, spreadScale);
        sc = GuideUiScale.toMcScissor(sc[0], sc[1], sc[2], sc[3], uiScaleRatio);
        g.flush();
        g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
        drawCanvasGround(g, canvas, cam, light);
        drawTreeEdges(g, m, nodes, cam, canvas, hovered);
        drawTreeNodes(g, m, nodes, cam, canvas, hovered);
        g.flush();
        // clear 3D block-icon depth before drawing floating labels inside the scissor
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        GuidePageLayout.Rect currentPill = drawCurrentNodePill(g, m, nodes, cam, canvas, light, effMouseX, effMouseY);
        drawSecondaryLabels(g, m, nodes, cam, canvas, currentPill, light, effMouseX, effMouseY);
        g.flush();
        g.disableScissor();
        // a 3D block icon writes depth as deep as its tile: drop it so the header and the tooltip stay above the map
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (lastNavHeader != null && lastNavHeader.mode() == BookNavLayout.Mode.RIBBON) {
            drawTreeRibbons(g, mouseX, mouseY, light);
        }
        drawTreeReset(g, canvas, effMouseX, effMouseY);
        drawTreeSoftNext(g, m, canvas, hovered, effMouseX, effMouseY);
        drawChapterDrawerIfVisible(g, fullBoardArea(treeBottomBarHeight()), light, mouseX, mouseY);
    }

    private void drawFlowCardEdges(GuiGraphics g, ClientModel m, List<ClientModel.Node> nodes,
                                   BookFlowCardLayout.FlowPlan plan, @Nullable String hovered, boolean light) {
        if (plan.edges().isEmpty()) {
            return;
        }
        java.util.Set<String> chainKeys = hovered == null ? java.util.Set.of() : treeAncestorChain(m, nodes, hovered);
        int ink = light ? 0xD07A634A : 0xD0806B56;
        for (int pass = 0; pass < 2; pass++) {
            for (BookFlowCardLayout.FlowEdge e : plan.edges()) {
                boolean lit = hovered != null && (e.fromKey().equals(hovered)
                        || (chainKeys.contains(e.fromKey()) && chainKeys.contains(e.toKey())));
                if (lit != (pass == 1)) {
                    continue;
                }
                List<BookTreeLayout.Pt> pts = List.of(
                        new BookTreeLayout.Pt(e.x1(), e.y1()),
                        new BookTreeLayout.Pt(e.x2(), e.y2()));
                float arrowSize = lit ? 8.0f : 7.0f;
                List<BookTreeLayout.Pt> shaft = BookTreeLayout.shortenTail(pts, arrowSize * (39.0 / 64.0));
                float angle = (float) Math.atan2(e.y2() - e.y1(), e.x2() - e.x1());
                int color = lit ? Ui.ACCENT : ink;
                if (lit) {
                    drawTreePolyline(g, shaft, 4.0f, Tiles.withAlpha(Ui.ACCENT, 0.24f), 0, 0);
                } else {
                    drawTreePolyline(g, shaft, 2.6f, 0x34000000, 0.6f, 0.6f);
                }
                drawTreePolyline(g, shaft, lit ? 2.0f : 1.6f, color, 0, 0);
                Tiles.arrow(g, e.x2(), e.y2(), angle, arrowSize, color);
            }
        }
    }

    private void drawFlowCards(GuiGraphics g, ClientModel m, List<ClientModel.Node> nodes,
                               BookFlowCardLayout.FlowPlan plan, @Nullable String hovered, boolean light) {
        boolean soft = softProgressActive();
        SoftGuideState guide = soft ? softGuide() : null;
        boolean reading = !chapterProgressShown() || soft;
        java.util.Map<String, ClientModel.Node> byKey = new java.util.HashMap<>(nodes.size() * 2);
        for (ClientModel.Node n : nodes) {
            byKey.put(n.key, n);
        }
        for (BookFlowCardLayout.PlacedCard pc : plan.cards()) {
            ClientModel.Node n = byKey.get(pc.key());
            if (n == null) {
                continue;
            }
            GuidePageLayout.Rect r = pc.rect();
            boolean over = n.key.equals(hovered);
            boolean unk = ClientProgress.isUnknownActive(n);
            boolean locked = !soft && ProgressScreen.refusesDetails(n);
            int softMark = 0;
            if (soft) {
                boolean hasProg = BookIndexLogic.hasProgressCondition(n.hasReachedWhen, n.requireKeys,
                        k -> {
                            ClientModel.Node rn = m.nodesByKey.get(k);
                            return rn != null && rn.hasReachedWhen;
                        });
                softMark = BookIndexLogic.softNodeMark(n.key.equals(guide.currentKey()),
                        ClientProgress.isGuideReached(n.key), hasProg);
            }
            boolean isCurrent = softMark == 2;
            boolean isReached = softMark == 1;
            int bg = isCurrent
                    ? (light ? (over ? 0xFFFBF3E2 : 0xF5F6EBDA) : (over ? 0xFF332B23 : 0xF028221B))
                    : (over ? (light ? 0xFFF8EFE0 : 0xFF2D2721)
                    : (light ? 0xE8F3E8D4 : 0xE2211D18));
            int border = isCurrent
                    ? Tiles.withAlpha(Ui.ACCENT, over ? 0.96f : 0.82f)
                    : (isReached ? Tiles.withAlpha(Tiles.softReachedInk(light), over ? 0.85f : 0.62f)
                    : (over ? Tiles.withAlpha(Ui.ACCENT, 0.72f) : Tiles.withAlpha(Ui.HAIRLINE, 0.78f)));
            if (isCurrent) {
                // Calm outer halo on the active recommended step card (zero left color bar)
                Ui.outline(g, r.x() - 1, r.y() - 1, r.w() + 2, r.h() + 2, Ui.R3,
                        Tiles.withAlpha(Ui.ACCENT, 0.24f));
            }
            Ui.surface(g, r.x(), r.y(), r.w(), r.h(), Ui.R2, bg);
            Ui.outline(g, r.x(), r.y(), r.w(), r.h(), Ui.R2, border);

            // Left 18px icon in quiet 24px pedestal
            int pedSz = 24;
            int px = r.x() + 6;
            int py = r.y() + (r.h() - pedSz) / 2;
            Ui.surface(g, px, py, pedSz, pedSz, Ui.R2, light ? 0x165A4632 : 0x1AFFFFFF);
            Ui.outline(g, px, py, pedSz, pedSz, Ui.R2, Tiles.withAlpha(Ui.HAIRLINE, 0.45f));
            int iconX = px + (pedSz - 18) / 2;
            int iconY = py + (pedSz - 18) / 2;
            if (unk) {
                Tiles.icon(g, "book", iconX + 3, iconY + 3, 12, Ui.DIM);
            } else if (n.iconTexture != null) {
                Tiles.textureIcon(g, n.iconTexture, iconX, iconY, 18);
            } else if (!n.icon.isEmpty()) {
                drawItem(g, n.icon, iconX, iconY, 18);
            } else {
                Tiles.icon(g, "book", iconX + 3, iconY + 3, 12, Ui.MUTED);
            }

            // Bold title + 1-line summary (live item_name resolved, masked when unknown)
            int tx = px + pedSz + 6;
            int markReserve = (isReached || isCurrent) ? 12 : 4;
            int titleW = Math.max(18, r.right() - tx - markReserve);
            int sumW = Math.max(18, r.right() - tx - 6);
            String titleStr = ClientProgress.displayTitle(n).getString();
            String drawnTitle = Ui.trimStyled(font, titleStr, titleW, true, 1f);
            String summary = OverviewGalleryLayout.oneLineSummary(
                    n.subtitle == null ? null : n.subtitle.getString(),
                    GuideSearch.plain(n.descriptionText, PageTargets::resolveLiveItemName), unk);
            int titleInk = locked ? Ui.DIM : (unk ? Ui.MUTED : (over || isCurrent ? Ui.BRIGHT : Ui.TEXT));
            if (!summary.isEmpty()) {
                Ui.text(g, font, "§l" + drawnTitle, tx, r.y() + 10, titleInk);
                Ui.text(g, font, trim(summary, sumW), tx, r.y() + 25, Ui.MUTED);
            } else {
                Ui.text(g, font, "§l" + drawnTitle, tx, r.y() + (r.h() - 9) / 2, titleInk);
            }
            if (isReached) {
                Ui.text(g, font, "✓", r.right() - 10, r.y() + 5, Tiles.softReachedInk(light));
            } else if (isCurrent) {
                softChevron(g, r.right() - 9, r.y() + 6, Ui.ACCENT);
            }
            if (over) {
                hoverTip = treeTip(n, reading);
            }
            final ClientModel.Node target = n;
            clicks.add(new Click(r.x(), r.y(), r.w(), r.h(), () -> {
                if (softProgressActive() || !ProgressScreen.refusesDetails(target)) {
                    ClientModel.Chapter ch = selectedChapter();
                    if (ch != null) {
                        ProgressScreen.rememberChapter(BookIndexLogic.effectiveBookId(ch), ch.id);
                    }
                    ProgressFeedback.click();
                    GuidePageScreen.open(this, target.key);
                } else {
                    ProgressFeedback.locked();
                }
            }));
        }
    }

    /** Full-board 2D specimen card grid for chapters with {@code overview: "gallery"}. */
    private void drawBoardGallery(GuiGraphics g, ClientModel m, int mouseX, int mouseY) {
        if (lastLeft == null || lastRight == null) {
            return;
        }
        boolean overlayActive = isDrawerOverlayActive();
        drawTreeHeader(g, m, mouseX, mouseY);
        GuidePageLayout.Rect fullArea = fullBoardArea(0);
        if (fullArea == null) {
            return;
        }
        GuidePageLayout.Rect area = fullArea;
        if (isDrawerPinnedActive()) {
            BookNavLayout.DrawerPlan dp = BookNavLayout.layoutDrawer(
                    navChapterItems(tabChapters()), fullArea.x(), fullArea.y(), fullArea.w(), fullArea.h(), lastBookW);
            int shift = dp.w() + 4;
            if (fullArea.w() - shift >= 80) {
                area = new GuidePageLayout.Rect(fullArea.x() + shift, fullArea.y(), fullArea.w() - shift, fullArea.h());
            }
        }
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        ClientModel.Chapter chapter = selectedChapter();
        OverviewConfig.GallerySpec spec = meta == null ? OverviewConfig.GallerySpec.DEFAULT : meta.effectiveGallery(chapter);
        List<ClientModel.Node> nodes = entriesOf(chapter);
        List<String> keys = new ArrayList<>(nodes.size());
        for (ClientModel.Node n : nodes) {
            keys.add(n.key);
        }
        int pad = 3;
        int scrollbarReserve = 6;
        OverviewAdaptiveLayout.CardMode cardMode = OverviewCardRenderer.resolveChapterMode(
                chapter == null ? null : chapter.id, nodes, spec);
        OverviewAdaptiveLayout.AdaptivePlan adaptivePlan = OverviewAdaptiveLayout.layout(
                area.x() + pad, area.y() + pad, Math.max(40, area.w() - pad * 2 - scrollbarReserve),
                Math.max(40, area.h() - pad * 2), spec, keys, cardMode);
        OverviewGalleryLayout.GridPlan plan = adaptivePlan.grid();
        galleryMaxScroll = plan.maxScroll();
        galleryScrollTarget = Math.max(0f, Math.min(galleryScrollTarget, galleryMaxScroll));
        galleryScroll += (galleryScrollTarget - galleryScroll) * 0.35f;
        galleryScroll = Math.max(0f, Math.min(galleryScroll, galleryMaxScroll));
        int off = Math.round(galleryScroll);

        int[] sc = BookTreeLayout.toScreenScissor(area, uiWidth, uiHeight, spreadScale);
        sc = GuideUiScale.toMcScissor(sc[0], sc[1], sc[2], sc[3], uiScaleRatio);
        g.flush();
        g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
        boolean soft = softProgressActive();
        String currentKey = soft ? softGuide().currentKey() : null;
        for (OverviewGalleryLayout.CardSlot slot : plan.cards()) {
            int cy = slot.y() - off;
            if (cy + slot.h() <= area.y() || cy >= area.bottom()) {
                continue;
            }
            ClientModel.Node node = nodes.get(slot.index());
            boolean inArea = !overlayActive && mouseY >= area.y() && mouseY < area.bottom();
            boolean over = inArea && mouseX >= slot.x() && mouseX < slot.x() + slot.w()
                    && mouseY >= cy && mouseY < cy + slot.h();
            boolean isCurrent = soft && node.key.equals(currentKey);
            boolean isReached = soft && ClientProgress.isGuideReached(node.key);
            OverviewCardRenderer.drawAdaptiveGalleryCard(g, font, node, slot.x(), cy, slot.w(), slot.h(),
                    spec, adaptivePlan, light, soft, isCurrent, isReached, over);
            if (over) {
                boolean unk = ClientProgress.isUnknownActive(node);
                String sub = OverviewGalleryLayout.oneLineSummary(
                        node.subtitle == null ? null : node.subtitle.getString(),
                        GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName), unk);
                Component t = ClientProgress.displayTitle(node).copy().withStyle(ChatFormatting.BOLD);
                hoverTip = sub.isEmpty() ? List.of(t)
                        : List.of(t, Component.literal(sub).withStyle(ChatFormatting.GRAY));
            }
            int visTop = Math.max(cy, area.y());
            int visBot = Math.min(cy + slot.h(), area.bottom());
            if (!overlayActive && visBot > visTop) {
                clicks.add(new Click(slot.x(), visTop, slot.w(), visBot - visTop, () -> {
                    if (!soft && ProgressScreen.refusesDetails(node)) {
                        ProgressFeedback.locked();
                    } else {
                        OverviewConfig.rememberScroll(bookId, selectedChapterId, galleryScrollTarget);
                        ClientModel.Chapter owner = m.chapterOf.get(node.key);
                        if (owner != null) {
                            ProgressScreen.rememberChapter(effectiveBookId(owner), owner.id);
                        }
                        ProgressFeedback.click();
                        GuidePageScreen.open(this, node.key);
                    }
                }));
            }
        }
        g.flush();
        g.disableScissor();
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        if (galleryMaxScroll > 0) {
            int barX = area.right() - 4;
            int trackH = Math.max(12, area.h() - 6);
            int thumbH = Math.max(16, Math.round(trackH * (trackH / (float) Math.max(1, plan.contentH()))));
            int thumbY = area.y() + 3 + Math.round((trackH - thumbH) * (galleryScroll / galleryMaxScroll));
            g.fill(barX, area.y() + 3, barX + 2, area.bottom() - 3, Tiles.withAlpha(Ui.HAIRLINE, 0.55f));
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, Tiles.withAlpha(Ui.ACCENT, 0.8f));
        }
        if (lastNavHeader != null && lastNavHeader.mode() == BookNavLayout.Mode.RIBBON) {
            drawTreeRibbons(g, mouseX, mouseY, light);
        }
        drawChapterDrawerIfVisible(g, fullArea, light, mouseX, mouseY);
    }

    /**
     * The drawing-board ground inside the canvas: a faint blueprint dot grid that drifts with the map's pan and
     * zoom, a soft vignette on the four edges, and a quiet 1px inset frame. It replaces the spine's shadow now that
     * the spread is one board.
     */
    private void drawCanvasGround(GuiGraphics g, GuidePageLayout.Rect canvas, BookTreeLayout.Camera cam,
                                  boolean light) {
        // Pillar 6A: two-tier blueprint grid (minor 4% every 24px, major 8% every 48px) + subtle corner reticles
        int minor = light ? 0x0A5A4632 : 0x0AFFFFFF;
        int major = light ? 0x155A4632 : 0x14FFFFFF;
        int minorStep = 24;
        int majorStep = 48;
        double minorOx = mod(canvas.w() / 2.0 - cam.panX() * cam.zoom(), minorStep);
        double minorOy = mod(canvas.h() / 2.0 - cam.panY() * cam.zoom(), minorStep);
        for (double x = minorOx; x < canvas.w(); x += minorStep) {
            int px = canvas.x() + (int) Math.round(x);
            g.fill(px, canvas.y(), px + 1, canvas.bottom(), minor);
        }
        for (double y = minorOy; y < canvas.h(); y += minorStep) {
            int py = canvas.y() + (int) Math.round(y);
            g.fill(canvas.x(), py, canvas.right(), py + 1, minor);
        }
        double majorOx = mod(canvas.w() / 2.0 - cam.panX() * cam.zoom(), majorStep);
        double majorOy = mod(canvas.h() / 2.0 - cam.panY() * cam.zoom(), majorStep);
        for (double x = majorOx; x < canvas.w(); x += majorStep) {
            int px = canvas.x() + (int) Math.round(x);
            g.fill(px, canvas.y(), px + 1, canvas.bottom(), major);
        }
        for (double y = majorOy; y < canvas.h(); y += majorStep) {
            int py = canvas.y() + (int) Math.round(y);
            g.fill(canvas.x(), py, canvas.right(), py + 1, major);
        }
        // Four-corner subtle drafting reticles inside the canvas
        int reticle = light ? 0x305A4632 : 0x28FFFFFF;
        int arm = 6;
        int ix0 = canvas.x() + 4;
        int iy0 = canvas.y() + 4;
        int ix1 = canvas.right() - 4;
        int iy1 = canvas.bottom() - 4;
        if (ix1 - ix0 > arm * 3 && iy1 - iy0 > arm * 3) {
            g.fill(ix0, iy0, ix0 + arm, iy0 + 1, reticle);
            g.fill(ix0, iy0, ix0 + 1, iy0 + arm, reticle);
            g.fill(ix1 - arm, iy0, ix1, iy0 + 1, reticle);
            g.fill(ix1 - 1, iy0, ix1, iy0 + arm, reticle);
            g.fill(ix0, iy1 - 1, ix0 + arm, iy1, reticle);
            g.fill(ix0, iy1 - arm, ix0 + 1, iy1, reticle);
            g.fill(ix1 - arm, iy1 - 1, ix1, iy1, reticle);
            g.fill(ix1 - 1, iy1 - arm, ix1, iy1, reticle);
        }
        int outer = light ? 0x1C4A3820 : 0x38000000;
        int inner = light ? 0x004A3820 : 0x00000000;
        for (int i = 0; i < 10; i++) {
            int c = Tiles.mix(outer, inner, (i + 1) / 10f);
            g.fill(canvas.x(), canvas.y() + i, canvas.right(), canvas.y() + i + 1, c);
            g.fill(canvas.x(), canvas.bottom() - i - 1, canvas.right(), canvas.bottom() - i, c);
            g.fill(canvas.x() + i, canvas.y(), canvas.x() + i + 1, canvas.bottom(), c);
            g.fill(canvas.right() - i - 1, canvas.y(), canvas.right() - i, canvas.bottom(), c);
        }
        int line = light ? 0x2E8C7458 : Ui.HAIRLINE;
        g.fill(canvas.x() + 1, canvas.y() + 1, canvas.right() - 1, canvas.y() + 2, line);
        g.fill(canvas.x() + 1, canvas.bottom() - 2, canvas.right() - 1, canvas.bottom() - 1, line);
        g.fill(canvas.x() + 1, canvas.y() + 1, canvas.x() + 2, canvas.bottom() - 1, line);
        g.fill(canvas.right() - 2, canvas.y() + 1, canvas.right() - 1, canvas.bottom() - 1, line);
    }

    private static double mod(double value, double m) {
        return ((value % m) + m) % m;
    }

    /**
     * The header over both pages, now chapter-title only: the way back, the library (with several books), the
     * chapter's icon and its title across the whole inner width. The chapter tabs and the search/settings buttons
     * live on the book's outer edge ribbons instead.
     */
    static boolean canReturnToSpreadIndex(boolean supportsBookTree, boolean boardMode,
                                          int chapterCount, boolean hasLanding) {
        return supportsBookTree && boardMode && (chapterCount >= 2 || hasLanding);
    }

    private boolean hasLandingText() {
        return meta != null && meta.landingText() != null && !meta.landingText().isBlank();
    }

    private boolean canReturnToSpreadIndex() {
        return canReturnToSpreadIndex(supportsBookTree, isBoardMode(), bookChapters.size(), hasLandingText());
    }

    private List<BookNavLayout.ChapterItem> navChapterItems(List<ClientModel.Chapter> tabs) {
        boolean soft = softProgressActive();
        boolean progress = chapterProgressShown() && !soft;
        SoftGuideState guide = soft ? softGuide() : null;
        List<BookNavLayout.ChapterItem> out = new ArrayList<>(tabs.size());
        for (ClientModel.Chapter ch : tabs) {
            String sec = ch.section == null ? null : ch.section.getString().trim();
            if (sec != null && sec.isEmpty()) {
                sec = null;
            }
            boolean locked = progress && ClientProgress.chapterLocked(ch.id);
            int softState = 0;
            String progLabel = null;
            if (soft && guide != null) {
                SoftChapterState st = guide.chapterState(ch.id);
                softState = st == SoftChapterState.CURRENT ? 2 : st == SoftChapterState.REACHED ? 1 : 0;
            } else if (progress) {
                List<ClientModel.Node> nodes = entriesOf(ch);
                int done = 0;
                for (ClientModel.Node n : nodes) {
                    if (ClientProgress.state(n.key) == State.DONE) {
                        done++;
                    }
                }
                if (!nodes.isEmpty()) {
                    progLabel = done == nodes.size() ? "✓" : done + "/" + nodes.size();
                }
            }
            out.add(new BookNavLayout.ChapterItem(ch.id, ch.title.getString(), sec, ch.groupDivider,
                    locked, softState, progLabel));
        }
        return out;
    }

    private BookNavLayout.HeaderPlan computeBoardNavHeader(ClientModel m, BookAppearance.Metrics mt) {
        BookShell shell = resolvedShell();
        BookShell.FrameSpec frame = shell.frame();
        List<ClientModel.Chapter> tabs = tabChapters();
        int selectedIndex = 0;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id.equals(selectedChapterId)) {
                selectedIndex = i;
                break;
            }
        }
        boolean showBack = chromeOn(frame.chrome().backButton());
        boolean showLibrary = chromeOn(frame.chrome().libraryButton())
                && m != null && BookIndexLogic.visibleBooks(m).size() >= 2;
        boolean showSettings = chromeOn(frame.chrome().settingsButton());
        String indexLabel = Component.translatable("screen.kuronami_guide.book_index").getString();
        return BookNavLayout.layoutHeader(
                shell.chapterNav(),
                navChapterItems(tabs),
                selectedIndex,
                lastBookX, lastBookY, lastBookW,
                lastLeft.x(), lastRight.right(), lastLeft.y() + 1,
                BookAppearance.sliceable(resolved.metrics()),
                showBack, showLibrary, supportsBookTree, true, showSettings,
                indexLabel,
                s -> Ui.textWidth(font, s));
    }

    /** Outer-top paper tabs protruding above the top leather edge ({@code bookY - 14 .. bookY + 2}). */
    private void drawOuterTopTabs(GuiGraphics g, BookNavLayout.HeaderPlan plan, boolean light,
                                  int mouseX, int mouseY) {
        if (plan == null || plan.topTabs().isEmpty()) {
            return;
        }
        lastTabTop = Math.min(lastTabTop, lastBookY - BookNavLayout.TOP_TAB_PROTRUDE);
        List<ClientModel.Chapter> tabs = tabChapters();
        // draw inactive tabs first so the selected tab sits cleanly in front
        for (int pass = 0; pass < 2; pass++) {
            boolean wantSelected = pass == 1;
            for (BookNavLayout.TopTab tab : plan.topTabs()) {
                if (tab.selected() != wantSelected || tab.index() < 0 || tab.index() >= tabs.size()) {
                    continue;
                }
                ClientModel.Chapter chapter = tabs.get(tab.index());
                int x = tab.x();
                int y = tab.selected() ? tab.y() : tab.y() + 2;
                int w = tab.w();
                int h = tab.selected() ? tab.h() : Math.max(10, tab.h() - 2);
                boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < lastBookY;
                int fill;
                int rim;
                if (light) {
                    fill = tab.selected() ? 0xFFF6EDD9 : (over ? 0xFFEADCC2 : 0xFFDFCFAF);
                    rim = tab.selected() ? Ui.ACCENT : 0xFF8C7458;
                } else {
                    fill = tab.selected() ? 0xFF423428 : (over ? 0xFF392E25 : 0xFF2D251F);
                    rim = tab.selected() ? Ui.ACCENT : 0xFF6B5743;
                }
                if (tab.locked()) {
                    int sink = light ? 0xFF8A7B63 : 0xFF161310;
                    fill = Tiles.mix(fill, sink, 0.45f);
                    rim = Tiles.mix(rim, sink, 0.35f);
                }
                // tab body with subtle notched top corners
                g.fill(x + 1, y, x + w - 1, y + h, fill);
                g.fill(x, y + 1, x + w, y + h, fill);
                // 1px rim on top & sides; selected tab carries a 2px theme accent bar along its top edge
                g.fill(x + 1, y, x + w - 1, y + (tab.selected() ? 2 : 1), rim);
                g.fill(x, y + 1, x + 1, y + h, rim);
                g.fill(x + w - 1, y + 1, x + w, y + h, rim);

                int ix = x + 5;
                int iy = y + Math.max(2, (h - 2 - 10) / 2);
                if (chapter.iconTexture != null) {
                    Tiles.textureIcon(g, chapter.iconTexture, ix, iy, 10);
                } else if (!chapter.icon.isEmpty()) {
                    drawItem(g, chapter.icon, ix, iy, 10);
                } else {
                    Tiles.icon(g, "book", ix, iy, 10, tab.selected() || over ? Ui.BRIGHT : Ui.MUTED);
                }
                int tx = ix + 13;
                int textRoom = Math.max(8, x + w - tx - 5);
                String raw = chapter.title.getString();
                String shown = tab.selected() && !tab.locked()
                        ? boldFit(raw, textRoom) : trim(raw, textRoom);
                int ink = tab.locked() ? Ui.DIM : (tab.selected() || over ? Ui.BRIGHT : Ui.TEXT);
                Ui.text(g, font, shown, tx, iy + 1, ink);
                if (over) {
                    if (hasChapterSubtitle(chapter)) {
                        hoverTip = List.of(
                                chapter.title.copy().withStyle(ChatFormatting.BOLD),
                                chapter.subtitle.copy().withStyle(ChatFormatting.GRAY));
                    } else {
                        hoverTip = List.of(chapter.title.copy().withStyle(ChatFormatting.BOLD));
                    }
                }
                clicks.add(new Click(x, y, w, Math.max(10, lastBookY - y), () -> {
                    if (tab.locked()) {
                        ProgressFeedback.locked();
                    } else {
                        switchChapter(chapter);
                    }
                }));
            }
        }
    }

    /** Crisp 3-bar list glyph drawn pixel-by-pixel (no Unicode emoji). */
    private static void drawListGlyph(GuiGraphics g, int x, int y, int color) {
        g.fill(x, y, x + 8, y + 1, color);
        g.fill(x, y + 3, x + 8, y + 4, color);
        g.fill(x, y + 6, x + 8, y + 7, color);
    }

    /** Crisp 5x3 caret glyph drawn pixel-by-pixel (downward when closed, upward when open). */
    private static void drawCaret(GuiGraphics g, int x, int y, boolean up, int color) {
        if (up) {
            g.fill(x + 2, y, x + 3, y + 1, color);
            g.fill(x + 1, y + 1, x + 4, y + 2, color);
            g.fill(x, y + 2, x + 5, y + 3, color);
        } else {
            g.fill(x, y, x + 5, y + 1, color);
            g.fill(x + 1, y + 1, x + 4, y + 2, color);
            g.fill(x + 2, y + 2, x + 3, y + 3, color);
        }
    }

    private void toggleChapterDrawer() {
        if (isDrawerPinnedActive()) {
            chapterDrawerPinned = false;
            chapterDrawerOpen = false;
            treeFitKey = "";
        } else {
            chapterDrawerOpen = !chapterDrawerOpen;
        }
        ProgressFeedback.click();
    }

    private void drawTreeHeader(GuiGraphics g, ClientModel m, int mouseX, int mouseY) {
        if (lastNavHeader != null && lastNavHeader.mode() != BookNavLayout.Mode.RIBBON) {
            drawAdaptiveBoardHeader(g, m, lastNavHeader, mouseX, mouseY);
            return;
        }
        drawLegacyRibbonTreeHeader(g, m, mouseX, mouseY);
    }

    /** Single-row v4.0.0 board header for {@link BookNavLayout.Mode#TOP_TABS} and {@link BookNavLayout.Mode#DRAWER_SWITCHER}. */
    private void drawAdaptiveBoardHeader(GuiGraphics g, ClientModel m, BookNavLayout.HeaderPlan plan,
                                         int mouseX, int mouseY) {
        GuidePageLayout.Rect left = lastLeft;
        GuidePageLayout.Rect right = lastRight;
        List<ClientModel.Chapter> tabs = tabChapters();
        int selectedIndex = 0;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id.equals(selectedChapterId)) {
                selectedIndex = i;
                break;
            }
        }
        if (plan.back() != null) {
            boolean returnToIndex = canReturnToSpreadIndex();
            String backTipKey = returnToIndex
                    ? (hasLandingText() ? "screen.kuronami_guide.book_view_cover_index"
                    : "screen.kuronami_guide.book_index")
                    : "screen.kuronami_guide.page.back_tip";
            Runnable backAction = returnToIndex
                    ? () -> {
                        ProgressFeedback.click();
                        setBookTreeView(false);
                    }
                    : this::close;
            iconButton(g, "back", Ui.MUTED, plan.back().x(), plan.back().y(), plan.back().w(), 9,
                    List.of(Component.translatable(backTipKey)), mouseX, mouseY, backAction);
        }
        if (plan.library() != null) {
            iconButton(g, "library", Ui.MUTED, plan.library().x(), plan.library().y(), plan.library().w(), 11,
                    List.of(Component.translatable("screen.kuronami_guide.book_library")), mouseX, mouseY,
                    () -> Minecraft.getInstance().setScreen(new BookLibraryScreen(this)));
        }

        ClientModel.Chapter chapter = selectedChapter();
        int subtitleStartX = plan.titleArea().x();
        if (plan.switcher() != null && chapter != null) {
            GuidePageLayout.Rect sw = plan.switcher();
            boolean drawerActive = chapterDrawerOpen || isDrawerPinnedActive();
            boolean over = mouseX >= sw.x() && mouseX < sw.right() && mouseY >= sw.y() && mouseY < sw.bottom();
            Ui.surface(g, sw.x(), sw.y(), sw.w(), sw.h(), Ui.R2, (drawerActive || over) ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
            Ui.outline(g, sw.x(), sw.y(), sw.w(), sw.h(), Ui.R2,
                    drawerActive ? Ui.ACCENT : (over ? Tiles.withAlpha(Ui.ACCENT, 0.7f) : Ui.HAIRLINE));
            drawListGlyph(g, sw.x() + 5, sw.y() + 6, (drawerActive || over) ? Ui.BRIGHT : Ui.MUTED);
            String counter = " (" + (selectedIndex + 1) + "/" + tabs.size() + ")";
            int counterW = Ui.textWidth(font, counter);
            int caretReserve = 11;
            int textX = sw.x() + 17;
            int avail = Math.max(12, sw.right() - caretReserve - textX);
            String rawTitle = chapter.title.getString();
            boolean showCounter = avail >= counterW + 24;
            int titleRoom = showCounter ? (avail - counterW) : avail;
            String shownTitle = boldFit(rawTitle, titleRoom);
            Ui.text(g, font, shownTitle, textX, sw.y() + 5, Ui.BRIGHT);
            if (showCounter) {
                int cw = Ui.textWidth(font, shownTitle);
                Ui.text(g, font, counter, Math.min(textX + cw, sw.right() - caretReserve - counterW),
                        sw.y() + 5, Ui.MUTED);
            }
            drawCaret(g, sw.right() - 9, sw.y() + 8, drawerActive, (drawerActive || over) ? Ui.BRIGHT : Ui.MUTED);
            if (over) {
                List<Component> tip = new ArrayList<>(3);
                tip.add(chapter.title.copy().withStyle(ChatFormatting.BOLD));
                if (hasChapterSubtitle(chapter)) {
                    tip.add(chapter.subtitle.copy().withStyle(ChatFormatting.GRAY));
                }
                tip.add(Component.translatable("screen.kuronami_guide.book_chapters")
                        .copy().append(" (Tab)").withStyle(ChatFormatting.DARK_GRAY));
                hoverTip = tip;
            }
            clicks.add(new Click(sw.x(), sw.y(), sw.w(), sw.h(), this::toggleChapterDrawer));

            if (plan.prevChapter() != null) {
                drawChapterStepper(g, plan.prevChapter(), "\u2039", selectedIndex > 0, tabs, selectedIndex - 1,
                        mouseX, mouseY);
            }
            if (plan.nextChapter() != null) {
                drawChapterStepper(g, plan.nextChapter(), "\u203a", selectedIndex + 1 < tabs.size(), tabs,
                        selectedIndex + 1, mouseX, mouseY);
            }
        } else if (chapter != null && plan.titleArea().w() > 4) {
            int tx = plan.titleArea().x();
            int ty = plan.titleArea().y();
            if (chapter.iconTexture != null) {
                Tiles.textureIcon(g, chapter.iconTexture, tx, ty + 3, 12);
                tx += 14;
            } else if (!chapter.icon.isEmpty()) {
                drawItem(g, chapter.icon, tx, ty + 3, 12);
                tx += 14;
            }
            subtitleStartX = tx;
            int room = Math.max(4, plan.titleArea().right() - tx - 2);
            String title = "§l" + chapter.title.getString();
            float scale = Math.min(1f, room / (float) Math.max(1, Ui.textWidth(font, title)));
            if (scale >= 1f) {
                Ui.text(g, font, title, tx, ty + 5, Ui.BRIGHT);
            } else {
                Ui.textScaled(g, font, title, tx, ty + 5, scale, Ui.BRIGHT);
            }
        }

        // Right-aligned utilities (index toggle, full search, settings)
        boolean hasLanding = hasLandingText();
        if (plan.indexToggle() != null) {
            GuidePageLayout.Rect r = plan.indexToggle();
            Component tip = Component.translatable(hasLanding
                    ? "screen.kuronami_guide.book_view_cover_index"
                    : "screen.kuronami_guide.book_index");
            if (plan.indexToggleLabel()) {
                boolean over = mouseX >= r.x() && mouseX < r.right() && mouseY >= r.y() && mouseY < r.bottom();
                Ui.surface(g, r.x(), r.y(), r.w(), r.h(), Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
                Ui.outline(g, r.x(), r.y(), r.w(), r.h(), Ui.R2,
                        over ? Tiles.withAlpha(Ui.ACCENT, 0.7f) : Ui.HAIRLINE);
                Tiles.icon(g, "book", r.x() + 4, r.y() + 4, 10, over ? Ui.BRIGHT : Ui.MUTED);
                String lbl = Component.translatable("screen.kuronami_guide.book_index").getString();
                Ui.text(g, font, lbl, r.x() + 17, r.y() + 5, over ? Ui.BRIGHT : Ui.TEXT);
                if (over) {
                    hoverTip = List.of(tip);
                }
                clicks.add(new Click(r.x(), r.y(), r.w(), r.h(), () -> setBookTreeView(false)));
            } else {
                iconButton(g, "book", Ui.MUTED, r.x(), r.y(), r.w(), 11, List.of(tip), mouseX, mouseY,
                        () -> setBookTreeView(false));
            }
        }
        if (plan.search() != null) {
            GuidePageLayout.Rect r = plan.search();
            iconButton(g, "search", Ui.MUTED, r.x(), r.y(), r.w(), 11,
                    List.of(Component.translatable("screen.kuronami_guide.search").copy().append(" (Ctrl+K)")),
                    mouseX, mouseY, () -> searchOverlay().open(this));
        }
        if (plan.settings() != null) {
            GuidePageLayout.Rect r = plan.settings();
            iconButton(g, "gear", Ui.MUTED, r.x(), r.y(), r.w(), 11,
                    List.of(Component.translatable("screen.kuronami_guide.settings")),
                    mouseX, mouseY, () -> {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId));
                    });
        }

        if (chapter != null && hasChapterSubtitle(chapter)) {
            int subY = left.y() + 21;
            int subRoom = right.right() - subtitleStartX - 2;
            if (subRoom > 8) {
                String rawSub = chapter.subtitle.getString();
                String shown = trim(rawSub, subRoom);
                Ui.text(g, font, shown, subtitleStartX, subY, Ui.MUTED);
                boolean overSub = mouseX >= subtitleStartX && mouseX < subtitleStartX + subRoom
                        && mouseY >= subY && mouseY < subY + 10;
                if (overSub && !shown.equals(rawSub)) {
                    hoverTip = List.of(chapter.subtitle);
                }
            }
        }
    }

    private void drawChapterStepper(GuiGraphics g, GuidePageLayout.Rect r, String glyph, boolean enabled,
                                    List<ClientModel.Chapter> tabs, int targetIndex, int mouseX, int mouseY) {
        boolean over = enabled && mouseX >= r.x() && mouseX < r.right() && mouseY >= r.y() && mouseY < r.bottom();
        Ui.surface(g, r.x(), r.y(), r.w(), r.h(), Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, r.x(), r.y(), r.w(), r.h(), Ui.R2, over ? Tiles.withAlpha(Ui.ACCENT, 0.7f) : Ui.HAIRLINE);
        Ui.textCenter(g, font, glyph, r.x() + r.w() / 2, r.y() + 5, !enabled ? Ui.DIM : over ? Ui.BRIGHT : Ui.TEXT);
        if (enabled && targetIndex >= 0 && targetIndex < tabs.size()) {
            ClientModel.Chapter target = tabs.get(targetIndex);
            boolean progress = chapterProgressShown() && !softProgressActive();
            boolean locked = progress && ClientProgress.chapterLocked(target.id);
            if (over) {
                hoverTip = List.of(target.title.copy().withStyle(ChatFormatting.BOLD));
            }
            clicks.add(new Click(r.x(), r.y(), r.w(), r.h(), () -> {
                if (locked) {
                    ProgressFeedback.locked();
                } else {
                    switchChapter(target);
                }
            }));
        }
    }

    /** Collapsible (or wide-screen pinnable) full-chapter drawer anchored inside the left edge of the board canvas. */
    private void drawChapterDrawerIfVisible(GuiGraphics g, @Nullable GuidePageLayout.Rect fullArea,
                                            boolean light, int mouseX, int mouseY) {
        boolean pinned = isDrawerPinnedActive();
        boolean overlay = isDrawerOverlayActive();
        if (fullArea == null || (!pinned && !overlay)) {
            lastDrawerPlan = null;
            return;
        }
        List<ClientModel.Chapter> tabs = tabChapters();
        List<BookNavLayout.ChapterItem> items = navChapterItems(tabs);
        BookNavLayout.DrawerPlan dp = BookNavLayout.layoutDrawer(
                items, fullArea.x(), fullArea.y(), fullArea.w(), fullArea.h(), lastBookW);
        lastDrawerPlan = dp;
        chapterDrawerMaxScroll = dp.maxScroll();
        chapterDrawerScroll = Math.max(0f, Math.min(chapterDrawerScroll, chapterDrawerMaxScroll));

        if (overlay) {
            // quiet scrim over the board canvas; clicking outside the drawer closes it cleanly
            g.fill(fullArea.x(), fullArea.y(), fullArea.right(), fullArea.bottom(), 0x34000000);
            int scrimLeft = dp.x() + dp.w();
            if (scrimLeft < fullArea.right()) {
                clicks.add(new Click(scrimLeft, fullArea.y(), fullArea.right() - scrimLeft, fullArea.h(), () -> {
                    chapterDrawerOpen = false;
                    ProgressFeedback.click();
                }));
            }
        }

        int panelBg = light ? 0xFAF6ECDC : 0xFA221D18;
        int panelRim = light ? 0xCC8C7458 : Ui.HAIRLINE;
        // soft drop shadow to the right of the drawer
        g.fill(dp.x() + dp.w(), dp.y() + 2, dp.x() + dp.w() + 2, dp.y() + dp.h(), 0x2A000000);
        // quiet 1px-bordered opaque paper panel (no decorative left vertical accent bar)
        Ui.surface(g, dp.x(), dp.y(), dp.w(), dp.h(), Ui.R2, panelBg);
        Ui.outline(g, dp.x(), dp.y(), dp.w(), dp.h(), Ui.R2, panelRim);

        // drawer header
        String hdr = boldLabel("screen.kuronami_guide.book_chapters") + " (" + tabs.size() + ")";
        int hdrRight = dp.pinButton() != null ? dp.pinButton().x() - 4 : dp.x() + dp.w() - BookNavLayout.DRAWER_PAD;
        Ui.text(g, font, trim(hdr, Math.max(20, hdrRight - (dp.x() + BookNavLayout.DRAWER_PAD))),
                dp.x() + BookNavLayout.DRAWER_PAD, dp.y() + 6, Ui.BRIGHT);
        if (dp.pinButton() != null) {
            GuidePageLayout.Rect pr = dp.pinButton();
            boolean overPin = mouseX >= pr.x() && mouseX < pr.right() && mouseY >= pr.y() && mouseY < pr.bottom();
            if (pinned || overPin) {
                Ui.surface(g, pr.x(), pr.y(), pr.w(), pr.h(), Ui.R2, Ui.OVERLAY_1);
            }
            if (pinned) {
                Ui.outline(g, pr.x(), pr.y(), pr.w(), pr.h(), Ui.R2, Tiles.withAlpha(Ui.ACCENT, 0.8f));
            }
            Tiles.icon(g, "pin", pr.x() + 3, pr.y() + 3, 10, (pinned || overPin) ? Ui.ACCENT : Ui.MUTED);
            clicks.add(new Click(pr.x(), pr.y(), pr.w(), pr.h(), () -> {
                chapterDrawerPinned = !chapterDrawerPinned;
                if (chapterDrawerPinned) {
                    chapterDrawerOpen = false;
                }
                treeFitKey = "";
                ProgressFeedback.click();
            }));
        }
        Ui.divider(g, dp.x() + 4, dp.y() + BookNavLayout.DRAWER_HEADER_H, dp.w() - 8);

        // scissored chapter rows
        GuidePageLayout.Rect listRect = new GuidePageLayout.Rect(dp.x() + 2, dp.contentTop(),
                Math.max(10, dp.w() - 4), Math.max(10, dp.contentBottom() - dp.contentTop()));
        int[] sc = BookTreeLayout.toScreenScissor(listRect, uiWidth, uiHeight, spreadScale);
        sc = GuideUiScale.toMcScissor(sc[0], sc[1], sc[2], sc[3], uiScaleRatio);
        int off = Math.round(chapterDrawerScroll);
        boolean soft = softProgressActive();
        g.flush();
        g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
        for (BookNavLayout.DrawerRow row : dp.rows()) {
            int ry = row.y() - off;
            if (ry + row.h() <= dp.contentTop() || ry >= dp.contentBottom()) {
                continue;
            }
            if (row.chapterId() == null) {
                if (row.sectionLabel() == null || row.sectionLabel().isBlank()) {
                    Ui.divider(g, row.x() + 2, ry + row.h() / 2, Math.max(4, row.w() - 4));
                } else {
                    String sec = trim(row.sectionLabel(), Math.max(12, row.w() - 12));
                    int sw = Ui.textWidth(font, sec);
                    Ui.text(g, font, sec, row.x() + 2, ry + 3, Ui.MUTED);
                    int rx = row.x() + 6 + sw;
                    int rw = row.x() + row.w() - rx - 2;
                    if (rw > 6) {
                        Ui.divider(g, rx, ry + 7, rw);
                    }
                }
                continue;
            }
            if (row.chapterIndex() < 0 || row.chapterIndex() >= tabs.size()) {
                continue;
            }
            ClientModel.Chapter ch = tabs.get(row.chapterIndex());
            BookNavLayout.ChapterItem item = items.get(row.chapterIndex());
            boolean selected = ch.id.equals(selectedChapterId);
            boolean inList = mouseY >= dp.contentTop() && mouseY < dp.contentBottom();
            boolean over = inList && mouseX >= row.x() && mouseX < row.x() + row.w()
                    && mouseY >= ry && mouseY < ry + row.h();
            if (selected || over) {
                Ui.surface(g, row.x(), ry, row.w(), row.h(), Ui.R2, Ui.OVERLAY_1);
            }
            if (selected) {
                Ui.outline(g, row.x(), ry, row.w(), row.h(), Ui.R2, Tiles.withAlpha(Ui.ACCENT, 0.72f));
            }
            int ix = row.x() + 4;
            int iy = ry + (row.h() - 12) / 2;
            if (ch.iconTexture != null) {
                Tiles.textureIcon(g, ch.iconTexture, ix, iy, 12);
            } else if (!ch.icon.isEmpty()) {
                drawItem(g, ch.icon, ix, iy, 12);
            } else {
                Tiles.icon(g, "book", ix, iy, 12, selected || over ? Ui.BRIGHT : Ui.MUTED);
            }
            int markW = 0;
            if (item.locked()) {
                markW = 12;
            } else if (soft) {
                markW = item.softState() > 0 ? 12 : 0;
            } else if (item.progressLabel() != null && !item.progressLabel().isEmpty()) {
                markW = Ui.textWidth(font, item.progressLabel()) + 4;
            }
            int tx = ix + 15;
            int titleRoom = Math.max(12, row.x() + row.w() - tx - markW - 4);
            String rawTitle = ch.title.getString();
            String shown = selected && !item.locked() ? boldFit(rawTitle, titleRoom) : trim(rawTitle, titleRoom);
            Ui.text(g, font, shown, tx, ry + 5, item.locked() ? Ui.DIM : selected || over ? Ui.BRIGHT : Ui.TEXT);
            if (item.locked()) {
                Tiles.icon(g, "lock", row.x() + row.w() - 12, ry + 4, 10, Ui.DIM);
            } else if (soft) {
                if (item.softState() == 2) {
                    softChevron(g, row.x() + row.w() - 9, ry + 5, Ui.ACCENT);
                } else if (item.softState() == 1) {
                    Tiles.icon(g, "tick", row.x() + row.w() - 12, ry + 4, 10, Tiles.softReachedInk(light));
                }
            } else if (item.progressLabel() != null && !item.progressLabel().isEmpty()) {
                int pc = "✓".equals(item.progressLabel()) ? Tiles.GREEN_TEXT : Ui.MUTED;
                Ui.textRight(g, font, item.progressLabel(), row.x() + row.w() - 4, ry + 5, pc);
            }
            if (over && (hasChapterSubtitle(ch) || !shown.replace("§l", "").equals(rawTitle))) {
                hoverTip = hasChapterSubtitle(ch)
                        ? List.of(ch.title.copy().withStyle(ChatFormatting.BOLD),
                                ch.subtitle.copy().withStyle(ChatFormatting.GRAY))
                        : List.of(ch.title.copy().withStyle(ChatFormatting.BOLD));
            }
            int visTop = Math.max(ry, dp.contentTop());
            int visBot = Math.min(ry + row.h(), dp.contentBottom());
            if (visBot > visTop) {
                clicks.add(new Click(row.x(), visTop, row.w(), visBot - visTop, () -> {
                    if (item.locked()) {
                        ProgressFeedback.locked();
                    } else {
                        switchChapter(ch);
                        if (!isDrawerPinnedActive()) {
                            chapterDrawerOpen = false;
                        }
                    }
                }));
            }
        }
        g.flush();
        g.disableScissor();
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        if (dp.maxScroll() > 0) {
            int trackTop = dp.contentTop();
            int trackH = Math.max(12, dp.contentBottom() - trackTop);
            int thumbH = Math.max(14, Math.round(trackH * (trackH / (float) Math.max(1, dp.contentHeight()))));
            int thumbY = trackTop + Math.round((trackH - thumbH) * (chapterDrawerScroll / dp.maxScroll()));
            int barX = dp.x() + dp.w() - 4;
            g.fill(barX, trackTop, barX + 2, trackTop + trackH, Tiles.withAlpha(Ui.HAIRLINE, 0.55f));
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, Tiles.withAlpha(Ui.ACCENT, 0.8f));
        }
    }

    private void drawLegacyRibbonTreeHeader(GuiGraphics g, ClientModel m, int mouseX, int mouseY) {
        GuidePageLayout.Rect left = lastLeft;
        GuidePageLayout.Rect right = lastRight;
        BookShell.FrameSpec frame = meta == null ? BookShell.FrameSpec.EMPTY : meta.shell().frame();
        int y = left.y() + 1;
        int x = left.x();
        if (chromeOn(frame.chrome().backButton())) {
            boolean returnToIndex = canReturnToSpreadIndex();
            String backTipKey = returnToIndex
                    ? (hasLandingText() ? "screen.kuronami_guide.book_view_cover_index"
                    : "screen.kuronami_guide.book_index")
                    : "screen.kuronami_guide.page.back_tip";
            Runnable backAction = returnToIndex
                    ? () -> {
                        ProgressFeedback.click();
                        setBookTreeView(false);
                    }
                    : this::close;
            iconButton(g, "back", Ui.MUTED, x, y, 18, 9,
                    List.of(Component.translatable(backTipKey)), mouseX, mouseY,
                    backAction);
            x += 22;
        }
        boolean showLibrary = chromeOn(frame.chrome().libraryButton())
                && m != null && BookIndexLogic.visibleBooks(m).size() >= 2;
        if (showLibrary) {
            iconButton(g, "library", Ui.MUTED, x, y, 18, 11,
                    List.of(Component.translatable("screen.kuronami_guide.book_library")), mouseX, mouseY,
                    () -> Minecraft.getInstance().setScreen(new BookLibraryScreen(this)));
            x += 22;
        }
        ClientModel.Chapter chapter = selectedChapter();
        if (chapter != null) {
            if (chapter.iconTexture != null) {
                Tiles.textureIcon(g, chapter.iconTexture, x, y + 3, 12);
            } else if (!chapter.icon.isEmpty()) {
                drawItem(g, chapter.icon, x, y + 3, 12);
            }
            x += 14;
            int titleX = x;
            int room = right.right() - titleX - 1;
            if (room > 4) {
                // the whole inner width is the title's now: a long Japanese chapter name is never cut, it shrinks
                String title = "§l" + chapter.title.getString();
                float scale = Math.min(1f, room / (float) Math.max(1, Ui.textWidth(font, title)));
                if (scale >= 1f) {
                    Ui.text(g, font, title, titleX, y + 5, Ui.BRIGHT);
                } else {
                    Ui.textScaled(g, font, title, titleX, y + 5, scale, Ui.BRIGHT);
                }
            }
            if (hasChapterSubtitle(chapter)) {
                int subY = left.y() + 19;
                int subRoom = right.right() - titleX - 2;
                if (subRoom > 8) {
                    String rawSub = chapter.subtitle.getString();
                    String shown = trim(rawSub, subRoom);
                    Ui.text(g, font, shown, titleX, subY, Ui.MUTED);
                    boolean overSub = mouseX >= titleX && mouseX < titleX + subRoom
                            && mouseY >= subY && mouseY < subY + 10;
                    if (overSub && !shown.equals(rawSub)) {
                        hoverTip = List.of(chapter.subtitle);
                    }
                }
            }
        }
    }

    /** The chapters the tab strips may show: every chapter in a reading book, the unhidden ones with progress. */
    private List<ClientModel.Chapter> tabChapters() {
        boolean progress = chapterProgressShown() && !softProgressActive();
        List<ClientModel.Chapter> tabs = new ArrayList<>(bookChapters.size());
        for (ClientModel.Chapter chapter : bookChapters) {
            if (!progress || !ClientProgress.chapterHidden(chapter.id)) {
                tabs.add(chapter);
            }
        }
        return tabs;
    }

    /**
     * The outer-edge ribbons of the map: the chapters as swallow-tailed bookmarks down the left frame (paged by two
     * arrows when the book has more than fit) and the search and settings ribbons at the lower right, above the size
     * switch. They carry the marks the header used to: the selected chapter stands out, a locked one is dimmed.
     */
    private void drawTreeRibbons(GuiGraphics g, int mouseX, int mouseY, boolean light) {
        BookShell.FrameSpec frame = meta == null ? BookShell.FrameSpec.EMPTY : meta.shell().frame();
        List<ClientModel.Chapter> tabs = tabChapters();
        int selectedIndex = 0;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id.equals(selectedChapterId)) {
                selectedIndex = i;
                break;
            }
        }
        boolean[] dividerBefore = chapterRibbonDividers(tabs);
        BookTreeLayout.RibbonBar bar = BookTreeLayout.leftChapterRibbons(lastBookX, lastBookY, lastBookH,
                tabs.size(), treeTabPage, selectedIndex, dividerBefore);
        if (bar.perPage() > 0) {
            int followed = BookTreeLayout.followTabPage(treeTabPage, treeTabFollowId, selectedChapterId,
                    selectedIndex, bar.perPage(), tabs.size());
            if (followed != treeTabPage) {
                treeTabPage = followed;
                bar = BookTreeLayout.leftChapterRibbons(lastBookX, lastBookY, lastBookH, tabs.size(), treeTabPage,
                        selectedIndex, dividerBefore);
            }
            treeTabFollowId = selectedChapterId;
        }
        treeTabPage = bar.page();
        int divColor = light ? 0x558C7458 : 0x55A8947C;
        for (int dy : bar.dividerYs()) {
            g.fill(lastBookX - BookTreeLayout.RIBBON_W + 6, dy, lastBookX, dy + 1, divColor);
        }
        boolean progress = chapterProgressShown() && !softProgressActive();
        for (BookTreeLayout.Ribbon ribbon : bar.ribbons()) {
            ClientModel.Chapter chapter = tabs.get(ribbon.index());
            boolean selected = chapter.id.equals(selectedChapterId);
            boolean locked = progress && ClientProgress.chapterLocked(chapter.id);
            boolean over = mouseX >= ribbon.x() && mouseX < ribbon.x() + ribbon.w()
                    && mouseY >= ribbon.y() && mouseY < ribbon.y() + ribbon.h();
            drawChapterRibbon(g, ribbon, chapter, selected, locked, over, light);
        }
        if (bar.paged()) {
            drawRibbonArrow(g, bar.upArrow(), bar.page() > 0, -1, mouseX, mouseY);
            drawRibbonArrow(g, bar.downArrow(), bar.page() + 1 < bar.pages(), 1, mouseX, mouseY);
        }
        lastTabLeft = Math.min(lastTabLeft,
                lastBookX - BookTreeLayout.RIBBON_SELECTED_W + BookTreeLayout.RIBBON_OVERLAP);
        lastTabRight = Math.max(lastTabRight, lastBookX + lastBookW - BookTreeLayout.RIBBON_OVERLAP + BookTreeLayout.RIBBON_W);

        boolean showSettings = chromeOn(frame.chrome().settingsButton());
        boolean hasLanding = meta != null && meta.landingText() != null && !meta.landingText().isBlank();
        List<BookTreeLayout.RightRibbon> rightRibbons = BookTreeLayout.rightEdgeRibbons(
                lastBookX, lastBookY, lastBookW, lastBookH, showSettings, true, supportsBookTree);
        for (BookTreeLayout.RightRibbon r : rightRibbons) {
            switch (r.kind()) {
                case "settings" -> drawEdgeRibbon(g, r.x(), r.y(), "gear",
                        Component.translatable("screen.kuronami_guide.settings"), light, mouseX, mouseY, () -> {
                            ProgressFeedback.click();
                            Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId));
                        });
                case "search" -> drawEdgeRibbon(g, r.x(), r.y(), "search",
                        Component.translatable("screen.kuronami_guide.search"), light, mouseX, mouseY,
                        () -> searchOverlay().open(this));
                case "toggle" -> drawEdgeRibbon(g, r.x(), r.y(), "book",
                        Component.translatable(hasLanding
                                ? "screen.kuronami_guide.book_view_cover_index"
                                : "screen.kuronami_guide.book_index"),
                        light, mouseX, mouseY, () -> setBookTreeView(false));
                default -> {
                }
            }
        }
    }

    /** Right-edge "Chapter Tree" ribbon shown in spread view for {@code book_tree} books at the exact toggle slot. */
    private void drawSpreadTreeRibbon(GuiGraphics g, int mouseX, int mouseY) {
        BookShell.FrameSpec frame = meta == null ? BookShell.FrameSpec.EMPTY : meta.shell().frame();
        boolean showSettings = chromeOn(frame.chrome().settingsButton());
        List<BookTreeLayout.RightRibbon> rightRibbons = BookTreeLayout.rightEdgeRibbons(
                lastBookX, lastBookY, lastBookW, lastBookH, showSettings, true, true);
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        for (BookTreeLayout.RightRibbon r : rightRibbons) {
            if ("toggle".equals(r.kind())) {
                lastTabRight = Math.max(lastTabRight, r.x() + r.w());
                drawEdgeRibbon(g, r.x(), r.y(), "tree",
                        Component.translatable("screen.kuronami_guide.book_view_tree"),
                        light, mouseX, mouseY, () -> setBookTreeView(true));
                return;
            }
        }
    }

    private static boolean[] chapterRibbonDividers(List<ClientModel.Chapter> tabs) {
        boolean[] out = new boolean[tabs.size()];
        String prevSection = null;
        for (int i = 0; i < tabs.size(); i++) {
            ClientModel.Chapter ch = tabs.get(i);
            String sec = ch.section == null ? null : ch.section.getString().trim();
            if (sec != null && sec.isEmpty()) {
                sec = null;
            }
            if (i > 0 && ((sec != null && !sec.equals(prevSection)) || ch.groupDivider)) {
                out[i] = true;
            }
            if (sec != null) {
                prevSection = sec;
            }
        }
        return out;
    }

    /** One chapter ribbon: a swallow-tailed bookmark whose notch points into the frame, with its chapter icon. */
    private void drawChapterRibbon(GuiGraphics g, BookTreeLayout.Ribbon ribbon, ClientModel.Chapter chapter,
                                   boolean selected, boolean locked, boolean over, boolean light) {
        int x = ribbon.x();
        int y = ribbon.y();
        int w = ribbon.w();
        int h = ribbon.h();
        drawRibbonShape(g, x, y, w, h, selected, locked, light, false);
        int iw = 12;
        int ix = x + 4 + (w - 4 - iw) / 2;
        int iy = y + (h - iw) / 2;
        if (chapter.iconTexture != null) {
            Tiles.textureIcon(g, chapter.iconTexture, ix, iy, iw);
        } else if (!chapter.icon.isEmpty()) {
            drawItem(g, chapter.icon, ix, iy, iw);
        } else {
            Tiles.icon(g, "book", ix, iy, iw, over && !locked ? Ui.BRIGHT : Ui.MUTED);
        }
        if (locked) {
            g.fill(ix, iy, ix + iw, iy + iw, Tiles.withAlpha(0xFF000000 | (Ui.GROUND & 0xFFFFFF), 0.55f));
        }
        if (softProgressActive()) {
            SoftChapterState softState = softGuide().chapterState(chapter.id);
            if (softState == SoftChapterState.CURRENT || softState == SoftChapterState.REACHED) {
                g.pose().pushPose();
                g.pose().translate(0, 0, Tiles.OVERLAY_Z);
                if (softState == SoftChapterState.CURRENT) {
                    softChevron(g, x + w - 7, y + h - 9, Ui.ACCENT);
                } else {
                    Tiles.icon(g, "tick", x + w - 9, y + h - 9, 8, Tiles.softReachedInk(light));
                }
                g.pose().popPose();
            }
        }
        if (over) {
            if (hasChapterSubtitle(chapter)) {
                hoverTip = List.of(
                        chapter.title.copy().withStyle(ChatFormatting.BOLD),
                        chapter.subtitle.copy().withStyle(ChatFormatting.GRAY));
            } else {
                hoverTip = List.of(chapter.title.copy().withStyle(ChatFormatting.BOLD));
            }
        }
        clicks.add(new Click(x, y, w, h, () -> {
            if (locked) {
                ProgressFeedback.locked();
            } else {
                switchChapter(chapter);
            }
        }));
    }

    /**
     * The ribbon's body: the themed leather or parchment fill, the stepped V notch at its outer end (4px deep at
     * the middle), a 1px rim around it, a soft drop below it, and the accent root line of the selected one.
     */
    private void drawRibbonShape(GuiGraphics g, int x, int y, int w, int h, boolean selected, boolean locked,
                                 boolean light, boolean rightward) {
        int fill;
        int rim;
        if (light) {
            fill = selected ? 0xFFF4EBD7 : 0xFFDDD0B6;
            rim = selected ? Ui.ACCENT : 0xFF8C7458;
        } else {
            fill = selected ? 0xFF443528 : 0xFF302822;
            rim = selected ? Ui.ACCENT : 0xFF6B5743;
        }
        if (locked) {
            int sink = light ? 0xFF8A7B63 : 0xFF161310;
            fill = Tiles.mix(fill, sink, 0.45f);
            rim = Tiles.mix(rim, sink, 0.35f);
        }
        // a soft drop under the ribbon, then the body rows cut by the V notch
        g.fill(x + 4, y + h, x + w, y + h + 1, 0x40000000);
        for (int r = 0; r < h; r++) {
            int cut = ribbonNotch(r, h);
            if (rightward) {
                g.fill(x, y + r, x + w - cut, y + r + 1, fill);
            } else {
                g.fill(x + cut, y + r, x + w, y + r + 1, fill);
            }
        }
        // 1px rim: the two long sides, the root, and the stepped V edge
        g.fill(x, y, x + w, y + 1, rim);
        g.fill(x, y + h - 1, x + w, y + h, rim);
        g.fill(rightward ? x : x + w - 1, y, rightward ? x + 1 : x + w, y + h, rim);
        for (int r = 0; r < h; r++) {
            int cut = ribbonNotch(r, h);
            int vx = rightward ? x + w - cut - 1 : x + cut;
            g.fill(vx, y + r, vx + 1, y + r + 1, rim);
        }
        if (selected) {
            // the root line: the selected ribbon is bound into the book in the accent
            int rootX = rightward ? x + 1 : x + w - 2;
            g.fill(rootX, y + 2, rootX + 1, y + h - 2, Ui.ACCENT);
        }
    }

    /** The V notch's depth for row {@code r}: none at the ribbon's ends, {@code 4px} at its middle. */
    private static int ribbonNotch(int r, int h) {
        if (h <= 1) {
            return 0;
        }
        double t = Math.abs(2.0 * r / (h - 1) - 1);
        return (int) Math.round(4 * (1 - t));
    }

    /** A paging arrow above or below the chapter ribbons, pointing up ({@code dir < 0}) or down. */
    private void drawRibbonArrow(GuiGraphics g, GuidePageLayout.Rect r, boolean enabled, int dir, int mouseX,
                                 int mouseY) {
        if (r == null) {
            return;
        }
        boolean over = enabled && mouseX >= r.x() && mouseX < r.right() && mouseY >= r.y() && mouseY < r.bottom();
        g.pose().pushPose();
        g.pose().translate(r.x() + r.w() / 2f, r.y() + r.h() / 2f, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(dir < 0 ? -90 : 90));
        Tiles.icon(g, "chevron_right", -4, -4, 8, !enabled ? Ui.DIM : over ? Ui.BRIGHT : Ui.MUTED);
        g.pose().popPose();
        if (enabled) {
            clicks.add(new Click(r.x(), r.y(), r.w(), r.h(), () -> {
                treeTabPage = Math.max(0, treeTabPage + dir);
                ProgressFeedback.click();
            }));
        }
    }

    /** One right-edge ribbon (search, settings): the swallow tail on its right end, the icon inset from it. */
    private void drawEdgeRibbon(GuiGraphics g, int x, int y, String icon, Component tip, boolean light,
                                int mouseX, int mouseY, Runnable action) {
        int w = BookTreeLayout.RIBBON_W;
        int h = BookTreeLayout.RIBBON_H;
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        drawRibbonShape(g, x, y, w, h, false, false, light, true);
        Tiles.icon(g, icon, x + (w - 4 - 12) / 2f, y + (h - 12) / 2f, 12, over ? Ui.BRIGHT : Ui.MUTED);
        if (over) {
            hoverTip = List.of(tip);
        }
        clicks.add(new Click(x, y, w, h, action));
    }

    /** A chapter switch from the header's tabs: the map refits, overview mode adapts, and page-turn plays. */
    private void switchChapter(ClientModel.Chapter chapter) {
        if (chapter == null || chapter.id.equals(selectedChapterId)) {
            return;
        }
        OverviewConfig.rememberScroll(bookId, selectedChapterId, galleryScrollTarget);
        selectedChapterId = chapter.id;
        ProgressScreen.rememberChapter(bookId, chapter.id);
        entryPage = 0;
        userForcedSpreadIndex = false;
        treeFitKey = "";
        treeTabFollowId = null;
        syncOverviewModeForChapter();
        ProgressFeedback.bookFlip(meta == null ? null : meta.flipSound());
        ClientModel m = ClientProgress.model();
        Ui.applyBookLook(m == null ? null : m.bookMeta(BookIndexLogic.effectiveBookId(chapter)));
    }

    /** One edge from an earlier node to the one it opens: both centres and both drawn radii (kept in double precision). */
    private record TreeEdge(double x1, double y1, double r1, double x2, double y2, double r2, boolean lit,
                            int softTier) {
    }

    /**
     * The requirement lines of the chapter, drawn under the tiles: thin smooth curves that meet each tile's frame
     * with a small arrowhead. Resting lines come first in their ink, then the ones touching the hovered node in the
     * accent with a soft glow. The old chevron belts are gone.
     */
    /** Collects the hovered node and all its prerequisites in this chapter (PathFinder + direct ancestor closure). */
    private static java.util.Set<String> treeAncestorChain(ClientModel m, List<ClientModel.Node> nodes, String hovered) {
        java.util.Set<String> here = new java.util.HashSet<>(nodes.size() * 2);
        for (ClientModel.Node n : nodes) {
            here.add(n.key);
        }
        java.util.Set<String> chain = new java.util.HashSet<>();
        chain.add(hovered);
        if (ClientProgress.rules() != null && ClientProgress.view() != null) {
            PathFinder.Path pf = PathFinder.find(ClientProgress.rules(), ClientProgress.view(), hovered);
            for (String k : pf.nodes()) {
                if (here.contains(k)) {
                    chain.add(k);
                }
            }
        }
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        queue.add(hovered);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            ClientModel.Node cn = m == null ? null : m.nodesByKey.get(cur);
            if (cn == null) {
                continue;
            }
            for (String req : cn.requireKeys) {
                if (here.contains(req) && chain.add(req)) {
                    queue.add(req);
                }
            }
        }
        return chain;
    }

    private void drawTreeEdges(GuiGraphics g, ClientModel m, List<ClientModel.Node> nodes,
                               BookTreeLayout.Camera cam, GuidePageLayout.Rect canvas, String hovered) {
        java.util.Set<String> here = new java.util.HashSet<>();
        for (ClientModel.Node n : nodes) {
            here.add(n.key);
        }
        java.util.Set<String> chain = hovered == null ? java.util.Set.of() : treeAncestorChain(m, nodes, hovered);
        boolean soft = softProgressActive();
        String currentKey = soft ? softGuide().currentKey() : null;
        List<TreeEdge> edges = new ArrayList<>();
        float zoom = (float) cam.zoom();
        for (ClientModel.Node n : nodes) {
            for (String r : n.requireKeys) {
                ClientModel.Node p = m.nodesByKey.get(r);
                if (p == null || !here.contains(r)) {
                    continue;
                }
                boolean lit = hovered != null && (r.equals(hovered)
                        || (chain.contains(r) && chain.contains(n.key)));
                int softTier = 0;
                if (soft) {
                    boolean fromHasProg = BookIndexLogic.hasProgressCondition(p.hasReachedWhen, p.requireKeys,
                            k -> {
                                ClientModel.Node rn = m.nodesByKey.get(k);
                                return rn != null && rn.hasReachedWhen;
                            });
                    boolean toHasProg = BookIndexLogic.hasProgressCondition(n.hasReachedWhen, n.requireKeys,
                            k -> {
                                ClientModel.Node rn = m.nodesByKey.get(k);
                                return rn != null && rn.hasReachedWhen;
                            });
                    if (fromHasProg || toHasProg) {
                        boolean fromReached = ClientProgress.isGuideReached(r);
                        boolean toReached = ClientProgress.isGuideReached(n.key);
                        boolean toCurrent = n.key.equals(currentKey);
                        if (fromReached && toCurrent) {
                            softTier = 2;
                        } else if (fromReached && toReached) {
                            softTier = 1;
                        } else {
                            softTier = -1;
                        }
                    }
                }
                edges.add(new TreeEdge(
                        BookTreeLayout.screenX(cam, canvas.w(), p.x * BookTreeLayout.UNIT),
                        BookTreeLayout.screenY(cam, canvas.h(), p.y * BookTreeLayout.UNIT),
                        treeRadius(p) * zoom,
                        BookTreeLayout.screenX(cam, canvas.w(), n.x * BookTreeLayout.UNIT),
                        BookTreeLayout.screenY(cam, canvas.h(), n.y * BookTreeLayout.UNIT),
                        treeRadius(n) * zoom,
                        lit,
                        softTier));
            }
        }
        if (edges.isEmpty()) {
            return;
        }
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        int ink = light ? 0xD97A634A : 0xD9745F4B;
        int reachedInk = Tiles.mix(ink, Tiles.softReachedInk(light), 0.45f);
        int currentInk = Tiles.mix(ink, Ui.ACCENT, 0.55f);
        int futureInk = Tiles.withAlpha(ink, 0.55f);
        g.pose().pushPose();
        g.pose().translate(canvas.x(), canvas.y(), 0);
        for (TreeEdge e : edges) {
            if (!e.lit()) {
                int color = !soft ? ink
                        : e.softTier() == 2 ? currentInk
                        : e.softTier() == 1 ? reachedInk
                        : futureInk;
                drawTreeCurve(g, e, color, 1.7f, false);
            }
        }
        for (TreeEdge e : edges) {
            if (e.lit()) {
                drawTreeCurve(g, e, Ui.ACCENT, 2.2f, true);
            }
        }
        g.pose().popPose();
    }

    /** The drawn half-extent of a node, diamond growth included (the layout's own rule). */
    private static double treeRadius(ClientModel.Node n) {
        return new BookTreeLayout.NodeBox(n.key, n.x, n.y, n.size, n.shape).radius();
    }

    private static void drawTreeCurve(GuiGraphics g, TreeEdge e, int color, float w, boolean lit) {
        BookTreeLayout.EdgePath path = BookTreeLayout.edgePath(e.x1(), e.y1(), e.r1(), e.x2(), e.y2(), e.r2());
        if (path.empty()) {
            return;
        }
        float arrowSize = lit ? 8.2f : 7.2f;
        // stop the shaft just inside the dart's base notch (44/64 from tip) so it joins seamlessly and never pokes past
        List<BookTreeLayout.Pt> shaft = BookTreeLayout.shortenTail(path.points(), arrowSize * (39.0 / 64.0));
        float tipX = (float) path.arrowTip().x();
        float tipY = (float) path.arrowTip().y();
        float angle = (float) path.arrowAngle();
        if (lit) {
            drawTreePolyline(g, shaft, 4.2f, Tiles.withAlpha(Ui.ACCENT, 0.25f), 0, 0);
            float glowSize = arrowSize + 2.4f;
            float tipNudge = (glowSize - arrowSize) * 0.35f;
            Tiles.arrow(g, tipX + (float) Math.cos(angle) * tipNudge, tipY + (float) Math.sin(angle) * tipNudge,
                    angle, glowSize, Tiles.withAlpha(Ui.ACCENT, 0.28f));
            drawTreePolyline(g, shaft, w, color, 0, 0);
            Tiles.arrow(g, tipX, tipY, angle, arrowSize, color);
        } else {
            // a quiet 1px shadow under the ink and arrowhead, so the line lifts off the board
            drawTreePolyline(g, shaft, w + 1.2f, 0x40000000, 0.7f, 0.7f);
            Tiles.arrow(g, tipX + 0.7f, tipY + 0.7f, angle, arrowSize + 0.7f, 0x40000000);
            drawTreePolyline(g, shaft, w, color, 0, 0);
            Tiles.arrow(g, tipX, tipY, angle, arrowSize, color);
        }
    }

    /**
     * A polyline of Y-centred rotated strips: inner joints overlap by {@code w/2} so curves never show 1px breaks,
     * while the two outer ends stop cleanly at their exact endpoints.
     */
    private static void drawTreePolyline(GuiGraphics g, List<BookTreeLayout.Pt> points, float w, int argb,
                                         float ox, float oy) {
        int last = points.size() - 1;
        for (int i = 1; i <= last; i++) {
            BookTreeLayout.Pt a = points.get(i - 1);
            BookTreeLayout.Pt b = points.get(i);
            float dx = (float) (b.x() - a.x());
            float dy = (float) (b.y() - a.y());
            float len = (float) Math.hypot(dx, dy);
            if (len < 0.01f) {
                continue;
            }
            float startCap = i == 1 ? 0f : w / 2f;
            float endCap = i == last ? 0f : w / 2f;
            g.pose().pushPose();
            g.pose().translate((float) a.x() + ox - dx / len * startCap,
                    (float) a.y() + oy - dy / len * startCap, 0);
            g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
            g.pose().scale((len + startCap + endCap) / 64f, w / 4f, 1);
            g.fill(0, -2, 64, 2, argb);
            g.pose().popPose();
        }
    }

    /**
     * The chapter's tiles in the calm book-tree plate: in a reading book every node is a plain themed tile (no locks,
     * bars, ticks or reward dots), a book with progress keeps its states as edge colours and marks. The plate itself
     * is {@link Tiles#bookTile}; the hovered one grows a little and gets its accent halo there.
     */
    private void drawTreeNodes(GuiGraphics g, ClientModel m, List<ClientModel.Node> nodes,
                               BookTreeLayout.Camera cam, GuidePageLayout.Rect canvas, String hovered) {
        boolean soft = softProgressActive();
        SoftGuideState guide = soft ? softGuide() : null;
        boolean reading = !chapterProgressShown() || soft;
        boolean lockIcons = !soft && m.fileSettingsFor(bookId).lockIcons;
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        float zoom = (float) cam.zoom();
        g.pose().pushPose();
        g.pose().translate(canvas.x(), canvas.y(), 0);
        for (ClientModel.Node n : nodes) {
            double sx = BookTreeLayout.screenX(cam, canvas.w(), n.x * BookTreeLayout.UNIT);
            double sy = BookTreeLayout.screenY(cam, canvas.h(), n.y * BookTreeLayout.UNIT);
            int s = Math.max(4, (int) Math.round(BookTreeLayout.NODE * n.size * zoom));
            boolean over = n.key.equals(hovered);
            int grow = over ? Math.max(2, Math.round(s * 0.12f)) : 0;
            int x = (int) Math.round(sx) - s / 2 - grow / 2;
            int y = (int) Math.round(sy) - s / 2 - grow / 2;
            int size = s + grow;
            if (x + size < 0 || y + size < 0 || x > canvas.w() || y > canvas.h()) {
                continue;
            }
            Tiles.Look look = reading ? Tiles.Look.OPEN : ClientProgress.look(n.key);
            double fraction = reading ? 0 : Motion.fill(n.key, ClientProgress.fraction(n.key));
            int softMark = 0;
            if (soft) {
                boolean hasProg = BookIndexLogic.hasProgressCondition(n.hasReachedWhen, n.requireKeys,
                        k -> {
                            ClientModel.Node rn = m.nodesByKey.get(k);
                            return rn != null && rn.hasReachedWhen;
                        });
                softMark = BookIndexLogic.softNodeMark(n.key.equals(guide.currentKey()),
                        ClientProgress.isGuideReached(n.key), hasProg);
            }
            float softPulse = softMark == 2
                    ? 0.5f + 0.5f * (float) Math.sin(elapsedSeconds() * 2.6)
                    : 0f;
            Tiles.bookTile(g, n.shape, x, y, size, ClientProgress.glyphFor(n), n.iconScale, over, light, reading,
                    look, fraction, lockIcons, softMark, softPulse);
            ClientProgress.drawEntryStamp(g, n, x, y, size, size, 1);
        }
        g.pose().popPose();
        if (hovered != null) {
            ClientModel.Node n = null;
            for (ClientModel.Node candidate : nodes) {
                if (candidate.key.equals(hovered)) {
                    n = candidate;
                    break;
                }
            }
            if (n != null) {
                hoverTip = treeTip(n, reading);
            }
        }
    }

    /** The hover's short card: the title in bold, the subtitle (or plain first-sentence summary) muted under it. */
    private List<Component> treeTip(ClientModel.Node n, boolean reading) {
        List<Component> tip = new ArrayList<>(3);
        tip.add(ClientProgress.displayTitle(n).copy().withStyle(ChatFormatting.BOLD));
        if (n.subtitle != null && !n.subtitle.getString().isBlank()) {
            tip.add(n.subtitle.copy().withStyle(ChatFormatting.GRAY));
        } else if (!ClientProgress.isUnknownActive(n) && n.descriptionText != null && !n.descriptionText.isBlank()) {
            String resolved = GuideSearch.plain(n.descriptionText, PageTargets::resolveLiveItemName);
            String auto = ClientText.firstSummaryLine(resolved, 48);
            if (auto != null && !auto.isBlank()) {
                tip.add(Component.literal(auto).withStyle(ChatFormatting.GRAY));
            }
        }
        if (!reading && ProgressScreen.refusesDetails(n)) {
            tip.add(Component.translatable("screen.kuronami_guide.locked").withStyle(ChatFormatting.DARK_GRAY));
        }
        return tip;
    }

    /** Single compact label pill attached to the current recommended node (soft-progress only, inside canvas scissor). */
    @Nullable
    private GuidePageLayout.Rect drawCurrentNodePill(GuiGraphics g, ClientModel m, List<ClientModel.Node> nodes,
                                                     BookTreeLayout.Camera cam, GuidePageLayout.Rect canvas,
                                                     boolean light, int mouseX, int mouseY) {
        if (!softProgressActive() || m == null) {
            return null;
        }
        String currentKey = softGuide().currentKey();
        if (currentKey == null) {
            return null;
        }
        ClientModel.Node currentNode = null;
        int curX = 0;
        int curY = 0;
        int curSize = 0;
        float zoom = (float) cam.zoom();
        List<GuidePageLayout.Rect> otherTiles = new ArrayList<>(Math.max(0, nodes.size() - 1));
        for (ClientModel.Node n : nodes) {
            double sx = BookTreeLayout.screenX(cam, canvas.w(), n.x * BookTreeLayout.UNIT);
            double sy = BookTreeLayout.screenY(cam, canvas.h(), n.y * BookTreeLayout.UNIT);
            int s = Math.max(4, (int) Math.round(BookTreeLayout.NODE * n.size * zoom));
            int big = Tiles.drawnSize(n.shape, s);
            int tx = (int) Math.round(sx) - big / 2;
            int ty = (int) Math.round(sy) - big / 2;
            if (n.key.equals(currentKey)) {
                currentNode = n;
                curX = tx;
                curY = ty;
                curSize = big;
            } else {
                otherTiles.add(new GuidePageLayout.Rect(tx, ty, big, big));
            }
        }
        if (currentNode == null
                || curX + curSize <= 0 || curY + curSize <= 0 || curX >= canvas.w() || curY >= canvas.h()) {
            return null;
        }
        String rawTitle = ClientProgress.displayTitle(currentNode).getString();
        int maxTextW = Math.min(110, Math.max(36, canvas.w() - 20));
        String label = trim(rawTitle, maxTextW);
        int textW = Ui.textWidth(font, label);
        int pillW = 4 + 6 + textW + 4;
        int pillH = 13;
        GuidePageLayout.Rect pill = BookTreeLayout.currentNodePill(
                curX, curY, curSize, pillW, pillH, canvas.w(), canvas.h(), otherTiles);
        int px = canvas.x() + pill.x();
        int py = canvas.y() + pill.y();
        boolean over = !treeDragging && mouseX >= px && mouseX < px + pill.w()
                && mouseY >= py && mouseY < py + pill.h();
        int bg = light ? (over ? 0xF4FBF4E6 : 0xE8F6ECDA) : (over ? 0xF4312922 : 0xE8241E19);
        Ui.surface(g, px, py, pill.w(), pill.h(), Ui.R2, bg);
        Ui.outline(g, px, py, pill.w(), pill.h(), Ui.R2, Tiles.withAlpha(Ui.ACCENT, over ? 0.95f : 0.78f));
        softChevron(g, px + 4, py + 3, Ui.ACCENT);
        Ui.text(g, font, label, px + 10, py + 2, Ui.BRIGHT);
        final ClientModel.Node targetNode = currentNode;
        if (over) {
            hoverTip = treeTip(targetNode, true);
        }
        clicks.add(new Click(px, py, pill.w(), pill.h(), () -> {
            ClientModel.Chapter ch = selectedChapter();
            if (ch != null) {
                ProgressScreen.rememberChapter(BookIndexLogic.effectiveBookId(ch), ch.id);
            }
            ProgressFeedback.click();
            GuidePageScreen.open(this, targetNode.key);
        }));
        return pill;
    }

    /** Quiet static short labels for milestone / labelled nodes (KG-M3), placed collision-free after the primary pill. */
    private void drawSecondaryLabels(GuiGraphics g, ClientModel m, List<ClientModel.Node> nodes,
                                     BookTreeLayout.Camera cam, GuidePageLayout.Rect canvas,
                                     @Nullable GuidePageLayout.Rect currentPill,
                                     boolean light, int mouseX, int mouseY) {
        if (m == null || nodes == null || nodes.isEmpty() || cam.zoom() < BookTreeLayout.MIN_SECONDARY_LABEL_ZOOM) {
            return;
        }
        ClientModel.Chapter ch = selectedChapter();
        String mode = ch != null && ch.nodeLabels != null ? ch.nodeLabels
                : (meta != null ? meta.nodeLabels() : "auto");
        boolean soft = softProgressActive();
        String currentKey = soft ? softGuide().currentKey() : null;
        float zoom = (float) cam.zoom();

        List<GuidePageLayout.Rect> allTiles = new ArrayList<>(nodes.size());
        List<BookTreeLayout.LabelCandidate> priorityCandidates = new ArrayList<>();
        List<BookTreeLayout.LabelCandidate> regularCandidates = new ArrayList<>();
        java.util.Map<String, ClientModel.Node> nodeByKey = new java.util.HashMap<>(nodes.size() * 2);
        java.util.Map<String, List<String>> linesByKey = new java.util.HashMap<>();
        int maxTextW = Math.min(82, Math.max(36, canvas.w() - 18));
        for (ClientModel.Node n : nodes) {
            double sx = BookTreeLayout.screenX(cam, canvas.w(), n.x * BookTreeLayout.UNIT);
            double sy = BookTreeLayout.screenY(cam, canvas.h(), n.y * BookTreeLayout.UNIT);
            int s = Math.max(4, (int) Math.round(BookTreeLayout.NODE * n.size * zoom));
            int big = Tiles.drawnSize(n.shape, s);
            GuidePageLayout.Rect tileRect = new GuidePageLayout.Rect(
                    (int) Math.round(sx) - big / 2, (int) Math.round(sy) - big / 2, big, big);
            allTiles.add(tileRect);
            if (n.key.equals(currentKey) && currentPill != null) {
                continue;
            }
            if (!shouldShowSecondaryLabel(mode, n)) {
                continue;
            }
            String rawTitle = ClientProgress.displayTitle(n).getString().trim();
            if (rawTitle.isEmpty()) {
                continue;
            }
            List<String> wrapped = GuidePageLayout.wrapLines(rawTitle, maxTextW, maxTextW,
                    str -> Ui.textWidth(font, str));
            List<String> shownLines;
            if (wrapped.size() <= 2) {
                shownLines = wrapped;
            } else {
                String second = wrapped.get(1);
                String ellipsis = "\u2026";
                int ellW = Ui.textWidth(font, ellipsis);
                String trimmed = trim(second, Math.max(8, maxTextW - ellW));
                if (!trimmed.endsWith(ellipsis)) {
                    trimmed = trimmed + ellipsis;
                }
                shownLines = List.of(wrapped.get(0), trimmed);
            }
            int widest = 0;
            for (String ln : shownLines) {
                widest = Math.max(widest, Ui.textWidth(font, ln));
            }
            int lw = widest + 6;
            int lh = shownLines.size() >= 2 ? 20 : 11;
            BookTreeLayout.LabelCandidate candidate = new BookTreeLayout.LabelCandidate(n.key, tileRect, lw, lh);
            boolean highPriority = Boolean.TRUE.equals(n.showLabel) || n.milestone || "octagon".equals(n.shape);
            if (highPriority) {
                priorityCandidates.add(candidate);
            } else {
                regularCandidates.add(candidate);
            }
            nodeByKey.put(n.key, n);
            linesByKey.put(n.key, shownLines);
        }
        List<BookTreeLayout.LabelCandidate> candidates = new ArrayList<>(
                priorityCandidates.size() + regularCandidates.size());
        candidates.addAll(priorityCandidates);
        candidates.addAll(regularCandidates);
        if (candidates.isEmpty()) {
            return;
        }
        List<BookTreeLayout.PlacedLabel> placed = BookTreeLayout.secondaryLabels(
                candidates, allTiles, currentPill, canvas.w(), canvas.h(), cam.zoom());
        int bg = light ? 0xC8F4EAD6 : 0xB8181410;
        int edge = Tiles.withAlpha(Ui.HAIRLINE, 0.45f);
        for (BookTreeLayout.PlacedLabel pl : placed) {
            ClientModel.Node n = nodeByKey.get(pl.key());
            List<String> shownLines = linesByKey.get(pl.key());
            if (n == null || shownLines == null || shownLines.isEmpty()) {
                continue;
            }
            int px = canvas.x() + pl.rect().x();
            int py = canvas.y() + pl.rect().y();
            int pw = pl.rect().w();
            int ph = pl.rect().h();
            boolean over = !treeDragging && mouseX >= px && mouseX < px + pw && mouseY >= py && mouseY < py + ph;
            Ui.surface(g, px, py, pw, ph, Ui.R2, bg);
            Ui.outline(g, px, py, pw, ph, Ui.R2, over ? Tiles.withAlpha(Ui.ACCENT, 0.7f) : edge);
            boolean future = soft && n.hasReachedWhen && !ClientProgress.isGuideReached(n.key);
            int textColor = over ? Ui.BRIGHT : (future ? Ui.MUTED : Ui.TEXT);
            for (int li = 0; li < shownLines.size(); li++) {
                Ui.textCenter(g, font, shownLines.get(li), px + pw / 2, py + 1 + li * 9, textColor);
            }
            if (over) {
                hoverTip = treeTip(n, true);
            }
        }
    }

    static boolean shouldShowSecondaryLabel(String mode, ClientModel.Node n) {
        if (n == null) {
            return false;
        }
        if (n.showLabel != null) {
            return n.showLabel;
        }
        if ("all".equals(mode) || "auto".equals(mode)) {
            return true;
        }
        if ("milestones".equals(mode)) {
            return n.milestone || "octagon".equals(n.shape);
        }
        return false;
    }

    /**
     * Evolved bottom mini summary bar below the book-tree canvas:
     * <ul>
     *   <li>When hovering a node: displays that node's icon + title + 1-line summary (masked if unknown) + open cue.</li>
     *   <li>When idle: keeps the 1-click {@code ▸ Next: <current>} shortcut bar for soft-progress books, or a quiet chapter entry count.</li>
     * </ul>
     */
    private void drawTreeSoftNext(GuiGraphics g, ClientModel m, GuidePageLayout.Rect canvas,
                                  @Nullable String hoveredKey, int mouseX, int mouseY) {
        if (m == null || lastLeft == null || lastRight == null) {
            return;
        }
        int x = canvas.x();
        int w = canvas.w();
        int h = 16;
        int barY = Math.min(lastLeft.bottom(), lastRight.bottom()) - h;

        ClientModel.Node hoveredNode = hoveredKey == null ? null : m.nodesByKey.get(hoveredKey);
        if (hoveredNode != null) {
            Ui.surface(g, x, barY, w, h, Ui.R2, Ui.OVERLAY_1);
            Ui.outline(g, x, barY, w, h, Ui.R2, Tiles.withAlpha(Ui.ACCENT, 0.72f));
            int curX = x + 6;
            boolean unk = ClientProgress.isUnknownActive(hoveredNode);
            if (!unk) {
                if (hoveredNode.iconTexture != null) {
                    Tiles.textureIcon(g, hoveredNode.iconTexture, curX, barY + 2, 12);
                    curX += 15;
                } else if (!hoveredNode.icon.isEmpty()) {
                    drawItem(g, hoveredNode.icon, curX, barY + 2, 12);
                    curX += 15;
                }
            }
            String cue = Component.translatable("screen.kuronami_guide.overview.open_hint").getString();
            int cueW = Ui.textWidth(font, cue) + 8;
            String titleStr = ClientProgress.displayTitle(hoveredNode).getString();
            String summary = OverviewGalleryLayout.oneLineSummary(
                    hoveredNode.subtitle == null ? null : hoveredNode.subtitle.getString(),
                    GuideSearch.plain(hoveredNode.descriptionText, PageTargets::resolveLiveItemName), unk);
            int availW = Math.max(16, w - (curX - x) - cueW);
            String boldTitle = "§l" + titleStr;
            int titleW = Ui.textWidth(font, boldTitle);
            if (!summary.isEmpty() && titleW + 18 < availW) {
                Ui.text(g, font, boldTitle, curX, barY + 4, Ui.BRIGHT);
                String sep = " \u2014 ";
                Ui.text(g, font, trim(sep + summary, Math.max(12, availW - titleW)),
                        curX + titleW, barY + 4, Ui.MUTED);
            } else {
                Ui.text(g, font, trim(boldTitle, availW), curX, barY + 4, Ui.BRIGHT);
            }
            Ui.textRight(g, font, cue, x + w - 5, barY + 4, Ui.ACCENT);
            return;
        }

        if (!softNextShown()) {
            List<ClientModel.Node> nodes = treeNodes();
            if (nodes.isEmpty()) {
                return;
            }
            Ui.surface(g, x, barY, w, h, Ui.R2, Ui.OVERLAY_0);
            Ui.outline(g, x, barY, w, h, Ui.R2, Ui.HAIRLINE);
            String hint = Component.translatable("screen.kuronami_guide.overview.tree_idle_hint",
                    nodes.size()).getString();
            Ui.text(g, font, trim(hint, Math.max(16, w - 12)), x + 6, barY + 4, Ui.MUTED);
            return;
        }

        String key = softGuide().currentKey();
        if (key == null) {
            return;
        }
        ClientModel.Node node = m.nodesByKey.get(key);
        if (node == null) {
            return;
        }
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= barY && mouseY < barY + h;
        Ui.surface(g, x, barY, w, h, Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, x, barY, w, h, Ui.R2, over ? Tiles.withAlpha(Ui.ACCENT, 0.75f) : Ui.HAIRLINE);
        softChevron(g, x + 6, barY + 4, Ui.ACCENT);

        ClientModel.Chapter owner = m.chapterOf.get(node.key);
        boolean otherChapter = owner != null && !owner.id.equals(selectedChapterId);
        int rightReserve = 6;
        String chapterHint = null;
        if (otherChapter && w >= 140) {
            int maxHintW = Math.max(24, Math.round(w * 0.35f));
            String rawHint = "\u00b7 " + owner.title.getString();
            chapterHint = trim(rawHint, maxHintW);
            rightReserve = Ui.textWidth(font, chapterHint) + 10;
        }
        String nextText = Component.translatable("screen.kuronami_guide.soft_next",
                ClientProgress.displayTitle(node).getString()).getString();
        int textX = x + 15;
        int availW = Math.max(12, w - (textX - x) - rightReserve);
        Ui.text(g, font, trim(nextText, availW), textX, barY + 4, over ? Ui.BRIGHT : Ui.TEXT);
        if (chapterHint != null) {
            Ui.textRight(g, font, chapterHint, x + w - 5, barY + 4, Ui.MUTED);
        }
        if (over) {
            Component line1 = Component.literal("\u25b8 " + nextText);
            hoverTip = otherChapter
                    ? List.of(line1, owner.title.copy().withStyle(ChatFormatting.GRAY))
                    : List.of(line1);
        }
        clicks.add(new Click(x, barY, w, h, () -> {
            if (owner != null) {
                selectedChapterId = owner.id;
                treeFitKey = "";
                treeTabFollowId = null;
                ProgressScreen.rememberChapter(effectiveBookId(owner), owner.id);
            }
            ProgressFeedback.click();
            GuidePageScreen.open(this, node.key);
        }));
    }

    /** The quiet view-reset chip in the canvas's corner, only once the map left its fitted view. */
    private void drawTreeReset(GuiGraphics g, GuidePageLayout.Rect canvas, int mouseX, int mouseY) {
        if (!treeMoved) {
            return;
        }
        int size = 14;
        int x = canvas.right() - size - 2;
        int y = canvas.bottom() - size - 2;
        boolean over = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        Ui.surface(g, x, y, size, size, Ui.R2, over ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
        Ui.outline(g, x, y, size, size, Ui.R2, Ui.HAIRLINE);
        Tiles.icon(g, "center", x + 2, y + 2, 10, over ? Ui.BRIGHT : Ui.MUTED);
        if (over) {
            hoverTip = List.of(Component.translatable("screen.kuronami_guide.book_tree_reset"));
        }
        clicks.add(new Click(x, y, size, size, () -> {
            treeFitKey = "";
            treeMoved = false;
            ProgressFeedback.click();
        }));
    }


    /** The pointer in the book's own coordinates: uiScale and the fit scale turned back around the screen centre. */
    private int spreadMouseX(double mouseX) {
        double lx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        int uw = uiWidth > 0 ? uiWidth : width;
        return spreadScale == 1f ? (int) Math.round(lx)
                : Math.round(uw / 2f + ((float) lx - uw / 2f) / spreadScale);
    }

    private int spreadMouseY(double mouseY) {
        double ly = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        int uh = uiHeight > 0 ? uiHeight : height;
        return spreadScale == 1f ? (int) Math.round(ly)
                : Math.round(uh / 2f + ((float) ly - uh / 2f) / spreadScale);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchOverlay().isOpen()) {
            // the overlay is drawn unscaled at the real pointer, so it takes the real coordinates
            searchOverlay().mouseClicked(mouseX, mouseY, button);
            return true;
        }
        // the frame's own decoration answers presses too: same geometry as the draw, and no drawing surface
        FrameRenderContext pressCtx = new FrameRenderContext(null, bookId, "spread", "index", width, height,
                0, 0, width, height, (int) mouseX, (int) mouseY, 0f, elapsedSeconds());
        if (GuideClientApi.clickFrame(resolvedShell().frame().renderer(), pressCtx, mouseX, mouseY, button)) {
            return true;
        }
        int mx = spreadMouseX(mouseX);
        int my = spreadMouseY(mouseY);
        if (super.mouseClicked(mx, my, button)) {
            return true;
        }
        if (button == 1) {
            for (int i = 0; i < bookmarkHits.size(); i++) {
                GuidePageLayout.Rect hit = bookmarkHits.get(i);
                if (mx >= hit.x() && mx < hit.x() + hit.w() && my >= hit.y() && my < hit.y() + hit.h()) {
                    BookBookmarks.get().remove(bookId, bookmarkHitKeys.get(i));
                    ProgressFeedback.click();
                    return true;
                }
            }
            return false;
        }
        if (button != 0) {
            return false;
        }
        // Check newest (topmost, e.g. drawer & scrim) clicks first so overlays always beat underlying elements
        for (int i = clicks.size() - 1; i >= 0; i--) {
            Click click = clicks.get(i);
            if (mx >= click.x() && mx < click.x() + click.w() && my >= click.y() && my < click.y() + click.h()) {
                click.action().run();
                return true;
            }
        }
        if (isDrawerOverlayActive()) {
            chapterDrawerOpen = false;
            ProgressFeedback.click();
            return true;
        }
        if (bookTreeMode && treePress(mx, my, button)) {
            return true;
        }
        if (mx < lastTabLeft || mx >= lastTabRight || my < lastTabTop || my >= lastBookY + lastBookH) {
            close();
            return true;
        }
        return false;
    }

    /** Starts a map press: a drag pans, a still release opens the node under it. */
    private boolean treePress(int mx, int my, int button) {
        if (lastFlowPlan != null && lastFlowPlan.active()) {
            return false;
        }
        GuidePageLayout.Rect canvas = treeCanvas();
        if (button != 0 || canvas == null || !canvas.contains(mx, my)) {
            return false;
        }
        treePressed = true;
        treeDragging = false;
        treePressX = mx;
        treePressY = my;
        treeDragStart = treeCamera(canvas);
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (searchOverlay().isOpen()) {
            return true;
        }
        if (bookTreeMode && treePressed) {
            int mx = spreadMouseX(mouseX);
            int my = spreadMouseY(mouseY);
            double dx = mx - treePressX;
            double dy = my - treePressY;
            if (!treeDragging && (Math.abs(dx) > TREE_DRAG_THRESHOLD || Math.abs(dy) > TREE_DRAG_THRESHOLD)) {
                treeDragging = true;
            }
            GuidePageLayout.Rect canvas = treeCanvas();
            if (treeDragging && treeDragStart != null && canvas != null) {
                treeCamera = BookTreeLayout.clampPan(
                        new BookTreeLayout.Camera(treeDragStart.panX() - dx / treeDragStart.zoom(),
                                treeDragStart.panY() - dy / treeDragStart.zoom(), treeDragStart.zoom()),
                        treeBoxes(treeNodes()), canvas.w(), canvas.h());
                treeMoved = true;
            }
            return true;
        }
        float scale = Math.max(0.01f, spreadScale * (uiScaleRatio > 0f ? uiScaleRatio : 1f));
        return super.mouseDragged(spreadMouseX(mouseX), spreadMouseY(mouseY), button,
                dragX / scale, dragY / scale);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        // the release ends the press whatever covers it now, overlay included: no drag may outlive it
        boolean wasTreePressed = treePressed;
        boolean wasDragging = treeDragging;
        treePressed = false;
        treeDragging = false;
        if (searchOverlay().isOpen()) {
            return true;
        }
        if (bookTreeMode && wasTreePressed) {
            treeDragStart = null;
            if (!wasDragging && button == 0) {
                treeClick(spreadMouseX(mouseX), spreadMouseY(mouseY));
            }
            return true;
        }
        return super.mouseReleased(spreadMouseX(mouseX), spreadMouseY(mouseY), button);
    }

    /** A still release on the map: open the node under it (a reading book) or say it is closed (a quest book). */
    private void treeClick(int mx, int my) {
        GuidePageLayout.Rect canvas = treeCanvas();
        if (canvas == null || !canvas.contains(mx, my)) {
            return;
        }
        List<ClientModel.Node> nodes = treeNodes();
        String hit = BookTreeLayout.hitTest(treeBoxes(nodes), treeCamera(canvas), canvas.x(), canvas.y(),
                canvas.w(), canvas.h(), mx, my);
        if (hit == null) {
            return;
        }
        for (ClientModel.Node node : nodes) {
            if (!node.key.equals(hit)) {
                continue;
            }
            if (softProgressActive() || !ProgressScreen.refusesDetails(node)) {
                ClientModel.Chapter chapter = selectedChapter();
                if (chapter != null) {
                    ProgressScreen.rememberChapter(BookIndexLogic.effectiveBookId(chapter), chapter.id);
                }
                ProgressFeedback.click();
                GuidePageScreen.open(this, node.key);
            } else {
                ProgressFeedback.locked();
            }
            return;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (searchOverlay().isOpen()) {
            searchOverlay().mouseScrolled(mouseX, mouseY, deltaY);
            return true;
        }
        int mx = spreadMouseX(mouseX);
        int my = spreadMouseY(mouseY);
        if (lastDrawerPlan != null
                && mx >= lastDrawerPlan.x() && mx < lastDrawerPlan.x() + lastDrawerPlan.w()
                && my >= lastDrawerPlan.y() && my < lastDrawerPlan.y() + lastDrawerPlan.h()) {
            if (chapterDrawerMaxScroll > 0 && deltaY != 0) {
                chapterDrawerScroll = Math.max(0f, Math.min(chapterDrawerMaxScroll,
                        chapterDrawerScroll - (float) deltaY * 20f));
            }
            return true;
        }
        if (isDrawerOverlayActive()) {
            return true;
        }
        if (isBoardGalleryMode()) {
            if (galleryMaxScroll > 0 && deltaY != 0) {
                galleryScrollTarget = Math.max(0f, Math.min(galleryMaxScroll,
                        galleryScrollTarget - (float) deltaY * 26f));
                OverviewConfig.rememberScroll(bookId, selectedChapterId, galleryScrollTarget);
            }
            return true;
        }
        if (bookTreeMode) {
            if (lastFlowPlan != null && lastFlowPlan.active()) {
                return true;
            }
            GuidePageLayout.Rect canvas = treeCanvas();
            if (canvas != null && canvas.contains(mx, my) && deltaY != 0) {
                BookTreeLayout.Camera before = treeCamera(canvas);
                double factor = deltaY > 0 ? 1.15 : 1 / 1.15;
                BookTreeLayout.Camera zoomed = BookTreeLayout.zoomAt(before, canvas.w(), canvas.h(),
                        mx - canvas.x(), my - canvas.y(), factor,
                        Math.max(0.05, treeFitZoom * TREE_MIN_ZOOM_OF_FIT), TREE_MAX_ZOOM);
                treeCamera = BookTreeLayout.clampPan(zoomed, treeBoxes(treeNodes()), canvas.w(), canvas.h());
                treeMoved |= treeCamera.zoom() != before.zoom()
                        || treeCamera.panX() != before.panX() || treeCamera.panY() != before.panY();
            }
            return true;
        }
        int dir = deltaY < 0 ? 1 : deltaY > 0 ? -1 : 0;
        if (dir == 0) {
            return true;
        }
        if (indexMode) {
            flatPage += dir;
        } else if (lastRight != null && mx >= lastRight.x() && my >= lastRight.y()) {
            entryPage += dir;
        } else {
            chapterPage += dir;
        }
        return true;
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
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB && isBoardMode()
                && lastNavHeader != null && lastNavHeader.mode() == BookNavLayout.Mode.DRAWER_SWITCHER
                && tabChapters().size() >= 2 && (field == null || !field.isFocused())) {
            toggleChapterDrawer();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (isDrawerOverlayActive()) {
                chapterDrawerOpen = false;
                ProgressFeedback.click();
                return true;
            }
            closeToGame();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE && (field == null || !field.isFocused())) {
            if (canReturnToSpreadIndex()) {
                ProgressFeedback.click();
                setBookTreeView(false);
            } else {
                close();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
    public void removed() {
        super.removed();
        // restored whatever a suspension says: the next guide screen re-applies its own look in init()
        Ui.applyBookLook((ClientModel.BookMeta) null);
        ProgressFeedback.setClickSoundOverride(null);
        PendingToasts.flushIfNotSuspended(() -> {
            QuestToast.flushPending();
            ExperienceToast.flushPending();
            RewardToast.flushPending();
        });
    }
}
