package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * In-game display, variant B (decided 2026-10-15): nothing on screen while nothing happens. When a task moves, one
 * line appears above the hotbar for a moment. The tracker (pinned quests, or the closest ones when none are pinned)
 * is shown only after pressing its key.
 */
public final class ProgressHud {

    private static final long FADE_IN = 150;
    private static final long HOLD = 2200;
    private static final long FADE_OUT = 300;

    private static ClientModel.Node noticeNode;
    private static ItemStack noticeIcon = ItemStack.EMPTY;
    private static Component noticeTask;
    private static Component noticeQuest;
    private static long noticeHave;
    private static long noticeNeed;
    private static long noticeAt;
    private static boolean noticeHeld;
    /** Closest unfinished quests, recomputed only when new progress arrives (scanning every node per frame is too slow). */
    private static final List<ClientModel.Node> CLOSEST = new ArrayList<>();
    private static String closestFor;
    /** The current chapter's next open quest, recomputed with the same cache as {@link #CLOSEST}. */
    private static ClientModel.Node AUTO;
    private static String autoFor;
    /** Keys drawn as pinned rows in the last frame, so their materials are shown too. */
    private static final List<String> shownKeys = new ArrayList<>();

    private ProgressHud() {
    }

    static void notice(ClientModel.Node node, ClientModel.Task task, long have, boolean held) {
        long now = Util.getMillis();
        // a new notice while one is showing replaces it without fading in again
        if (noticeTask == null || now - noticeAt > FADE_IN + HOLD) {
            noticeAt = now;
        } else {
            noticeAt = now - FADE_IN;
        }
        noticeNode = node;
        noticeIcon = task.icon().isEmpty() ? node.icon : task.icon();
        noticeTask = task.name();
        noticeQuest = node.title;
        noticeHave = Math.min(have, task.count);
        noticeNeed = task.count;
        noticeHeld = held;
    }

    /** Dev tour only: one notice for a known quest, so the photo does not wait for a task to move. */
    static void tourNotice(String key) {
        ClientModel m = ClientProgress.model();
        ClientModel.Node n = m == null || key == null ? null : m.nodesByKey.get(key);
        if (n == null) {
            Constants.LOG.warn("Dev tour: no quest {} for the notice photo", key);
            return;
        }
        for (ClientModel.Task t : n.tasks) {
            if (t.count > 0) {
                notice(n, t, Math.max(1, t.count / 2), t.type.equals("item") && !t.consume);
                Constants.LOG.info("Dev tour: notice {} / {} {}/{}", n.key, t.name().getString(),
                        Math.max(1, t.count / 2), t.count);
                return;
            }
        }
        Constants.LOG.warn("Dev tour: quest {} has no counted task for the notice photo", key);
    }

    /** J cycles all / pinned only / hidden, as FTB Quests' tracker key does (2026-10-22). */
    static void toggleTracker() {
        ClientConfig.cycleTrackerMode();
        ProgressFeedback.click();
    }

    /**
     * Dev tour only: a known tracker state, so the photo does not depend on the mode a previous run left in the
     * client settings. {@code pinKey} is pinned when it is not already, and the row count actually drawn is logged.
     */
    static void tourTracker(String pinKey) {
        if (pinKey != null && !Pins.has(pinKey)) {
            Pins.toggle(pinKey);
        }
        ClientConfig.setTrackerMode(ClientConfig.TrackerMode.ALL);
        ClientModel m = ClientProgress.model();
        Constants.LOG.info("Dev tour: tracker rows={}", m == null ? 0 : trackerRows(m).size());
    }

    static void clear() {
        noticeTask = null;
        CLOSEST.clear();
        closestFor = null;
        AUTO = null;
        shownKeys.clear();
    }

