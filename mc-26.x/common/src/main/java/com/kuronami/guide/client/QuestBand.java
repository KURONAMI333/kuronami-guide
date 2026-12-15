package com.kuronami.guide.client;

import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules.State;
import com.kuronami.guide.team.TeamStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The quest band: one item's current stage as a single framed block (its state, what to do and how far, the rewards and
 * the claim). The page draws it under the title and the tree's short card draws the same block, so a quest reads the
 * same wherever it is opened (UI_PLAN step 1, 2026-12-03). Items without tasks and rewards have no band.
 * <p>
 * The band holds no screen state except the pending reward pick; clicks, hovered items and jumps go through
 * {@link Host}, which each screen implements with its own click list.
 */
final class QuestBand {

    /** What a screen gives the band: where clicks go and what happens on a jump or a claim. */
    interface Host {
        /** Registers a click area; the screen runs {@code run} on a press inside it. */
        void click(int x, int y, int w, int h, Runnable run);

        /** The item under the mouse, for the screen's tooltip. */
        void hover(ItemStack stack);

        /** A text tooltip for a task that carries no item (a checkmark, experience, a dimension, ...). */
        default void hoverTip(List<Component> tip) {
        }

        /** Opens another item (a requirement). */
        void goTo(String key);

        /** Called after a claim was sent, so the screen can play its claim feedback. */
        default void claimed(String key) {
        }
    }

    static final int BTN = StripGeometry.ACTION_H;
    /** The tick drawn inside a check action, and the extra width it takes in front of the label. */
    private static final int TICK = 10;
    private static final int TICK_ROOM = 12;
    private static final int PAD = 6;
    private static final int ROW = 20;
    private static final int SLOT = 22;

    /** The reward the player picked per item, until the claim is sent. */
    private final Map<String, Integer> picks = new HashMap<>();

    /** Whether an item has anything the band would show (tasks, rewards, a choice, or a skill unlock). */
    static boolean has(ClientModel.Node n, ClientModel.Chapter ch) {
        if (n == null) {
            return false;
        }
        for (ClientModel.Task t : n.tasks) {
            if (!t.skipped) {
                return true;
            }
        }
        return !n.rewards.isEmpty() || !n.rewardLines.isEmpty() || !n.choice.isEmpty()
                || ch != null && ch.skills && n.tasks.isEmpty();
    }

    /** Whether the page band may show at all ({@code features.quest_with_text}); no features means the old behaviour. */
    static boolean questWithTextAllowed(ClientModel.BookFeatures features) {
        return features == null || features.questWithText();
    }

    /** Whether reward rows may show ({@code features.rewards}); no features means the old behaviour. */
    static boolean rewardsAllowed(ClientModel.BookFeatures features) {
        return features == null || features.rewards();
    }

    /** {@link #has} under a book's switches: a book with quest text off ({@code quest_with_text}) has no band on its pages. */
    static boolean has(ClientModel.Node n, ClientModel.Chapter ch, ClientModel.BookFeatures features) {
        return has(n, ch) && questWithTextAllowed(features);
    }

    /** {@link #has} resolved through the model: the node's book decides whether its pages carry the band. */
    static boolean has(ClientModel m, ClientModel.Node n, ClientModel.Chapter ch) {
        return m != null && has(n, ch, m.featuresForNode(n.key));
    }

    int pick(String key) {
        return picks.getOrDefault(key, -1);
    }

    /**
     * Draws the band and returns the y under it. {@code maxTasks} caps the task rows (the rest is a count);
     * {@code requirements}: whether the band shows the first missing requirement while locked (the card lists them
     * all itself). Clicks are only registered between {@code clipTop} and {@code clipBottom}.
     */
    int render(GuiGraphicsExtractor g, Host host, ClientModel m, ClientModel.Node n, int x, int y, int w, int mouseX, int mouseY,
               int maxTasks, boolean requirements, int clipTop, int clipBottom) {
        Font font = Minecraft.getInstance().font;
        ClientModel.Chapter ch = m.chapterOf.get(n.key);
        State state = ClientProgress.state(n.key);
        boolean skill = ch != null && ch.skills && n.tasks.isEmpty();
        boolean details = !(n.hideDetailsUntilStartable && state == State.LOCKED);
        int height = measure(font, m, n, state, skill, details, w, maxTasks, requirements);
        Ui.frame(g, x, y, w, height, Ui.R2, Ui.HAIRLINE, Ui.HAIRLINE, Ui.OVERLAY_1);
        int ix = x + PAD;
        int iw = w - 2 * PAD;
        int cy = y + PAD;
        cy = header(g, font, n, state, skill, ix, cy, iw);
        if (!details) {
            return y + height;
        }
        if (requirements && state == State.LOCKED) {
            cy = requirement(g, host, font, m, n, ch, ix, cy, iw, clipTop, clipBottom);
        }
        if (!skill) {
            cy = tasks(g, host, font, n, state, ix, cy, iw, mouseX, mouseY, maxTasks, clipTop, clipBottom);
        }
        rewards(g, host, font, n, state, skill, ix, cy, iw, mouseX, mouseY, clipTop, clipBottom,
                rewardsAllowed(m.featuresForNode(n.key)));
        return y + height;
    }

    static final int LINE = 26;

    /**
     * The band as one line under a page's title (layout A, the player 2026-12-03): the page is for reading, so the
     * quest is a single row of tasks, rewards and the claim. The state word shows only when there is no button to
     * say it. Text rewards (reward lines, named reward types) follow under the row. Returns the y under it.
     */
    int renderLine(GuiGraphicsExtractor g, Host host, ClientModel m, ClientModel.Node n, int x, int y, int w, int mouseX,
                   int mouseY, int clipTop, int clipBottom) {
        Font font = Minecraft.getInstance().font;
        ClientModel.Chapter ch = m.chapterOf.get(n.key);
        State state = ClientProgress.state(n.key);
        boolean skill = ch != null && ch.skills && n.tasks.isEmpty();
        boolean details = !(n.hideDetailsUntilStartable && state == State.LOCKED);
        boolean live = y + LINE > clipTop && y < clipBottom;
        Ui.surface(g, x, y, w, LINE, Ui.R2, Ui.OVERLAY_1);
        int iy = y + (LINE - 16) / 2;
        int ty = y + (LINE - 8) / 2;
        int right = x + w - 3;
        // a book with rewards off ({@code features.rewards}) shows no reward rows on the line; its claim button stays
        boolean showRewards = rewardsAllowed(m.featuresForNode(n.key));
        if (details && (showRewards || state == State.CLAIM)) {
            right = lineRewards(g, host, font, n, state, skill, x + w / 2, right, y + (LINE - SLOT) / 2, mouseX, mouseY,
                    live, showRewards);
        }
        int lx = x + 6;
        if (state != State.CLAIM || !details) {
            int color = stateColor(state);
            g.fill(lx, ty + 2, lx + 4, ty + 6, color);
            Component label = stateLabel(state, skill);
            Ui.text(g, font, label, lx + 8, ty, color);
            lx += 8 + Ui.textWidth(font, label) + 3 * Ui.S2;
        }
        if (details) {
            List<String> missing = state == State.LOCKED ? missingRequirements(m, n) : List.of();
            if (!missing.isEmpty()) {
                String first = missing.get(0);
                ClientModel.Node req = m.nodesByKey.get(first);
                boolean named = req != null && namedRequirement(m, first);
                Component needs = Component.translatable("screen.kuronami_guide.needs");
                Ui.text(g, font, needs, lx, ty, Ui.DIM);
                int tx = lx + Ui.textWidth(font, needs) + Ui.S2;
                String more = missing.size() > 1
                        ? Component.translatable("screen.kuronami_guide.band.more", missing.size() - 1).getString() : "";
                String title = trim(font, named ? req.title.getString() : "???",
                        right - tx - Ui.S2 - (more.isEmpty() ? 0 : Ui.textWidth(font, more) + Ui.S2));
                Ui.text(g, font, title, tx, ty, Ui.TEXT);
                if (!more.isEmpty()) {
                    Ui.text(g, font, more, tx + Ui.textWidth(font, title) + Ui.S2, ty, Ui.DIM);
                }
                if (named && live) {
                    host.click(lx, y, tx + Ui.textWidth(font, title) - lx, LINE, () -> host.goTo(first));
                }
            } else if (!skill) {
                lineTasks(g, host, font, n, state, lx, iy, right - Ui.S2, mouseX, mouseY, live);
            }
        }
        int ly = y + LINE + 3;
        if (details && showRewards) {
            for (Component name : rewardNames(n)) {
                Ui.text(g, font, trim(font, name.getString(), w), x + 6, ly, Ui.TEXT);
                ly += 10;
            }
            for (String line : n.rewardLines) {
                Ui.text(g, font, trim(font, line, w), x + 6, ly, Ui.TEXT);
                ly += 10;
            }
        }
        return ly == y + LINE + 3 ? y + LINE : ly;
    }

