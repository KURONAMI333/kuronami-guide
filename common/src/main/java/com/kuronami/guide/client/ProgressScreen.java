package com.kuronami.guide.client;

import com.kuronami.guide.api.client.BookScreenFactory;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.client.edit.GridSnap;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.giver.GiverOpen;
import com.kuronami.guide.giver.GiverTarget;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.progress.ProgressRules.State;
import com.kuronami.guide.team.TeamView;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The progression screen (layout of the accepted v12-v14 design mocks).
 * <ul>
 *   <li>It opens on a chapter: the "Now" overview was dropped on 2026-10-20 (the player: all of it was wrong).</li>
 *   <li>A chapter gives the tree the whole screen. The chapter list becomes a rail that opens on hover; node details
 *       slide in from the right only while a node is selected; zoom buttons and the minimap sit bottom-right.</li>
 * </ul>
 * State is a filled surface: yellow = one click to claim or unlock, green = done, a yellow fill from the bottom =
 * progress. Everything is drawn in GUI units with the vanilla font, so it follows the player's GUI scale.
 */
public class ProgressScreen extends Screen {

    /**
     * The scrim over the blurred world: even, and light enough that a closed node and a closed line still read a step
     * above it (2026-10-17, picked from renders of the same 196-quest chapter at five grounds: the old near-black left
     * the zoomed-out map almost black). Since 2026-10-18 it is Discord's main surface (see {@link Ui}).
     */
    private static int SCRIM = Ui.GROUND_SCRIM;
    /** What a node the search does not match wears, so it sinks into the ground instead of going dark. */
    private static int SINK = 0xC0000000 | (Ui.GROUND & 0xFFFFFF);

    static final int UNIT = 24;      // GUI px per grid unit (FTB Quests positions)
    static final int NODE = 20;      // GUI px of a size-1 node
    /** Height of a flat control (the search field, the zoom buttons). */
    private static final int BTN = 28;
    /** Side of the title row's icon buttons (pin, search) and glyphs inside them. */
    private static final int TITLE_BTN = BTN - 8;
    private static final int TITLE_GLYPH = 10;
    /** Width of the quest search field that takes the title's place in the title row. */
    private static final int SEARCH_FIELD_W = 160;
    /** Height of the search field's EditBox; its box is drawn taller around it. */
    private static final int EDIT_H = 9;
    /** The smallest zoom a chapter opens at: a size-1 tile is 9 GUI px, still a readable icon. */
    private static final float FIT_MIN = 0.45f;
    private static final float FAR = 0.6f;   // below this zoom, optional outlines are left out (icons stay)
    private static final float OVERLAY_Z = Tiles.OVERLAY_Z;

    /** Per-chapter camera, kept for the session (players asked for the position to be remembered). */
    private static final Map<String, float[]> VIEWS = new HashMap<>();
    /**
     * The chapter the player left open, by its own id, and per book (2026-12: several MODs' guides share the
     * screen). A plain index broke as soon as another MOD added chapters before ours, so the id is the truth and
     * the index is looked up fresh.
     */
    private static String lastChapterKey;
    private static final Map<String, String> lastChapterByBook = new HashMap<>();

    /** The chapter the player looked at last, for the HUD's auto-pin (2026-10-22). */
    static String currentChapterId() {
        return lastChapterKey;
    }

    /** Called on logout so another server starts with fresh cameras. */
    public static void clearViews() {
        VIEWS.clear();
        lastChapterKey = null;
        lastChapterByBook.clear();
        query = "";
        ChapterRail.filter = "";
    }

    // ------------------------------------------------------------------ search (EXTERNAL_REFERENCES 1-1)

    /** The search text, kept while the game runs so reopening the screen keeps the search. */
    private static String query = "";
    private net.minecraft.client.gui.components.EditBox searchBox;
    /** The full-text search over every page (Ctrl+K); it is built when it is first needed and lives as long as the screen. */
    private GuideSearchOverlay fullSearch;
    private String matchedFor;
    private ClientModel matchedModel;
    /** Visible nodes matching the search, in chapter order, and the count per chapter. */
    private final List<String> matches = new ArrayList<>();
    private final java.util.Set<String> matchSet = new java.util.HashSet<>();
    private final Map<String, Integer> matchCount = new HashMap<>();
    private int matchCursor = -1;
    /** The quest search field's hit area (x, y, w, h), set every frame by {@link #renderHeader}. */
    private int[] searchRect = new int[4];
    /** The quest search field's clear cross, drawn only while it has text; width 0 means it is not there. */
    private int[] searchClearRect = new int[4];
    /**
     * Chapter decorations (FTB Quests' chapter images) name a texture from the pack they came from, so a pack used
     * without that pack's resource pack draws the magenta "missing texture" across the map. Record what this client
     * can actually load. This is worked out once per screen and dropped in {@link #init()}, which a resource reload
     * calls again for the screen it finds open, so a texture that arrives with a resource pack is picked up then.
     */
    private static final Map<ResourceLocation, Boolean> imageCache = new HashMap<>();
    private static boolean tourResting;
    /** Dev tour only: a pointer in GUI pixels, so a hover and its tooltip can be in a photo without moving the mouse. */
    private static Double tourPointerX;
    private static Double tourPointerY;

    @Override
    protected void init() {
        // a hop that was refused never left its screen, so its suspension would otherwise linger and swallow
        // the flush of the next real close; opening a book screen settles it (the hop's own removed() ran first)
        PendingToasts.clearSuspend();
        Ui.textScale = ClientConfig.textScale();
        if (chapterIndex < 0) {
            chapterIndex = indexOfChapter(lastChapterKey);
        }
        // a resource reload calls init on the open screen: shapes a pack replaced are measured again (only then, not on
        // every resize or return from another screen)
        Tiles.reloadIfPacksChanged();
        imageCache.clear();
        searchBox = new net.minecraft.client.gui.components.EditBox(font, 0, 8, 120 - 2 * Ui.S2, EDIT_H, Component.translatable("screen.kuronami_guide.search"));
        // drawn as one of the screen's flat controls (renderHeader), not vanilla's black box with a grey border
        searchBox.setBordered(false);
        searchBox.setHint(Component.translatable("screen.kuronami_guide.search").withStyle(net.minecraft.ChatFormatting.GRAY));
        searchBox.setMaxLength(64);
        searchBox.setValue(query);
        searchBox.setResponder(v -> {
            query = v;
            matchCursor = -1;
        });
        // input only: drawn by render() above the scrim
        addWidget(searchBox);
        addWidget(rail.initFilterBox(font));
        if (pendingGoTo != null && model() != null) {
            goTo(pendingGoTo, false);
            pendingGoTo = null;
        }
        if (model() != null) {
            if (pendingRail) {
                rail.setOnly(true);
                pendingRail = false;
            } else if (pendingChapter != null) {
                openChapter(pendingChapter);
                pendingChapter = null;
            }
        }
        ClientModel currentModel = model();
        ClientModel.Chapter current = chapter();
        Ui.applyBookLook(currentModel == null || current == null ? null
                : currentModel.bookMeta(BookIndexLogic.effectiveBookId(current)));
    }

    /** A live bundle change: rebuild the widgets and the search cache, keeping the chapter and the picked quest. */
    void onHotReload() {
        matchedFor = null;
        rebuildWidgets();
        ClientModel m = model();
        if (selected != null && (m == null || !m.nodesByKey.containsKey(selected))) {
            selected = null;
        }
    }

    /**
     * Opens the book where the player left it. The team's lock (FTB Quests' {@code locked}) refuses only opening: a
     * book already on screen keeps working, as progress keeps counting on the server.
     */
    public static void open() {
        open(false);
    }

    /**
     * The same, with {@code holdingBook} set when the player opened it through a guide book item: then even a book
     * that says {@code open_without_book: false} may open, because the player is carrying one.
     */
    static void open(boolean holdingBook) {
        if (refused()) {
            return;
        }
        query = "";
        ClientModel m = ClientProgress.model();
        if (!holdingBook) {
            List<BookIndexLogic.VisibleBook> openable = m == null ? List.of() : BookIndexLogic.openableBooks(m);
            // the key and the inventory button open no book that asked not to open without its item
            if (openable.size() >= 2) {
                String chosen = pickInitialBookForOpenMode(m, openable);
                if (chosen != null) {
                    openOnlyBook(m, chosen);
                    return;
                }
                PendingToasts.suspendOnce();
                ProgressFeedback.click();
                net.minecraft.client.Minecraft.getInstance().setScreen(new BookLibraryScreen(null, true));
                return;
            }
            if (openable.isEmpty() && m != null) {
                return;
            }
            if (openable.size() == 1) {
                // exactly one book may open without its item: go straight into that book, scoped to it, so no
                // chapter of another book (one that asked not to open this way) is ever reachable from here
                openOnlyBook(m, openable.get(0).bookId());
                return;
            }
        }
        // a book whose index is a spread or a flat list opens on its index, at the chapter the player left open
        String last = currentChapterId();
        ClientModel.Chapter chapter = last == null || m == null ? null
                : m.chapters.stream().filter(c -> c.id.equals(last)).findFirst().orElse(null);
        if (holdingBook && m != null) {
            if (chapter != null) {
                String rememberedBook = BookIndexLogic.effectiveBookId(chapter);
                if (rememberedBook != null && BookIndexLogic.allowsBookItem(m, rememberedBook)) {
                    openBook(rememberedBook);
                    return;
                }
                chapter = null;
            }
            List<BookIndexLogic.VisibleBook> visible = BookIndexLogic.visibleBooks(m);
            List<BookIndexLogic.VisibleBook> itemBooks = BookIndexLogic.itemOpenableBooks(visible, m::bookMeta);
            if (itemBooks.size() == 1) {
                openBook(itemBooks.get(0).bookId());
                return;
            }
            if (itemBooks.isEmpty() && !visible.isEmpty()) {
                return;
            }
        }
        if (chapter != null) {
            String chapterBook = BookIndexLogic.effectiveBookId(chapter);
            if (chapterBook != null && openBookRoute(null, m, chapterBook, chapter, false, false)) {
                return;
            }
        }
        ProgressFeedback.click();
        net.minecraft.client.Minecraft.getInstance().setScreen(new ProgressScreen());
    }

    /** Opens the one book that may open without its item, at the chapter it was left on (else its first). */
    private static void openOnlyBook(ClientModel m, String bookId) {
        List<ClientModel.Chapter> chapters = BookIndexLogic.chaptersOf(m, bookId, null);
        if (chapters.isEmpty()) {
            ProgressFeedback.click();
            net.minecraft.client.Minecraft.getInstance().setScreen(new ProgressScreen());
            return;
        }
        String remembered = rememberedChapter(bookId);
        ClientModel.Chapter entry = chapters.get(0);
        for (ClientModel.Chapter chapter : chapters) {
            if (chapter.id.equals(remembered)) {
                entry = chapter;
                break;
            }
        }
        String wanted = BookIndexLogic.effectiveBookId(entry);
        if (!openBookRoute(null, m, wanted, entry, true, true)) {
            openTree(wanted, entry.id);
        }
    }

    /**
     * Unified book-screen router shared across {@link #open(boolean)}, {@link #openOnlyBook}, {@link #openBook},
     * and {@link #openChapterAt}. Respects {@link BookIndexLogic#resolveBookRoute} so custom screen, canvas,
     * {@code scroll}, {@code sidebar}, {@code split}, and {@code overview}/index shells behave identically from
     * every entry point. Returns {@code true} if a dedicated screen was opened; {@code false} if the caller
     * should fall through to the classic quest-tree screen.
     */
    private static boolean openBookRoute(@Nullable Screen parent, ClientModel m, String bookId,
                                         ClientModel.Chapter entry, boolean allowSplit, boolean recordHistory) {
        ClientModel.BookMeta meta = m.bookMeta(bookId);
        BookShell shell = meta == null ? BookShell.EMPTY
                : meta.shell().resolved(net.minecraft.client.Minecraft.getInstance().getResourceManager());
        boolean canvas = CanvasBookScreen.isCanvas(meta, shell);
        boolean split = allowSplit && meta != null
                && ("split".equals(meta.pageLayout()) || "split".equals(shell.frame().layout()));
        String indexLayout = BookIndexLogic.indexLayoutOf(m, bookId);
        BookIndexLogic.BookRoute route = BookIndexLogic.resolveBookRoute(
                shell.screen(), canvas, shell.style(), split, indexLayout);

        if (route == BookIndexLogic.BookRoute.CUSTOM_SCREEN) {
            PendingToasts.suspendOnce();
            java.util.Optional<net.minecraft.client.gui.screens.Screen> bookScreen = GuideClientApi.createBookScreen(
                    shell.screen(), new BookScreenFactory.Context(parent, bookId, entry.id, null));
            if (bookScreen.isPresent()) {
                if (recordHistory) {
                    BookOpenHistory.get().recordOpen(bookId);
                }
                net.minecraft.client.Minecraft.getInstance().setScreen(bookScreen.get());
                return true;
            }
            // Fall back cleanly if the named custom factory is not registered
            route = BookIndexLogic.resolveBookRoute(null, canvas, shell.style(), split, indexLayout);
        }
        if (route == BookIndexLogic.BookRoute.CANVAS) {
            PendingToasts.suspendOnce();
            if (CanvasBookScreen.openIfCanvas(parent, bookId, entry.id, null)) {
                if (recordHistory) {
                    BookOpenHistory.get().recordOpen(bookId);
                }
                return true;
            }
            route = BookIndexLogic.resolveBookRoute(null, false, shell.style(), split, indexLayout);
        }
        if (route == BookIndexLogic.BookRoute.SCROLL) {
            PendingToasts.suspendOnce();
            if (recordHistory) {
                BookOpenHistory.get().recordOpen(bookId);
            }
            ScrollBookScreen.open(parent, bookId, entry.id, null);
            return true;
        }
        if (route == BookIndexLogic.BookRoute.SIDEBAR) {
            PendingToasts.suspendOnce();
            if (recordHistory) {
                BookOpenHistory.get().recordOpen(bookId);
            }
            SidebarBookScreen.open(parent, bookId, entry.id, null);
            return true;
        }
        if (route == BookIndexLogic.BookRoute.SPLIT) {
            String first = firstDisplayableNode(m, entry, bookId);
            if (first != null) {
                PendingToasts.suspendOnce();
                if (recordHistory) {
                    BookOpenHistory.get().recordOpen(bookId);
                }
                GuidePageScreen.open(parent, first);
                return true;
            }
        }
        if (route == BookIndexLogic.BookRoute.SPREAD_INDEX) {
            PendingToasts.suspendOnce();
            boolean softNullChapter = parent == null && meta != null && meta.softProgress();
            BookSpreadIndexScreen.open(parent, bookId, softNullChapter ? null : entry.id);
            return true;
        }
        return false;
    }

    /** The same gate for every route in, including the guide page opened from a description or the G key. */
    static boolean refused() {
        return GuideGate.refuse(ProgressScreen::refuseDisabled, ProgressScreen::refuseLocked);
    }

    /**
     * Opens one book at its first visible chapter: on its index when the book's form is an index, else on the
     * tree. With no book named, several visible books open the library; one book (or none) opens as {@link #open}
     * always has. This is the guide book item's way in.
     */
    public static void openBook(String bookId) {
        ClientModel m = ClientProgress.model();
        if (bookId == null || bookId.isEmpty()) {
            List<BookIndexLogic.VisibleBook> visible = m == null ? List.of() : BookIndexLogic.visibleBooks(m);
            List<BookIndexLogic.VisibleBook> itemBooks = BookIndexLogic.itemOpenableBooks(visible,
                    id -> m == null ? null : m.bookMeta(id));
            if (itemBooks.size() >= 2) {
                if (refused()) {
                    return;
                }
                String chosen = pickInitialBookForOpenMode(m, itemBooks);
                if (chosen != null) {
                    openBook(chosen);
                    return;
                }
                PendingToasts.suspendOnce();
                ProgressFeedback.click();
                net.minecraft.client.Minecraft.getInstance().setScreen(new BookLibraryScreen(null));
                return;
            }
            if (itemBooks.size() == 1) {
                openBook(itemBooks.get(0).bookId());
                return;
            }
            if (itemBooks.isEmpty() && !visible.isEmpty()) {
                return;
            }
            // the player holds the book item, so even a book that asked not to open without it may open here
            open(true);
            return;
        }
        if (m == null || refused()) {
            return;
        }
        java.util.List<ClientModel.Chapter> chapters = BookIndexLogic.chaptersOf(m, bookId, null);
        if (chapters.isEmpty()) {
            open(true);
            return;
        }
        // come back to the chapter this book was left on, else its first
        String remembered = rememberedChapter(bookId);
        ClientModel.Chapter entry = chapters.get(0);
        for (ClientModel.Chapter chapter : chapters) {
            if (chapter.id.equals(remembered)) {
                entry = chapter;
                break;
            }
        }
        String wanted = BookIndexLogic.effectiveBookId(entry);
        if (!openBookRoute(null, m, wanted, entry, true, true)) {
            BookOpenHistory.get().recordOpen(wanted);
            openTree(wanted, entry.id);
        }
    }

    @Nullable
    private static String pickInitialBookForOpenMode(@Nullable ClientModel m,
                                                     List<BookIndexLogic.VisibleBook> candidates) {
        if (m == null || candidates == null || candidates.isEmpty()) {
            return null;
        }
        List<String> ids = new ArrayList<>(candidates.size());
        String featuredId = null;
        for (BookIndexLogic.VisibleBook b : candidates) {
            ids.add(b.bookId());
            if (featuredId == null) {
                ClientModel.BookMeta meta = m.bookMeta(b.bookId());
                if (meta != null && meta.isFeatured()) {
                    featuredId = b.bookId();
                }
            }
        }
        return BookOpenHistory.selectInitialBook(m.librarySettings().openMode(),
                BookOpenHistory.get().lastBookId(), ids, featuredId);
    }

    /**
     * Opens the book library (or the only book when the pack has just one), with the same refusals as every other
     * route in. The screens' own library button and the public data view both land here.
     */
    public static void openLibrary() {
        ClientModel m = ClientProgress.model();
        if (m == null || refused()) {
            return;
        }
        if (BookIndexLogic.itemOpenableBooks(BookIndexLogic.visibleBooks(m), m::bookMeta).size() < 2) {
            open(true);
            return;
        }
        PendingToasts.suspendOnce();
        ProgressFeedback.click();
        net.minecraft.client.Minecraft.getInstance().setScreen(new BookLibraryScreen(null));
    }

    /** The first visible node of a chapter, else of the book, for a book that opens straight on a page. */
    @Nullable
    private static String firstDisplayableNode(ClientModel m, ClientModel.Chapter entry, String bookId) {
        for (ClientModel.Node node : entry.nodes.values()) {
            if (ClientProgress.visible(node.key)) {
                return node.key;
            }
        }
        for (ClientModel.Chapter chapter : BookIndexLogic.chaptersOf(m, bookId, entry.id)) {
            for (ClientModel.Node node : chapter.nodes.values()) {
                if (ClientProgress.visible(node.key)) {
                    return node.key;
                }
            }
        }
        return null;
    }

    /** {@code disable_gui}: the pack turned the book off; every route in (item, key, sidebar) stays closed. */
    static boolean refuseDisabled() {
        ClientModel m = ClientProgress.model();
        return m != null && m.file.disableGui;
    }

    /** Tells the player the book is closed, with the same toast and sound everywhere it is refused. */
    static boolean refuseLocked() {
        if (!ClientProgress.bookLocked()) {
            return false;
        }
        ClientModel m = ClientProgress.model();
        String own = m == null ? "" : m.file.lockMessage;
        NoticeToast.show("lock", own.isBlank()
                ? net.minecraft.network.chat.Component.translatable("screen.kuronami_guide.book_locked")
                : ClientModel.parseText(own));
        ProgressFeedback.locked();
        return true;
    }

    /** Opens the screen on one quest (the open key over an item that a quest wants). */
    public static void openAt(String key) {
        openAt(key, true);
    }

    static void openAt(String key, boolean sound) {
        if (refused()) {
            return;
        }
        ProgressScreen screen = new ProgressScreen();
        screen.pendingGoTo = key;
        query = "";
        if (sound) {
            ProgressFeedback.click();
        }
        net.minecraft.client.Minecraft.getInstance().setScreen(screen);
    }

