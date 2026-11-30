package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Game-independent progress storage. Everything lives in a bucket named by an owner: a player uuid, a team id or a
 * world id. Values are filed by the owner declared on their ValueDecl; item progress is team-wide unless the item is
 * shared:false, in which case it is filed under the player.
 */
public final class GuideState {

    public enum Scope { PLAYER, TEAM, WORLD }

    /** The acting player and the ids of the buckets their values resolve to. */
    public record Actor(String playerId, String teamId, String worldId) {
        public String id(Scope scope) {
            return switch (scope) {
                case PLAYER -> playerId;
                case TEAM -> teamId;
                case WORLD -> worldId;
            };
        }
    }

    /** Both clocks are kept: game ticks for world progression, real milliseconds for resets measured in seconds. */
    public record Time(long gameTick, long realTimeMillis) {
    }

    /** When a stage was completed, on both clocks. */
    public record StepTime(long gameTick, long realTimeMillis) {
    }

    /** One pending daily/weekly round: the world day its stage may start again. */
    public record ResetAt(Actor actor, long day) {
    }

    /** A scheduled reset exposed to the sweep, with the bucket already resolved. */
    public record PendingReset(Actor actor, Scope scope, String itemKey, int stage, long day) {
    }

    /** A value's v1 point triple plus the extra points and exchange count that share its pool key. */
    public static final class PointProgress {
        double experience;
        int level;
        int spent;
        int bonus;
        int exchanges;
    }

    /** Each stage has its own task list, so a counter is identified by both indices. */
    public record TaskKey(int stage, int task) {
    }

    /** One item's progress inside one bucket. */
    public static final class ItemProgress {
        private final Map<Integer, StepTime> stageTimes = new LinkedHashMap<>();
        private final Map<TaskKey, Long> tasks = new LinkedHashMap<>();
        private final Map<Integer, ResetAt> resetAt = new LinkedHashMap<>();
        private final Set<String> claimedRewards = new LinkedHashSet<>();
        private int repeats;
        private int completions;

        public Map<Integer, StepTime> stageTimes() {
            return Collections.unmodifiableMap(stageTimes);
        }

        public Map<TaskKey, Long> tasks() {
            return Collections.unmodifiableMap(tasks);
        }

        public Set<String> claimedRewards() {
            return Collections.unmodifiableSet(claimedRewards);
        }

        public int repeats() {
            return repeats;
        }

        public int completions() {
            return completions;
        }
    }

    private static final class Bucket {
        final Map<String, Double> values = new LinkedHashMap<>();
        final Map<String, PointProgress> points = new LinkedHashMap<>();
        final Map<String, ItemProgress> items = new LinkedHashMap<>();
    }

    private final Map<String, Bucket> buckets = new LinkedHashMap<>();

    private static String bucketKey(Scope scope, String id) {
        return scope.name() + ":" + (id == null ? "" : id);
    }

    private Bucket bucket(Scope scope, String id) {
        return buckets.computeIfAbsent(bucketKey(scope, id), k -> new Bucket());
    }

    // ---------------------------------------------------------------- values

    public double value(Actor actor, String name, Scope scope, double start) {
        Double v = bucket(scope, actor.id(scope)).values.get(name);
        return v == null ? start : v;
    }

    public void setValue(Actor actor, String name, Scope scope, double value) {
        bucket(scope, actor.id(scope)).values.put(name, value);
    }

    public double addValue(Actor actor, String name, Scope scope, double start, double delta, Double max) {
        double v = value(actor, name, scope, start) + delta;
        if (max != null && v > max) {
            v = max;
        }
        setValue(actor, name, scope, v);
        return v;
    }

    // ---------------------------------------------------------------- points

    /** Chapters naming the same pool resolve to the same value name, so the triple is shared by construction. */
    public PointProgress pointProgress(Actor actor, String name, Scope scope) {
        return bucket(scope, actor.id(scope)).points.computeIfAbsent(name, k -> new PointProgress());
    }

    public double experience(Actor actor, String name, Scope scope) {
        return pointProgress(actor, name, scope).experience;
    }

    public int level(Actor actor, String name, Scope scope) {
        return pointProgress(actor, name, scope).level;
    }

    public int spent(Actor actor, String name, Scope scope) {
        return pointProgress(actor, name, scope).spent;
    }

    public int bonus(Actor actor, String name, Scope scope) {
        return pointProgress(actor, name, scope).bonus;
    }