    /** The line's tasks: one task with its name, several as icons with their counts. */
    private void lineTasks(GuiGraphicsExtractor g, Host host, Font font, ClientModel.Node n, State state, int x, int iy, int right,
                           int mouseX, int mouseY, boolean live) {
        PlayerProgress p = ClientProgress.progress();
        boolean working = state == State.OPEN || state == State.PROGRESS;
        List<Integer> shown = new java.util.ArrayList<>();
        for (int i = 0; i < n.tasks.size(); i++) {
            if (!n.tasks.get(i).skipped) {
                shown.add(i);
            }
        }
        boolean single = shown.size() == 1;
        int cx = x;
        int hidden = 0;
        for (int k = 0; k < shown.size(); k++) {
            int i = shown.get(k);
            ClientModel.Task t = n.tasks.get(i);
            long raw = p.task(n.key, i);
            long have = Math.min(raw, t.count);
            boolean met = have >= t.count || state == State.DONE || state == State.CLAIM;
            boolean open = met || ClientProgress.taskOpen(n.key, i);
            GuideClientApi.Display look = GuideClientApi.taskDisplay(t.type, t.json(), raw, t.count);
            Component cnt = look == null || look.progress() == null
                    ? Component.literal((met ? t.count : have) + "/" + t.count) : look.progress();
            Component name = look == null || look.name() == null ? ProgressFeedback.taskLine(t) : look.name();
            boolean act = open && !met && working && (t.consume || t.type.equals("checkmark"));
            Component actLabel = Component.translatable(t.type.equals("checkmark")
                    ? "screen.kuronami_guide.check" : "screen.kuronami_guide.submit");
            boolean tick = t.type.equals("checkmark");
            int actW = act ? actionWidth(font, actLabel, tick) : 0;
            int need = 18 + Ui.textWidth(font, cnt) + (act ? Ui.S1 + actW : 0);
            int moreW = Ui.textWidth(font, "+" + (shown.size() - k));
            if (cx + need > right - (k < shown.size() - 1 ? moreW + Ui.S2 : 0)) {
                hidden = shown.size() - k;
                break;
            }
            ItemStack icon = look == null || look.icon().isEmpty() ? t.icon() : look.icon();
            if (!icon.isEmpty()) {
                g.item(icon, cx, iy);
            } else if (t.type.equals("checkmark")) {
                Tiles.icon(g, "tick", cx + 3, iy + 3, 11, met ? Tiles.GREEN_TEXT : Ui.MUTED);
            }
            ItemStack hoverItem = t.shown();
            if (!hoverItem.isEmpty() && mouseX >= cx && mouseX < cx + 16 && mouseY >= iy && mouseY < iy + 16) {
                host.hover(hoverItem);
            }
            g.pose().pushMatrix();
            g.pose().translate(0, 0);
            if (!open) {
                Tiles.icon(g, "lock", cx + 9, iy + 7, 7, Ui.MUTED);
            }
            int tx = cx + 20;
            int ty = iy + 4;
            if (single) {
                int nameRoom = right - tx - Ui.textWidth(font, cnt) - Ui.S2 - (act ? actW + Ui.S1 : 0);
                String label = trim(font, name.getString(), nameRoom);
                Ui.text(g, font, label, tx, ty, met || t.optional || !open ? Ui.DIM : Ui.TEXT);
                tx += Ui.textWidth(font, label) + Ui.S2;
            }
            Ui.text(g, font, cnt, tx, ty, met ? Tiles.GREEN_TEXT : Ui.DIM);
            tx += Ui.textWidth(font, cnt);
            g.pose().popMatrix();
            if (act && live) {
                int index = i;
                button(g, host, font, actLabel, tx + Ui.S1, iy - 1, actW, 0, true, tick, mouseX, mouseY, () -> {
                    ClientProgress.send(t.type.equals("checkmark") ? "check" : "submit", n.key, index);
                    ProgressFeedback.click();
                });
                tx += Ui.S1 + actW;
            }
            cx = tx + 3 * Ui.S2;
        }
        if (hidden > 0) {
            Ui.text(g, font, "+" + hidden, cx, iy + 4, Ui.DIM);
        }
    }

    /** The line's right end: reward slots then the claim; returns the x left of them. */
    private int lineRewards(GuiGraphicsExtractor g, Host host, Font font, ClientModel.Node n, State state, boolean skill,
                            int limit, int right, int sy, int mouseX, int mouseY, boolean live,
                            boolean showRewardSlots) {
        boolean claim = state == State.CLAIM;
        boolean needsChoice = showRewardSlots && n.needsChoice();
        if (claim) {
            Component action;
            int accent;
            if (skill) {
                action = n.cost > 0 ? Component.translatable("screen.kuronami_guide.unlock_cost", n.cost)
                        : Component.translatable("screen.kuronami_guide.unlock");
                accent = Ui.ACCENT;
            } else {
                action = Component.translatable("screen.kuronami_guide.claim");
                accent = Tiles.GOLD;
            }
            int aw = Ui.textWidth(font, action) + 2 * Ui.S2;
            int pick = pick(n.key);
            boolean ready = skill || !needsChoice || pick >= 0;
            if (live) {
                button(g, host, font, action, right - aw, sy + (SLOT - BTN) / 2, aw, accent, ready, mouseX, mouseY, () -> {
                    if (skill) {
                        ClientProgress.send("take", n.key, 0);
                    } else {
                        ClientProgress.send("claim", n.key, needsChoice ? pick : -1);
                        picks.remove(n.key);
                    }
                    host.claimed(n.key);
                });
            }
            right -= aw + Ui.S2;
        }
        int count = showRewardSlots ? n.rewards.size() + n.choice.size() : 0;
        int room = Math.max(0, (right - limit) / (SLOT + 2));
        int drawn = Math.min(count, room);
        int rx = right - drawn * (SLOT + 2) + 2;
        int left = rx - Ui.S2;
        int pick = pick(n.key);
        for (int k = 0; k < drawn; k++) {
            if (k < n.rewards.size()) {
                ItemStack r = n.rewards.get(k);
                int index = k < n.rewardIndices.size() ? n.rewardIndices.get(k) : k;
                boolean taken = ClientProgress.rewardClaimed(n.key, index);
                GuideClientApi.Display look = GuideClientApi.rewardDisplay(rewardType(n, k), n.rewardJson(k));
                slot(g, host, font, look == null || look.icon().isEmpty() ? r : look.icon(), rx, sy, false, taken,
                        mouseX, mouseY);
                if (claim && !skill && !taken && (!n.needsChoice() || pick >= 0) && live) {
                    host.click(rx, sy, SLOT, SLOT, () -> {
                        ClientProgress.send("claim_reward", n.key, index, n.needsChoice() ? pick(n.key) : -1);
                        host.claimed(n.key);
                    });
                }
            } else {
                int index = k - n.rewards.size();
                slot(g, host, font, n.choice.get(index), rx, sy, index == pick, false, mouseX, mouseY);
                if (claim && live) {
                    host.click(rx, sy, SLOT, SLOT, () -> {
                        picks.put(n.key, index);
                        ProgressFeedback.click();
                    });
                }
            }
            rx += SLOT + 2;
        }
        return left;
    }

    // ------------------------------------------------------------------ strip (the page's band)

    /**
     * The quests strip the page draws under its header: flush with the column, no box and no left accent bar unless a
     * resource pack sets {@link Ui#PAGE_STRIP}. Tasks and rewards share one body split by a central rule, each
     * column centred under its own heading; a strip with only one side falls back to a single centred column.
     */
    static final int STRIP_H = 22;
    static final int STRIP_DONE_H = 28;
    static final int STRIP_PAD_Y = 2;
    static final int STRIP_ICON = 16;
    static final int STRIP_MAX_TASKS = 6;
    /** A small caption row that names the task list or the reward row under it, and the stage row above them. */
    static final int STRIP_LABEL_H = 12;
    /** One task cell: a 22px slot over its compact progress, 28px wide, neighbours 4px apart. */
    static final int STRIP_TASK_CELL_W = StripGeometry.TASK_CELL_W;
    static final int STRIP_TASK_CELL_GAP = StripGeometry.TASK_CELL_GAP;
    static final int STRIP_TASK_CELL_H = StripGeometry.TASK_CELL_H;
    /** Fixed rewards are 22px slots stepping 26px, in rows one slot tall. */
    static final int STRIP_REWARD_SLOT = StripGeometry.REWARD_SLOT;
    static final int STRIP_REWARD_STEP = StripGeometry.REWARD_STEP;
    static final int STRIP_REWARD_ROW_H = StripGeometry.REWARD_ROW_H;
    /** Choice rewards are the same 22px slots stepping 26px, in rows one slot tall. */
    static final int STRIP_CHOICE_SLOT = StripGeometry.CHOICE_SLOT;
    static final int STRIP_CHOICE_STEP = StripGeometry.CHOICE_STEP;
    static final int STRIP_GROUP_GAP = StripGeometry.GROUP_GAP;

    private static int stripPadX() {
        return (Ui.PAGE_STRIP >>> 24) > 0 ? 8 : 0;
    }

