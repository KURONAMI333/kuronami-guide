package com.kuronami.guide.client;

import com.kuronami.guide.giver.GiverOpen;
import com.kuronami.guide.giver.GiverTarget;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Wave X3A stand-in for the progression screen: the full tree map lands in a later wave, so this class
 * keeps the public routing (the gates, the index-versus-tree choice, the giver targets) and opens the
 * reading screens that exist today. Opening the tree itself shows this screen's quiet title page until
 * the map returns.
 */
public class ProgressScreen extends GuideScreen {

    static final int UNIT = 24;      // GUI px per grid unit (FTB Quests positions)
    static final int NODE = 20;      // GUI px of a size-1 node

    static int LINE_OPEN = 0xFF9C9CA3;
    static int LINE_CLOSED = 0xFF797E89;
    /** The closed line on a node under the mouse: brighter than {@link #LINE_OPEN}, which is brighter than closed. */
    static int LINE_CLOSED_ON = 0xFFA9AFB9;
    static int LINE_REQUIRES = 0xFF5BC8E8;
    static int LINE_UNLOCKS = 0xFFF2C230;
    static int LINE_CASING_COLOR = 0xE6313338;

    private static int lastChapter = -1;
    private static boolean tourResting;
    private static Double tourPointerX;
    private static Double tourPointerY;

    public ProgressScreen() {
        super(Component.translatable("screen.kuronami_guide.title"));
    }

    static String currentChapterId() {
        ClientModel m = ClientProgress.model();
        return m == null || lastChapter < 0 || lastChapter >= m.chapters.size()
                ? null : m.chapters.get(lastChapter).id;
    }

    /** Called on logout so another server starts with fresh cameras. */
    public static void clearViews() {
        lastChapter = -1;
    }

    void onHotReload() {
    }

    static void paletteChanged() {
        LINE_CASING_COLOR = 0xE6000000 | (Ui.GROUND & 0xFFFFFF);
    }

    record LineDraw(float x1, float y1, float x2, float y2, float w, float casing, int color, int role, float open) {
    }

    static void drawLine(GuiGraphicsExtractor g, LineDraw l, boolean casing) {
        // The belts return with the tree map in a later wave.
    }

    static boolean tourResting() {
        return tourResting;
    }

    static void tourResting(boolean resting) {
        tourResting = resting;
    }

    static void tourPointer(int x, int y) {
        tourPointerX = (double) x;
        tourPointerY = (double) y;
    }

    static void tourPointerClear() {
        tourPointerX = null;
        tourPointerY = null;
    }

