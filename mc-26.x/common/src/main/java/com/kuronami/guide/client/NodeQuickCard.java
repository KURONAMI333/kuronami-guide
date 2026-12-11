package com.kuronami.guide.client;

import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The tree's short detail card (Wave 2A): who this quest is, how far it has got, what gates it and what it opens,
 * and the way onto its page. It is deliberately not the page: no body text, no picture, no scene and no recipe
 * lives here, because those are what the page is for. What it shares with the page is the quest band
 * ({@link QuestBand#renderStrip}) and the quiet Codex/Tome surface: one translucent panel, a hairline frame, and
 * nothing filled in until the pointer is on it.
 * <p>
 * The card's place comes from {@link TreeLayout}; this class measures its header, body and footer at that width,
 * hands the heights over, then draws into the result. Clicks, hovers and jumps go through {@link Host}, which the
 * tree screen implements with its own click list.
 */
final class NodeQuickCard {

    /** What the tree screen gives the card. Extends the band's host, so band clicks land in the same list. */
    interface Host extends QuestBand.Host {
        /** A text tooltip from the band for a task that carries no item; the tree screen shows it as its tip. */
        @Override
        default void hoverTip(List<Component> tip) {
        }

        /** The card's cross: clears the selection. */
        void close();

        /** Opens the node's guide page (the screen itself suspends the pending toasts on the way). */
        void openPage(String key);

        /** Opens the node's FTB Quests {@code guide_page} through the guide mods. */
        void openGuide(String page);

        /** How tall the skill chapter's "unlock the way there" row is under the band; 0 when there is none. */
        int unlockPathHeight(ClientModel.Node n, ClientModel.Chapter ch);

        /** Draws that row; clicks are only registered between {@code clipTop} and {@code clipBottom}. */
        void drawUnlockPath(GuiGraphicsExtractor g, ClientModel.Node n, ClientModel.Chapter ch, int x, int y, int w,
                            int mouseX, int mouseY, int clipTop, int clipBottom);
    }

    private static final int TOP_PAD = 10;
    private static final int ICON = 18;
    private static final int ICON_GAP = 6;
    private static final int CLOSE = 18;
    private static final int ROW_ICON = 14;
    private static final int ROW_H = 18;
    private static final int ROW_H_TWO = 26;
    private static final int LABEL_H = 12;
    private static final int SECTION_GAP = 8;
    private static final int FOOTER_ROW = 18;
    private static final int FOOTER_GAP = 2;
    /** Room kept free on the body's right while it scrolls, so text does not run under the thumb. */
    private static final int SCROLL_GUTTER = 8;

    private final Host host;
    /** The shared quest band, drawn exactly as the guide page draws it. */
    private final QuestBand band = new QuestBand();
    private final QuestBand.Host bandHost = new QuestBand.Host() {
        @Override
        public void click(int x, int y, int w, int h, Runnable run) {
            bodyClick(x, y, w, h, run);
        }

        @Override
        public void hover(ItemStack stack) {
            host.hover(stack);
        }

        @Override
        public void hoverTip(List<Component> tip) {
            host.hoverTip(tip);
        }

        @Override
        public void goTo(String key) {
            host.goTo(key);
        }

        @Override
        public void claimed(String key) {
            host.claimed(key);
        }
    };

    private TreeLayout.Card card;
    /** Set per frame by {@link #render}: false while the card slides out, so its clicks register nothing. */
    private boolean interactive;
    private final SmoothScroll scroll = new SmoothScroll();
    private int contentMax;
    /** The node the current scroll belongs to; a new node starts at its top. */
    private String scrollFor;

    NodeQuickCard(Host host) {
        this.host = host;
    }

    /** Measured once per node key: the card asks every frame, and parsing the description every frame is waste. */
    private static final java.util.Map<String, Boolean> PAGE_CONTENT = new java.util.HashMap<>();

    /** Whether the node carries a page the card may offer: its description parses to at least one block. */
    static boolean hasPageContent(ClientModel.Node n) {
        if (n == null) {
            return false;
        }
        if (n.flavor != null && !n.flavor.getString().isBlank()) {
            return true;
        }
        return PAGE_CONTENT.computeIfAbsent(n.key, k -> !PageDoc.parse(n.description).isEmpty());
    }

    /** Forgets every measured page (2026-12-09 review C5): the book they were measured from is gone, so the next
     *  book's pages are measured afresh instead of inheriting this one's answers by node key. */
    static void clearPageContent() {
        PAGE_CONTENT.clear();
    }

    /** The card as last drawn, or null before the first frame. */
    TreeLayout.Card card() {
        return card;
    }

    /** Forgets the last drawn bounds; frames that draw no card call this so a stale rectangle cannot catch clicks or hovers. */
    void clear() {
        card = null;
    }

    /** Whether the point is on the card as last drawn (the slide's current position matters to the caller). */
    boolean contains(double mx, double my) {
        return card != null && card.bounds().contains((int) mx, (int) my);
    }

    /** Wheel over the card: scrolls its body between the header and the footer. */
    void scrollBy(float dy) {
        scroll.wheel(dy, contentMax);
    }

    /** PageUp/PageDown over the selected node: one cardful at a time. */
    void pageScroll(int dir) {
        int step = card == null ? 40 : Math.max(40, card.contentBottom() - card.contentTop() - 32);
        scroll.moveTo(scroll.target() + dir * step, contentMax);
    }

    // ------------------------------------------------------------------ layout

    /** One requirement or successor row: the node (null for a hidden requirement), and its other chapter's name. */
    private record RelRow(String key, ClientModel.Node node, String chapterTitle) {
    }

    private record Plan(List<String> titleLines, String subtitle, List<String> debugLines, int lh,
                        int subtitleY, int debugY, int headerTextH, int headerH,
                        int bandH, int unlockH, List<RelRow> reqs, List<RelRow> leads,
                        int bandY, int unlockY, int reqLabelY, int leadLabelY, int bodyH,
                        boolean hasPage, boolean hasGuide, int footerH) {
    }

    private Plan plan(ClientModel m, ClientModel.Node n, ClientModel.Chapter ch, Font font, int contentW,
                      boolean showIds, boolean details, State state) {
        int lh = lineHeight();
        int titleW = Math.max(30, contentW - ICON - ICON_GAP - CLOSE - ICON_GAP);
        List<String> wrapped = GuidePageLayout.wrapLines(n.title.getString(), titleW, titleW,
                s -> Ui.textWidth(font, s));
        List<String> titleLines = wrapped.subList(0, Math.min(2, wrapped.size()));
        if (titleLines.isEmpty()) {
            titleLines = List.of("");
        }
        int titleH = titleLines.size() * lh + (titleLines.size() - 1) * 2;

        String subtitle = null;
        int subtitleY = -1;
        int stackH = titleH;
        if (n.subtitle != null && !n.subtitle.getString().isBlank()) {
            List<String> sub = GuidePageLayout.wrapLines(n.subtitle.getString(), titleW, titleW,
                    s -> Ui.textWidth(font, s));
            if (!sub.isEmpty()) {
                subtitle = sub.get(0);
                subtitleY = stackH + 3;
                stackH += 3 + lh;
            }
        }

        List<String> debugLines = showIds ? debugLines(n, font, contentW) : List.of();
        int debugY = -1;
        if (!debugLines.isEmpty()) {
            debugY = stackH + 3;
            stackH += 3 + debugLines.size() * (lh + 1) - 1;
        }
        int headerTextH = Math.max(ICON, stackH);
        // top pad, the text block, a gap, the divider, and the gap under it before the body starts
        int headerH = TOP_PAD + headerTextH + 8 + 1 + 8;

        List<RelRow> missing = state == State.LOCKED ? missingRows(m, n, ch) : List.of();
        // a single missing prerequisite is named by the band's locked strip, so the card lists none; with two or
        // more (or one the band cannot show, details hidden or no band at all) the band is skipped and the card
        // lists every missing prerequisite once, so nothing is shown twice and nothing is dropped
        boolean bandNamesTheOne = state == State.LOCKED && details && QuestBand.has(n, ch) && missing.size() == 1;
        int bandH = details && QuestBand.has(n, ch) && (bandNamesTheOne || missing.isEmpty())
                ? QuestBand.measureStrip(m, n, contentW) : 0;
        int unlockH = host.unlockPathHeight(n, ch);
        List<RelRow> reqs = bandNamesTheOne ? List.of() : missing;
        List<RelRow> leads = details ? leadRows(m, n, ch) : List.of();

        int y = 0;
        boolean first = true;
        int bandY = -1;
        int unlockY = -1;
        int reqLabelY = -1;
        int leadLabelY = -1;
        if (bandH > 0) {
            if (!first) {
                y += SECTION_GAP;
            }
            bandY = y;
            y += bandH;
            first = false;
        }
        if (unlockH > 0) {
            if (!first) {
                y += SECTION_GAP;
            }
            unlockY = y;
            y += unlockH;
            first = false;
        }
        if (!reqs.isEmpty()) {
            if (!first) {
                y += SECTION_GAP;
            }
            reqLabelY = y;
            y += LABEL_H + rowsHeight(reqs);
            first = false;
        }
        if (!leads.isEmpty()) {
            if (!first) {
                y += SECTION_GAP;
            }
            leadLabelY = y;
            y += LABEL_H + rowsHeight(leads);
            first = false;
        }
        int bodyH = first ? 0 : y + 10;

        // a quest whose details are closed shows no page row: the refusal is all a click on it gets
        boolean hasPage = details && hasPageContent(n);
        boolean hasGuide = details && n.guidePage != null && !n.guidePage.isBlank();
        int footerRows = (hasPage ? 1 : 0) + (hasGuide ? 1 : 0);
        int footerH = footerRows == 0 ? 0 : 4 + 1 + 4 + footerRows * FOOTER_ROW + (footerRows - 1) * FOOTER_GAP + 6;

        return new Plan(titleLines, subtitle, debugLines, lh, subtitleY, debugY, headerTextH, headerH,
                bandH, unlockH, reqs, leads, bandY, unlockY, reqLabelY, leadLabelY, bodyH,
                hasPage, hasGuide, footerH);
    }

    /** Every unmet requirement; the caller decides whether the band already names the single one. */
    private List<RelRow> missingRows(ClientModel m, ClientModel.Node n, ClientModel.Chapter ch) {
        List<RelRow> rows = new ArrayList<>();
        for (String key : n.requireKeys) {
            ClientModel.Node req = m.nodesByKey.get(key);
            if (req == null || ClientProgress.state(key) == State.DONE || ClientProgress.state(key) == State.CLAIM) {
                continue;
            }
            rows.add(row(m, ch, key, req));
        }
        return rows;
    }

    /** The quests this one opens in the same book; hidden ones are left out entirely, as on the page. */
    private List<RelRow> leadRows(ClientModel m, ClientModel.Node n, ClientModel.Chapter ch) {
        if (ch == null) {
            return List.of();
        }
        List<RelRow> rows = new ArrayList<>();
        for (ClientModel.Node dep : m.dependants.getOrDefault(n.key, List.of())) {
            ClientModel.Chapter dc = m.chapterOf.get(dep.key);
            if (dc != null && dc.namespace.equals(ch.namespace)
                    && !ClientProgress.chapterHidden(dc.id) && ClientProgress.visible(dep.key)) {
                rows.add(row(m, ch, dep.key, dep));
            }
        }
        return rows;
    }

    /** One related row; a requirement the player may not see stays anonymous (never named, never clickable). */
    private RelRow row(ClientModel m, ClientModel.Chapter ch, String key, ClientModel.Node node) {
        ClientModel.Chapter other = m.chapterOf.get(key);
        boolean named = ClientProgress.visible(key) && !(other != null && ClientProgress.chapterHidden(other.id));
        if (!named) {
            return new RelRow(key, null, null);
        }
        String chapterTitle = other != null && other != ch ? other.title.getString() : null;
        return new RelRow(key, node, chapterTitle);
    }

    private static int rowsHeight(List<RelRow> rows) {
        int h = 0;
        for (RelRow row : rows) {
            h += row.chapterTitle() != null ? ROW_H_TWO : ROW_H;
        }
        return h;
    }

    /** F1/F3 only: the node's id and when it was finished, for bug reports and pack work. */
    private List<String> debugLines(ClientModel.Node n, Font font, int w) {
        List<String> lines = new ArrayList<>();
        lines.add(QuestBand.trim(font, "ID: " + n.key, w));
        PlayerProgress p = ClientProgress.progress();
        Long at = p == null ? null : p.completedAt.get(n.key);
        if (at != null) {
            lines.add(QuestBand.trim(font, Component.translatable("screen.kuronami_guide.debug_completed",
                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                            .withZone(java.time.ZoneId.systemDefault())
                            .format(java.time.Instant.ofEpochMilli(at))).getString(), w));
        }
        return lines;
    }

    private int lineHeight() {
        return Math.max(1, Math.round(9f * ClientConfig.textScale()));
    }

    // ------------------------------------------------------------------ drawing

    void render(GuiGraphicsExtractor g, ClientModel m, ClientModel.Node n, ClientModel.Chapter ch,
                int screenW, int screenH, float slideT, int mouseX, int mouseY, boolean showIds,
                boolean interactive) {
        this.interactive = interactive;
        Font font = Minecraft.getInstance().font;
        State state = ClientProgress.state(n.key);
        boolean details = !ProgressScreen.refusesDetails(n);
        int railClosedW = TreeLayout.railClosedWidth();
        int contentW = Math.max(80, TreeLayout.cardWidth(screenW, railClosedW) - 24);
        Plan plan = plan(m, n, ch, font, contentW, showIds, details, state);

        if (!n.key.equals(scrollFor)) {
            scrollFor = n.key;
            scroll.jumpTo(0);
        }
        TreeLayout.Card current = TreeLayout.quickCard(screenW, screenH, railClosedW,
                plan.headerH(), plan.bodyH(), plan.footerH(), slideT);
        if (current.scrollable() && plan.bandH() > 0) {
            // Only the quest band height depends on body width: re-measure it at the guttered width without re-wrapping
            // the header or re-building requirement rows.
            int narrowedBandH = QuestBand.measureStrip(m, n, Math.max(80, contentW - SCROLL_GUTTER));
            int delta = narrowedBandH - plan.bandH();
            if (delta != 0) {
                plan = new Plan(plan.titleLines(), plan.subtitle(), plan.debugLines(), plan.lh(),
                        plan.subtitleY(), plan.debugY(), plan.headerTextH(), plan.headerH(),
                        narrowedBandH, plan.unlockH(), plan.reqs(), plan.leads(),
                        plan.bandY(),
                        plan.unlockY() >= 0 ? plan.unlockY() + delta : -1,
                        plan.reqLabelY() >= 0 ? plan.reqLabelY() + delta : -1,
                        plan.leadLabelY() >= 0 ? plan.leadLabelY() + delta : -1,
                        plan.bodyH() + delta, plan.hasPage(), plan.hasGuide(), plan.footerH());
                current = TreeLayout.quickCard(screenW, screenH, railClosedW,
                        plan.headerH(), plan.bodyH(), plan.footerH(), slideT);
            }
        }
        card = current;
        contentMax = Math.max(0, plan.bodyH() - (current.contentBottom() - current.contentTop()));
        scroll.setMax(contentMax);
        int off = -scroll.tick(System.nanoTime());

        TreeLayout.Rect b = current.bounds();
        Ui.surface(g, b.x(), b.y(), b.w(), b.h(), Ui.R4, Ui.PANEL_TRANSLUCENT);
        Ui.outline(g, b.x(), b.y(), b.w(), b.h(), Ui.R4, Ui.HAIRLINE);

        drawHeader(g, font, n, plan, current, mouseX, mouseY);

        int x = current.contentX();
        int w = current.contentW() - (current.scrollable() ? SCROLL_GUTTER : 0);
        g.enableScissor(x, current.contentTop(), x + w, current.contentBottom());
        int top = current.contentTop() + off;
        if (plan.bandY() >= 0) {
            band.renderStrip(g, bandHost, m, n, x, top + plan.bandY(), w, mouseX, mouseY,
                    current.contentTop(), current.contentBottom());
        }
        if (plan.unlockY() >= 0) {
            host.drawUnlockPath(g, n, ch, x, top + plan.unlockY(), w, mouseX, mouseY,
                    current.contentTop(), current.contentBottom());
        }
        if (plan.reqLabelY() >= 0) {
            int ly = top + plan.reqLabelY();
            Tiles.icon(g, "lock", x, ly + 1, 10, Ui.MUTED);
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.needs"), x + 16, ly, Ui.MUTED);
            drawRows(g, font, plan.reqs(), x, ly + LABEL_H, w, mouseX, mouseY, true);
        }
        if (plan.leadLabelY() >= 0) {
            int ly = top + plan.leadLabelY();
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.leads_to"), x, ly, Ui.MUTED);
            drawRows(g, font, plan.leads(), x, ly + LABEL_H, w, mouseX, mouseY, true);
        }
        g.disableScissor();

        drawScrollbar(g, current, plan.bodyH(), mouseX, mouseY);
        drawFooter(g, font, n, plan, current, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphicsExtractor g, Font font, ClientModel.Node n, Plan plan, TreeLayout.Card current,
                            int mouseX, int mouseY) {
        int x = current.contentX();
        int top = current.bounds().y() + TOP_PAD;
        int textTop = top + (plan.headerTextH() - headerBlockH(plan)) / 2;
        int iconY = top + (plan.headerTextH() - ICON) / 2;
        drawNodeIcon(g, n, x, iconY, ICON, mouseX, mouseY);

        int textX = x + ICON + ICON_GAP;
        int cy = textTop;
        for (String line : plan.titleLines()) {
            Ui.text(g, font, line, textX, cy, Ui.BRIGHT);
            cy += plan.lh() + 2;
        }
        if (plan.subtitle() != null) {
            Ui.text(g, font, plan.subtitle(), textX, textTop + plan.subtitleY(), Ui.MUTED);
        }
        if (plan.debugY() >= 0) {
            int dy = textTop + plan.debugY();
            for (String line : plan.debugLines()) {
                Ui.text(g, font, line, textX, dy, Ui.DIM);
                dy += plan.lh() + 1;
            }
        }

        int closeX = current.bounds().right() - current.padX() - CLOSE;
        boolean overClose = mouseX >= closeX && mouseX < closeX + CLOSE
                && mouseY >= top && mouseY < top + CLOSE;
        if (overClose) {
            Ui.surface(g, closeX, top, CLOSE, CLOSE, Ui.R2, Ui.OVERLAY_1);
        }
        Tiles.icon(g, "cross", closeX + (CLOSE - 8) / 2f, top + (CLOSE - 8) / 2f, 8,
                overClose ? Ui.BRIGHT : Ui.MUTED);
        if (interactive) {
            host.click(closeX, top, CLOSE, CLOSE, () -> {
                ProgressFeedback.click();
                host.close();
            });
        }

        Ui.divider(g, x, current.contentTop() - 9, current.contentW());
    }

    /** The header text block's own height (the icon may be taller than a one-line title). */
    private int headerBlockH(Plan plan) {
        int h = plan.titleLines().size() * plan.lh() + (plan.titleLines().size() - 1) * 2;
        if (plan.subtitle() != null) {
            h += 3 + plan.lh();
        }
        if (plan.debugY() >= 0) {
            h += 3 + plan.debugLines().size() * (plan.lh() + 1) - 1;
        }
        return h;
    }

    /** A node's face at {@code size}: its drawn or item icon bare, or its map tile when it has neither. */
    private void drawNodeIcon(GuiGraphicsExtractor g, ClientModel.Node n, int x, int y, int size, int mouseX, int mouseY) {
        if (n.iconTexture != null) {
            float k = size / 16f;
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(k, k);
            Tiles.textureIcon(g, n.iconTexture, 0, 0, 16);
            g.pose().popMatrix();
            return;
        }
        if (!n.icon.isEmpty()) {
            float k = size / 16f;
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            g.pose().scale(k, k);
            g.item(n.icon, 0, 0);
            g.pose().popMatrix();
            if (mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size) {
                host.hover(n.icon);
            }
            return;
        }
        Tiles.tile(g, n.shape, x, y, size, ClientProgress.look(n.key), ClientProgress.fraction(n.key),
                ClientProgress.glyphFor(n), n.iconScale, false, n.key);
    }

    private void drawRows(GuiGraphicsExtractor g, Font font, List<RelRow> rows, int x, int y, int w,
                          int mouseX, int mouseY, boolean chevron) {
        int lh = lineHeight();
        for (RelRow row : rows) {
            boolean two = row.chapterTitle() != null;
            int rowH = two ? ROW_H_TWO : ROW_H;
            boolean live = row.node() != null;
            boolean over = live && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + rowH
                    && y + rowH > card.contentTop() && y < card.contentBottom();
            if (over) {
                Ui.surface(g, x, y, w, rowH, Ui.R2, Ui.OVERLAY_1);
            }
            if (row.node() == null) {
                Tiles.tile(g, "square", x, y + 2, ROW_ICON, State.LOCKED, 0, ItemStack.EMPTY, false);
            } else {
                // an icon scrolled under the header is clipped away by the scissor; it must not raise its
                // tooltip over the header either, so only a pointer inside the body run may hover it
                boolean inBody = card != null && mouseY >= card.contentTop() && mouseY < card.contentBottom();
                drawNodeIcon(g, row.node(), x, y + 2, ROW_ICON, mouseX, inBody ? mouseY : Integer.MIN_VALUE);
            }
            int textX = x + ROW_ICON + 4;
            int room = Math.max(12, w - ROW_ICON - 4 - (chevron ? 14 : 0));
            String title = row.node() == null ? "???" : row.node().title.getString();
            if (two) {
                Ui.text(g, font, QuestBand.trim(font, title, room), textX, y + 2, over ? Ui.BRIGHT : Ui.TEXT);
                Ui.text(g, font, QuestBand.trim(font, row.chapterTitle(), room), textX, y + 2 + lh + 1, Ui.DIM);
            } else {
                Ui.text(g, font, QuestBand.trim(font, title, room), textX, y + (ROW_H - lh) / 2,
                        live ? (over ? Ui.BRIGHT : Ui.TEXT) : Ui.DIM);
            }
            if (chevron) {
                Tiles.icon(g, "chevron_right", x + w - 8, y + (rowH - 8) / 2f, 8, over ? Ui.BRIGHT : Ui.DIM);
            }
            if (live) {
                String key = row.key();
                // ProgressScreen.goTo plays the click sound (or locked sound if hidden), so do not double-play here.
                bodyClick(x, y, w, rowH, () -> host.goTo(key));
            }
            y += rowH;
        }
    }

    private void drawFooter(GuiGraphicsExtractor g, Font font, ClientModel.Node n, Plan plan, TreeLayout.Card current,
                            int mouseX, int mouseY) {
        if (!plan.hasPage() && !plan.hasGuide()) {
            return;
        }
        int x = current.contentX();
        int w = current.contentW();
        int y = current.footerTop();
        Ui.divider(g, x, y + 4, w);
        int rowY = y + 9;
        if (plan.hasPage()) {
            // GuidePageScreen.open plays the click itself once the page is known to open
            footerRow(g, font, Component.translatable("screen.kuronami_guide.open_page"), true,
                    x, rowY, w, mouseX, mouseY, () -> host.openPage(n.key));
            rowY += FOOTER_ROW + FOOTER_GAP;
        }
        if (plan.hasGuide()) {
            footerRow(g, font, Component.translatable("screen.kuronami_guide.open_guide"), false,
                    x, rowY, w, mouseX, mouseY, () -> {
                        ProgressFeedback.click();
                        host.openGuide(n.guidePage);
                    });
        }
    }

    private void footerRow(GuiGraphicsExtractor g, Font font, Component label, boolean bookIcon, int x, int y, int w,
                           int mouseX, int mouseY, Runnable run) {
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + FOOTER_ROW;
        if (over) {
            Ui.surface(g, x, y, w, FOOTER_ROW, Ui.R2, Ui.OVERLAY_1);
        }
        int textX = x + 3;
        if (bookIcon) {
            Tiles.icon(g, "book", x + 3, y + (FOOTER_ROW - 12) / 2f, 12, over ? Ui.BRIGHT : Ui.MUTED);
            textX = x + 19;
        }
        String text = QuestBand.trim(font, label.getString(), Math.max(12, x + w - textX - 16));
        Ui.text(g, font, text, textX, y + (FOOTER_ROW - 8) / 2, over ? Ui.BRIGHT : Ui.TEXT);
        Tiles.icon(g, "chevron_right", x + w - 11, y + (FOOTER_ROW - 8) / 2f, 8, over ? Ui.BRIGHT : Ui.DIM);
        if (interactive) {
            host.click(x, y, w, FOOTER_ROW, run::run);
        }
    }

    /** The body's thumb on the card's inner right edge, only while the body runs past the card. */
    private void drawScrollbar(GuiGraphicsExtractor g, TreeLayout.Card current, int bodyH, int mouseX, int mouseY) {
        if (!current.scrollable()) {
            return;
        }
        int trackH = current.contentBottom() - current.contentTop();
        int thumbH = Math.min(trackH, Math.max(12, (int) Math.round((double) trackH * trackH / Math.max(1, bodyH))));
        int thumbY = current.contentTop()
                + (trackH - thumbH <= 0 || contentMax <= 0 ? 0
                : (int) Math.round(scroll.position() * (trackH - thumbH) / (double) contentMax));
        int thumbX = current.contentX() + current.contentW() - 3;
        boolean over = mouseX >= thumbX && mouseX < thumbX + 3
                && mouseY >= thumbY && mouseY < thumbY + thumbH;
        Ui.surface(g, thumbX, thumbY, 3, thumbH, 1, over ? Ui.SCROLLBAR_HOVER : Ui.SCROLLBAR);
    }

    /** Only the visible part of a body row inside the scissor may be clicked, and only while the card is the selected node's. */
    private void bodyClick(int x, int y, int w, int h, Runnable run) {
        if (card == null || !interactive) {
            return;
        }
        int top = Math.max(y, card.contentTop());
        int bottom = Math.min(y + h, card.contentBottom());
        if (bottom > top) {
            host.click(x, top, w, bottom - top, run);
        }
    }
}