    /**
     * The strip as measured, shared by {@link #measureStrip} and {@link #renderStrip} so the drawn height can never
     * drift from the measured one: {@code leftContent} and {@code rightContent} are the heights under the headings,
     * and {@code split} is the central two-column body (false is one centred column).
     */
    private record StripPlan(int height, boolean done, boolean locked, boolean stageLabel,
                             List<Integer> tasks, int hidden, int textLines, boolean hasTasks, boolean hasRewards,
                             boolean split, int actionIndex, int taskPerRow, int fixedPerRow, int choicePerRow,
                             int leftContent, int rightContent, boolean showRewards) {
    }

    /** The stage this node is on, clamped to the stages the server sent; a v1 node and a one-stage node answer 0. */
    static int stageOf(ClientModel.Node n) {
        return ClientProgress.view().stageIndex(n.key);
    }

    /** How tall the page's strip is for this item; 0 when it has nothing to show. */
    static int measureStrip(ClientModel m, ClientModel.Node n, int w) {
        if (n == null) {
            return 0;
        }
        return plan(m, n, Math.max(0, w)).height();
    }

    // The strip's column arithmetic lives in StripGeometry (pure, so it is unit-tested without the game);
    // these delegates keep the band's own calls short.
    static int taskPerRow(int colW) {
        return StripGeometry.taskPerRow(colW);
    }

    static int fixedRewardPerRow(int colW) {
        return StripGeometry.fixedRewardPerRow(colW);
    }

    static int choicePerRow(int colW) {
        return StripGeometry.choicePerRow(colW);
    }

    static int rowsFor(int count, int perRow) {
        return StripGeometry.rowsFor(count, perRow);
    }

    static int splitLeftWidth(int w, int padX) {
        return StripGeometry.splitLeftWidth(w, padX);
    }

    static int splitRightWidth(int w, int padX) {
        return StripGeometry.splitRightWidth(w, padX);
    }

    static int taskColumnHeight(int shown, int hidden, boolean hasAction, int colW) {
        return StripGeometry.taskColumnHeight(shown, hidden, hasAction, colW);
    }

    static int rewardColumnHeight(int fixed, int choice, int textLines, boolean claim, int colW) {
        return StripGeometry.rewardColumnHeight(fixed, choice, textLines, claim, colW);
    }

    /** The first task the player can hand in or check right now (including beyond the 6 shown icons), or -1 when none. */
    private static int firstActionable(ClientModel.Node n, State state, int stage, List<Integer> tasks) {
        if (state != State.OPEN && state != State.PROGRESS) {
            return -1;
        }
        PlayerProgress p = ClientProgress.progress();
        List<ClientModel.Task> stageTasks = n.tasksForStage(stage);
        for (int k = 0; k < tasks.size(); k++) {
            int i = tasks.get(k);
            ClientModel.Task t = stageTasks.get(i);
            long have = Math.min(p.task(n.key, i), t.count);
            boolean met = have >= t.count;
            boolean open = met || ClientProgress.taskOpen(n.key, i);
            if (open && !met && (t.consume || "checkmark".equals(t.type))) {
                return i;
            }
        }
        return -1;
    }

    private static StripPlan plan(ClientModel m, ClientModel.Node n, int w) {
        State state = ClientProgress.state(n.key);
        int stage = stageOf(n);
        // a book with rewards off ({@code features.rewards}) shows no reward rows; the claim to finish stays
        boolean showRewards = m == null || rewardsAllowed(m.featuresForNode(n.key));
        List<Integer> tasks = new ArrayList<>();
        List<ClientModel.Task> stageTasks = n.tasksForStage(stage);
        for (int i = 0; i < stageTasks.size(); i++) {
            if (!stageTasks.get(i).skipped) {
                tasks.add(i);
            }
        }
        List<ItemStack> rewards = showRewards ? n.rewardsForStage(stage) : List.of();
        List<ItemStack> choice = showRewards ? n.choiceForStage(stage) : List.of();
        int textLines = showRewards ? rewardNames(n, stage).size() + n.rewardLinesForStage(stage).size() : 0;
        if (state == State.DONE) {
            return new StripPlan(STRIP_DONE_H, true, false, false, tasks, 0, 0, false, false, false, -1, 1, 1, 1,
                    0, 0, showRewards);
        }
        if (state == State.LOCKED) {
            // a locked strip only says it is locked: no task or reward captions to name
            return new StripPlan(STRIP_H, false, true, false, tasks, 0, 0, false, false, false, -1, 1, 1, 1, 0, 0,
                    showRewards);
        }
        boolean hasTasks = !tasks.isEmpty();
        boolean hasRewards = !rewards.isEmpty() || !choice.isEmpty() || textLines > 0 || state == State.CLAIM;
        boolean split = hasTasks && hasRewards;
        int padX = stripPadX();
        int singleW = Math.max(0, w - 2 * padX);
        int taskColW = split ? splitLeftWidth(w, padX) : singleW;
        int rewardColW = split ? splitRightWidth(w, padX) : singleW;
        int shown = Math.min(tasks.size(), STRIP_MAX_TASKS);
        int hidden = tasks.size() - shown;
        int actionIndex = firstActionable(n, state, stage, tasks);
        int leftContent = taskColumnHeight(shown, hidden, actionIndex >= 0, taskColW);
        int rightContent = rewardColumnHeight(rewards.size(), choice.size(), textLines, state == State.CLAIM,
                rewardColW);
        int body = split ? Math.max(leftContent, rightContent)
                : hasTasks ? leftContent : hasRewards ? rightContent : 0;
        boolean stageLabel = ClientProgress.view().guideStageCount(n.key) > 1;
        if (!hasTasks && !hasRewards && !stageLabel) {
            return new StripPlan(0, false, false, false, tasks, 0, 0, false, false, false, -1, 1, 1, 1, 0, 0,
                    showRewards);
        }
        int heading = hasTasks || hasRewards ? STRIP_LABEL_H : 0;
        int h = 2 * STRIP_PAD_Y + (stageLabel ? STRIP_LABEL_H : 0) + heading + body;
        h = Math.max(STRIP_H, h);
        return new StripPlan(h, false, false, stageLabel, tasks, hidden, textLines, hasTasks, hasRewards, split,
                actionIndex, taskPerRow(taskColW), fixedRewardPerRow(rewardColW), choicePerRow(rewardColW),
                leftContent, rightContent, showRewards);
    }

    /**
     * Draws the page's strip and returns the y under it. Transparent by default so the band sits straight on the page
     * surface with no nested card or accent bar. Clicks are only registered between {@code clipTop} and
     * {@code clipBottom}. The height drawn is the height {@link #plan} measured: both read the same plan.
     */
    int renderStrip(GuiGraphicsExtractor g, Host host, ClientModel m, ClientModel.Node n, int x, int y, int w,
                    int mouseX, int mouseY, int clipTop, int clipBottom) {
        Font font = Minecraft.getInstance().font;
        ClientModel.Chapter ch = m.chapterOf.get(n.key);
        State state = ClientProgress.state(n.key);
        boolean skill = ch != null && ch.skills && n.tasks.isEmpty();
        boolean details = !(n.hideDetailsUntilStartable && state == State.LOCKED);
        int stage = stageOf(n);
        StripPlan plan = plan(m, n, Math.max(0, w));
        int h = plan.height();
        if (h <= 0) {
            return y;
        }
        if (plan.done()) {
            stripDone(g, font, n, x, y, w);
            return y + h;
        }
        if (plan.locked()) {
            stripLocked(g, host, font, m, n, stage, x, y, w, details, mouseX, mouseY, clipTop, clipBottom);
            return y + h;
        }
        int padX = stripPadX();
        int stageH = plan.stageLabel() ? STRIP_LABEL_H : 0;
        int bodyTop = y + stageH;
        if (plan.stageLabel()) {
            int stageCount = ClientProgress.view().guideStageCount(n.key);
            Component label = Component.translatable("screen.kuronami_guide.band.stage", stage + 1, stageCount);
            Ui.textCenter(g, font, label, x + w / 2, y + STRIP_PAD_Y, Ui.MUTED);
        }
        int headingY = bodyTop + STRIP_PAD_Y;
        int headingH = plan.hasTasks() || plan.hasRewards() ? STRIP_LABEL_H : 0;
        int contentTop = headingY + headingH;
        int bodyH = Math.max(0, h - stageH - headingH - 2 * STRIP_PAD_Y);
        int taskColX;
        int taskColW;
        int rewardColX;
        int rewardColW;
        if (plan.split()) {
            int mid = x + w / 2;
            g.fill(mid, bodyTop + 2, mid + 1, y + h - 6, Ui.DIVIDER);
            taskColW = splitLeftWidth(w, padX);
            taskColX = mid - 5 - taskColW;
            rewardColX = mid + 6;
            rewardColW = splitRightWidth(w, padX);
        } else {
            taskColX = x + padX;
            taskColW = Math.max(0, w - 2 * padX);
            rewardColX = taskColX;
            rewardColW = taskColW;
        }
        if (plan.hasTasks()) {
            Ui.textCenter(g, font, Component.translatable("screen.kuronami_guide.band.tasks"),
                    taskColX + taskColW / 2, headingY, Ui.TASK_ACCENT);
        }
        if (plan.hasRewards()) {
            Ui.textCenter(g, font, Component.translatable("screen.kuronami_guide.band.rewards"),
                    rewardColX + rewardColW / 2, headingY, Ui.REWARD_ACCENT);
        }
        if (plan.hasTasks()) {
            stripTaskColumn(g, host, font, n, stage, state, plan, taskColX, taskColW, contentTop, bodyH, mouseX,
                    mouseY, clipTop, clipBottom);
        }
        if (plan.hasRewards()) {
            stripRewardColumn(g, host, font, n, stage, state, skill, plan, rewardColX, rewardColW, contentTop, bodyH,
                    mouseX, mouseY, clipTop, clipBottom);
        }
        return y + h;
    }

