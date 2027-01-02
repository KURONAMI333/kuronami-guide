package com.kuronami.guide.client;

import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Official modern technical / wiki shell ({@code shell.style: "sidebar"}): collapsible left accordion chapter tree
 * with section dividers, inline live search and active-entry indicator + spacious single-column reading pane with a
 * minimalist header (toggle + title + {@code ←} {@code →} {@code ×}). Works orthogonally with any v2.x/v3.x book.
 */
public final class SidebarBookScreen extends GuideScreen {

    private static final int ROW_H = 17;
    private static final int SECTION_H = 13;
    private static final int SIDEBAR_SEARCH_H = 18;
    private static final int SIDEBAR_FOOTER_H = 22;

    private record Click(int x, int y, int w, int h, Runnable action) {
    }

    @Nullable
    private final Screen parent;
    private final String bookId;
    @Nullable
    private String selectedChapterId;
    @Nullable
    private String activeNodeKey;

    private ClientModel.BookMeta meta;
    private List<ClientModel.Chapter> bookChapters = List.of();
    private final Set<String> expandedChapters = new LinkedHashSet<>();
    private final SidebarBookLayout.History history = new SidebarBookLayout.History();
    private final GuideAtmosphere atmosphere = new GuideAtmosphere();
    private final List<Click> clicks = new ArrayList<>();

    @Nullable
    private Boolean userSidebarOpen;
    @Nullable
    private EditBox filterField;
    private String filterQuery = "";
    @Nullable
    private GuideSearchOverlay searchOverlay;
    @Nullable
    private GuidePageView pageView;
    @Nullable
    private List<Component> hoverTip;

    private float navScroll;
    private float navScrollTarget;
    private int navMaxScroll;
    private long openedAtNanos;
    private boolean openSoundPlayed;
    private float uiScaleRatio = 1f;
    private int uiWidth;
    private int uiHeight;
    @Nullable
    private SidebarBookLayout.Layout lastLayout;

    public SidebarBookScreen(@Nullable Screen parent, String bookId,
                             @Nullable String chapterId, @Nullable String nodeKey) {
        super(Component.literal(""));
        this.parent = parent;
        this.bookId = bookId;
        this.selectedChapterId = chapterId;
        this.activeNodeKey = nodeKey;
    }

    /** Opens a sidebar-styled book on the requested entry, or on its remembered/first chapter's first entry. */
    public static void open(@Nullable Screen parent, String bookId,
                            @Nullable String chapterId, @Nullable String nodeKey) {
        ClientModel m = ClientProgress.model();
        if (m == null || ProgressScreen.refused()) {
            return;
        }
        String resolvedChapter = chapterId;
        if (nodeKey != null && !nodeKey.isBlank()) {
            ClientModel.Chapter owner = m.chapterOf.get(nodeKey);
            if (owner != null) {
                resolvedChapter = owner.id;
            }
        }
        PendingToasts.suspendOnce();
        GuiCompat.setScreen(Minecraft.getInstance(), new SidebarBookScreen(parent, bookId, resolvedChapter, nodeKey));
    }

