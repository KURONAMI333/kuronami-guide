package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Lifetime;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The progress the server sends to the client. Every value the tiles, the rails and the tracker read is decided here
 * from {@link GuideState} and {@link GuideRules}; the client's bundle is used only to draw titles, icons and layout.
 * Game independent so the shape can be checked in JUnit.
 */
public final class GuideViewPayload {

    private GuideViewPayload() {
    }

    /**
     * @param extras optional keys supplied by the game side (for example a set of keys its own condition port answered)
     */
    public static JsonObject build(GuideState state, GuideRules rules, GuideState.Actor actor, GuideState.Time now,
                                   JsonObject extras) {
        JsonObject out = new JsonObject();
        JsonObject views = new JsonObject();
        JsonObject fractions = new JsonObject();
        JsonObject tasks = new JsonObject();
        JsonObject claims = new JsonObject();
        JsonObject completions = new JsonObject();
        JsonObject completedAt = new JsonObject();
        JsonObject taskOpen = new JsonObject();
        JsonArray visible = new JsonArray();
        JsonArray completed = new JsonArray();
        JsonArray unlocked = new JsonArray();
        JsonArray stages = new JsonArray();
        JsonArray guideReached = new JsonArray();
        JsonArray guideAdvancements = new JsonArray();

        // one memo for the whole payload: a hidden branch is worked out once instead of once per item
        Map<String, Boolean> visibleMemo = new LinkedHashMap<>();

        for (Item item : rules.data().items().values()) {
            String key = item.key();
            GuideRules.View view = rules.view(state, actor, now, item);
            JsonObject v = new JsonObject();
            v.addProperty("stage", view.stageIndex());
            v.addProperty("state", view.state().name());
            // additive for v2: how many stages the item has, and when the next round opens, if it is still ahead
            v.addProperty("stages", item.stages().size());
            Long resetAt = nextResetAt(state, rules, actor, now, item, view.stageIndex());
            if (resetAt != null) {
                v.addProperty("reset_at_ms", resetAt);
            }
            views.add(key, v);

            if (item.reachedWhen() != null && rules.evaluate(item.reachedWhen(), state, actor, now)) {
                guideReached.add(key);
            }
            if (rules.visible(state, actor, now, item, visibleMemo)) {
                visible.add(key);
                if (view.state() != GuideRules.State.LOCKED) {
                    unlocked.add(key);
                }
            }
            if (view.state() == GuideRules.State.DONE || view.state() == GuideRules.State.CLAIM) {
                // a collectable item is completed too, as in v1's completed set
                completed.add(key);
            }
            completions.addProperty(key, state.completions(actor, key, rules.itemScope(item)));
            GuideState.StepTime at = state.stageTime(actor, key, rules.itemScope(item),
                    Math.max(0, item.stages().size() - 1));
            if (at != null) {
                completedAt.addProperty(key, at.realTimeMillis());
            }

            JsonObject counts = new JsonObject();
            int stage = view.stageIndex();
            Stage current = stage < item.stages().size() ? item.stages().get(stage) : null;
            if (current != null) {
                double share = rules.fraction(item, current, state, actor);
                fractions.addProperty(key, share);
                for (int i = 0; i < current.tasks().size(); i++) {
                    counts.addProperty(stage + "#" + i,
                            rules.task(state, actor, item, stage, i));
                    taskOpen.addProperty(key + "#" + i,
                            view.state() != GuideRules.State.DONE
                                    && rules.taskOpen(state, actor, item, stage, i));
                }
            } else {
                fractions.addProperty(key, 0);
            }
            tasks.add(key, counts);

            // both claim buckets: a team:false reward is owed to each player, a team:true one to the whole team
            for (GuideState.Scope markScope : new GuideState.Scope[]{GuideState.Scope.PLAYER, GuideState.Scope.TEAM}) {
                for (String mark : state.rewardMarks(actor, key, markScope)) {
                    claims.addProperty(mark, true);
                }
            }
        }

        JsonArray chapterLocked = new JsonArray();
        JsonArray chapterHidden = new JsonArray();
        JsonObject points = new JsonObject();
        JsonObject levels = new JsonObject();
        JsonObject xp = new JsonObject();
        JsonObject exchange = new JsonObject();
        JsonObject canRespec = new JsonObject();
        GuideOps ops = new GuideOps(rules.data(), rules);
        for (Chapter chapter : rules.data().chapters().values()) {
            if (!rules.chapterUnlocked(state, actor, chapter)) {
                chapterLocked.add(chapter.id());
            }
            if (rules.chapterHidden(state, actor, chapter)) {
                chapterHidden.add(chapter.id());
            }
            String name = GuideRules.chapterValueName(chapter);
            ValueDecl decl = rules.declaration(name);
            // The key shape is the one the screens already use with points.pool, so no client lookup table is needed.
            String pool = poolOf(chapter);
            String key = pool == null ? chapter.id() : "@pool:" + pool;
            if (decl == null) {
                continue;
            }
            GuideState.Scope scope = GuideRules.scope(decl.owner());
            if (decl.isPoints()) {
                points.addProperty(key, rules.availablePoints(state, actor, decl));
                levels.addProperty(key, state.level(actor, name, scope));
                exchange.addProperty(key, state.exchanges(actor, name, scope));
                // the skill header draws the XP bar for a point chapter too
                xp.addProperty(key, state.experience(actor, name, scope));
            } else {
                xp.addProperty(key, state.value(actor, name, scope, decl.start()));
            }
            boolean respec = false;
            for (Item item : chapter.items().values()) {
                if (ops.respecPlan(state, actor, item.key(), name).allowed()) {
                    respec = true;
                    break;
                }
            }
            canRespec.addProperty(chapter.id(), respec);
        }

        out.add("views", views);
        out.add("fractions", fractions);
        out.add("visible", visible);
        out.add("unlocked", unlocked);
        out.add("task_open", taskOpen);
        out.add("chapter_locked", chapterLocked);
        out.add("chapter_hidden", chapterHidden);
        out.add("points", points);
        out.add("levels", levels);
        out.add("xp", xp);
        out.add("exchange", exchange);
        out.add("can_respec", canRespec);
        out.add("tasks", tasks);
        out.add("claims", claims);
        out.add("completions", completions);
        out.add("completed", completed);
        out.add("completed_at", completedAt);
        if (!guideReached.isEmpty()) {
            out.add("guide_reached", guideReached);
        }
        for (String advId : rules.referencedAdvancements()) {
            if (rules.advancementDone(advId, state, actor, now)) {
                guideAdvancements.add(advId);
            }
        }
        if (!guideAdvancements.isEmpty()) {
            out.add("guide_advancements", guideAdvancements);
        }

        state.stagesSeen(actor, GuideState.Scope.PLAYER).forEach(stages::add);
        state.stagesSeen(actor, GuideState.Scope.TEAM).forEach(stages::add);
        out.add("stages", stages);
        JsonArray recent = new JsonArray();
        state.recentSeen(actor, GuideState.Scope.PLAYER).forEach(recent::add);
        out.add("recent", recent);

        JsonObject flags = new JsonObject();
        flags.addProperty("book_locked", state.bookLocked(actor, GuideState.Scope.TEAM));
        flags.addProperty("rewards_blocked", state.rewardsBlocked(actor, GuideState.Scope.PLAYER));
        flags.addProperty("emergency_ready_at", state.emergencyReadyAt(actor, GuideState.Scope.PLAYER));
        out.add("flags", flags);

        if (extras != null) {
            for (Map.Entry<String, com.google.gson.JsonElement> e : extras.entrySet()) {
                out.add(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    /**
     * Epoch millis of the next round of the stage the tile shows, or null when no round is waiting. A cooldown
     * ({@code reset_after}) uses the absolute time the server stored at completion; a daily/weekly round converts the
     * game-day boundary the sweep compares against into real time at the standard 20 ticks per second. Reaching the
     * {@code max} count, a stage without a lifetime, and a boundary already reached all answer null.
     */
    private static Long nextResetAt(GuideState state, GuideRules rules, GuideState.Actor actor,
                                    GuideState.Time now, Item item, int stageIndex) {
        GuideState.Scope scope = rules.itemScope(item);
        Stage stage = stageToReset(item, state, scope, actor, stageIndex);
        if (stage == null) {
            return null;
        }
        Lifetime life = stage.lifetime();
        if (life == null) {
            return null;
        }
        if (life.max() != null && state.repeats(actor, item.key(), scope) + 1 >= life.max()) {
            return null;
        }
        if (life.scheduled()) {
            Long day = state.resetAt(actor, item.key(), scope, stage.index());
            if (day == null) {
                return null;
            }
            // the stored day is a world-day boundary (GuideOps writes it from dayTime), so the remaining ticks come
            // from dayTime, not the monotonic game tick a restart or /time set would make them disagree with
            long remainingTicks = day * 24000L - now.dayTime();
            if (remainingTicks <= 0) {
                return null;
            }
            long at = now.realTimeMillis() + remainingTicks * 50L;
            return at > now.realTimeMillis() ? at : null;
        }
        long at = state.cooldown(actor, item.key(), scope, stage.index());
        return at > now.realTimeMillis() ? at : null;
    }

    /** The shown stage, or the last completed stage with a lifetime when the shown one carries none. */
    private static Stage stageToReset(Item item, GuideState state, GuideState.Scope scope,
                                      GuideState.Actor actor, int stageIndex) {
        if (item.stages().isEmpty()) {
            return null;
        }
        int index = Math.max(0, Math.min(stageIndex, item.stages().size() - 1));
        Stage shown = item.stages().get(index);
        if (shown.lifetime() != null) {
            return shown;
        }
        for (int i = item.stages().size() - 1; i >= 0; i--) {
            Stage candidate = item.stages().get(i);
            if (candidate.lifetime() != null
                    && state.stageTime(actor, item.key(), scope, i) != null) {
                return candidate;
            }
        }
        return null;
    }

    private static String poolOf(Chapter chapter) {
        com.google.gson.JsonElement points = chapter.raw().get("points");
        if (points == null || !points.isJsonObject()) {
            return null;
        }
        com.google.gson.JsonElement pool = points.getAsJsonObject().get("pool");
        if (pool == null || !pool.isJsonPrimitive() || !pool.getAsJsonPrimitive().isString()) {
            return null;
        }
        String name = pool.getAsString();
        return name.isBlank() ? null : name;
    }
}