    /** Whether the HUD may show this quest on its own: a book that wrote {@code features.hud: false} opts its quests
     *  out of the automatic rows (an explicit pin still shows them). No chapter or book means the default: shown. */
    static boolean hudEnabledForNode(ClientModel m, ClientModel.Node node) {
        if (m == null || node == null) {
            return true;
        }
        ClientModel.Chapter chapter = m.chapterOf.get(node.key);
        if (chapter == null || chapter.bookId == null) {
            return true;
        }
        ClientModel.BookMeta meta = m.bookMeta(chapter.bookId);
        return HudGate.enabled(chapter.bookId, meta == null ? null : meta.hud());
    }

    /**
     * The current chapter's next open quest: one already in progress first, then a reward waiting, then one that can be
     * started. Hidden quests and locked chapters are skipped, as everywhere else.
     */
    private static ClientModel.Node autoQuest(ClientModel m) {
        String id = ProgressScreen.currentChapterId();
        ClientModel.Chapter c = null;
        if (id != null) {
            for (ClientModel.Chapter ch : m.chapters) {
                if (ch.id.equals(id)) {
                    c = ch;
                    break;
                }
            }
        }
        if (c == null || ClientProgress.chapterLocked(c.id)) {
            return null;
        }
        ClientModel.Node fallback = null;
        for (ClientModel.Node n : c.nodes.values()) {
            if (!hudEnabledForNode(m, n) || !ClientProgress.visible(n.key)) {
                continue;
            }
            State s = ClientProgress.state(n.key);
            if (ClientConfig.pinnedExcludeFlexible() && n.flexible && !ClientProgress.unlocked(n.key)) {
                // flexible-only: the tasks can be worked on, but the quest cannot finish yet
                continue;
            }
            if (s == State.PROGRESS) {
                return n;
            }
            if (fallback == null && (s == State.CLAIM || s == State.OPEN)) {
                fallback = n;
            }
        }
        return fallback;
    }