    @Override
    protected void init() {
        ClientModel m = ClientProgress.model();
        meta = m == null ? null : m.bookMeta(bookId);
        bookChapters = m == null ? List.of() : BookIndexLogic.chaptersOf(m, bookId, selectedChapterId);
        Ui.applyBookLook(meta);
        ProgressFeedback.setClickSoundOverride(meta == null ? null : meta.shell().sounds().click());
        atmosphere.setPreset(meta == null ? "none" : meta.shell().atmosphere());

        if (activeNodeKey != null && m != null) {
            ClientModel.Chapter owner = m.chapterOf.get(activeNodeKey);
            if (owner != null) {
                selectedChapterId = owner.id;
            }
        }
        if ((selectedChapterId == null || findChapter(selectedChapterId) == null) && !bookChapters.isEmpty()) {
            String remembered = ProgressScreen.rememberedChapter(bookId);
            selectedChapterId = findChapter(remembered) != null ? remembered : bookChapters.get(0).id;
        }
        if (activeNodeKey == null && selectedChapterId != null) {
            ClientModel.Chapter ch = findChapter(selectedChapterId);
            List<ClientModel.Node> entries = entriesOf(ch);
            if (!entries.isEmpty()) {
                activeNodeKey = entries.get(0).key;
            }
        }
        if (selectedChapterId != null) {
            expandedChapters.add(selectedChapterId);
            ProgressScreen.rememberChapter(bookId, selectedChapterId);
        }
        if (activeNodeKey != null) {
            history.visit(activeNodeKey);
            BookReadState.get().markRead(activeNodeKey);
            ensurePageView(activeNodeKey);
        }

        if (filterField == null) {
            filterField = new EditBox(font, 0, 0, 100, 12,
                    Component.translatable("screen.kuronami_guide.book_search"));
            filterField.setBordered(false);
            filterField.setMaxLength(100);
            filterField.setHint(Component.translatable("screen.kuronami_guide.book_search")
                    .withStyle(ChatFormatting.GRAY));
            filterField.setResponder(v -> {
                filterQuery = v == null ? "" : v;
                navScroll = 0f;
                navScrollTarget = 0f;
            });
        }
        filterField.setTextColor(Ui.TEXT);
        addWidget(filterField);

        if (openedAtNanos == 0L) {
            openedAtNanos = System.nanoTime();
        }
        if (!openSoundPlayed) {
            openSoundPlayed = true;
            ProgressFeedback.bookOpening(meta == null ? null : meta.openSound());
        }
    }

    @Override
    public boolean isPauseScreen() {
        if (meta != null && meta.pauseGameOverride() != null) {
            return meta.pauseGameOverride();
        }
        ClientModel m = ClientProgress.model();
        return m != null && m.file.pauseGame;
    }

    private double elapsedSeconds() {
        return openedAtNanos == 0L ? 0.0 : (System.nanoTime() - openedAtNanos) / 1_000_000_000.0;
    }

    @Nullable
    private ClientModel.Chapter findChapter(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (ClientModel.Chapter ch : bookChapters) {
            if (ch.id.equals(id)) {
                return ch;
            }
        }
        return null;
    }

    private List<ClientModel.Node> entriesOf(@Nullable ClientModel.Chapter ch) {
        if (ch == null) {
            return List.of();
        }
        List<ClientModel.Node> out = new ArrayList<>();
        for (ClientModel.Node n : ch.nodes.values()) {
            if (ClientProgress.visible(n.key)) {
                out.add(n);
            }
        }
        return BookIndexLogic.orderChapterNodes(out);
    }

    private void ensurePageView(String nodeKey) {
        if (pageView == null) {
            pageView = new GuidePageView(nodeKey)
                    .showHeader(true)
                    .showBreadcrumb(false)
                    .showTasks(true)
                    .showFooter(true)
                    .setDeferTooltips(true)
                    .onNavigate(this::navigateTo);
        } else if (!nodeKey.equals(pageView.entry())) {
            pageView.setEntry(nodeKey);
        }
    }

    private void navigateTo(String nodeKey) {
        navigateInternal(nodeKey, true);
    }

