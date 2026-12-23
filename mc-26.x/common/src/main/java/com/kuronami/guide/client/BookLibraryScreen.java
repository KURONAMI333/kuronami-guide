package com.kuronami.guide.client;

import com.kuronami.guide.item.ModItems;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The library: one card per book the pack holds, for the moment a plain guide book (or a book's own header)
 * has several books to choose among. A card carries only the book's icon, title, chapter count and progress;
 * clicking it opens that book the way {@link ProgressScreen#openBook} opens it everywhere else.
 */
public final class BookLibraryScreen extends GuideScreen {

    private static final int CARD_W = 150;
    private static final int CARD_H = 56;
    private static final int GAP = 8;
    private static final int TOP = 32;

    private record Click(int x, int y, int w, int h, Runnable action) {
    }

    private final Screen parent;
    /** True when the library was opened without the book item: only books that may open that way get a card. */
    private final boolean withoutBook;
    private final List<Click> clicks = new ArrayList<>();
    private float scroll;
    private float scrollTarget;

    public BookLibraryScreen(@Nullable Screen parent) {
        this(parent, false);
    }

    public BookLibraryScreen(@Nullable Screen parent, boolean withoutBook) {
        super(Component.translatable("screen.kuronami_guide.book_library"));
        this.parent = parent;
        this.withoutBook = withoutBook;
    }

    /** The books this library offers: every visible one, or only those that may open without the item. */
    private List<BookIndexLogic.VisibleBook> books() {
        ClientModel m = ClientProgress.model();
        if (withoutBook) {
            return BookIndexLogic.openableBooks(m);
        }
        return BookIndexLogic.itemOpenableBooks(BookIndexLogic.visibleBooks(m),
                id -> m == null ? null : m.bookMeta(id));
    }

    @Override
    protected void init() {
        PendingToasts.clearSuspend();
        // the library is nobody's book: always the player's own look
        Ui.applyBookLook(null, null);
    }

    @Override
    public boolean isPauseScreen() {
        ClientModel m = ClientProgress.model();
        return m != null && m.file.pauseGame;
    }

    /** How tall the card grid stands, given a column count. */
    private int contentHeight(int cols, int books) {
        int rows = Math.max(1, (books + cols - 1) / cols);
        return rows * CARD_H + Math.max(0, rows - 1) * GAP;
    }

    private int viewHeight() {
        return Math.max(CARD_H, height - TOP - 10);
    }

    @Override
    public void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Ui.textScale = ClientConfig.textScale();
        renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(0, 0, width, height, Ui.GROUND);
        clicks.clear();
        ClientModel m = ClientProgress.model();
        List<BookIndexLogic.VisibleBook> books = books();

        int cols = Math.max(1, (width - 24 + GAP) / (CARD_W + GAP));
        int rowCols = Math.max(1, Math.min(cols, books.size()));
        int gridW = rowCols * CARD_W + (rowCols - 1) * GAP;
        int gridX = (width - gridW) / 2;
        int viewH = viewHeight();
        int contentH = contentHeight(rowCols, books.size());
        float maxScroll = Math.max(0, contentH - viewH);
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll);
        scroll += (scrollTarget - scroll) * 0.35f;
        scroll = Math.clamp(scroll, 0, maxScroll);
        int off = Math.round(scroll);
        int gridTop = maxScroll <= 0 ? Math.max(TOP, TOP + (viewH - contentH) / 2) : TOP;

        Ui.textCenter(g, font, title, width / 2, 14, Ui.TEXT);
        if (parent != null) {
            boolean over = mouseX >= 8 && mouseX < 26 && mouseY >= 8 && mouseY < 26;
            if (over) {
                Ui.surface(g, 8, 8, 18, 18, Ui.R2, Ui.OVERLAY_1);
            }
            Tiles.icon(g, "back", 8 + (18 - 9) / 2f, 8 + (18 - 9) / 2f, 9, over ? Ui.BRIGHT : Ui.MUTED);
            clicks.add(new Click(8, 8, 18, 18, () -> {
                ProgressFeedback.click();
                if (minecraft != null) {
                    GuiCompat.setScreen(minecraft, parent);
                }
            }));
        }

        g.enableScissor(0, TOP, width, TOP + viewH);
        for (int i = 0; i < books.size(); i++) {
            BookIndexLogic.VisibleBook book = books.get(i);
            int cx = gridX + (i % rowCols) * (CARD_W + GAP);
            int cy = gridTop + (i / rowCols) * (CARD_H + GAP) - off;
            if (cy + CARD_H <= TOP || cy >= TOP + viewH) {
                continue;
            }
            boolean over = mouseX >= cx && mouseX < cx + CARD_W && mouseY >= cy && mouseY < cy + CARD_H;
            Ui.surface(g, cx, cy, CARD_W, CARD_H, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
            Ui.outline(g, cx, cy, CARD_W, CARD_H, Ui.R2, Ui.HAIRLINE);
            ItemStack icon = m != null ? m.bookIcon(book.bookId()) : ItemStack.EMPTY;
            if (icon.isEmpty() && !book.chapters().isEmpty()) {
                icon = book.chapters().get(0).displayIcon();
            }
            if (icon.isEmpty()) {
                icon = ModItems.guideBook() != null ? new ItemStack(ModItems.guideBook())
                        : new ItemStack(Items.BOOK);
            }
            g.item(icon, cx + 8, cy + 8);
            Ui.text(g, font, font.plainSubstrByWidth(book.title(), CARD_W - 36), cx + 28, cy + 10, Ui.BRIGHT);
            int total = 0;
            int done = 0;
            for (ClientModel.Chapter chapter : book.chapters()) {
                for (ClientModel.Node node : chapter.nodes.values()) {
                    total++;
                    if (ClientProgress.state(node.key) == State.DONE) {
                        done++;
                    }
                }
            }
            Tiles.icon(g, "book", cx + 28, cy + 24, 11, Ui.MUTED);
            Ui.text(g, font, String.valueOf(book.chapters().size()), cx + 28 + 14, cy + 26, Ui.MUTED);
            ClientModel.BookFeatures cardFeatures = m == null ? null : m.bookFeatures(book.bookId());
            boolean showProgress = cardFeatures == null || cardFeatures.progressBar();
            if (showProgress) {
                Ui.textRight(g, font, done + "/" + total, cx + CARD_W - 8, cy + 26, Ui.MUTED);
                int barY = cy + 40;
                int barW = CARD_W - 16;
                Ui.surface(g, cx + 8, barY, barW, 6, 3, Ui.OVERLAY_1);
                int filled = total == 0 ? 0 : Math.max(0, Math.min(barW, Math.round(barW * done / (float) total)));
                if (filled > 0) {
                    g.fill(cx + 8, barY, cx + 8 + filled, barY + 6, Tiles.GREEN_TEXT);
                }
            }
            String bookId = book.bookId();
            // only the part inside the scrolled view answers clicks: a card cut off by the scissor must not
            // take clicks on the strip the drawing never showed
            int visibleTop = Math.max(cy, TOP);
            int visibleBottom = Math.min(cy + CARD_H, TOP + viewH);
            if (visibleBottom > visibleTop) {
                clicks.add(new Click(cx, visibleTop, CARD_W, visibleBottom - visibleTop,
                        () -> ProgressScreen.openBook(bookId)));
            }
        }
        g.disableScissor();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int mx = (int) mouseX;
        int my = (int) mouseY;
        for (Click click : clicks) {
            if (mx >= click.x() && mx < click.x() + click.w() && my >= click.y() && my < click.y() + click.h()) {
                click.action().run();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        List<BookIndexLogic.VisibleBook> books = books();
        int cols = Math.max(1, (width - 24 + GAP) / (CARD_W + GAP));
        int rowCols = Math.max(1, Math.min(cols, books.size()));
        float maxScroll = Math.max(0, contentHeight(rowCols, books.size()) - viewHeight());
        if (maxScroll > 0 && mouseY >= TOP && mouseY < TOP + viewHeight()) {
            scrollTarget = Math.clamp(scrollTarget - (float) deltaY * (CARD_H + GAP) * 2, 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public void onClose() {
        if (parent != null && minecraft != null) {
            ProgressFeedback.click();
            GuiCompat.setScreen(minecraft, parent);
        } else {
            super.onClose();
        }
    }
}