    /** Called by the loader's HUD layer after the vanilla HUD. */
    public static void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        // scheduled sounds play even with the HUD hidden (F1), so they never pile up
        Motion.tick();
        // the guide key's hold ring works over the world even when the rest of the HUD is hidden (F1)
        GuideHoldHud.renderWorld(g);
        if (GuiCompat.isGuiHidden(mc) || ClientProgress.model() == null) {
            return;
        }
        renderNotice(g, mc.font);
        if (ClientConfig.trackerMode() != ClientConfig.TrackerMode.HIDDEN) {
            renderTracker(g, mc.font);
        }
    }

    private static void renderNotice(GuiGraphicsExtractor g, Font font) {
        if (noticeTask == null) {
            return;
        }
        long t = Util.getMillis() - noticeAt;
        float alpha;
        if (t < FADE_IN) {
            alpha = t / (float) FADE_IN;
        } else if (t < FADE_IN + HOLD) {
            alpha = 1;
        } else if (t < FADE_IN + HOLD + FADE_OUT) {
            alpha = 1 - (t - FADE_IN - HOLD) / (float) FADE_OUT;
        } else {
            noticeTask = null;
            return;
        }
        if (alpha < 0.05f) {
            return;
        }
        String count = noticeHave + "/" + noticeNeed;
        if (noticeHeld) {
            count = Component.translatable("hud.kuronami_guide.held", count).getString();
        }
        String task = font.plainSubstrByWidth(noticeTask.getString(), Ui.textRoom(120));
        String quest = font.plainSubstrByWidth(noticeQuest.getString(), Ui.textRoom(120));
        int tw = Ui.textWidth(font, task) + 6 + Ui.textWidth(font, count) + 6 + Ui.textWidth(font, quest);
        int w = TrackerRules.PAD + TrackerRules.ICON + TrackerRules.GAP + tw + TrackerRules.PAD;
        int h = TrackerRules.PAD * 2 + TrackerRules.ICON;
        int x = (g.guiWidth() - w) / 2;
        // above the hotbar, hearts and the vanilla action bar: -96 ran into the action bar text at -72 (review 2026-10-16)
        int y = g.guiHeight() - 96 + (int) ((1 - Math.min(1, t / (float) FADE_IN)) * 3);
        g.pose().pushMatrix();
        g.pose().translate(0, 0);
        // the tracker card's frame, so a task moving and the J screen read as one surface (2026-10-23)
        Ui.frame(g, x, y, w, h, Ui.R2,
                Tiles.withAlpha(Ui.HUD_TRACKER_EDGE, alpha), Tiles.withAlpha(Ui.HUD_TRACKER_EDGE_BOTTOM, alpha),
                Tiles.withAlpha(Ui.HUD_TRACKER, alpha));
        if (alpha > 0.5f) {
            Tiles.tile(g, noticeNode.shape, x + TrackerRules.PAD, y + TrackerRules.PAD, TrackerRules.ICON,
                    ClientProgress.look(noticeNode.key), ClientProgress.fraction(noticeNode.key), noticeIcon, false, noticeNode.key);
        }
        int tx = x + TrackerRules.PAD + TrackerRules.ICON + TrackerRules.GAP;
        int ty = y + TrackerRules.PAD + 4;
        Ui.text(g, font, task, tx, ty, Ui.onLight(Tiles.withAlpha(Ui.MARK, alpha)));
        tx += Ui.textWidth(font, task) + 6;
        Ui.text(g, font, count, tx, ty,
                Ui.onLight(Tiles.withAlpha(noticeHave >= noticeNeed ? Tiles.GREEN_TEXT : Ui.HUD_TEXT, alpha)));
        tx += Ui.textWidth(font, count) + 4;
        g.fill(tx + 1, ty + 3, tx + 3, ty + 5, Tiles.withAlpha(Ui.HUD_COUNT_DOT, alpha));
        tx += 6;
        Ui.text(g, font, quest, tx, ty, Ui.onLight(Tiles.withAlpha(Ui.HUD_QUEST, alpha)));
        g.pose().popMatrix();
    }

    /**
     * Pinned quests at the left edge, vertically centred; the closest unfinished quests when nothing is pinned. The
     * frame follows Jade's tooltip (2026-10-22): one card, 4px padding, a 16px icon with a 3px gap to the text, and
     * lines 2px apart. Our text scale still applies, so the settings do not silently stop working.
     */
    private static void renderTracker(GuiGraphicsExtractor g, Font font) {
        List<ClientModel.Node> rows = trackerRows(ClientProgress.model());
        int lineH = TrackerRules.lineH(ClientConfig.textScale());
        int[] textWidths = new int[rows.size()];
        int[] materialCounts = new int[rows.size()];
        boolean[] countShown = new boolean[rows.size()];
        // one inventory walk per row per frame (2026-12-09 review C4): the width pass and the draw pass share it
        List<List<long[]>> rowMats = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            ClientModel.Node n = rows.get(i);
            List<long[]> mats = materials(n);
            rowMats.add(mats);
            countShown[i] = questCountShown(n, mats);
            int w = Ui.textWidth(font, clipped(font, n.title.getString()));
            if (countShown[i]) {
                w = Math.max(w, Ui.textWidth(font, progressLine(n)));
            }
            for (long[] mat : mats) {
                w = Math.max(w, 12 + Ui.textWidth(font, materialText(mat)));
            }
            textWidths[i] = w;
            materialCounts[i] = mats.size();
        }
        TrackerRules.Size card = TrackerRules.card(lineH, textWidths, materialCounts, countShown);
        int total = card.height() - 2 * TrackerRules.PAD;
        int y = g.guiHeight() / 2 - total / 2;
        // side and scale from the client settings (2026-10-20); the tracker is centred either way
        float scale = ClientConfig.trackerScale();
        // the right margin shrinks with the scale, or 125%/150% would push the card off the screen
        float dx = ClientConfig.trackerRight() ? g.guiWidth() - (card.width() + 4) * scale : 0;
        g.pose().pushMatrix();
        if (dx != 0) {
            g.pose().translate(dx, 0);
        }
        if (scale != 1f) {
            g.pose().translate(0, g.guiHeight() / 2f);
            g.pose().scale(scale, scale);
            g.pose().translate(0, -g.guiHeight() / 2f);
        }
        g.pose().translate(ClientConfig.trackerOffsetX() / scale, ClientConfig.trackerOffsetY() / scale);
        if (total > 0) {
            Ui.frame(g, 2, y - TrackerRules.PAD, card.width(), card.height(), Ui.R2,
                    Ui.HUD_TRACKER_EDGE, Ui.HUD_TRACKER_EDGE_BOTTOM, Ui.HUD_TRACKER);
        }
        int matH = lineH + 2;
        int tx = 2 + TrackerRules.PAD + TrackerRules.ICON + TrackerRules.GAP;
        for (int row = 0; row < rows.size(); row++) {
            ClientModel.Node n = rows.get(row);
            State s = ClientProgress.state(n.key);
            List<long[]> mats = rowMats.get(row);
            boolean countOn = countShown[row];
            int rowH = TrackerRules.rowHeight(lineH, countOn);
            String title = clipped(font, n.title.getString());
            String line = progressLine(n);
            int iconY = y + (rowH - TrackerRules.ICON) / 2;
            Tiles.tile(g, n.shape, 2 + TrackerRules.PAD, iconY, TrackerRules.ICON, ClientProgress.look(n.key),
                    ClientProgress.fraction(n.key), ClientProgress.glyphFor(n), 1, false, n.key);
            g.pose().pushMatrix();
            g.pose().translate(0, 0);
            Ui.text(g, font, title, tx, countOn ? y : y + (rowH - lineH) / 2, Ui.onLight(Ui.MARK));
            if (countOn) {
                Ui.text(g, font, line, tx, y + lineH, Ui.onLight(s == State.CLAIM ? Tiles.GOLD : Ui.HUD_TEXT));
            }
            g.pose().popMatrix();
            y += rowH;
            // the items still needed, with what is in the inventory now (Satisfactory's to-do list, kept per quest)
            for (long[] mat : mats) {
                ClientModel.Task t = n.tasks.get((int) mat[0]);
                g.pose().pushMatrix();
                g.pose().translate(tx, y);
                g.pose().scale(0.625f, 0.625f);
                g.item(t.icon(), 0, 0);
                g.pose().popMatrix();
                g.pose().pushMatrix();
                g.pose().translate(0, 0);
                String c = materialText(mat);
                Ui.text(g, font, c, tx + 12, y + 1, Ui.onLight(mat[1] >= mat[2] ? Tiles.GREEN_TEXT : Ui.HUD_MUTED));
                g.pose().popMatrix();
                y += matH;
            }
            y += 2;
        }
        g.pose().popMatrix();
    }

    /** The rows the tracker would draw now: auto-pin, then pins, then the closest quests when nothing is pinned. */
    private static List<ClientModel.Node> trackerRows(ClientModel m) {
        shownKeys.clear();
        List<ClientModel.Node> rows = new ArrayList<>();
        if (TrackerRules.autoPin(ClientConfig.autoPin(), ClientConfig.trackerMode() == ClientConfig.TrackerMode.ALL)) {
            String chapter = ProgressScreen.currentChapterId();
            String cache = CacheKey.of(ClientProgress.progress(), ClientProgress.rules(), chapter);
            if (!cache.equals(autoFor)) {
                autoFor = cache;
                AUTO = autoQuest(m);
            }
            if (AUTO != null && hudEnabledForNode(m, AUTO)
                    && ClientProgress.state(AUTO.key) != State.DONE && ClientProgress.visible(AUTO.key)) {
                rows.add(AUTO);
                shownKeys.add(AUTO.key);
            }
        }
        for (String key : Pins.all()) {
            ClientModel.Node n = m.nodesByKey.get(key);
            if (n != null && ClientProgress.state(key) != State.DONE && ClientProgress.visible(key) && !shownKeys.contains(key)) {
                rows.add(n);
                shownKeys.add(key);
            }
        }
        if (rows.isEmpty() && ClientConfig.trackerMode() == ClientConfig.TrackerMode.ALL) {
            String closest = CacheKey.of(ClientProgress.progress(), ClientProgress.rules());
            if (!closest.equals(closestFor)) {
                closestFor = closest;
                CLOSEST.clear();
                m.nodesByKey.values().stream()
                        .filter(n -> hudEnabledForNode(m, n) && !n.tasks.isEmpty() && ClientProgress.state(n.key) == State.PROGRESS && ClientProgress.visible(n.key))
                        .sorted(Comparator.comparingDouble((ClientModel.Node n) -> -ClientProgress.fraction(n.key)))
                        .limit(3).forEach(CLOSEST::add);
            }
            for (ClientModel.Node n : CLOSEST) {
                rows.add(n);
                shownKeys.add(n.key);
            }
        }
        return rows;
    }

    private static String clipped(Font font, String s) {
        return font.plainSubstrByWidth(s, Math.max(20, Ui.textRoom(TrackerRules.TEXT_W)));
    }

    /**
     * Unfinished item tasks of a pinned quest: {task index, in inventory now, still needed}. Up to four, only for
     * pinned quests (the closest-quests fallback stays one line each).
     */
    private static List<long[]> materials(ClientModel.Node n) {
        List<long[]> out = new ArrayList<>();
        var player = Minecraft.getInstance().player;
        if (player == null || !shownKeys.contains(n.key)) {
            return out;
        }
        var p = ClientProgress.progress();
        for (int i = 0; i < n.tasks.size() && out.size() < 4; i++) {
            ClientModel.Task t = n.tasks.get(i);
            if (!t.type.equals("item") || (t.item.isEmpty() && t.filter == null)) {
                continue;
            }
            long need = t.count - Math.min(p.task(n.key, i), t.count);
            if (need <= 0) {
                continue;
            }
            long have = 0;
            var inv = player.getInventory();
            for (int s = 0; s < inv.getContainerSize(); s++) {
                if (t.matches(inv.getItem(s))) {
                    have += inv.getItem(s).getCount();
                }
            }
            out.add(new long[]{i, have, need});
        }
        return out;
    }

    /** The text of one item line under a quest: what the inventory holds (up to the need) over what is still needed. */
    private static String materialText(long[] mat) {
        return Math.min(mat[1], mat[2]) + "/" + mat[2];
    }

    /** Whether the quest's own count line is drawn; see {@link TrackerRules#questCountShown}. */
    private static boolean questCountShown(ClientModel.Node n, List<long[]> mats) {
        return TrackerRules.questCountShown(n.tasks.size(), progressLine(n), mats.stream().map(ProgressHud::materialText).toList());
    }

    /** "n/N" of the first unfinished task, or the share done for nodes with several tasks. */
    static String progressLine(ClientModel.Node n) {
        var p = ClientProgress.progress();
        int shown = 0;
        for (ClientModel.Task t : n.tasks) {
            if (!t.skipped) {
                shown++;
            }
        }
        for (int i = 0; i < n.tasks.size(); i++) {
            ClientModel.Task t = n.tasks.get(i);
            // a task kept for a mod that is not here is not counted by the server, so it has no progress to show
            if (t.skipped) {
                continue;
            }
            long have = p.task(n.key, i);
            if (have < t.count) {
                return Math.min(have, t.count) + "/" + t.count + (shown > 1 ? "  " + ProgressFeedback.taskLine(t).getString() : "");
            }
        }
        return shown + "/" + shown;
    }
}