    private boolean navigateInternal(String nodeKey, boolean recordHistory) {
        ClientModel m = ClientProgress.model();
        if (m == null || nodeKey == null) {
            return false;
        }
        ClientModel.Node node = m.nodesByKey.get(nodeKey);
        if (node == null || !ClientProgress.visible(nodeKey)) {
            return false;
        }
        boolean soft = meta != null && meta.softProgress();
        if (!soft && ProgressScreen.refusesDetails(node)) {
            ProgressFeedback.locked();
            return false;
        }
        ClientModel.Chapter owner = m.chapterOf.get(nodeKey);
        if (owner != null) {
            if (!bookId.equals(BookIndexLogic.effectiveBookId(owner))) {
                GuidePageScreen.open(this, nodeKey);
                return false;
            }
            selectedChapterId = owner.id;
            expandedChapters.add(owner.id);
            ProgressScreen.rememberChapter(bookId, owner.id);
        }
        activeNodeKey = nodeKey;
        if (recordHistory) {
            history.visit(nodeKey);
        }
        BookReadState.get().markRead(nodeKey);
        ensurePageView(nodeKey);
        if (lastLayout != null && lastLayout.overlaySidebar()) {
            userSidebarOpen = Boolean.FALSE;
        }
        ProgressFeedback.bookFlip(meta == null ? null : meta.flipSound());
        return true;
    }

    private void goBack() {
        String prev = history.peekBack();
        if (prev != null && navigateInternal(prev, false)) {
            history.back();
        }
    }

    private void goForward() {
        String next = history.peekForward();
        if (next != null && navigateInternal(next, false)) {
            history.forward();
        }
    }

    private void toggleSidebar() {
        boolean currentlyOpen = lastLayout != null && lastLayout.sidebarVisible();
        userSidebarOpen = !currentlyOpen;
        if (!userSidebarOpen && filterField != null) {
            filterField.setFocused(false);
        }
        ProgressFeedback.click();
    }

    private GuideSearchOverlay searchOverlay() {
        if (searchOverlay == null) {
            searchOverlay = new GuideSearchOverlay(font, key -> {
                ClientModel m = ClientProgress.model();
                ClientModel.Chapter owner = m == null ? null : m.chapterOf.get(key);
                if (owner != null && bookId.equals(BookIndexLogic.effectiveBookId(owner))) {
                    navigateTo(key);
                } else {
                    GuidePageScreen.open(this, key);
                }
            });
        }
        return searchOverlay;
    }

    @Override
    protected void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Ui.textScale = ClientConfig.textScale();
        clicks.clear();
        hoverTip = null;
        double elapsed = elapsedSeconds();
        BookShell shell = meta == null ? BookShell.EMPTY : meta.shell();
        FrameRenderContext bgCtx = new FrameRenderContext(g, bookId, "sidebar", "page",
                width, height, 0, 0, width, height, mouseX, mouseY, partialTick, elapsed);
        FrameDraw.drawBackdrop(g, width, height, shell, bgCtx, () -> renderBlurredBackground(partialTick));
        atmosphere.render(g, width, height, elapsed, ClientConfig.reduceMotion());

        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        boolean overlayOpen = searchOverlay != null && searchOverlay.isOpen();
        int lmx = overlayOpen ? Integer.MIN_VALUE : (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = overlayOpen ? Integer.MIN_VALUE : (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));

        SidebarBookLayout.Layout layout = SidebarBookLayout.compute(uiWidth, uiHeight, userSidebarOpen);
        lastLayout = layout;
        if (filterField != null) {
            boolean showFilter = layout.sidebarVisible();
            filterField.setVisible(showFilter);
            filterField.setEditable(showFilter);
            filterField.active = showFilter;
        }

