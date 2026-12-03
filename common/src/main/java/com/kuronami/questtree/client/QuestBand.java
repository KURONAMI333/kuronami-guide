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
        Font font = KgFont.get();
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
                int bw = Ui.textWidth(font, label) + 2 * Ui.S2;
                int index = i;
                button(g, host, font, label, right - bw, y + 1, bw, 0, true, mouseX, mouseY, () -> {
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
            y += 12 + Ui.GAP;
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
            ly += 10 + Ui.GAP;
        }
        for (String line : n.rewardLines) {
            Ui.text(g, font, trim(font, line, w), x, ly, Ui.TEXT);
            ly += 10 + Ui.GAP;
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
                h += rows * ROW + (hidden > 0 ? 12 + Ui.GAP : 0);
            }
            boolean slots = !n.rewards.isEmpty() || !n.choice.isEmpty();
            boolean claim = state == State.CLAIM;
            if (slots || claim) {
                h += 2 + SLOT + 2;
            } else if (!n.rewardLines.isEmpty()) {
                h += 2;
            }
            h += (rewardNames(n).size() + n.rewardLines.size()) * (10 + Ui.GAP);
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
        Ui.sunken(g, x, y, SLOT, SLOT);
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
        boolean primary = accent != 0;
        boolean hover = enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN;
        if (primary) {
            Ui.surface(g, x, y, w, BTN, Ui.R2, enabled ? (hover ? lerp(accent, 0xFFFFFFFF, 0.25f) : accent) : Ui.DISABLED);
            Ui.raised(g, x, y, w, BTN);
        } else {
            Ui.surface(g, x, y, w, BTN, Ui.R2, enabled ? (hover ? Ui.OVERLAY_2 : Ui.OVERLAY_1) : Ui.DISABLED);
            Ui.outline(g, x, y, w, BTN, Ui.R2, Ui.HAIRLINE);
        }
        Ui.textCenter(g, font, label, x + w / 2, y + (BTN - 8) / 2,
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