    /** Opens one book at a specific chapter id, verifying the chapter belongs to {@code bookId} when given. */
    public static void openBookAtChapter(@Nullable String bookId, String chapterId) {
        if (refused()) {
            return;
        }
        ClientModel m = ClientProgress.model();
        if (m == null) {
            openBook(bookId);
            return;
        }
        String cleanBook = bookId == null || bookId.isBlank() ? null : bookId.strip();
        String cleanChapter = chapterId == null || chapterId.isBlank() ? null : chapterId.strip();
        if (cleanChapter == null) {
            openBook(cleanBook);
            return;
        }
        ClientModel.Chapter found = null;
        for (ClientModel.Chapter ch : m.chapters) {
            if (cleanChapter.equals(ch.id)
                    && (cleanBook == null || cleanBook.equals(BookIndexLogic.effectiveBookId(ch)))) {
                found = ch;
                break;
            }
        }
        if (found != null) {
            String targetBook = BookIndexLogic.effectiveBookId(found);
            if (targetBook != null && openBookRoute(null, m, targetBook, found, false, true)) {
                return;
            }
            openTree(targetBook, found.id);
            return;
        }
        if (cleanBook != null) {
            openBook(cleanBook);
        } else {
            openChapterAt(cleanChapter);
        }
    }

    /** Opens the screen on one chapter's map (a guide page's breadcrumb). */
    public static void openChapterAt(String chapterId) {
        openChapterAt(null, chapterId);
    }

    /** Opens the screen on one chapter's map, keeping the page the breadcrumb was pressed on behind it. */
    public static void openChapterAt(Screen parent, String chapterId) {
        if (refused()) {
            return;
        }
        // in a spread, flat-list, scroll, or sidebar book the chapter opens in its book shell, not on the tree
        ClientModel m = ClientProgress.model();
        ClientModel.Chapter chapter = m == null ? null
                : m.chapters.stream().filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
        if (chapter != null) {
            String chapterBook = BookIndexLogic.effectiveBookId(chapter);
            if (chapterBook != null && openBookRoute(parent, m, chapterBook, chapter, false, false)) {
                return;
            }
        }
        // only a hop that actually leaves suspends: the page we leave must not flush its queued toasts, and a
        // refusal above leaves none behind
        PendingToasts.suspendOnce();
        ProgressScreen screen = new ProgressScreen();
        screen.pendingChapter = chapterId;
        query = "";
        ProgressFeedback.click();
        net.minecraft.client.Minecraft.getInstance().setScreen(screen);
    }

    /**
     * Opens the tree on one book's chapter (the spread index's tree switch). The book's own index form never
     * reroutes this: it is the explicit way out of the index onto the map.
     */
    public static void openTree(String bookId, String chapterId) {
        if (refused()) {
            return;
        }
        PendingToasts.suspendOnce();
        ProgressScreen screen = new ProgressScreen();
        screen.pendingChapter = chapterId;
        screen.scopedBookId = bookId;
        query = "";
        ProgressFeedback.click();
        net.minecraft.client.Minecraft.getInstance().setScreen(screen);
    }

    /** Opens the tree on one quest (a spread page's tree switch); the explicit map route, never rerouted. */
    public static void openTreeAt(String nodeKey) {
        if (refused()) {
            return;
        }
        PendingToasts.suspendOnce();
        ProgressScreen screen = new ProgressScreen();
        screen.pendingGoTo = nodeKey;
        query = "";
        ProgressFeedback.click();
        net.minecraft.client.Minecraft.getInstance().setScreen(screen);
    }

    /**
     * Opens a target the server sent for a quest giver or quest block (2026-10-22, G3). The player's own view decides
     * what may be shown: a hidden quest or chapter stays hidden, and a locked chapter opens at the chapter list with
     * its hint instead of its map.
     */
    public static void openTarget(String encoded) {
        if (refuseLocked()) {
            return;
        }
        // an admin-forced open carries the direct prefix and bypasses the sign switch (GiverService.openUngated)
        boolean direct = encoded != null && encoded.startsWith("direct|");
        GiverTarget target = GiverTarget.decode(direct ? encoded.substring("direct|".length()) : encoded);
        ClientModel m = ClientProgress.model();
        if (target == null || m == null) {
            return;
        }
        ClientModel.Chapter chapter = target.chapter()
                ? m.chapters.stream().filter(c -> c.id.equals(target.id())).findFirst().orElse(null)
                : m.chapterOf.get(target.id());
        if (chapter == null) {
            return;
        }
        boolean visible = !target.chapter() && ClientProgress.visible(target.id());
        // a spread or flat-list book opens on its index at this chapter; a node target whose details may be
        // shown opens its page directly instead of stopping at the index
        String bookId = BookIndexLogic.effectiveBookId(chapter);
        ClientModel.BookMeta bookMeta = bookId == null ? null : m.bookMeta(bookId);
        BookShell bookShell = bookMeta == null ? BookShell.EMPTY
                : bookMeta.shell().resolved(net.minecraft.client.Minecraft.getInstance().getResourceManager());
        boolean indexed = BookIndexLogic.indexLayoutOf(m, bookId) != null
                || "scroll".equals(bookShell.style()) || "sidebar".equals(bookShell.style())
                || CanvasBookScreen.isCanvas(bookMeta, bookShell);
        // a book that turned its givers off ({@code features.sign}) shows nothing for a giver click
        ClientModel.BookFeatures features = target.chapter()
                ? m.featuresForChapter(chapter) : m.featuresForNode(target.id());
        switch (GiverOpen.mode(target, ClientProgress.chapterAlwaysHidden(chapter.id),
                !ClientProgress.chapterLocked(chapter.id), visible, direct || features.sign())) {
            case NODE -> {
                if (indexed) {
                    ClientModel.Node n = m.nodesByKey.get(target.id());
                    boolean soft = bookMeta != null && bookMeta.softProgress();
                    if (n != null && (soft || !refusesDetails(n))) {
                        GuidePageScreen.open(null, target.id());
                    } else if (!openBookRoute(null, m, bookId, chapter, false, false)) {
                        BookSpreadIndexScreen.open(null, bookId, chapter.id);
                    }
                } else {
                    openAt(target.id());
                }
            }
            case CHAPTER -> {
                if (indexed) {
                    if (!openBookRoute(null, m, bookId, chapter, false, false)) {
                        BookSpreadIndexScreen.open(null, bookId, chapter.id);
                    }
                } else {
                    ProgressScreen screen = new ProgressScreen();
                    screen.pendingChapter = chapter.id;
                    query = "";
                    ProgressFeedback.click();
                    net.minecraft.client.Minecraft.getInstance().setScreen(screen);
                }
            }
            case RAIL -> openRail();
            case NONE -> ProgressFeedback.locked();
        }
    }

    /** Opens the book at the chapter list only, for a giver whose chapter is not open yet. */
    public static void openRail() {
        if (refused()) {
            return;
        }
        ProgressScreen screen = new ProgressScreen();
        screen.pendingRail = true;
        query = "";
        ProgressFeedback.click();
        net.minecraft.client.Minecraft.getInstance().setScreen(screen);
    }

    /** Selects the chapter a giver named, or shows the rail with that chapter's hint when it is locked. */
    private void openChapter(String id) {
        ClientModel m = model();
        if (m == null) {
            return;
        }
        for (int i = 0; i < m.chapters.size(); i++) {
            if (!m.chapters.get(i).id.equals(id)) {
                continue;
            }
            if (ClientProgress.chapterLocked(id)) {
                rail.setOnly(true);
            } else {
                select(i);
                focusAutofocus(m.chapters.get(i));
            }
            return;
        }
    }

    /** FTB Quests' chapter {@code autofocus_id}: opening the chapter centres the map on that node. */
    private void focusAutofocus(ClientModel.Chapter ch) {
        if (ch == null || ch.autofocus.isBlank()) {
            return;
        }
        ClientModel.Node n = ch.nodes.get(ch.autofocus);
        if (n == null || !ClientProgress.visible(n.key)) {
            return;
        }
        float[] v = view(ch);
        float z = v[2];
        v[0] = (float) ((width - cardWidthNow()) / 2.0 - n.x * UNIT * z);
        v[1] = (float) (height / 2.0 - n.y * UNIT * z);
    }

    private boolean searching() {
        return !query.isBlank();
    }

    /** Titles, task and reward names, and the description's flat body text, in the player's language, case-insensitive. */
    private void refreshMatches(ClientModel m) {
        if (query.equals(matchedFor) && m == matchedModel && cachedFor == matchedProgress) {
            return;
        }
        matchedFor = query;
        matchedModel = m;
        matchedProgress = cachedFor;
        matches.clear();
        matchSet.clear();
        matchCount.clear();
        if (!searching()) {
            return;
        }
        GuideSearch.Query parsed = GuideSearch.parseQuery(query);
        for (ClientModel.Chapter c : m.chapters) {
            if (ClientProgress.chapterHidden(c.id)) {
                continue;
            }
            for (ClientModel.Node n : c.nodes.values()) {
                if (ClientProgress.visible(n.key) && nodeMatches(n, parsed)) {
                    matches.add(n.key);
                    matchSet.add(n.key);
                    matchCount.merge(c.id, 1, Integer::sum);
                }
            }
        }
    }

    private Object matchedProgress;

    // ------------------------------------------------------------------ path to the selected node (EXTERNAL_REFERENCES 1-2)

    private PathFinder.Path path = PathFinder.Path.NONE;
    private String hoverPathKey;
    private long hoverPathRevision = Long.MIN_VALUE;
    private Set<String> hoverPathNodes = Set.of();
    private java.util.Set<String> pathSet = java.util.Set.of();
    private String pathFor;
    private String pathKey;

    private PathFinder.Path path() {
        if (selected == null || ClientProgress.rules() == null) {
            return PathFinder.Path.NONE;
        }
        String key = CacheKey.of(selected, ClientProgress.view());
        if (!selected.equals(pathFor) || !key.equals(pathKey)) {
            pathFor = selected;
            pathKey = key;
            path = PathFinder.find(ClientProgress.rules(), ClientProgress.view(), selected);
            pathSet = new java.util.HashSet<>(path.nodes());
        }
        return path;
    }

    /**
     * What hovering a quest says (FTB Quests' {@code QuestButton.addMouseOverText}, 2026-10-20): the title and its
     * subtitle, then only the lines that apply -- progress, optional, repeat count, a pick-one choice, the exclusive
     * mark, or why it cannot start. No sentence is added when there is nothing to say.
     */
    private List<Component> nodeTooltip(ClientModel.Node n) {
        List<Component> tip = new ArrayList<>();
        tip.add(n.title);
        if (n.subtitle != null) {
            // the subtitle one step under the title, the same grey the details sheet uses
            tip.add(n.subtitle);
        }
        State s = ClientProgress.state(n.key);
        if (s == State.PROGRESS) {
            int pct = (int) Math.floor(ClientProgress.fraction(n.key) * 100);
            if (pct > 0) {
                tip.add(Component.literal(pct + "%"));
            }
        }
        if (n.optional) {
            tip.add(Component.translatable("screen.kuronami_guide.optional"));
        }
        if (n.repeatable) {
            int done = ClientProgress.completions(n.key);
            tip.add(done > 0
                    ? Component.translatable("screen.kuronami_guide.can_repeat_count", done)
                    : Component.translatable("screen.kuronami_guide.can_repeat"));
        }
        if (!n.choice.isEmpty()) {
            tip.add(Component.translatable("screen.kuronami_guide.choose"));
        }
        if (n.exclusive) {
            tip.add(Component.translatable("screen.kuronami_guide.exclusive"));
        }
        if (s == State.LOCKED) {
            List<String> missing = new ArrayList<>();
            for (String req : n.requireKeys) {
                if (!ClientProgress.progress().completed.contains(req)) {
                    ClientModel.Node r = model().nodesByKey.get(req);
                    missing.add(r != null && ClientProgress.visible(req)
                            ? r.title.getString() : Component.translatable("screen.kuronami_guide.unknown").getString());
                }
            }
            if (!missing.isEmpty()) {
                tip.add(Component.translatable("screen.kuronami_guide.needs_list",
                        String.join(", ", missing.subList(0, Math.min(4, missing.size())))));
            } else {
                tip.add(Component.translatable("screen.kuronami_guide.locked"));
            }
        } else if (s == State.EXCLUDED) {
            tip.add(Component.translatable("screen.kuronami_guide.excluded"));
        }
        return tip;
    }

    private static boolean nodeMatches(ClientModel.Node n, GuideSearch.Query parsed) {
        return parsed.matches(n.searchText());
    }

    /** Enter: the next match (in the open chapter first, then across chapters), centred and selected. */
    private void nextMatch() {
        if (matches.isEmpty()) {
            return;
        }
        ClientModel.Chapter ch = chapter();
        int start = matchCursor;
        for (int step = 1; step <= matches.size(); step++) {
            int i = (start + step) % matches.size();
            String key = matches.get(i);
            if (ch == null || model().chapterOf.get(key) == ch || step == matches.size()) {
                matchCursor = i;
                goTo(key);
                return;
            }
        }
        matchCursor = (start + 1) % matches.size();
        goTo(matches.get(matchCursor));
    }

    private record Button(int x, int y, int w, int h, Runnable run) {
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }


    private int chapterIndex = -1;
    /** When a book was opened by id, the rail keeps to that book's chapters; null shows every book. */
    private String scopedBookId;
    /** Selected node, global key. */
    private String selected;
    /** What the short card reports back: its clicks join this screen's list, and its page opens from here. */
    private final NodeQuickCard.Host cardHost = new NodeQuickCard.Host() {
        @Override
        public void click(int x, int y, int w, int h, Runnable run) {
            buttons.add(new Button(x, y, w, h, run));
        }

        @Override
        public void hover(ItemStack stack) {
            hoverStack = stack;
        }

        @Override
        public void hoverTip(List<Component> tip) {
            pendingTip = tip;
        }

        @Override
        public void goTo(String key) {
            ProgressScreen.this.goTo(key);
        }

        @Override
        public void claimed(String key) {
            flashes.put(key, Util.getMillis());
        }

        @Override
        public void close() {
            selected = null;
        }

        @Override
        public void openPage(String key) {
            GuidePageScreen.open(ProgressScreen.this, key);
        }

        @Override
        public void openGuide(String page) {
            // a web guide asks through the vanilla confirm screen first; that hop must not flush the queued toasts
            if (page != null && (page.trim().startsWith("http://") || page.trim().startsWith("https://"))) {
                PendingToasts.suspendOnce();
            }
            GuidePages.open(ProgressScreen.this, page);
        }

        @Override
        public int unlockPathHeight(ClientModel.Node n, ClientModel.Chapter ch) {
            return unlockPathHeightOf(n, ch);
        }

        @Override
        public void drawUnlockPath(GuiGraphics g, ClientModel.Node n, ClientModel.Chapter ch, int x, int y, int w,
                                   int mouseX, int mouseY, int clipTop, int clipBottom) {
            drawUnlockPathRow(g, n, ch, x, y, w, mouseX, mouseY, clipTop, clipBottom);
        }
    };
    /** The short detail card for the selected quest; the old full-height sheet is gone. */
    private final NodeQuickCard quickCard = new NodeQuickCard(cardHost);
    /** What the chapter rail asks of this screen (see {@link ChapterRail}). */
    private final ChapterRail.Host railHost = new ChapterRail.Host() {
        @Override
        public ClientModel model() {
            return ProgressScreen.this.model();
        }

        @Override
        public List<ClientModel.Chapter> chapters() {
            return chaptersInScope();
        }

        @Override
        public int chapterIndex() {
            return chapterIndex;
        }

        @Override
        public boolean searching() {
            return ProgressScreen.this.searching();
        }

        @Override
        public int matchHits(String chapterId) {
            return matchCount.getOrDefault(chapterId, 0);
        }

        @Override
        public void selectChapter(int index) {
            ProgressScreen.this.select(index);
        }

        @Override
        public void addButton(int x, int y, int w, int h, Runnable run) {
            buttons.add(new Button(x, y, w, h, run));
        }

        @Override
        public String trim(String s, int w) {
            return ProgressScreen.this.trim(s, w);
        }

        @Override
        public net.minecraft.client.gui.Font font() {
            return font;
        }

        @Override
        public ProgressScreen screen() {
            return ProgressScreen.this;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public boolean tourRailOpen() {
            return tourRailOpen;
        }

        @Override
        public void blurSearchBox() {
            if (searchBox != null) {
                searchBox.setFocused(false);
            }
        }

        @Override
        public void focusFilterBox() {
            var box = rail.filterBox();
            if (box != null) {
                ProgressScreen.this.setFocused(box);
                box.setFocused(true);
            }
        }
    };
    /** The chapter rail: the list on the left edge, its filter, scroll and slide. */
    private final ChapterRail rail = new ChapterRail(railHost);
    /** What the editor overlay asks of this screen (see {@link ProgressEditorOverlay}). */
    private final ProgressEditorOverlay.Host editorHost = new ProgressEditorOverlay.Host() {
        @Override
        public ClientModel model() {
            return ProgressScreen.this.model();
        }

        @Override
        public ClientModel.Chapter chapter() {
            return ProgressScreen.this.chapter();
        }

        @Override
        public float[] view(ClientModel.Chapter ch) {
            return ProgressScreen.this.view(ch);
        }

        @Override
        public boolean overMap(double mx, double my) {
            return ProgressScreen.this.overMap(mx, my);
        }

        @Override
        public ProgressScreen screen() {
            return ProgressScreen.this;
        }

        @Override
        public void clearSelectedNode() {
            selected = null;
        }

        @Override
        public net.minecraft.client.gui.Font font() {
            return font;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public int lastMouseX() {
            return lastMouseX;
        }

        @Override
        public int lastMouseY() {
            return lastMouseY;
        }
    };
    /** The editor overlay: selection, drags, menus, notices and the screens they open. */
    private final ProgressEditorOverlay editor = new ProgressEditorOverlay(editorHost);
    private float cardT;
    /** The node the short card shows last, so it can slide back out after the selection clears. */
    private String cardNodeKey;
    /** A plain click on a node and when, for the double click that opens its page outside edit mode. */
    private String pageClickKey;
    private long pageClickAt;
    private long lastFrame;
    /** Tooltip lines asked for while drawing (icon buttons), drawn last so nothing covers it. */
    private List<Component> pendingTip;
    /** The node under the mouse last frame; lines are drawn before nodes, so they use this one. */
    private String hoveredNode;
    /** Per node, how far its hover growth has run (0..1). */
    private final Map<String, Float> hoverGrow = new HashMap<>();
    private static final float CARD_MS = 200;
    private static final float HOVER_MS = 120;
    private boolean dragging;
    private boolean moved;
    private double dragStartX;
    private double dragStartY;
    private final List<Button> buttons = new ArrayList<>();
    /** The small "are you sure" card for point-spending actions: its own buttons, so the map's cannot be reached. */
    private Component confirmPrompt;
    private Runnable confirmRun;
    private final List<Button> confirmButtons = new ArrayList<>();
    private final Map<String, Long> flashes = new HashMap<>();
    private final Map<String, Long> shakes = new HashMap<>();
    /**
     * The map area the last frame drew, in the pose's own units (grid x {@link #UNIT}): set by
     * {@link #renderChapter}, so tiles, belts and pictures that fall outside it are not drawn and not tested.
     */
    private double viewLeft;
    private double viewTop;
    private double viewRight;
    private double viewBottom;
    /** The belts of one frame, reused so a chapter of hundreds of lines does not build a list every frame. */
    private final List<LineDraw> lineBuf = new ArrayList<>();


    // derived from the progress; rebuilt when a new progress object arrives
    private PlayerProgress cachedFor;
    private ClientModel cachedModel;
    /** The item under the pointer in the detail panel (a task or a reward), for the recipe viewer's keys. */
    private ItemStack hoverStack = ItemStack.EMPTY;
    /** F1 (rebindable) or the vanilla debug overlay: the selected quest's id and completion time. */
    private boolean showIds;
    private int lastMouseX;
    private int lastMouseY;
    /** A quest to show once the screen is laid out (opened from an item, see {@link #openAt}). */
    private String pendingGoTo;
    /** A chapter to open once the book is laid out (a quest giver, see {@link #openTarget}). */
    private String pendingChapter;
    /** Open at the chapter list only, with no chapter entered (a locked chapter's hint is read in the rail). */
    private boolean pendingRail;
    /** Back through the quests and chapters looked at, newest first (Backspace, 2026-10-20). */
    private final Deque<String> nodeHistory = new ArrayDeque<>();
    private final Deque<Integer> chapterHistory = new ArrayDeque<>();

    public ProgressScreen() {
        super(Component.translatable("screen.kuronami_guide.title"));
        Motion.resetFills();
    }

    private ClientModel model() {
        return ClientProgress.model();
    }

    private ClientModel.Chapter chapter() {
        ClientModel m = model();
        if (m == null || chapterIndex < 0 || chapterIndex >= m.chapters.size()) {
            return null;
        }
        return m.chapters.get(chapterIndex);
    }

    /** The book the screen is showing (its chapter's, else the one it was opened for), for per-book settings. */
    private String showingBookId() {
        ClientModel.Chapter ch = chapter();
        return ch != null ? BookIndexLogic.effectiveBookId(ch) : scopedBookId;
    }

    @Override
    public boolean isPauseScreen() {
        ClientModel m = model();
        ClientModel.Chapter ch = chapter();
        ClientModel.BookMeta meta = m == null || ch == null ? null : m.bookMeta(BookIndexLogic.effectiveBookId(ch));
        // the book's own pause_game wins over the pack-wide one (several MODs' books share this screen)
        if (meta != null && meta.pauseGameOverride() != null) {
            return meta.pauseGameOverride();
        }
        return m != null && m.fileSettingsFor(showingBookId()).pauseGame;
    }

    // ------------------------------------------------------------------ derived data

    private void refresh(ClientModel m) {
        GridSnap.step(m.fileSettingsFor(showingBookId()).gridScale);
        PlayerProgress p = ClientProgress.progress();
        if (p == cachedFor && m == cachedModel && rail.isCurrent(p, m, searching())) {
            return;
        }
        cachedFor = p;
        cachedModel = m;
        rail.rebuild(m, font, searching());
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hoverStack = ItemStack.EMPTY;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        if (tourResting) {
            mouseX = width + 8;
            mouseY = height + 8;
        } else if (tourPointerX != null && tourPointerY != null) {
            mouseX = (int) Math.floor(tourPointerX);
            mouseY = (int) Math.floor(tourPointerY);
        }
        super.render(g, mouseX, mouseY, partialTick);
        // the palette's ground, or a pack's ground.png tinted by it and tiled; no picture is the flat fill it always was
        Tiles.ground(g, width, height, SCRIM);
        buttons.clear();
        pendingTip = null;
        rail.clearTip();
        Motion.tick();
        // claim animations of tiles that were never drawn (scrolled away) end here, so their tiles leave the list
        long nowMs = Util.getMillis();
        if (flashes.values().removeIf(at -> nowMs - at > 2500)) {
            cachedFor = null;
        }
        // shakes whose node was never drawn again (scrolled away) end here too, not only in shake() (2026-12-09)
        shakes.values().removeIf(at -> nowMs - at > 180);
        ClientModel m = model();
        if (m == null || m.chapters.isEmpty()) {
            Ui.textCenter(g, font, Component.translatable("screen.kuronami_guide.empty"), width / 2, height / 2 - 4, Ui.DIM);
            renderSearch(g, mouseX, mouseY);
            return;
        }
        refresh(m);
        refreshMatches(m);
        editor.prune(m);
        // icon, gaps and a count like "12/127" beside the longest name, within half the screen: names stay on one
        // line, so the list widens for them instead (2026-11-02, the player: wrapped names made the rows uneven)
        rail.prepare(width);
        ClientModel.Chapter ch = chapter();
        if (!rail.only() && (ch == null || ClientProgress.chapterLocked(ch.id))) {
            // no overview screen any more: open on the last chapter, or the first one the player may enter
            ClientModel.Chapter first = null;
            for (ClientModel.Chapter c : rail.chapters()) {
                if (!ClientProgress.chapterLocked(c.id)) {
                    first = c;
                    break;
                }
            }
            if (first == null) {
                Ui.textCenter(g, font, Component.translatable("screen.kuronami_guide.empty"), width / 2, height / 2 - 4, Ui.DIM);
                renderSearch(g, mouseX, mouseY);
                return;
            }
            select(m.chapters.indexOf(first));
            ch = chapter();
        }
        if (ch == null && !rail.only()) {
            renderSearch(g, mouseX, mouseY);
            return;
        }
        float dt = lastFrame == 0 ? 0 : Math.min(100, nowMs - lastFrame);
        lastFrame = nowMs;
        // Pillar 6B: yield a docked left rail to 24px when QuickCard opens below 720px; auto-restores when closed
        rail.setYieldedForCard(TreeSmartFocus.shouldYieldRailForQuickCard(width, selected != null));
        // a giver that opens at a locked chapter keeps the list open, so the pack's hint can be read there
        rail.tick(mouseX, mouseY, dt);
        refresh(m);
        if (ch != null) {
            rail.ensureChapterVisible(ch.id);
        }
        cardT = Mth.clamp(cardT + (selected != null ? dt : -dt) / CARD_MS, 0, 1);
        hoverGrow.replaceAll((k, t) -> Mth.clamp(t + (k.equals(hoveredNode) ? dt : -dt) / HOVER_MS, 0, 1));
        hoverGrow.values().removeIf(t -> t <= 0);

        if (ch != null) {
            renderChapter(g, ch, mouseX, mouseY, partialTick);
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 50);
            if (cardT > 0) {
                ClientModel.Node cardNode = m.nodesByKey.get(selected != null ? selected : cardNodeKey);
                if (cardNode != null) {
                    cardNodeKey = cardNode.key;
                    // while the card slides out it is no longer the selected node's: draw it, but register no clicks
                    boolean interactive = selected != null && selected.equals(cardNode.key);
                    quickCard.render(g, m, cardNode, m.chapterOf.get(cardNode.key), width, height, cardT,
                            mouseX, mouseY,
                            showIds || (minecraft != null && minecraft.getDebugOverlay().showDebugScreen()),
                            interactive);
                } else {
                    quickCard.clear();
                }
            } else {
                quickCard.clear();
            }
            g.pose().popPose();
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z + 100);
        rail.render(g, m, mouseX, mouseY, partialTick, dt);
        g.pose().popPose();
        editor.renderEditorNotices(g);
        editor.renderEditorChangelog(g);
        editor.renderEditorMenu(g, mouseX, mouseY);
        // above the editor's menu (+320) and notices (+280), and still under the confirm card (+400): a tip that opened
        // under either of them was unreadable
        if (pendingTip != null && confirmPrompt == null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 340);
            Ui.tooltip(g, font, pendingTip, mouseX, mouseY);
            g.pose().popPose();
        }
        if (rail.tip() != null && confirmPrompt == null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 340);
            Ui.tooltipAt(g, font, rail.tip(), rail.tipX(), rail.tipY());
            g.pose().popPose();
        }
        if (!hoverStack.isEmpty() && pendingTip == null && rail.tip() == null && confirmPrompt == null) {
            // the vanilla item tooltip (name, line, mod name) at the vanilla position, for every item icon on the
            // card; it replaces no text: the rows already say what the item is for
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 340);
            g.renderTooltip(font, hoverStack, lastMouseX, lastMouseY);
            g.pose().popPose();
        }
        renderConfirm(g, mouseX, mouseY);
        renderSearch(g, mouseX, mouseY);
    }

    /**
     * The "are you sure" card over the map: one short line with the action's value and two buttons. Point-spending
     * actions (a respec) pass through here; the map and the chapter list underneath take no clicks while it shows.
     */
    private void renderConfirm(GuiGraphics g, int mouseX, int mouseY) {
        confirmButtons.clear();
        if (confirmPrompt == null) {
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z + 400);
        g.fill(0, 0, width, height, Ui.GROUND_SCRIM);
        int panelW = Math.min(width - 2 * Ui.S3, 280);
        int inner = panelW - 2 * Ui.S3;
        List<FormattedCharSequence> lines = font.split(confirmPrompt, Ui.textRoom(inner));
        int panelH = Ui.S3 + Math.max(10, lines.size() * 10) + Ui.S2 + BTN + Ui.S3;
        int x = (width - panelW) / 2;
        int y = (height - panelH) / 2;
        if (GlassPanel.on()) {
            GlassPanel.render(g, GlassPanel.SHEET, GlassPanel.Kind.REGULAR, x, y, panelW, panelH, Ui.R4, mouseX, mouseY);
        } else {
            Ui.floating(g, x, y, panelW, panelH, Ui.PANEL);
        }
        int ty = y + Ui.S3;
        for (FormattedCharSequence line : lines) {
            Ui.text(g, font, line, x + Ui.S3, ty, Ui.TEXT);
            ty += 10;
        }
        Component ok = Component.translatable("screen.kuronami_guide.confirm");
        Component no = Component.translatable("screen.kuronami_guide.cancel");
        int gap = Ui.S1;
        int half = (inner - gap) / 2;
        confirmButton(g, no, x + Ui.S3, y + panelH - Ui.S3 - BTN, half, 0, mouseX, mouseY, this::cancelConfirm);
        confirmButton(g, ok, x + Ui.S3 + half + gap, y + panelH - Ui.S3 - BTN, inner - half - gap, Ui.ACCENT,
                mouseX, mouseY, this::runConfirm);
        g.pose().popPose();
    }

    private void confirmButton(GuiGraphics g, Component label, int x, int y, int w, int accent, int mouseX, int mouseY, Runnable run) {
        boolean primary = accent != 0;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        if (primary) {
            Ui.surface(g, x, y, w, BTN, Ui.R2, hover ? lerpColor(accent, 0xFFFFFFFF, 0.25f) : accent);
        } else {
            Ui.surface(g, x, y, w, BTN, Ui.R2, hover ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
            Ui.outline(g, x, y, w, BTN, Ui.R2, Ui.HAIRLINE);
        }
        Ui.textCenter(g, font, label, x + w / 2, y + (BTN - 8) / 2, primary ? Ui.BRIGHT : Ui.TEXT);
        confirmButtons.add(new Button(x, y, w, BTN, run));
    }

    private void runConfirm() {
        Runnable run = confirmRun;
        confirmPrompt = null;
        confirmRun = null;
        confirmButtons.clear();
        if (run != null) {
            run.run();
        }
    }

    private void cancelConfirm() {
        confirmPrompt = null;
        confirmRun = null;
        confirmButtons.clear();
        ProgressFeedback.click();
    }


    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // vanilla blur of the world behind, then our own scrim in render()
        this.renderBlurredBackground(partialTick);
    }


    // ------------------------------------------------------------------ map

    private float[] view(ClientModel.Chapter ch) {
        return VIEWS.computeIfAbsent(ch.id, k -> fitView(ch));
    }

    /**
     * The view a chapter opens at: the whole tree, its pictures included, in the room between the closed chapter list,
     * the header and the controls at the bottom, centred. Until 2026-10-20 it never went below FTB Quests' default
     * zoom, so a big chapter (ATM10's star, 127 quests) opened on its middle at full size and a small one at a size
     * that had nothing to do with it (the player: open at a scale that shows the tree, per chapter). Small trees still
     * stop growing at 1.5, and huge ones at {@link #FIT_MIN}, where the tiles still read.
     */
    /** Reserved left edge of the map canvas and header when the rail is docked open vs folded/yielded. */
    private int mapReservedLeft() {
        return TreeSmartFocus.reservedLeftEdge(width, ClientConfig.keepRailOpenForWidth(width),
                selected != null, rail.expandedWidth(), ChapterRail.CLOSED_WIDTH);
    }

    private float[] fitView(ClientModel.Chapter ch) {
        double[] b = bounds(ch);
        float left = mapReservedLeft() + Ui.S2;
        float top = Ui.S2 + BTN + Ui.S2;
        float right = width - Ui.S3;
        float bottom = height - BTN - Ui.S2 - Ui.S2;
        float availW = Math.max(40, right - left);
        float availH = Math.max(40, bottom - top);
        float fit = (float) Math.min(availW / Math.max(1, b[2] - b[0]), availH / Math.max(1, b[3] - b[1]));
        float z = Mth.clamp(fit, FIT_MIN, 1.5f);
        float cx = (float) (b[0] + b[2]) / 2f;
        float cy = (float) (b[1] + b[3]) / 2f;
        return new float[]{left + availW / 2f - cx * z, top + availH / 2f - cy * z, z};
    }

    /** Collects visible nodes of {@code ch} classified into smart-focus tiers ({@code CLAIM -> OPEN -> ROOT -> OTHER}). */
    private List<TreeSmartFocus.FocusNode> focusNodesOf(ClientModel.Chapter ch) {
        List<TreeSmartFocus.FocusNode> out = new ArrayList<>();
        if (ch == null) {
            return out;
        }
        for (ClientModel.Node n : ch.nodes.values()) {
            if (!ClientProgress.visible(n.key)) {
                continue;
            }
            State st = ClientProgress.state(n.key);
            int tier;
            if (st == State.CLAIM) {
                tier = TreeSmartFocus.TIER_CLAIM;
            } else if (st == State.OPEN) {
                tier = TreeSmartFocus.TIER_OPEN;
            } else if (n.requireKeys.isEmpty()) {
                tier = TreeSmartFocus.TIER_ROOT;
            } else {
                tier = TreeSmartFocus.TIER_OTHER;
            }
            out.add(new TreeSmartFocus.FocusNode(n.key, n.x, n.y, n.size, tier));
        }
        return out;
    }

    /**
     * Explicit smart focus ({@code Space} / {@code [◎]}): first press focuses the centroid of {@code CLAIM -> OPEN -> ROOT}
     * at zoom {@code [0.90, 1.35]}; pressing again while already focused toggles cleanly back to {@link #fitView}.
     */
    private void smartFocusToggle(ClientModel.Chapter ch) {
        if (ch == null) {
            return;
        }
        lastMapMove = Util.getMillis();
        float left = mapReservedLeft() + Ui.S2;
        float top = Ui.S2 + BTN + Ui.S2;
        float right = Math.min(width - Ui.S3, cardLeft() - Ui.S2);
        float bottom = height - BTN - Ui.S2 - Ui.S2;
        TreeSmartFocus.FocusResult res = TreeSmartFocus.computeFocus(
                focusNodesOf(ch), left, top, Math.max(40, right - left), Math.max(40, bottom - top), UNIT, NODE);
        float[] cur = view(ch);
        if (res == null || TreeSmartFocus.isNearView(cur, res.toView())) {
            VIEWS.put(ch.id, fitView(ch));
        } else {
            VIEWS.put(ch.id, res.toView());
        }
    }

    /** Cached unfinished ancestor chain for {@code targetKey} via the existing AND/OR + cycle-safe {@link PathFinder}. */
    private Set<String> hoverAncestorChain(@Nullable String targetKey) {
        if (targetKey == null || ClientProgress.rules() == null || ClientProgress.view() == null) {
            return Set.of();
        }
        long rev = ClientProgress.revision();
        if (targetKey.equals(hoverPathKey) && hoverPathRevision == rev) {
            return hoverPathNodes;
        }
        PathFinder.Path found = PathFinder.find(ClientProgress.rules(), ClientProgress.view(), targetKey);
        Set<String> set = found.nodes().isEmpty() ? Set.of() : Set.copyOf(found.nodes());
        hoverPathKey = targetKey;
        hoverPathRevision = rev;
        hoverPathNodes = set;
        return set;
    }

    /**
     * What a chapter covers in map units: every visible tile with its own size, and every picture the chapter shows,
     * so a fitted view and the minimap take in the whole page as its author laid it out.
     */
    private double[] bounds(ClientModel.Chapter ch) {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (ClientModel.Node n : ch.nodes.values()) {
            if (!ClientProgress.visible(n.key)) {
                continue;
            }
            double half = NODE * n.size / 2.0;
            minX = Math.min(minX, n.x * UNIT - half);
            minY = Math.min(minY, n.y * UNIT - half);
            maxX = Math.max(maxX, n.x * UNIT + half);
            maxY = Math.max(maxY, n.y * UNIT + half);
        }
        for (ClientModel.Decoration d : ch.decorations) {
            if (!decorationVisible(d)) {
                continue;
            }
            minX = Math.min(minX, (d.x - d.w / 2) * UNIT);
            minY = Math.min(minY, (d.y - d.h / 2) * UNIT);
            maxX = Math.max(maxX, (d.x + d.w / 2) * UNIT);
            maxY = Math.max(maxY, (d.y + d.h / 2) * UNIT);
        }
        if (minX > maxX) {
            return new double[]{0, 0, 0, 0};
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    /**
     * Line colours: one width for every state, the state in the colour only. Around the node under the mouse (or the
     * selected one) what it needs and what it opens take their own colours and the rest step back; when a way opens,
     * the colour runs in from the earlier tile. The shape of a line is {@link #drawLine}.
     */
    private static int LINE_WALKED = Tiles.GREEN;
    static int LINE_OPEN = 0xFF9C9CA3;
    static int LINE_CLOSED = 0xFF797E89;
    /** The closed line on a node under the mouse: brighter than {@link #LINE_OPEN}, which is brighter than closed. */
    static int LINE_CLOSED_ON = 0xFFA9AFB9;
    /** Into the focused node (what it needs) and out of it (what it opens): the 2026-10-16 pair, cyan and yellow. */
    static int LINE_REQUIRES = 0xFF5BC8E8;
    static int LINE_UNLOCKS = 0xFFF2C230;
    /** The dark edge on both sides of every line and arrowhead, in the ground's colour. */
    static int LINE_CASING_COLOR = 0xE6313338;
    /** How fast the chevrons move, in belt widths per second (only around the node in focus). */
    private static final float BELT_SPEED = 0.8f;

    /** Colours worked out from the palette, refreshed when it is read again. */
    static void paletteChanged() {
        SCRIM = Ui.GROUND_SCRIM;
        SINK = 0xC0000000 | (Ui.GROUND & 0xFFFFFF);
        LINE_WALKED = Tiles.GREEN;
        LINE_CASING_COLOR = 0xE6000000 | (Ui.GROUND & 0xFFFFFF);
    }

    private static int lineColor(State parent, State child) {
        boolean parentDone = parent == State.DONE || parent == State.CLAIM;
        if (parentDone && (child == State.DONE || child == State.CLAIM)) {
            return LINE_WALKED;
        }
        if (parentDone && child != State.EXCLUDED && child != State.LOCKED) {
            return LINE_OPEN;
        }
        return LINE_CLOSED;
    }

    /**
     * The chapter's background pictures, bottom first, under everything on the map. Each moves and zooms with the map
     * by its own share ({@link ClientModel.BackgroundLayer#speed()}), so layers at different speeds read as depth.
     */
    private void renderBackground(GuiGraphics g, ClientModel.Chapter ch, float[] v) {
        if (ch.background.isEmpty()) {
            return;
        }
        RenderSystem.enableBlend();
        for (ClientModel.BackgroundLayer l : ch.background) {
            int[] size = Tiles.textureSize(l.texture());
            if (size == null || size[0] <= 0 || size[1] <= 0) {
                continue;
            }
            g.setColor(1, 1, 1, l.alpha());
            // a zoom at or below 0 would make the tiling loop below never end
            float zoom = Math.max(0.05f, 1 + (v[2] - 1) * l.speed());
            if (!l.tile()) {
                float cover = Math.max(width / (float) size[0], height / (float) size[1]) * zoom;
                float w = size[0] * cover;
                float h = size[1] * cover;
                float x = (width - w) / 2f + (v[0] - width / 2f) * l.speed() * 0.1f;
                float y = (height - h) / 2f + (v[1] - height / 2f) * l.speed() * 0.1f;
                blitScaled(g, l.texture(), x, y, w, h, size);
            } else {
                // at least 16 GUI px a picture, so a tiny size cannot turn into thousands of draws a frame
                float tw = Math.max(16, (l.size() > 0 ? l.size() : size[0]) * zoom);
                float th = Math.max(16, tw * size[1] / size[0]);
                float startX = floorMod(v[0] * l.speed(), tw) - tw;
                float startY = floorMod(v[1] * l.speed(), th) - th;
                for (float x = startX; x < width; x += tw) {
                    for (float y = startY; y < height; y += th) {
                        blitScaled(g, l.texture(), x, y, tw, th, size);
                    }
                }
            }
        }
        g.setColor(1, 1, 1, 1);
    }

    private static float floorMod(float a, float m) {
        float r = a % m;
        return r < 0 ? r + m : r;
    }

    private static void blitScaled(GuiGraphics g, ResourceLocation tex, float x, float y, float w, float h, int[] size) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(w / size[0], h / size[1], 1);
        g.blit(tex, 0, 0, 0, 0, size[0], size[1], size[0], size[1]);
        g.pose().popPose();
    }

    private void renderChapter(GuiGraphics g, ClientModel.Chapter ch, int mouseX, int mouseY, float partialTick) {
        float[] v = view(ch);
        stepPan(v);
        renderBackground(g, ch, v);
        // what the screen covers in the map's own units: a chapter of hundreds of quests draws only this part
        float zoom = v[2] > 0 ? v[2] : 1f;
        viewLeft = MapCull.toMap(0, v[0], zoom);
        viewTop = MapCull.toMap(0, v[1], zoom);
        viewRight = MapCull.toMap(width, v[0], zoom);
        viewBottom = MapCull.toMap(height, v[1], zoom);
        boolean far = v[2] < FAR;
        long now = Util.getMillis();
        g.pose().pushPose();
        g.pose().translate(v[0], v[1], 0);
        g.pose().scale(v[2], v[2], 1);
        // decorations behind everything (FTB Quests chapter images)
        for (ClientModel.Decoration d : ch.decorations) {
            if (!decorationVisible(d)) {
                continue;
            }
            int dw = (int) (d.w * UNIT);
            int dh = (int) (d.h * UNIT);
            // rotation is kept out of the bounds (as in bounds()), so the half diagonal covers every angle; 24 more for text on the picture
            double reach = Math.hypot(Math.max(1, dw), Math.max(1, dh)) / 2 + 24;
            if (!MapCull.rectVisible(d.x * UNIT - reach, d.y * UNIT - reach, d.x * UNIT + reach, d.y * UNIT + reach,
                    viewLeft, viewTop, viewRight, viewBottom)) {
                continue;
            }
            g.pose().pushPose();
            g.pose().translate(d.x * UNIT, d.y * UNIT, 0);
            if (d.rotation != 0) {
                g.pose().mulPose(Axis.ZP.rotationDegrees((float) d.rotation));
            }
            RenderSystem.enableBlend();
            g.setColor(((d.color >> 16) & 255) / 255f, ((d.color >> 8) & 255) / 255f, (d.color & 255) / 255f, d.alpha);
            g.blit(d.image, -dw / 2, -dh / 2, dw, dh, 0, 0, 1, 1, 1, 1);
            g.setColor(1, 1, 1, 1);
            drawImageText(g, d, dw, dh);
            g.pose().popPose();
        }
        // lines; authors hide some to keep busy maps readable (chapter default, or per node in either direction)
        ClientModel cm = model();
        String focus = hoveredNode != null ? hoveredNode : selected;
        Set<String> focusChain = focus == null ? Set.of() : hoverAncestorChain(focus);
        Map<String, Integer> depth = depths(ch);
        List<LineDraw> lines = lineBuf;
        lines.clear();
        for (ClientModel.Node n : ch.nodes.values()) {
            if (ch.hideLines || n.hideLinesToRequired || !ClientProgress.visible(n.key)) {
                continue;
            }
            State cs = ClientProgress.state(n.key);
            for (String r : n.requireKeys) {
                ClientModel.Node p = cm.nodesByKey.get(r);
                if (p == null || cm.chapterOf.get(r) != ch || p.hideLinesToDependents || !ClientProgress.visible(p.key)) {
                    continue;
                }
                if (p.requireKeys.contains(n.key) && !p.hideLinesToRequired && !n.hideLinesToDependents) {
                    // a two-way link (skill trees from Pufferfish's Skills, whose connections have no direction): draw it
                    // once, from the side nearer the tree's start, so its arrows run outward and not both ways
                    int dp = depth.getOrDefault(p.key, Integer.MAX_VALUE);
                    int dn = depth.getOrDefault(n.key, Integer.MAX_VALUE);
                    if (dp > dn || (dp == dn && p.key.compareTo(n.key) > 0)) {
                        continue;
                    }
                }
                int lc = lineColor(ClientProgress.state(p.key), cs);
                // Highlight full unfinished prerequisite chain (via PathFinder) in LINE_REQUIRES and direct unlocks in LINE_UNLOCKS.
                boolean inPrereqChain = focus != null && (n.key.equals(focus)
                        || (focusChain.contains(p.key) && focusChain.contains(n.key)));
                int role = focus == null ? 0 : inPrereqChain ? 1 : p.key.equals(focus) ? 2
                        : hoveredNode != null && selected == null ? 0 : 3;
                // the way just opened: colour runs in from the earlier node, the arrowhead at its front (300ms)
                float grow = Motion.progress(Motion.UNLOCKED, p.key, Motion.LINE_GROW);
                LineDraw l = lineGeometry(p, n, lc, role, grow >= 0 ? grow : -1, v[2]);
                if (l != null) {
                    lines.add(l);
                }
            }
        }
        // casings under every core, so a line crossing another keeps a dark gap on both sides; the lines around the
        // focus go last, on top of the rest
        for (int pass = 0; pass < 2; pass++) {
            for (LineDraw l : lines) {
                if ((l.role == 1 || l.role == 2) == (pass == 1)) {
                    drawLine(g, l, true);
                }
            }
            for (LineDraw l : lines) {
                if ((l.role == 1 || l.role == 2) == (pass == 1)) {
                    drawLine(g, l, false);
                }
            }
        }
        // nodes
        String hovered = null;
        for (ClientModel.Node n : ch.nodes.values()) {
            if (!ClientProgress.visible(n.key)) {
                continue;
            }
            int s = (int) Math.round(NODE * n.size);
            int x = (int) Math.round(editor.editX(n) * UNIT) - s / 2 + shake(n.key, now);
            int y = (int) Math.round(editor.editY(n) * UNIT) - s / 2;
            // the tile, its hover growth, the selection and optional rings and the reward icons rising out of a claim
            // all fit inside this, so a quest outside it would draw nothing on screen
            double pad = s + 16;
            if (!MapCull.rectVisible(x - pad, y - pad, x + s + pad, y + s + pad,
                    viewLeft, viewTop, viewRight, viewBottom)) {
                continue;
            }
            String shape = Tiles.shapeOf(n.shape);
            // the node under the mouse grows a little (120ms), so the map answers the pointer
            int grow = Math.round(s * 0.12f * ease(hoverGrow.getOrDefault(n.key, 0f)) / 2) * 2;
            if (n.key.equals(selected)) {
                // the selection ring hugs the tile at its current size, so the gap stays even while it grows and shrinks
                int rs = Tiles.drawnSize(shape, s + grow);
                int ro = (rs - s) / 2;
                Tiles.ring(g, shape, x - ro - 3, y - ro - 3, rs + 6, rs + 6, Ui.SELECTION);
            }
            if (editActive() && editor.selected(n.key)) {
                // the editor's own selection: the same ring shape, in the one accent the chrome uses
                int rs = Tiles.drawnSize(shape, s + grow);
                int ro = (rs - s) / 2;
                g.pose().pushPose();
                g.pose().translate(0, 0, OVERLAY_Z + 5);
                Tiles.ring(g, shape, x - ro - 3, y - ro - 3, rs + 6, rs + 6, Ui.ACCENT);
                g.pose().popPose();
            }
            if (n.optional && !far) {
                // optional quests: a faint outline that follows the tile's shape (a dashed square until 2026-10-20 sat
                // around circles and diamonds as a box and looked like a stray frame)
                int os = Tiles.drawnSize(shape, s + grow);
                int oo = (os - s) / 2;
                Tiles.ring(g, shape, x - oo - 2, y - oo - 2, os + 4, os + 4, Ui.OPTIONAL_OUTLINE);
            }
            Tiles.Look look = ClientProgress.look(n.key);
            Tiles.tile(g, shape, x - grow / 2, y - grow / 2, s + grow, look, Motion.fill(n.key, ClientProgress.fraction(n.key)),
                    ClientProgress.glyphFor(n), n.iconScale, false, n.key);
            ClientModel nodeModel = model();
            if (!far && !n.hideLockIcon && nodeModel != null
                    && nodeModel.fileSettingsFor(BookIndexLogic.effectiveBookId(nodeModel.chapterOf.get(n.key))).lockIcons
                    && (look == Tiles.Look.LOCKED_NEAR || look == Tiles.Look.LOCKED_FAR)) {
                // show_lock_icons (FTB Quests): a small lock on a closed quest; hide_lock_icon removes it per quest
                g.pose().pushPose();
                g.pose().translate(0, 0, Tiles.OVERLAY_Z + 1);
                float d = Math.max(6, s * 0.32f);
                Tiles.icon(g, "lock", x + s - d * 0.85f, y + d * 0.05f, d, Ui.MARK);
                g.pose().popPose();
            }
            flash(g, n.key, x, y, s, now);
            resultMotion(g, n.key, shape, x, y, s);
            if (path().nodes().size() > 1 && pathSet.contains(n.key) && !n.key.equals(selected)) {
                // the unfinished requirements on the way to the selected node
                g.pose().pushPose();
                g.pose().translate(0, 0, OVERLAY_Z + 15);
                int ps = Tiles.drawnSize(shape, s);
                int po = (ps - s) / 2;
                Tiles.ring(g, shape, x - po - 3, y - po - 3, ps + 6, ps + 6, Tiles.withAlpha(Ui.SELECTION, 0.55f));
                g.pose().popPose();
            }
            if (searching() && !matchSet.contains(n.key)) {
                g.pose().pushPose();
                g.pose().translate(0, 0, OVERLAY_Z + 20);
                Tiles.shape(g, shape, x - 1, y - 1, s + 2, s + 2, SINK);
                g.pose().popPose();
            }
            double sx = v[0] + editor.editX(n) * UNIT * v[2];
            double sy = v[1] + editor.editY(n) * UNIT * v[2];
            if (Math.abs(mouseX - sx) < s * v[2] / 2 && Math.abs(mouseY - sy) < s * v[2] / 2 && overMap(mouseX, mouseY)) {
                hovered = n.key;
            }
        }
        // quest links: the linked quest's tile, with an arrow in the corner (click goes to its chapter)
        for (ClientModel.Link l : ch.links) {
            ClientModel.Node target = cm.nodesByKey.get(l.node);
            if (target == null || !ClientProgress.visible(target.key)) {
                continue;
            }
            int s = (int) Math.round(NODE * l.size);
            int x = (int) Math.round(l.x * UNIT) - s / 2;
            int y = (int) Math.round(l.y * UNIT) - s / 2;
            double pad = s + 16;
            if (!MapCull.rectVisible(x - pad, y - pad, x + s + pad, y + s + pad,
                    viewLeft, viewTop, viewRight, viewBottom)) {
                continue;
            }
            String shape = Tiles.shapeOf(l.shape.isEmpty() ? target.shape : l.shape);
            Tiles.tile(g, shape, x, y, s, ClientProgress.look(target.key), Motion.fill(target.key, ClientProgress.fraction(target.key)),
                    ClientProgress.glyphFor(target), target.iconScale, false, target.key);
            if (!far) {
                g.pose().pushPose();
                g.pose().translate(0, 0, OVERLAY_Z);
                Tiles.icon(g, "link", x + s - 7, y + 1, 6, Ui.MARK);
                g.pose().popPose();
            }
            double sx = v[0] + l.x * UNIT * v[2];
            double sy = v[1] + l.y * UNIT * v[2];
            if (Math.abs(mouseX - sx) < s * v[2] / 2 && Math.abs(mouseY - sy) < s * v[2] / 2 && overMap(mouseX, mouseY)) {
                hovered = target.key;
            }
        }
        g.pose().popPose();
        editor.renderEditorMapOverlay(g, ch, v, mouseX, mouseY);
        if (tourHoverKey != null) {
            hovered = tourHoverKey;
        }
        hoveredNode = dragging || editor.moveDrag() ? null : hovered;
        if (hoveredNode != null) {
            hoverGrow.putIfAbsent(hoveredNode, 0f);
        }
        List<Component> decoTip = hovered == null && !dragging ? decorationAt(ch, v, mouseX, mouseY, true) : null;

        // everything below sits above the map's item icons. The map's depth is dropped first: a block icon on a big
        // tile is a 3D model as deep as the tile is wide, and it poked through the title row and the search field
        // (2026-10-20, ATM10). The sheet and the rail come later at their own depths, still over these.
        g.flush();
        com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, net.minecraft.client.Minecraft.ON_OSX);
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        renderHeader(g, ch, mouseX, mouseY, partialTick);
        renderMinimap(g, ch, v, mouseX, mouseY);
        renderZoomButtons(g, ch, v, mouseX, mouseY);
        renderBottomNextChip(g, ch, v, mouseX, mouseY);
        g.pose().popPose();
        if (hovered != null && !dragging) {
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 200);
            ClientModel.Node hn = model().nodesByKey.get(hovered);
            Ui.tooltipAboveRight(g, font, nodeTooltip(hn), mouseX, mouseY);
            g.pose().popPose();
        } else if (decoTip != null && !decoTip.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 200);
            Ui.tooltipAboveRight(g, font, decoTip, mouseX, mouseY);
            g.pose().popPose();
        }
    }

    /**
     * Whether the pointer is over the map itself, not over the chapter list, the card as drawn or the title row.
     * The card is only as tall as its content, so the map below a short card stays hoverable.
     */
    private boolean overMap(double mx, double my) {
        return mx > railRight() && !quickCard.contains(mx, my) && !overHeader(mx, my);
    }

    /** The title+pin and claim button areas (x, y, w, h): clicks on either must not reach the map under them. */
    private int[] titleRect = new int[4];
    private int[] claimRect = new int[4];

    private boolean overHeader(double mx, double my) {
        return inRect(titleRect, mx, my) || (claimRect[2] > 0 && inRect(claimRect, mx, my));
    }

    private static boolean inRect(int[] r, double mx, double my) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    /**
     * The chapter's name and its pin, written plainly across the top (2026-10-20, the player: the glass box at the top
     * right spent its room on the done/total and hidden counts and cut the title). The title now keeps the chapter's own
     * colours and is shown in full, centred over the map's area — from the closed chapter list's edge to the screen's,
     * not the drawn rail or sheet — so opening either never moves it. A plate under the row keeps it readable over the
     * pack's pictures and bright tiles (until 2026-11-02 a soft fade, which was not enough); it and the title sit under
     * the rail, which is drawn later at a higher z. The pin
     * marks the chapter for the top of the list, and a magnifier beside it turns the row into the quest search (2026-10-20,
     * the player: the search belongs to the title, not to the chapter list, which now has its own filter). While
     * anything without a choice waits, a gold gift with the chapter's count follows the magnifier and claims this
     * chapter's rewards (until 2026-11-03 a big gold button in the top right corner); whatever part of the row the
     * details sheet covers takes no clicks.
     */
    private void renderHeader(GuiGraphics g, ClientModel.Chapter ch, int mouseX, int mouseY, float partialTick) {
        // Pillar 6B: keep header visible when the left rail is docked/open, shifting right past railRight() + 8
        claimRect[2] = 0;
        // the field's cross is only reachable while it is drawn; both are set again below when it is
        searchClearRect[2] = 0;
        int pin = TITLE_BTN;
        boolean canEdit = EditorSession.allowed();
        int editBtn = canEdit ? TITLE_BTN : 0;
        int icon = 12;
        int ty = Ui.S2 + 6;
        int left = Math.max(ChapterRail.CLOSED_WIDTH + 4, rail.railRight() + 8);
        int avail = Math.max(40, width - left);
        int waiting = rail.claimableOf(ch.id);
        Component claimLabel = Component.translatable("screen.kuronami_guide.claim_all");
        String waitingText = String.valueOf(waiting);
        // the chapter's claim is one more control on the title's plate, a gold gift with its count, the size of the pin
        // beside it (2026-11-03, the player: the big gold button in the corner was the old design and looked cheap)
        int claimW = waiting > 0 ? TITLE_BTN + Ui.textWidth(font, waitingText) + 2 : 0;
        int limitRight = width - Ui.S2;
        int skillW = ch.skills ? Ui.S2 + skillHeaderWidth(ch) : 0;
        // the quest search takes the title's place while it is focused or has text (2026-10-20, the player: the search
        // had moved into the chapter list, which now filters itself, so it comes back up to the title row)
        boolean field = searchBox != null && (searchBox.isFocused() || !query.isBlank());
        int searchBtn = field ? 0 : TITLE_BTN;
        // a spread or flat-list book keeps its way back to the index on this row, beside the pin
        ClientModel headerModel = model();
        boolean showIndex = headerModel != null && BookIndexLogic.indexLayoutOf(headerModel,
                BookIndexLogic.effectiveBookId(ch)) != null;
        int indexBtn = showIndex ? pin : 0;
        // with several books to choose from, the way back to the library sits beside the index button
        boolean showLibrary = headerModel != null && BookIndexLogic.visibleBooks(headerModel).size() >= 2;
        int libBtn = showLibrary ? pin : 0;
        int maxTitleW = Math.max(0, limitRight - left - icon - Ui.S1 - Ui.S1 - editBtn - pin - searchBtn - claimW - skillW - Ui.S2 - indexBtn - libBtn);
        Component title = ch.title;
        int titleW = Ui.textWidth(font, title);
        int contentW;
        if (field) {
            // about 160 GUI px, or all the room the row has on a narrow screen
            contentW = Math.min(SEARCH_FIELD_W, maxTitleW);
        } else {
            if (titleW > maxTitleW) {
                // last resort: a title wider than the map's room is cut, as the box used to cut it, but only then
                title = Component.literal(trim(ch.title.getString(), maxTitleW));
                titleW = Ui.textWidth(font, title);
            }
            contentW = titleW;
        }
        int gw = icon + Ui.S1 + contentW + Ui.S1 + editBtn + pin + indexBtn + libBtn + searchBtn + claimW + skillW;
        int x = left + (avail - gw) / 2;
        if (x + gw > limitRight) {
            x = limitRight - gw;
        }
        x = Math.max(left + Ui.S2, x);
        int tx = x + icon + Ui.S1;
        int ex = tx + contentW + Ui.S1;
        int px = ex + editBtn;
        int ix = px + pin;
        // the magnifier sits directly right of the pin (and of the index and library buttons when there are
        // ones); the field already holds one at its left
        int lx = ix + indexBtn;
        int sx = lx + libBtn;
        int cx = sx + searchBtn;
        int skillX = cx + claimW + Ui.S2;
        int py = Ui.S2;
        // the whole plate takes the clicks, up to where the details sheet covers it: a click on its padding or between
        // the controls must not reach the map under it
        int plateEnd = (ch.skills ? skillX + skillHeaderWidth(ch) : cx + claimW) + Ui.S1;
        titleRect = new int[]{x - Ui.S2, py, Math.max(0, Math.min(plateEnd, cardLeft()) - (x - Ui.S2)), pin};
        // the details sheet slides over the row: whatever it covers neither lights up nor takes clicks
        int open = cardLeft();
        // Depth, from the caller's OVERLAY_Z (the map's tiles and overlays reach up to it): scrim +10, title and its
        // controls +20, the chapter icon ends about +35, so all of it stays under the details sheet (+50) and rail (+100)
        g.pose().pushPose();
        g.pose().translate(0, 0, 10);
        // the title row sits on its own plate, as the zoom buttons do: the soft fade it had before left the name over
        // bright quest tiles and pictures hard to read (2026-11-02, the player)
        int plateX = x - Ui.S2;
        int plateR = plateEnd;
        int plateW = plateR - plateX;
        if (GlassPanel.on()) {
            GlassPanel.render(g, GlassPanel.HEADER, GlassPanel.Kind.REGULAR, plateX, py, plateW, pin, Ui.R2, mouseX, mouseY);
        } else {
            Ui.surface(g, plateX, py, plateW, pin, Ui.R2, Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, plateX, py, plateW, pin, Ui.R2, Ui.HAIRLINE);
        }
        g.pose().popPose();
        g.pose().pushPose();
        // renderItem lifts the item by 150: 35 - 150 puts the icon's front at about +35 over the caller
        g.pose().translate(x, ty - 2, -115);
        g.pose().scale(0.75f, 0.75f, 1);
        if (ch.iconTexture != null) {
            Tiles.textureIcon(g, ch.iconTexture, 0, 0, 16);
        } else {
            g.renderItem(ch.displayIcon(), 0, 0);
        }
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, 20);
        if (field) {
            Ui.offSurface(() -> renderQuestSearch(g, tx, py, contentW, pin, mouseX, mouseY, partialTick));
            searchRect = new int[]{tx, py, contentW, pin};
        } else {
            // the component itself, shadowed: FTB Quests titles carry their own colours
            Ui.text(g, font, title, tx, ty, Ui.BRIGHT);
            boolean sover = mouseX >= sx && mouseX < sx + pin && mouseY >= py && mouseY < py + pin && mouseX < open;
            if (sover) {
                Ui.surface(g, sx, py, pin, pin, Ui.CORNER, Ui.OVERLAY_1);
                pendingTip = List.of(Component.translatable("screen.kuronami_guide.search"));
            }
            Tiles.icon(g, "search", sx + (pin - TITLE_GLYPH) / 2f, py + (pin - TITLE_GLYPH) / 2f, TITLE_GLYPH,
                    sover ? Ui.TEXT : Ui.DIM);
            if (sx + pin <= open) {
                buttons.add(new Button(sx, py, pin, pin, this::focusSearch));
            }
            searchRect = new int[]{sx, py, pin, pin};
        }
        if (canEdit) {
            // a quiet gear beside the pin: dim until editing is on, then the one accent; no new texture
            boolean on = EditorSession.active();
            boolean eover = mouseX >= ex && mouseX < ex + pin && mouseY >= py && mouseY < py + pin && mouseX < open;
            if (on || eover) {
                Ui.surface(g, ex, py, pin, pin, Ui.CORNER, on ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
            }
            if (eover) {
                pendingTip = List.of(Component.translatable(on ? "screen.kuronami_guide.editing.on"
                        : "screen.kuronami_guide.editing.off"));
            }
            Tiles.icon(g, "gear", ex + (pin - TITLE_GLYPH) / 2f, py + (pin - TITLE_GLYPH) / 2f, TITLE_GLYPH,
                    on ? Ui.ACCENT : eover ? Ui.TEXT : Ui.DIM);
            if (ex + pin <= open) {
                buttons.add(new Button(ex, py, pin, pin, editor::toggleEditor));
            }
        }
        if (ch.skills) {
            renderSkillHeader(g, ch, skillX, ty, mouseX, mouseY, open);
        }
        // the pin: gold while the chapter is pinned to the top of the list
        boolean pinned = ClientConfig.railPinned(ch.id);
        boolean over = mouseX >= px && mouseX < px + pin && mouseY >= py && mouseY < py + pin && mouseX < open;
        if (over) {
            Ui.surface(g, px, py, pin, pin, Ui.CORNER, Ui.OVERLAY_1);
            pendingTip = List.of(Component.translatable(pinned ? "screen.kuronami_guide.pinned" : "screen.kuronami_guide.pin"));
        }
        Tiles.icon(g, "pin", px + (pin - TITLE_GLYPH) / 2f, py + (pin - TITLE_GLYPH) / 2f, TITLE_GLYPH,
                pinned ? Tiles.GOLD : over ? Ui.TEXT : Ui.DIM);
        if (px + pin <= open) {
            buttons.add(new Button(px, py, pin, pin, () -> {
                ClientConfig.toggleRailPin(ch.id);
                ProgressFeedback.click();
            }));
        }
        if (showIndex) {
            boolean iover = mouseX >= ix && mouseX < ix + pin && mouseY >= py && mouseY < py + pin && mouseX < open;
            if (iover) {
                Ui.surface(g, ix, py, pin, pin, Ui.CORNER, Ui.OVERLAY_1);
                pendingTip = List.of(Component.translatable("screen.kuronami_guide.book_index"));
            }
            Tiles.icon(g, "book", ix + (pin - TITLE_GLYPH) / 2f, py + (pin - TITLE_GLYPH) / 2f, TITLE_GLYPH,
                    iover ? Ui.TEXT : Ui.DIM);
            if (ix + pin <= open) {
                String indexBook = BookIndexLogic.effectiveBookId(ch);
                buttons.add(new Button(ix, py, pin, pin,
                        () -> BookSpreadIndexScreen.open(this, indexBook, ch.id)));
            }
        }
        if (showLibrary) {
            boolean lover = mouseX >= lx && mouseX < lx + pin && mouseY >= py && mouseY < py + pin && mouseX < open;
            if (lover) {
                Ui.surface(g, lx, py, pin, pin, Ui.CORNER, Ui.OVERLAY_1);
                pendingTip = List.of(Component.translatable("screen.kuronami_guide.book_library"));
            }
            Tiles.icon(g, "book", lx + (pin - TITLE_GLYPH) / 2f, py + (pin - TITLE_GLYPH) / 2f, TITLE_GLYPH,
                    lover ? Ui.TEXT : Ui.DIM);
            if (lx + pin <= open) {
                buttons.add(new Button(lx, py, pin, pin,
                        () -> net.minecraft.client.Minecraft.getInstance().setScreen(new BookLibraryScreen(this))));
            }
        }
        if (waiting > 0) {
            // this chapter's rewards only: the count and the claim are the chapter's
            boolean shown = cx + claimW <= open;
            boolean bo = shown && mouseX >= cx && mouseX < cx + claimW && mouseY >= py && mouseY < py + pin;
            if (bo) {
                Ui.surface(g, cx, py, claimW, pin, Ui.CORNER, Ui.OVERLAY_1);
                pendingTip = List.of(claimLabel);
            }
            int gold = bo ? lerpColor(Tiles.GOLD, 0xFFFFFFFF, 0.25f) : Tiles.GOLD;
            Tiles.icon(g, "gift", cx + (pin - TITLE_GLYPH) / 2f, py + (pin - TITLE_GLYPH) / 2f, TITLE_GLYPH, gold);
            Ui.text(g, font, waitingText, cx + pin - 1, py + (pin - 8) / 2, gold);
            Runnable claim = () -> {
                ClientProgress.send("claim_chapter", ch.id, -1);
                long start = Util.getMillis();
                int i = 0;
                for (ClientModel.Node node : ch.nodes.values()) {
                    if (ClientProgress.state(node.key) == State.CLAIM && !node.needsChoice()
                            && !node.excludeFromClaimAll) {
                        // one tile after another, 140ms apart
                        flashes.put(node.key, start + 140L * i++);
                    }
                }
            };
            if (shown) {
                buttons.add(new Button(cx, py, claimW, pin, claim));
                claimRect = new int[]{cx, py, claimW, pin};
            }
        }
        g.pose().popPose();
    }

    /**
     * Empties the quest search: the field closes back into its magnifier and every quest shows again. The keyboard stays
     * in the field, so a new search can be typed at once.
     */
    private void clearSearch() {
        query = "";
        matchCursor = -1;
        if (searchBox != null) {
            searchBox.setValue("");
            setFocused(searchBox);
            searchBox.setFocused(true);
        }
        rail.setFilterFocused(false);
        ProgressFeedback.click();
    }


    /** Give the quest search the keyboard, and put the chapter list's field away. */
    private void focusSearch() {
        if (searchBox != null) {
            rail.collapse();
            setFocused(searchBox);
            searchBox.setFocused(true);
            rail.setFilterFocused(false);
            ProgressFeedback.click();
        }
    }

    /** The full-text search, built on the first Ctrl+K; pages open over this screen, quest-only nodes focus on the map. */
    private GuideSearchOverlay searchOverlay() {
        if (fullSearch == null) {
            fullSearch = new GuideSearchOverlay(font, key -> {
                ClientModel m = model();
                ClientModel.Node n = m == null ? null : m.nodesByKey.get(key);
                if (n != null && refusesDetails(n)) {
                    goTo(key, false);
                    shakes.put(key, Util.getMillis());
                    ProgressFeedback.locked();
                } else if (n != null && NodeQuickCard.hasPageContent(n)) {
                    GuidePageScreen.open(this, key);
                } else {
                    goTo(key);
                }
            });
        }
        return fullSearch;
    }

    void tourOpenSearch(String text) {
        searchOverlay().openWithQuery(this, text);
    }

    void tourCloseSearch() {
        searchOverlay().close();
    }

    /** The full-text search is drawn last, over the map, the card, the editor's overlays and the confirm card. */
    private void renderSearch(GuiGraphics g, int mouseX, int mouseY) {
        searchOverlay().render(g, width, height, mouseX, mouseY);
    }

    /**
     * The quest search in the title row: a rounded field with a magnifier at its left, the EditBox inside it, and, once
     * it has text, a cross at its right edge that empties it. The title is hidden while it shows; it takes the title's
     * place and depth, so nothing about the map or the panels moves.
     * <p>
     * The match count is gone (2026-11-02, the player: the "3/12" beside the field read as part of what was typed, and
     * it changed under every keystroke). Enter still walks the matches, and the tiles that match light up.
     */
    private void renderQuestSearch(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        if (w <= 0) {
            return;
        }
        // on the map there is nothing under it but tiles: the same glass as the other controls, so the map does not
        // show through the text (the faint overlay used inside the rail let tile icons read through, 2026-10-20)
        if (GlassPanel.on()) {
            GlassPanel.render(g, GlassPanel.SEARCH, GlassPanel.Kind.REGULAR, x, y, w, h, Ui.CORNER, mouseX, mouseY);
        } else {
            Ui.surface(g, x, y, w, h, Ui.CORNER, Ui.PANEL_TRANSLUCENT);
        }
        if (searchBox.isFocused()) {
            Ui.outline(g, x, y, w, h, Ui.CORNER, Ui.FOCUS);
        }
        int ix = x + Ui.S1;
        Tiles.icon(g, "search", ix, y + (h - TITLE_GLYPH) / 2f, TITLE_GLYPH,
                searchBox.isFocused() ? Ui.TEXT : Ui.MUTED);
        int ex = ix + TITLE_GLYPH + Ui.S1;
        int room = x + w - Ui.S2;
        if (searching()) {
            room = rail.clearButton(g, room, y, h, mouseX, mouseY, searchClearRect);
        } else {
            searchClearRect[2] = 0;
        }
        searchBox.setX(ex);
        searchBox.setY(y + (h - EDIT_H) / 2);
        searchBox.setWidth(Math.max(10, room - ex));
        searchBox.render(g, mouseX, mouseY, partialTick);
    }

    private int skillHeaderWidth(ClientModel.Chapter ch) {
        String lv = Component.translatable("screen.kuronami_guide.level_short", ClientProgress.progress().level.getOrDefault(ProgressRules.key(ch.id, ch.pool), 0)).getString();
        int pts = ClientProgress.points(ch.id);
        int w = Ui.textWidth(font, lv) + Ui.S1 + 68 + (pts > 0 ? 8 + Ui.textWidth(font, pointsLabel(pts)) : 0);
        w += Ui.S1 + Ui.textWidth(font, respecLabel(ch)) + 2 * Ui.S1;
        Component exchange = exchangeLabel(ch);
        if (exchange != null) {
            w += Ui.S1 + Ui.textWidth(font, exchange) + 2 * Ui.S1;
        }
        return w;
    }

    private static Component respecLabel(ClientModel.Chapter ch) {
        return ch.respecCost > 0
                ? Component.translatable("screen.kuronami_guide.skill.respec_cost", ch.respecCost)
                : Component.translatable("screen.kuronami_guide.skill.respec");
    }

    /** {@code null} when the pack offers no exchange (no {@code points.exchange.xp_levels}). */
    private static Component exchangeLabel(ClientModel.Chapter ch) {
        if (ch.exchangeCost <= 0) {
            return null;
        }
        if (ch.exchangeLimit == Integer.MAX_VALUE) {
            return Component.translatable("screen.kuronami_guide.skill.exchange");
        }
        int left = Math.max(0, ch.exchangeLimit - ClientProgress.exchangeUsed(ch));
        return Component.translatable("screen.kuronami_guide.skill.exchange_left", left);
    }

    /**
     * Level, experience bar, points to spend, and the two actions a skill chapter has (respec, exchange).
     * <p>
     * The details sheet slides over this row too, so an element the sheet would cover is not drawn at all: a chip or a
     * counter cut mid-glyph at the sheet's edge read as a broken header (2026-10-25). The row is left to right, so the
     * first element that does not fit ends it.
     */
    private void renderSkillHeader(GuiGraphics g, ClientModel.Chapter ch, int x, int y, int mouseX, int mouseY, int open) {
        // points off ({@code features.points}): no level, no experience bar and no points for this book's chapters
        ClientModel model = ClientProgress.model();
        if (!BookIndexLogic.pointsHeaderShown(model == null ? null : model.featuresForChapter(ch))) {
            return;
        }
        PlayerProgress p = ClientProgress.progress();
        String key = ProgressRules.key(ch.id, ch.pool);
        int level = p.level.getOrDefault(key, 0);
        String lv = Component.translatable("screen.kuronami_guide.level_short", level).getString();
        int lw = Ui.textWidth(font, lv);
        if (x + lw > open) {
            return;
        }
        Ui.text(g, font, lv, x, y, Ui.TEXT);
        int bx = x + lw + Ui.S1;
        ClientModel.BookFeatures chapterFeatures = model == null ? null : model.featuresForChapter(ch);
        boolean showProgressBar = chapterFeatures == null || chapterFeatures.progressBar();
        if (showProgressBar && bx + 60 > open) {
            return;
        }
        var rules = ClientProgress.rules();
        var mc = rules == null ? null : rules.model().chapters.get(ch.id);
        if (showProgressBar) {
            double need = mc == null ? 0 : rules.experienceForLevel(mc, level);
            double frac = need <= 0 ? 0 : Mth.clamp(p.xp.getOrDefault(key, 0.0) / need, 0, 1);
            Ui.surface(g, bx, y + 2, 60, 4, Ui.CORNER, Ui.OVERLAY_2);
            Ui.surface(g, bx, y + 2, frac <= 0 ? 0 : Math.max(1, (int) (60 * frac)), 4, Ui.CORNER, Tiles.GREEN_TEXT);
        }
        int pts = ClientProgress.points(ch.id);
        int next = showProgressBar ? bx + 68 : bx;
        if (pts > 0) {
            Component t = pointsLabel(pts);
            int tw = Ui.textWidth(font, t);
            if (next + tw > open) {
                return;
            }
            Ui.text(g, font, t, next, y, Tiles.GOLD);
            next += tw + 8;
        }
        int bx2 = next + Ui.S1;
        if (mc != null) {
            // 14px chip centres its text at y+3; lift the chip so it shares the header's text baseline
            skillActionButtons(g, ch, mc, p, bx2, y - 3, mouseX, mouseY, open);
        }
    }

    /** The respec and exchange chips beside a skill chapter's points. */
    private void skillActionButtons(GuiGraphics g, ClientModel.Chapter ch, ProgressModel.Chapter mc, PlayerProgress p,
                                    int x, int y, int mouseX, int mouseY, int open) {
        if (ClientProgress.rules() == null) {
            return;
        }
        var team = ClientTeam.view();
        boolean owner = team.ownsSharedActions();
        Component respec = respecLabel(ch);
        int rw = Ui.textWidth(font, respec) + 2 * Ui.S1;
        if (x + rw > open) {
            return;
        }
        boolean canRespec = owner && ClientProgress.canRespec(ch.id);
        List<Component> respecTip = new ArrayList<>();
        respecTip.add(respec);
        if (ch.respecCost > 0) {
            respecTip.add(Component.translatable("screen.kuronami_guide.skill.cost_points", ch.respecCost));
        }
        if (!canRespec) {
            respecTip.add(Component.translatable(!owner
                    ? ownerOnlyReason(team)
                    : ProgressRules.chapterRefund(p, mc) > 0
                    ? "screen.kuronami_guide.skill.not_enough_points"
                    : "screen.kuronami_guide.skill.nothing_spent"));
        }
        skillButton(g, respec, x, y, rw, canRespec, mouseX, mouseY, respecTip, () -> askRespec(ch, ch.respecCost));
        x += rw + Ui.S1;

        Component exchange = exchangeLabel(ch);
        if (exchange == null) {
            return;
        }
        int ew = Ui.textWidth(font, exchange) + 2 * Ui.S1;
        if (x + ew > open) {
            return;
        }
        int playerLevel = minecraft == null || minecraft.player == null ? 0 : minecraft.player.experienceLevel;
        boolean canExchange = owner && ProgressRules.canExchange(p, mc, playerLevel);
        List<Component> exchangeTip = new ArrayList<>();
        exchangeTip.add(exchange);
        int nextCost = ProgressRules.exchangeCost(p, mc);
        exchangeTip.add(Component.translatable(ch.exchangeLimit != Integer.MAX_VALUE
                && ClientProgress.exchangeUsed(ch) >= ch.exchangeLimit
                ? "screen.kuronami_guide.skill.cost_levels"
                : "screen.kuronami_guide.skill.cost_levels_next", nextCost));
        if (!canExchange) {
            int used = ClientProgress.exchangeUsed(ch);
            exchangeTip.add(Component.translatable(!owner
                    ? ownerOnlyReason(team)
                    : ch.exchangeLimit != Integer.MAX_VALUE && used >= ch.exchangeLimit
                    ? "screen.kuronami_guide.skill.exchange_limit"
                    : "screen.kuronami_guide.skill.not_enough_levels"));
        }
        skillButton(g, exchange, x, y, ew, canExchange, mouseX, mouseY, exchangeTip,
                () -> {
                    ClientProgress.send("exchange", ch.id, -1);
                    ProgressFeedback.click();
                });
    }

    /** A 14px chip for the title row: quiet surface, dim while it cannot be used. */
    private void skillButton(GuiGraphics g, Component label, int x, int y, int w, boolean enabled, int mouseX, int mouseY,
                             List<Component> tip, Runnable run) {
        int h = 14;
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        Ui.surface(g, x, y, w, h, Ui.CORNER, enabled ? (hover ? Ui.OVERLAY_2 : Ui.OVERLAY_1) : Ui.DISABLED);
        Ui.outline(g, x, y, w, h, Ui.CORNER, Ui.HAIRLINE);
        Ui.textCenter(g, font, label, x + w / 2, y + (h - 8) / 2, enabled ? Ui.TEXT : Ui.DIM);
        if (hover) {
            pendingTip = tip;
        }
        if (enabled) {
            buttons.add(new Button(x, y, w, h, run));
        }
    }

    private void askRespec(ClientModel.Chapter ch, int cost) {
        confirmPrompt = Component.translatable(cost > 0
                ? "screen.kuronami_guide.skill.respec_confirm_cost"
                : "screen.kuronami_guide.skill.respec_confirm", cost);
        confirmRun = () -> {
            ClientProgress.send("respec", ch.id, -1);
            ProgressFeedback.click();
        };
    }

    /** Why an owner-only button is dim: a team where FTB Teams could not name the owner says so instead of "only the owner". */
    private static String ownerOnlyReason(TeamView team) {
        return team.ownerKnown()
                ? "screen.kuronami_guide.skill.team_owner_only"
                : "screen.kuronami_guide.skill.owner_unknown";
    }

    private static Component pointsLabel(int n) {
        return Component.translatable(n == 1 ? "screen.kuronami_guide.points_one" : "screen.kuronami_guide.points", n);
    }

    /** Right edge of the rail as currently drawn (it opens to the rail's open width on hover). */
    private int railRight() {
        return rail.railRight();
    }

    /** The short card's width at this screen size (see {@link TreeLayout}). */
    private int cardWidthNow() {
        return TreeLayout.cardWidth(width, ChapterRail.CLOSED_WIDTH);
    }

    /**
     * Opening the details card on a narrow screen leaves the open chapter list and the card fighting for the same
     * edges: fold the list when the two would take more than about two thirds of the width.
     */
    private void foldRailForCard() {
        if (rail.openProgress() > 0.25f
                && rail.expandedWidth() + cardWidthNow() > width * 0.65f) {
            rail.collapse();
        }
    }

    /** Left edge of the short card as now drawn (it slides in from the right); the screen's edge while none shows. */
    private int cardLeft() {
        return cardT > 0 ? TreeLayout.quickCard(width, height, ChapterRail.CLOSED_WIDTH, 0, 0, 0, cardT).bounds().x() : width;
    }

    // ------------------------------------------------------------------ short detail card


    /**
     * The skill chapter's "unlock the way there" row under the card's band: the batch unlock when the path to the
     * selected node can be taken in one go, else the node's cost while it is open. Height 0 when neither applies.
     */
    private int unlockPathHeightOf(ClientModel.Node n, ClientModel.Chapter ch) {
        if (ch == null || !ch.skills || !n.tasks.isEmpty() || ClientProgress.state(n.key) == State.CLAIM) {
            return 0;
        }
        PathFinder.Path p = path();
        if (p.nodes().size() > 1 && p.batchable() > 0) {
            return 18;
        }
        return ClientProgress.state(n.key) == State.OPEN && n.cost > 0 ? 10 : 0;
    }

    private void drawUnlockPathRow(GuiGraphics g, ClientModel.Node n, ClientModel.Chapter ch, int x, int y, int w,
                                   int mouseX, int mouseY, int clipTop, int clipBottom) {
        if (ch == null || !ch.skills || !n.tasks.isEmpty() || ClientProgress.state(n.key) == State.CLAIM) {
            return;
        }
        PathFinder.Path p = path();
        if (p.nodes().size() > 1 && p.batchable() > 0) {
            // the way there in one go (stops before an exclusive choice, which stays the player's pick)
            Component all = Component.translatable("screen.kuronami_guide.unlock_path", p.batchable(), p.batchCost());
            int bw = Math.min(w, Ui.textWidth(font, all) + 2 * Ui.S2);
            boolean afford = ClientProgress.points(ch.id) >= p.batchCost();
            boolean hover = afford && mouseX >= x && mouseX < x + bw && mouseY >= y && mouseY < y + 18;
            Ui.surface(g, x, y, bw, 18, Ui.R2,
                    afford ? (hover ? lerpColor(Ui.ACCENT, 0xFFFFFFFF, 0.25f) : Ui.ACCENT) : Ui.DISABLED);
            Ui.textCenter(g, font, all, x + bw / 2, y + 5, afford ? Ui.BRIGHT : Ui.DIM);
            // the row is drawn while the card slides out too, but only the selected node's card may spend points
            if (afford && n.key.equals(selected)) {
                List<String> batch = p.nodes().subList(0, p.batchable());
                int top = Math.max(y, clipTop);
                int bottom = Math.min(y + 18, clipBottom);
                if (bottom > top) {
                    buttons.add(new Button(x, top, bw, bottom - top, () -> {
                        long t = Util.getMillis();
                        int i = 0;
                        for (String k : batch) {
                            ClientProgress.send("take", k, 0);
                            flashes.put(k, t + 110L * i++);
                        }
                    }));
                }
            }
            if (!afford) {
                Ui.text(g, font, Component.translatable("screen.kuronami_guide.cost", p.batchCost() + ""),
                        x + bw + Ui.S2, y + 5, Ui.DIM);
            }
        } else if (ClientProgress.state(n.key) == State.OPEN && n.cost > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.cost", n.cost), x, y + 1, Ui.DIM);
        }
    }


    /**
     * Claim feedback (MOTION_SOUND.md): a short press and a white flash on the tile, then the reward icons rise out of
     * it one after another and shrink away. Nothing loops; "claim all" staggers the tiles instead of repeating sounds.
     */
    private void flash(GuiGraphics g, String key, int x, int y, int s, long now) {
        Long at = flashes.get(key);
        if (at == null || now < at) {
            return;
        }
        long t = now - at;
        ClientModel.Node n = model().nodesByKey.get(key);
        List<ItemStack> icons = n == null ? List.of() : n.rewards.subList(0, Math.min(4, n.rewards.size()));
        long end = 380 + 70L * icons.size() + 620;
        if (t > end) {
            flashes.remove(key);
            cachedFor = null;
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        if (t < 380) {
            // press 160ms, then a white flash that fades over 220ms
            float a = t < 160 ? 0.15f : 0.85f * (1 - (t - 160) / 220f);
            g.fill(x, y, x + s, y + s, Tiles.withAlpha(Ui.FLASH, a));
        }
        for (int i = 0; i < icons.size(); i++) {
            long ti = t - 160 - 70L * i;
            if (ti < 0 || ti > 620) {
                continue;
            }
            float p = ti / 620f;
            float ease = 1 - (1 - p) * (1 - p) * (1 - p);
            float k = Math.max(0.05f, 1 - p * p);
            g.pose().pushPose();
            g.pose().translate(x + s / 2f + (i - (icons.size() - 1) / 2f) * 10, y + s / 2f - ease * (s * 0.9f + 8), 50);
            g.pose().scale(k, k, 1);
            g.renderItem(icons.get(i), -8, -8);
            g.pose().popPose();
        }
        g.pose().popPose();
    }

    /** The unlock chain's light-up of newly opened nodes, and the stamp on nodes an exclusive pick closed. */
    private void resultMotion(GuiGraphics g, String key, String shape, int x, int y, int s) {
        float open = Motion.progress(Motion.OPENED, key, 260);
        float stamp = Motion.progress(Motion.STAMPED, key, 180);
        if (open < 0 && stamp < 0) {
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z + 10);
        if (open >= 0) {
            Tiles.shape(g, shape, x, y, s, s, Tiles.withAlpha(Ui.FLASH, 0.6f * (1 - open)));
        }
        if (stamp >= 0) {
            // the cross lands: from twice its size down to its place
            float c = s * 0.36f * (2 - stamp);
            Tiles.icon(g, "cross", x + (s - c) / 2f, y + (s - c) / 2f, c, Tiles.withAlpha(Ui.FLASH, 0.4f + 0.6f * stamp));
        }
        g.pose().popPose();
    }

    private int shake(String key, long now) {
        Long at = shakes.get(key);
        if (at == null) {
            return 0;
        }
        long t = now - at;
        if (t > 180) {
            shakes.remove(key);
            return 0;
        }
        return (int) Math.round(Math.sin(t / 180.0 * Math.PI * 4) * 2 * (1 - t / 180.0));
    }

    private void renderZoomButtons(GuiGraphics g, ClientModel.Chapter ch, float[] v, int mouseX, int mouseY) {
        // Pinned to the screen's bottom-right corner: [smart focus ◎ | fit | - | +]
        int right = width - Ui.S2;
        int count = 4;
        String[] glyphs = {null, "center", "minus", "plus"};
        int y = height - BTN - Ui.S2;
        int x = right - count * BTN;
        if (GlassPanel.on()) {
            GlassPanel.render(g, GlassPanel.ZOOM, GlassPanel.Kind.REGULAR, x, y, count * BTN, BTN, Ui.R2, mouseX, mouseY);
        } else {
            Ui.surface(g, x, y, count * BTN, BTN, Ui.R2, Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, x, y, count * BTN, BTN, Ui.R2, Ui.HAIRLINE);
        }
        for (int i = 0; i < count; i++) {
            int cx = x + i * BTN;
            if (i > 0) {
                g.fill(cx, y + 7, cx + 1, y + BTN - 7, Ui.DIVIDER);
            }
            boolean hover = mouseX >= cx && mouseX < cx + BTN && mouseY >= y && mouseY < y + BTN;
            if (hover) {
                Ui.surface(g, cx + 4, y + 4, BTN - 8, BTN - 8, Ui.CORNER, Ui.OVERLAY_1);
            }
            if (i == 0) {
                drawSmartFocusGlyph(g, cx + BTN / 2, y + BTN / 2, hover ? Ui.BRIGHT : Ui.TEXT);
                if (hover) {
                    pendingTip = List.of(Component.translatable("screen.kuronami_guide.smart_focus_tip"));
                }
                buttons.add(new Button(cx, y, BTN, BTN, () -> {
                    ProgressFeedback.click();
                    smartFocusToggle(ch);
                }));
            } else {
                Tiles.icon(g, glyphs[i], cx + (BTN - 12) / 2, y + (BTN - 12) / 2, 12, Ui.TEXT);
                int which = i - 1;
                buttons.add(new Button(cx, y, BTN, BTN, () -> zoomButton(ch, v, which)));
            }
        }
    }

    /** Crisp 10x10 bullseye reticle glyph for the explicit smart-focus button ([◎]). */
    private static void drawSmartFocusGlyph(GuiGraphics g, int cx, int cy, int color) {
        g.fill(cx - 3, cy - 4, cx + 3, cy - 3, color);
        g.fill(cx - 3, cy + 3, cx + 3, cy + 4, color);
        g.fill(cx - 4, cy - 3, cx - 3, cy + 3, color);
        g.fill(cx + 3, cy - 3, cx + 4, cy + 3, color);
        g.fill(cx - 1, cy - 1, cx + 1, cy + 1, color);
    }

    /** Pillar 6B: quiet bottom-center 1-row next-step guidance chip (never collides with zoom bar or rail). */
    private void renderBottomNextChip(GuiGraphics g, ClientModel.Chapter ch, float[] v, int mouseX, int mouseY) {
        if (ch == null || selected != null || cardT > 0.05f || editActive()) {
            return;
        }
        ClientModel m = model();
        if (m == null) {
            return;
        }
        ClientModel.BookMeta bm = m.bookMeta(BookIndexLogic.effectiveBookId(ch));
        if (bm != null && Boolean.FALSE.equals(bm.shell().frame().chrome().treeButton())) {
            return;
        }
        TreeSmartFocus.FocusNode next = TreeSmartFocus.pickNextActionNode(focusNodesOf(ch));
        if (next == null) {
            return;
        }
        ClientModel.Node target = m.nodesByKey.get(next.key());
        if (target == null) {
            return;
        }
        int leftLimit = Math.max(ChapterRail.CLOSED_WIDTH + 8, rail.railRight() + 8);
        int rightLimit = width - Ui.S2 - 4 * BTN - 8;
        int availW = rightLimit - leftLimit;
        if (availW < 96) {
            return;
        }
        boolean isClaim = next.tier() == TreeSmartFocus.TIER_CLAIM;
        String label = Component.translatable(
                isClaim ? "screen.kuronami_guide.progress_claim_next" : "screen.kuronami_guide.soft_next",
                ClientProgress.displayTitle(target).getString()).getString();
        int maxTextW = Math.min(180, availW - 22);
        String drawn = trim(label, maxTextW);
        int chipW = Math.min(availW, Ui.textWidth(font, drawn) + 20);
        int chipH = 18;
        int chipX = leftLimit + (availW - chipW) / 2;
        int chipY = height - BTN - Ui.S2 + (BTN - chipH) / 2;
        boolean hover = mouseX >= chipX && mouseX < chipX + chipW && mouseY >= chipY && mouseY < chipY + chipH;
        int accent = isClaim ? Tiles.GOLD : Ui.ACCENT;
        Ui.surface(g, chipX, chipY, chipW, chipH, Ui.R2, hover ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, chipX, chipY, chipW, chipH, Ui.R2, hover ? accent : Ui.HAIRLINE);
        // Subtle ▸ triangle marker + 1-line text (zero left vertical color bar)
        int cy = chipY + 5;
        int cx = chipX + 6;
        g.fill(cx, cy, cx + 1, cy + 7, accent);
        g.fill(cx + 1, cy + 1, cx + 2, cy + 6, accent);
        g.fill(cx + 2, cy + 2, cx + 3, cy + 5, accent);
        g.fill(cx + 3, cy + 3, cx + 4, cy + 4, accent);
        Ui.text(g, font, drawn, chipX + 13, chipY + 5, hover ? Ui.BRIGHT : Ui.TEXT);
        buttons.add(new Button(chipX, chipY, chipW, chipH, () -> {
            ProgressFeedback.click();
            lastMapMove = Util.getMillis();
            selected = target.key;
            float left = TreeSmartFocus.reservedLeftEdge(width, ClientConfig.keepRailOpenForWidth(width),
                    true, rail.expandedWidth(), ChapterRail.CLOSED_WIDTH);
            float right = width - cardWidthNow() - Ui.S2;
            float z = Mth.clamp(v[2], TreeSmartFocus.FOCUS_MIN_ZOOM, TreeSmartFocus.FOCUS_MAX_ZOOM);
            v[2] = z;
            v[0] = (float) (left + Math.max(40, right - left) / 2.0 - target.x * UNIT * z);
            v[1] = (float) (height / 2.0 - target.y * UNIT * z);
        }));
    }

    /** Minimap only when the chapter does not fit on screen at the current zoom. */
    private int[] minimapRect(ClientModel.Chapter ch, float[] v) {
        if (selected != null || cardT > 0.01f) {
            // the details card owns the map's bottom-right corner while it is open: no second panel there
            return null;
        }
        double[] b = bounds(ch);
        double cw = (b[2] - b[0]) * v[2];
        double chh = (b[3] - b[1]) * v[2];
        if (cw <= width - ChapterRail.CLOSED_WIDTH - 24 && chh <= height - 40) {
            return null;
        }
        // the chapter's own proportions inside 100 x 64 at most
        double bw = Math.max(1, b[2] - b[0]);
        double bh = Math.max(1, b[3] - b[1]);
        double k = Math.min((MINIMAP_W - 12) / bw, (MINIMAP_H - 12) / bh);
        int mw = (int) Math.ceil(bw * k) + 12;
        int mh = (int) Math.ceil(bh * k) + 12;
        int right = width - Ui.S2;
        TreeLayout.Card card = quickCard.card();
        if (cardT > 0 && card != null) {
            int minimapTop = height - BTN - Ui.S2 - Ui.S1 - mh;
            // the card sits over the map's corner while it slides in: move the map clear only then
            if (card.bounds().bottom() > minimapTop - Ui.S1) {
                right = cardLeft() - Ui.S2;
            }
        }
        return new int[]{right - mw, height - BTN - Ui.S2 - Ui.S1 - mh, mw, mh};
    }

    private static final int MINIMAP_W = 100;
    private static final int MINIMAP_H = 64;

    /**
     * A plan of the chapter: every quest in its own shape and state's colour, joined by thin lines, and the part on
     * screen as a frame (2026-10-20 rebuild, the player: zoomed in it read badly, squares overlapping oddly; make the
     * shapes all the same and add the lines). The shapes came back on 2026-10-20 too (the player: one round dot for
     * every quest hid the shape that tells them apart on the map). It sits on the regular glass: through the clear
     * glass the bent map behind showed between the tiles and read as more squares.
     */
    private void renderMinimap(GuiGraphics g, ClientModel.Chapter ch, float[] v, int mouseX, int mouseY) {
        int[] r = minimapRect(ch, v);
        // shown while the map moves (drag, zoom) and for a moment after, then gone: it covered large maps all the time
        if (r == null || !minimapShown()) {
            return;
        }
        if (GlassPanel.on()) {
            GlassPanel.render(g, GlassPanel.MINIMAP, GlassPanel.Kind.REGULAR, r[0], r[1], r[2], r[3], Ui.R3, mouseX, mouseY);
        } else {
            Ui.floating(g, r[0], r[1], r[2], r[3], Ui.PANEL_TRANSLUCENT);
        }
        double[] b = bounds(ch);
        float k = (float) Math.min((r[2] - 12) / Math.max(1, b[2] - b[0]), (r[3] - 12) / Math.max(1, b[3] - b[1]));
        float ox = r[0] + 6 - (float) b[0] * k;
        float oy = r[1] + 6 - (float) b[1] * k;
        ClientModel cm = model();
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        for (ClientModel.Node n : ch.nodes.values()) {
            if (ch.hideLines || n.hideLinesToRequired || !ClientProgress.visible(n.key)) {
                continue;
            }
            for (String req : n.requireKeys) {
                ClientModel.Node p = cm.nodesByKey.get(req);
                if (p == null || cm.chapterOf.get(req) != ch || p.hideLinesToDependents || !ClientProgress.visible(p.key)) {
                    continue;
                }
                float x1 = (float) (p.x * UNIT) * k;
                float y1 = (float) (p.y * UNIT) * k;
                float dx = (float) (n.x * UNIT) * k - x1;
                float dy = (float) (n.y * UNIT) * k - y1;
                g.pose().pushPose();
                g.pose().translate(x1, y1, 0);
                g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
                fillLine(g, 0, (float) Math.sqrt(dx * dx + dy * dy), 0.75f, Tiles.withAlpha(LINE_CLOSED, 0.8f));
                g.pose().popPose();
            }
        }
        for (ClientModel.Node n : ch.nodes.values()) {
            if (!ClientProgress.visible(n.key)) {
                continue;
            }
            String shape = Tiles.shapeOf(n.shape);
            // a little smaller than true scale, so tiles that sit close on the map stay apart here instead of merging
            float d = Math.max(2.5f, Tiles.drawnSize(shape, (int) Math.round(NODE * n.size)) * k * 0.75f);
            float cx = (float) (n.x * UNIT) * k;
            float cy = (float) (n.y * UNIT) * k;
            g.pose().pushPose();
            g.pose().translate(cx - d / 2, cy - d / 2, 0);
            g.pose().scale(d / 16f, d / 16f, 1);
            Tiles.shape(g, shape, 0, 0, 16, 16, minimapColor(ClientProgress.state(n.key)));
            g.pose().popPose();
        }
        g.pose().popPose();
        // the part of the chapter that is on screen
        double vx0 = (-v[0]) / v[2];
        double vy0 = (-v[1]) / v[2];
        double vx1 = vx0 + width / v[2];
        double vy1 = vy0 + height / v[2];
        int x0 = Mth.clamp((int) Math.floor(ox + vx0 * k), r[0] + 2, r[0] + r[2] - 2);
        int y0 = Mth.clamp((int) Math.floor(oy + vy0 * k), r[1] + 2, r[1] + r[3] - 2);
        int x1 = Mth.clamp((int) Math.ceil(ox + vx1 * k), r[0] + 2, r[0] + r[2] - 2);
        int y1 = Mth.clamp((int) Math.ceil(oy + vy1 * k), r[1] + 2, r[1] + r[3] - 2);
        Ui.outline(g, x0, y0, Math.max(3, x1 - x0), Math.max(3, y1 - y0), Ui.CORNER, Ui.MINIMAP_VIEW);
    }

    private static int minimapColor(State s) {
        return switch (s) {
            case DONE -> Tiles.GREEN;
            case CLAIM -> Tiles.GOLD;
            case OPEN, PROGRESS -> Ui.MINIMAP_OPEN;
            default -> Tiles.TILE_LOCKED;
        };
    }

    // ------------------------------------------------------------------ editing (phase 2, in ProgressEditorOverlay)

    private boolean editActive() {
        return editor.active();
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (confirmPrompt != null) {
            // modal: only the card's two buttons work; a click beside them cancels
            for (int i = confirmButtons.size() - 1; i >= 0; i--) {
                if (confirmButtons.get(i).hit(mx, my)) {
                    confirmButtons.get(i).run.run();
                    return true;
                }
            }
            cancelConfirm();
            return true;
        }
        if (searchOverlay().isOpen()) {
            // the overlay is modal: it takes the click, wherever it lands (beside the panel closes it)
            searchOverlay().mouseClicked(mx, my, button);
            return true;
        }
        ClientModel m = model();
        // the field's cross comes before the field itself: it sits inside the field's rectangle
        if (button == 0 && rail.clearRect()[2] > 0 && inRect(rail.clearRect(), mx, my)) {
            rail.clearFilter();
            return true;
        }
        if (button == 0 && searchClearRect[2] > 0 && inRect(searchClearRect, mx, my)
                && mx < cardLeft()) {
            clearSearch();
            return true;
        }
        if (rail.filterBox() != null && inRect(rail.fieldRect(), mx, my)) {
            setFocused(rail.filterBox());
            rail.filterBox().setFocused(true);
            if (searchBox != null) {
                searchBox.setFocused(false);
            }
            rail.filterBox().mouseClicked(mx, my, button);
            return true;
        }
        // the field may sit under the details sheet: what the sheet covers takes no clicks
        if (searchBox != null && inRect(searchRect, mx, my) && mx < cardLeft()) {
            setFocused(searchBox);
            searchBox.setFocused(true);
            rail.setFilterFocused(false);
            searchBox.mouseClicked(mx, my, button);
            return true;
        }
        if (rail.filterBox() != null && rail.filterBox().isFocused()) {
            rail.filterBox().setFocused(false);
            setFocused(null);
        }
        if (searchBox != null && searchBox.isFocused()) {
            searchBox.setFocused(false);
            setFocused(null);
        }
        if (editor.hasMenu()) {
            return editor.menuClick(mx, my);
        }
        if (m == null) {
            return super.mouseClicked(mx, my, button);
        }
        ClientModel.Chapter editChapter = chapter();
        if (button == 1) {
            if (!editActive() || !overMap(mx, my) || editChapter == null) {
                return super.mouseClicked(mx, my, button);
            }
            editor.rightClickMenu(mx, my, editChapter);
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(mx, my, button);
        }
        // the open rail is drawn over the card's left end on a narrow screen: a click on the rail must reach
        // the rail (its footer buttons, then its list), never a card button hidden underneath it, so rail
        // clicks are settled before the shared button scan below
        if (mx < 4 + rail.widthNow()) {
            for (int i = buttons.size() - 1; i >= 0; i--) {
                Button b = buttons.get(i);
                if (b.x() >= 4 && b.x() + b.w() <= 4 + rail.widthNow() + Ui.S2 && b.hit(mx, my)) {
                    b.run.run();
                    return true;
                }
            }
            rail.listClicked(mx, my);
            return true;
        }
        for (int i = buttons.size() - 1; i >= 0; i--) {
            if (buttons.get(i).hit(mx, my)) {
                buttons.get(i).run.run();
                return true;
            }
        }
        if (rail.listClicked(mx, my)) {
            return true;
        }
        if (cardT > 0 && quickCard.contains(mx, my)) {
            return true;
        }
        if (overHeader(mx, my)) {
            return true;
        }
        ClientModel.Chapter ch = chapter();
        if (ch == null) {
            return true;
        }
        float[] v = view(ch);
        if (editActive()) {
            if (editor.leftClick(mx, my, ch)) {
                return true;
            }
        }
        int[] r = minimapShown() ? minimapRect(ch, v) : null;
        if (r != null && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
            double[] b = bounds(ch);
            double s = Math.min((r[2] - 12) / Math.max(1, b[2] - b[0]), (r[3] - 12) / Math.max(1, b[3] - b[1]));
            double wx = (mx - r[0] - 6) / s + b[0];
            double wy = (my - r[1] - 6) / s + b[1];
            v[0] = (float) (width / 2.0 - wx * v[2]);
            v[1] = (float) (height / 2.0 - wy * v[2]);
            return true;
        }
        dragging = true;
        moved = false;
        dragStartX = mx;
        dragStartY = my;
        return true;
    }

    /** Dev tour only ({@link DevTour}): open on a chapter. */
    void tourChapter(int index) {
        select(index);
    }

    /** Dev tour only: select the first node in the current view that has {@code state}. */
    void tourSelectFirst(State state) {
        ClientModel m = model();
        ClientModel.Chapter ch = chapter();
        if (ch == null) {
            return;
        }
        for (ClientModel.Node n : ch.nodes.values()) {
            if (ClientProgress.state(n.key) == state) {
                selected = n.key;
                if (ch != null) {
                    keepVisible(view(ch), n);
                }
                return;
            }
        }
    }

    /** Dev tour only: one zoom step, so the zoom buttons and the minimap (it shows while the map moves) are in a photo. */
    void tourZoom() {
        ClientModel.Chapter ch = chapter();
        if (ch != null) {
            zoomButton(ch, view(ch), 2);
        }
    }

    /** Dev tour only: put text in the search field, so what the search matches and what it sinks are in a photo. */
    void tourSearch(String text) {
        if (searchBox != null) {
            searchBox.setValue(text);
            // setValue does not run the responder, so set the search's own state the way typing would
            query = text;
            matchCursor = -1;
        }
    }

    /** Dev tour only: pin a couple of chapters, so the pinned block at the top of the list is in a photo. */
    void tourPin(int count) {
        ClientModel m = model();
        if (m == null) {
            return;
        }
        int n = 0;
        for (int i = 1; i < m.chapters.size() && n < count; i += 2) {
            ClientModel.Chapter c = m.chapters.get(i);
            if (!ClientProgress.chapterHidden(c.id)) {
                ClientConfig.setRailPin(c.id, true);
                n++;
            }
        }
    }

    /** Dev tour only: select a node by key (the details sheet, with the map moved to keep it in view). */
    void tourSelect(String key) {
        ClientModel m = model();
        ClientModel.Chapter ch = chapter();
        ClientModel.Node n = m == null ? null : m.nodesByKey.get(key);
        if (ch == null || n == null) {
            return;
        }
        selected = key;
        keepVisible(view(ch), n);
    }

    /**
     * Dev tour only: draw the resting layout. A tour runs in an unfocused window whose pointer still sits wherever it
     * was, and hover would then hold the chapter rail open in every photo. Turned on for the photos and off again when
     * the tour ends, so a hand-driven session in the same client keeps its hover.
     */
    static void tourResting(boolean resting) {
        tourResting = resting;
    }

    /** Dev tour only: holds the chapter list open without the pointer over it. */
    private static boolean tourRailOpen;

    /** Dev tour only: centre a node at a zoom. */
    void tourZoomTo(ClientModel.Node n, float zoom) {
        ClientModel.Chapter ch = chapter();
        if (ch == null) {
            return;
        }
        float[] v = view(ch);
        v[2] = zoom;
        v[0] = (float) (width / 2.0 - n.x * UNIT * zoom);
        v[1] = (float) (height / 2.0 - n.y * UNIT * zoom);
    }

    /** Dev tour only: frame a chapter's nodes so they fill the given share of the screen, centred on their middle. */
    void tourZoomCentre(float fill) {
        tourZoomCentre(fill, false);
    }

    /** The same, framed in the room left of the details sheet when one is open. */
    void tourZoomCentre(float fill, boolean besideSheet) {
        ClientModel.Chapter ch = chapter();
        if (ch == null || ch.nodes.isEmpty()) {
            return;
        }
        // the chapter list the tour holds open covers the left of the map, so the frame starts right of it
        double left = tourRailOpen ? rail.widthNow() : 0;
        double room = (besideSheet ? width - cardWidthNow() : width) - left;
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (ClientModel.Node n : ch.nodes.values()) {
            minX = Math.min(minX, n.x);
            maxX = Math.max(maxX, n.x);
            minY = Math.min(minY, n.y);
            maxY = Math.max(maxY, n.y);
        }
        double bw = Math.max(1.0, maxX - minX);
        double bh = Math.max(1.0, maxY - minY);
        double zoom = Math.min(room * fill / (bw * UNIT), height * fill / (bh * UNIT));
        float[] v = view(ch);
        v[2] = (float) zoom;
        v[0] = (float) (left + room / 2.0 - (minX + maxX) / 2.0 * UNIT * zoom);
        v[1] = (float) (height / 2.0 - (minY + maxY) / 2.0 * UNIT * zoom);
    }

    /** Dev tour only: a node treated as under the pointer (null = the real pointer). */
    static void tourHover(String key) {
        tourHoverKey = key;
    }

    private static String tourHoverKey;

    /** Dev tour only: hover the node with the most lines in the current chapter. */
    void tourHoverBusiest() {
        ClientModel.Chapter ch = chapter();
        if (ch == null) {
            return;
        }
        Map<String, Integer> degree = new HashMap<>();
        for (ClientModel.Node n : ch.nodes.values()) {
            for (String r : n.requireKeys) {
                degree.merge(r, 1, Integer::sum);
                degree.merge(n.key, 1, Integer::sum);
            }
        }
        java.util.Set<String> here = new java.util.HashSet<>();
        ch.nodes.values().forEach(n -> here.add(n.key));
        degree.entrySet().stream().filter(e -> here.contains(e.getKey()) && ClientProgress.visible(e.getKey()))
                .max(Map.Entry.comparingByValue()).ifPresent(e -> tourHoverKey = e.getKey());
    }

    static void tourRailOpen(boolean open) {
        tourRailOpen = open;
    }

    /** Dev tour only: put the pointer at a GUI pixel, so a hover row and its tooltip can be photographed. */
    static void tourPointer(int x, int y) {
        tourPointerX = (double) x;
        tourPointerY = (double) y;
    }

    static void tourPointerClear() {
        tourPointerX = null;
        tourPointerY = null;
    }

    /** Dev tour only: select a visible node in edit mode (the map's own selection marks, not the details sheet). */
    void tourEditSelectFirst() {
        ClientModel.Chapter ch = chapter();
        if (ch == null) {
            return;
        }
        selected = null;
        editor.selectFirst(ch);
    }

    /** Dev tour only: open one node's edit screen, the way a double click in edit mode does. */
    void tourOpenNodeEditor(String chapterId, String nodeId) {
        ClientModel m = model();
        ClientModel.Chapter ch = m == null ? null : m.chapters.stream()
                .filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
        ClientModel.Node n = ch == null ? null : ch.nodes.get(nodeId);
        if (ch != null && n != null) {
            editor.openNodeEditorNow(ch, n);
        }
    }

    /** Dev tour only: open the link picker for a node, the way the edit menu's "link to" entry does. */
    void tourOpenLinkPicker(String chapterId, String nodeId) {
        ClientModel m = model();
        ClientModel.Chapter ch = m == null ? null : m.chapters.stream()
                .filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
        ClientModel.Node from = ch == null ? null : ch.nodes.get(nodeId);
        if (ch != null && from != null) {
            editor.openLinkPicker(ch, from);
        }
    }

    /** Dev tour only: open one chapter's settings screen. */
    void tourOpenChapterEditor(String chapterId) {
        ClientModel m = model();
        ClientModel.Chapter ch = m == null ? null : m.chapters.stream()
                .filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
        if (ch != null) {
            editor.openChapterEditorNow(ch);
        }
    }

    /** Dev tour only: open a reward table's edit screen (the first table the pack ships). */
    void tourOpenTableEditor() {
        if (minecraft == null) {
            return;
        }
        var tables = ClientProgress.rawTables();
        String id = tables.isEmpty() ? "devtour:empty_table" : tables.keySet().iterator().next();
        minecraft.setScreen(new TableEditScreen(this, id, tables.isEmpty()));
    }

    /** Dev tour only: open the item and block restrictions. */
    void tourOpenRestrictions() {
        editor.openRestrictionsNow();
    }

    /** Dev tour only: open the list of deleted chapters and nodes. */
    void tourOpenRestore() {
        editor.openDeleted();
    }

    /** Dev tour only: open the party screen. */
    void tourOpenParty() {
        if (minecraft != null) {
            minecraft.setScreen(new PartyScreen(this));
        }
    }

    /** Dev tour only: open the respec confirmation card on a skill chapter. */
    void tourAskRespec(String chapterId) {
        ClientModel m = model();
        ClientModel.Chapter ch = m == null ? null : m.chapters.stream()
                .filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
        if (ch != null) {
            askRespec(ch, ch.respecCost);
        }
    }

    void tourClearConfirm() {
        confirmPrompt = null;
        confirmRun = null;
    }

    /** Dev tour only: the centre of a chapter's row in the open list, scrolling the list so the row is visible. */
    int[] tourRailRow(String chapterId) {
        return rail.tourRailRow(chapterId);
    }

    /** Dev tour only: the centre of footer button {@code index} (0 is collect all), or null when it is not there. */
    int[] tourRailFoot(int index) {
        return rail.tourRailFoot(index);
    }

    /** Dev tour only: the centre of the emergency row, or null when the pack hands nothing out. */
    int[] tourEmergencyRow() {
        return rail.tourEmergencyRow();
    }


    /** FTB Quests' text_on_image: the picture's own hover lines, wrapped and aligned inside it. */
    private void drawImageText(GuiGraphics g, ClientModel.Decoration d, int dw, int dh) {
        if (!d.textOnImage || d.hover.isEmpty()) {
            return;
        }
        int inset = Math.min(d.textInset, Math.max(0, Math.min(dw, dh) / 2 - 1));
        int room = Math.max(1, dw - inset * 2);
        List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
        for (Component line : d.hover) {
            lines.addAll(font.split(line, room));
        }
        if (lines.isEmpty()) {
            return;
        }
        int total = lines.size() * 9;
        int top = switch (d.textVAlign.toLowerCase(java.util.Locale.ROOT)) {
            case "top" -> -dh / 2 + inset;
            case "bottom" -> dh / 2 - inset - total;
            default -> -total / 2;
        };
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            int w = font.width(line);
            int x = switch (d.textHAlign.toLowerCase(java.util.Locale.ROOT)) {
                case "left" -> -dw / 2 + inset;
                case "right" -> dw / 2 - inset - w;
                default -> -w / 2;
            };
            g.drawString(font, Ui.readable(line), x, top + i * 9, Ui.TEXT, d.textShadow);
        }
    }

    private boolean decorationVisible(ClientModel.Decoration d) {
        if (d.dev || d.image == null || !imageOnClient(d.image)) {
            return false;
        }
        return d.visibleAfter == null || ClientProgress.state(d.visibleAfter) == State.DONE;
    }

    /** Whether this client can load the decoration's image: an image it cannot load is skipped rather than drawn magenta. */
    private boolean imageOnClient(ResourceLocation image) {
        return imageCache.computeIfAbsent(image, rl -> minecraft.getResourceManager().getResource(rl).isPresent());
    }

    /**
     * The topmost visible decoration under the mouse (rotation ignored: bounds are axis-aligned). Returns its hover
     * text when {@code tooltip}, else null; {@link #clickDecoration} uses the same hit test.
     */
    private List<Component> decorationAt(ClientModel.Chapter ch, float[] v, double mx, double my, boolean tooltip) {
        ClientModel.Decoration hit = decorationHit(ch, v, mx, my);
        return hit == null ? null : hit.hover;
    }

    private ClientModel.Decoration decorationHit(ClientModel.Chapter ch, float[] v, double mx, double my) {
        if (mx < railRight() || (cardT > 0 && quickCard.contains(mx, my))) {
            return null;
        }
        double wx = (mx - v[0]) / v[2];
        double wy = (my - v[1]) / v[2];
        for (int i = ch.decorations.size() - 1; i >= 0; i--) {
            ClientModel.Decoration d = ch.decorations.get(i);
            if (!decorationVisible(d) || (d.hover.isEmpty() && d.clickNode == null && d.clickUrl == null
                    && d.clickCommand == null && d.clickEvent == null && d.clickRecipe == null)) {
                continue;
            }
            if (Math.abs(wx - d.x * UNIT) <= d.w * UNIT / 2 && Math.abs(wy - d.y * UNIT) <= d.h * UNIT / 2) {
                return d;
            }
        }
        return null;
    }


    /** Opens a node's chapter and selects it, centring the map on it. */
    private void goTo(String key) {
        goTo(key, true);
    }

    private void goTo(String key, boolean sound) {
        ClientModel m = model();
        if (m == null) {
            return;
        }
        ClientModel.Chapter c = m.chapterOf.get(key);
        if (c != null && ClientProgress.chapterHidden(c.id)) {
            // a chapter hidden as a whole is not opened through links, images or requirement rows either
            return;
        }
        if (!ClientProgress.visible(key)) {
            // hidden quests stay hidden, also through links, images and requirement rows
            ProgressFeedback.locked();
            return;
        }
        ClientModel.Node n = m.nodesByKey.get(key);
        if (c == null || n == null) {
            return;
        }
        if (sound) {
            ProgressFeedback.click();
        }
        select(m.chapters.indexOf(c));
        float[] v = view(c);
        v[0] = (float) ((width - cardWidthNow()) / 2.0 - n.x * UNIT * v[2]);
        v[1] = (float) (height / 2.0 - n.y * UNIT * v[2]);
        boolean opening = selected == null;
        selected = key;
        if (opening) {
            foldRailForCard();
        }
    }

    private void select(int index) {
        rail.setOnly(false);
        ClientModel m = model();
        if (m != null && index >= 0 && index < m.chapters.size() && ClientProgress.chapterLocked(m.chapters.get(index).id)) {
            // a locked chapter is listed to show the hint, not to be entered
            return;
        }
        if (index >= 0 && index != chapterIndex && chapterIndex >= 0) {
            chapterHistory.addFirst(chapterIndex);
            // a new chapter starts its own trail; Backspace can still walk back to the chapters before it
            nodeHistory.clear();
        }
        applyChapter(index);
    }

    private void applyChapter(int index) {
        panView = null;
        chapterIndex = index;
        selected = null;
        cardT = 0;
        editor.resetForChapter();
        ClientModel m = model();
        ClientModel.Chapter ch = chapter();
        if (m != null && ch != null) {
            rememberChapter(ch);
        }
        Ui.applyBookLook(m == null || ch == null ? null : m.bookMeta(BookIndexLogic.effectiveBookId(ch)));
    }

    /** Keeps the open chapter by id, and per book, so another MOD's chapters never shift ours. */
    private static void rememberChapter(ClientModel.Chapter ch) {
        rememberChapter(BookIndexLogic.effectiveBookId(ch), ch.id);
    }

    /** The chapter last left open in a book (session cache, falling back to persisted client history). */
    static @Nullable String rememberedChapter(String bookId) {
        if (bookId == null || bookId.isEmpty()) {
            return null;
        }
        String mem = lastChapterByBook.get(bookId);
        return mem != null ? mem : BookOpenHistory.get().lastChapter(bookId);
    }

    /** Keeps a chapter by book and chapter id, for screens that open a chapter without a tree-selected chapter. */
    static void rememberChapter(String bookId, String chapterId) {
        if (chapterId == null || chapterId.isEmpty()) {
            return;
        }
        lastChapterKey = chapterId;
        if (bookId != null && !bookId.isEmpty()) {
            lastChapterByBook.put(bookId, chapterId);
            BookOpenHistory.get().recordChapter(bookId, chapterId);
        }
    }

    private static int indexOfChapter(String chapterId) {
        ClientModel m = ClientProgress.model();
        if (m == null || chapterId == null) {
            return -1;
        }
        for (int i = 0; i < m.chapters.size(); i++) {
            if (m.chapters.get(i).id.equals(chapterId)) {
                return i;
            }
        }
        return -1;
    }

    /** The chapters the rail lists: one book's when it was opened by id, else every book's. */
    private List<ClientModel.Chapter> chaptersInScope() {
        ClientModel m = model();
        if (m == null) {
            return List.of();
        }
        if (scopedBookId == null) {
            return m.chapters;
        }
        List<ClientModel.Chapter> out = new ArrayList<>();
        for (ClientModel.Chapter c : m.chapters) {
            if (scopedBookId.equals(BookIndexLogic.effectiveBookId(c))) {
                out.add(c);
            }
        }
        return out.isEmpty() ? m.chapters : out;
    }

    /** Backspace: the previous quest, else the previous chapter (FTB Quests' {@code BACKSPACE_HISTORY}). */
    private void back() {
        if (!nodeHistory.isEmpty()) {
            selected = nodeHistory.removeFirst();
            ProgressFeedback.click();
            return;
        }
        if (chapterHistory.isEmpty()) {
            return;
        }
        applyChapter(chapterHistory.removeFirst());
        ProgressFeedback.click();
    }

    /** Tab / Shift+Tab: the next or previous chapter in the list, folding groups aside. */
    private void cycleChapter(int direction) {
        ClientModel m = model();
        if (m == null || rail.chapters().isEmpty()) {
            return;
        }
        ClientModel.Chapter now = chapter();
        int at = rail.chapters().indexOf(now);
        int size = rail.chapters().size();
        int next = Math.floorMod(at < 0 ? (direction > 0 ? 0 : size - 1) : at + direction, size);
        // walk past locked rows: they are shown so their hint can be read, not to be opened
        for (int i = 0; i < size && ClientProgress.chapterLocked(rail.chapters().get(next).id); i++) {
            next = Math.floorMod(next + direction, size);
        }
        if (ClientProgress.chapterLocked(rail.chapters().get(next).id)) {
            return;
        }
        ClientModel.Chapter target = rail.chapters().get(next);
        select(m.chapters.indexOf(target));
        rail.resetScroll();
        ProgressFeedback.click();
    }

    private void zoomButton(ClientModel.Chapter ch, float[] v, int which) {
        ProgressFeedback.click();
        lastMapMove = Util.getMillis();
        switch (which) {
            case 0 -> VIEWS.put(ch.id, fitView(ch));
            case 1 -> zoomAt(v, width / 2.0, height / 2.0, 1 / 1.25f);
            default -> zoomAt(v, width / 2.0, height / 2.0, 1.25f);
        }
    }

    private long lastMapMove = -100_000;

    private boolean minimapShown() {
        return (dragging && moved) || Util.getMillis() - lastMapMove <= MINIMAP_HOLD;
    }
    private static final long MINIMAP_HOLD = 1200;

    private static void zoomAt(float[] v, double cx, double cy, float f) {
        float z = Mth.clamp(v[2] * f, 0.3f, 3f);
        float r = z / v[2];
        v[0] = (float) (cx - (cx - v[0]) * r);
        v[1] = (float) (cy - (cy - v[1]) * r);
        v[2] = z;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (confirmPrompt != null || searchOverlay().isOpen()) {
            return true;
        }
        ClientModel.Chapter ch = chapter();
        if (editor.dragged(mx, my, button, ch)) {
            return true;
        }
        if (dragging && ch != null) {
            if (!moved && Math.hypot(mx - dragStartX, my - dragStartY) > 3) {
                moved = true;
            }
            if (moved) {
                float[] v = view(ch);
                v[0] += (float) dx;
                v[1] += (float) dy;
                lastMapMove = Util.getMillis();
            }
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    /**
     * A quest whose details stay closed: an exclusive choice excluded it, or the pack hides it until it can be started.
     * Such a tile answers a click with the refusal shake and sound and never opens the card's page.
     */
    static boolean refusesDetails(ClientModel.Node n) {
        if (n == null) {
            return false;
        }
        State s = ClientProgress.state(n.key);
        return s == State.EXCLUDED || (s == State.LOCKED && n.hideDetailsUntilStartable);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (confirmPrompt != null || searchOverlay().isOpen()) {
            dragging = false;
            moved = false;
            return true;
        }
        ClientModel.Chapter ch = chapter();
        if (editor.released(mx, my, ch)) {
            dragging = false;
            moved = false;
            return true;
        }
        if (dragging && ch != null && !moved && !editActive()) {
            float[] v = view(ch);
            ClientModel.Node hit = null;
            for (ClientModel.Node n : ch.nodes.values()) {
                if (!ClientProgress.visible(n.key)) {
                    continue;
                }
                double sx = v[0] + n.x * UNIT * v[2];
                double sy = v[1] + n.y * UNIT * v[2];
                double half = NODE * n.size * v[2] / 2;
                if (Math.abs(mx - sx) <= half && Math.abs(my - sy) <= half) {
                    hit = n;
                }
            }
            if (hit == null) {
                for (ClientModel.Link l : ch.links) {
                    double sx = v[0] + l.x * UNIT * v[2];
                    double sy = v[1] + l.y * UNIT * v[2];
                    double half = NODE * l.size * v[2] / 2;
                    if (Math.abs(mx - sx) <= half && Math.abs(my - sy) <= half) {
                        goTo(l.node);
                        dragging = false;
                        return true;
                    }
                }
                ClientModel.Decoration d = decorationHit(ch, v, mx, my);
                if (d != null && d.clickNode != null) {
                    goTo(d.clickNode);
                    dragging = false;
                    return true;
                }
                if (d != null && d.clickUrl != null) {
                    dragging = false;
                    // vanilla's "open this link?" screen, then back here
                    PendingToasts.suspendOnce();
                    net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, d.clickUrl);
                    return true;
                }
                if (d != null && d.clickCommand != null) {
                    dragging = false;
                    var player = net.minecraft.client.Minecraft.getInstance().player;
                    if (player != null && player.connection != null) {
                        player.connection.sendCommand(d.clickCommand);
                    }
                    return true;
                }
                if (d != null && d.clickEvent != null) {
                    dragging = false;
                    CustomClicks.fire(d.clickEvent);
                    return true;
                }
                if (d != null && d.clickRecipe != null) {
                    dragging = false;
                    RecipeViewer viewer = RecipeViewer.Holder.get();
                    net.minecraft.world.item.Item item =
                            net.minecraft.core.registries.BuiltInRegistries.ITEM.get(d.clickRecipe);
                    if (viewer != null && item != net.minecraft.world.item.Items.AIR) {
                        viewer.showRecipes(new ItemStack(item));
                    }
                    return true;
                }
            }
            if (hit != null && hit.key.equals(selected) && hit.key.equals(pageClickKey)
                    && Util.getMillis() - pageClickAt < 350) {
                // a second click on the card's quest opens its page (edit mode opens the editor instead, above)
                pageClickKey = null;
                if (!refusesDetails(hit) && NodeQuickCard.hasPageContent(hit)) {
                    dragging = false;
                    GuidePageScreen.open(this, hit.key);
                    return true;
                }
            }
            if (hit != null) {
                pageClickKey = hit.key;
                pageClickAt = Util.getMillis();
            }
            String key = hit == null ? null : hit.key;
            if (key != null && !key.equals(selected)) {
                if (selected != null) {
                    nodeHistory.addFirst(selected);
                }
            }
            boolean opening = key != null && selected == null;
            selected = key;
            if (opening) {
                foldRailForCard();
            }
            if (hit != null) {
                if (refusesDetails(hit)) {
                    // a quest whose details are closed, or one an exclusive choice closed: the tile shakes and says so
                    shakes.put(hit.key, Util.getMillis());
                    ProgressFeedback.locked();
                } else {
                    ProgressFeedback.click();
                }
                keepVisible(v, hit);
            }
        }
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    /**
     * Slide the map just far enough that the selected node clears the card (240ms). It used to jump the node to the
     * middle of the free space, which threw the whole tree left on a click (the player found that jarring).
     */
    private void keepVisible(float[] v, ClientModel.Node n) {
        double half = NODE * n.size * v[2] / 2;
        double sx = v[0] + n.x * UNIT * v[2];
        double limit = width - cardWidthNow() - 16;
        if (sx + half > limit) {
            panView = v;
            panDistance = (float) -(sx + half - limit);
            panDone = 0;
            panStart = Util.getMillis();
        }
    }

    private float[] panView;
    /** Total slide and the part already applied: the slide is added frame by frame, so zoom, scroll and minimap input
     *  during it combine with it instead of being overwritten. */
    private float panDistance;
    private float panDone;
    private long panStart;
    private static final float PAN_MS = 240;

    /** Advances a running keepVisible slide; dragging the map stops it. */
    private void stepPan(float[] v) {
        if (panView != v) {
            return;
        }
        if (dragging) {
            panView = null;
            return;
        }
        float t = Math.min(1, (Util.getMillis() - panStart) / PAN_MS);
        float target = panDistance * ease(t);
        v[0] += target - panDone;
        panDone = target;
        if (t >= 1) {
            panView = null;
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (confirmPrompt != null) {
            return true;
        }
        if (searchOverlay().isOpen()) {
            searchOverlay().mouseScrolled(mx, my, scrollY);
            return true;
        }
        ClientModel m = model();
        if (m == null) {
            return super.mouseScrolled(mx, my, scrollX, scrollY);
        }
        if (mx < rail.railRight()) {
            rail.scrollByWheel((float) scrollY);
            return true;
        }
        if (cardT > 0 && quickCard.contains(mx, my)) {
            quickCard.scrollBy((float) scrollY);
            return true;
        }
        ClientModel.Chapter ch = chapter();
        if (ch == null) {
            return true;
        }
        float[] v = view(ch);
        lastMapMove = Util.getMillis();
        if (scrollX != 0) {
            // trackpads send both axes: pan (FTB Quests issue #2059 asked for this)
            v[0] += (float) (scrollX * 12);
            v[1] += (float) (scrollY * 12);
        } else if (Screen.hasControlDown()) {
            // FTB Quests' default wheel: a plain wheel pans, Ctrl zooms (QuestPanel.scrollPanel)
            zoomAt(v, mx, my, (float) Math.pow(1.15, scrollY));
        } else if (Screen.hasShiftDown()) {
            v[0] += (float) (scrollY * 12);
        } else {
            v[1] += (float) (scrollY * 12);
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (searchOverlay().isOpen()) {
            // the overlay is modal: typed characters belong to its field
            searchOverlay().charTyped(c, modifiers);
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (confirmPrompt != null) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                cancelConfirm();
            } else if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                runConfirm();
            }
            // the map's keys stay behind the card
            return true;
        }
        if (BookKeys.ctrl(BookKeys.FULL_SEARCH, key, scan)) {
            // checked before the overlay's own routing, so the same press that opens it also closes it
            ProgressFeedback.click();
            if (searchOverlay().isOpen()) {
                searchOverlay().close();
            } else {
                searchOverlay().open(this);
            }
            return true;
        }
        if (searchOverlay().isOpen()) {
            // the overlay is modal: every key is its field's (Escape and Enter are its own)
            searchOverlay().keyPressed(key, scan, modifiers);
            return true;
        }
        if (BookKeys.ctrl(BookKeys.SEARCH, key, scan)) {
            // from anywhere, including the chapter list's filter: the quest search gets the title row
            focusSearch();
            return true;
        }
        if (BookKeys.ctrl(BookKeys.PREFS, key, scan)) {
            ProgressFeedback.click();
            minecraft.setScreen(new SettingsScreen(this));
            return true;
        }
        if (BookKeys.plain(BookKeys.INFO, key, scan)) {
            showIds = !showIds;
            return true;
        }
        if (rail.filterBox() != null && rail.filterBox().isFocused()) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                rail.openFirstMatch();
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                rail.filterBox().setFocused(false);
                setFocused(null);
                return true;
            }
            // typing goes to the box (the open key must not close the screen mid-word)
            return rail.filterBox().keyPressed(key, scan, modifiers) || true;
        }
        if (searchBox != null && searchBox.isFocused()) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                nextMatch();
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            // typing goes to the box (the open key must not close the screen mid-word)
            return searchBox.keyPressed(key, scan, modifiers) || true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && searching()) {
            // a second Escape (the first blurred the field) puts the title back: clearing the text does the same
            searchBox.setValue("");
            // setValue does not run the responder, so clear the search's own state too
            query = "";
            matchCursor = -1;
            return true;
        }
        if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && searching()) {
            nextMatch();
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_E && EditorSession.allowed()
                && !Screen.hasControlDown() && !Screen.hasAltDown() && !Screen.hasShiftDown()) {
            editor.toggleEditor();
            return true;
        }
        if (editActive()) {
            ClientModel.Chapter ech = chapter();
            // the duplicate mapping is asked here, where BookKeysTest pins it; the rest is the editor's
            if (ech != null && key != org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                    && key != org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER
                    && BookKeys.ctrl(BookKeys.DUPLICATE, key, scan)) {
                editor.duplicateSelection(ech);
                return true;
            }
            if (ech != null && editor.keyPressed(key, scan, ech)) {
                return true;
            }
        }
        if (!editActive() && selected != null
                && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)) {
            ClientModel.Node n = model() == null ? null : model().nodesByKey.get(selected);
            if (n != null && refusesDetails(n)) {
                shakes.put(n.key, Util.getMillis());
                ProgressFeedback.locked();
                return true;
            }
            if (n != null && NodeQuickCard.hasPageContent(n)) {
                GuidePageScreen.open(this, n.key);
                return true;
            }
        }
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer != null && !hoverStack.isEmpty() && viewer.isBookmarkKey(key, scan)) {
            Boolean added = viewer.toggleBookmark(hoverStack);
            if (added != null && net.minecraft.client.Minecraft.getInstance().player != null) {
                net.minecraft.client.Minecraft.getInstance().player.displayClientMessage(Component.translatable(added
                        ? "screen.kuronami_guide.bookmark_added"
                        : "screen.kuronami_guide.bookmark_removed"), true);
            }
            return true;
        }
        if (viewer != null && !hoverStack.isEmpty()
                && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_R || key == org.lwjgl.glfw.GLFW.GLFW_KEY_U)) {
            // the viewer's own keys: R for how it is made, U for what it is used in
            ItemStack it = hoverStack;
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_R) {
                viewer.showRecipes(it);
            } else {
                viewer.showUses(it);
            }
            return true;
        }
        if (selected != null && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP
                || key == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN)) {
            // one cardful per press, for a body longer than the card (2026-10-22)
            int dir = key == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP ? -1 : 1;
            quickCard.pageScroll(dir);
            return true;
        }
        if (BookKeys.shift(BookKeys.PREV_CHAPTER, key, scan)) {
            cycleChapter(-1);
            return true;
        }
        if (BookKeys.plain(BookKeys.NEXT_CHAPTER, key, scan)) {
            cycleChapter(1);
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE) {
            back();
            return true;
        }
        ClientModel.Chapter mapChapter = chapter();
        if (mapChapter != null) {
            float[] v = view(mapChapter);
            if (BookKeys.plain(BookKeys.RECENTER, key, scan)) {
                // Pillar 6B: Space smart-focuses CLAIM -> OPEN -> ROOT (works on skill chapters too!) and toggles back to fit
                ProgressFeedback.click();
                smartFocusToggle(mapChapter);
                return true;
            }
            if (BookKeys.plain(BookKeys.ZOOM_IN, key, scan)) {
                zoomButton(mapChapter, v, 2);
                return true;
            }
            if (BookKeys.plain(BookKeys.ZOOM_OUT, key, scan)) {
                zoomButton(mapChapter, v, 1);
                return true;
            }
            if (BookKeys.plain(BookKeys.ZOOM_RESET, key, scan)) {
                zoomButton(mapChapter, v, 0);
                return true;
            }
            int pan = Screen.hasShiftDown() ? 64 : 24;
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT) {
                lastMapMove = Util.getMillis();
                v[0] += pan;
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT) {
                lastMapMove = Util.getMillis();
                v[0] -= pan;
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_UP) {
                lastMapMove = Util.getMillis();
                v[1] += pan;
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
                lastMapMove = Util.getMillis();
                v[1] -= pan;
                return true;
            }
        }
        if (ClientProgress.OPEN_KEY.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scan, int modifiers) {
        if (BookKeys.LINK.matches(key, scan)) {
            editor.releaseLinkKey();
        }
        return super.keyReleased(key, scan, modifiers);
    }

    /** Escape, the open key and the close button leave the book: one quiet click, not a silence. */
    @Override
    public void onClose() {
        ProgressFeedback.click();
        super.onClose();
    }

    @Override
    public void removed() {
        ClientModel.Chapter open = chapter();
        if (open != null) {
            rememberChapter(open);
        }
        GlassPanel.release();
        // restored whatever a suspension says: the next guide screen re-applies its own look in init()
        Ui.applyBookLook((ClientModel.BookMeta) null);
        ProgressFeedback.setClickSoundOverride(null);
        // release the toasts queued while the book was up, unless this leave is a hop to a page or a confirm
        // screen (the screen is still current when removed() runs, so the flush bypasses the suppression)
        PendingToasts.flushIfNotSuspended(() -> {
            QuestToast.flushPending();
            ExperienceToast.flushPending();
            RewardToast.flushPending();
        });
        super.removed();
    }

    // ------------------------------------------------------------------ drawing helpers

    private final Map<String, Map<String, Integer>> depthCache = new HashMap<>();
    private Object depthModel;

    /** Steps from the chapter's start (root nodes, else nodes needing nothing), walking links in either direction. */
    private Map<String, Integer> depths(ClientModel.Chapter ch) {
        if (depthModel != ClientProgress.model()) {
            depthCache.clear();
            depthModel = ClientProgress.model();
        }
        return depthCache.computeIfAbsent(ch.id, k -> {
            Map<String, java.util.List<String>> links = new HashMap<>();
            java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
            Map<String, Integer> d = new HashMap<>();
            boolean anyRoot = ch.nodes.values().stream().anyMatch(n -> n.root);
            for (ClientModel.Node n : ch.nodes.values()) {
                for (String r : n.requireKeys) {
                    links.computeIfAbsent(n.key, x -> new ArrayList<>()).add(r);
                    links.computeIfAbsent(r, x -> new ArrayList<>()).add(n.key);
                }
                if (anyRoot ? n.root : n.requireKeys.isEmpty()) {
                    d.put(n.key, 0);
                    queue.add(n.key);
                }
            }
            while (!queue.isEmpty()) {
                String at = queue.poll();
                for (String next : links.getOrDefault(at, List.of())) {
                    if (!d.containsKey(next)) {
                        d.put(next, d.get(at) + 1);
                        queue.add(next);
                    }
                }
            }
            return d;
        });
    }

    /**
     * One line from an earlier node to a later one, worked out once per frame: its two ends and its colour. {@code
     * role}: 0 = nothing in focus, 1 = into the focused node (what it needs), 2 = out of it (what it opens), 3 =
     * unrelated while something is in focus.
     */
    record LineDraw(float x1, float y1, float x2, float y2, float w, float casing, int color, int role, float open) {
    }

    /**
     * Straight conveyor belts from the centre of the earlier tile to the centre of the later one, chevrons moving
     * towards the later quest (2026-10-20, the player, after FTB Quests: a line with one arrowhead at its end only told
     * its direction at that end, and once the other lines dimmed the head and the bar came apart). Straight because the
     * books come from FTB Quests, whose authors laid out their trees for straight lines: the elbows of 2026-10-18
     * invented routes that ran through other tiles and merged siblings into one trunk. Since 2026-10-20 the ends run to
     * the tiles' centres instead of their edges (the player: the ends looked bad): the lines are drawn before the
     * tiles, so each tile covers the end that runs in under it. Widths come from {@link BeltMetrics}: map units, so the
     * belt and its chevrons keep the same share of a tile at every zoom, with a small floor at the tightest zoom.
     */
    private LineDraw lineGeometry(ClientModel.Node p, ClientModel.Node n, int color, int role, float open, float zoom) {
        float x1 = (float) (editor.editX(p) * UNIT);
        float y1 = (float) (editor.editY(p) * UNIT);
        float x2 = (float) (editor.editX(n) * UNIT);
        float y2 = (float) (editor.editY(n) * UNIT);
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1) {
            return null;
        }
        float w = BeltMetrics.width(NODE, zoom);
        float casing = BeltMetrics.casing(NODE, zoom);
        // a line whose ends are both off screen is still drawn while any part of its belt crosses the view; one that
        // misses it is dropped before it is built, so a big chapter allocates only for what shows
        if (!MapCull.segmentVisible(x1, y1, x2, y2, viewLeft, viewTop, viewRight, viewBottom, w / 2 + casing + 1)) {
            return null;
        }
        return new LineDraw(x1, y1, x2, y2, w, casing, color, role, open);
    }

    static void drawLine(GuiGraphics g, LineDraw l, boolean casing) {
        float dx = l.x2 - l.x1;
        float dy = l.y2 - l.y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        int color = switch (l.role) {
            case 1 -> LINE_REQUIRES;
            case 2 -> LINE_UNLOCKS;
            default -> l.color;
        };
        float alpha = l.role == 3 ? 0.35f : 1f;
        g.pose().pushPose();
        g.pose().translate(l.x1, l.y1, 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        // one piece per line (casing, then the belt), so a dimmed line fades as a whole and nothing overlaps itself
        if (casing) {
            int c = Tiles.withAlpha(LINE_CASING_COLOR, alpha * ((LINE_CASING_COLOR >>> 24) / 255f));
            fillLine(g, 0, len, l.w + 2 * l.casing, c);
        } else {
            // the pattern is pinned to the map, not to the line's start: lines that run along the same track (a
            // column of quests all feeding one tile) show their chevrons on top of each other instead of a solid bar
            float along = (l.x1 * dx + l.y1 * dy) / len;
            // 2026-10-20 (the player): only the lines around the hovered or selected node flow, like FTB Quests, so a
            // resting map is still and the one node being read is the one that moves; the other lines keep the map
            // anchor alone, so their chevrons still line up with their neighbours'
            float phase = -along;
            if (l.role == 1 || l.role == 2) {
                phase += (Util.getMillis() % 1_000_000L) / 1000f * BELT_SPEED * l.w;
            }
            if (l.open >= 0) {
                // the way just opened: colour runs in from the earlier tile over the closed belt
                float e = ease(l.open);
                Tiles.belt(g, len * e, len, l.w, phase - len * e, Tiles.withAlpha(LINE_CLOSED, alpha));
                Tiles.belt(g, 0, len * e, l.w, phase, Tiles.withAlpha(color, alpha));
            } else {
                Tiles.belt(g, 0, len, l.w, phase, Tiles.withAlpha(color, alpha));
            }
        }
        g.pose().popPose();
    }

    /** A straight run along the x axis of the current pose, centred on it. */
    private static void fillLine(GuiGraphics g, float from, float to, float w, int argb) {
        if (to <= from) {
            return;
        }
        g.pose().pushPose();
        g.pose().translate(from, -w / 2f, 0);
        g.pose().scale((to - from) / 64f, w / 4f, 1);
        g.fill(0, 0, 64, 4, argb);
        g.pose().popPose();
    }

    private String trim(String s, int w) {
        if (Ui.textWidth(font, s) <= w) {
            return s;
        }
        int room = Ui.textRoom(w);
        return font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
    }

    private static float ease(float t) {
        float u = 1 - t;
        return 1 - u * u * u;
    }

    private static int lerpColor(int a, int b, float t) {
        int r = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 255;
            int cb = (b >>> shift) & 255;
            r |= ((int) (ca + (cb - ca) * t) & 255) << shift;
        }
        return r;
    }
}
