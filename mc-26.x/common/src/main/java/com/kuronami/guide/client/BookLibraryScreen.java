package com.kuronami.guide.client;

import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.item.ModItems;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The multi-book library hub: showcases optional {@code role: "featured"} hero books above a responsive 2–3 column
 * grid of handbooks (optionally grouped by {@code category}), carries the pack's {@code settings.library} palette and
 * translucent backdrop scrim, offers cross-book full-text search ({@code Ctrl+K}), and never shows admin/edit chrome
 * or green quest bars on soft-progress / progress-bar-free guidebooks.
 */
public final class BookLibraryScreen extends GuideScreen {

    private record Click(int x, int y, int w, int h, Runnable action) {
    }

    private final Screen parent;
    /** True when the library was opened without the book item: only books that may open that way get a card. */
    private final boolean withoutBook;
    private final List<Click> clicks = new ArrayList<>();
    private GuideSearchOverlay searchOverlay;
    private ClientModel.LibrarySettings libSettings = ClientModel.LibrarySettings.EMPTY;
    private BookShell resolvedShell = BookShell.EMPTY;
    private BookLibraryLayout.Plan lastPlan;
    private List<Component> hoverTip;
    private long openedAtNanos;
    private float scroll;
    private float scrollTarget;
    private float uiScaleRatio = 1f;
    private int uiWidth;
    private int uiHeight;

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

    private GuideSearchOverlay searchOverlay() {
        if (searchOverlay == null) {
            searchOverlay = new GuideSearchOverlay(font, key -> GuidePageScreen.open(this, key));
        }
        return searchOverlay;
    }

    @Override
    protected void init() {
        PendingToasts.clearSuspend();
        ClientModel m = ClientProgress.model();
        libSettings = m == null ? ClientModel.LibrarySettings.EMPTY : m.librarySettings();
        if (libSettings.hasExplicitLook()) {
            resolvedShell = minecraft == null ? libSettings.shell()
                    : libSettings.shell().resolved(minecraft.getResourceManager());
            Ui.applyBookLook(null, null, resolvedShell);
        } else {
            ClientModel.BookMeta shared = sharedBookLook(m, books());
            if (shared != null) {
                resolvedShell = minecraft == null ? shared.shell()
                        : shared.shell().resolved(minecraft.getResourceManager());
                Ui.applyBookLook(shared);
            } else {
                resolvedShell = BookShell.EMPTY;
                Ui.applyBookLook(null, null);
            }
        }
        if (openedAtNanos == 0) {
            openedAtNanos = System.nanoTime();
        }
    }

    /**
     * When {@code settings.library} did not specify its own palette, harmonise with the pack's books if every visible
     * book shares the same custom palette/accent (or theme). Returns null when books mix different looks.
     */
    @Nullable
    private static ClientModel.BookMeta sharedBookLook(@Nullable ClientModel m,
                                                       List<BookIndexLogic.VisibleBook> books) {
        if (m == null || books == null || books.isEmpty()) {
            return null;
        }
        ClientModel.BookMeta first = null;
        String firstKey = null;
        for (BookIndexLogic.VisibleBook b : books) {
            ClientModel.BookMeta meta = m.bookMeta(b.bookId());
            if (meta == null) {
                return null;
            }
            boolean hasCustom = !meta.shell().palette().equals(BookShell.PaletteSpec.EMPTY)
                    || meta.accent() != null || meta.theme() != null;
            if (!hasCustom) {
                return null;
            }
            String key = meta.theme() + "|" + meta.accent() + "|" + meta.shell().palette().signature();
            if (first == null) {
                first = meta;
                firstKey = key;
            } else if (!firstKey.equals(key)) {
                return null;
            }
        }
        return first;
    }

    @Override
    public void removed() {
        super.removed();
        Ui.applyBookLook((ClientModel.BookMeta) null);
    }