    public int exchanges(Actor actor, String name, Scope scope) {
        return pointProgress(actor, name, scope).exchanges;
    }

    public void setLevelAndExperience(Actor actor, String name, Scope scope, int level, double experience) {
        PointProgress p = pointProgress(actor, name, scope);
        p.level = level;
        p.experience = experience;
    }

    /** Spending and refunding use the same counter; it never goes negative. */
    public void addSpent(Actor actor, String name, Scope scope, int delta) {
        PointProgress p = pointProgress(actor, name, scope);
        p.spent = Math.max(0, p.spent + delta);
    }

    /** Point rewards and exchange grants live here; revoking a paid reward takes them back. */
    public void addBonus(Actor actor, String name, Scope scope, int delta) {
        PointProgress p = pointProgress(actor, name, scope);
        p.bonus = Math.max(0, p.bonus + delta);
    }

    public void incrementExchange(Actor actor, String name, Scope scope) {
        pointProgress(actor, name, scope).exchanges++;
    }

    public void clearPoints(Actor actor, String name, Scope scope) {
        bucket(scope, actor.id(scope)).points.remove(name);
    }

    // ---------------------------------------------------------------- items

    public ItemProgress progress(Actor actor, String itemKey, Scope scope) {
        return bucket(scope, actor.id(scope)).items.computeIfAbsent(itemKey, k -> new ItemProgress());
    }

    public StepTime stageTime(Actor actor, String itemKey, Scope scope, int index) {
        return progress(actor, itemKey, scope).stageTimes.get(index);
    }

    public long task(Actor actor, String itemKey, Scope scope, int stage, int task) {
        Long v = progress(actor, itemKey, scope).tasks.get(new TaskKey(stage, task));
        return v == null ? 0 : v;
    }

    public void advanceTask(Actor actor, String itemKey, Scope scope, int stage, int task, long delta) {
        ItemProgress p = progress(actor, itemKey, scope);
        TaskKey key = new TaskKey(stage, task);
        long next = p.tasks.getOrDefault(key, 0L) + delta;
        p.tasks.put(key, Math.max(0, next));
    }

    public void clearTasks(Actor actor, String itemKey, Scope scope) {
        progress(actor, itemKey, scope).tasks.clear();
    }

