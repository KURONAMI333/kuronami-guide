package com.kuronami.guide.progress;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.PointsDecl;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.points.Expression;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Game-independent rules: the state of every node for one player, and the skill point arithmetic.
 * States match the screen's tiles: DONE (green), CLAIM (yellow: one click to claim or unlock), PROGRESS (filling),
 * OPEN (can be worked on), LOCKED (requirements missing), EXCLUDED (closed by an exclusive choice).
 */
public final class ProgressRules {

    public enum State { DONE, CLAIM, PROGRESS, OPEN, LOCKED, EXCLUDED }

    private final ProgressModel model;
    private final Map<String, Expression> curves = new HashMap<>();
    /** Parsed exchange cost expressions, shared because the screen asks for the next cost every frame. */
    private static final Map<String, Expression> EXCHANGE_CURVES = new ConcurrentHashMap<>();

    /**
     * Drops the parsed exchange formulas. A datapack reload can change an expression under the same text key, so the
     * cache must not outlive the model that read it (2026-10-22 review).
     */
    public static void clearExchangeCurves() {
        EXCHANGE_CURVES.clear();
    }

    public ProgressRules(ProgressModel model) {
        this.model = model;
    }

    /**
     * Rebuilds the personal-node set from a model that is being applied (2026-10-24 review). This is a write to static
     * state, so a migration's dry run builds its own rules without touching the set the server already uses.
     */
    public static void applyPersonalNodes(ProgressModel model) {
        java.util.Set<String> personal = new java.util.HashSet<>();
        for (ProgressModel.Node n : model.nodes.values()) {
            if (!n.shared) {
                personal.add(n.key);
            }
        }
        PlayerProgress.setPersonalNodes(personal);
    }

    public ProgressModel model() {
        return model;
    }

    public State state(PlayerProgress p, ProgressModel.Node n) {
        if (!chapterUnlocked(p, n.chapter)) {
            return State.LOCKED;
        }
        if (excluded(p, n)) {
            return State.EXCLUDED;
        }
        if (n.chapter.isSkills() && n.tasks.isEmpty()) {
            int max = Math.max(1, n.ranks);
            int got = p.taken.getOrDefault(n.key, 0);
            if (got >= max) {
                return State.DONE;
            }
            if (!reachable(p, n)) {
                return State.LOCKED;
            }
            // short of required_points or the node's cost: still a skill that can be aimed for, so it is shown as
            // available; take() is what refuses it (2026-10-22 review)
            if (unlocked(p, n) && availablePoints(p, n.chapter) >= Math.max(0, n.cost)) {
                return State.CLAIM;
            }
            // partly ranked nodes are not finished: they still need points (and nothingLeft must not stop experience)
            return State.OPEN;
        }
        if (p.cooldown.getOrDefault(n.key, 0L) > System.currentTimeMillis()) {
            return State.LOCKED;
        }
        if (p.completed.contains(n.key)) {
            // rewards off ({@code features.rewards}): no claim waits, a finished node is simply done
            return rewardsOn(n) && !n.rewards.isEmpty() && !p.claimed.contains(n.key) && !allRewardsClaimed(p, n) ? State.CLAIM : State.DONE;
        }
        if (!unlocked(p, n) && !flexible(n)) {
            return State.LOCKED;
        }
        return fraction(p, n) > 0 ? State.PROGRESS : State.OPEN;
    }

    /** Whether rewards are in force for a node ({@code features.rewards}); no features means the old behaviour. */
    public static boolean rewardsOn(ProgressModel.Node n) {
        return n == null || n.features == null || n.features.rewards();
    }

    /** Whether points are in force for a node ({@code features.points}); no features means the old behaviour. */
    public static boolean pointsOn(ProgressModel.Node n) {
        return n == null || n.features == null || n.features.points();
    }

    /** Whether every reward of a node was claimed one by one (2026-10-20). */
    public static boolean allRewardsClaimed(PlayerProgress p, ProgressModel.Node n) {
        return allRewardsClaimed(p, n, i -> false);
    }