    @Override
    protected void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        g.centeredText(font, title, width / 2, height / 2 - 4, Ui.TEXT);
    }

    /**
     * Opens the book where the player left it. The team's lock (FTB Quests' {@code locked}) refuses only opening: a
     * book already on screen keeps working, as progress keeps counting on the server.
     */
    public static void open() {
        if (refused()) {
            return;
        }
        ClientModel m = ClientProgress.model();
        String last = currentChapterId();
        ClientModel.Chapter chapter = last == null || m == null ? null
                : m.chapters.stream().filter(c -> c.id.equals(last)).findFirst().orElse(null);
        if (chapter != null && BookIndexLogic.indexLayoutOf(m,
                BookIndexLogic.effectiveBookId(chapter)) != null) {
            BookSpreadIndexScreen.open(null, BookIndexLogic.effectiveBookId(chapter), chapter.id);
            return;
        }
        ProgressFeedback.click();
        GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ProgressScreen());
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
            if (m != null && BookIndexLogic.visibleBooks(m).size() >= 2) {
                if (refused()) {
                    return;
                }
                PendingToasts.suspendOnce();
                ProgressFeedback.click();
                GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new BookLibraryScreen(null));
                return;
            }
            open();
            return;
        }
        if (m == null || refused()) {
            return;
        }
        List<ClientModel.Chapter> chapters = BookIndexLogic.chaptersOf(m, bookId, null);
        if (chapters.isEmpty()) {
            open();
            return;
        }
        String wanted = BookIndexLogic.effectiveBookId(chapters.get(0));
        if (BookIndexLogic.indexLayoutOf(m, wanted) != null) {
            BookSpreadIndexScreen.open(null, wanted, chapters.get(0).id);
        } else {
            openTree(wanted, chapters.get(0).id);
        }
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
                ? Component.translatable("screen.kuronami_guide.book_locked")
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
        ClientModel m = ClientProgress.model();
        ClientModel.Node node = m == null ? null : m.nodesByKey.get(key);
        if (node != null && !refusesDetails(node)) {
            if (sound) {
                ProgressFeedback.click();
            }
            GuidePageScreen.open(null, key);
            return;
        }
        ClientModel.Chapter chapter = m == null ? null : m.chapterOf.get(key);
        if (chapter != null && BookIndexLogic.indexLayoutOf(m,
                BookIndexLogic.effectiveBookId(chapter)) != null) {
            if (sound) {
                ProgressFeedback.click();
            }
            BookSpreadIndexScreen.open(null, BookIndexLogic.effectiveBookId(chapter), chapter.id);
            return;
        }
        if (sound) {
            ProgressFeedback.click();
        }
        GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ProgressScreen());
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
        ClientModel m = ClientProgress.model();
        ClientModel.Chapter chapter = m == null ? null
                : m.chapters.stream().filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
        if (chapter != null && BookIndexLogic.indexLayoutOf(m,
                BookIndexLogic.effectiveBookId(chapter)) != null) {
            BookSpreadIndexScreen.open(parent, BookIndexLogic.effectiveBookId(chapter), chapter.id);
            return;
        }
        remember(chapter);
        // only a hop that actually leaves suspends: the page we leave must not flush its queued toasts, and a
        // refusal above leaves none behind
        PendingToasts.suspendOnce();
        ProgressFeedback.click();
        GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ProgressScreen());
    }

    /**
     * Opens the tree on one book's chapter (the spread index's tree switch). The book's own index form never
     * reroutes this: it is the explicit way out of the index onto the map.
     */
    public static void openTree(String bookId, String chapterId) {
        if (refused()) {
            return;
        }
        ClientModel m = ClientProgress.model();
        remember(m == null ? null
                : m.chapters.stream().filter(c -> c.id.equals(chapterId)).findFirst().orElse(null));
        PendingToasts.suspendOnce();
        ProgressFeedback.click();
        GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ProgressScreen());
    }

    /** Opens the tree on one quest (a spread page's tree switch); the explicit map route, never rerouted. */
    public static void openTreeAt(String nodeKey) {
        openAt(nodeKey, true);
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
        GiverTarget target = GiverTarget.decode(encoded);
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
        String bookId = BookIndexLogic.effectiveBookId(chapter);
        boolean indexed = BookIndexLogic.indexLayoutOf(m, bookId) != null;
        switch (GiverOpen.mode(target, ClientProgress.chapterAlwaysHidden(chapter.id),
                !ClientProgress.chapterLocked(chapter.id), visible)) {
            case NODE -> {
                if (indexed) {
                    ClientModel.Node n = m.nodesByKey.get(target.id());
                    if (n != null && !refusesDetails(n)) {
                        GuidePageScreen.open(null, target.id());
                    } else {
                        BookSpreadIndexScreen.open(null, bookId, chapter.id);
                    }
                } else {
                    openAt(target.id());
                }
            }
            case CHAPTER -> {
                remember(chapter);
                if (indexed) {
                    BookSpreadIndexScreen.open(null, bookId, chapter.id);
                } else {
                    PendingToasts.suspendOnce();
                    ProgressFeedback.click();
                    GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ProgressScreen());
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
        ProgressFeedback.click();
        GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ProgressScreen());
    }

    static boolean refusesDetails(ClientModel.Node n) {
        if (n == null) {
            return false;
        }
        State s = ClientProgress.state(n.key);
        return s == State.EXCLUDED || (s == State.LOCKED && n.hideDetailsUntilStartable);
    }

    private static void remember(ClientModel.Chapter chapter) {
        ClientModel m = ClientProgress.model();
        if (m == null || chapter == null) {
            return;
        }
        for (int i = 0; i < m.chapters.size(); i++) {
            if (m.chapters.get(i) == chapter) {
                lastChapter = i;
                return;
            }
        }
    }
}
