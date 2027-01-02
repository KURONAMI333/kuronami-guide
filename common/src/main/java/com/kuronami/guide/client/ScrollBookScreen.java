package com.kuronami.guide.client;

import com.kuronami.guide.api.client.EntityPreviewContext;
import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideSceneWidget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Official horizontal scroll shell ({@code shell.style: "scroll"}): turned wooden roller rods with smooth outward
 * unroll animation, woven top/bottom brocade trim bands, handmade washi/parchment body (all swappable per book via
 * {@code shell.scroll_texture} / {@code rod_texture} / {@code band_texture}), subtle ambient atmosphere particles,
 * full two-tier navigation ({@code gallery} / {@code catalog} / {@code list} overview -&gt; detail page -&gt; return
 * restoring scroll offset), and first-view stamp slam animation.
 */
public final class ScrollBookScreen extends Screen {

    private static final ResourceLocation DEFAULT_PAPER =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_paper.png");
    private static final ResourceLocation DEFAULT_ROD =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_rod.png");
    private static final ResourceLocation DEFAULT_BAND =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_band.png");

    private static final int TOP_BAR_H = 22;
    private static final Set<String> HERO_EXCLUDE_KINDS = Set.of("entity", "entity_view", "model_view", "scene");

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
    private final List<Click> clicks = new ArrayList<>();
    private final GuideAtmosphere atmosphere = new GuideAtmosphere();
    @Nullable
    private GuideSearchOverlay searchOverlay;
    @Nullable
    private GuidePageView detailView;
    @Nullable
    private List<Component> hoverTip;

    private long openedAtNanos;
    private boolean openSoundPlayed;
    private float overviewScroll;
    private float overviewScrollTarget;
    private int overviewMaxScroll;
    private float uiScaleRatio = 1f;
    private int uiWidth;
    private int uiHeight;
    @Nullable
    private ScrollUnrollMath.ScrollFrame lastFrame;
    @Nullable
    private String analyzedNodeKey;
    private long analyzedRevision = Long.MIN_VALUE;
    private String analyzedLocale = "";
    @Nullable
    private WideDetailLayout.Analysis detailAnalysis;
    @Nullable
    private WideDetailLayout.Plan lastDetailPlan;
    private int detailHeroIndex;
    private float detailHeroSpinYaw;
    private boolean detailHeroUserDragged;
    private boolean draggingDetailHero;
    private double detailHeroDragLastX;
    @Nullable
    private String detailSceneTarget;
    @Nullable
    private GuideSceneWidget detailSceneWidget;
    private boolean draggingDetailScene;

    public ScrollBookScreen(@Nullable Screen parent, String bookId,
                            @Nullable String chapterId, @Nullable String nodeKey) {
        super(Component.literal(""));
        this.parent = parent;
        this.bookId = bookId;
        this.selectedChapterId = chapterId;
        this.activeNodeKey = nodeKey;
    }

    /** Opens a scroll-styled book directly on its overview or a specific entry key. */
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
        Minecraft.getInstance().setScreen(new ScrollBookScreen(parent, bookId, resolvedChapter, nodeKey));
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
        if (selectedChapterId != null) {
            ProgressScreen.rememberChapter(bookId, selectedChapterId);
            float saved = OverviewConfig.rememberedScroll(bookId, selectedChapterId);
            overviewScroll = saved;
            overviewScrollTarget = saved;
        }
        if (activeNodeKey != null) {
            ensureDetailView(activeNodeKey);
        }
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

    @Nullable
    private ClientModel.Chapter selectedChapter() {
        ClientModel.Chapter ch = findChapter(selectedChapterId);
        return ch != null ? ch : (bookChapters.isEmpty() ? null : bookChapters.get(0));
    }

    private List<ClientModel.Node> entriesOf(@Nullable ClientModel.Chapter chapter) {
        if (chapter == null) {
            return List.of();
        }
        List<ClientModel.Node> visible = new ArrayList<>();
        for (ClientModel.Node n : chapter.nodes.values()) {
            if (ClientProgress.visible(n.key)) {
                visible.add(n);
            }
        }
        return BookIndexLogic.orderChapterNodes(visible);
    }

    private void resetDetailStage() {
        detailHeroIndex = 0;
        detailHeroSpinYaw = 0f;
        detailHeroUserDragged = false;
        draggingDetailHero = false;
        draggingDetailScene = false;
        detailSceneTarget = null;
        detailSceneWidget = null;
        lastDetailPlan = null;
        analyzedNodeKey = null;
        analyzedRevision = Long.MIN_VALUE;
        analyzedLocale = "";
        detailAnalysis = null;
    }

    private void ensureDetailView(String nodeKey) {
        if (detailView == null) {
            detailView = new GuidePageView(nodeKey)
                    .showHeader(true)
                    .showBreadcrumb(false)
                    .showTasks(true)
                    .showFooter(true)
                    .setDeferTooltips(true)
                    .onNavigate(this::openDetail);
            resetDetailStage();
        } else if (!nodeKey.equals(detailView.entry())) {
            detailView.setEntry(nodeKey);
            resetDetailStage();
        }
    }

    private void openDetail(String nodeKey) {
        ClientModel m = ClientProgress.model();
        if (m == null || nodeKey == null) {
            return;
        }
        ClientModel.Node node = m.nodesByKey.get(nodeKey);
        if (node == null || !ClientProgress.visible(nodeKey)) {
            return;
        }
        boolean soft = meta != null && meta.softProgress();
        if (!soft && ProgressScreen.refusesDetails(node)) {
            ProgressFeedback.locked();
            return;
        }
        OverviewConfig.rememberScroll(bookId, selectedChapterId, overviewScrollTarget);
        ClientModel.Chapter owner = m.chapterOf.get(nodeKey);
        if (owner != null) {
            if (!bookId.equals(BookIndexLogic.effectiveBookId(owner))) {
                // cross-book link hands off cleanly to that book's screen
                GuidePageScreen.open(this, nodeKey);
                return;
            }
            selectedChapterId = owner.id;
            ProgressScreen.rememberChapter(bookId, owner.id);
        }
        activeNodeKey = nodeKey;
        BookReadState.get().markRead(nodeKey);
        ensureDetailView(nodeKey);
        ProgressFeedback.bookFlip(meta == null ? null : meta.flipSound());
    }

    private void returnToOverview() {
        if (activeNodeKey == null) {
            return;
        }
        activeNodeKey = null;
        resetDetailStage();
        float saved = OverviewConfig.rememberedScroll(bookId, selectedChapterId);
        overviewScroll = saved;
        overviewScrollTarget = saved;
        ProgressFeedback.bookFlip(meta == null ? null : meta.flipSound());
    }

