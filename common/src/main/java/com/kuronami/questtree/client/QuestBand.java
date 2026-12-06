package com.kuronami.questtree.client;

import com.kuronami.questtree.api.client.QuestTreeClientApi;
import com.kuronami.questtree.progress.PlayerProgress;
import com.kuronami.questtree.progress.ProgressRules.State;
import com.kuronami.questtree.team.TeamStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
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

        /** Opens another item (a requirement). */
        void goTo(String key);

        /** Called after a claim was sent, so the screen can play its claim feedback. */
        default void claimed(String key) {
        }
    }

    static final int BTN = 18;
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

    int pick(String key) {
        return picks.getOrDefault(key, -1);
    }

    /**
     * Draws the band and returns the y under it. {@code maxTasks} caps the task rows (the rest is a count);
     * {@code requirements}: whether the band shows the first missing requirement while locked (the card lists them
     * all itself). Clicks are only registered between {@code clipTop} and {@code clipBottom}.
     */
    int render(GuiGraphics g, Host host, ClientModel m, ClientModel.Node n, int x, int y, int w, int mouseX, int mouseY,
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
        rewards(g, host, font, n, state, skill, ix, cy, iw, mouseX, mouseY, clipTop, clipBottom);
        return y + height;
    }

    static final int LINE = 26;

    /**
     * The band as one line under a page's title (layout A, the player 2026-12-03): the page is for reading, so the
     * quest is a single row of tasks, rewards and the claim. The state word shows only when there is no button to
     * say it. Text rewards (reward lines, named reward types) follow under the row. Returns the y under it.
     */
    int renderLine(GuiGraphics g, Host host, ClientModel m, ClientModel.Node n, int x, int y, int w, int mouseX,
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
        if (details) {
            right = lineRewards(g, host, font, n, state, skill, x + w / 2, right, y + (LINE - SLOT) / 2, mouseX, mouseY,
                    live);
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
                Component needs = Component.translatable("screen.kuronami_quest_tree.needs");
                Ui.text(g, font, needs, lx, ty, Ui.DIM);
                int tx = lx + Ui.textWidth(font, needs) + Ui.S2;
                String more = missing.size() > 1
                        ? Component.translatable("screen.kuronami_quest_tree.band.more", missing.size() - 1).getString() : "";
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
        if (details) {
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
    private void lineTasks(GuiGraphics g, Host host, Font font, ClientModel.Node n, State state, int x, int iy, int right,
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
            QuestTreeClientApi.Display look = QuestTreeClientApi.taskDisplay(t.type, t.json(), raw, t.count);
            Component cnt = look == null || look.progress() == null
                    ? Component.literal((met ? t.count : have) + "/" + t.count) : look.progress();
            Component name = look == null || look.name() == null ? ProgressFeedback.taskLine(t) : look.name();
            boolean act = open && !met && working && (t.consume || t.type.equals("checkmark"));
            Component actLabel = Component.translatable(t.type.equals("checkmark")
                    ? "screen.kuronami_quest_tree.check" : "screen.kuronami_quest_tree.submit");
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
                g.renderItem(icon, cx, iy);
            } else if (t.type.equals("checkmark")) {
                Tiles.icon(g, "tick", cx + 3, iy + 3, 11, met ? Tiles.GREEN_TEXT : Ui.MUTED);
            }
            ItemStack hoverItem = t.shown();
            if (!hoverItem.isEmpty() && mouseX >= cx && mouseX < cx + 16 && mouseY >= iy && mouseY < iy + 16) {
                host.hover(hoverItem);
            }
            g.pose().pushPose();
            g.pose().translate(0, 0, Tiles.OVERLAY_Z);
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
            g.pose().popPose();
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
    private int lineRewards(GuiGraphics g, Host host, Font font, ClientModel.Node n, State state, boolean skill,
                            int limit, int right, int sy, int mouseX, int mouseY, boolean live) {
        boolean claim = state == State.CLAIM;
        if (claim) {
            Component action;
            int accent;
            if (skill) {
                action = n.cost > 0 ? Component.translatable("screen.kuronami_quest_tree.unlock_cost", n.cost)
                        : Component.translatable("screen.kuronami_quest_tree.unlock");
                accent = Ui.ACCENT;
            } else {
                action = Component.translatable("screen.kuronami_quest_tree.claim");
                accent = Tiles.GOLD;
            }
            int aw = Ui.textWidth(font, action) + 2 * Ui.S2;
            int pick = pick(n.key);
            boolean ready = skill || !n.needsChoice() || pick >= 0;
            if (live) {
                button(g, host, font, action, right - aw, sy + (SLOT - BTN) / 2, aw, accent, ready, mouseX, mouseY, () -> {
                    if (skill) {
                        ClientProgress.send("take", n.key, 0);
                    } else {
                        ClientProgress.send("claim", n.key, n.needsChoice() ? pick : -1);
                        picks.remove(n.key);
                    }
                    host.claimed(n.key);
                });
            }
            right -= aw + Ui.S2;
        }
        int count = n.rewards.size() + n.choice.size();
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
                QuestTreeClientApi.Display look = QuestTreeClientApi.rewardDisplay(rewardType(n, k), n.rewardJson(k));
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
     * resource pack sets {@link Ui#PAGE_STRIP}. A single task stays one compact row; several tasks or a pick-one
     * reward unfold in place. Fixed rewards are bare item icons; choice rewards sit in thin neutral slot outlines.
     */
    static final int STRIP_H = 22;
    static final int STRIP_DONE_H = 18;
    static final int STRIP_PAD_Y = 2;
    static final int STRIP_ROW = 20;
    static final int STRIP_ICON = 16;
    static final int STRIP_MAX_TASKS = 6;
    /** A small caption row that names the task list or the reward row under it. */
    static final int STRIP_LABEL_H = 12;

    private static int stripPadX() {
        return (Ui.PAGE_STRIP >>> 24) > 0 ? 8 : 0;
    }

    private record StripPlan(int height, boolean done, boolean locked, boolean expanded,
                             List<Integer> tasks, int hidden, boolean rewardRow, int textLines,
                             boolean taskLabel, boolean rewardLabel) {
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
        Minecraft mc = Minecraft.getInstance();
        int indent = mc != null && mc.font != null ? stageIndent(mc.font, n, stageOf(n)) : 0;
        return plan(n, Math.max(0, w - indent)).height();
    }

    private static int stageIndent(Font font, ClientModel.Node n, int stage) {
        int count = ClientProgress.view().guideStageCount(n.key);
        if (count <= 1) {
            return 0;
        }
        Component label = Component.translatable("screen.kuronami_quest_tree.band.stage", stage + 1, count);
        return Ui.textWidth(font, label) + 10;
    }

    private static StripPlan plan(ClientModel.Node n, int w) {
        State state = ClientProgress.state(n.key);
        int stage = stageOf(n);
        List<Integer> tasks = new ArrayList<>();
        List<ClientModel.Task> stageTasks = n.tasksForStage(stage);
        for (int i = 0; i < stageTasks.size(); i++) {
            if (!stageTasks.get(i).skipped) {
                tasks.add(i);
            }
        }
        List<ItemStack> rewards = n.rewardsForStage(stage);
        List<ItemStack> choice = n.choiceForStage(stage);
        int textLines = rewardNames(n, stage).size() + n.rewardLinesForStage(stage).size();
        if (state == State.DONE) {
            return new StripPlan(STRIP_DONE_H, true, false, false, tasks, 0, false, 0, false, false);
        }
        if (state == State.LOCKED) {
            // a locked strip only says it is locked: no task or reward captions to name
            return new StripPlan(STRIP_H, false, true, false, tasks, 0, false, 0, false, false);
        }
        // a narrow claimable card would crush a single task's name to "..." beside its rewards and the claim
        // button, so under 210px a claim with rewards unfolds like a multi-task strip instead: the task on its
        // own row, the rewards and the claim on the next
        boolean narrowClaim = w > 0 && w < 210 && state == State.CLAIM
                && (!rewards.isEmpty() || !choice.isEmpty());
        if (tasks.size() <= 1 && choice.isEmpty() && !narrowClaim) {
            // one compact row: the "Tasks" caption sits at its left and "Rewards" at its right on one caption line
            boolean taskLabel = !tasks.isEmpty();
            boolean rewardLabel = !rewards.isEmpty() || !choice.isEmpty();
            int labelH = taskLabel || rewardLabel ? STRIP_LABEL_H : 0;
            return new StripPlan(STRIP_H + textLines * 12 + labelH, false, false, false, tasks, 0, false, textLines,
                    taskLabel, rewardLabel);
        }
        int rows = Math.min(tasks.size(), STRIP_MAX_TASKS);
        int hidden = tasks.size() - rows;
        boolean rewardRow = state == State.CLAIM || !rewards.isEmpty() || !choice.isEmpty();
        boolean taskLabel = !tasks.isEmpty();
        boolean rewardLabel = rewardRow && (!rewards.isEmpty() || !choice.isEmpty());
        int h = 2 * STRIP_PAD_Y + rows * STRIP_ROW + (hidden > 0 ? 12 : 0)
                + (rewardRow ? 6 + STRIP_ROW : 0) + textLines * 12
                + (taskLabel ? STRIP_LABEL_H : 0) + (rewardLabel ? STRIP_LABEL_H : 0);
        return new StripPlan(h, false, false, true, tasks, hidden, rewardRow, textLines, taskLabel, rewardLabel);
    }

    /**
     * Draws the page's strip and returns the y under it. Transparent by default so the band sits straight on the page
     * surface with no nested card or accent bar. Clicks are only registered between {@code clipTop} and {@code clipBottom}.
     */
    int renderStrip(GuiGraphics g, Host host, ClientModel m, ClientModel.Node n, int x, int y, int w,
                    int mouseX, int mouseY, int clipTop, int clipBottom) {
        Font font = Minecraft.getInstance().font;
        ClientModel.Chapter ch = m.chapterOf.get(n.key);
        State state = ClientProgress.state(n.key);
        boolean skill = ch != null && ch.skills && n.tasks.isEmpty();
        boolean details = !(n.hideDetailsUntilStartable && state == State.LOCKED);
        int stage = stageOf(n);
        int stageCount = ClientProgress.view().guideStageCount(n.key);
        int indent = stageIndent(font, n, stage);
        StripPlan plan = plan(n, Math.max(0, w - indent));
        int h = plan.height();
        boolean labels = plan.taskLabel() || plan.rewardLabel();
        int padX = stripPadX();
        if (stageCount > 1) {
            int rowH = plan.done() ? STRIP_DONE_H : STRIP_H;
            int labelY = labels ? y + 2 : y + (rowH - 8) / 2;
            Component label = Component.translatable("screen.kuronami_quest_tree.band.stage", stage + 1, stageCount);
            Ui.text(g, font, label, x + padX, labelY, Ui.MUTED);
        }
        if (labels) {
            // a caption line over the strip: the task list at the left, the reward row at the right (single row)
            if (plan.taskLabel()) {
                Ui.text(g, font, Component.translatable("screen.kuronami_quest_tree.band.tasks"),
                        x + indent + padX, y + 2, Ui.DIM);
            }
            if (plan.rewardLabel() && !plan.expanded()) {
                Ui.textRight(g, font, Component.translatable("screen.kuronami_quest_tree.band.rewards"),
                        x + w - padX, y + 2, Ui.DIM);
            }
        }
        int bodyY = plan.expanded() ? y + (plan.taskLabel() ? STRIP_LABEL_H : 0)
                : y + (labels ? STRIP_LABEL_H : 0);
        if (plan.done()) {
            stripDone(g, font, n, x + indent, y, w - indent);
        } else if (plan.locked()) {
            stripLocked(g, host, font, m, n, stage, x + indent, y, w - indent, details, mouseX, mouseY, clipTop,
                    clipBottom);
        } else if (plan.expanded()) {
            stripExpanded(g, host, font, n, stage, state, skill, plan, x + indent, bodyY, w - indent, mouseX, mouseY,
                    clipTop, clipBottom);
        } else {
            stripSingle(g, host, font, n, stage, state, skill, details, plan, x + indent, bodyY, w - indent, mouseX,
                    mouseY, clipTop, clipBottom);
        }
        return y + h;
    }

    /** One task (or only rewards): icon, name and count on the left; bare rewards and the claim on the right. */
    private void stripSingle(GuiGraphics g, Host host, Font font, ClientModel.Node n, int stage, State state,
                             boolean skill, boolean details, StripPlan plan, int x, int y, int w, int mouseX,
                             int mouseY, int clipTop, int clipBottom) {
        int padX = stripPadX();
        int sx = x + padX;
        int right = x + w - padX;
        int iconY = y + (STRIP_H - STRIP_ICON) / 2;
        int labelY = y + (STRIP_H - 8) / 2;
        int textRight = right;
        boolean claim = details && state == State.CLAIM;
        boolean needsChoice = n.choiceRewardForStage(stage);
        boolean ready = skill || !needsChoice || pick(n.key) >= 0;
        List<ItemStack> rewards = n.rewardsForStage(stage);
        List<Integer> rewardIndices = n.rewardIndicesForStage(stage);
        List<ItemStack> choice = n.choiceForStage(stage);
        if (claim) {
            Component action = skill
                    ? n.cost > 0 ? Component.translatable("screen.kuronami_quest_tree.unlock_cost", n.cost)
                    : Component.translatable("screen.kuronami_quest_tree.unlock")
                    : Component.translatable("screen.kuronami_quest_tree.claim");
            int aw = stripActionW(font, action);
            stripPrimary(g, host, font, action, right - aw, y + (STRIP_H - BTN) / 2, aw,
                    skill ? Ui.ACCENT : Ui.BADGE, skill ? Ui.BRIGHT : Ui.BADGE_TEXT, ready, mouseX, mouseY,
                    () -> claim(host, n, skill));
            textRight = right - aw - 8;
        }
        int count = rewards.size() + choice.size();
        if (details && count > 0) {
            int step = claim ? STRIP_ICON + 8 : STRIP_ICON + 4;
            int room = Math.max(0, (textRight - (sx + 48)) / step);
            int drawn = Math.min(count, room);
            int rx = textRight - drawn * step + (step - STRIP_ICON);
            for (int k = 0; k < drawn; k++) {
                if (k < rewards.size()) {
                    ItemStack stack = rewards.get(k);
                    int index = k < rewardIndices.size() ? rewardIndices.get(k) : k;
                    boolean taken = ClientProgress.rewardClaimed(n.key, index);
                    QuestTreeClientApi.Display look = QuestTreeClientApi.rewardDisplay(rewardType(n, stage, k),
                            n.rewardJsonForStage(stage, k));
                    ItemStack shown = look == null || look.icon().isEmpty() ? stack : look.icon();
                    stripRewardIcon(g, host, font, shown, rx, iconY, mouseX, mouseY);
                    if (claim && !skill && !taken && ready && stripInside(iconY, STRIP_ICON, clipTop, clipBottom)) {
                        int pickIndex = index;
                        host.click(rx, iconY, STRIP_ICON, STRIP_ICON, () -> {
                            ClientProgress.send("claim_reward", n.key, pickIndex, needsChoice ? pick(n.key) : -1);
                            host.claimed(n.key);
                        });
                    }
                }
                rx += step;
            }
            textRight = textRight - drawn * step;
        }
        if (details && plan.tasks().size() == 1) {
            stripTask(g, host, font, n, stage, state, plan.tasks().get(0), sx, iconY, labelY, textRight, 0, mouseX,
                    mouseY, clipTop, clipBottom);
        }
        stripTextRewards(g, font, n, stage, sx, y + STRIP_H, w - 2 * padX, plan.textLines());
    }

    /** Several tasks or a pick-one reward: the strip unfolds into task rows, a reward row and any text rewards. */
    private void stripExpanded(GuiGraphics g, Host host, Font font, ClientModel.Node n, int stage, State state,
                               boolean skill, StripPlan plan, int x, int y, int w, int mouseX, int mouseY,
                               int clipTop, int clipBottom) {
        int padX = stripPadX();
        int sx = x + padX;
        int right = x + w - padX;
        int cy = y + STRIP_PAD_Y;
        for (int k = 0; k < plan.tasks().size() && k < STRIP_MAX_TASKS; k++) {
            stripTask(g, host, font, n, stage, state, plan.tasks().get(k), sx, cy + 2, cy + 6, right, STRIP_ROW,
                    mouseX, mouseY, clipTop, clipBottom);
            cy += STRIP_ROW;
        }
        if (plan.hidden() > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_quest_tree.band.more", plan.hidden()),
                    sx + 20, cy + 2, Ui.DIM);
            cy += 12;
        }
        if (plan.rewardRow()) {
            Ui.divider(g, sx, cy + 2, w - 2 * padX);
            cy += 6;
            if (plan.rewardLabel()) {
                Ui.text(g, font, Component.translatable("screen.kuronami_quest_tree.band.rewards"), sx, cy + 2, Ui.DIM);
                cy += STRIP_LABEL_H;
            }
            stripRewardRow(g, host, font, n, stage, state, skill, x, cy, w, mouseX, mouseY, clipTop, clipBottom);
            cy += STRIP_ROW;
        }
        stripTextRewards(g, font, n, stage, sx, cy, w - 2 * padX, plan.textLines());
    }

    /** One task in a strip row: its icon, name, count and a quiet action; no boxed slots anywhere. */
    private void stripTask(GuiGraphics g, Host host, Font font, ClientModel.Node n, int stage, State state, int i,
                           int sx, int iconY, int labelY, int right, int rowH, int mouseX, int mouseY,
                           int clipTop, int clipBottom) {
        ClientModel.Task t = n.tasksForStage(stage).get(i);
        long raw = ClientProgress.progress().task(n.key, i);
        long have = Math.min(raw, t.count);
        boolean met = have >= t.count || state == State.DONE || state == State.CLAIM;
        boolean open = met || ClientProgress.taskOpen(n.key, i);
        boolean working = state == State.OPEN || state == State.PROGRESS;
        QuestTreeClientApi.Display look = QuestTreeClientApi.taskDisplay(t.type, t.json(), raw, t.count);
        ItemStack icon = look == null || look.icon().isEmpty() ? t.icon() : look.icon();
        ItemStack hoverItem = t.shown();
        boolean overIcon = mouseX >= sx && mouseX < sx + STRIP_ICON && mouseY >= iconY && mouseY < iconY + STRIP_ICON;
        if (!icon.isEmpty()) {
            g.renderItem(icon, sx, iconY);
        } else if (t.type.equals("checkmark")) {
            Tiles.icon(g, "tick", sx + 2, iconY + 2, 12, met ? Tiles.GREEN_TEXT : Ui.MUTED);
        }
        if (!open && t.type.equals("checkmark")) {
            Tiles.icon(g, "lock", sx + 9, iconY + 9, 7, Ui.MUTED);
        }
        if (overIcon && !hoverItem.isEmpty()) {
            host.hover(hoverItem);
        }
        Component cnt = look == null || look.progress() == null
                ? Component.literal((met ? t.count : have) + "/" + t.count) : look.progress();
        Component name = look == null || look.name() == null ? ProgressFeedback.taskLine(t) : look.name();
        boolean act = open && !met && working && (t.consume || t.type.equals("checkmark"));
        Component actLabel = Component.translatable(t.type.equals("checkmark")
                ? "screen.kuronami_quest_tree.check" : "screen.kuronami_quest_tree.submit");
        boolean tick = t.type.equals("checkmark");
        int actW = act ? stripActionW(font, actLabel, tick) : 0;
        int countRight = right - (actW > 0 ? actW + 8 : 0);
        int countW = Ui.textWidth(font, cnt);
        int nameX = sx + 20;
        int nameRoom = countRight - countW - 8 - nameX;
        int nameColor = met ? Ui.MUTED : (t.optional || !open ? Ui.DIM : Ui.TEXT);
        if (rowH == 0) {
            // Single-row page strip: keep the count right beside the task name so a clean gap separates task from rewards.
            String drawnName = nameRoom > 8 ? trim(font, name.getString(), nameRoom) : "";
            if (!drawnName.isEmpty()) {
                Ui.text(g, font, drawnName, nameX, labelY, nameColor);
            }
            int cntX = drawnName.isEmpty() ? nameX : nameX + Ui.textWidth(font, drawnName) + 8;
            Ui.text(g, font, cnt, Math.min(cntX, countRight - countW), labelY, met ? Tiles.GREEN_TEXT : Ui.DIM);
        } else {
            Ui.textRight(g, font, cnt, countRight, labelY, met ? Tiles.GREEN_TEXT : Ui.DIM);
            if (nameRoom > 8) {
                Ui.text(g, font, trim(font, name.getString(), nameRoom), nameX, labelY, nameColor);
            }
        }
        if (act && stripInside(labelY - 5, BTN, clipTop, clipBottom)) {
            int index = i;
            stripQuiet(g, host, font, actLabel, countRight + 8, labelY - 5, actW, mouseX, mouseY, tick, () -> {
                ClientProgress.send(t.type.equals("checkmark") ? "check" : "submit", n.key, index);
                ProgressFeedback.click();
            });
        }
    }

    /** The lower reward row of an unfolded strip: bare fixed rewards, pick-one options and the claim at the right. */
    private void stripRewardRow(GuiGraphics g, Host host, Font font, ClientModel.Node n, int stage, State state,
                                boolean skill, int x, int y, int w, int mouseX, int mouseY, int clipTop,
                                int clipBottom) {
        boolean claim = state == State.CLAIM;
        boolean needsChoice = n.choiceRewardForStage(stage);
        boolean ready = skill || !needsChoice || pick(n.key) >= 0;
        List<ItemStack> rewards = n.rewardsForStage(stage);
        List<Integer> rewardIndices = n.rewardIndicesForStage(stage);
        List<ItemStack> choice = n.choiceForStage(stage);
        int padX = stripPadX();
        int right = x + w - padX;
        int iy = y + (STRIP_ROW - STRIP_ICON) / 2;
        if (claim) {
            Component action = skill
                    ? n.cost > 0 ? Component.translatable("screen.kuronami_quest_tree.unlock_cost", n.cost)
                    : Component.translatable("screen.kuronami_quest_tree.unlock")
                    : Component.translatable("screen.kuronami_quest_tree.claim");
            int aw = stripActionW(font, action);
            stripPrimary(g, host, font, action, right - aw, y + (STRIP_ROW - BTN) / 2, aw,
                    skill ? Ui.ACCENT : Ui.BADGE, skill ? Ui.BRIGHT : Ui.BADGE_TEXT, ready, mouseX, mouseY,
                    () -> claim(host, n, skill));
            right -= aw + 8;
        }
        int ix = x + padX;
        for (int k = 0; k < rewards.size(); k++) {
            if (ix + STRIP_ICON > right) {
                break;
            }
            ItemStack stack = rewards.get(k);
            int index = k < rewardIndices.size() ? rewardIndices.get(k) : k;
            boolean taken = ClientProgress.rewardClaimed(n.key, index);
            QuestTreeClientApi.Display look = QuestTreeClientApi.rewardDisplay(rewardType(n, stage, k),
                    n.rewardJsonForStage(stage, k));
            ItemStack shown = look == null || look.icon().isEmpty() ? stack : look.icon();
            stripRewardIcon(g, host, font, shown, ix, iy, mouseX, mouseY);
            if (claim && !skill && !taken && ready && stripInside(iy, STRIP_ICON, clipTop, clipBottom)) {
                int pickIndex = index;
                host.click(ix, iy, STRIP_ICON, STRIP_ICON, () -> {
                    ClientProgress.send("claim_reward", n.key, pickIndex, needsChoice ? pick(n.key) : -1);
                    host.claimed(n.key);
                });
            }
            ix += STRIP_ICON + 4;
        }
        if (!choice.isEmpty()) {
            if (!rewards.isEmpty()) {
                int divX = ix + 2;
                int firstChoiceX = divX + 9;
                if (firstChoiceX + 18 <= right) {
                    g.fill(divX, iy + 1, divX + 1, iy + STRIP_ICON - 1, Ui.DIVIDER);
                    ix = firstChoiceX;
                } else {
                    ix = right;
                }
            } else {
                ix += 2;
            }
            int chosen = pick(n.key);
            for (int k = 0; k < n.choice.size(); k++) {
                if (ix + 18 > right) {
                    break;
                }
                ItemStack stack = n.choice.get(k);
                boolean selected = k == chosen;
                boolean over = mouseX >= ix - 2 && mouseX < ix + 18 && mouseY >= iy - 2 && mouseY < iy + 18;
                if (selected || over) {
                    Ui.surface(g, ix - 2, iy - 2, 20, 20, Ui.R2, selected ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
                }
                Ui.outline(g, ix - 2, iy - 2, 20, 20, Ui.R2, selected ? Ui.SELECTION : Ui.DIM);
                g.renderItem(stack, ix, iy);
                g.renderItemDecorations(font, stack, ix, iy);
                if (over) {
                    host.hover(stack);
                }
                if (claim && stripInside(iy - 2, 20, clipTop, clipBottom)) {
                    int index = k;
                    host.click(ix - 2, iy - 2, 20, 20, () -> {
                        picks.put(n.key, index);
                        ProgressFeedback.click();
                    });
                }
                ix += 24;
            }
        }
    }

    /** A bare reward icon: no surface, no outline, only the item and its count. */
    private static void stripRewardIcon(GuiGraphics g, Host host, Font font, ItemStack stack, int x, int y,
                                        int mouseX, int mouseY) {
        if (stack.isEmpty()) {
            return;
        }
        g.renderItem(stack, x, y);
        g.renderItemDecorations(font, stack, x, y);
        if (mouseX >= x && mouseX < x + STRIP_ICON && mouseY >= y && mouseY < y + STRIP_ICON) {
            host.hover(stack);
        }
    }

    private static void stripTextRewards(GuiGraphics g, Font font, ClientModel.Node n, int stage, int x, int y, int w,
                                         int count) {
        if (count <= 0) {
            return;
        }
        int ly = y;
        for (Component name : rewardNames(n, stage)) {
            Ui.text(g, font, trim(font, name.getString(), w), x, ly, Ui.TEXT);
            ly += 12;
        }
        for (String line : n.rewardLinesForStage(stage)) {
            Ui.text(g, font, trim(font, line, w), x, ly, Ui.TEXT);
            ly += 12;
        }
    }

    /** A finished quest's quiet row: a green tick, the word and any repeat count or team mark. */
    private void stripDone(GuiGraphics g, Font font, ClientModel.Node n, int x, int y, int w) {
        int padX = stripPadX();
        int sx = x + padX;
        int ly = y + (STRIP_DONE_H - 8) / 2;
        Tiles.icon(g, "tick", sx, y + (STRIP_DONE_H - 11) / 2, 11, Tiles.GREEN_TEXT);
        Ui.text(g, font, Component.translatable("screen.kuronami_quest_tree.band.state.done"), sx + 16, ly,
                Tiles.GREEN_TEXT);
        int right = x + w - padX;
        Component clock = cooldown(n.key);
        if (clock != null) {
            Ui.textRight(g, font, clock, right, ly, Ui.DIM);
            right -= Ui.textWidth(font, clock) + 8;
        }
        if (n.repeatable) {
            int done = ClientProgress.completions(n.key);
            if (done >= 1) {
                Component times = Component.translatable("screen.kuronami_quest_tree.times_done", done);
                Ui.textRight(g, font, times, right, ly, Ui.DIM);
                right -= Ui.textWidth(font, times) + 8;
            }
        }
        TeamStatus.Mark mark = TeamStatus.mark(ClientTeam.view().inTeam(), State.DONE, ClientProgress.progress(), n.key);
        if (mark != TeamStatus.Mark.NONE) {
            Ui.textRight(g, font, teamMarkLabel(mark), right, ly, teamMarkColor(mark));
        }
    }

    /** The time until the next round opens at the right of a settled strip, or null when no round is waiting. */
    private static Component cooldown(String key) {
        String clock = GuideClientView.countdown(ClientProgress.view().resetAtMs(key), System.currentTimeMillis());
        return clock.isEmpty() ? null : Component.literal(clock);
    }

    /** A locked quest: the lock, "needs" and the first prerequisite as a link that opens its page. */
    private void stripLocked(GuiGraphics g, Host host, Font font, ClientModel m, ClientModel.Node n, int stage,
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
            Ui.text(g, font, Component.translatable("screen.kuronami_quest_tree.band.state.locked"), sx + 16, ly,
                    Ui.MUTED);
            return;
        }
        String first = missing.get(0);
        ClientModel.Node req = m.nodesByKey.get(first);
        boolean named = req != null && namedRequirement(m, first);
        Component needs = Component.translatable("screen.kuronami_quest_tree.needs");
        Ui.text(g, font, needs, sx + 16, ly, Ui.MUTED);
        int tx = sx + 16 + Ui.textWidth(font, needs) + 6;
        String more = missing.size() > 1
                ? Component.translatable("screen.kuronami_quest_tree.band.more", missing.size() - 1).getString() : "";
        int moreW = more.isEmpty() ? 0 : Ui.textWidth(font, more) + 6;
        int chevW = named ? 13 : 0;
        String title = named ? req.title.getString() : "???";
        boolean overLink = named && mouseX >= sx && mouseX < right
                && mouseY >= y && mouseY < y + STRIP_H;
        if (named && !req.icon.isEmpty()) {
            g.renderItem(req.icon, tx, y + (STRIP_H - 16) / 2);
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
    private static void stripQuiet(GuiGraphics g, Host host, Font font, Component label, int x, int y, int w,
                                   int mouseX, int mouseY, boolean tick, Runnable run) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        Ui.surface(g, x, y, w, BTN, Ui.R2, hover ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
        Ui.outline(g, x, y, w, BTN, Ui.R2, Ui.HAIRLINE);
        int cx = x + w / 2;
        if (tick) {
            Tiles.icon(g, "tick", x + 5, y + (BTN - TICK) / 2f, TICK, hover ? Ui.BRIGHT : Ui.TEXT);
            cx = x + (w + TICK_ROOM) / 2;
        }
        Ui.textCenter(g, font, label, cx, y + (BTN - 8) / 2, Ui.TEXT);
        host.click(x, y, w, BTN, run);
    }

    /** A filled 18px action: a gold claim or an accent unlock, with no outline. */
    private static void stripPrimary(GuiGraphics g, Host host, Font font, Component label, int x, int y, int w,
                                     int fill, int textColor, boolean enabled, int mouseX, int mouseY, Runnable run) {
        boolean hover = enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        Ui.surface(g, x, y, w, BTN, Ui.R2, enabled ? (hover ? lerp(fill, 0xFFFFFFFF, 0.2f) : fill) : Ui.DISABLED);
        Ui.textCenter(g, font, label, x + w / 2, y + (BTN - 8) / 2, enabled ? textColor : Ui.DIM);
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

    private void claim(Host host, ClientModel.Node n, boolean skill) {
        if (skill) {
            ClientProgress.send("take", n.key, 0);
        } else {
            ClientProgress.send("claim", n.key, n.needsChoice() ? pick(n.key) : -1);
            picks.remove(n.key);
        }
        host.claimed(n.key);
    }

    // ------------------------------------------------------------------ parts

    /** The state on the left; the team mark and the repeat count on the right. */
    private int header(GuiGraphics g, Font font, ClientModel.Node n, State state, boolean skill, int x, int y, int w) {
        int color = stateColor(state);
        g.fill(x, y + 2, x + 4, y + 6, color);
        Ui.text(g, font, stateLabel(state, skill), x + 8, y, color);
        int right = x + w;
        if (n.repeatable) {
            int done = ClientProgress.completions(n.key);
            if (done >= 1) {
                Component times = Component.translatable("screen.kuronami_quest_tree.times_done", done);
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
    private int requirement(GuiGraphics g, Host host, Font font, ClientModel m, ClientModel.Node n, ClientModel.Chapter ch,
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
        g.pose().pushPose();
        g.pose().translate(0, 0, Tiles.OVERLAY_Z);
        Component needs = Component.translatable("screen.kuronami_quest_tree.needs");
        Ui.text(g, font, needs, x + 22, y + 4, Ui.DIM);
        int tx = x + 22 + Ui.textWidth(font, needs) + Ui.S2;
        String more = missing.size() > 1
                ? Component.translatable("screen.kuronami_quest_tree.band.more", missing.size() - 1).getString() : "";
        int moreW = more.isEmpty() ? 0 : Ui.textWidth(font, more) + Ui.S2;
        String title = named ? req.title.getString() : "???";
        Ui.text(g, font, trim(font, title, x + w - tx - moreW), tx, y + 4, Ui.TEXT);
        if (!more.isEmpty()) {
            Ui.textRight(g, font, more, x + w, y + 4, Ui.DIM);
        }
        g.pose().popPose();
        if (named && y + 18 > clipTop && y < clipBottom) {
            host.click(x, y, w, 18, () -> host.goTo(first));
        }
        return y + ROW;
    }

    private int tasks(GuiGraphics g, Host host, Font font, ClientModel.Node n, State state, int x, int y, int w,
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
            QuestTreeClientApi.Display look = QuestTreeClientApi.taskDisplay(t.type, t.json(), raw, t.count);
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
                g.renderItem(taskIcon, x, y + 2);
            } else if (t.type.equals("checkmark")) {
                Tiles.icon(g, "tick", x + 3, y + 5, 11, met ? Tiles.GREEN_TEXT : Ui.MUTED);
            }
            if (t.optional) {
                // optional tasks: the same broken outline as optional quests on the map
                dashedOutline(g, x - 1, y + 1, 18, 18, Ui.OPTIONAL_OUTLINE);
            }
            g.pose().pushPose();
            g.pose().translate(0, 0, Tiles.OVERLAY_Z);
            if (!open) {
                // a task waiting for the one before it (require_sequential_tasks): the lock mark says why it is dim
                Tiles.icon(g, "lock", x + 9, y + 9, 7, Ui.MUTED);
            }
            Component cnt = look == null || look.progress() == null
                    ? Component.literal((met ? t.count : have) + "/" + t.count) : look.progress();
            int right = x + w;
            if (open && !met && working && (t.consume || t.type.equals("checkmark")) && y + ROW > clipTop && y < clipBottom) {
                Component label = Component.translatable(t.type.equals("checkmark")
                        ? "screen.kuronami_quest_tree.check" : "screen.kuronami_quest_tree.submit");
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
                g.pose().pushPose();
                g.pose().translate(right - Ui.textWidth(font, cnt) / 2f, y + 10, 0);
                g.pose().scale(k, k, 1);
                Ui.text(g, font, cnt, -Ui.textWidth(font, cnt) / 2, -4, Tiles.GREEN_TEXT);
                g.pose().popPose();
            } else {
                Ui.textRight(g, font, cnt, right, y + 6, met ? Tiles.GREEN_TEXT : Ui.DIM);
            }
            Component taskLabel = look == null || look.name() == null ? ProgressFeedback.taskLine(t) : look.name();
            Ui.text(g, font, trim(font, taskLabel.getString(), right - Ui.textWidth(font, cnt) - x - 26),
                    x + 20, y + 6, met || t.optional || !open ? Ui.DIM : Ui.TEXT);
            g.pose().popPose();
            y += ROW;
        }
        if (hidden > 0) {
            Ui.text(g, font, Component.translatable("screen.kuronami_quest_tree.band.more", hidden), x + 20, y + 2, Ui.DIM);
            y += 12;
        }
        return y;
    }

    /** Rewards, the reward to pick, and the claim (or a skill's unlock) at the row's right end. */
    private void rewards(GuiGraphics g, Host host, Font font, ClientModel.Node n, State state, boolean skill,
                         int x, int y, int w, int mouseX, int mouseY, int clipTop, int clipBottom) {
        boolean anyReward = !n.rewards.isEmpty() || !n.choice.isEmpty() || !n.rewardLines.isEmpty();
        boolean claim = state == State.CLAIM;
        if (!anyReward && !claim) {
            return;
        }
        y += 2;
        Component action = null;
        int accent = 0;
        if (claim) {
            if (skill) {
                action = n.cost > 0 ? Component.translatable("screen.kuronami_quest_tree.unlock_cost", n.cost)
                        : Component.translatable("screen.kuronami_quest_tree.unlock");
                accent = Ui.ACCENT;
            } else {
                action = Component.translatable("screen.kuronami_quest_tree.claim");
                accent = Tiles.GOLD;
            }
        }
        int actionW = action == null ? 0 : Ui.textWidth(font, action) + 2 * Ui.S2;
        int slotsRight = x + w - (actionW > 0 ? actionW + Ui.S2 : 0);
        int pick = pick(n.key);
        int rx = x;
        int ry = y;
        for (int i = 0; i < n.rewards.size(); i++) {
            if (rx + SLOT > slotsRight) {
                break;
            }
            ItemStack r = n.rewards.get(i);
            int index = i < n.rewardIndices.size() ? n.rewardIndices.get(i) : i;
            boolean taken = ClientProgress.rewardClaimed(n.key, index);
            QuestTreeClientApi.Display look = QuestTreeClientApi.rewardDisplay(rewardType(n, i), n.rewardJson(i));
            slot(g, host, font, look == null || look.icon().isEmpty() ? r : look.icon(), rx, ry, false, taken, mouseX, mouseY);
            boolean canTake = claim && !skill && !taken && (!n.needsChoice() || pick >= 0);
            if (canTake && ry + SLOT > clipTop && ry < clipBottom) {
                // one reward at a time, as before: the slot itself takes it
                host.click(rx, ry, SLOT, SLOT, () -> {
                    ClientProgress.send("claim_reward", n.key, index, n.needsChoice() ? pick(n.key) : -1);
                    host.claimed(n.key);
                });
            }
            rx += SLOT + 4;
        }
        if (!n.choice.isEmpty()) {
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
            boolean ready = skill || !n.needsChoice() || pick >= 0;
            Component a = action;
            button(g, host, font, a, x + w - actionW, ry + (SLOT - BTN) / 2, actionW, accent, ready, mouseX, mouseY, () -> {
                if (skill) {
                    ClientProgress.send("take", n.key, 0);
                } else {
                    ClientProgress.send("claim", n.key, n.needsChoice() ? pick : -1);
                    picks.remove(n.key);
                }
                host.claimed(n.key);
            });
        }
        boolean row = !n.rewards.isEmpty() || !n.choice.isEmpty() || claim;
        int ly = row ? ry + SLOT + 2 : ry;
        for (Component name : rewardNames(n)) {
            Ui.text(g, font, trim(font, name.getString(), w), x, ly, Ui.TEXT);
            ly += 10;
        }
        for (String line : n.rewardLines) {
            Ui.text(g, font, trim(font, line, w), x, ly, Ui.TEXT);
            ly += 10;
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
            boolean slots = !n.rewards.isEmpty() || !n.choice.isEmpty();
            boolean claim = state == State.CLAIM;
            if (slots || claim) {
                h += 2 + SLOT + 2;
            } else if (!n.rewardLines.isEmpty()) {
                h += 2;
            }
            h += (rewardNames(n).size() + n.rewardLines.size()) * (10);
        }
        return h + PAD - 2;
    }

    // ------------------------------------------------------------------ helpers

    /** Names a registered reward type gives its slots (api/client); built-in rewards are named by their tooltip. */
    private static List<Component> rewardNames(ClientModel.Node n) {
        List<Component> names = new java.util.ArrayList<>();
        for (int i = 0; i < n.rewards.size(); i++) {
            QuestTreeClientApi.Display look = QuestTreeClientApi.rewardDisplay(rewardType(n, i), n.rewardJson(i));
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
            QuestTreeClientApi.Display look = QuestTreeClientApi.rewardDisplay(rewardType(n, stage, i),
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
        return Component.translatable("screen.kuronami_quest_tree.band.state." + k);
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
            case REWARDS_WAITING -> Component.translatable("screen.kuronami_quest_tree.team.rewards_waiting");
            case YOU_CLAIMED -> Component.translatable("screen.kuronami_quest_tree.team.you_claimed");
            case TEAM_CLAIMED -> Component.translatable("screen.kuronami_quest_tree.team.team_claimed");
            case TEAM_COMPLETED -> Component.translatable("screen.kuronami_quest_tree.team.completed");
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

    private static void slot(GuiGraphics g, Host host, Font font, ItemStack r, int x, int y, boolean picked, boolean taken,
                             int mouseX, int mouseY) {
        if (mouseX >= x && mouseX < x + SLOT && mouseY >= y && mouseY < y + SLOT) {
            host.hover(r);
        }
        Ui.surface(g, x, y, SLOT, SLOT, Ui.R2, picked ? Ui.OVERLAY_3 : Ui.OVERLAY_1);
        if (picked) {
            Ui.outline(g, x, y, SLOT, SLOT, Ui.R2, Ui.SELECTION);
        }
        g.renderItem(r, x + 3, y + 3);
        g.renderItemDecorations(font, r, x + 3, y + 3);
        if (taken) {
            // dimmed with a tick: this reward is already in the player's hands
            g.pose().pushPose();
            g.pose().translate(0, 0, Tiles.OVERLAY_Z);
            Ui.surface(g, x, y, SLOT, SLOT, Ui.R2, 0x99000000);
            Tiles.icon(g, "tick", x + 13, y + 13, 9, Tiles.GREEN_TEXT);
            g.pose().popPose();
        }
    }

    /** The book's flat button at the band's height: gold for a claim, the accent for an unlock, quiet otherwise. */
    static void button(GuiGraphics g, Host host, Font font, Component label, int x, int y, int w, int accent,
                       boolean enabled, int mouseX, int mouseY, Runnable run) {
        button(g, host, font, label, x, y, w, accent, enabled, false, mouseX, mouseY, run);
    }

    /** The same button with a tick in front of the label, for the check a checkmark task asks for. */
    static void button(GuiGraphics g, Host host, Font font, Component label, int x, int y, int w, int accent,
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

    private static void dashedOutline(GuiGraphics g, int x, int y, int w, int h, int argb) {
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