        g.pose().pushMatrix();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio);
        }

        // Main container surface
        Ui.surface(g, layout.frameX(), layout.frameY(), layout.frameW(), layout.frameH(), Ui.R4, Ui.PANEL);

        // Reading pane (drawn first so an overlay sidebar on narrow screens sits cleanly on top of it)
        drawReadingPane(g, layout, layout.overlaySidebar() ? Integer.MIN_VALUE : lmx,
                layout.overlaySidebar() ? Integer.MIN_VALUE : lmy, partialTick);

        if (layout.sidebarVisible()) {
            if (layout.overlaySidebar()) {
                g.fill(layout.sidebarX() + layout.sidebarW(), layout.frameY(),
                        layout.frameX() + layout.frameW(), layout.frameY() + layout.frameH(), 0x55000000);
            }
            drawSidebar(g, layout, lmx, lmy, partialTick);
        }

        Ui.outline(g, layout.frameX(), layout.frameY(), layout.frameW(), layout.frameH(), Ui.R4, Ui.HAIRLINE);
        g.pose().popMatrix();

        // Tooltips at raw MC coordinates outside scaled pose
        if (!overlayOpen) {
            if (!layout.overlaySidebar() && pageView != null) {
                pageView.renderTooltips(g, mouseX, mouseY);
            }
            if (hoverTip != null) {
                Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
            }
        }
        if (searchOverlay != null) {
            searchOverlay.render(g, width, height, mouseX, mouseY);
        }
    }

    private void drawReadingPane(GuiGraphicsExtractor g, SidebarBookLayout.Layout layout,
                                 int mouseX, int mouseY, float partialTick) {
        ClientModel m = ClientProgress.model();
        int x = layout.contentX();
        int y = layout.contentY();
        int w = layout.contentW();
        int h = layout.contentH();
        int headerH = SidebarBookLayout.HEADER_H;

        // Quiet header band: [sidebar toggle] + title/crumb + ONLY [←] [→] [×]
        if ((Ui.PAGE_HEADER >>> 24) > 0) {
            Ui.band(g, x, y, w, headerH, Ui.R4, true, Ui.PAGE_HEADER);
        }
        g.fill(x, y + headerH - 1, x + w, y + headerH, Ui.HAIRLINE);

        boolean interactive = !layout.overlaySidebar();
        int lx = x + 6;
        // Sidebar collapse/expand button
        drawHeaderButton(g, layout.sidebarVisible() ? "fold" : "chevron_right", lx, y + 4, 16, 16, true, interactive,
                Component.translatable("screen.kuronami_guide.sidebar.toggle_nav"), mouseX, mouseY,
                this::toggleSidebar);
        lx += 20;

        // Minimalist right actions: ONLY ← → ×
        int rx = x + w - 6;
        rx -= 16;
        drawHeaderButton(g, "cross", rx, y + 4, 16, 16, true, interactive,
                Component.translatable("screen.kuronami_guide.page.close_tip"), mouseX, mouseY, this::onClose);
        rx -= 18;
        drawHeaderButton(g, "chevron_right", rx, y + 4, 16, 16, history.canForward(), interactive,
                Component.translatable("screen.kuronami_guide.sidebar.forward"), mouseX, mouseY, this::goForward);
        rx -= 18;
        drawHeaderButton(g, "back", rx, y + 4, 16, 16, history.canBack(), interactive,
                Component.translatable("screen.kuronami_guide.sidebar.back"), mouseX, mouseY, this::goBack);

        // Breadcrumb / active title
        ClientModel.Node node = (m == null || activeNodeKey == null) ? null : m.nodesByKey.get(activeNodeKey);
        ClientModel.Chapter ch = (m == null || activeNodeKey == null) ? findChapter(selectedChapterId)
                : m.chapterOf.get(activeNodeKey);
        String heading = "";
        if (ch != null) {
            heading = ch.title.getString();
        }
        if (node != null) {
            String nt = ClientProgress.displayTitle(node).getString();
            heading = heading.isEmpty() ? nt : heading + " / " + nt;
        } else if (meta != null && meta.title() != null) {
            heading = meta.title();
        }
        int titleRoom = Math.max(16, rx - lx - 6);
        Ui.text(g, font, Ui.trimStyled(font, heading, titleRoom, false, 1f), lx, y + 8, Ui.MUTED);

        // Spacious single-column reading body
        if (activeNodeKey != null) {
            ensurePageView(activeNodeKey);
            int padX = Math.max(10, Math.min(24, w / 20));
            int bodyX = x + padX;
            int bodyY = y + headerH + 4;
            int bodyW = Math.max(100, w - padX * 2);
            int bodyH = Math.max(40, h - headerH - 8);
            pageView.setUiScaleRatio(uiScaleRatio);
            pageView.render(g, bodyX, bodyY, bodyW, bodyH, mouseX, mouseY, partialTick);
            if (node != null) {
                ClientProgress.drawPageCornerStamp(g, node, meta, bodyX, bodyY, bodyW, bodyH, 4, true);
            }
        }
    }

    private void drawSidebar(GuiGraphicsExtractor g, SidebarBookLayout.Layout layout,
                             int mouseX, int mouseY, float partialTick) {
        ClientModel m = ClientProgress.model();
        int x = layout.sidebarX();
        int y = layout.sidebarY();
        int w = layout.sidebarW();
        int h = layout.sidebarH();
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        int railBg = light ? 0xFFF0E6D2 : Ui.RAIL_CLOSED;
        Ui.surface(g, x, y, w, h, Ui.R4, railBg);
        g.fill(x + w - 1, y, x + w, y + h, Ui.HAIRLINE);

        // Book title header at top of sidebar
        String bookTitle = meta != null && meta.title() != null && !meta.title().isBlank()
                ? meta.title() : Component.translatable("screen.kuronami_guide.book_index").getString();
        Ui.text(g, font, Ui.trimStyled(font, bookTitle, Math.max(20, w - 16), true, 1f),
                x + 8, y + 7, Ui.BRIGHT);

        // Inline filter field
        int searchY = y + 21;
        int searchX = x + 6;
        int searchW = Math.max(30, w - 13);
        Ui.surface(g, searchX, searchY, searchW, SIDEBAR_SEARCH_H, Ui.R2, Ui.OVERLAY_0);
        Ui.outline(g, searchX, searchY, searchW, SIDEBAR_SEARCH_H, Ui.R2,
                filterField != null && filterField.isFocused() ? Tiles.withAlpha(Ui.ACCENT, 0.75f) : Ui.HAIRLINE);
        Tiles.icon(g, "search", searchX + 4, searchY + 5, 8, Ui.MUTED);
        if (filterField != null) {
            filterField.setX(searchX + 15);
            filterField.setY(searchY + 5);
            filterField.setWidth(Math.max(12, searchW - 18));
            GuiCompat.renderWidget(g, filterField, mouseX, mouseY, partialTick);
        }

        // Scrollable accordion chapter tree
        int listTop = searchY + SIDEBAR_SEARCH_H + 5;
        int listBottom = y + h - SIDEBAR_FOOTER_H - 2;
        int viewH = Math.max(20, listBottom - listTop);
        boolean filtering = filterQuery != null && !filterQuery.isBlank();
        GuideSearch.Query parsedQuery = filtering ? GuideSearch.parseQuery(filterQuery) : null;
        boolean soft = meta != null && meta.softProgress();

        navScrollTarget = Math.clamp(navScrollTarget, 0f, navMaxScroll);
        navScroll += (navScrollTarget - navScroll) * 0.35f;
        navScroll = Math.clamp(navScroll, 0f, navMaxScroll);
        int off = Math.round(navScroll);

        int[] sc = GuideUiScale.toMcScissor(x, listTop, x + w - 1, listBottom, uiScaleRatio);
        g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
        int cursorY = listTop;
        String prevSec = null;
        for (int ci = 0; ci < bookChapters.size(); ci++) {
            ClientModel.Chapter ch = bookChapters.get(ci);
            List<ClientModel.Node> allEntries = entriesOf(ch);
            List<ClientModel.Node> shownEntries;
            if (filtering && parsedQuery != null && parsedQuery.hasPositive()) {
                shownEntries = new ArrayList<>();
                for (ClientModel.Node n : allEntries) {
                    if (matchesFilter(n, ch, parsedQuery)) {
                        shownEntries.add(n);
                    }
                }
                if (shownEntries.isEmpty() && !GuideSearch.matches(GuideSearch.normalizeQuery(ch.title.getString()), filterQuery)) {
                    continue;
                }
            } else {
                shownEntries = allEntries;
            }

            // Section divider header
            String sec = ch.section == null ? null : ch.section.getString().trim();
            if (sec != null && !sec.isEmpty() && !sec.equals(prevSec)) {
                int sy = cursorY - off;
                if (sy + SECTION_H > listTop && sy < listBottom) {
                    if (cursorY > listTop) {
                        g.fill(x + 8, sy + 1, x + w - 9, sy + 2, Tiles.withAlpha(Ui.HAIRLINE, 0.7f));
                    }
                    Ui.text(g, font, Ui.trimStyled(font, sec, Math.max(16, w - 16), false, 1f),
                            x + 8, sy + 4, Ui.DIM);
                }
                cursorY += SECTION_H;
                prevSec = sec;
            } else if (ci > 0 && ch.groupDivider) {
                int sy = cursorY - off;
                if (sy + 5 > listTop && sy < listBottom) {
                    g.fill(x + 8, sy + 2, x + w - 9, sy + 3, Tiles.withAlpha(Ui.HAIRLINE, 0.75f));
                }
                cursorY += 5;
            }

            // Accordion chapter row
            boolean open = filtering || expandedChapters.contains(ch.id);
            int ry = cursorY - off;
            if (ry + ROW_H > listTop && ry < listBottom) {
                boolean over = mouseY >= listTop && mouseY < listBottom
                        && mouseX >= x + 4 && mouseX < x + w - 5
                        && mouseY >= ry && mouseY < ry + ROW_H;
                if (over) {
                    Ui.surface(g, x + 4, ry, w - 9, ROW_H, Ui.R2, Ui.OVERLAY_1);
                }
                Tiles.icon(g, open ? "fold" : "chevron_right", x + 7, ry + 5, 7, Ui.MUTED);
                String chLabel = Ui.trimStyled(font, ch.title.getString(), Math.max(16, w - 24), true, 1f);
                Ui.text(g, font, "§l" + chLabel, x + 17, ry + 4, over ? Ui.BRIGHT : Ui.TEXT);
                int visTop = Math.max(ry, listTop);
                int visBot = Math.min(ry + ROW_H, listBottom);
                if (visBot > visTop) {
                    clicks.add(new Click(x + 4, visTop, w - 9, visBot - visTop, () -> {
                        ProgressFeedback.click();
                        if (!expandedChapters.remove(ch.id)) {
                            expandedChapters.add(ch.id);
                        }
                    }));
                }
            }
            cursorY += ROW_H;

            if (!open) {
                continue;
            }
            for (ClientModel.Node node : shownEntries) {
                int ey = cursorY - off;
                if (ey + ROW_H > listTop && ey < listBottom) {
                    boolean active = node.key.equals(activeNodeKey);
                    boolean over = mouseY >= listTop && mouseY < listBottom
                            && mouseX >= x + 10 && mouseX < x + w - 5
                            && mouseY >= ey && mouseY < ey + ROW_H;
                    if (active || over) {
                        Ui.surface(g, x + 10, ey, w - 15, ROW_H, Ui.R2, active ? Ui.OVERLAY_1 : Ui.OVERLAY_0);
                    }
                    if (active) {
                        g.fill(x + 10, ey + 2, x + 12, ey + ROW_H - 2, Ui.ACCENT);
                    }
                    boolean reached = soft
                            ? ClientProgress.isGuideReached(node.key)
                            : ClientProgress.state(node.key) == State.DONE;
                    int rightReserve = reached ? 12 : 4;
                    String title = ClientProgress.displayTitle(node).getString();
                    String shown = Ui.trimStyled(font, title, Math.max(16, w - 24 - rightReserve), active, 1f);
                    Ui.text(g, font, shown, x + 16, ey + 4, active ? Ui.BRIGHT : (over ? Ui.TEXT : Ui.MUTED));
                    if (reached) {
                        Tiles.icon(g, "tick", x + w - 15, ey + 5, 7, Tiles.softReachedInk(light));
                    }
                    int visTop = Math.max(ey, listTop);
                    int visBot = Math.min(ey + ROW_H, listBottom);
                    if (visBot > visTop) {
                        clicks.add(new Click(x + 10, visTop, w - 15, visBot - visTop, () -> navigateTo(node.key)));
                    }
                }
                cursorY += ROW_H;
            }
        }
        g.disableScissor();

        int totalH = cursorY - listTop;
        navMaxScroll = Math.max(0, totalH - viewH);
        if (navMaxScroll > 0) {
            int barX = x + w - 4;
            int thumbH = Math.max(14, Math.round(viewH * (viewH / (float) Math.max(1, totalH))));
            int thumbY = listTop + Math.round((viewH - thumbH) * (navScroll / navMaxScroll));
            g.fill(barX, listTop, barX + 2, listBottom, Tiles.withAlpha(Ui.HAIRLINE, 0.45f));
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, Tiles.withAlpha(Ui.ACCENT, 0.75f));
        }

        // Bottom utility strip (Library Hub + Settings)
        int footY = y + h - SIDEBAR_FOOTER_H;
        g.fill(x + 4, footY, x + w - 5, footY + 1, Ui.HAIRLINE);
        int fx = x + 6;
        if (m != null && BookIndexLogic.visibleBooks(m).size() >= 2) {
            drawHeaderButton(g, "library", fx, footY + 3, 16, 16, true, true,
                    Component.translatable("screen.kuronami_guide.book_library"), mouseX, mouseY, () -> {
                        ProgressFeedback.click();
                        GuiCompat.setScreen(Minecraft.getInstance(), new BookLibraryScreen(this));
                    });
            fx += 20;
        }
        drawHeaderButton(g, "gear", fx, footY + 3, 16, 16, true, true,
                Component.translatable("screen.kuronami_guide.settings"), mouseX, mouseY, () -> {
                    ProgressFeedback.click();
                    GuiCompat.setScreen(Minecraft.getInstance(), new SettingsScreen(this, bookId));
                });
    }

    private static boolean matchesFilter(ClientModel.Node node, ClientModel.Chapter ch, GuideSearch.Query query) {
        if (ClientProgress.isUnknownActive(node)) {
            String safe = GuideSearch.normalizeQuery(ClientProgress.displayTitle(node).getString()
                    + " " + ch.title.getString());
            return query.matches(safe) || GuideSearch.matchesNgram(safe, query.normalised());
        }
        String hay = node.searchText() + " " + GuideSearch.normalizeQuery(ch.title.getString());
        return query.matches(hay) || GuideSearch.matchesNgram(hay, query.normalised());
    }

    private void drawHeaderButton(GuiGraphicsExtractor g, String icon, int x, int y, int w, int h, boolean enabled,
                                  boolean interactive, Component tip, int mouseX, int mouseY, Runnable action) {
        boolean over = interactive && enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (over) {
            Ui.surface(g, x, y, w, h, Ui.R2, Ui.OVERLAY_1);
            hoverTip = List.of(tip);
        }
        Tiles.icon(g, icon, x + (w - 9) / 2f, y + (h - 9) / 2f, 9,
                !enabled ? Ui.DIM : (over ? Ui.BRIGHT : Ui.MUTED));
        if (enabled && interactive) {
            clicks.add(new Click(x, y, w, h, action));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.mouseClicked(mouseX, mouseY, button);
        }
        double lmxD = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        double lmyD = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        int mx = (int) Math.round(lmxD);
        int my = (int) Math.round(lmyD);
        if (filterField != null && filterField.isVisible() && filterField.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(lmxD, lmyD, new net.minecraft.client.input.MouseButtonInfo(button, 0)), false)) {
            setFocused(filterField);
            return true;
        }
        if (filterField != null) {
            filterField.setFocused(false);
        }
        if (button == 0) {
            for (Click click : clicks) {
                if (mx >= click.x() && mx < click.x() + click.w()
                        && my >= click.y() && my < click.y() + click.h()) {
                    click.action().run();
                    return true;
                }
            }
        }
        if (lastLayout != null && lastLayout.overlaySidebar()) {
            boolean inSidebar = mx >= lastLayout.sidebarX() && mx < lastLayout.sidebarX() + lastLayout.sidebarW()
                    && my >= lastLayout.sidebarY() && my < lastLayout.sidebarY() + lastLayout.sidebarH();
            if (!inSidebar) {
                userSidebarOpen = Boolean.FALSE;
            }
            // Overlay sidebar owns all clicks until dismissed; never fall through to underlying pageView
            return true;
        }
        if (pageView != null && pageView.mouseClicked(lmxD, lmyD, button)) {
            return true;
        }
        if (button == 0 && lastLayout != null) {
            if (mx < lastLayout.frameX() || mx >= lastLayout.frameX() + lastLayout.frameW()
                    || my < lastLayout.frameY() || my >= lastLayout.frameY() + lastLayout.frameH()) {
                onClose();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return true;
        }
        if (pageView != null && (lastLayout == null || !lastLayout.overlaySidebar())) {
            double lmx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
            double lmy = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
            double ratio = uiScaleRatio > 0f ? uiScaleRatio : 1f;
            if (pageView.mouseDragged(lmx, lmy, button, dragX / ratio, dragY / ratio)) {
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return true;
        }
        if (pageView != null) {
            double lmx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
            double lmy = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
            pageView.mouseReleased(lmx, lmy, button);
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.mouseScrolled(mouseX, mouseY, deltaY);
        }
        double lmx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
        double lmy = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
        if (lastLayout != null && lastLayout.sidebarVisible()
                && lmx >= lastLayout.sidebarX() && lmx < lastLayout.sidebarX() + lastLayout.sidebarW()
                && lmy >= lastLayout.sidebarY() && lmy < lastLayout.sidebarY() + lastLayout.sidebarH()) {
            if (navMaxScroll > 0 && deltaY != 0) {
                navScrollTarget = Math.clamp(navScrollTarget - (float) deltaY * 24f, 0f, navMaxScroll);
            }
            return true;
        }
        if (lastLayout != null && lastLayout.overlaySidebar()) {
            return true;
        }
        if (pageView != null) {
            return pageView.mouseScrolled(lmx, lmy, deltaY);
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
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
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == InputConstants.KEY_ESCAPE) {
            if (filterField != null && filterField.isFocused()) {
                filterField.setFocused(false);
                return true;
            }
            onClose();
            return true;
        }
        if (filterField != null && filterField.isFocused()) {
            return filterField.keyPressed(GuiCompat.keyEvent(keyCode, scanCode, modifiers));
        }
        if (keyCode == InputConstants.KEY_LEFT && (modifiers & InputConstants.MOD_ALT) != 0) {
            goBack();
            return true;
        }
        if (keyCode == InputConstants.KEY_RIGHT && (modifiers & InputConstants.MOD_ALT) != 0) {
            goForward();
            return true;
        }
        if (keyCode == InputConstants.KEY_BACKSPACE && history.canBack()) {
            goBack();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (searchOverlay != null && searchOverlay.isOpen()) {
            return searchOverlay.charTyped(codePoint, modifiers);
        }
        if (filterField != null && filterField.isFocused()) {
            return filterField.charTyped(new net.minecraft.client.input.CharacterEvent(codePoint));
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            ProgressFeedback.click();
            GuiCompat.setScreen(minecraft, parent);
        }
    }

    @Override
    public void removed() {
        super.removed();
        Ui.applyBookLook((ClientModel.BookMeta) null);
        ProgressFeedback.setClickSoundOverride(null);
        PendingToasts.flushIfNotSuspended(() -> {
            QuestToast.flushPending();
            ExperienceToast.flushPending();
            RewardToast.flushPending();
        });
    }
}