    public void markStageDone(Actor actor, String itemKey, Scope scope, int index, Time now) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.stageTimes.put(index, new StepTime(now.gameTick(), now.realTimeMillis()));
        p.completions++;
    }

    public int repeats(Actor actor, String itemKey, Scope scope) {
        return progress(actor, itemKey, scope).repeats;
    }

    public void incrementRepeats(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.repeats++;
    }

    public int completions(Actor actor, String itemKey, Scope scope) {
        return progress(actor, itemKey, scope).completions;
    }

    public boolean rewardClaimed(Actor actor, String itemKey, Scope scope, String rewardId) {
        return progress(actor, itemKey, scope).claimedRewards.contains(rewardId);
    }

    public void claimReward(Actor actor, String itemKey, Scope scope, String rewardId) {
        progress(actor, itemKey, scope).claimedRewards.add(rewardId);
    }

    // ---------------------------------------------------------------- scheduled rounds

    /** Records the day a daily/weekly stage may start again; the round is not cleared now. */
    public void setResetAt(Actor actor, String itemKey, Scope scope, int stage, long day) {
        progress(actor, itemKey, scope).resetAt.put(stage, new ResetAt(actor, day));
    }

    public Long resetAt(Actor actor, String itemKey, Scope scope, int stage) {
        ResetAt at = progress(actor, itemKey, scope).resetAt.get(stage);
        return at == null ? null : at.day();
    }

    public boolean clearResetAt(Actor actor, String itemKey, Scope scope, int stage) {
        return progress(actor, itemKey, scope).resetAt.remove(stage) != null;
    }

    public List<PendingReset> pendingResets() {
        List<PendingReset> out = new ArrayList<>();
        for (Map.Entry<String, Bucket> b : buckets.entrySet()) {
            Scope scope = scopeOf(b.getKey());
            String id = idOf(b.getKey());
            if (scope == null || id == null) {
                continue;
            }
            for (Map.Entry<String, ItemProgress> i : b.getValue().items.entrySet()) {
                for (Map.Entry<Integer, ResetAt> r : i.getValue().resetAt.entrySet()) {
                    out.add(new PendingReset(r.getValue().actor(), scope, i.getKey(), r.getKey(), r.getValue().day()));
                }
            }
        }
        return List.copyOf(out);
    }

    /** The boundary arrived: clear that stage's round so it can be done again, keeping the total repeat count. */
    public void clearStage(Actor actor, String itemKey, Scope scope, int stage) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.resetAt.remove(stage);
        p.stageTimes.remove(stage);
        p.tasks.keySet().removeIf(k -> k.stage() == stage);
        String prefix = itemKey + "#" + stage + "#";
        p.claimedRewards.removeIf(r -> r.startsWith(prefix));
        p.repeats++;
    }

    /** A respec gives every stage back, but keeps the repeat count as the old tree did. */
    public void clearTaken(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.resetAt.clear();
        p.stageTimes.clear();
        p.tasks.clear();
        p.claimedRewards.clear();
        p.completions = 0;
    }

    // ---------------------------------------------------------------- JSON

    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        JsonObject allBuckets = new JsonObject();
        for (Map.Entry<String, Bucket> b : buckets.entrySet()) {
            JsonObject data = new JsonObject();
            JsonObject values = new JsonObject();
            b.getValue().values.forEach(values::addProperty);
            data.add("values", values);
            JsonObject points = new JsonObject();
            b.getValue().points.forEach((name, p) -> {
                JsonObject one = new JsonObject();
                one.addProperty("xp", p.experience);
                one.addProperty("level", p.level);
                one.addProperty("spent", p.spent);
                one.addProperty("bonus", p.bonus);
                one.addProperty("exchanges", p.exchanges);
                points.add(name, one);
            });
            data.add("points", points);
            JsonObject items = new JsonObject();
            for (Map.Entry<String, ItemProgress> i : b.getValue().items.entrySet()) {
                ItemProgress p = i.getValue();
                JsonObject item = new JsonObject();
                JsonObject stages = new JsonObject();
                p.stageTimes.forEach((index, t) -> {
                    JsonObject at = new JsonObject();
                    at.addProperty("tick", t.gameTick());
                    at.addProperty("real", t.realTimeMillis());
                    stages.add(String.valueOf(index), at);
                });
                item.add("stages", stages);
                JsonObject tasks = new JsonObject();
                p.tasks.forEach((key, count) -> tasks.addProperty(key.stage() + ":" + key.task(), count));
                item.add("tasks", tasks);
                JsonObject resetAt = new JsonObject();
                p.resetAt.forEach((stage, at) -> {
                    JsonObject one = new JsonObject();
                    one.addProperty("player", at.actor().playerId());
                    one.addProperty("team", at.actor().teamId());
                    one.addProperty("world", at.actor().worldId());
                    one.addProperty("day", at.day());
                    resetAt.add(String.valueOf(stage), one);
                });
                item.add("reset_at", resetAt);
                JsonArray rewards = new JsonArray();
                p.claimedRewards.forEach(rewards::add);
                item.add("rewards", rewards);
                item.addProperty("repeats", p.repeats);
                item.addProperty("completions", p.completions);
                items.add(i.getKey(), item);
            }
            data.add("items", items);
            allBuckets.add(b.getKey(), data);
        }
        root.add("buckets", allBuckets);
        return root;
    }

    /** Reads a saved state. Bad or partial input is skipped rather than thrown, so a corrupt save cannot trap a player. */
    public static GuideState fromJson(JsonObject o) {
        GuideState state = new GuideState();
        if (o == null) {
            return state;
        }
        JsonObject all = obj(o.get("buckets"));
        if (all == null) {
            return state;
        }
        for (Map.Entry<String, JsonElement> entry : all.entrySet()) {
            Scope scope = scopeOf(entry.getKey());
            String id = idOf(entry.getKey());
            if (scope == null || id == null) {
                continue;
            }
            JsonObject data = obj(entry.getValue());
            if (data == null) {
                continue;
            }
            Bucket bucket = state.bucket(scope, id);
            JsonObject values = obj(data.get("values"));
            if (values != null) {
                for (Map.Entry<String, JsonElement> v : values.entrySet()) {
                    JsonElement e = v.getValue();
                    if (e != null && e.isJsonPrimitive()) {
                        double n = doubleOr(e, Double.NaN);
                        if (!Double.isNaN(n)) {
                            bucket.values.put(v.getKey(), n);
                        }
                    }
                }
            }
            JsonObject points = obj(data.get("points"));
            if (points != null) {
                for (Map.Entry<String, JsonElement> p : points.entrySet()) {
                    JsonObject one = obj(p.getValue());
                    if (one == null) {
                        continue;
                    }
                    PointProgress progress = new PointProgress();
                    progress.experience = doubleOr(one.get("xp"), 0);
                    progress.level = (int) Math.max(0, longOr(one.get("level"), 0));
                    progress.spent = (int) Math.max(0, longOr(one.get("spent"), 0));
                    progress.bonus = (int) Math.max(0, longOr(one.get("bonus"), 0));
                    progress.exchanges = (int) Math.max(0, longOr(one.get("exchanges"), 0));
                    bucket.points.put(p.getKey(), progress);
                }
            }
            JsonObject items = obj(data.get("items"));
            if (items != null) {
                for (Map.Entry<String, JsonElement> i : items.entrySet()) {
                    JsonObject item = obj(i.getValue());
                    if (item == null) {
                        continue;
                    }
                    ItemProgress p = new ItemProgress();
                    JsonObject stages = obj(item.get("stages"));
                    if (stages != null) {
                        for (Map.Entry<String, JsonElement> s : stages.entrySet()) {
                            Integer index = intOr(s.getKey());
                            JsonObject at = obj(s.getValue());
                            if (index != null && at != null) {
                                p.stageTimes.put(index, new StepTime(
                                        longOr(at.get("tick"), 0L), longOr(at.get("real"), 0L)));
                            }
                        }
                    }
                    JsonObject tasks = obj(item.get("tasks"));
                    if (tasks != null) {
                        for (Map.Entry<String, JsonElement> t : tasks.entrySet()) {
                            TaskKey key = taskKey(t.getKey());
                            if (key != null) {
                                p.tasks.put(key, longOr(t.getValue(), 0L));
                            }
                        }
                    }
                    JsonObject resetAt = obj(item.get("reset_at"));
                    if (resetAt != null) {
                        for (Map.Entry<String, JsonElement> r : resetAt.entrySet()) {
                            Integer stage = intOr(r.getKey());
                            JsonObject at = obj(r.getValue());
                            if (stage != null && at != null) {
                                Actor actor = new Actor(str(at.get("player")), str(at.get("team")), str(at.get("world")));
                                p.resetAt.put(stage, new ResetAt(actor, longOr(at.get("day"), 0L)));
                            }
                        }
                    }
                    JsonArray rewards = arr(item.get("rewards"));
                    if (rewards != null) {
                        for (JsonElement r : rewards) {
                            if (r != null && r.isJsonPrimitive() && r.getAsJsonPrimitive().isString()) {
                                p.claimedRewards.add(r.getAsString());
                            }
                        }
                    }
                    p.repeats = (int) Math.max(0, longOr(item.get("repeats"), 0L));
                    p.completions = (int) Math.max(0, longOr(item.get("completions"), 0L));
                    bucket.items.put(i.getKey(), p);
                }
            }
        }
        return state;
    }

    private static Scope scopeOf(String key) {
        if (key == null) {
            return null;
        }
        int colon = key.indexOf(':');
        if (colon < 0) {
            return null;
        }
        try {
            return Scope.valueOf(key.substring(0, colon));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String idOf(String key) {
        int colon = key == null ? -1 : key.indexOf(':');
        return colon < 0 ? null : key.substring(colon + 1);
    }

    private static JsonObject obj(JsonElement e) {
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static JsonArray arr(JsonElement e) {
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
    }

    private static String str(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static Integer intOr(String s) {
        try {
            return Integer.valueOf(s);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static TaskKey taskKey(String s) {
        if (s == null) {
            return null;
        }
        int colon = s.indexOf(':');
        Integer stage = intOr(colon < 0 ? s : s.substring(0, colon));
        Integer task = colon < 0 ? null : intOr(s.substring(colon + 1));
        return stage == null || task == null ? null : new TaskKey(stage, task);
    }

    private static long longOr(JsonElement e, long fallback) {
        if (e == null || !e.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return e.getAsJsonPrimitive().isNumber() ? e.getAsLong() : Long.parseLong(e.getAsString());
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static double doubleOr(JsonElement e, double fallback) {
        if (e == null || !e.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : Double.parseDouble(e.getAsString());
        } catch (RuntimeException ex) {
            return fallback;
        }
    }
}
