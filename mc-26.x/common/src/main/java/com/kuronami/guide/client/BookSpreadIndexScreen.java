package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.InputConstants;

import com.kuronami.guide.api.client.BookScreenFactory;
import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static com.kuronami.guide.client.BookIndexLogic.*;

/**
 * A book opened on its spread: the left page carries the book, its progress and its chapters, the right page the
 * chosen chapter's entries under a search field, and the fore-edge its bookmarks. A book whose index is a flat
 * list ({@code index}) shows every entry in one flow over the two pages instead. The pure half (paging,
 * badges, filtering, routing) lives in {@link BookIndexLogic} so it can be tested without a client.
 */
public final class BookSpreadIndexScreen extends GuideScreen {

    private static final int ROW_H = 16;
    private static final int ROW_GAP = 2;
    private static final int FOOTER_H = 16;

    private final Screen parent;
    private final String bookIdParam;
    private final String chapterIdParam;
    private String bookId;
    private ClientModel.BookMeta meta;
    private BookAppearance.Resolved resolved;
    private List<ClientModel.Chapter> bookChapters = List.of();
    private String selectedChapterId;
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
    private int lastTabRight;
    private GuidePageLayout.Rect lastLeft;
    private GuidePageLayout.Rect lastRight;
    /** The bookmark tabs drawn this render, with their node keys, for the right-click removal. */
    private final List<GuidePageLayout.Rect> bookmarkHits = new ArrayList<>();
    private final List<String> bookmarkHitKeys = new ArrayList<>();
    /** The scale the last frame was drawn at (the screen fit, or 1 in compact mode): presses convert back through it. */
    private float spreadScale = 1f;
    /** When the screen first opened, for decoration drift and pulse (a resize's init keeps it). */
    private long openedAtNanos;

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
        java.util.Optional<net.minecraft.client.gui.screens.Screen> bookScreen = GuideClientApi.createBookScreen(
                book == null ? null : book.shell().screen(),
                new BookScreenFactory.Context(parent, wanted, wantedChapter, null));
        if (bookScreen.isPresent()) {
            ProgressFeedback.bookOpening(book == null ? null : book.openSound());
            GuiCompat.setScreen(Minecraft.getInstance(), bookScreen.get());
            return;
        }
        // a canvas book draws its own screen and plays its own opening sound there
        if (CanvasBookScreen.openIfCanvas(parent, wanted, wantedChapter, null)) {
            return;
        }
        ProgressFeedback.bookOpening(book == null ? null : book.openSound());
        GuiCompat.setScreen(Minecraft.getInstance(), new BookSpreadIndexScreen(parent, bookId, chapterId));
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
        if (bookId != null && selectedChapterId != null) {
            ProgressScreen.rememberChapter(bookId, selectedChapterId);
        }
        boolean hasLanding = meta != null && meta.landingText() != null && !meta.landingText().isBlank();
        introMode = previousSelected == null ? hasLanding && pureReading(m) : previousIntro && hasLanding;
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
        addWidget(field);
        Ui.applyBookLook(meta);
        if (openedAtNanos == 0) {
            openedAtNanos = System.nanoTime();
        }
    }

    /** A live bundle change: re-read the book; close when its chapters are gone. */
    void onHotReload() {
        rebuildWidgets();
        if (bookChapters.isEmpty() && ClientProgress.model() != null) {
            GuiCompat.setScreen(Minecraft.getInstance(), parent);
        }
    }

    /** The chapter the index starts on: the named one when it is here, else the first the player may open. */
    private String pickChapter(ClientModel m) {
        if (m == null || bookChapters.isEmpty()) {
            return null;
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
    public void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        clicks.clear();
        hoverStack = ItemStack.EMPTY;
        hoverTip = null;
        ClientModel m = ClientProgress.model();
        BookShell shell = resolvedShell();
        BookShell.FrameSpec frame = shell.frame();
        FrameRenderContext backdropCtx = new FrameRenderContext(g, bookId, "spread", "index", width, height,
                0, 0, width, height, mouseX, mouseY, partialTick, elapsedSeconds());
        FrameDraw.drawBackdrop(g, width, height, shell, backdropCtx, () -> renderBlurredBackground(partialTick));
        if (m == null || resolved == null) {
            FrameDraw.drawFrame(g, noSurfaceCopy(frame), backdropCtx, () -> { });
            return;
        }
        BookAppearance.Metrics baseMt = resolved.metrics();
        BookAppearance.Metrics mt = BookAppearance.responsive(width, height, baseMt, BookAppearance.compact(bookId));
        lastBookX = (width - mt.bookW()) / 2;
        lastBookY = (height - mt.bookH()) / 2;
        lastBookW = mt.bookW();
        lastBookH = mt.bookH();
        lastTabRight = lastBookX + mt.bookmarkX() + mt.bookmarks().w();
        FrameRenderContext bookCtx = new FrameRenderContext(g, bookId, "spread", "index", width, height,
                lastBookX, lastBookY, lastBookW, lastBookH, mouseX, mouseY, partialTick, elapsedSeconds());
        FrameDraw.drawFrame(g, noSurfaceCopy(frame), bookCtx, () -> { });
        // the same responsive size the page spread uses, around the same centre, so this book is exactly as
        // large there as on a page; every press converts back through spreadScale
        spreadScale = BookAppearance.spreadScale(width, height, baseMt, BookAppearance.compact(bookId));
        int umx = spreadScale == 1f ? mouseX
                : Math.round(width / 2f + (mouseX - width / 2f) / spreadScale);
        int umy = spreadScale == 1f ? mouseY
                : Math.round(height / 2f + (mouseY - height / 2f) / spreadScale);
        g.pose().pushMatrix();
        if (spreadScale != 1f) {
            g.pose().translate(width / 2f, height / 2f);
            g.pose().scale(spreadScale, spreadScale);
            g.pose().translate(-width / 2f, -height / 2f);
        }
        BookAppearance.drawBook(g, resolved, lastBookX, lastBookY, mt);

        GuidePageLayout.Rect leftPage = new GuidePageLayout.Rect(lastBookX + mt.leftPage().x(),
                lastBookY + mt.leftPage().y(), mt.leftPage().w(), mt.leftPage().h());
        GuidePageLayout.Rect rightPage = new GuidePageLayout.Rect(lastBookX + mt.rightPage().x(),
                lastBookY + mt.rightPage().y(), mt.rightPage().w(), mt.rightPage().h());
        lastLeft = contentOf(leftPage, mt, true);
        lastRight = contentOf(rightPage, mt, false);

        if (indexMode) {
            drawFlat(g, m, mt, umx, umy);
        } else {
            drawSpreadLeft(g, m, mt, umx, umy);
            drawSpreadRight(g, m, mt, umx, umy);
        }
        if (chromeOn(frame.chrome().bookmarks())) {
            drawBookmarks(g, m, mt, umx, umy);
        }
        if (chromeOn(frame.chrome().sizeToggle())) {
            drawSizeToggle(g, mt, umx, umy);
        }
        g.pose().popMatrix();
        FrameDraw.drawForeground(g, frame, bookCtx);
        if (!searchOverlay().isOpen()) {
            if (!hoverStack.isEmpty()) {
                g.setTooltipForNextFrame(font, hoverStack, mouseX, mouseY);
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

    private void drawSpreadLeft(GuiGraphicsExtractor g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        GuidePageLayout.Rect c = lastLeft;
        int y = drawBookHeader(g, mt, c, mouseX, mouseY, true);
        int footerY = c.y() + c.h() - FOOTER_H;
        if (introMode) {
            drawIntro(g, mt, c, y, footerY);
            drawBookProgress(g, m, c.x(), footerY - 22, c.w());
            return;
        }
        if (progressBarShown()) {
            drawBookProgress(g, m, c.x(), y, c.w());
            y += 22;
        }
        Ui.textCenter(g, font, boldLabel("screen.kuronami_guide.book_chapters"), c.x() + c.w() / 2, y, Ui.BRIGHT);
        BookAppearance.drawSeparator(g, resolved, c.x() + c.w() / 2, y + 9, c.w());
        y += 19;
        int cap = rowCapacity(y, footerY, ROW_H, ROW_GAP);
        chapterPage = clampPage(chapterPage, bookChapters.size(), cap);
        for (ClientModel.Chapter chapter : pageSlice(bookChapters, chapterPage, cap)) {
            drawChapterRow(g, m, chapter, c.x(), y, c.w(), mouseX, mouseY);
            y += ROW_H + ROW_GAP;
        }
        drawPager(g, mt, c.x(), footerY + 1, c.w(), chapterPage, pageCount(bookChapters.size(), cap),
                () -> chapterPage = clampPage(chapterPage - 1, bookChapters.size(), cap), mouseX, mouseY,
                () -> chapterPage = clampPage(chapterPage + 1, bookChapters.size(), cap));
    }

    private void drawIntro(GuiGraphicsExtractor g, BookAppearance.Metrics mt, GuidePageLayout.Rect c, int y, int footerY) {
        BookAppearance.Separator sep = mt.separator();
        BookAppearance.drawSeparator(g, resolved, c.x() + c.w() / 2, y, c.w());
        y += sep.h() + 8;
        int limit = footerY - 30;
        for (String line : GuidePageLayout.wrapLines(meta == null || meta.landingText() == null ? "" : meta.landingText(),
                c.w(), c.w(), s -> Ui.textWidthScaled(font, s, 1f))) {
            if (y + 9 > limit) {
                break;
            }
            Ui.text(g, font, line, c.x(), y, Ui.TEXT);
            y += 13;
        }
    }

    private void drawSpreadRight(GuiGraphicsExtractor g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        GuidePageLayout.Rect c = lastRight;
        int footerY = c.y() + c.h() - FOOTER_H;
        drawSearchField(g, c, mouseX, mouseY);
        int y = c.y() + 18;
        Ui.textCenter(g, font, boldLabel("screen.kuronami_guide.book_entries"), c.x() + c.w() / 2, y, Ui.BRIGHT);
        BookAppearance.drawSeparator(g, resolved, c.x() + c.w() / 2, y + 9, c.w());
        y += 19;
        List<ClientModel.Node> entries = filterEntries(entriesOf(selectedChapter()));
        int cap = rowCapacity(y, footerY, ROW_H, ROW_GAP);
        entryPage = clampPage(entryPage, entries.size(), cap);
        for (ClientModel.Node node : pageSlice(entries, entryPage, cap)) {
            drawEntryRow(g, m, node, c.x(), y, c.w(), mouseX, mouseY);
            y += ROW_H + ROW_GAP;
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
    private void drawFlat(GuiGraphicsExtractor g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        GuidePageLayout.Rect left = lastLeft;
        GuidePageLayout.Rect right = lastRight;
        int footerY = left.y() + left.h() - FOOTER_H;
        int y = drawBookHeader(g, mt, left, mouseX, mouseY, true);
        List<ClientModel.Node> all = new ArrayList<>();
        for (ClientModel.Chapter chapter : bookChapters) {
            all.addAll(entriesOf(chapter));
        }
        List<ClientModel.Node> filtered = filterEntries(all);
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
            BookAppearance.Separator sep = mt.separator();
            BookAppearance.drawSeparator(g, resolved, left.x() + left.w() / 2, y, left.w());
            int ly = y + sep.h() + 8;
            int limit = footerY - 30;
            for (String line : GuidePageLayout.wrapLines(meta.landingText(), left.w(), left.w(),
                    s -> Ui.textWidthScaled(font, s, 1f))) {
                if (ly + 9 > limit) {
                    break;
                }
                Ui.text(g, font, line, left.x(), ly, Ui.TEXT);
                ly += 13;
            }
            drawBookProgress(g, m, left.x(), footerY - 22, left.w());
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
        int leftCap = rowCapacity(y, footerY, ROW_H, ROW_GAP);
        int perSpread = leftCap + rowCapacity(right.y() + 37, footerY, ROW_H, ROW_GAP);
        flatPage = clampPage(flatPage, filtered.size(), perSpread);
        int from = flatPage * perSpread;
        int rowY = y;
        for (int i = from; i < Math.min(filtered.size(), from + leftCap); i++) {
            drawEntryRow(g, m, filtered.get(i), left.x(), rowY, left.w(), mouseX, mouseY);
            rowY += ROW_H + ROW_GAP;
        }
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
    private int drawBookHeader(GuiGraphicsExtractor g, BookAppearance.Metrics mt, GuidePageLayout.Rect c, int mouseX,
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
            iconButton(g, "book", Ui.MUTED, c.x() + 22, y, 18, 11,
                    List.of(Component.translatable("screen.kuronami_guide.book_library")), mouseX, mouseY,
                    () -> GuiCompat.setScreen(Minecraft.getInstance(), new BookLibraryScreen(this)));
        }
        String title = meta == null || meta.title() == null || meta.title().isBlank()
                ? Component.translatable("screen.kuronami_guide.book_index").getString() : meta.title();
        int right = c.x() + c.w();
        boolean showTree = switches && chromeOn(frame.chrome().treeButton())
                && !(meta != null && !meta.openWithoutBook() && pureReading(headerModel));
        boolean showSettings = chromeOn(frame.chrome().settingsButton());
        boolean showIntro = switches && meta != null && meta.landingText() != null && !meta.landingText().isBlank();
        // the switches stack leftwards from the right edge: tree, settings, then the intro
        int cursor = right;
        if (showTree) {
            int bx = cursor - 18;
            boolean over = mouseX >= bx && mouseX < bx + 18 && mouseY >= y && mouseY < y + 18;
            if (over) {
                Ui.surface(g, bx, y, 18, 18, Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.page_tree"));
            }
            Tiles.icon(g, "tree", bx + (18 - 11) / 2f, y + (18 - 11) / 2f, 11, over ? Ui.BRIGHT : Ui.MUTED);
            clicks.add(new Click(bx, y, 18, 18, () -> ProgressScreen.openTree(bookId, selectedChapterId)));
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
                GuiCompat.setScreen(Minecraft.getInstance(), new SettingsScreen(this));
            }));
            cursor -= 22;
        }
        if (showIntro) {
            int bx = cursor - 18;
            boolean over = mouseX >= bx && mouseX < bx + 18 && mouseY >= y && mouseY < y + 18;
            if (over) {
                Ui.surface(g, bx, y, 18, 18, Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.book_intro"));
            }
            Ui.textCenter(g, font, "i", bx + 9, y + 5, over ? Ui.BRIGHT : Ui.MUTED);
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
        return meta == null || meta.features() == null || meta.features().unreadMarks();
    }

    private boolean progressBarShown() {
        return meta == null || meta.features() == null || meta.features().progressBar();
    }

    private boolean chapterProgressShown() {
        return BookIndexLogic.chapterProgressShown(meta == null ? null : meta.features());
    }

    /** The book's progress: its label and value over the bar. */
    private void drawBookProgress(GuiGraphicsExtractor g, ClientModel m, int x, int y, int w) {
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

    private void drawChapterRow(GuiGraphicsExtractor g, ClientModel m, ClientModel.Chapter chapter, int x, int y, int w,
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
        Stats stats = stats(states, read);
        ChapterBadge badge = badgeFor(stats);
        int badgeW = badgeWidth(g, badge, stats);
        if (chapter.iconTexture != null) {
            Tiles.textureIcon(g, chapter.iconTexture, x, y + 2, 12);
        } else if (!chapter.icon.isEmpty()) {
            drawItem(g, chapter.icon, x, y + 2, 12);
        }
        int tx = x + 16;
        String title = trim(chapter.title.getString(), Math.max(12, w - 16 - badgeW - 4));
        boolean locked = ClientProgress.chapterLocked(chapter.id);
        Ui.text(g, font, selected && !locked ? boldFit(title, Math.max(12, w - 16 - badgeW - 4)) : title, tx, y + 4, locked ? Ui.DIM : selected ? Ui.BRIGHT : Ui.TEXT);
        drawChapterBadge(g, badge, stats, x + w - badgeW, y + 3, badgeW);
        clicks.add(new Click(x, y, w, ROW_H, () -> {
            selectedChapterId = chapter.id;
            ProgressScreen.rememberChapter(bookId, chapter.id);
            entryPage = 0;
            introMode = false;
            Ui.applyBookLook(m.bookMeta(BookIndexLogic.effectiveBookId(chapter)));
            ProgressFeedback.click();
        }));
    }

    private void drawEntryRow(GuiGraphicsExtractor g, ClientModel m, ClientModel.Node node, int x, int y, int w,
                              int mouseX, int mouseY) {
        boolean locked = ProgressScreen.refusesDetails(node);
        EntryBadge badge = entryBadge(ClientProgress.state(node.key), BookReadState.get().isRead(node.key, node.readByDefault));
        int badgeW = entryBadgeWidth(g, badge);
        if (node.iconTexture != null) {
            Tiles.textureIcon(g, node.iconTexture, x, y + 2, 12);
        } else if (node.iconEntity != null) {
            Tiles.textureIcon(g, node.iconEntity, x, y + 2, 12);
        } else if (!node.icon.isEmpty()) {
            drawItem(g, node.icon, x, y + 2, 12);
        }
        int tx = x + 16;
        String title = trim(node.title.getString(), Math.max(12, w - 16 - badgeW - 4));
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW_H;
        Ui.text(g, font, title, tx, y + 4, locked ? Ui.DIM : over ? Ui.BRIGHT : Ui.TEXT);
        drawEntryBadge(g, badge, node, x + w - badgeW, y + 2, badgeW);
        clicks.add(new Click(x, y, w, ROW_H, () -> {
            if (ProgressScreen.refusesDetails(node)) {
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

    private int badgeWidth(GuiGraphicsExtractor g, ChapterBadge badge, Stats stats) {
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

    private void drawChapterBadge(GuiGraphicsExtractor g, ChapterBadge badge, Stats stats, int x, int y, int w) {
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

    private int entryBadgeWidth(GuiGraphicsExtractor g, EntryBadge badge) {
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

    private void drawEntryBadge(GuiGraphicsExtractor g, EntryBadge badge, ClientModel.Node node, int x, int y, int w) {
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
    static void diamond(GuiGraphicsExtractor g, int cx, int cy, int size, int argb) {
        int half = Math.max(1, size / 2);
        for (int r = -half; r <= half; r++) {
            int width = (half - Math.abs(r)) * 2 + 1;
            width = Math.min(width, size);
            g.fill(cx - width / 2, cy + r, cx - width / 2 + width, cy + r + 1, argb);
        }
    }

    private void drawSearchField(GuiGraphicsExtractor g, GuidePageLayout.Rect c, int mouseX, int mouseY) {
        Ui.surface(g, c.x() - 1, c.y() - 1, c.w() + 2, 16, Ui.R2, Ui.OVERLAY_1);
        field.setX(c.x() + 3);
        field.setY(c.y() + 2);
        field.setWidth(Math.max(20, c.w() - 6));
        GuiCompat.renderWidget(g, field, mouseX, mouseY, 0);
    }

    /** The page-turn row: the sheet's own turn arrows each side (where there is a page to turn to) and the
     *  count between them. */
    private void drawPager(GuiGraphicsExtractor g, BookAppearance.Metrics mt, int x, int y, int w, int page, int pages,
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
    private void pagerArrow(GuiGraphicsExtractor g, BookAppearance.Metrics mt, BookAppearance.Arrow arrow, int x, int y,
                            int mouseX, int mouseY, Runnable action) {
        boolean over = mouseX >= x && mouseX < x + 14 && mouseY >= y && mouseY < y + 14;
        if (over) {
            Ui.surface(g, x, y, 14, 14, Ui.R2, Ui.OVERLAY_1);
        }
        if (mt.arrowInSheet(arrow)) {
            int u = over ? arrow.hoverU() : arrow.u();
            int v = over ? arrow.hoverV() : arrow.v();
            GuiCompat.blit(g, resolved.texture(), x + (14 - arrow.w()) / 2, y + (14 - arrow.h()) / 2, u, v, arrow.w(), arrow.h(), mt.sheetW(), mt.sheetH());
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
    private void markAllReadButton(GuiGraphicsExtractor g, int x, int y, int mouseX, int mouseY,
                                   List<String> keys, java.util.Set<String> readByDefault) {
        if (!unreadMarksShown()) {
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
    private void iconButton(GuiGraphicsExtractor g, String icon, int color, int x, int y, int size, int glyph,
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

    private void drawBookmarks(GuiGraphicsExtractor g, ClientModel m, BookAppearance.Metrics mt, int mouseX, int mouseY) {
        List<String> marks = BookBookmarks.get().list(bookId);
        BookAppearance.BookmarkStrip strip = mt.bookmarks();
        int gap = mt.bookmarkGapFor(BookBookmarks.MAX_BOOKMARKS);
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
            bookmarkHits.add(new GuidePageLayout.Rect(x, y, strip.w(), strip.h()));
            bookmarkHitKeys.add(key);
            boolean over = mouseX >= x && mouseX < x + strip.w() && mouseY >= y && mouseY < y + strip.h();
            if (mt.bookmarksInSheet()) {
                int u = over ? strip.hoverU() : strip.u();
                int v = strip.v() + BookBookmarks.colorIndex(slot) * strip.stepV();
                GuiCompat.blit(g, resolved.texture(), x, y, u, v, strip.w(), strip.h(), mt.sheetW(), mt.sheetH());
            } else {
                int[] flat = {0xFFB0483E, 0xFF3E7CB0, 0xFFB08A3E, 0xFF5AA05A};
                Ui.surface(g, x, y, strip.w(), strip.h(), 0,
                        over ? Ui.OVERLAY_1 : flat[BookBookmarks.colorIndex(slot) % flat.length]);
            }
            if (node.iconTexture != null) {
                Tiles.textureIcon(g, node.iconTexture, x + (strip.w() - 12) / 2f, y + (strip.h() - 12) / 2f, 12);
            } else if (!node.icon.isEmpty()) {
                drawItem(g, node.icon, x + (strip.w() - 12) / 2, y + (strip.h() - 12) / 2, 12);
            }
            if (over) {
                hoverTip = List.of(node.title);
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
        out.sort(java.util.Comparator.comparingDouble((ClientModel.Node n) -> n.y).thenComparingDouble(n -> n.x));
        return out;
    }

    private List<ClientModel.Node> filterEntries(List<ClientModel.Node> entries) {
        List<String> titles = new ArrayList<>(entries.size());
        for (ClientModel.Node node : entries) {
            titles.add(node.title.getString());
        }
        List<Integer> hits = matchingIndices(titles, query);
        List<ClientModel.Node> out = new ArrayList<>(hits.size());
        for (int hit : hits) {
            out.add(entries.get(hit));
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

    private static void drawItem(GuiGraphicsExtractor g, ItemStack stack, int x, int y, int size) {
        if (stack.isEmpty()) {
            return;
        }
        float scale = size / 16f;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.item(stack, 0, 0);
        g.pose().popMatrix();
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
        GuiCompat.setScreen(Minecraft.getInstance(), null);
    }

    private void close() {
        if (parent != null) {
            if (parent instanceof ProgressScreen || parent instanceof GuidePageScreen
                    || parent instanceof BookSpreadIndexScreen) {
                PendingToasts.suspendOnce();
            }
            ProgressFeedback.click();
            GuiCompat.setScreen(Minecraft.getInstance(), parent);
        } else {
            ProgressFeedback.click();
            GuiCompat.setScreen(Minecraft.getInstance(), null);
        }
    }

    /** The size switch beside the book's bottom-right fore-edge, inside the fit bounds so it never clips at the
     *  screen top: minus while fitted, plus at natural size. Drawn in book coordinates under the same centre scale. */
    private void drawSizeToggle(GuiGraphicsExtractor g, BookAppearance.Metrics mt, int mouseX, int mouseY) {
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

    /** The pointer in the book's own coordinates: the fit scale turned back around the screen centre. */
    private int spreadMouseX(double mouseX) {
        return spreadScale == 1f ? (int) mouseX
                : Math.round(width / 2f + ((float) mouseX - width / 2f) / spreadScale);
    }

    private int spreadMouseY(double mouseY) {
        return spreadScale == 1f ? (int) mouseY
                : Math.round(height / 2f + ((float) mouseY - height / 2f) / spreadScale);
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
        for (Click click : clicks) {
            if (mx >= click.x() && mx < click.x() + click.w() && my >= click.y() && my < click.y() + click.h()) {
                click.action().run();
                return true;
            }
        }
        if (mx < lastBookX || mx >= lastTabRight || my < lastBookY || my >= lastBookY + lastBookH) {
            close();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (searchOverlay().isOpen()) {
            return true;
        }
        float scale = Math.max(0.01f, spreadScale);
        return super.mouseDragged(spreadMouseX(mouseX), spreadMouseY(mouseY), button,
                dragX / scale, dragY / scale);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (searchOverlay().isOpen()) {
            return true;
        }
        return super.mouseReleased(spreadMouseX(mouseX), spreadMouseY(mouseY), button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (searchOverlay().isOpen()) {
            searchOverlay().mouseScrolled(mouseX, mouseY, deltaY);
            return true;
        }
        int dir = deltaY < 0 ? 1 : deltaY > 0 ? -1 : 0;
        if (dir == 0) {
            return true;
        }
        int mx = spreadMouseX(mouseX);
        int my = spreadMouseY(mouseY);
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
        if (keyCode == InputConstants.KEY_ESCAPE) {
            closeToGame();
            return true;
        }
        if (keyCode == InputConstants.KEY_BACKSPACE && (field == null || !field.isFocused())) {
            close();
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