    private void selectChapter(ClientModel.Chapter chapter) {
        if (chapter == null || chapter.id.equals(selectedChapterId)) {
            return;
        }
        OverviewConfig.rememberScroll(bookId, selectedChapterId, overviewScrollTarget);
        selectedChapterId = chapter.id;
        ProgressScreen.rememberChapter(bookId, chapter.id);
        activeNodeKey = null;
        resetDetailStage();
        float saved = OverviewConfig.rememberedScroll(bookId, selectedChapterId);
        overviewScroll = saved;
        overviewScrollTarget = saved;
        ProgressFeedback.bookFlip(meta == null ? null : meta.flipSound());
    }

    private void stepDetailEntry(int delta) {
        if (activeNodeKey == null) {
            return;
        }
        List<ClientModel.Node> entries = entriesOf(selectedChapter());
        if (entries.size() < 2) {
            return;
        }
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).key.equals(activeNodeKey)) {
                int next = i + delta;
                if (next >= 0 && next < entries.size()) {
                    openDetail(entries.get(next).key);
                }
                return;
            }
        }
    }

    private GuideSearchOverlay searchOverlay() {
        if (searchOverlay == null) {
            searchOverlay = new GuideSearchOverlay(font, key -> {
                ClientModel m = ClientProgress.model();
                ClientModel.Chapter owner = m == null ? null : m.chapterOf.get(key);
                if (owner != null && bookId.equals(BookIndexLogic.effectiveBookId(owner))) {
                    openDetail(key);
                } else {
                    GuidePageScreen.open(this, key);
                }
            });
        }
        return searchOverlay;
    }

    private ResourceLocation scrollPaperTex() {
        String custom = meta == null ? null : meta.shell().styleSpec().scrollTexture();
        ResourceLocation parsed = custom == null ? null : ResourceLocation.tryParse(custom);
        return parsed != null ? parsed : DEFAULT_PAPER;
    }

    private ResourceLocation scrollRodTex() {
        String custom = meta == null ? null : meta.shell().styleSpec().rodTexture();
        ResourceLocation parsed = custom == null ? null : ResourceLocation.tryParse(custom);
        return parsed != null ? parsed : DEFAULT_ROD;
    }

    private ResourceLocation scrollBandTex() {
        String custom = meta == null ? null : meta.shell().styleSpec().bandTexture();
        ResourceLocation parsed = custom == null ? null : ResourceLocation.tryParse(custom);
        return parsed != null ? parsed : DEFAULT_BAND;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Ui.textScale = ClientConfig.textScale();
        clicks.clear();
        hoverTip = null;
        double elapsed = elapsedSeconds();
        BookShell shell = meta == null ? BookShell.EMPTY : meta.shell();
        FrameRenderContext bgCtx = new FrameRenderContext(g, bookId, "scroll", activeNodeKey == null ? "index" : "page",
                width, height, 0, 0, width, height, mouseX, mouseY, partialTick, elapsed);
        FrameDraw.drawBackdrop(g, width, height, shell, bgCtx, () -> renderBlurredBackground(partialTick));
        atmosphere.render(g, width, height, elapsed, ClientConfig.reduceMotion());

        uiScaleRatio = Ui.guideUiScaleRatio();
        uiWidth = GuideUiScale.logicalExtent(width, uiScaleRatio);
        uiHeight = GuideUiScale.logicalExtent(height, uiScaleRatio);
        boolean overlayOpen = searchOverlay != null && searchOverlay.isOpen();
        int lmx = overlayOpen ? Integer.MIN_VALUE : (int) Math.round(GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio));
        int lmy = overlayOpen ? Integer.MIN_VALUE : (int) Math.round(GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio));

        ScrollUnrollMath.ScrollFrame frame = ScrollUnrollMath.computeFrame(uiWidth, uiHeight);
        lastFrame = frame;
        float progress = ScrollUnrollMath.progress(elapsed, ClientConfig.reduceMotion());
        ScrollUnrollMath.UnrollState unroll = ScrollUnrollMath.unrollState(frame, progress);

        g.pose().pushPose();
        if (uiScaleRatio != 1f) {
            g.pose().scale(uiScaleRatio, uiScaleRatio, 1f);
        }

        // Clipped unrolling washi body + brocade bands + interior UI
        if (unroll.revealW() > 2) {
            int[] revealSc = GuideUiScale.toMcScissor(unroll.revealX(), frame.paperY(),
                    unroll.revealX() + unroll.revealW(), frame.paperY() + frame.paperH(), uiScaleRatio);
            boolean clipUnroll = !unroll.finished();
            if (clipUnroll) {
                g.flush();
                g.enableScissor(revealSc[0], revealSc[1], revealSc[2], revealSc[3]);
            }
            drawScrollBody(g, frame);
            if (unroll.progress() > 0.25f) {
                drawScrollTopBar(g, frame, lmx, lmy);
                if (activeNodeKey == null) {
                    drawOverviewContent(g, frame, lmx, lmy);
                } else {
                    drawDetailContent(g, frame, lmx, lmy, partialTick, unroll.finished());
                }
            }
            if (clipUnroll) {
                g.flush();
                g.disableScissor();
            }
        }

        // Left & right wooden roller rods (always drawn above the paper edges so the paper visibly rolls out from them)
        drawRollerRod(g, unroll.leftRodX(), frame.outerY(), frame.rodW(), frame.outerH());
        drawRollerRod(g, unroll.rightRodX(), frame.outerY(), frame.rodW(), frame.outerH());

        g.pose().popPose();

        // Tooltips at raw MC screen coordinates outside the scaled pose
        if (!overlayOpen) {
            if (activeNodeKey != null && detailSceneWidget != null) {
                detailSceneWidget.renderTooltips(g, mouseX, mouseY);
            }
            if (activeNodeKey != null && detailView != null) {
                detailView.renderTooltips(g, mouseX, mouseY);
            }
            if (hoverTip != null) {
                Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
            }
        }
        if (searchOverlay != null) {
            searchOverlay.render(g, width, height, mouseX, mouseY);
        }
    }

    private void drawScrollBody(GuiGraphics g, ScrollUnrollMath.ScrollFrame frame) {
        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        // Subtle drop shadow behind the scroll
        g.fill(frame.paperX() + 2, frame.paperY() + 3, frame.paperX() + frame.paperW() + 2,
                frame.paperY() + frame.paperH() + 3, 0x48000000);
        // Tileable handmade washi/parchment body
        ResourceLocation paper = scrollPaperTex();
        if (!light) {
            RenderSystem.setShaderColor(0.24f, 0.21f, 0.19f, 1f);
        }
        for (int ty = frame.paperY(); ty < frame.paperY() + frame.paperH(); ty += 128) {
            int th = Math.min(128, frame.paperY() + frame.paperH() - ty);
            for (int tx = frame.paperX(); tx < frame.paperX() + frame.paperW(); tx += 128) {
                int tw = Math.min(128, frame.paperX() + frame.paperW() - tx);
                g.blit(paper, tx, ty, 0, 0, tw, th, 128, 128);
            }
        }
        if (!light) {
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        // Subtle inner shadow next to the left and right roller rods
        for (int i = 0; i < 6; i++) {
            int alpha = (6 - i) * 10;
            int shade = (alpha << 24);
            g.fill(frame.paperX() + i, frame.paperY(), frame.paperX() + i + 1, frame.paperY() + frame.paperH(), shade);
            g.fill(frame.paperX() + frame.paperW() - 1 - i, frame.paperY(),
                    frame.paperX() + frame.paperW() - i, frame.paperY() + frame.paperH(), shade);
        }
        // Top & bottom brocade bands
        ResourceLocation band = scrollBandTex();
        int topBandY = frame.paperY();
        int botBandY = frame.paperY() + frame.paperH() - frame.bandH();
        for (int tx = frame.paperX(); tx < frame.paperX() + frame.paperW(); tx += 128) {
            int tw = Math.min(128, frame.paperX() + frame.paperW() - tx);
            g.blit(band, tx, topBandY, tw, frame.bandH(), 0, 0, tw, 16, 128, 16);
            g.blit(band, tx, botBandY, tw, frame.bandH(), 0, 0, tw, 16, 128, 16);
        }
    }

    private void drawRollerRod(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y + 3, x + w + 2, y + h + 2, 0x55000000);
        g.blit(scrollRodTex(), x, y, w, h, 0, 0, 24, 128, 24, 128);
    }

    private void drawScrollTopBar(GuiGraphics g, ScrollUnrollMath.ScrollFrame frame, int mouseX, int mouseY) {
        ClientModel m = ClientProgress.model();
        int x = frame.innerX();
        int y = frame.innerY();
        int w = frame.innerW();
        int barH = TOP_BAR_H;
        g.fill(x, y + barH - 1, x + w, y + barH, Tiles.withAlpha(Ui.HAIRLINE, 0.85f));

        // Right-side quiet utility actions (close, settings, search)
        int rx = x + w;
        rx -= 16;
        drawTopIconButton(g, "cross", rx, y + 2, 16, 16,
                Component.translatable("screen.kuronami_guide.page.close_tip"), mouseX, mouseY, this::onClose);
        rx -= 18;
        drawTopIconButton(g, "gear", rx, y + 2, 16, 16,
                Component.translatable("screen.kuronami_guide.settings"), mouseX, mouseY, () -> {
                    ProgressFeedback.click();
                    Minecraft.getInstance().setScreen(new SettingsScreen(this, bookId));
                });
        rx -= 18;
        drawTopIconButton(g, "search", rx, y + 2, 16, 16,
                Component.translatable("screen.kuronami_guide.search"), mouseX, mouseY, () -> {
                    ProgressFeedback.click();
                    searchOverlay().open(this);
                });

        if (activeNodeKey != null) {
            // Detail header: [< Overview] + Chapter / Entry crumb + prev/next arrows
            String backLabel = Component.translatable("screen.kuronami_guide.overview.back_to_list").getString();
            int backW = Math.min(82, 14 + Ui.textWidth(font, backLabel) + 6);
            boolean overBack = mouseX >= x && mouseX < x + backW && mouseY >= y + 2 && mouseY < y + 18;
            if (overBack) {
                Ui.surface(g, x, y + 2, backW, 16, Ui.R2, Ui.OVERLAY_1);
            }
            Tiles.icon(g, "back", x + 3, y + 6, 8, overBack ? Ui.BRIGHT : Ui.MUTED);
            Ui.text(g, font, Ui.trimStyled(font, backLabel, backW - 15, false, 1f),
                    x + 13, y + 6, overBack ? Ui.BRIGHT : Ui.TEXT);
            clicks.add(new Click(x, y + 2, backW, 16, this::returnToOverview));

            // Entry prev/next buttons beside search
            List<ClientModel.Node> entries = entriesOf(selectedChapter());
            int curIdx = -1;
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).key.equals(activeNodeKey)) {
                    curIdx = i;
                    break;
                }
            }
            if (entries.size() > 1 && curIdx >= 0) {
                rx -= 18;
                boolean canNext = curIdx + 1 < entries.size();
                drawTopIconButton(g, "chevron_right", rx, y + 2, 16, 16,
                        Component.translatable("screen.kuronami_guide.page.next_tip"),
                        canNext ? mouseX : Integer.MIN_VALUE, mouseY, () -> stepDetailEntry(1));
                rx -= 18;
                boolean canPrev = curIdx > 0;
                drawTopIconButton(g, "back", rx, y + 2, 16, 16,
                        Component.translatable("screen.kuronami_guide.page.prev_tip"),
                        canPrev ? mouseX : Integer.MIN_VALUE, mouseY, () -> stepDetailEntry(-1));
            }

            ClientModel.Chapter ch = selectedChapter();
            ClientModel.Node node = m == null ? null : m.nodesByKey.get(activeNodeKey);
            String crumb = (ch != null ? ch.title.getString() + " / " : "")
                    + (node != null ? ClientProgress.displayTitle(node).getString() : "");
            int crumbX = x + backW + 6;
            int crumbW = Math.max(16, rx - crumbX - 6);
            Ui.text(g, font, Ui.trimStyled(font, crumb, crumbW, false, 1f), crumbX, y + 6, Ui.MUTED);
            return;
        }

        // Overview header: optional library button + horizontal chapter tabs with section dividers
        int cx = x;
        if (m != null && BookIndexLogic.visibleBooks(m).size() >= 2) {
            drawTopIconButton(g, "library", cx, y + 2, 16, 16,
                    Component.translatable("screen.kuronami_guide.book_library"), mouseX, mouseY, () -> {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new BookLibraryScreen(this));
                    });
            cx += 20;
        }
        int tabsRight = rx - 6;
        String prevSec = null;
        for (int i = 0; i < bookChapters.size(); i++) {
            ClientModel.Chapter ch = bookChapters.get(i);
            String sec = ch.section == null ? null : ch.section.getString().trim();
            if (i > 0 && ((sec != null && !sec.isEmpty() && !sec.equals(prevSec)) || ch.groupDivider)) {
                if (cx + 6 < tabsRight) {
                    g.fill(cx + 2, y + 4, cx + 3, y + 16, Tiles.withAlpha(Ui.HAIRLINE, 0.9f));
                    cx += 6;
                }
            }
            if (sec != null && !sec.isEmpty()) {
                prevSec = sec;
            }
            boolean selected = ch.id.equals(selectedChapterId);
            String label = ch.title.getString();
            int maxTabW = Math.max(36, Math.min(110, (tabsRight - cx) / Math.max(1, bookChapters.size() - i)));
            String shown = Ui.trimStyled(font, label, maxTabW - 10, selected, 1f);
            int tabW = Math.min(maxTabW, Ui.textWidth(font, selected ? "§l" + shown : shown) + 10);
            if (cx + tabW > tabsRight) {
                break;
            }
            boolean over = mouseX >= cx && mouseX < cx + tabW && mouseY >= y + 2 && mouseY < y + 19;
            if (selected) {
                Ui.surface(g, cx, y + 2, tabW, 17, Ui.R2, Ui.OVERLAY_1);
                g.fill(cx + 2, y + 18, cx + tabW - 2, y + 19, Ui.ACCENT);
            } else if (over) {
                Ui.surface(g, cx, y + 2, tabW, 17, Ui.R2, Ui.OVERLAY_0);
            }
            Ui.text(g, font, selected ? "§l" + shown : shown, cx + 5, y + 6,
                    selected ? Ui.BRIGHT : (over ? Ui.TEXT : Ui.MUTED));
            if (over && !shown.equals(label)) {
                hoverTip = List.of(ch.title);
            }
            clicks.add(new Click(cx, y + 2, tabW, 17, () -> selectChapter(ch)));
            cx += tabW + 3;
        }
    }

    private void drawTopIconButton(GuiGraphics g, String icon, int x, int y, int w, int h,
                                   Component tip, int mouseX, int mouseY, Runnable action) {
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (over) {
            Ui.surface(g, x, y, w, h, Ui.R2, Ui.OVERLAY_1);
            hoverTip = List.of(tip);
        }
        Tiles.icon(g, icon, x + (w - 9) / 2f, y + (h - 9) / 2f, 9, over ? Ui.BRIGHT : Ui.MUTED);
        clicks.add(new Click(x, y, w, h, action));
    }

    private void drawOverviewContent(GuiGraphics g, ScrollUnrollMath.ScrollFrame frame,
                                     int mouseX, int mouseY) {
        ClientModel.Chapter ch = selectedChapter();
        if (ch == null) {
            return;
        }
        int areaX = frame.innerX();
        int areaY = frame.innerY() + TOP_BAR_H + 4;
        int areaW = frame.innerW();
        int areaH = Math.max(40, frame.innerH() - TOP_BAR_H - 4);

        boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
        boolean soft = meta != null && meta.softProgress();
        BookIndexLogic.SoftGuideState sg = soft ? ClientProgress.softGuideState(bookId) : null;
        String currentKey = sg == null ? null : sg.currentKey();
        String mode = meta == null ? "gallery" : meta.effectiveOverview(ch);
        OverviewConfig.GallerySpec spec = meta == null ? OverviewConfig.GallerySpec.DEFAULT : meta.effectiveGallery(ch);
        List<ClientModel.Node> nodes = entriesOf(ch);

        if ("tree".equals(mode)) {
            overviewMaxScroll = 0;
            overviewScroll = 0f;
            overviewScrollTarget = 0f;
            drawScrollTreeOverview(g, areaX, areaY, areaW, areaH, nodes, light, soft, currentKey, mouseX, mouseY);
            return;
        }

        if ("list".equals(mode)) {
            drawScrollListOverview(g, areaX, areaY, areaW, areaH, nodes, light, soft, currentKey, mouseX, mouseY);
            return;
        }

        List<String> keys = new ArrayList<>(nodes.size());
        for (ClientModel.Node n : nodes) {
            keys.add(n.key);
        }

        int scrollReserve = 6;
        boolean isCatalog = "catalog".equals(mode);
        OverviewAdaptiveLayout.AdaptivePlan adaptivePlan = null;
        OverviewGalleryLayout.GridPlan plan;
        if (isCatalog) {
            plan = OverviewGalleryLayout.layoutCatalog(areaX, areaY, Math.max(60, areaW - scrollReserve), areaH, keys);
        } else {
            OverviewAdaptiveLayout.CardMode cardMode = OverviewCardRenderer.resolveChapterMode(ch.id, nodes, spec);
            adaptivePlan = OverviewAdaptiveLayout.layout(areaX, areaY, Math.max(60, areaW - scrollReserve), areaH,
                    spec, keys, cardMode);
            plan = adaptivePlan.grid();
        }

        overviewMaxScroll = plan.maxScroll();
        overviewScrollTarget = Mth.clamp(overviewScrollTarget, 0f, overviewMaxScroll);
        overviewScroll += (overviewScrollTarget - overviewScroll) * 0.35f;
        overviewScroll = Mth.clamp(overviewScroll, 0f, overviewMaxScroll);
        int off = Math.round(overviewScroll);

        int[] bodySc = GuideUiScale.toMcScissor(areaX, areaY, areaX + areaW, areaY + areaH, uiScaleRatio);
        if (bodySc[2] > bodySc[0] && bodySc[3] > bodySc[1]) {
            g.flush();
            g.enableScissor(bodySc[0], bodySc[1], bodySc[2], bodySc[3]);
            try {
                for (OverviewGalleryLayout.CardSlot slot : plan.cards()) {
                    int cy = slot.y() - off;
                    if (cy + slot.h() <= areaY || cy >= areaY + areaH) {
                        continue;
                    }
                    ClientModel.Node node = nodes.get(slot.index());
                    boolean inArea = mouseY >= areaY && mouseY < areaY + areaH;
                    boolean over = inArea && mouseX >= slot.x() && mouseX < slot.x() + slot.w()
                            && mouseY >= cy && mouseY < cy + slot.h();
                    boolean isCurrent = soft && node.key.equals(currentKey);
                    boolean isReached = soft && ClientProgress.isGuideReached(node.key);
                    if (isCatalog) {
                        OverviewCardRenderer.drawCatalogCard(g, font, node, slot.x(), cy, slot.w(), slot.h(),
                                light, soft, isCurrent, isReached, over);
                    } else {
                        OverviewCardRenderer.drawAdaptiveGalleryCard(g, font, node, slot.x(), cy, slot.w(), slot.h(),
                                spec, adaptivePlan, light, soft, isCurrent, isReached, over);
                    }
                    if (over) {
                        boolean unk = ClientProgress.isUnknownActive(node);
                        String sub = OverviewGalleryLayout.oneLineSummary(
                                node.subtitle == null ? null : node.subtitle.getString(),
                                GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName), unk);
                        Component t = ClientProgress.displayTitle(node).copy().withStyle(ChatFormatting.BOLD);
                        hoverTip = sub.isEmpty() ? List.of(t)
                                : List.of(t, Component.literal(sub).withStyle(ChatFormatting.GRAY));
                    }
                    int visTop = Math.max(cy, areaY);
                    int visBot = Math.min(cy + slot.h(), areaY + areaH);
                    if (visBot > visTop) {
                        clicks.add(new Click(slot.x(), visTop, slot.w(), visBot - visTop, () -> openDetail(node.key)));
                    }
                }
                g.flush();
            } finally {
                g.disableScissor();
            }
            RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }

        if (overviewMaxScroll > 0) {
            int barX = areaX + areaW - 3;
            int trackH = Math.max(12, areaH - 4);
            int thumbH = Math.max(16, Math.round(trackH * (trackH / (float) Math.max(1, plan.contentH()))));
            int thumbY = areaY + 2 + Math.round((trackH - thumbH) * (overviewScroll / overviewMaxScroll));
            g.fill(barX, areaY + 2, barX + 2, areaY + areaH - 2, Tiles.withAlpha(Ui.HAIRLINE, 0.55f));
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, Tiles.withAlpha(Ui.ACCENT, 0.8f));
        }
    }

    private void drawScrollListOverview(GuiGraphics g, int areaX, int areaY, int areaW, int areaH,
                                        List<ClientModel.Node> nodes, boolean light, boolean soft,
                                        @Nullable String currentKey, int mouseX, int mouseY) {
        int rowH = 22;
        int gap = 2;
        int contentH = nodes.isEmpty() ? 0 : nodes.size() * rowH + (nodes.size() - 1) * gap;
        overviewMaxScroll = Math.max(0, contentH - areaH);
        overviewScrollTarget = Mth.clamp(overviewScrollTarget, 0f, overviewMaxScroll);
        overviewScroll += (overviewScrollTarget - overviewScroll) * 0.35f;
        overviewScroll = Mth.clamp(overviewScroll, 0f, overviewMaxScroll);
        int off = Math.round(overviewScroll);
        int listW = Math.max(60, areaW - (overviewMaxScroll > 0 ? 6 : 0));

        int[] bodySc = GuideUiScale.toMcScissor(areaX, areaY, areaX + areaW, areaY + areaH, uiScaleRatio);
        if (bodySc[2] > bodySc[0] && bodySc[3] > bodySc[1]) {
            g.flush();
            g.enableScissor(bodySc[0], bodySc[1], bodySc[2], bodySc[3]);
            try {
                for (int i = 0; i < nodes.size(); i++) {
                    ClientModel.Node node = nodes.get(i);
                    int ry = areaY + i * (rowH + gap) - off;
                    if (ry + rowH <= areaY || ry >= areaY + areaH) {
                        continue;
                    }
                    boolean inArea = mouseY >= areaY && mouseY < areaY + areaH;
                    boolean over = inArea && mouseX >= areaX && mouseX < areaX + listW
                            && mouseY >= ry && mouseY < ry + rowH;
                    boolean isCurrent = soft && node.key.equals(currentKey);
                    boolean isReached = soft && ClientProgress.isGuideReached(node.key);
                    int bg = over ? (light ? 0x208C6A36 : 0x28E0C088)
                            : (isCurrent ? Tiles.withAlpha(Ui.ACCENT, 0.14f) : 0);
                    if (bg != 0) {
                        Ui.surface(g, areaX, ry, listW, rowH, Ui.R2, bg);
                    }
                    if (isCurrent) {
                        g.fill(areaX, ry + 3, areaX + 2, ry + rowH - 3, Ui.ACCENT);
                    }
                    boolean unk = ClientProgress.isUnknownActive(node);
                    if (!unk && !node.icon.isEmpty()) {
                        g.renderItem(node.icon, areaX + 5, ry + 3);
                    } else {
                        Tiles.icon(g, "book", areaX + 8, ry + 6, 10, Ui.DIM);
                    }
                    String title = ClientProgress.displayTitle(node).getString();
                    int markW = (isReached || isCurrent) ? 14 : 0;
                    int tx = areaX + 25;
                    int availW = Math.max(24, listW - 28 - markW);
                    String drawnTitle = Ui.trimStyled(font, title, availW, isCurrent, 1f);
                    Ui.text(g, font, isCurrent ? "§l" + drawnTitle : drawnTitle, tx, ry + 7,
                            over || isCurrent ? Ui.BRIGHT : (unk ? Ui.MUTED : Ui.TEXT));
                    if (isReached) {
                        int ink = light ? 0xFF3E6F4E : 0xFF7FA989;
                        Ui.text(g, font, "✓", areaX + listW - 12, ry + 7, ink);
                    } else if (isCurrent) {
                        Ui.text(g, font, "▸", areaX + listW - 12, ry + 7, Ui.ACCENT);
                    }
                    g.fill(areaX + 4, ry + rowH, areaX + listW - 4, ry + rowH + 1, Tiles.withAlpha(Ui.HAIRLINE, 0.35f));
                    int visTop = Math.max(ry, areaY);
                    int visBot = Math.min(ry + rowH, areaY + areaH);
                    if (visBot > visTop) {
                        clicks.add(new Click(areaX, visTop, listW, visBot - visTop, () -> openDetail(node.key)));
                    }
                }
                g.flush();
            } finally {
                g.disableScissor();
            }
        }
        if (overviewMaxScroll > 0) {
            int barX = areaX + areaW - 3;
            int trackH = Math.max(12, areaH - 4);
            int thumbH = Math.max(16, Math.round(trackH * (trackH / (float) Math.max(1, contentH))));
            int thumbY = areaY + 2 + Math.round((trackH - thumbH) * (overviewScroll / overviewMaxScroll));
            g.fill(barX, areaY + 2, barX + 2, areaY + areaH - 2, Tiles.withAlpha(Ui.HAIRLINE, 0.55f));
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, Tiles.withAlpha(Ui.ACCENT, 0.8f));
        }
    }

    private void drawScrollTreeOverview(GuiGraphics g, int areaX, int areaY, int areaW, int areaH,
                                        List<ClientModel.Node> nodes, boolean light, boolean soft,
                                        @Nullable String currentKey, int mouseX, int mouseY) {
        if (nodes.isEmpty()) {
            return;
        }
        int barH = 22;
        int canvasH = Math.max(40, areaH - barH - 4);
        List<BookTreeLayout.NodeBox> boxes = new ArrayList<>(nodes.size());
        Map<String, ClientModel.Node> byKey = new LinkedHashMap<>();
        for (ClientModel.Node n : nodes) {
            boxes.add(new BookTreeLayout.NodeBox(n.key, n.x, n.y, n.size, n.shape));
            byKey.put(n.key, n);
        }
        BookTreeLayout.Camera cam = BookTreeLayout.fit(boxes, areaW, canvasH, 24);
        ClientModel.Node hoveredNode = null;
        int[] sc = GuideUiScale.toMcScissor(areaX, areaY, areaX + areaW, areaY + canvasH, uiScaleRatio);
        if (sc[2] > sc[0] && sc[3] > sc[1]) {
            g.flush();
            g.enableScissor(sc[0], sc[1], sc[2], sc[3]);
            try {
                int edgeColor = Tiles.withAlpha(light ? 0xFF6B5338 : Ui.HAIRLINE, 0.72f);
                for (ClientModel.Node n : nodes) {
                    int x2 = areaX + (int) Math.round(BookTreeLayout.screenX(cam, areaW, n.x * BookTreeLayout.UNIT));
                    int y2 = areaY + (int) Math.round(BookTreeLayout.screenY(cam, canvasH, n.y * BookTreeLayout.UNIT));
                    for (String req : n.requireKeys) {
                        ClientModel.Node dep = byKey.get(req);
                        if (dep == null) {
                            continue;
                        }
                        int x1 = areaX + (int) Math.round(BookTreeLayout.screenX(cam, areaW, dep.x * BookTreeLayout.UNIT));
                        int y1 = areaY + (int) Math.round(BookTreeLayout.screenY(cam, canvasH, dep.y * BookTreeLayout.UNIT));
                        int midX = (x1 + x2) / 2;
                        g.fill(Math.min(x1, midX), y1, Math.max(x1, midX) + 1, y1 + 1, edgeColor);
                        g.fill(midX, Math.min(y1, y2), midX + 1, Math.max(y1, y2) + 1, edgeColor);
                        g.fill(Math.min(midX, x2), y2, Math.max(midX, x2) + 1, y2 + 1, edgeColor);
                    }
                }
                for (ClientModel.Node n : nodes) {
                    int nx = areaX + (int) Math.round(BookTreeLayout.screenX(cam, areaW, n.x * BookTreeLayout.UNIT));
                    int ny = areaY + (int) Math.round(BookTreeLayout.screenY(cam, canvasH, n.y * BookTreeLayout.UNIT));
                    int sz = Math.max(16, (int) Math.round(Math.max(0.5, n.size) * BookTreeLayout.NODE * cam.zoom()));
                    int half = sz / 2;
                    boolean over = mouseX >= nx - half && mouseX < nx + half && mouseY >= ny - half && mouseY < ny + half
                            && mouseY >= areaY && mouseY < areaY + canvasH;
                    if (over) {
                        hoveredNode = n;
                    }
                    boolean isCurrent = soft && n.key.equals(currentKey);
                    boolean isReached = soft && ClientProgress.isGuideReached(n.key);
                    int fill = over ? (light ? 0xFFEFE2C6 : 0xFF3A342C)
                            : (light ? 0xFFF7EEDB : 0xFF28241F);
                    int rim = isCurrent ? Ui.ACCENT : (isReached ? (light ? 0xFF4D7B59 : 0xFF7FA989) : Ui.HAIRLINE);
                    Ui.surface(g, nx - half, ny - half, sz, sz, Ui.R2, fill);
                    Ui.outline(g, nx - half, ny - half, sz, sz, Ui.R2, rim);
                    boolean unk = ClientProgress.isUnknownActive(n);
                    if (!unk && !n.icon.isEmpty()) {
                        g.renderItem(n.icon, nx - 8, ny - 8);
                    } else {
                        Tiles.icon(g, "book", nx - 5, ny - 5, 10, Ui.DIM);
                    }
                    clicks.add(new Click(nx - half, ny - half, sz, sz, () -> openDetail(n.key)));
                }
                g.flush();
            } finally {
                g.disableScissor();
            }
        }
        // Bottom mini summary bar (hovered node or current soft-guide step)
        ClientModel.Node summaryNode = hoveredNode != null ? hoveredNode
                : (currentKey != null ? byKey.get(currentKey) : nodes.get(0));
        if (summaryNode != null) {
            int by = areaY + canvasH + 3;
            Ui.surface(g, areaX, by, areaW, barH, Ui.R2, light ? 0x208C6A36 : 0x28000000);
            Ui.outline(g, areaX, by, areaW, barH, Ui.R2, Tiles.withAlpha(Ui.HAIRLINE, 0.7f));
            boolean unk = ClientProgress.isUnknownActive(summaryNode);
            String title = ClientProgress.displayTitle(summaryNode).getString();
            String sub = OverviewGalleryLayout.oneLineSummary(
                    summaryNode.subtitle == null ? null : summaryNode.subtitle.getString(),
                    GuideSearch.plain(summaryNode.descriptionText, PageTargets::resolveLiveItemName), unk);
            String text = sub.isEmpty() ? title : title + " — " + sub;
            Ui.text(g, font, Ui.trimStyled(font, text, Math.max(24, areaW - 14), false, 1f),
                    areaX + 7, by + 7, Ui.TEXT);
            ClientModel.Node clickTarget = summaryNode;
            clicks.add(new Click(areaX, by, areaW, barH, () -> openDetail(clickTarget.key)));
        }
    }

    private WideDetailLayout.Analysis detailAnalysisFor(ClientModel.Node node) {
        long rev = ClientProgress.revision();
        String loc = minecraft != null && minecraft.getLanguageManager() != null
                ? String.valueOf(minecraft.getLanguageManager().getSelected()) : "";
        if (detailAnalysis != null && node.key.equals(analyzedNodeKey)
                && analyzedRevision == rev && loc.equals(analyzedLocale)) {
            return detailAnalysis;
        }
        String plain = GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName);
        List<PageDoc.Block> blocks = PageTargets.blocks(node.key);
        detailAnalysis = WideDetailLayout.analyze(blocks, plain, c -> PageTargets.conditionHolds(node.key, c));
        analyzedNodeKey = node.key;
        analyzedRevision = rev;
        analyzedLocale = loc;
        if (detailHeroIndex >= detailAnalysis.heroes().size()) {
            detailHeroIndex = 0;
        }
        return detailAnalysis;
    }

    private EntityPreviewContext detailPreviewContext(ClientModel.Node node, String style) {
        boolean unlocked = ClientProgress.isGuideReached(node.key) || !ClientProgress.isUnknownActive(node);
        return new EntityPreviewContext(bookId, selectedChapterId, node.key, style, unlocked);
    }

    private void drawDetailContent(GuiGraphics g, ScrollUnrollMath.ScrollFrame frame,
                                   int mouseX, int mouseY, float partialTick, boolean unrollFinished) {
        if (activeNodeKey == null) {
            return;
        }
        ensureDetailView(activeNodeKey);
        int bodyX = frame.innerX();
        int bodyY = frame.innerY() + TOP_BAR_H + 3;
        int bodyW = frame.innerW();
        int bodyH = Math.max(40, frame.innerH() - TOP_BAR_H - 3);

        ClientModel m = ClientProgress.model();
        ClientModel.Node node = m == null ? null : m.nodesByKey.get(activeNodeKey);
        if (node == null) {
            lastDetailPlan = null;
            detailSceneWidget = null;
            detailView.showHeader(true).excludeKinds(Set.of());
            detailView.setUiScaleRatio(uiScaleRatio);
            detailView.render(g, bodyX, bodyY, bodyW, bodyH, mouseX, mouseY, partialTick);
            return;
        }

        WideDetailLayout.Analysis analysis = detailAnalysisFor(node);
        String requestedLayout = meta == null ? "auto" : meta.shell().detailLayout();
        WideDetailLayout.DetailMode mode = WideDetailLayout.resolveMode(requestedLayout, bodyW, analysis);
        WideDetailLayout.Plan plan = WideDetailLayout.layout(bodyX, bodyY, bodyW, bodyH, mode,
                analysis.heroes().size() > 1);
        lastDetailPlan = plan;

        if (mode == WideDetailLayout.DetailMode.STANDARD || plan.stageRect() == null) {
            detailSceneWidget = null;
            detailView.showHeader(true).excludeKinds(Set.of());
            detailView.setUiScaleRatio(uiScaleRatio);
            detailView.render(g, bodyX, bodyY, bodyW, bodyH, mouseX, mouseY, partialTick);
        } else {
            boolean light = BookTreeLayout.isLightPaperTheme(Ui.PANEL, Ui.TEXT);
            if (mode == WideDetailLayout.DetailMode.FRAMED_SINGLE && plan.headerRect() != null) {
                drawFramedDetailHeader(g, node, plan.headerRect());
            }
            drawDetailHeroStage(g, node, analysis.heroes(), plan.stageRect(), light, mouseX, mouseY, partialTick);
            detailView.showHeader(mode == WideDetailLayout.DetailMode.TWO_COLUMN)
                    .excludeKinds(HERO_EXCLUDE_KINDS);
            detailView.setUiScaleRatio(uiScaleRatio);
            GuidePageLayout.Rect doc = plan.docRect();
            detailView.render(g, doc.x(), doc.y(), doc.w(), doc.h(), mouseX, mouseY, partialTick);
        }

        ClientProgress.drawPageCornerStamp(g, node, meta, bodyX, bodyY, bodyW, bodyH, 4, unrollFinished);
    }

    private void drawFramedDetailHeader(GuiGraphics g, ClientModel.Node node, GuidePageLayout.Rect header) {
        String title = ClientProgress.displayTitle(node).getString();
        String sub = (!ClientProgress.isUnknownActive(node) && node.subtitle != null)
                ? node.subtitle.getString().strip() : "";
        int maxW = Math.max(40, header.w() - 12);
        String drawnTitle = Ui.trimStyled(font, title, maxW, true, 1f);
        int titleY = sub.isEmpty() ? header.y() + Math.max(1, (header.h() - 9) / 2) : header.y() + 1;
        Ui.textCenter(g, font, "§l" + drawnTitle, header.x() + header.w() / 2, titleY, Ui.PAGE_HEADING);
        if (!sub.isEmpty()) {
            String drawnSub = Ui.trimStyled(font, sub, maxW, false, 1f);
            Ui.textCenter(g, font, drawnSub, header.x() + header.w() / 2, titleY + 11, Ui.MUTED);
        }
    }

    private void drawDetailHeroStage(GuiGraphics g, ClientModel.Node node, List<WideDetailLayout.HeroItem> heroes,
                                     GuidePageLayout.Rect stage, boolean light, int mouseX, int mouseY,
                                     float partialTick) {
        if (heroes.isEmpty()) {
            detailSceneWidget = null;
            return;
        }
        int idx = Mth.clamp(detailHeroIndex, 0, heroes.size() - 1);
        detailHeroIndex = idx;
        WideDetailLayout.HeroItem hero = heroes.get(idx);

        // Theme-blended subtle specimen frame (light paper wash / dark translucent ground, zero heavy grey slab)
        int stageFill = light ? 0x168C6A36 : 0x22FFFFFF;
        int stageBorder = Tiles.withAlpha(Ui.HAIRLINE, 0.58f);
        Ui.surface(g, stage.x(), stage.y(), stage.w(), stage.h(), Ui.R3, stageFill);
        Ui.outline(g, stage.x(), stage.y(), stage.w(), stage.h(), Ui.R3, stageBorder);

        String caption = hero.caption();
        int captionReserve = caption.isEmpty() ? 0 : 12;
        int renderX = stage.x() + 2;
        int renderY = stage.y() + 2;
        int renderW = Math.max(16, stage.w() - 4);
        int renderH = Math.max(16, stage.h() - 4 - captionReserve);

        if (hero.scene() != null) {
            String target = String.valueOf(hero.scene().target());
            if (detailSceneWidget == null || !target.equals(detailSceneTarget)) {
                detailSceneTarget = target;
                detailSceneWidget = GuideSceneWidget.forTarget(hero.scene().target());
            }
            ClientModel.BookFeatures bf = meta == null ? null : meta.features();
            detailSceneWidget.setBookSceneSwitches(
                    bf == null ? null : bf.sceneControls(), bf == null ? null : bf.sceneMaterials(),
                    bf == null ? null : bf.sceneLayers(), bf == null ? null : bf.sceneReset(),
                    bf == null ? null : bf.sceneTooltip(), bf == null ? null : bf.sceneRotate(),
                    bf == null ? null : bf.sceneExpand());
            detailSceneWidget.setDeferTooltips(true);
            detailSceneWidget.setUiScaleRatio(uiScaleRatio);
            com.kuronami.guide.scene.GuideScene.setThemeStyle(Ui.ACCENT, light);
            detailSceneWidget.render(g, renderX, renderY, renderW, renderH, mouseX, mouseY, partialTick);
        } else {
            detailSceneWidget = null;
            int[] sc = GuideUiScale.toMcScissor(renderX, renderY, renderX + renderW, renderY + renderH, uiScaleRatio);
            if (hero.entity() != null) {
                PageDoc.EntityView e = hero.entity();
                Entity entity = GuideEntityPreview.entityFor(e.entityId(), e.nbt());
                if (entity != null) {
                    float rot = detailHeroUserDragged ? detailHeroSpinYaw
                            : (e.defaultRotation()
                            + (e.rotate() ? (System.currentTimeMillis() % 12000L) / 1000f * 30f : 0f));
                    GuideEntityPreview.render(g, entity, GuideEntityPreview.cacheKey(e.entityId(), e.nbt()),
                            renderX, renderY, renderW, renderH, e.scale(), rot, e.offset(), sc,
                            e.style(), e.tint(), detailPreviewContext(node, e.style()));
                    if (caption.isEmpty()) {
                        Component disp = entity.getDisplayName();
                        caption = GuideDecorStyle.defaultEntityCaption(e.style(),
                                disp == null ? null : disp.getString());
                    }
                }
            } else if (hero.model() != null) {
                PageDoc.ModelView mv = hero.model();
                PageTargets.ModelSpec mSpec = new PageTargets.ModelSpec(mv.target(), mv.mode(), mv.autoScale(),
                        mv.scale(), mv.rotate(), mv.yaw(), mv.pitch(), mv.style(), mv.tint(),
                        mv.head(), mv.chest(), mv.legs(), mv.feet(), mv.mainhand(), mv.offhand(),
                        mv.blockState(), mv.nbt());
                float rot = detailHeroUserDragged ? detailHeroSpinYaw
                        : ModelStageMath.spinYaw(mv.yaw(), mv.rotate(), false, false, 0f, 0L,
                        System.currentTimeMillis());
                GuideModelStage.render(g, mSpec, renderX, renderY, renderW, renderH, rot, mv.pitch(), sc,
                        detailPreviewContext(node, mv.style()));
            }
        }

        if (!caption.isEmpty() && captionReserve > 0) {
            String drawnCap = Ui.trimStyled(font, caption, Math.max(20, stage.w() - 10), false, 1f);
            Ui.textCenter(g, font, drawnCap, stage.x() + stage.w() / 2, stage.bottom() - 11, Ui.MUTED);
        }

        if (heroes.size() > 1) {
            int py = stage.bottom() + 3;
            int centerX = stage.x() + stage.w() / 2;
            String counter = (idx + 1) + "/" + heroes.size();
            int cw = Ui.textWidth(font, counter);
            int btnW = 14;
            int prevX = centerX - cw / 2 - btnW - 4;
            int nextX = centerX + cw / 2 + 4;
            boolean overPrev = mouseX >= prevX && mouseX < prevX + btnW && mouseY >= py && mouseY < py + 13;
            boolean overNext = mouseX >= nextX && mouseX < nextX + btnW && mouseY >= py && mouseY < py + 13;
            if (overPrev) {
                Ui.surface(g, prevX, py, btnW, 13, Ui.R2, Ui.OVERLAY_1);
            }
            if (overNext) {
                Ui.surface(g, nextX, py, btnW, 13, Ui.R2, Ui.OVERLAY_1);
            }
            Ui.textCenter(g, font, "‹", prevX + btnW / 2, py + 2, overPrev ? Ui.BRIGHT : Ui.MUTED);
            Ui.textCenter(g, font, counter, centerX, py + 2, Ui.MUTED);
            Ui.textCenter(g, font, "›", nextX + btnW / 2, py + 2, overNext ? Ui.BRIGHT : Ui.MUTED);
            int count = heroes.size();
            clicks.add(new Click(prevX, py, btnW, 13, () -> {
                detailHeroIndex = (detailHeroIndex - 1 + count) % count;
                detailHeroUserDragged = false;
                detailSceneTarget = null;
                detailSceneWidget = null;
                ProgressFeedback.click();
            }));
            clicks.add(new Click(nextX, py, btnW, 13, () -> {
                detailHeroIndex = (detailHeroIndex + 1) % count;
                detailHeroUserDragged = false;
                detailSceneTarget = null;
                detailSceneWidget = null;
                ProgressFeedback.click();
            }));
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
        if (button == 0) {
            for (Click click : clicks) {
                if (mx >= click.x() && mx < click.x() + click.w()
                        && my >= click.y() && my < click.y() + click.h()) {
                    click.action().run();
                    return true;
                }
            }
        }
        if (activeNodeKey != null && lastDetailPlan != null && lastDetailPlan.stageRect() != null) {
            GuidePageLayout.Rect stage = lastDetailPlan.stageRect();
            if (mx >= stage.x() && mx < stage.right() && my >= stage.y() && my < stage.bottom()) {
                if (detailSceneWidget != null && detailSceneWidget.mouseClicked(lmxD, lmyD, button)) {
                    draggingDetailScene = true;
                    return true;
                }
                if (button == 0 && detailAnalysis != null && !detailAnalysis.heroes().isEmpty()) {
                    WideDetailLayout.HeroItem hero = detailAnalysis.heroes().get(
                            Mth.clamp(detailHeroIndex, 0, detailAnalysis.heroes().size() - 1));
                    if (!detailHeroUserDragged) {
                        if (hero.entity() != null) {
                            detailHeroSpinYaw = hero.entity().defaultRotation()
                                    + (hero.entity().rotate() ? (System.currentTimeMillis() % 12000L) / 1000f * 30f : 0f);
                        } else if (hero.model() != null) {
                            detailHeroSpinYaw = ModelStageMath.spinYaw(hero.model().yaw(), hero.model().rotate(),
                                    false, false, 0f, 0L, System.currentTimeMillis());
                        }
                    }
                    detailHeroUserDragged = true;
                    draggingDetailHero = true;
                    detailHeroDragLastX = lmxD;
                    return true;
                }
            }
        }
        if (activeNodeKey != null && detailView != null && detailView.mouseClicked(lmxD, lmyD, button)) {
            return true;
        }
        if (button == 0 && lastFrame != null) {
            if (mx < lastFrame.outerX() || mx >= lastFrame.outerX() + lastFrame.outerW()
                    || my < lastFrame.outerY() || my >= lastFrame.outerY() + lastFrame.outerH()) {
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
        if (activeNodeKey != null) {
            double lmx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
            double lmy = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
            double ratio = uiScaleRatio > 0f ? uiScaleRatio : 1f;
            if (draggingDetailScene && detailSceneWidget != null) {
                detailSceneWidget.mouseDragged(lmx, lmy, button, dragX / ratio, dragY / ratio);
                return true;
            }
            if (draggingDetailHero) {
                double delta = lmx - detailHeroDragLastX;
                detailHeroDragLastX = lmx;
                detailHeroSpinYaw += (float) delta * 0.7f;
                return true;
            }
            if (detailView != null && detailView.mouseDragged(lmx, lmy, button, dragX / ratio, dragY / ratio)) {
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
        if (activeNodeKey != null) {
            double lmx = GuideUiScale.toLogicalMouse(mouseX, uiScaleRatio);
            double lmy = GuideUiScale.toLogicalMouse(mouseY, uiScaleRatio);
            if (draggingDetailScene && detailSceneWidget != null) {
                detailSceneWidget.mouseReleased(lmx, lmy, button);
                draggingDetailScene = false;
            }
            draggingDetailHero = false;
            if (detailView != null) {
                detailView.mouseReleased(lmx, lmy, button);
            }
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
        if (activeNodeKey != null && detailSceneWidget != null && lastDetailPlan != null
                && lastDetailPlan.stageRect() != null) {
            GuidePageLayout.Rect stage = lastDetailPlan.stageRect();
            if (lmx >= stage.x() && lmx < stage.right() && lmy >= stage.y() && lmy < stage.bottom()
                    && detailSceneWidget.mouseScrolled(lmx, lmy, deltaY)) {
                return true;
            }
        }
        if (activeNodeKey != null && detailView != null) {
            return detailView.mouseScrolled(lmx, lmy, deltaY);
        }
        if (overviewMaxScroll > 0 && deltaY != 0) {
            overviewScrollTarget = Mth.clamp(overviewScrollTarget - (float) deltaY * 26f, 0f, overviewMaxScroll);
            OverviewConfig.rememberScroll(bookId, selectedChapterId, overviewScrollTarget);
            return true;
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
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (activeNodeKey != null) {
                returnToOverview();
            } else {
                onClose();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (activeNodeKey != null) {
                returnToOverview();
            } else {
                onClose();
            }
            return true;
        }
        if (activeNodeKey != null && keyCode == GLFW.GLFW_KEY_LEFT) {
            stepDetailEntry(-1);
            return true;
        }
        if (activeNodeKey != null && keyCode == GLFW.GLFW_KEY_RIGHT) {
            stepDetailEntry(1);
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
    public void onClose() {
        OverviewConfig.rememberScroll(bookId, selectedChapterId, overviewScrollTarget);
        if (minecraft != null) {
            ProgressFeedback.click();
            minecraft.setScreen(parent);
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