    @Override
    public boolean isPauseScreen() {
        ClientModel m = ClientProgress.model();
        return m != null && m.file.pauseGame;
    }

    private double elapsedSeconds() {
        return openedAtNanos == 0 ? 0 : (System.nanoTime() - openedAtNanos) / 1e9;
    }

    @Override
    protected void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Ui.textScale = ClientConfig.textScale();
        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        int lmx = (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));

        if (libSettings.hasExplicitLook() && !resolvedShell.backdrop().equals(BookShell.BackdropSpec.EMPTY)) {
            FrameRenderContext ctx = new FrameRenderContext(g, null, "library", "library",
                    width, height, 0, 0, width, height, mouseX, mouseY, partialTick, elapsedSeconds());
            FrameDraw.drawBackdrop(g, width, height, resolvedShell, ctx, () -> renderBlurredBackground(partialTick));
        } else {
            renderBlurredBackground(partialTick);
            boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
            g.fill(0, 0, width, height, light ? 0x88241E18 : 0xA8121018);
        }

        clicks.clear();
        hoverTip = null;
        boolean overlayOpen = searchOverlay != null && searchOverlay.isOpen();
        int effMx = overlayOpen ? Integer.MIN_VALUE : lmx;
        int effMy = overlayOpen ? Integer.MIN_VALUE : lmy;

        ClientModel m = ClientProgress.model();
        List<BookIndexLogic.VisibleBook> books = books();
        Map<String, BookIndexLogic.VisibleBook> byId = new LinkedHashMap<>(books.size() * 2);
        Map<String, ClientModel.BookMeta> metas = new LinkedHashMap<>(books.size() * 2);
        Map<String, BookIndexLogic.SoftGuideState> softStates = new LinkedHashMap<>();
        List<BookLibraryLayout.BookSpec> specs = new ArrayList<>(books.size());
        for (BookIndexLogic.VisibleBook book : books) {
            byId.put(book.bookId(), book);
            ClientModel.BookMeta meta = m == null ? null : m.bookMeta(book.bookId());
            metas.put(book.bookId(), meta);
            boolean featured = meta != null && meta.isFeatured();
            boolean hasSummary = meta != null && meta.summary() != null && !meta.summary().isBlank();
            boolean hasSoftNext = false;
            if (meta != null && meta.softProgress()) {
                BookIndexLogic.SoftGuideState sg = ClientProgress.softGuideState(book.bookId());
                if (sg != null) {
                    softStates.put(book.bookId(), sg);
                    hasSoftNext = sg.currentKey() != null && m != null && m.nodesByKey.containsKey(sg.currentKey());
                }
            }
            specs.add(new BookLibraryLayout.BookSpec(book.bookId(), featured,
                    meta == null ? null : meta.category(), hasSummary, hasSoftNext));
        }

        String headerTitle = libSettings.title() != null && !libSettings.title().isBlank()
                ? libSettings.title() : title.getString();
        String headerSubtitle = libSettings.subtitle() != null && !libSettings.subtitle().isBlank()
                ? libSettings.subtitle() : null;
        BookLibraryLayout.Plan plan = BookLibraryLayout.layout(uiWidth, uiHeight, parent != null,
                headerSubtitle != null, specs);
        lastPlan = plan;

        float maxScroll = plan.maxScroll();
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll);
        scroll += (scrollTarget - scroll) * 0.35f;
        scroll = Math.clamp(scroll, 0, maxScroll);
        int off = Math.round(scroll);

        g.pose().pushMatrix();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio);
        }

        // Header: title, optional subtitle, back button (left), cross-book search button (right)
        Ui.textCenter(g, font, "§l" + headerTitle, uiWidth / 2, headerSubtitle != null ? 10 : 14, Ui.BRIGHT);
        if (headerSubtitle != null) {
            String subFit = trim(headerSubtitle, Math.max(80, uiWidth - 80));
            Ui.textCenter(g, font, subFit, uiWidth / 2, 23, Ui.MUTED);
        }
        g.fill(plan.gridX(), plan.viewTop() - 4, plan.gridX() + plan.gridW(), plan.viewTop() - 3,
                Tiles.withAlpha(Ui.HAIRLINE, 0.7f));

        if (plan.backButton() != null) {
            GuidePageLayout.Rect b = plan.backButton();
            boolean over = b.contains(effMx, effMy);
            if (over) {
                Ui.surface(g, b.x(), b.y(), b.w(), b.h(), Ui.R2, Ui.OVERLAY_1);
                hoverTip = List.of(Component.translatable("screen.kuronami_guide.page.back_tip"));
            }
            Tiles.icon(g, "back", b.x() + (b.w() - 9) / 2f, b.y() + (b.h() - 9) / 2f, 9,
                    over ? Ui.BRIGHT : Ui.MUTED);
            clicks.add(new Click(b.x(), b.y(), b.w(), b.h(), () -> {
                ProgressFeedback.click();
                if (minecraft != null) {
                    GuiCompat.setScreen(minecraft, parent);
                }
            }));
        }
        GuidePageLayout.Rect sb = plan.searchButton();
        boolean overSearch = sb.contains(effMx, effMy);
        Ui.surface(g, sb.x(), sb.y(), sb.w(), sb.h(), Ui.R2, overSearch ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, sb.x(), sb.y(), sb.w(), sb.h(), Ui.R2,
                overSearch ? Tiles.withAlpha(Ui.ACCENT, 0.85f) : Ui.HAIRLINE);
        Tiles.icon(g, "search", sb.x() + 5, sb.y() + (sb.h() - 10) / 2f, 10,
                overSearch ? Ui.BRIGHT : Ui.MUTED);
        String searchHint = Component.translatable("screen.kuronami_guide.library_search_hint").getString();
        Ui.text(g, font, trim(searchHint, Math.max(24, sb.w() - 22)), sb.x() + 18, sb.y() + 5,
                overSearch ? Ui.TEXT : Ui.MUTED);
        if (overSearch) {
            hoverTip = List.of(Component.translatable("screen.kuronami_guide.search_all"));
        }
        clicks.add(new Click(sb.x(), sb.y(), sb.w(), sb.h(), () -> {
            ProgressFeedback.click();
            searchOverlay().open(this);
        }));

        // Scrollable card body
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        int[] sc = GuideUiScale.toMcScissor(0, plan.viewTop(), uiWidth, plan.viewBottom(), uiScaleRatio);
        g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
        for (BookLibraryLayout.PlacedCategory cat : plan.categories()) {
            int cy = plan.contentOriginY() + cat.rect().y() - off;
            if (cy + cat.rect().h() <= plan.viewTop() || cy >= plan.viewBottom()) {
                continue;
            }
            int tx = cat.rect().x();
            int ty = cy + 5;
            Ui.text(g, font, cat.label(), tx, ty, Ui.MUTED);
            int lineX = tx + Ui.textWidth(font, cat.label()) + 8;
            if (lineX < cat.rect().right() - 4) {
                g.fill(lineX, ty + 4, cat.rect().right(), ty + 5, Tiles.withAlpha(Ui.HAIRLINE, 0.65f));
            }
        }

        for (BookLibraryLayout.PlacedCard placed : plan.cards()) {
            BookIndexLogic.VisibleBook book = byId.get(placed.bookId());
            if (book == null) {
                continue;
            }
            int cx = placed.rect().x();
            int cy = plan.contentOriginY() + placed.rect().y() - off;
            int cw = placed.rect().w();
            int ch = placed.rect().h();
            if (cy + ch <= plan.viewTop() || cy >= plan.viewBottom()) {
                continue;
            }
            ClientModel.BookMeta meta = metas.get(placed.bookId());
            BookIndexLogic.SoftGuideState sg = softStates.get(placed.bookId());
            boolean inView = effMy >= plan.viewTop() && effMy < plan.viewBottom();
            boolean over = inView && effMx >= cx && effMx < cx + cw && effMy >= cy && effMy < cy + ch;

            if (placed.featured()) {
                drawFeaturedCard(g, m, book, meta, sg, cx, cy, cw, ch, over, light);
            } else {
                drawHandbookCard(g, m, book, meta, sg, cx, cy, cw, ch, over, light);
            }

            String bookId = book.bookId();
            int visibleTop = Math.max(cy, plan.viewTop());
            int visibleBottom = Math.min(cy + ch, plan.viewBottom());
            if (visibleBottom > visibleTop) {
                clicks.add(new Click(cx, visibleTop, cw, visibleBottom - visibleTop,
                        () -> ProgressScreen.openBook(bookId)));
            }
        }
        g.disableScissor();

        // Subtle scrollbar when content exceeds viewport
        if (maxScroll > 0) {
            int barX = Math.min(uiWidth - 5, plan.gridX() + plan.gridW() + 4);
            int trackH = plan.viewHeight();
            int thumbH = Math.max(20, Math.round(trackH * (trackH / (float) Math.max(1, plan.contentH()))));
            int thumbY = plan.viewTop() + Math.round((trackH - thumbH) * (scroll / maxScroll));
            g.fill(barX, plan.viewTop(), barX + 2, plan.viewBottom(), Tiles.withAlpha(Ui.HAIRLINE, 0.45f));
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, Tiles.withAlpha(Ui.ACCENT, 0.72f));
        }

        g.pose().popMatrix();
        if (!overlayOpen && hoverTip != null) {
            Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
        }
        if (searchOverlay != null) {
            searchOverlay.render(g, width, height, mouseX, mouseY);
        }
    }

    @Nullable
    private static Integer explicitCardTint(@Nullable ClientModel.BookMeta meta) {
        if (meta == null) {
            return null;
        }
        boolean hasExplicit = (meta.accent() != null && !meta.accent().isBlank())
                || (meta.theme() != null && !meta.theme().isBlank());
        if (!hasExplicit) {
            return null;
        }
        Integer parsed = parseHexColor(meta.accent());
        if (parsed != null) {
            return parsed;
        }
        String t = meta.theme().trim().toLowerCase(java.util.Locale.ROOT);
        if ("paper".equals(t) || "tome".equals(t) || "parchment".equals(t)) {
            return 0xFFC2955A;
        }
        if ("forge".equals(t)) {
            return 0xFFE68B3C;
        }
        if ("verdant".equals(t) || "botania".equals(t)) {
            return 0xFF5D9B6E;
        }
        if ("arcane".equals(t) || "void".equals(t)) {
            return 0xFF9C6FD4;
        }
        return Ui.ACCENT;
    }

    @Nullable
    private static Integer parseHexColor(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() == 6) {
            try {
                return 0xFF000000 | Integer.parseInt(s, 16);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private void drawFeaturedCard(GuiGraphicsExtractor g, @Nullable ClientModel m, BookIndexLogic.VisibleBook book,
                                  @Nullable ClientModel.BookMeta meta,
                                  @Nullable BookIndexLogic.SoftGuideState sg,
                                  int cx, int cy, int cw, int ch, boolean over, boolean light) {
        Integer explicitTint = explicitCardTint(meta);
        int cardAccent = explicitTint != null ? explicitTint : Ui.ACCENT;
        Ui.surface(g, cx, cy, cw, ch, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, cx, cy, cw, ch, Ui.R2, over ? cardAccent : Tiles.withAlpha(cardAccent, 0.48f));
        if (explicitTint != null) {
            g.fill(cx + 4, cy + 1, cx + cw - 4, cy + 3, Tiles.withAlpha(explicitTint, 0.72f));
        }

        // Quiet 28x28 pedestal behind 24px hero icon (zero left vertical bar)
        int pedBg = explicitTint != null ? Tiles.withAlpha(explicitTint, light ? 0.14f : 0.16f)
                : (light ? 0x165A4632 : 0x1AFFFFFF);
        Ui.surface(g, cx + 10, cy + 10, 28, 28, Ui.R2, pedBg);
        Ui.outline(g, cx + 10, cy + 10, 28, 28, Ui.R2, Tiles.withAlpha(Ui.HAIRLINE, 0.48f));
        drawBookIcon(g, m, book, cx + 12, cy + 12, 24);

        boolean isLastRead = book.bookId().equals(BookOpenHistory.get().lastBookId());
        // Right-side quiet "Open ▸" pill (with subtle "Continue" bookmark tag when this is the last-opened book)
        String openLabel = Component.translatable("screen.kuronami_guide.library_open").getString();
        int pillW = Math.max(40, Ui.textWidth(font, openLabel) + 18);
        int pillH = 16;
        int pillX = cx + cw - pillW - 10;
        int pillY = cy + 10;
        Ui.surface(g, pillX, pillY, pillW, pillH, Ui.R2, over ? Ui.OVERLAY_0 : Tiles.withAlpha(Ui.OVERLAY_1, 0.8f));
        Ui.outline(g, pillX, pillY, pillW, pillH, Ui.R2,
                over ? Ui.ACCENT : Tiles.withAlpha(Ui.ACCENT, 0.55f));
        Ui.text(g, font, openLabel, pillX + 6, pillY + 4, over ? Ui.BRIGHT : Ui.TEXT);
        drawChevron(g, pillX + pillW - 9, pillY + 5, Ui.ACCENT);

        int resumeReserve = 0;
        if (isLastRead) {
            String resume = Component.translatable("screen.kuronami_guide.library_continue").getString();
            int rw = Ui.textWidth(font, resume) + 8;
            int rx = pillX - rw - 6;
            if (rx > cx + 76) {
                Ui.surface(g, rx, pillY + 2, rw, 12, Ui.R2, Tiles.withAlpha(cardAccent, light ? 0.16f : 0.22f));
                Ui.text(g, font, resume, rx + 4, pillY + 4, cardAccent);
                resumeReserve = rw + 8;
            }
        }

        int textX = cx + 46;
        int titleRoom = Math.max(40, pillX - resumeReserve - textX - 8);
        String rawTitle = book.title();
        String fitTitle = trim(rawTitle, titleRoom);
        Ui.text(g, font, "§l" + fitTitle, textX, cy + 10, Ui.BRIGHT);

        int textRoom = Math.max(40, cx + cw - textX - 12);
        String summary = meta == null ? null : meta.summary();
        if (summary != null && !summary.isBlank()) {
            List<String> lines = wrapLines(summary, Math.max(40, pillX - textX - 8), textRoom, 2);
            int sy = cy + 23;
            for (String line : lines) {
                Ui.text(g, font, line, textX, sy, Ui.TEXT);
                sy += 11;
            }
        }

        // Bottom metadata row: chapter count + optional soft_progress "Next" or reached count
        int footY = cy + ch - 15;
        Tiles.icon(g, "book", textX, footY, 10, Ui.MUTED);
        String chCount = String.valueOf(book.chapters().size());
        Ui.text(g, font, chCount, textX + 13, footY + 1, Ui.MUTED);
        int cursorX = textX + 13 + Ui.textWidth(font, chCount) + 10;

        boolean soft = meta != null && meta.softProgress();
        if (soft) {
            int[] counts = softCounts(book);
            int rightLimit = cx + cw - 10;
            if (counts[0] > 0) {
                String badge = "✓ " + counts[0] + "/" + counts[1];
                int bw = Ui.textWidth(font, badge);
                Ui.text(g, font, badge, rightLimit - bw, footY + 1, Tiles.softReachedInk(light));
                rightLimit -= bw + 10;
            }
            String curKey = sg == null ? null : sg.currentKey();
            ClientModel.Node curNode = (curKey == null || m == null) ? null : m.nodesByKey.get(curKey);
            if (curNode != null && rightLimit - cursorX > 48) {
                drawChevron(g, cursorX, footY + 2, Ui.ACCENT);
                String nextStr = Component.translatable("screen.kuronami_guide.soft_next",
                        ClientProgress.displayTitle(curNode).getString()).getString();
                Ui.text(g, font, trim(nextStr, rightLimit - cursorX - 8), cursorX + 7, footY + 1, Ui.TEXT);
            }
        } else if (meta == null || meta.progressBar()) {
            drawClassicProgressCompact(g, book, cursorX, footY + 1, cx + cw - 10 - cursorX);
        }

        if (over && (!fitTitle.equals(rawTitle) || (summary != null && !summary.isBlank()))) {
            List<Component> tip = new ArrayList<>(2);
            tip.add(Component.literal(rawTitle).withStyle(ChatFormatting.BOLD));
            if (summary != null && !summary.isBlank()) {
                tip.add(Component.literal(summary).withStyle(ChatFormatting.GRAY));
            }
            hoverTip = tip;
        }
    }

    private void drawHandbookCard(GuiGraphicsExtractor g, @Nullable ClientModel m, BookIndexLogic.VisibleBook book,
                                  @Nullable ClientModel.BookMeta meta,
                                  @Nullable BookIndexLogic.SoftGuideState sg,
                                  int cx, int cy, int cw, int ch, boolean over, boolean light) {
        Integer explicitTint = explicitCardTint(meta);
        int cardAccent = explicitTint != null ? explicitTint : Ui.ACCENT;
        Ui.surface(g, cx, cy, cw, ch, Ui.R2, over ? Ui.OVERLAY_1 : Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, cx, cy, cw, ch, Ui.R2, over ? cardAccent : Ui.HAIRLINE);
        // Subtle 2px top-edge tint only for books with explicit theme or accent (zero left vertical accent bars)
        if (explicitTint != null) {
            g.fill(cx + 4, cy + 1, cx + cw - 4, cy + 3, Tiles.withAlpha(explicitTint, 0.72f));
        }

        // 24px hero icon inside a quiet 28x28 pedestal
        int pedX = cx + 8;
        int pedY = cy + 9;
        int pedBg = explicitTint != null ? Tiles.withAlpha(explicitTint, light ? 0.14f : 0.16f)
                : (light ? 0x165A4632 : 0x1AFFFFFF);
        Ui.surface(g, pedX, pedY, 28, 28, Ui.R2, pedBg);
        Ui.outline(g, pedX, pedY, 28, 28, Ui.R2, Tiles.withAlpha(Ui.HAIRLINE, 0.48f));
        drawBookIcon(g, m, book, pedX + 2, pedY + 2, 24);

        boolean isLastRead = book.bookId().equals(BookOpenHistory.get().lastBookId());
        int resumeW = 0;
        if (isLastRead) {
            String resume = Component.translatable("screen.kuronami_guide.library_continue").getString();
            int rw = Ui.textWidth(font, resume) + 8;
            int rx = cx + cw - rw - 6;
            if (rx > cx + 74) {
                Ui.surface(g, rx, cy + 7, rw, 12, Ui.R2, Tiles.withAlpha(cardAccent, light ? 0.16f : 0.22f));
                Ui.text(g, font, resume, rx + 4, cy + 9, cardAccent);
                resumeW = rw + 4;
            }
        }

        int titleX = cx + 42;
        int titleRoom = Math.max(24, cw - 48 - resumeW);
        String rawTitle = book.title();
        String fitTitle = trim(rawTitle, titleRoom);
        Ui.text(g, font, "§l" + fitTitle, titleX, cy + 9, Ui.BRIGHT);

        String summary = meta == null ? null : meta.summary();
        if (summary != null && !summary.isBlank()) {
            int sumW = Math.max(24, cw - 50);
            List<String> lines = wrapLines(summary, sumW, sumW, 2);
            int sy = cy + 21;
            for (String line : lines) {
                Ui.text(g, font, line, titleX, sy, Ui.MUTED);
                sy += 10;
            }
        }

        boolean soft = meta != null && meta.softProgress();
        boolean showBar = !soft && (meta == null || meta.progressBar());
        int footY = showBar ? cy + ch - 23 : cy + ch - 14;
        int metaX = titleX;
        Tiles.icon(g, "book", metaX, footY, 10, Ui.MUTED);
        Ui.text(g, font, String.valueOf(book.chapters().size()), metaX + 13, footY + 1, Ui.MUTED);

        if (soft) {
            int[] counts = softCounts(book);
            if (counts[0] > 0) {
                String badge = "✓ " + counts[0] + "/" + counts[1];
                Ui.textRight(g, font, badge, cx + cw - 8, footY + 1, Tiles.softReachedInk(light));
            }
        } else if (showBar) {
            int[] doneTotal = questCounts(book);
            Ui.textRight(g, font, doneTotal[0] + "/" + doneTotal[1], cx + cw - 8, footY + 1, Ui.MUTED);
            int barY = cy + ch - 11;
            int barW = cw - 16;
            Ui.surface(g, cx + 8, barY, barW, 5, 2, Ui.OVERLAY_1);
            int filled = doneTotal[1] == 0 ? 0
                    : Math.max(0, Math.min(barW, Math.round(barW * doneTotal[0] / (float) doneTotal[1])));
            if (filled > 0) {
                g.fill(cx + 8, barY, cx + 8 + filled, barY + 5, Tiles.GREEN_TEXT);
            }
        }

        if (over && !fitTitle.equals(rawTitle)) {
            List<Component> tip = new ArrayList<>(2);
            tip.add(Component.literal(rawTitle).withStyle(ChatFormatting.BOLD));
            if (summary != null && !summary.isBlank()) {
                tip.add(Component.literal(summary).withStyle(ChatFormatting.GRAY));
            }
            hoverTip = tip;
        }
    }

    private void drawClassicProgressCompact(GuiGraphicsExtractor g, BookIndexLogic.VisibleBook book, int x, int y, int room) {
        if (room < 48) {
            return;
        }
        int[] doneTotal = questCounts(book);
        String label = doneTotal[0] + "/" + doneTotal[1];
        int lw = Ui.textWidth(font, label);
        int barW = Math.min(90, Math.max(24, room - lw - 10));
        int barX = x + room - lw - 6 - barW;
        Ui.surface(g, barX, y + 2, barW, 5, 2, Ui.OVERLAY_1);
        int filled = doneTotal[1] == 0 ? 0
                : Math.max(0, Math.min(barW, Math.round(barW * doneTotal[0] / (float) doneTotal[1])));
        if (filled > 0) {
            g.fill(barX, y + 2, barX + filled, y + 7, Tiles.GREEN_TEXT);
        }
        Ui.text(g, font, label, x + room - lw, y, Ui.MUTED);
    }

    private static int[] softCounts(BookIndexLogic.VisibleBook book) {
        int reached = 0;
        int total = 0;
        for (ClientModel.Chapter chapter : book.chapters()) {
            for (ClientModel.Node node : chapter.nodes.values()) {
                if (node.hasReachedWhen && ClientProgress.visible(node.key)) {
                    total++;
                    if (ClientProgress.isGuideReached(node.key)) {
                        reached++;
                    }
                }
            }
        }
        return new int[]{reached, total};
    }

    private static int[] questCounts(BookIndexLogic.VisibleBook book) {
        int done = 0;
        int total = 0;
        for (ClientModel.Chapter chapter : book.chapters()) {
            for (ClientModel.Node node : chapter.nodes.values()) {
                if (!ClientProgress.visible(node.key)) {
                    continue;
                }
                total++;
                if (ClientProgress.state(node.key) == State.DONE) {
                    done++;
                }
            }
        }
        return new int[]{done, total};
    }

    private void drawBookIcon(GuiGraphicsExtractor g, @Nullable ClientModel m, BookIndexLogic.VisibleBook book,
                              int x, int y, int size) {
        Identifier tex = m == null ? null : m.bookIconTexture(book.bookId());
        ItemStack stack = m == null ? ItemStack.EMPTY : m.bookIcon(book.bookId());
        if (tex == null && stack.isEmpty() && !book.chapters().isEmpty()) {
            ClientModel.Chapter first = book.chapters().get(0);
            tex = first.iconTexture;
            if (tex == null) {
                stack = first.displayIcon();
            }
        }
        if (tex != null) {
            int[] dims = Tiles.textureSize(tex);
            if (dims[0] > 0 && dims[1] > 0) {
                GuiCompat.blit(g, tex, x, y, 0, 0, size, size, dims[0], dims[1], dims[0], dims[1]);
                return;
            }
        }
        if (stack.isEmpty()) {
            stack = ModItems.guideBook() != null ? new ItemStack(ModItems.guideBook())
                    : new ItemStack(Items.BOOK);
        }
        if (size == 16) {
            g.item(stack, x, y);
        } else {
            float scale = size / 16f;
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(scale, scale);
            g.item(stack, 0, 0);
            g.pose().popMatrix();
        }
    }

    private static void drawChevron(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x, y, x + 1, y + 7, color);
        g.fill(x + 1, y + 1, x + 2, y + 6, color);
        g.fill(x + 2, y + 2, x + 3, y + 5, color);
        g.fill(x + 3, y + 3, x + 4, y + 4, color);
    }

    private String trim(String text, int maxWidth) {
        if (text == null || maxWidth <= 0) {
            return "";
        }
        if (Ui.textWidth(font, text) <= maxWidth) {
            return text;
        }
        int ell = Ui.textWidth(font, "…");
        int room = Math.max(4, maxWidth - ell);
        String cut = font.plainSubstrByWidth(text, room);
        while (!cut.isEmpty() && Ui.textWidth(font, cut) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private List<String> wrapLines(String text, int firstW, int nextW, int maxLines) {
        List<String> wrapped = FtbText.wrap(text.replace('\n', ' ').trim(), Math.max(24, firstW),
                Math.max(24, nextW), s -> Ui.textWidth(font, s));
        if (wrapped.size() <= maxLines) {
            return wrapped;
        }
        List<String> out = new ArrayList<>(maxLines);
        for (int i = 0; i < maxLines - 1; i++) {
            out.add(wrapped.get(i));
        }
        out.add(trim(wrapped.get(maxLines - 1), Math.max(24, nextW)));
        return out;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == InputConstants.KEY_K && (modifiers & (InputConstants.MOD_CONTROL | InputConstants.MOD_SUPER)) != 0) {
            ProgressFeedback.click();
            searchOverlay().open(this);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.charTyped(codePoint, modifiers);
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int mx = (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int my = (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));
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
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.mouseScrolled(mouseX, mouseY, deltaY);
        }
        double ly = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        if (lastPlan != null && lastPlan.maxScroll() > 0
                && ly >= lastPlan.viewTop() && ly < lastPlan.viewBottom()) {
            scrollTarget = Math.clamp(scrollTarget - (float) deltaY * 38f, 0, lastPlan.maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public void onClose() {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            searchOverlay.close();
            return;
        }
        if (parent != null && minecraft != null) {
            ProgressFeedback.click();
            GuiCompat.setScreen(minecraft, parent);
        } else {
            super.onClose();
        }
    }
}