    /**
     * As above, but rewards the caller marks as skipped (a reward whose conditions this player does not meet) do not
     * hold the node open (2026-10-21 review). A reward an import kept without a handler for its type is skipped too:
     * it pays nothing, so waiting for it would leave the quest unclaimed forever (2026-11-01).
     */
    public static boolean allRewardsClaimed(PlayerProgress p, ProgressModel.Node n,
                                            java.util.function.IntPredicate skip) {
        // rewards off ({@code features.rewards}): nothing is owed, so nothing holds the node open
        if (!rewardsOn(n)) {
            return true;
        }
        for (int i = 0; i < n.rewards.size(); i++) {
            if (skip.test(i) || UnmappedTypes.rewardSkipped(n.rewards.get(i))) {
                continue;
            }
            if (!p.rewardClaimed(n.key + "#" + i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a node's tasks count before its requirements are met (FTB Quests' "flexible" progression): set on the
     * node ({@code progression_mode}, or the older {@code tasks_ignore_requires}) or as the chapter default. Such a
     * node can be worked on at any time but only completes once its requirements are met.
     */
    public static boolean flexible(ProgressModel.Node n) {
        if (ProgressModel.boolOf(n.json, "tasks_ignore_requires")) {
            return true;
        }
        String mode = n.json.has("progression_mode") && n.json.get("progression_mode").isJsonPrimitive()
                ? n.json.get("progression_mode").getAsString() : "default";
        if (mode.equals("default") && n.chapter.defaults.has("progression_mode") && n.chapter.defaults.get("progression_mode").isJsonPrimitive()) {
            mode = n.chapter.defaults.get("progression_mode").getAsString();
        }
        return mode.equals("flexible");
    }

    /**
     * Whether the chapter itself is open (Pufferfish's Skills category lock). A pack locks a chapter with
     * {@code points.unlocked_by_default: false}; a command stores one override for the player's whole team, so every
     * member sees the same state. Locked chapters are left out of the rail, and their XP sources do not count.
     */
    public static boolean chapterUnlocked(PlayerProgress p, ProgressModel.Chapter c) {
        Boolean override = p.chapterOpen.get(c.id);
        if (override != null) {
            return override;
        }
        return c.points == null || !c.points.has("unlocked_by_default")
                || !c.points.get("unlocked_by_default").isJsonPrimitive()
                || c.points.get("unlocked_by_default").getAsJsonPrimitive().isBoolean()
                && c.points.get("unlocked_by_default").getAsBoolean();
    }

    /**
     * Whether a lock/unlock command changes the chapter's state. Repeating the state it is already in must not run the
     * chapter's reward commands again; an unlock command may hand out items, and an admin may press it twice
     * (2026-10-22 review).
     */
    public static boolean chapterStateChanges(PlayerProgress p, ProgressModel.Chapter c, boolean open) {
        return chapterUnlocked(p, c) != open;
    }

    /**
     * Whether the requirements are met (not considering exclusivity). Besides the connection graph, Pufferfish's
     * Skills gates a skill on points it must have left ({@code required_points}), points already spent in the tree
     * ({@code required_spent_points}) and mods that must be installed ({@code required_mods}).
     * <p>
     * Pufferfish's Skills' {@code CategoryData.getSkillState} answers UNLOCKED first for a skill already taken, so the
     * point gates are not rechecked there. A ranked node follows the same rule: once one rank is taken, its own cost
     * spending must not lock the next rank (2026-10-22 review).
     */
    public boolean unlocked(PlayerProgress p, ProgressModel.Node n) {
        if (!reachable(p, n)) {
            return false;
        }
        if (p.taken.getOrDefault(n.key, 0) > 0) {
            return true;
        }
        return availablePoints(p, n.chapter) >= Math.max(0, n.requiredPoints)
                && p.spent.getOrDefault(key(n.chapter), 0) >= Math.max(0, n.requiredSpentPoints);
    }

    /**
     * Whether the connection graph (and the installed mods) let the node be seen at all. The point gates of
     * {@link #unlocked} are kept out: a skill short of {@code required_points} is drawn as available rather than
     * locked, and only {@link #take} still refuses it (2026-10-22 review). Otherwise a skill that is merely waiting
     * for points looks like one whose requirements are missing.
     */
    public boolean reachable(PlayerProgress p, ProgressModel.Node n) {
        if (!modsLoaded(n.requiredMods)) {
            return false;
        }
        // Pufferfish's Skills roots are available from the start even though connections also point back at them
        if (n.requires.isEmpty() || n.root) {
            return true;
        }
        boolean started = n.requireMode.endsWith("started");
        int met = 0;
        for (String r : n.requires) {
            if (satisfied(p, r, started)) {
                met++;
            }
        }
        if (n.requireMin > 0) {
            return met >= n.requireMin;
        }
        return n.requireMode.startsWith("any") || n.requireMode.equals("one")
                ? met > 0 : met == n.requires.size();
    }

    /** Pufferfish's Skills drops a skill whose required mods are not all installed. */
    private static boolean modsLoaded(List<String> mods) {
        if (mods.isEmpty()) {
            return true;
        }
        try {
            for (String mod : mods) {
                if (!com.kuronami.guide.platform.Services.PLATFORM.isModLoaded(mod)) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException | LinkageError ex) {
            // no platform service (plain unit test): keep the data readable instead of failing the whole tree
            return true;
        }
    }

    private boolean satisfied(PlayerProgress p, String key, boolean startedIsEnough) {
        if (doneOnce(p, key)) {
            return true;
        }
        if (!startedIsEnough) {
            return false;
        }
        ProgressModel.Node n = model.nodes.get(key);
        return n != null && fraction(p, n) > 0;
    }

    public boolean excluded(PlayerProgress p, ProgressModel.Node n) {
        if (doneOnce(p, n.key)) {
            return false;
        }
        int closed = 0;
        for (String other : n.exclusiveWith) {
            if (doneOnce(p, other)) {
                closed++;
            }
        }
        if (closed >= Math.max(1, n.requiredExclusions)) {
            return true;
        }
        // same order as the server's GuideRules.excluded: exclusive_with, then exclusive_root, then the group —
        // a grouped root is still closed by another root being taken
        if (n.chapter.exclusiveRoots.contains(n.key)) {
            for (String root : n.chapter.exclusiveRoots) {
                if (!root.equals(n.key) && doneOnce(p, root)) {
                    return true;
                }
            }
        }
        if (n.exclusiveGroup != null) {
            List<ProgressModel.Node> group = n.chapter.exclusiveGroups.get(n.exclusiveGroup);
            long done = group == null ? 0 : group.stream().filter(g -> doneOnce(p, g.key)).count();
            return done >= n.exclusiveMax;
        }
        return false;
    }

    /**
     * Completed at least once: completed now, taken (skills), or a repeatable quest that already started over. A
     * repeat must not lock the quests after it again or reopen the other side of an exclusive choice.
     */
    public static boolean doneOnce(PlayerProgress p, String key) {
        return p.completed.contains(key) || p.taken.getOrDefault(key, 0) > 0 || p.repeats.getOrDefault(key, 0) > 0;
    }

    /** Whether a node repeats: {@code "repeat": true} or an object. */
    public static boolean repeatable(ProgressModel.Node n) {
        return repeatable(n.json);
    }

    /** The same from raw node JSON, which the client reads before it builds its own node type (2026-10-20). */
    public static boolean repeatable(JsonObject node) {
        JsonElement rep = node.get("repeat");
        return rep != null && (rep.isJsonObject() || (rep.isJsonPrimitive() && rep.getAsJsonPrimitive().isBoolean() && rep.getAsBoolean()));
    }

    /**
     * Whether the player may see a node yet (FTB Quests' hidden quests). Done nodes are always visible. Otherwise
     * {@code visibility.hidden_until} (or the chapter default) decides: "complete" (secret until done),
     * "deps_complete", "deps_visible"; {@code visibility.invisible_until_tasks} shows it after that many tasks;
     * {@code visibility.requires} names nodes that must be done first. Hidden nodes still track progress.
     */
    public boolean visible(PlayerProgress p, ProgressModel.Node n) {
        return visible(p, n, new java.util.HashMap<>());
    }

    /**
     * The same, sharing {@code memo} (node key to answer) with other calls for the same progress. The answer for one
     * node can depend on a whole web of requirements, so a caller that asks about many nodes (the map, item tooltips)
     * passes one memo and each node is worked out once; without it, dense hidden chapters cost exponential time
     * (2026-10-19 review).
     */
    public boolean visible(PlayerProgress p, ProgressModel.Node n, java.util.Map<String, Boolean> memo) {
        return visible(p, n, memo, new java.util.HashSet<>());
    }

    private boolean visible(PlayerProgress p, ProgressModel.Node n, java.util.Map<String, Boolean> memo, java.util.Set<String> path) {
        Boolean known = memo.get(n.key);
        if (known != null) {
            return known;
        }
        if (!path.add(n.key)) {
            // a loop of requirements shows nothing by itself
            return false;
        }
        boolean v = visibleNow(p, n, memo, path);
        path.remove(n.key);
        memo.put(n.key, v);
        return v;
    }

    private boolean visibleNow(PlayerProgress p, ProgressModel.Node n, java.util.Map<String, Boolean> memo, java.util.Set<String> path) {
        if (doneOnce(p, n.key)) {
            return true;
        }
        JsonObject vis = n.json.has("visibility") && n.json.get("visibility").isJsonObject() ? n.json.getAsJsonObject("visibility") : new JsonObject();
        if (vis.has("invisible_until_tasks")) {
            int need = vis.get("invisible_until_tasks").getAsInt();
            int done = 0;
            int counted = 0;
            for (int i = 0; i < n.tasks.size(); i++) {
                // a task kept for a mod that is not here never counts, so it must not hold the node invisible
                if (UnmappedTypes.taskSkipped(n.tasks.get(i))) {
                    continue;
                }
                counted++;
                if (p.task(n.key, i) >= target(n.tasks.get(i))) {
                    done++;
                }
            }
            // the need cannot exceed the tasks that count, or a node with skipped tasks would stay hidden forever
            if (done < Math.min(need, counted)) {
                return false;
            }
        }
        if (vis.has("requires") && vis.get("requires").isJsonObject()) {
            for (JsonElement e : vis.getAsJsonObject("requires").has("nodes") ? vis.getAsJsonObject("requires").getAsJsonArray("nodes") : new com.google.gson.JsonArray()) {
                String r = e.getAsString();
                String key = r.contains(":") ? r : r.contains("/") ? n.chapter.namespace + ":" + r : n.chapter.id + "/" + r;
                if (!doneOnce(p, key)) {
                    return false;
                }
            }
        }
        String until = vis.has("hidden_until") ? vis.get("hidden_until").getAsString()
                : n.chapter.defaults.has("hidden_until") && n.chapter.defaults.get("hidden_until").isJsonPrimitive()
                ? n.chapter.defaults.get("hidden_until").getAsString() : "";
        switch (until) {
            case "complete":
                return false;
            case "deps_complete":
                return unlocked(p, n);
            case "deps_visible":
                for (String r : n.requires) {
                    ProgressModel.Node d = model.nodes.get(r);
                    if (d != null && !visible(p, d, memo, path)) {
                        return false;
                    }
                }
                return true;
            default:
                // like FTB Quests: a node behind requirements shows while at least one of them shows, so a hidden
                // branch keeps what grows from it hidden too (skill trees are exempt: their links run both ways)
                if (n.requires.isEmpty() || n.root || n.chapter.isSkills()) {
                    return true;
                }
                for (String r : n.requires) {
                    ProgressModel.Node d = model.nodes.get(r);
                    if (d == null || visible(p, d, memo, path)) {
                        return true;
                    }
                }
                return false;
        }
    }

    /**
     * Whether a task may move now (FTB Quests' {@code require_sequential_tasks}, 2026-10-20): tasks run in the order
     * they are written, and each waits until the one before it reached its target. The last task still has to be done;
     * the rule only stops a later task from being counted or submitted early. A task an import kept without a handler
     * for its type never opens, and it does not hold the task after it back either (2026-11-01).
     */
    public boolean taskOpen(PlayerProgress p, ProgressModel.Node n, int index) {
        if (index < 0 || index >= n.tasks.size() || UnmappedTypes.taskSkipped(n.tasks.get(index))) {
            return false;
        }
        if (!n.sequentialTasks || index <= 0) {
            return true;
        }
        for (int before = index - 1; before >= 0; before--) {
            JsonObject t = n.tasks.get(before);
            if (UnmappedTypes.taskSkipped(t)) {
                continue;
            }
            return p.task(n.key, before) >= target(t);
        }
        return true;
    }

    /** Share of the node's tasks done, 0..1 (counts weighted by their targets). */
    public double fraction(PlayerProgress p, ProgressModel.Node n) {
        if (n.tasks.isEmpty()) {
            return p.completed.contains(n.key) ? 1 : 0;
        }
        double got = 0;
        double need = 0;
        for (int i = 0; i < n.tasks.size(); i++) {
            JsonObject task = n.tasks.get(i);
            if (UnmappedTypes.taskSkipped(task)) {
                continue;
            }
            long target = target(task);
            got += Math.min(p.task(n.key, i), target);
            need += target;
        }
        return need == 0 ? 0 : got / need;
    }

    /**
     * Whether all (or {@code tasks_required}) non-optional tasks reached their targets. A task an import kept without
     * a handler for its type is not required, so a quest whose only task is such a one still finishes (2026-11-01).
     */
    public boolean tasksDone(PlayerProgress p, ProgressModel.Node n) {
        int done = 0;
        int required = 0;
        for (int i = 0; i < n.tasks.size(); i++) {
            JsonObject t = n.tasks.get(i);
            if (UnmappedTypes.taskSkipped(t)) {
                continue;
            }
            boolean optional = t.has("optional") && t.get("optional").getAsBoolean();
            boolean ok = p.task(n.key, i) >= target(t);
            if (!optional) {
                required++;
                if (ok) {
                    done++;
                }
            }
        }
        int need = n.tasksRequired > 0 ? Math.min(n.tasksRequired, required) : required;
        return done >= need;
    }

    public static long target(JsonObject task) {
        if (task.has("count") && task.get("count").isJsonPrimitive()) {
            return Math.max(1, task.get("count").getAsLong());
        }
        if (task.has("item") && task.get("item").isJsonObject() && task.getAsJsonObject("item").has("count")) {
            return Math.max(1, task.getAsJsonObject("item").get("count").getAsLong());
        }
        if (task.has("amount")) {
            return Math.max(1, task.get("amount").getAsLong());
        }
        if (task.has("ticks") && task.get("ticks").isJsonPrimitive()) {
            return Math.max(1, task.get("ticks").getAsLong());
        }
        return 1;
    }

    /** The world's day counter: {@code ServerLevel#getDayTime() / 24000}. */
    public static long worldDay(long dayTime) {
        return dayTime / 24000L;
    }

    /** Whether {@code reach_day} has its day; day 0 is the first day, so it is reached at once. */
    public static boolean dayReached(long dayTime, long day) {
        return worldDay(dayTime) >= day;
    }

    // ------------------------------------------------------------------ skill points

    /**
     * Where a chapter's experience, level and points live (2026-10-20). Chapters that name the same
     * {@code points.pool} share one progression; the stored key is prefixed so it cannot collide with a chapter id.
     */
    public static String key(ProgressModel.Chapter c) {
        JsonElement pool = c.points == null ? null : c.points.get("pool");
        String name = pool != null && pool.isJsonPrimitive() && pool.getAsJsonPrimitive().isString() ? pool.getAsString() : "";
        return name.isBlank() ? c.id : key(c.id, name);
    }

    /** The client has the chapter id and {@code points.pool} but not the whole chapter. */
    public static String key(String chapterId, String pool) {
        return pool == null || pool.isBlank() ? chapterId : "@pool:" + pool;
    }

    /** Whether several chapters share this chapter's experience, level, points and exchange counter. */
    public static boolean isPooled(ProgressModel.Chapter c) {
        return !key(c).equals(c.id);
    }

    /**
     * Saved progress written before a chapter joined a pool is keyed by the chapter id. On load, fold those values
     * into the pool key so adding {@code points.pool} to an existing chapter does not strand its level, experience,
     * spent points, extra points or exchange count (2026-10-20). The fold is idempotent and also picks up chapters
     * added to a pool later. Two chapters that already had their own values are summed: each was earned separately.
     */
    public static void migratePools(PlayerProgress p, ProgressModel model) {
        Map<String, List<ProgressModel.Chapter>> pools = new LinkedHashMap<>();
        for (ProgressModel.Chapter c : model.chapters.values()) {
            if (isPooled(c)) {
                pools.computeIfAbsent(key(c), k -> new ArrayList<>()).add(c);
            }
        }
        for (Map.Entry<String, List<ProgressModel.Chapter>> e : pools.entrySet()) {
            String pool = e.getKey();
            boolean xp = false;
            double xpSum = p.xp.getOrDefault(pool, 0.0);
            int levelSum = p.level.getOrDefault(pool, 0);
            int spentSum = p.spent.getOrDefault(pool, 0);
            int bonusSum = p.bonus.getOrDefault(pool, 0);
            int exchangeSum = p.exchange.getOrDefault(pool, 0);
            boolean level = p.level.containsKey(pool);
            boolean spent = p.spent.containsKey(pool);
            boolean bonus = p.bonus.containsKey(pool);
            boolean exchange = p.exchange.containsKey(pool);
            for (ProgressModel.Chapter c : e.getValue()) {
                Double x = p.xp.remove(c.id);
                if (x != null) {
                    xpSum += x;
                    xp = true;
                }
                Integer l = p.level.remove(c.id);
                if (l != null) {
                    levelSum += l;
                    level = true;
                }
                Integer s = p.spent.remove(c.id);
                if (s != null) {
                    spentSum += s;
                    spent = true;
                }
                Integer b = p.bonus.remove(c.id);
                if (b != null) {
                    bonusSum += b;
                    bonus = true;
                }
                Integer ex = p.exchange.remove(c.id);
                if (ex != null) {
                    exchangeSum += ex;
                    exchange = true;
                }
            }
            if (xp) {
                p.xp.put(pool, xpSum);
            }
            if (level) {
                p.level.put(pool, levelSum);
            }
            if (spent) {
                p.spent.put(pool, spentSum);
            }
            if (bonus) {
                p.bonus.put(pool, bonusSum);
            }
            if (exchange) {
                p.exchange.put(pool, exchangeSum);
            }
        }
    }

    /**
     * Respec and a one-chapter reset give back only this chapter's nodes, also when they share a pool with other
     * chapters: the pool's spent counter is the sum of every member's taken nodes, so subtracting this chapter's
     * share leaves the others' points spent (2026-10-20 review).
     */
    public static int refundChapterSpent(PlayerProgress p, ProgressModel.Chapter c) {
        int refund = chapterRefund(p, c);
        if (refund > 0) {
            int refunded = refund;
            p.spent.computeIfPresent(key(c), (k, v) -> Math.max(0, v - refunded));
        }
        return refund;
    }

    /** The points a respec would give back now, without changing anything. */
    public static int chapterRefund(PlayerProgress p, ProgressModel.Chapter c) {
        int refund = 0;
        for (ProgressModel.Node n : c.nodes.values()) {
            int taken = p.taken.getOrDefault(n.key, 0);
            if (taken > 0) {
                refund += Math.max(0, n.cost) * taken;
            }
        }
        return refund;
    }

    /**
     * The points a respec would take back: points rewards of the taken ranks, which were paid into the pool's
     * bonus once per taker. Kept separate from {@link #chapterRefund} because this comes out of the bonus while the
     * node costs come back out of spent.
     */
    public static int chapterPointsReward(PlayerProgress p, ProgressModel.Chapter c) {
        int total = 0;
        for (ProgressModel.Node n : c.nodes.values()) {
            int taken = p.taken.getOrDefault(n.key, 0);
            for (int rank = 0; rank < taken; rank++) {
                total += pointsReward(n, rank);
            }
        }
        return total;
    }

    /** The points a node's rank pays, read from the same ranks/rewards shape the rewards code gives out. */
    public static int pointsReward(ProgressModel.Node n, int rank) {
        int total = 0;
        for (JsonObject rw : rewardsOfRank(n, rank)) {
            if (isPoints(rw)) {
                total += pointsAmount(rw);
            }
        }
        return total;
    }

    /**
     * A {@code points} reward's amount, the one reading both paying and revoking use. A missing amount is the
     * historical default of 1; anything that is not a number, or is zero/negative, pays and takes back nothing
     * (2026-10-22 review). Negative values used to be silently clamped on revoke but still paid on grant.
     */
    public static int pointsAmount(JsonObject reward) {
        JsonElement amount = reward.get("amount");
        if (amount == null) {
            return 1;
        }
        if (!amount.isJsonPrimitive() || !amount.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        return Math.max(0, amount.getAsInt());
    }

    /**
     * Takes a skill's points rewards back out of the pool that received them (the same key {@code Rewards} paid into).
     * Only the rewards recorded as paid are taken back, and each record goes with them: a reward whose conditions did
     * not hold at take time was never paid, and taking the rank again after a respec pays it then. Conditions are not
     * judged here (2026-10-22 review).
     */
    public void revokePoints(PlayerProgress p, ProgressModel.Node n, int taken) {
        for (int rank = 0; rank < Math.max(0, taken); rank++) {
            java.util.List<JsonObject> list = rewardsOfRank(n, rank);
            for (int index = 0; index < list.size(); index++) {
                JsonObject rw = list.get(index);
                if (isPoints(rw)
                        && p.paidSkillRewards.remove(SkillRewardPolicy.paidKey(n, rank, index))) {
                    p.bonus.merge(pointsTarget(n, rw), -pointsAmount(rw), Integer::sum);
                }
            }
        }
    }

    private static boolean isPoints(JsonObject rw) {
        String type = rw.has("type") && rw.get("type").isJsonPrimitive() ? rw.get("type").getAsString() : "";
        return type.substring(type.indexOf(':') + 1).equals("points");
    }

    private String pointsTarget(ProgressModel.Node n, JsonObject rw) {
        String c = rw.has("chapter") && rw.get("chapter").isJsonPrimitive() ? rw.get("chapter").getAsString() : "";
        if (c.isEmpty()) {
            return key(n.chapter);
        }
        ProgressModel.Chapter target = model.chapters.get(c);
        return target == null ? c : key(target);
    }

    /** The rewards of one rank, read the same way paying and revoking do. */
    public static List<JsonObject> rewardsOfRank(ProgressModel.Node n, int rank) {
        if (n.ranks > 0 && n.json.has("ranks") && n.json.get("ranks").isJsonArray()) {
            var ranks = n.json.getAsJsonArray("ranks");
            if (!ranks.isEmpty()) {
                JsonElement r = ranks.get(Math.min(rank, ranks.size() - 1));
                List<JsonObject> list = new ArrayList<>();
                if (r.isJsonObject() && r.getAsJsonObject().has("rewards")
                        && r.getAsJsonObject().get("rewards").isJsonArray()) {
                    for (JsonElement e : r.getAsJsonObject().getAsJsonArray("rewards")) {
                        if (e.isJsonObject()) {
                            list.add(e.getAsJsonObject());
                        }
                    }
                }
                return list;
            }
        }
        return n.rewards;
    }

    private static int intOf(JsonObject o, String k, int def) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber()
                ? o.get(k).getAsInt() : def;
    }

    /** A respec's cost in points ({@code points.respec.cost}); 0 when the pack does not charge. */
    public static int respecCost(ProgressModel.Chapter c) {
        return respecCost(c == null ? null : c.points);
    }

    /** The same from raw {@code points}; the client and server share this reading. */
    public static int respecCost(JsonObject points) {
        if (points == null || !points.has("respec") || !points.get("respec").isJsonObject()) {
            return 0;
        }
        JsonObject respec = points.getAsJsonObject("respec");
        if (!respec.has("cost") || !respec.get("cost").isJsonPrimitive()
                || !respec.get("cost").getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        return Math.max(0, respec.get("cost").getAsInt());
    }

    /** Why a screen respec is refused; {@link #ALLOWED} means it may run. */
    public enum RespecRefusal { ALLOWED, LOCKED, NOTHING_TAKEN, NOT_ENOUGH_POINTS }

    /**
     * A screen respec's verdict. {@code pool} is the pool that cannot pay ({@code key(c)} for the chapter itself or a
     * pool a points reward was paid into); it is empty when allowed.
     */
    public record RespecPlan(RespecRefusal refusal, String pool) {
        public boolean allowed() {
            return refusal == RespecRefusal.ALLOWED;
        }
    }

    /**
     * Whether a player may respec this chapter from the screen now: the chapter is open, something is taken, and every
     * pool involved can pay for it. Node refunds go back to this chapter's pool and the points the taken ranks paid are
     * taken out of the pools that received them, so a reward paid to another chapter has to be checked there: otherwise
     * that chapter's points could be spent and the respec would leave it overdrawn (a free skill).
     * The cost stays spent afterwards (a later respec refunds only the nodes), so the fee is never handed back.
     */
    public RespecPlan respecPlan(PlayerProgress p, ProgressModel.Chapter c) {
        if (c == null || !c.isSkills() || !chapterUnlocked(p, c)) {
            return new RespecPlan(RespecRefusal.LOCKED, "");
        }
        int refund = chapterRefund(p, c);
        if (refund <= 0) {
            return new RespecPlan(RespecRefusal.NOTHING_TAKEN, "");
        }
        String own = key(c);
        Map<String, Integer> paidByPool = pointsRewardsByPool(p, c);
        int ownPaid = paidByPool.getOrDefault(own, 0);
        if (availablePoints(p, c) + refund - ownPaid - respecCost(c) < 0) {
            return new RespecPlan(RespecRefusal.NOT_ENOUGH_POINTS, own);
        }
        for (Map.Entry<String, Integer> e : paidByPool.entrySet()) {
            if (e.getKey().equals(own)) {
                continue;
            }
            ProgressModel.Chapter target = chapterByKey(e.getKey());
            if (target != null && availablePoints(p, target) - e.getValue() < 0) {
                return new RespecPlan(RespecRefusal.NOT_ENOUGH_POINTS, e.getKey());
            }
        }
        return new RespecPlan(RespecRefusal.ALLOWED, "");
    }

    /** The screen's and the server's yes/no view of {@link #respecPlan}. */
    public boolean canRespec(PlayerProgress p, ProgressModel.Chapter c) {
        return respecPlan(p, c).allowed();
    }

    /**
     * The points the taken ranks paid, grouped by the pool that received them. Only recorded rewards count: one that
     * was never paid would otherwise refuse a respec with enough points, and then take back points it never paid
     * (2026-10-22 review).
     */
    private Map<String, Integer> pointsRewardsByPool(PlayerProgress p, ProgressModel.Chapter c) {
        Map<String, Integer> paid = new LinkedHashMap<>();
        for (ProgressModel.Node n : c.nodes.values()) {
            int taken = p.taken.getOrDefault(n.key, 0);
            for (int rank = 0; rank < taken; rank++) {
                java.util.List<JsonObject> list = rewardsOfRank(n, rank);
                for (int index = 0; index < list.size(); index++) {
                    JsonObject rw = list.get(index);
                    if (isPoints(rw) && p.paidSkillRewards.contains(SkillRewardPolicy.paidKey(n, rank, index))) {
                        paid.merge(pointsTarget(n, rw), pointsAmount(rw), Integer::sum);
                    }
                }
            }
        }
        return paid;
    }

    private ProgressModel.Chapter chapterByKey(String pool) {
        for (ProgressModel.Chapter c : model.chapters.values()) {
            if (key(c).equals(pool)) {
                return c;
            }
        }
        return null;
    }

    /**
     * A one-chapter reset's stored values: a chapter without a pool also loses its experience, level, spent counter
     * and extra points; a pooled chapter keeps them because they belong to every chapter in the pool. The exchange
     * count always goes (2026-10-20 review).
     */
    public static void resetChapterData(PlayerProgress p, ProgressModel.Chapter c) {
        String key = key(c);
        if (!isPooled(c)) {
            p.xp.remove(key);
            p.level.remove(key);
            p.spent.remove(key);
            p.bonus.remove(key);
        }
        p.exchange.remove(key);
    }

    /**
     * Forgets every stored skill value and the team's chapter overrides, for a full reset. Taken nodes are reset by
     * the caller first (they also give their attributes back), so they are not touched here (2026-10-20 review).
     */
    public static void clearAll(PlayerProgress p) {
        p.xp.clear();
        p.level.clear();
        p.spent.clear();
        p.bonus.clear();
        p.exchange.clear();
        p.chapterOpen.clear();
        p.recent.clear();
    }

    /** Forgets a pool's experience, level, points and exchange count (Pufferfish's Skills' erase for a shared pool). */
    public static void erasePoolData(PlayerProgress p, String pool) {
        p.xp.remove(pool);
        p.level.remove(pool);
        p.spent.remove(pool);
        p.bonus.remove(pool);
        p.exchange.remove(pool);
    }

    /**
     * Pufferfish's Skills' {@code erase_on_death} for one chapter. A chapter without a pool erases its own values and
     * the team's lock override, as {@code removeCategoryData} does. A pooled chapter has no values of its own:
     * its whole pool is erased (experience, level, points, bonus and exchange) and every chapter in it loses its
     * lock override (Pufferfish's Skills has no pool equivalent).
     */
    public static void eraseChapterData(PlayerProgress p, ProgressModel model, ProgressModel.Chapter c) {
        String pool = key(c);
        if (!isPooled(c)) {
            p.xp.remove(c.id);
            p.level.remove(c.id);
            p.spent.remove(c.id);
            p.bonus.remove(c.id);
            p.exchange.remove(c.id);
            p.chapterOpen.remove(c.id);
            return;
        }
        for (ProgressModel.Chapter other : model.chapters.values()) {
            if (pool.equals(key(other))) {
                p.chapterOpen.remove(other.id);
            }
        }
        erasePoolData(p, pool);
    }

    /**
     * Pufferfish's Skills' scoreboard reward context: how many skills of this node's definition are unlocked. Skills
     * sharing a {@code definition} share its reward, so the score is the count of taken nodes of that definition.
     * Data without a definition counts the node itself as one.
     */
    public static int definitionCount(PlayerProgress p, ProgressModel.Node n) {
        if (n.definition == null || n.definition.isEmpty()) {
            return p.taken.getOrDefault(n.key, 0) > 0 ? 1 : 0;
        }
        int count = 0;
        for (ProgressModel.Node other : n.chapter.nodes.values()) {
            if (n.definition.equals(other.definition) && p.taken.getOrDefault(other.key, 0) > 0) {
                count++;
            }
        }
        return count;
    }

    /**
     * A skill chapter's exchange settings ({@code points.exchange}). {@code cost} is the first purchase's price;
     * {@code curve} is Pufferfish's {@code cost_per_level} (a {@code values} array or an {@code expression} of
     * {@code level}), and {@link #costAt(int)} evaluates it at the number of purchases already made.
     */
    public record Exchange(int cost, int limit, JsonElement curve) {
        public Exchange(int cost, int limit) {
            this(cost, limit, null);
        }

        public int costAt(int level) {
            if (curve == null || !curve.isJsonObject()) {
                return cost;
            }
            JsonObject c = curve.getAsJsonObject();
            String type = c.has("type") && c.get("type").isJsonPrimitive() ? c.get("type").getAsString() : "";
            // a pack may write the curve without its "data" block (or with a non-object one): use the fixed cost
            JsonElement data = c.get("data");
            if (data == null || !data.isJsonObject()) {
                return cost;
            }
            JsonObject d = data.getAsJsonObject();
            if (type.equals("values") && d.has("values") && d.get("values").isJsonArray()) {
                var values = d.getAsJsonArray("values");
                if (values.isEmpty()) {
                    return cost;
                }
                JsonElement v = values.get(Math.max(0, Math.min(level, values.size() - 1)));
                return v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()
                        ? Math.max(0, v.getAsInt()) : cost;
            }
            if (type.equals("expression") && d.has("expression") && d.get("expression").isJsonPrimitive()) {
                String expr = d.get("expression").getAsString();
                // a pack's formula is data, not code: a huge or deeply nested one is unusable, not worth crashing on
                if (Expression.tooComplex(expr)) {
                    return cost;
                }
                try {
                    Expression e = EXCHANGE_CURVES.computeIfAbsent(expr, Expression::parse);
                    double value = e.eval(Map.of("level", (double) level));
                    return Double.isFinite(value) ? Math.max(0, (int) Math.round(value)) : cost;
                } catch (RuntimeException | StackOverflowError ex) {
                    return cost;
                }
            }
            return cost;
        }
    }

    public static Exchange exchangeOf(ProgressModel.Chapter c) {
        return exchangeOf(c == null ? null : c.points);
    }

    /** The same settings from the raw {@code points} block, so the client and server read them once. */
    public static Exchange exchangeOf(JsonObject points) {
        if (points == null || !points.has("exchange") || !points.get("exchange").isJsonObject()) {
            return new Exchange(0, Integer.MAX_VALUE);
        }
        JsonObject exchange = points.getAsJsonObject("exchange");
        JsonElement curve = exchange.get("cost_per_level");
        int cost = exchange.has("xp_levels") && exchange.get("xp_levels").isJsonPrimitive()
                && exchange.get("xp_levels").getAsJsonPrimitive().isNumber()
                ? Math.max(1, exchange.get("xp_levels").getAsInt()) : 0;
        int limit = exchange.has("level_limit") && exchange.get("level_limit").isJsonPrimitive()
                && exchange.get("level_limit").getAsJsonPrimitive().isNumber()
                ? exchange.get("level_limit").getAsInt() : Integer.MAX_VALUE;
        Exchange e = new Exchange(cost, limit, curve);
        if (curve != null && cost <= 0) {
            cost = e.costAt(0);
            e = new Exchange(cost, limit, curve);
        }
        return e;
    }

    /** The price of the next exchange purchase for this player (the curve is evaluated at the purchases already made). */
    public static int exchangeCost(PlayerProgress p, ProgressModel.Chapter c) {
        Exchange e = exchangeOf(c);
        return e.costAt(p.exchange.getOrDefault(key(c), 0));
    }

    /** Whether one exchange purchase is allowed now: open chapter, levels to pay, and the limit counted per pool. */
    public static boolean canExchange(PlayerProgress p, ProgressModel.Chapter c, int playerLevel) {
        if (c == null || !c.isSkills() || !chapterUnlocked(p, c)) {
            return false;
        }
        Exchange e = exchangeOf(c);
        int used = p.exchange.getOrDefault(key(c), 0);
        int cost = e.costAt(used);
        if (cost <= 0 || playerLevel < cost) {
            return false;
        }
        return used < e.limit();
    }

    private static int levelLimit(JsonObject points) {
        return points != null && points.has("level_limit") && points.get("level_limit").isJsonPrimitive()
                && points.get("level_limit").getAsJsonPrimitive().isNumber()
                ? points.get("level_limit").getAsInt() : Integer.MAX_VALUE;
    }

    /** Records one exchange purchase: the counter and the extra point both live on the pool key. */
    public static void applyExchange(PlayerProgress p, ProgressModel.Chapter c) {
        String key = key(c);
        p.exchange.merge(key, 1, Integer::sum);
        p.bonus.merge(key, 1, Integer::sum);
    }

    /** Points that can be spent now in a skill chapter. */
    public int availablePoints(PlayerProgress p, ProgressModel.Chapter c) {
        JsonObject pts = c.points == null ? new JsonObject() : c.points;
        int start = intOf(pts, "start", 0);
        String key = key(c);
        int earned = p.level.getOrDefault(key, 0);
        int total = start + earned + p.bonus.getOrDefault(key, 0);
        total = Math.min(total, intOf(pts, "spent_limit", Integer.MAX_VALUE));
        return Math.max(0, total - p.spent.getOrDefault(key, 0));
    }

    /**
     * Experience needed to go from {@code level} to the next one (Pufferfish: expression of "level", or a
     * {@code values} list read at {@code min(level, size - 1)}). Each requirement is a whole number, rounded the way
     * Pufferfish's Skills rounds it, so a level converted from Pufferfish's total and the level-ups that follow agree
     * (2026-10-20). A requirement is never below 1.
     */
    public double experienceForLevel(ProgressModel.Chapter c, int level) {
        JsonElement per = c.points == null ? null : c.points.get("per_level");
        if (per == null) {
            return 100;
        }
        if (per.isJsonPrimitive() && per.getAsJsonPrimitive().isNumber()) {
            return Math.max(1, Math.round(per.getAsDouble()));
        }
        if (per.isJsonObject() && per.getAsJsonObject().has("data") && per.getAsJsonObject().get("data").isJsonObject()) {
            JsonObject data = per.getAsJsonObject().getAsJsonObject("data");
            if (data.has("values") && data.get("values").isJsonArray()) {
                var values = data.getAsJsonArray("values");
                if (values.isEmpty()) {
                    return 100;
                }
                long need = 100;
                for (int i = 0; i <= Math.max(0, Math.min(level, values.size() - 1)); i++) {
                    JsonElement v = values.get(i);
                    if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
                        need = v.getAsLong();
                    }
                }
                return Math.max(1, need);
            }
        }
        String expr = per.isJsonPrimitive() ? per.getAsString()
                : per.isJsonObject() && per.getAsJsonObject().has("data") && per.getAsJsonObject().getAsJsonObject("data").has("expression")
                ? per.getAsJsonObject().getAsJsonObject("data").get("expression").getAsString()
                : "100";
        // a pack's formula is data, not code: a huge, deeply nested or broken one falls back to the default cost the
        // same way the exchange curve does, instead of throwing or leaving the player stuck at their level
        if (Expression.tooComplex(expr)) {
            return 100;
        }
        try {
            Expression e = curves.computeIfAbsent(c.id + "|" + expr, k -> Expression.parse(expr));
            double value = e.eval(Map.of("level", (double) level));
            return Double.isFinite(value) ? Math.max(1, Math.round(value)) : 100;
        } catch (RuntimeException | StackOverflowError ex) {
            return 100;
        }
    }

    /**
     * Adds experience to a skill chapter, levelling up as needed. Returns the number of levels gained.
     * Stops adding once nothing in the chapter can be taken any more (players asked for this, see REQUESTS.md).
     */
    public int addExperience(PlayerProgress p, ProgressModel.Chapter c, double amount) {
        if (amount <= 0 || nothingLeft(p, c)) {
            return 0;
        }
        int limit = levelLimit(c.points);
        String key = key(c);
        int lvl = p.level.getOrDefault(key, 0);
        // Pufferfish's Skills' points.stop_when_maxed: at the cap no more experience is taken at all
        if (lvl >= limit && ProgressModel.boolOf(c.points, "stop_when_maxed")) {
            return 0;
        }
        double x = p.xp.getOrDefault(key, 0.0) + amount;
        // one division per constant run instead of one iteration per level: a huge grant must not loop per level.
        // PointsDecl reads the same curve shapes as experienceForLevel above (number, values list, expression).
        PointsDecl.LevelSpend spent = PointsDecl.ofPoints(c.points).spendExperience(lvl, x, limit);
        lvl = spent.level();
        x = spent.xp();
        int gained = spent.gained();
        if (lvl >= limit && ProgressModel.boolOf(c.points, "stop_when_maxed")) {
            x = 0;
        }
        p.level.put(key, lvl);
        p.xp.put(key, x);
        return gained;
    }

    /** True when every node of the chapter is taken or excluded, so more points would be wasted. */
    public boolean nothingLeft(PlayerProgress p, ProgressModel.Chapter c) {
        for (ProgressModel.Node n : c.nodes.values()) {
            State s = state(p, n);
            if (s != State.DONE && s != State.EXCLUDED) {
                return false;
            }
        }
        return true;
    }

    /** Spends points on a skill node if allowed. Returns true if it was taken. */
    /**
     * After a claim: whether the quest starts over ({@code "repeat": {"cooldown": seconds, "max": n}}). Quests without
     * tasks only repeat with a cooldown, or they would complete again in the same tick forever.
     * <p>
     * A {@code reset} of "daily" or "weekly" replaces the cooldown: the round is not cleared now, only the day it may
     * be cleared on is recorded ({@link #sweepResets} does it when that day comes). {@code day} is the world day
     * ({@link #worldDay}).
     */
    public boolean repeatAfterClaim(PlayerProgress p, ProgressModel.Node n, long now, long day) {
        if (!repeatable(n)) {
            return false;
        }
        JsonElement rep = n.json.get("repeat");
        JsonObject r = rep.isJsonObject() ? rep.getAsJsonObject() : new JsonObject();
        int max = repeatMax(n.json);
        int done = p.repeats.getOrDefault(n.key, 0);
        // max = how many times the quest can be done in total
        if (done + 1 >= max) {
            return false;
        }
        String reset = reset(n.json);
        if (!reset.isEmpty()) {
            // cooldown is not read at all here: the next round waits for the reset boundary instead
            p.resetAt.put(n.key, resetBoundary(day, reset));
            return false;
        }
        long cooldown = r.has("cooldown") ? r.get("cooldown").getAsLong() : 0;
        // without a required task that must be done again (an action, not a state), only a cooldown keeps it from
        // completing again at once: quests with no required tasks, or with only "being somewhere / having something" tasks
        if (cooldown <= 0 && !hasRepeatableWork(n)) {
            return false;
        }
        p.repeats.put(n.key, done + 1);
        p.clearRound(n.key);
        if (cooldown > 0) {
            p.cooldown.put(n.key, now + cooldown * 1000);
        }
        return true;
    }

    /**
     * A repeatable quest with no rewards has no claim click that would start it over, so its completion does
     * (2026-10-20). Quests with rewards keep the old order: the claim after the last reward resets them.
     */
    public boolean repeatAfterCompletion(PlayerProgress p, ProgressModel.Node n, long now, long day) {
        if (!n.rewards.isEmpty()) {
            return false;
        }
        return repeatAfterClaim(p, n, now, day);
    }

    /**
     * The repeat reset written on a node: "daily", "weekly", or "" when it is absent or unreadable. Only a repeat
     * object has one; {@code "repeat": true} never resets on a schedule.
     */
    public static String reset(JsonObject node) {
        JsonElement rep = node.get("repeat");
        if (rep == null || !rep.isJsonObject()) {
            return "";
        }
        JsonElement reset = rep.getAsJsonObject().get("reset");
        if (reset == null || !reset.isJsonPrimitive() || !reset.getAsJsonPrimitive().isString()) {
            return "";
        }
        String value = reset.getAsString();
        return value.equals("daily") || value.equals("weekly") ? value : "";
    }

    /** The first day a reset round may start again: the next day for daily, the next 7-day boundary for weekly. */
    public static long resetBoundary(long day, String reset) {
        return "weekly".equals(reset) ? (day / 7 + 1) * 7 : day + 1;
    }

    /**
     * Clears every round whose reset boundary has come, called from the 20-tick scan. A round is cleared only while
     * {@code repeats + 1 < max}, so the total number of completions still ends at {@code max}. Entries for nodes that
     * are no longer in the model are dropped. Returns whether anything changed.
     */
    public boolean sweepResets(PlayerProgress p, ProgressModel model, long day) {
        boolean changed = false;
        var it = p.resetAt.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ProgressModel.Node n = model.nodes.get(e.getKey());
            if (n == null) {
                it.remove();
                changed = true;
                continue;
            }
            if (day < e.getValue()) {
                continue;
            }
            it.remove();
            changed = true;
            // a pack that dropped the repeat (or the reset) keeps the completed round: only a node that still asks
            // for a scheduled round is cleared, or the entry alone would make it repeatable again
            if (!repeatable(n) || reset(n.json).isEmpty()) {
                continue;
            }
            int done = p.repeats.getOrDefault(n.key, 0);
            int max = repeatMax(n.json);
            if (done + 1 < max) {
                p.repeats.put(n.key, done + 1);
                p.clearRound(n.key);
            }
        }
        return changed;
    }

    /** A repeat's total number of completions; unlimited when it is absent or unreadable. */
    public static int repeatMax(JsonObject node) {
        JsonElement rep = node.get("repeat");
        if (rep == null || !rep.isJsonObject()) {
            return Integer.MAX_VALUE;
        }
        return PackNumbers.savedInt(rep.getAsJsonObject().get("max"), Integer.MAX_VALUE);
    }

    /**
     * Tasks a player must do again after a repeat: kills, checkmarks and hand-ins. Item tasks of repeatable quests are
     * hand-ins (see {@link #consumes}); position, advancement, stat and stage tasks would be met again immediately.
     */
    static boolean hasRepeatableWork(ProgressModel.Node n) {
        for (JsonObject t : n.tasks) {
            boolean optional = t.has("optional") && t.get("optional").getAsBoolean();
            String type = t.has("type") ? t.get("type").getAsString() : "";
            if (!optional && (type.equals("kill") || type.equals("checkmark") || type.equals("item") || type.equals("xp"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether an item task takes the items (a Submit button) instead of checking the inventory. Repeatable quests
     * always consume: otherwise the items still held would complete the quest again right after each repeat.
     */
    public static boolean consumes(ProgressModel.Node n, JsonObject task) {
        String type = task.has("type") ? task.get("type").getAsString() : "";
        if (type.equals("xp")) {
            return true;
        }
        boolean consume = task.has("consume") && task.get("consume").isJsonPrimitive()
                ? task.get("consume").getAsBoolean() : n.chapter.defaultConsume;
        return type.equals("item") && (repeatable(n) || consume);
    }

    /** Respec works only inside an unlocked chapter, however the request reached the server (2026-10-22 review). */
    public static boolean respecAllowed(PlayerProgress p, ProgressModel.Chapter c) {
        return chapterUnlocked(p, c);
    }

    /**
     * An item task from FTB Quests' {@code only_from_crafting}: the inventory scan must leave it alone and only a
     * crafting result moves it (2026-10-22 release review).
     */
    public static boolean craftedOnly(JsonObject task) {
        return ProgressModel.boolOf(task, "only_from_crafting");
    }

    public boolean take(PlayerProgress p, ProgressModel.Node n) {
        // skill nodes with tasks are quests inside a skill chapter: they are claimed, not taken
        if (state(p, n) != State.CLAIM || !n.chapter.isSkills() || !n.tasks.isEmpty()) {
            return false;
        }
        p.spent.merge(key(n.chapter), Math.max(0, n.cost), Integer::sum);
        p.taken.merge(n.key, 1, Integer::sum);
        return true;
    }
}