    /** The task column: a centred grid of icon cells, the hidden count and the one hand-in action under them. */
    private void stripTaskColumn(GuiGraphicsExtractor g, Host host, Font font, ClientModel.Node n, int stage, State state,
                                 StripPlan plan, int x, int colW, int contentTop, int bodyH, int mouseX, int mouseY,
                                 int clipTop, int clipBottom) {
        int shown = Math.min(plan.tasks().size(), STRIP_MAX_TASKS);
        int startY = contentTop + Math.max(0, (bodyH - plan.leftContent()) / 2);
        boolean working = state == State.OPEN || state == State.PROGRESS;
        List<ClientModel.Task> stageTasks = n.tasksForStage(stage);
        int perRow = Math.max(1, plan.taskPerRow());
        for (int k = 0; k < shown; k++) {
            int i = plan.tasks().get(k);
            ClientModel.Task t = stageTasks.get(i);
            int row = k / perRow;
            int col = k % perRow;
            int rowCount = Math.min(perRow, shown - row * perRow);
            int rowW = rowCount * STRIP_TASK_CELL_W + (rowCount - 1) * STRIP_TASK_CELL_GAP;
            int cellX = x + (colW - rowW) / 2 + col * (STRIP_TASK_CELL_W + STRIP_TASK_CELL_GAP);
            int cellY = startY + row * STRIP_TASK_CELL_H;
            int slotX = cellX + (STRIP_TASK_CELL_W - StripGeometry.SLOT) / 2;
            int slotY = cellY;
            int iconX = slotX + 3;
            int iconY = slotY + 3;
            long raw = ClientProgress.progress().task(n.key, i);
            long have = Math.min(raw, t.count);
            boolean met = have >= t.count || state == State.DONE || state == State.CLAIM;
            boolean open = met || ClientProgress.taskOpen(n.key, i);
            GuideClientApi.Display look = GuideClientApi.taskDisplay(t.type, t.json(), raw, t.count);
            Component cnt = look == null || look.progress() == null
                    ? Component.literal((met ? t.count : have) + "/" + t.count) : look.progress();
            Component name = look == null || look.name() == null ? ProgressFeedback.taskLine(t) : look.name();
            ItemStack icon = look == null || look.icon().isEmpty() ? t.icon() : look.icon();
            ItemStack hoverItem = t.shown();
            boolean act = open && !met && working && (t.consume || "checkmark".equals(t.type));
            RecipeViewer viewer = RecipeViewer.Holder.get();
            boolean clickable = act || (!hoverItem.isEmpty() && viewer != null);
            int slot = StripGeometry.SLOT;
            boolean inClip = mouseY >= clipTop && mouseY < clipBottom;
            boolean overSlot = inClip && mouseX >= slotX && mouseX < slotX + slot
                    && mouseY >= slotY && mouseY < slotY + slot;
            if (met) {
                Ui.surface(g, slotX, slotY, slot, slot, Ui.R2, Tiles.GREEN_DARK);
                Ui.outline(g, slotX, slotY, slot, slot, Ui.R2, overSlot && clickable ? Ui.SELECTION : Ui.HAIRLINE);
            } else {
                Ui.surface(g, slotX, slotY, slot, slot, Ui.R2, overSlot ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
                Ui.outline(g, slotX, slotY, slot, slot, Ui.R2, overSlot && clickable ? Ui.SELECTION : Ui.HAIRLINE);
            }
            if (!icon.isEmpty()) {
                g.item(icon, iconX, iconY);
            } else if ("checkmark".equals(t.type)) {
                Tiles.icon(g, "tick", slotX + 5, slotY + 5, 11, met ? buttonInk(Tiles.GREEN_DARK) : Ui.MUTED);
            }
            if (t.optional) {
                dashedOutline(g, slotX - 1, slotY - 1, slot + 2, slot + 2, Ui.OPTIONAL_OUTLINE);
            }
            if (!open) {
                g.pose().pushMatrix();
                g.pose().translate(0, 0);
                Tiles.icon(g, "lock", slotX + 13, slotY + 13, 7, Ui.MUTED);
                g.pose().popMatrix();
            }
            if (overSlot) {
                if (!hoverItem.isEmpty()) {
                    host.hover(hoverItem);
                } else {
                    host.hoverTip(List.of(name, cnt));
                }
            }
            int progY = slotY + slot + 2;
            if (met && t.count == 1) {
                Tiles.icon(g, "tick", cellX + (STRIP_TASK_CELL_W - 9) / 2, progY, 9, Tiles.GREEN_TEXT);
            } else {
                String cntText = trim(font, cnt.getString(), STRIP_TASK_CELL_W + STRIP_TASK_CELL_GAP - 2);
                int cntW = Ui.textWidth(font, cntText);
                Ui.text(g, font, cntText, cellX + (STRIP_TASK_CELL_W - cntW) / 2, progY,
                        met ? Tiles.GREEN_TEXT : Ui.MUTED);
            }
            if (stripInside(slotY, slot, clipTop, clipBottom)) {
                if (act) {
                    int taskIndex = i;
                    boolean check = "checkmark".equals(t.type);
                    host.click(slotX, slotY, slot, slot, () -> {
                        ClientProgress.send(check ? "check" : "submit", n.key, taskIndex);
                        ProgressFeedback.click();
                    });
                } else if (!hoverItem.isEmpty() && viewer != null) {
                    ItemStack it = hoverItem;
                    host.click(slotX, slotY, slot, slot, () -> viewer.showRecipes(it));
                }
            }
        }
        int cy = startY + rowsFor(shown, perRow) * STRIP_TASK_CELL_H;
        if (plan.hidden() > 0) {
            Ui.textCenter(g, font, Component.literal("+" + plan.hidden()), x + colW / 2, cy + 2, Ui.DIM);
            cy += 12;
        }
        if (plan.actionIndex() >= 0) {
            ClientModel.Task t = stageTasks.get(plan.actionIndex());
            boolean tick = "checkmark".equals(t.type);
            Component actLabel = Component.translatable(tick
                    ? "screen.kuronami_guide.check" : "screen.kuronami_guide.submit");
            int aw = Math.min(stripActionW(font, actLabel, tick), Math.max(24, colW));
            int by = cy + STRIP_GROUP_GAP;
            if (stripInside(by, BTN, clipTop, clipBottom)) {
                int taskIndex = plan.actionIndex();
                boolean inClip = mouseY >= clipTop && mouseY < clipBottom;
                stripQuiet(g, host, font, actLabel, x + (colW - aw) / 2, by, aw, mouseX, mouseY, inClip, tick, () -> {
                    ClientProgress.send(tick ? "check" : "submit", n.key, taskIndex);
                    ProgressFeedback.click();
                });
            }
        }
    }

    /** The reward column: fixed icons, choice slots, text rewards and the claim, each group centred as a row. */
    private void stripRewardColumn(GuiGraphicsExtractor g, Host host, Font font, ClientModel.Node n, int stage, State state,
                                   boolean skill, StripPlan plan, int x, int colW, int contentTop, int bodyH,
                                   int mouseX, int mouseY, int clipTop, int clipBottom) {
        boolean claim = state == State.CLAIM;
        // rewards off ({@code features.rewards}): no reward rows, but the claim that finishes the quest stays
        boolean showRewards = plan.showRewards();
        boolean needsChoice = showRewards && n.choiceRewardForStage(stage);
        boolean ready = skill || !needsChoice || pick(n.key) >= 0;
        List<ItemStack> rewards = showRewards ? n.rewardsForStage(stage) : List.of();
        List<Integer> rewardIndices = showRewards ? n.rewardIndicesForStage(stage) : List.of();
        List<ItemStack> choice = showRewards ? n.choiceForStage(stage) : List.of();
        int startY = contentTop + Math.max(0, (bodyH - plan.rightContent()) / 2);
        int cy = startY;
        int fixedPerRow = Math.max(1, plan.fixedPerRow());
        int fixedRows = rowsFor(rewards.size(), fixedPerRow);
        int rSlot = STRIP_REWARD_SLOT;
        int rGap = StripGeometry.SLOT_GAP;
        for (int row = 0; row < fixedRows; row++) {
            int rowCount = Math.min(fixedPerRow, rewards.size() - row * fixedPerRow);
            int rowW = rowCount * rSlot + (rowCount - 1) * rGap;
            int rx = x + (colW - rowW) / 2;
            for (int col = 0; col < rowCount; col++) {
                int k = row * fixedPerRow + col;
                ItemStack stack = rewards.get(k);
                int index = k < rewardIndices.size() ? rewardIndices.get(k) : k;
                boolean taken = ClientProgress.rewardClaimed(n.key, index);
                GuideClientApi.Display look = GuideClientApi.rewardDisplay(rewardType(n, stage, k),
                        n.rewardJsonForStage(stage, k));
                ItemStack shown = look == null || look.icon().isEmpty() ? stack : look.icon();
                if (shown.isEmpty()) {
                    continue;
                }
                int slotX = rx + col * STRIP_REWARD_STEP;
                int slotY = cy + row * STRIP_REWARD_STEP;
                boolean canClaim = claim && !skill && !taken && ready;
                boolean inClip = mouseY >= clipTop && mouseY < clipBottom;
                boolean over = inClip && mouseX >= slotX && mouseX < slotX + rSlot
                        && mouseY >= slotY && mouseY < slotY + rSlot;
                Ui.surface(g, slotX, slotY, rSlot, rSlot, Ui.R2, over ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
                Ui.outline(g, slotX, slotY, rSlot, rSlot, Ui.R2, over && canClaim ? Ui.SELECTION : Ui.HAIRLINE);
                g.item(shown, slotX + 3, slotY + 3);
                g.itemDecorations(font, shown, slotX + 3, slotY + 3);
                if (over) {
                    host.hover(shown);
                }
                if (taken) {
                    g.pose().pushMatrix();
                    g.pose().translate(0, 0);
                    Ui.surface(g, slotX, slotY, rSlot, rSlot, Ui.R2, 0x66000000);
                    Tiles.icon(g, "tick", slotX + rSlot - 9, slotY + 2, 7, Tiles.WHITE);
                    g.pose().popMatrix();
                }
                if (canClaim && stripInside(slotY, rSlot, clipTop, clipBottom)) {
                    int pickIndex = index;
                    host.click(slotX, slotY, rSlot, rSlot, () -> {
                        ClientProgress.send("claim_reward", n.key, pickIndex, needsChoice ? pick(n.key) : -1);
                        host.claimed(n.key);
                    });
                }
            }
        }
        cy += StripGeometry.slotRowsHeight(fixedRows, StripGeometry.REWARD_SLOT, StripGeometry.SLOT_GAP);
        int choicePerRow = Math.max(1, plan.choicePerRow());
        int choiceRows = rowsFor(choice.size(), choicePerRow);
        if (choiceRows > 0) {
            if (cy > startY) {
                cy += STRIP_GROUP_GAP;
            }
            int chosen = pick(n.key);
            int cSlot = STRIP_CHOICE_SLOT;
            for (int row = 0; row < choiceRows; row++) {
                int rowCount = Math.min(choicePerRow, choice.size() - row * choicePerRow);
                int rowW = rowCount * cSlot + (rowCount - 1) * rGap;
                int sx = x + (colW - rowW) / 2;
                int sy = cy + row * STRIP_CHOICE_STEP;
                for (int col = 0; col < rowCount; col++) {
                    int k = row * choicePerRow + col;
                    ItemStack stack = choice.get(k);
                    int slotX = sx + col * STRIP_CHOICE_STEP;
                    boolean selected = k == chosen;
                    boolean inClip = mouseY >= clipTop && mouseY < clipBottom;
                    boolean over = inClip && mouseX >= slotX && mouseX < slotX + cSlot
                            && mouseY >= sy && mouseY < sy + cSlot;
                    Ui.surface(g, slotX, sy, cSlot, cSlot, Ui.R2, (over || selected) ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
                    Ui.outline(g, slotX, sy, cSlot, cSlot, Ui.R2,
                            selected ? Ui.SELECTION : Ui.DIM);
                    g.item(stack, slotX + 3, sy + 3);
                    g.itemDecorations(font, stack, slotX + 3, sy + 3);
                    if (over) {
                        host.hover(stack);
                    }
                    if (claim && stripInside(sy, cSlot, clipTop, clipBottom)) {
                        int choiceIndex = k;
                        host.click(slotX, sy, cSlot, cSlot, () -> {
                            picks.put(n.key, choiceIndex);
                            ProgressFeedback.click();
                        });
                    }
                }
            }
            cy += StripGeometry.slotRowsHeight(choiceRows, StripGeometry.CHOICE_SLOT, StripGeometry.SLOT_GAP);
        }
        if (showRewards && plan.textLines() > 0) {
            if (cy > startY) {
                cy += STRIP_GROUP_GAP;
            }
            for (Component rewardName : rewardNames(n, stage)) {
                String s = trim(font, rewardName.getString(), colW);
                Ui.text(g, font, s, x + (colW - Ui.textWidth(font, s)) / 2, cy, Ui.TEXT);
                cy += 12;
            }
            for (String line : n.rewardLinesForStage(stage)) {
                String s = trim(font, line, colW);
                Ui.text(g, font, s, x + (colW - Ui.textWidth(font, s)) / 2, cy, Ui.TEXT);
                cy += 12;
            }
        }
        if (claim) {
            if (cy > startY) {
                cy += STRIP_GROUP_GAP;
            }
            Component action = skill
                    ? n.cost > 0 ? Component.translatable("screen.kuronami_guide.unlock_cost", n.cost)
                    : Component.translatable("screen.kuronami_guide.unlock")
                    : Component.translatable("screen.kuronami_guide.claim");
            int aw = Math.min(stripActionW(font, action), Math.max(24, colW));
            int fill = skill ? Ui.ACCENT : Ui.BADGE;
            int ink = skill ? buttonInk(fill) : Ui.BADGE_TEXT;
            if (stripInside(cy, BTN, clipTop, clipBottom)) {
                boolean inClip = mouseY >= clipTop && mouseY < clipBottom;
                stripPrimary(g, host, font, action, x + (colW - aw) / 2, cy, aw,
                        fill, ink, ready, mouseX, mouseY, inClip,
                        () -> claim(host, n, skill, needsChoice));
            }
        }
    }

    /** Dark or light ink over a filled accent button, whichever clears WCAG contrast better (works with custom accents). */
    private static int buttonInk(int fill) {
        return TextContrast.contrast(0xFF141518, fill) >= TextContrast.contrast(0xFFFFFFFF, fill)
                ? 0xFF141518 : 0xFFFFFFFF;
    }

    /**
     * A finished quest's centred row: the green tick and the word, with the cooldown clock, the repeat count and
     * any team mark beside them, the whole group centred in the strip.
     */
    private void stripDone(GuiGraphicsExtractor g, Font font, ClientModel.Node n, int x, int y, int w) {
        int ly = y + (STRIP_DONE_H - 8) / 2;
        Component done = Component.translatable("screen.kuronami_guide.band.state.done");
        Component clock = cooldown(n.key);
        Component times = null;
        if (n.repeatable) {
            int completions = ClientProgress.completions(n.key);
            if (completions >= 1) {
                times = Component.translatable("screen.kuronami_guide.times_done", completions);
            }
        }
        TeamStatus.Mark mark = TeamStatus.mark(ClientTeam.view().inTeam(), State.DONE, ClientProgress.progress(), n.key);
        Component team = mark == TeamStatus.Mark.NONE ? null : teamMarkLabel(mark);
        int total = 11 + 5 + Ui.textWidth(font, done)
                + (clock != null ? 8 + Ui.textWidth(font, clock) : 0)
                + (times != null ? 8 + Ui.textWidth(font, times) : 0)
                + (team != null ? 8 + Ui.textWidth(font, team) : 0);
        int cx = x + Math.max(0, (w - total) / 2);
        Tiles.icon(g, "tick", cx, y + (STRIP_DONE_H - 11) / 2, 11, Tiles.GREEN_TEXT);
        Ui.text(g, font, done, cx + 16, ly, Tiles.GREEN_TEXT);
        cx += 16 + Ui.textWidth(font, done);
        if (clock != null) {
            cx += 8;
            Ui.text(g, font, clock, cx, ly, Ui.DIM);
            cx += Ui.textWidth(font, clock);
        }
        if (times != null) {
            cx += 8;
            Ui.text(g, font, times, cx, ly, Ui.DIM);
            cx += Ui.textWidth(font, times);
        }
        if (team != null) {
            cx += 8;
            Ui.text(g, font, team, cx, ly, teamMarkColor(mark));
        }
    }

    /** The time until the next round opens at the right of a settled strip, or null when no round is waiting. */
    private static Component cooldown(String key) {
        String clock = GuideClientView.countdown(ClientProgress.view().resetAtMs(key), System.currentTimeMillis());
        return clock.isEmpty() ? null : Component.literal(clock);
    }

    /** A locked quest: the lock, "needs" and the first prerequisite as a link that opens its page. */
    private void stripLocked(GuiGraphicsExtractor g, Host host, Font font, ClientModel m, ClientModel.Node n, int stage,
                             int x, int y, int w, boolean details, int mouseX, int mouseY, int clipTop,
                             int clipBottom) {
        int padX = stripPadX();
        int sx = x + padX;
        int right = x + w - padX;
        int ly = y + (STRIP_H - 8) / 2;
        Component clock = cooldown(n.key);
        if (clock != null) {
            Ui.textRight(g, font, clock, right, ly, Ui.DIM);
            right -= Ui.textWidth(font, clock) + 8;
        }
        Tiles.icon(g, "lock", sx + 2, y + (STRIP_H - 10) / 2, 10, Ui.MUTED);
        if (!details) {
            Ui.text(g, font, trim(font, n.title.getString(), right - (sx + 16)), sx + 16, ly, Ui.MUTED);
            return;
        }
        List<String> missing = missingRequirements(m, n);
        if (missing.isEmpty()) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.band.state.locked"), sx + 16, ly,
                    Ui.MUTED);
            return;
        }
        String first = missing.get(0);
        ClientModel.Node req = m.nodesByKey.get(first);
        boolean named = req != null && namedRequirement(m, first);
        Component needs = Component.translatable("screen.kuronami_guide.needs");
        Ui.text(g, font, needs, sx + 16, ly, Ui.MUTED);
        int tx = sx + 16 + Ui.textWidth(font, needs) + 6;
        String more = missing.size() > 1
                ? Component.translatable("screen.kuronami_guide.band.more", missing.size() - 1).getString() : "";
        int moreW = more.isEmpty() ? 0 : Ui.textWidth(font, more) + 6;
        int chevW = named ? 13 : 0;
        String title = named ? req.title.getString() : "???";
        boolean inClip = mouseY >= clipTop && mouseY < clipBottom;
        boolean overLink = inClip && named && mouseX >= sx && mouseX < right
                && mouseY >= y && mouseY < y + STRIP_H;
        if (named && !req.icon.isEmpty()) {
            g.item(req.icon, tx, y + (STRIP_H - 16) / 2);
            tx += 20;
        }
        int room = right - tx - moreW - chevW;
        String shown = trim(font, title, Math.max(0, room));
        Ui.text(g, font, shown, tx, ly, named ? (overLink ? Ui.BRIGHT : Ui.ACCENT) : Ui.DIM);
        int end = tx + Ui.textWidth(font, shown);
        if (!more.isEmpty()) {
            Ui.text(g, font, more, end + 6, ly, Ui.DIM);
            end += moreW;
        }
        if (named) {
            Tiles.icon(g, "chevron_right", end + 4, y + (STRIP_H - 8) / 2, 8, overLink ? Ui.BRIGHT : Ui.ACCENT);
        }
        if (named && stripInside(y, STRIP_H, clipTop, clipBottom)) {
            host.click(sx, y, right - sx, STRIP_H, () -> host.goTo(first));
        }
    }

    /** A quiet 18px action: the overlay, a hairline and, for a check, a tick in front of the label. */
    private static void stripQuiet(GuiGraphicsExtractor g, Host host, Font font, Component label, int x, int y, int w,
                                   int mouseX, int mouseY, boolean inClip, boolean tick, Runnable run) {
        boolean hover = inClip && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        Ui.surface(g, x, y, w, BTN, Ui.R2, hover ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
        Ui.outline(g, x, y, w, BTN, Ui.R2, Ui.HAIRLINE);
        int cx = x + w / 2;
        int labelRoom = Math.max(0, w - 8 - (tick ? TICK_ROOM : 0));
        if (tick) {
            Tiles.icon(g, "tick", x + 5, y + (BTN - TICK) / 2f, TICK, hover ? Ui.BRIGHT : Ui.TEXT);
            cx = x + (w + TICK_ROOM) / 2;
        }
        Ui.textCenter(g, font, trim(font, label.getString(), labelRoom), cx, y + (BTN - 8) / 2, Ui.TEXT);
        host.click(x, y, w, BTN, run);
    }

    /** A filled 18px action: a gold claim or an accent unlock, with no outline. */
    private static void stripPrimary(GuiGraphicsExtractor g, Host host, Font font, Component label, int x, int y, int w,
                                     int fill, int textColor, boolean enabled, int mouseX, int mouseY, boolean inClip,
                                     Runnable run) {
        boolean hover = enabled && inClip && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        Ui.surface(g, x, y, w, BTN, Ui.R2, enabled ? (hover ? lerp(fill, 0xFFFFFFFF, 0.2f) : fill) : Ui.DISABLED);
        Ui.textCenter(g, font, trim(font, label.getString(), Math.max(0, w - 8)), x + w / 2, y + (BTN - 8) / 2,
                enabled ? textColor : Ui.DIM);
        if (enabled) {
            host.click(x, y, w, BTN, run);
        }
    }

    private static int stripActionW(Font font, Component label) {
        return stripActionW(font, label, false);
    }

    private static int stripActionW(Font font, Component label, boolean tick) {
        return Ui.textWidth(font, label) + 20 + (tick ? TICK_ROOM : 0);
    }

    /** The width of a quiet task action: the label's padding plus the tick when the task is a check. */
    private static int actionWidth(Font font, Component label, boolean tick) {
        return Ui.textWidth(font, label) + 2 * Ui.S2 + (tick ? TICK_ROOM : 0);
    }

    private static boolean stripInside(int y, int h, int clipTop, int clipBottom) {
        return y + h > clipTop && y < clipBottom;
    }

    private void claim(Host host, ClientModel.Node n, boolean skill, boolean needsChoice) {
        if (skill) {
            ClientProgress.send("take", n.key, 0);
        } else {
            ClientProgress.send("claim", n.key, needsChoice ? pick(n.key) : -1);
            picks.remove(n.key);
        }
        host.claimed(n.key);
    }

    // ------------------------------------------------------------------ parts

    /** The state on the left; the team mark and the repeat count on the right. */
    private int header(GuiGraphicsExtractor g, Font font, ClientModel.Node n, State state, boolean skill, int x, int y, int w) {
        int color = stateColor(state);
        g.fill(x, y + 2, x + 4, y + 6, color);
        Ui.text(g, font, stateLabel(state, skill), x + 8, y, color);
        int right = x + w;
        if (n.repeatable) {
            int done = ClientProgress.completions(n.key);
            if (done >= 1) {
                Component times = Component.translatable("screen.kuronami_guide.times_done", done);
                Ui.textRight(g, font, times, right, y, Ui.DIM);
                right -= Ui.textWidth(font, times) + Ui.S2;
            }
        }
        TeamStatus.Mark mark = TeamStatus.mark(ClientTeam.view().inTeam(), state, ClientProgress.progress(), n.key);
        if (mark != TeamStatus.Mark.NONE) {
            Component label = teamMarkLabel(mark);
            Ui.textRight(g, font, label, right, y, teamMarkColor(mark));
        }
        return y + 12;
    }

    /** The first requirement still missing, and how many more there are; the row opens it. */
    private int requirement(GuiGraphicsExtractor g, Host host, Font font, ClientModel m, ClientModel.Node n, ClientModel.Chapter ch,
                            int x, int y, int w, int clipTop, int clipBottom) {
        List<String> missing = missingRequirements(m, n);
        if (missing.isEmpty()) {
            return y;
        }
        y += 2;
        String first = missing.get(0);
        ClientModel.Node req = m.nodesByKey.get(first);
        boolean named = req != null && namedRequirement(m, first);
        if (named) {
            Tiles.tile(g, req.shape, x, y, 16, ClientProgress.look(first), ClientProgress.fraction(first),
                    ClientProgress.glyphFor(req), 1, false, first);
        } else {
            Tiles.tile(g, "square", x, y, 16, State.LOCKED, 0, ItemStack.EMPTY, false);
        }
        g.pose().pushMatrix();
        g.pose().translate(0, 0);
        Component needs = Component.translatable("screen.kuronami_guide.needs");
        Ui.text(g, font, needs, x + 22, y + 4, Ui.DIM);
        int tx = x + 22 + Ui.textWidth(font, needs) + Ui.S2;
        String more = missing.size() > 1
                ? Component.translatable("screen.kuronami_guide.band.more", missing.size() - 1).getString() : "";
        int moreW = more.isEmpty() ? 0 : Ui.textWidth(font, more) + Ui.S2;
        String title = named ? req.title.getString() : "???";
        Ui.text(g, font, trim(font, title, x + w - tx - moreW), tx, y + 4, Ui.TEXT);
        if (!more.isEmpty()) {
            Ui.textRight(g, font, more, x + w, y + 4, Ui.DIM);
        }
        g.pose().popMatrix();
        if (named && y + 18 > clipTop && y < clipBottom) {
            host.click(x, y, w, 18, () -> host.goTo(first));
        }
        return y + ROW;
    }

    private int tasks(GuiGraphicsExtractor g, Host host, Font font, ClientModel.Node n, State state, int x, int y, int w,
                      int mouseX, int mouseY, int maxTasks, int clipTop, int clipBottom) {
        PlayerProgress p = ClientProgress.progress();
        boolean working = state == State.OPEN || state == State.PROGRESS;
        int shown = 0;
        int hidden = 0;
        for (int i = 0; i < n.tasks.size(); i++) {
            ClientModel.Task t = n.tasks.get(i);
            if (t.skipped) {
                // kept for a mod that is not here: the server does not count it, so the row is not drawn
                continue;
            }
            if (shown >= maxTasks) {
                hidden++;
                continue;
            }
            shown++;
            long raw = p.task(n.key, i);
            long have = Math.min(raw, t.count);
            boolean met = have >= t.count || state == State.DONE || state == State.CLAIM;
            boolean open = met || ClientProgress.taskOpen(n.key, i);
            // a registered type may say how its row looks (api/client); without one the row is the built-in one
            GuideClientApi.Display look = GuideClientApi.taskDisplay(t.type, t.json(), raw, t.count);
            ItemStack shownItem = t.shown();
            if (!shownItem.isEmpty() && mouseX >= x && mouseX < x + 16 && mouseY >= y + 2 && mouseY < y + 18) {
                host.hover(shownItem);
                RecipeViewer viewer = RecipeViewer.Holder.get();
                if (viewer != null && y + ROW > clipTop && y < clipBottom) {
                    ItemStack it = shownItem;
                    host.click(x, y + 2, 16, 16, () -> viewer.showRecipes(it));
                }
            }
            ItemStack taskIcon = look == null || look.icon().isEmpty() ? t.icon() : look.icon();
            if (!taskIcon.isEmpty()) {
                g.item(taskIcon, x, y + 2);
            } else if (t.type.equals("checkmark")) {
                Tiles.icon(g, "tick", x + 3, y + 5, 11, met ? Tiles.GREEN_TEXT : Ui.MUTED);
            }
            if (t.optional) {
                // optional tasks: the same broken outline as optional quests on the map
                dashedOutline(g, x - 1, y + 1, 18, 18, Ui.OPTIONAL_OUTLINE);
            }
            g.pose().pushMatrix();
            g.pose().translate(0, 0);
            if (!open) {
                // a task waiting for the one before it (require_sequential_tasks): the lock mark says why it is dim
                Tiles.icon(g, "lock", x + 9, y + 9, 7, Ui.MUTED);
            }
            Component cnt = look == null || look.progress() == null
                    ? Component.literal((met ? t.count : have) + "/" + t.count) : look.progress();
            int right = x + w;
            if (open && !met && working && (t.consume || t.type.equals("checkmark")) && y + ROW > clipTop && y < clipBottom) {
                Component label = Component.translatable(t.type.equals("checkmark")
                        ? "screen.kuronami_guide.check" : "screen.kuronami_guide.submit");
                boolean tick = t.type.equals("checkmark");
                int bw = actionWidth(font, label, tick);
                int index = i;
                button(g, host, font, label, right - bw, y + 1, bw, 0, true, tick, mouseX, mouseY, () -> {
                    ClientProgress.send(t.type.equals("checkmark") ? "check" : "submit", n.key, index);
                    ProgressFeedback.click();
                });
                right -= bw + Ui.S1;
            }
            float bump = Motion.progress(Motion.SUBMITTED, n.key + "#" + i, 200);
            if (bump >= 0) {
                // hand-in: the count turns green and bumps (200ms)
                float k = 1 + 0.35f * (1 - bump);
                g.pose().pushMatrix();
                g.pose().translate(right - Ui.textWidth(font, cnt) / 2f, y + 10);
                g.pose().scale(k, k);
                Ui.text(g, font, cnt, -Ui.textWidth(font, cnt) / 2, -4, Tiles.GREEN_TEXT);
                g.pose().popMatrix();
            } else {
                Ui.textRight(g, font, cnt, right, y + 6, met ? Tiles.GREEN_TEXT : Ui.DIM);
            }
            Component taskLabel = look == null || look.name() == null ? ProgressFeedback.taskLine(t) : look.name();
            Ui.text(g, font, trim(font, taskLabel.getString(), right - Ui.textWidth(font, cnt) - x - 26),
                    x + 20, y + 6, met || t.optional || !open ? Ui.DIM : Ui.TEXT);
            g.pose().popMatrix();
            y += ROW;
        }
        if (hidden > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_guide.band.more", hidden), x + 20, y + 2, Ui.DIM);
            y += 12;
        }
        return y;
    }

    /** Rewards, the reward to pick, and the claim (or a skill's unlock) at the row's right end. */
    private void rewards(GuiGraphicsExtractor g, Host host, Font font, ClientModel.Node n, State state, boolean skill,
                         int x, int y, int w, int mouseX, int mouseY, int clipTop, int clipBottom,
                         boolean showRewards) {
        // rewards off ({@code features.rewards}): no reward rows, but the claim that finishes the quest stays
        boolean anyReward = showRewards && (!n.rewards.isEmpty() || !n.choice.isEmpty() || !n.rewardLines.isEmpty());
        boolean needsChoice = showRewards && n.needsChoice();
        boolean claim = state == State.CLAIM;
        if (!anyReward && !claim) {
            return;
        }
        y += 2;
        Component action = null;
        int accent = 0;
        if (claim) {
            if (skill) {
                action = n.cost > 0 ? Component.translatable("screen.kuronami_guide.unlock_cost", n.cost)
                        : Component.translatable("screen.kuronami_guide.unlock");
                accent = Ui.ACCENT;
            } else {
                action = Component.translatable("screen.kuronami_guide.claim");
                accent = Tiles.GOLD;
            }
        }
        int actionW = action == null ? 0 : Ui.textWidth(font, action) + 2 * Ui.S2;
        int slotsRight = x + w - (actionW > 0 ? actionW + Ui.S2 : 0);
        int pick = pick(n.key);
        int rx = x;
        int ry = y;
        for (int i = 0; showRewards && i < n.rewards.size(); i++) {
            if (rx + SLOT > slotsRight) {
                break;
            }
            ItemStack r = n.rewards.get(i);
            int index = i < n.rewardIndices.size() ? n.rewardIndices.get(i) : i;
            boolean taken = ClientProgress.rewardClaimed(n.key, index);
            GuideClientApi.Display look = GuideClientApi.rewardDisplay(rewardType(n, i), n.rewardJson(i));
            slot(g, host, font, look == null || look.icon().isEmpty() ? r : look.icon(), rx, ry, false, taken, mouseX, mouseY);
            boolean canTake = claim && !skill && !taken && (!needsChoice || pick >= 0);
            if (canTake && ry + SLOT > clipTop && ry < clipBottom) {
                // one reward at a time, as before: the slot itself takes it
                host.click(rx, ry, SLOT, SLOT, () -> {
                    ClientProgress.send("claim_reward", n.key, index, needsChoice ? pick(n.key) : -1);
                    host.claimed(n.key);
                });
            }
            rx += SLOT + 4;
        }
        if (showRewards && !n.choice.isEmpty()) {
            if (!n.rewards.isEmpty()) {
                // a thin gap tells the fixed rewards from the ones to pick from
                rx += 4;
                g.fill(rx - 5, ry + 4, rx - 4, ry + SLOT - 4, Ui.HAIRLINE);
            }
            for (int i = 0; i < n.choice.size(); i++) {
                if (rx + SLOT > slotsRight) {
                    break;
                }
                int index = i;
                slot(g, host, font, n.choice.get(i), rx, ry, index == pick, false, mouseX, mouseY);
                if (claim && ry + SLOT > clipTop && ry < clipBottom) {
                    host.click(rx, ry, SLOT, SLOT, () -> {
                        picks.put(n.key, index);
                        ProgressFeedback.click();
                    });
                }
                rx += SLOT + 4;
            }
        }
        if (action != null && ry + SLOT > clipTop && ry < clipBottom) {
            boolean ready = skill || !needsChoice || pick >= 0;
            Component a = action;
            button(g, host, font, a, x + w - actionW, ry + (SLOT - BTN) / 2, actionW, accent, ready, mouseX, mouseY, () -> {
                if (skill) {
                    ClientProgress.send("take", n.key, 0);
                } else {
                    ClientProgress.send("claim", n.key, needsChoice ? pick : -1);
                    picks.remove(n.key);
                }
                host.claimed(n.key);
            });
        }
        boolean row = (showRewards && (!n.rewards.isEmpty() || !n.choice.isEmpty())) || claim;
        int ly = row ? ry + SLOT + 2 : ry;
        if (showRewards) {
            for (Component name : rewardNames(n)) {
                Ui.text(g, font, trim(font, name.getString(), w), x, ly, Ui.TEXT);
                ly += 10;
            }
            for (String line : n.rewardLines) {
                Ui.text(g, font, trim(font, line, w), x, ly, Ui.TEXT);
                ly += 10;
            }
        }
    }

    // ------------------------------------------------------------------ sizes

    private int measure(Font font, ClientModel m, ClientModel.Node n, State state, boolean skill, boolean details,
                        int w, int maxTasks, boolean requirements) {
        int h = PAD + 12;
        if (details) {
            if (requirements && state == State.LOCKED && !missingRequirements(m, n).isEmpty()) {
                h += 2 + ROW;
            }
            if (!skill) {
                int rows = 0;
                int hidden = 0;
                for (ClientModel.Task t : n.tasks) {
                    if (t.skipped) {
                        continue;
                    }
                    if (rows < maxTasks) {
                        rows++;
                    } else {
                        hidden++;
                    }
                }
                h += rows * ROW + (hidden > 0 ? 12 : 0);
            }
            boolean showRewards = rewardsAllowed(m.featuresForNode(n.key));
            boolean slots = showRewards && (!n.rewards.isEmpty() || !n.choice.isEmpty());
            boolean claim = state == State.CLAIM;
            if (slots || claim) {
                h += 2 + SLOT + 2;
            } else if (showRewards && !n.rewardLines.isEmpty()) {
                h += 2;
            }
            if (showRewards) {
                h += (rewardNames(n).size() + n.rewardLines.size()) * (10);
            }
        }
        return h + PAD - 2;
    }

    // ------------------------------------------------------------------ helpers

    /** Names a registered reward type gives its slots (api/client); built-in rewards are named by their tooltip. */
    private static List<Component> rewardNames(ClientModel.Node n) {
        List<Component> names = new java.util.ArrayList<>();
        for (int i = 0; i < n.rewards.size(); i++) {
            GuideClientApi.Display look = GuideClientApi.rewardDisplay(rewardType(n, i), n.rewardJson(i));
            if (look != null && look.name() != null) {
                names.add(look.name());
            }
        }
        return names;
    }

    /** The same names for the strip's stage; a later stage has no reward JSON, so its slots stay unnamed. */
    private static List<Component> rewardNames(ClientModel.Node n, int stage) {
        List<Component> names = new java.util.ArrayList<>();
        List<ItemStack> rewards = n.rewardsForStage(stage);
        for (int i = 0; i < rewards.size(); i++) {
            GuideClientApi.Display look = GuideClientApi.rewardDisplay(rewardType(n, stage, i),
                    n.rewardJsonForStage(stage, i));
            if (look != null && look.name() != null) {
                names.add(look.name());
            }
        }
        return names;
    }

    /** The registered type of a stage's reward slot. */
    private static String rewardType(ClientModel.Node n, int stage, int index) {
        com.google.gson.JsonObject json = n.rewardJsonForStage(stage, index);
        if (json == null || !json.has("type")) {
            return "";
        }
        return json.get("type").getAsString();
    }

    private static List<String> missingRequirements(ClientModel m, ClientModel.Node n) {
        return n.requireKeys.stream()
                .filter(r -> m.nodesByKey.containsKey(r))
                .filter(r -> ClientProgress.state(r) != State.DONE && ClientProgress.state(r) != State.CLAIM)
                .toList();
    }

    private static boolean namedRequirement(ClientModel m, String key) {
        ClientModel.Chapter c = m.chapterOf.get(key);
        return ClientProgress.visible(key) && !(c != null && ClientProgress.chapterHidden(c.id));
    }

    static Component stateLabel(State state, boolean skill) {
        String k = switch (state) {
            case LOCKED -> "locked";
            case OPEN -> skill ? "skill_open" : "open";
            case PROGRESS -> "progress";
            case CLAIM -> skill ? "skill_claim" : "claim";
            case DONE -> "done";
            case EXCLUDED -> "excluded";
        };
        return Component.translatable("screen.kuronami_guide.band.state." + k);
    }

    static int stateColor(State state) {
        return switch (state) {
            case LOCKED, EXCLUDED -> Ui.DIM;
            case OPEN -> Ui.TEXT;
            case PROGRESS -> Ui.ACCENT;
            case CLAIM -> Tiles.GOLD;
            case DONE -> Tiles.GREEN_TEXT;
        };
    }

    static Component teamMarkLabel(TeamStatus.Mark mark) {
        return switch (mark) {
            case REWARDS_WAITING -> Component.translatable("screen.kuronami_guide.team.rewards_waiting");
            case YOU_CLAIMED -> Component.translatable("screen.kuronami_guide.team.you_claimed");
            case TEAM_CLAIMED -> Component.translatable("screen.kuronami_guide.team.team_claimed");
            case TEAM_COMPLETED -> Component.translatable("screen.kuronami_guide.team.completed");
            case NONE -> Component.empty();
        };
    }

    static int teamMarkColor(TeamStatus.Mark mark) {
        return switch (mark) {
            case REWARDS_WAITING -> Tiles.GOLD;
            case YOU_CLAIMED, TEAM_COMPLETED -> Tiles.GREEN_TEXT;
            case TEAM_CLAIMED, NONE -> Ui.DIM;
        };
    }

    // the registered type of a reward slot, used to let a mod replace its icon and name (api/client)
    private static String rewardType(ClientModel.Node n, int index) {
        com.google.gson.JsonObject json = n.rewardJson(index);
        if (json == null || !json.has("type")) {
            return "";
        }
        return json.get("type").getAsString();
    }

    private static void slot(GuiGraphicsExtractor g, Host host, Font font, ItemStack r, int x, int y, boolean picked, boolean taken,
                             int mouseX, int mouseY) {
        if (mouseX >= x && mouseX < x + SLOT && mouseY >= y && mouseY < y + SLOT) {
            host.hover(r);
        }
        Ui.surface(g, x, y, SLOT, SLOT, Ui.R2, picked ? Ui.OVERLAY_3 : Ui.OVERLAY_1);
        if (picked) {
            Ui.outline(g, x, y, SLOT, SLOT, Ui.R2, Ui.SELECTION);
        }
        g.item(r, x + 3, y + 3);
        g.itemDecorations(font, r, x + 3, y + 3);
        if (taken) {
            // dimmed with a tick: this reward is already in the player's hands
            g.pose().pushMatrix();
            g.pose().translate(0, 0);
            Ui.surface(g, x, y, SLOT, SLOT, Ui.R2, 0x99000000);
            Tiles.icon(g, "tick", x + 13, y + 13, 9, Tiles.GREEN_TEXT);
            g.pose().popMatrix();
        }
    }

    /** The book's flat button at the band's height: gold for a claim, the accent for an unlock, quiet otherwise. */
    static void button(GuiGraphicsExtractor g, Host host, Font font, Component label, int x, int y, int w, int accent,
                       boolean enabled, int mouseX, int mouseY, Runnable run) {
        button(g, host, font, label, x, y, w, accent, enabled, false, mouseX, mouseY, run);
    }

    /** The same button with a tick in front of the label, for the check a checkmark task asks for. */
    static void button(GuiGraphicsExtractor g, Host host, Font font, Component label, int x, int y, int w, int accent,
                       boolean enabled, boolean tick, int mouseX, int mouseY, Runnable run) {
        boolean primary = accent != 0;
        boolean hover = enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        if (primary) {
            Ui.surface(g, x, y, w, BTN, Ui.R2, enabled ? (hover ? lerp(accent, 0xFFFFFFFF, 0.25f) : accent) : Ui.DISABLED);
        } else {
            Ui.surface(g, x, y, w, BTN, Ui.R2, enabled ? (hover ? Ui.OVERLAY_2 : Ui.OVERLAY_1) : Ui.DISABLED);
            Ui.outline(g, x, y, w, BTN, Ui.R2, Ui.HAIRLINE);
        }
        int cx = x + w / 2;
        if (tick) {
            int color = !enabled ? Ui.DIM : primary ? Tiles.INK : hover ? Ui.BRIGHT : Ui.TEXT;
            Tiles.icon(g, "tick", x + 5, y + (BTN - TICK) / 2f, TICK, color);
            cx = x + (w + TICK_ROOM) / 2;
        }
        Ui.textCenter(g, font, label, cx, y + (BTN - 8) / 2,
                !enabled ? Ui.DIM : accent == Ui.ACCENT ? Ui.BRIGHT : primary ? Tiles.INK : Ui.TEXT);
        if (enabled) {
            host.click(x, y, w, BTN, run);
        }
    }

    static String trim(Font font, String s, int w) {
        if (Ui.textWidth(font, s) <= w) {
            return s;
        }
        int room = Ui.textRoom(w);
        return font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
    }

    private static void dashedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int argb) {
        for (int i = 0; i < w; i += 4) {
            g.fill(x + i, y, x + Math.min(i + 2, w), y + 1, argb);
            g.fill(x + i, y + h - 1, x + Math.min(i + 2, w), y + h, argb);
        }
        for (int i = 0; i < h; i += 4) {
            g.fill(x, y + i, x + 1, y + Math.min(i + 2, h), argb);
            g.fill(x + w - 1, y + i, x + w, y + Math.min(i + 2, h), argb);
        }
    }

    private static int lerp(int a, int b, float t) {
        int r = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 255;
            int cb = (b >>> shift) & 255;
            r |= ((int) (ca + (cb - ca) * t) & 255) << shift;
        }
        return r;
    }
}
