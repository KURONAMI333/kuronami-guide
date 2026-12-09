package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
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

    /** Both clocks are kept: the world's day time for calendar rounds, real milliseconds for resets measured in seconds. */
    public record Time(long gameTick, long realTimeMillis, long dayTime) {
        /** A caller without a world clock uses its game tick as the day time, as the pure tests do. */
        public Time(long gameTick, long realTimeMillis) {
            this(gameTick, realTimeMillis, gameTick);
        }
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

        public int level() {
            return level;
        }

        public int spent() {
            return spent;
        }

        public int bonus() {
            return bonus;
        }

        public int exchanges() {
            return exchanges;
        }
    }

    /** Each stage has its own task list, so a counter is identified by both indices. */
    public record TaskKey(int stage, int task) {
    }

    /** One item's progress inside one bucket. */
    public static final class ItemProgress {
        private final Map<Integer, StepTime> stageTimes = new LinkedHashMap<>();
        private final Map<TaskKey, Long> tasks = new LinkedHashMap<>();
        private final Map<Integer, ResetAt> resetAt = new LinkedHashMap<>();
        private final Map<Integer, Long> cooldown = new LinkedHashMap<>();
        private final Set<String> claimed = new LinkedHashSet<>();
        private final Set<String> claimedRewards = new LinkedHashSet<>();
        private final Map<String, Integer> pendingRewards = new LinkedHashMap<>();
        /** Reward keys already owed in the running round, so one block per round is one debt. */
        private final Set<String> owedThisRound = new LinkedHashSet<>();
        private final Map<String, String> rewardRolls = new LinkedHashMap<>();
        private final Map<String, Integer> pity = new LinkedHashMap<>();
        private final Set<String> paidSkillRewards = new LinkedHashSet<>();
        /** v2 repeatable attribute rewards paid in completed rounds, keyed by {@code item#stage#index}. */
        private final Set<String> paidV2RepeatableRewards = new LinkedHashSet<>();
        private int repeats;
        private int completions;
        private final Map<Integer, Long> lastCompletionTicks = new LinkedHashMap<>();

        /** Empty records are never written: a read must not create a save entry for a quest nobody touched. */
        boolean isEmpty() {
            return stageTimes.isEmpty() && tasks.isEmpty() && resetAt.isEmpty() && cooldown.isEmpty()
                    && claimed.isEmpty() && claimedRewards.isEmpty() && pendingRewards.isEmpty()
                    && owedThisRound.isEmpty()
                    && rewardRolls.isEmpty() && pity.isEmpty() && paidSkillRewards.isEmpty()
                    && paidV2RepeatableRewards.isEmpty()
                    && repeats == 0 && completions == 0 && lastCompletionTicks.isEmpty();
        }

        public Map<Integer, StepTime> stageTimes() {
            return Collections.unmodifiableMap(stageTimes);
        }

        public Map<TaskKey, Long> tasks() {
            return Collections.unmodifiableMap(tasks);
        }

        public Map<Integer, Long> cooldown() {
            return Collections.unmodifiableMap(cooldown);
        }

        public Set<String> claimed() {
            return Collections.unmodifiableSet(claimed);
        }

        public Set<String> claimedRewards() {
            return Collections.unmodifiableSet(claimedRewards);
        }

        public Map<String, Integer> pendingRewards() {
            return Collections.unmodifiableMap(pendingRewards);
        }

        public Map<String, String> rewardRolls() {
            return Collections.unmodifiableMap(rewardRolls);
        }

        public Map<String, Integer> pity() {
            return Collections.unmodifiableMap(pity);
        }

        public Set<String> paidSkillRewards() {
            return Collections.unmodifiableSet(paidSkillRewards);
        }

        public Set<String> paidV2RepeatableRewards() {
            return Collections.unmodifiableSet(paidV2RepeatableRewards);
        }

        public int repeats() {
            return repeats;
        }

        public int completions() {
            return completions;
        }

        public long lastCompletionTick(int stage) {
            Long at = lastCompletionTicks.get(stage);
            return at == null ? -1 : at;
        }
    }

    /**
     * Owner overrides and team-wide flags. No chapter entry means the pack's {@code unlocked_by_default} decides;
     * storing only the override keeps the pack in charge (2026-10-22 review).
     */
    private static final class Flags {
        final Map<String, Boolean> chapterOpen = new LinkedHashMap<>();
        boolean bookLocked;
        boolean bookGiven;
        boolean rewardsBlocked;
    }

    /** Values the old client projection still reads but that have no v2 rules of their own. */
    public static final class Extras {
        final Set<String> stages = new LinkedHashSet<>();
        final Set<String> teamStages = new LinkedHashSet<>();
        final Set<String> teamStagesApplied = new LinkedHashSet<>();
        final Deque<String> recent = new ArrayDeque<>();
        final Map<String, Integer> counts = new LinkedHashMap<>();
        final Map<String, String> text = new LinkedHashMap<>();
        long emergencyReadyAt;
        boolean emergencyWaitNotice;

        public Set<String> countKeys() {
            return counts.keySet();
        }

        public Set<String> textKeys() {
            return text.keySet();
        }
    }

    private static final class Bucket {
        final Map<String, Double> values = new LinkedHashMap<>();
        final Map<String, PointProgress> points = new LinkedHashMap<>();
        final Map<String, ItemProgress> items = new LinkedHashMap<>();
        final Flags flags = new Flags();
        final Extras extras = new Extras();
    }

    private final Map<String, Bucket> buckets = new LinkedHashMap<>();
    /** The team each player was last keyed by; a change folds their old bucket in or copies the team out. */
    private final Map<String, String> owners = new LinkedHashMap<>();

    private static String bucketKey(Scope scope, String id) {
        return scope.name() + ":" + (id == null ? "" : id);
    }

    private Bucket bucket(Scope scope, String id) {
        return buckets.computeIfAbsent(bucketKey(scope, id), k -> new Bucket());
    }

    /** Reading a value never creates a bucket: a payload or a view must not write empty records into the save. */
    private Bucket peek(Scope scope, String id) {
        return buckets.get(bucketKey(scope, id));
    }

    /** Read-only variants: a view or a payload must not create an empty record by asking for one. */
    public ItemProgress peekProgress(Actor actor, String itemKey, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? null : b.items.get(itemKey);
    }

    public PointProgress peekPoints(Actor actor, String name, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? null : b.points.get(name);
    }

    /** The existing item records of one bucket, for views that enumerate without writing. */
    public Map<String, ItemProgress> itemProgresses(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        if (b == null) {
            return Map.of();
        }
        Map<String, ItemProgress> out = new LinkedHashMap<>();
        b.items.forEach((key, p) -> {
            if (!p.isEmpty()) {
                out.put(key, p);
            }
        });
        return Collections.unmodifiableMap(out);
    }

    private Extras peekExtras(Scope scope, String id) {
        Bucket b = peek(scope, id);
        return b == null ? null : b.extras;
    }

    // ---------------------------------------------------------------- values

    public double value(Actor actor, String name, Scope scope, double start) {
        Bucket b = peek(scope, actor.id(scope));
        Double v = b == null ? null : b.values.get(name);
        return v == null ? start : v;
    }

    public void setValue(Actor actor, String name, Scope scope, double value) {
        bucket(scope, actor.id(scope)).values.put(name, value);
    }

    public boolean clearValue(Actor actor, String name, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b != null && b.values.remove(name) != null;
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
        PointProgress p = peekPoints(actor, name, scope);
        return p == null ? 0 : p.experience;
    }

    public int level(Actor actor, String name, Scope scope) {
        PointProgress p = peekPoints(actor, name, scope);
        return p == null ? 0 : p.level;
    }

    public int spent(Actor actor, String name, Scope scope) {
        PointProgress p = peekPoints(actor, name, scope);
        return p == null ? 0 : p.spent;
    }

    public int bonus(Actor actor, String name, Scope scope) {
        PointProgress p = peekPoints(actor, name, scope);
        return p == null ? 0 : p.bonus;
    }

    public int exchanges(Actor actor, String name, Scope scope) {
        PointProgress p = peekPoints(actor, name, scope);
        return p == null ? 0 : p.exchanges;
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

    /** Absolute point write for a migration that imports the old file format. */
    public void setPointProgress(Actor actor, String name, Scope scope, double xp, int level,
                                 int spent, int bonus, int exchanges) {
        PointProgress p = pointProgress(actor, name, scope);
        p.experience = xp;
        p.level = level;
        p.spent = Math.max(0, spent);
        p.bonus = Math.max(0, bonus);
        p.exchanges = Math.max(0, exchanges);
    }

    public void clearPoints(Actor actor, String name, Scope scope) {
        bucket(scope, actor.id(scope)).points.remove(name);
    }

    // ---------------------------------------------------------------- flags

    /** Null when nobody changed the chapter: the pack's {@code points.unlocked_by_default} is still in charge. */
    public Boolean chapterOpen(Actor actor, Scope scope, String chapterId) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? null : b.flags.chapterOpen.get(chapterId);
    }

    /**
     * Stores a chapter's team-wide open/locked override. Pufferfish's Skills category lock: one command stores one
     * override for the player's whole team, so every member sees the same state (2026-10-22 review).
     */
    public void setChapterOpen(Actor actor, Scope scope, String chapterId, boolean open) {
        bucket(scope, actor.id(scope)).flags.chapterOpen.put(chapterId, open);
    }

    public boolean clearChapterOpen(Actor actor, Scope scope, String chapterId) {
        Bucket b = peek(scope, actor.id(scope));
        return b != null && b.flags.chapterOpen.remove(chapterId) != null;
    }

    /** The book was handed out on first join (server config, 2026-10-20). */
    public boolean bookGiven(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b != null && b.flags.bookGiven;
    }

    public void setBookGiven(Actor actor, Scope scope, boolean given) {
        bucket(scope, actor.id(scope)).flags.bookGiven = given;
    }

    /** FTB Quests' team-wide {@code locked}; an admin command changes it once for the whole team (2026-10-22). */
    public boolean bookLocked(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b != null && b.flags.bookLocked;
    }

    public void setBookLocked(Actor actor, Scope scope, boolean locked) {
        bucket(scope, actor.id(scope)).flags.bookLocked = locked;
    }

    /** An admin blocked this member's reward pay-outs; the claims are still recorded while blocked. */
    public boolean rewardsBlocked(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b != null && b.flags.rewardsBlocked;
    }

    public void setRewardsBlocked(Actor actor, Scope scope, boolean blocked) {
        bucket(scope, actor.id(scope)).flags.rewardsBlocked = blocked;
    }

    // ---------------------------------------------------------------- extras

    /** All extra fields of one bucket, for the old client projection. */
    public Extras extras(Scope scope, String id) {
        return bucket(scope, id).extras;
    }

    /** Read-only variants for the payload: asking a player who never had a record must not create one. */
    public Set<String> stagesSeen(Actor actor, Scope scope) {
        Extras e = peekExtras(scope, actor.id(scope));
        return e == null ? Set.of() : Collections.unmodifiableSet(e.stages);
    }

    /** The recent list without creating a bucket for a player who never had a record (see {@link #stagesSeen}). */
    public java.util.List<String> recentSeen(Actor actor, Scope scope) {
        Extras e = peekExtras(scope, actor.id(scope));
        return e == null ? List.of() : List.copyOf(e.recent);
    }

    public Set<String> knownItems(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? Set.of() : Collections.unmodifiableSet(b.items.keySet());
    }

    public Set<String> valueNames(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? Set.of() : Collections.unmodifiableSet(b.values.keySet());
    }

    public Set<String> pointNames(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? Set.of() : Collections.unmodifiableSet(b.points.keySet());
    }

    public Set<String> chapterOpenNames(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        return b == null ? Set.of() : Collections.unmodifiableSet(b.flags.chapterOpen.keySet());
    }

    public Set<Integer> cooldownStages(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Set.of() : Collections.unmodifiableSet(p.cooldown.keySet());
    }

    public Set<Integer> resetAtStages(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Set.of() : Collections.unmodifiableSet(p.resetAt.keySet());
    }

    /** Owner ids actually present in one scope, for a migration that walks the saved shape. */
    public Set<String> ownersOf(Scope scope) {
        Set<String> out = new LinkedHashSet<>();
        String prefix = scope.name() + ":";
        for (String key : buckets.keySet()) {
            if (key.startsWith(prefix)) {
                out.add(key.substring(prefix.length()));
            }
        }
        return out;
    }

    public java.util.Collection<Extras> allExtras() {
        java.util.List<Extras> out = new ArrayList<>();
        for (Bucket b : buckets.values()) {
            out.add(b.extras);
        }
        return out;
    }

    /** Stages and the applied set belong to the player, team stages to the team. */
    public Set<String> stages(Actor actor, Scope scope) {
        return bucket(scope, actor.id(scope)).extras.stages;
    }

    public Set<String> teamStages(Actor actor, Scope scope) {
        return bucket(scope, actor.id(scope)).extras.teamStages;
    }

    public Set<String> teamStagesApplied(Actor actor, Scope scope) {
        return bucket(scope, actor.id(scope)).extras.teamStagesApplied;
    }

    public Deque<String> recent(Actor actor, Scope scope) {
        return bucket(scope, actor.id(scope)).extras.recent;
    }

    /** Counts kept with their full v1 key: pending rewards and table pity are game-side records, not v2 values. */
    public int extraCount(Actor actor, Scope scope, String key) {
        Extras e = peekExtras(scope, actor.id(scope));
        return e == null ? 0 : e.counts.getOrDefault(key, 0);
    }

    public void setExtraCount(Actor actor, Scope scope, String key, int value) {
        Map<String, Integer> counts = bucket(scope, actor.id(scope)).extras.counts;
        if (value <= 0) {
            counts.remove(key);
        } else {
            counts.put(key, value);
        }
    }

    public String extraText(Actor actor, Scope scope, String key) {
        Extras e = peekExtras(scope, actor.id(scope));
        return e == null ? null : e.text.get(key);
    }

    public void setExtraText(Actor actor, Scope scope, String key, String value) {
        Map<String, String> text = bucket(scope, actor.id(scope)).extras.text;
        if (value == null) {
            text.remove(key);
        } else {
            text.put(key, value);
        }
    }

    public long emergencyReadyAt(Actor actor, Scope scope) {
        Extras e = peekExtras(scope, actor.id(scope));
        return e == null ? 0L : e.emergencyReadyAt;
    }

    public void setEmergencyReadyAt(Actor actor, Scope scope, long at) {
        bucket(scope, actor.id(scope)).extras.emergencyReadyAt = at;
    }

    public boolean emergencyWaitNotice(Actor actor, Scope scope) {
        Extras e = peekExtras(scope, actor.id(scope));
        return e != null && e.emergencyWaitNotice;
    }

    public void setEmergencyWaitNotice(Actor actor, Scope scope, boolean shown) {
        bucket(scope, actor.id(scope)).extras.emergencyWaitNotice = shown;
    }

    // ---------------------------------------------------------------- items

    public ItemProgress progress(Actor actor, String itemKey, Scope scope) {
        return bucket(scope, actor.id(scope)).items.computeIfAbsent(itemKey, k -> new ItemProgress());
    }

    public StepTime stageTime(Actor actor, String itemKey, Scope scope, int index) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? null : p.stageTimes.get(index);
    }

    public long task(Actor actor, String itemKey, Scope scope, int stage, int task) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        Long v = p == null ? null : p.tasks.get(new TaskKey(stage, task));
        return v == null ? 0 : v;
    }

    public void advanceTask(Actor actor, String itemKey, Scope scope, int stage, int task, long delta) {
        ItemProgress p = progress(actor, itemKey, scope);
        TaskKey key = new TaskKey(stage, task);
        long next = p.tasks.getOrDefault(key, 0L) + delta;
        p.tasks.put(key, Math.max(0, next));
    }

    /** Writes a value already computed by the caller, for observations, world scans and hand-ins that can decrease. */
    public void setTask(Actor actor, String itemKey, Scope scope, int stage, int task, long value) {
        progress(actor, itemKey, scope).tasks.put(new TaskKey(stage, task), Math.max(0, value));
    }

    public void clearTasks(Actor actor, String itemKey, Scope scope) {
        progress(actor, itemKey, scope).tasks.clear();
    }

    public void markStageDone(Actor actor, String itemKey, Scope scope, int index, Time now) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.stageTimes.put(index, new StepTime(now.gameTick(), now.realTimeMillis()));
        p.lastCompletionTicks.put(index, now.gameTick());
        p.completions++;
    }

    /** A completion in the same tick cannot start the next round, even after a reset cleared its stage time. */
    public long lastCompletionTick(Actor actor, String itemKey, Scope scope, int stage) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? -1 : p.lastCompletionTick(stage);
    }

    /** Absolute write for a mirror that already knows the whole record; unlike markStageDone it does not count again. */
    public void setStageTime(Actor actor, String itemKey, Scope scope, int index, StepTime at) {
        progress(actor, itemKey, scope).stageTimes.put(index, at);
    }

    public boolean clearStageTime(Actor actor, String itemKey, Scope scope, int index) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.stageTimes.remove(index) != null;
    }

    public void setCompletions(Actor actor, String itemKey, Scope scope, int completions) {
        progress(actor, itemKey, scope).completions = Math.max(0, completions);
    }

    public int repeats(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? 0 : p.repeats;
    }

    public void setRepeats(Actor actor, String itemKey, Scope scope, int repeats) {
        progress(actor, itemKey, scope).repeats = Math.max(0, repeats);
    }

    public void incrementRepeats(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.repeats++;
    }

    public int completions(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? 0 : p.completions;
    }

    public boolean rewardClaimed(Actor actor, String itemKey, Scope scope, String rewardId) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.claimedRewards.contains(rewardId);
    }

    public void claimReward(Actor actor, String itemKey, Scope scope, String rewardId) {
        progress(actor, itemKey, scope).claimedRewards.add(rewardId);
    }

    public boolean clearRewardClaim(Actor actor, String itemKey, Scope scope, String rewardId) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.claimedRewards.remove(rewardId);
    }

    public Set<String> claimed(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Set.of() : p.claimed();
    }

    /** The marks of one item, for a view that has to remove one. */
    public Set<String> rewardMarks(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Set.of() : p.claimedRewards();
    }

    public void markClaimed(Actor actor, String itemKey, Scope scope, String id) {
        progress(actor, itemKey, scope).claimed.add(id);
    }

    public boolean clearClaim(Actor actor, String itemKey, Scope scope, String id) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.claimed.remove(id);
    }

    /**
     * One mark of an item: the item's own "collected" mark is kept per member since 2026-12-01, so one member taking it
     * no longer finishes the item for the team. The mark a migrated or older save left in the item bucket is still
     * read, so those items stay DONE; a round start drops both and the old record fades out on its own.
     */
    public boolean hasMark(Actor actor, String itemKey, Scope itemScope, String id) {
        return claimed(actor, itemKey, Scope.PLAYER).contains(id)
                || (itemScope != Scope.PLAYER && claimed(actor, itemKey, itemScope).contains(id));
    }

    public void markItemClaimed(Actor actor, String itemKey) {
        markClaimed(actor, itemKey, Scope.PLAYER, itemKey);
    }

    public boolean clearItemClaimed(Actor actor, String itemKey, Scope itemScope) {
        boolean removed = clearClaim(actor, itemKey, Scope.PLAYER, itemKey);
        if (itemScope != Scope.PLAYER) {
            removed |= clearClaim(actor, itemKey, itemScope, itemKey);
        }
        return removed;
    }

    /**
     * A reward whose pay-out was blocked is still recorded as taken and kept as pending with its count, so the item
     * can finish and repeat and the reward is paid when the block is lifted (2026-10-21).
     */
    public int pendingReward(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? 0 : p.pendingRewards.getOrDefault(key, 0);
    }

    public void addPendingReward(Actor actor, String itemKey, Scope scope, String key, int delta) {
        ItemProgress p = progress(actor, itemKey, scope);
        Map<String, Integer> pending = p.pendingRewards;
        int next = Math.max(0, pending.getOrDefault(key, 0) + delta);
        if (next == 0) {
            pending.remove(key);
            // a paid debt forgets its round, so the same round may owe the reward again
            p.owedThisRound.remove(key);
        } else {
            pending.put(key, next);
            // an imported debt counts as owed here too, so the same round cannot owe it twice
            p.owedThisRound.add(key);
        }
    }

    /**
     * One unpaid reward is owed once per round: pressing the same block again in the round that already owes it adds
     * nothing. {@link #clearOwedRewards} forgets the marks when the stage starts its next round, so that round adds
     * its own unit.
     */
    public void deferPendingReward(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = progress(actor, itemKey, scope);
        if (!p.owedThisRound.add(key)) {
            return;
        }
        p.pendingRewards.merge(key, 1, Integer::sum);
    }

    /** Forgets which of the stage's rewards the finished round already owed, so the next round owes them again. */
    public void clearOwedRewards(Actor actor, String itemKey, int stage) {
        String prefix = itemKey + "#" + stage + "#";
        // a reward claimed with team:false is owed in the player bucket even for a shared item
        for (Scope s : Scope.values()) {
            ItemProgress p = peekProgress(actor, itemKey, s);
            if (p != null) {
                p.owedThisRound.removeIf(one -> one.startsWith(prefix));
            }
        }
        // each member keeps its own share of a personal reward in its player bucket, so the round start reaches it
        for (String member : teamMembers(actor)) {
            ItemProgress own = peekProgress(new Actor(member, actor.teamId(), actor.worldId()), itemKey, Scope.PLAYER);
            if (own != null) {
                own.owedThisRound.removeIf(one -> one.startsWith(prefix));
            }
        }
    }

    public Map<String, Integer> pendingRewards(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Map.of() : p.pendingRewards();
    }

    /** Every owed reward key of one bucket, so the v1 ledger view reads the same records GuideOps writes. */
    public Set<String> pendingRewardKeys(Actor actor, Scope scope) {
        Bucket b = peek(scope, actor.id(scope));
        Set<String> out = new LinkedHashSet<>();
        if (b != null) {
            for (ItemProgress p : b.items.values()) {
                out.addAll(p.pendingRewards.keySet());
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /** A table's roll is kept until its pay-out succeeds, so a retry cannot pick a second time (2026-10-21 review). */
    public String rewardRoll(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? null : p.rewardRolls.get(key);
    }

    public void setRewardRoll(Actor actor, String itemKey, Scope scope, String key, String roll) {
        progress(actor, itemKey, scope).rewardRolls.put(key, roll);
    }

    public boolean clearRewardRoll(Actor actor, String itemKey, Scope scope, String key) {
        return progress(actor, itemKey, scope).rewardRolls.remove(key) != null;
    }

    /** Loot crate rolls since a table last took its ceiling entry; per player, never the team's. */
    public int pity(Actor actor, String itemKey, Scope scope, String table) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? 0 : p.pity.getOrDefault(table, 0);
    }

    public void addPity(Actor actor, String itemKey, Scope scope, String table, int delta) {
        Map<String, Integer> pity = progress(actor, itemKey, scope).pity;
        int next = Math.max(0, pity.getOrDefault(table, 0) + delta);
        if (next == 0) {
            pity.remove(table);
        } else {
            pity.put(table, next);
        }
    }

    /**
     * A command or one-off skill reward actually paid, keyed with the rank it was taken at. Revocation and respec
     * read only this record, so a condition that stops holding later cannot undo or pay again (2026-10-22).
     */
    public boolean paidSkillReward(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.paidSkillRewards.contains(key);
    }

    public void markPaidSkillReward(Actor actor, String itemKey, Scope scope, String key) {
        progress(actor, itemKey, scope).paidSkillRewards.add(key);
    }

    public boolean clearPaidSkillReward(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.paidSkillRewards.remove(key);
    }

    public Set<String> paidSkillRewards(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Set.of() : p.paidSkillRewards();
    }

    /**
     * A v2 repeatable attribute reward actually paid in a completed round. Keyed by {@code item#stage#index}.
     * Persists across round restarts; cleared by admin reset.
     */
    public boolean paidV2RepeatableReward(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.paidV2RepeatableRewards.contains(key);
    }

    public void markPaidV2RepeatableReward(Actor actor, String itemKey, Scope scope, String key) {
        progress(actor, itemKey, scope).paidV2RepeatableRewards.add(key);
    }

    public boolean clearPaidV2RepeatableReward(Actor actor, String itemKey, Scope scope, String key) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p != null && p.paidV2RepeatableRewards.remove(key);
    }

    public Set<String> paidV2RepeatableRewards(Actor actor, String itemKey, Scope scope) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        return p == null ? Set.of() : p.paidV2RepeatableRewards();
    }

    /** Absolute epoch millis until which a repeated stage rests. */
    public long cooldown(Actor actor, String itemKey, Scope scope, int stage) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        Long at = p == null ? null : p.cooldown.get(stage);
        return at == null ? 0L : at;
    }

    public void setCooldown(Actor actor, String itemKey, Scope scope, int stage, long untilMillis) {
        progress(actor, itemKey, scope).cooldown.put(stage, untilMillis);
    }

    public boolean cooldownActive(Actor actor, String itemKey, Scope scope, int stage, long nowMillis) {
        return nowMillis < cooldown(actor, itemKey, scope, stage);
    }

    // ---------------------------------------------------------------- scheduled rounds

    /** Records the day a daily/weekly stage may start again; the round is not cleared now. */
    public void setResetAt(Actor actor, String itemKey, Scope scope, int stage, long day) {
        progress(actor, itemKey, scope).resetAt.put(stage, new ResetAt(actor, day));
    }

    public Long resetAt(Actor actor, String itemKey, Scope scope, int stage) {
        ItemProgress p = peekProgress(actor, itemKey, scope);
        ResetAt at = p == null ? null : p.resetAt.get(stage);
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
        p.cooldown.remove(stage);
        p.stageTimes.remove(stage);
        p.tasks.keySet().removeIf(k -> k.stage() == stage);
        dropMarks(p, itemKey, stage);
        // a reward mark may live in the claim's own bucket rather than the item's; drop it there too
        for (Scope s : Scope.values()) {
            if (s != scope) {
                ItemProgress other = peekProgress(actor, itemKey, s);
                if (other != null) {
                    dropMarks(other, itemKey, stage);
                }
            }
        }
        // a team:false receipt and the item's own mark live in each member's bucket, so the round takes them all
        if (scope != Scope.PLAYER) {
            dropMemberMarks(actor, itemKey, stage);
        }
        // pending records are kept: they are owed from the round that was claimed, not the next one
        p.repeats++;
    }

    /** Starts one round over without counting a repeat; used when a reset replaces the round's marks. */
    public void resetStage(Actor actor, String itemKey, Scope scope, int stage) {
        ItemProgress p = progress(actor, itemKey, scope);
        p.stageTimes.remove(stage);
        p.tasks.keySet().removeIf(k -> k.stage() == stage);
        dropMarks(p, itemKey, stage);
        for (Scope s : Scope.values()) {
            if (s != scope) {
                ItemProgress other = peekProgress(actor, itemKey, s);
                if (other != null) {
                    dropMarks(other, itemKey, stage);
                }
            }
        }
        if (scope != Scope.PLAYER) {
            dropMemberMarks(actor, itemKey, stage);
        }
        p.lastCompletionTicks.remove(stage);
    }

    /** A shared item's round start also clears what the other members of the team took in their own buckets. */
    private void dropMemberMarks(Actor actor, String itemKey, int stage) {
        for (String member : teamMembers(actor)) {
            ItemProgress own = peekProgress(new Actor(member, actor.teamId(), actor.worldId()), itemKey, Scope.PLAYER);
            if (own != null) {
                dropMarks(own, itemKey, stage);
            }
        }
    }

    /** Every player keyed to the acting team, so a round start can reach the marks each member keeps. */
    private Set<String> teamMembers(Actor actor) {
        Set<String> out = new LinkedHashSet<>();
        if (actor.playerId() != null) {
            out.add(actor.playerId());
        }
        if (actor.teamId() != null) {
            owners.forEach((player, team) -> {
                if (actor.teamId().equals(team)) {
                    out.add(player);
                }
            });
        }
        return out;
    }

    /** Reward marks are {@code item#stage#index}; the node-wide claim mark is the item key itself. */
    private static void dropMarks(ItemProgress p, String itemKey, int stage) {
        String prefix = itemKey + "#" + stage + "#";
        String legacy = itemKey + "#";
        p.claimed.removeIf(r -> r.startsWith(prefix) || (r.startsWith(legacy) && r.indexOf('#', legacy.length()) < 0));
        p.claimedRewards.removeIf(r -> r.startsWith(prefix)
                || (r.startsWith(legacy) && r.indexOf('#', legacy.length()) < 0));
        p.claimed.remove(itemKey);
    }

    /** A respec gives every stage back, but keeps the repeat count and the one-off reward records (2026-11-30). */
    public void clearTaken(Actor actor, String itemKey, Scope scope) {
        clearTakenScope(actor, itemKey, scope);
        // a reward claimed with team:false lives in the player bucket even for a shared item
        for (Scope s : Scope.values()) {
            if (s != scope) {
                ItemProgress other = peekProgress(actor, itemKey, s);
                if (other != null) {
                    clearTakenProgress(other);
                }
            }
        }
    }

    private void clearTakenScope(Actor actor, String itemKey, Scope scope) {
        clearTakenProgress(progress(actor, itemKey, scope));
    }

    private static void clearTakenProgress(ItemProgress p) {
        p.resetAt.clear();
        p.cooldown.clear();
        p.stageTimes.clear();
        p.tasks.clear();
        p.claimed.clear();
        p.claimedRewards.clear();
        // pending marks go first: once they are gone the table rolls no longer count as owed
        p.pendingRewards.clear();
        p.owedThisRound.clear();
        p.rewardRolls.clear();
        p.paidV2RepeatableRewards.clear();
        p.completions = 0;
        p.lastCompletionTicks.clear();
    }

    /**
     * An admin reset forgets the one-off records too, so the node can pay its skill rewards again, and starts the
     * round count over. A respec keeps the count ({@link #clearTaken}), because it only gives the stages back.
     */
    public void clearNode(Actor actor, String itemKey, Scope scope) {
        clearTaken(actor, itemKey, scope);
        for (Scope s : Scope.values()) {
            ItemProgress p = peekProgress(actor, itemKey, s);
            if (p != null) {
                p.repeats = 0;
            }
        }
        for (Scope s : Scope.values()) {
            progress(actor, itemKey, s).paidSkillRewards.clear();
            progress(actor, itemKey, s).paidV2RepeatableRewards.clear();
        }
    }

    // ---------------------------------------------------------------- team membership

    /** A player who was never seen is treated as solo, like v1's owner map. */
    public String teamOf(String playerId) {
        return owners.getOrDefault(playerId, playerId);
    }

    public Map<String, String> owners() {
        return Collections.unmodifiableMap(owners);
    }

    /** Records the team a player is keyed by without folding buckets, for a mirror that already resolved teams. */
    public void setOwner(String playerId, String teamId) {
        if (playerId != null && teamId != null) {
            owners.put(playerId, teamId);
        }
    }

    public boolean changedTeam(String playerId, String currentTeamId) {
        return changedTeam(playerId, currentTeamId, Set.of());
    }

    /**
     * Points a player at the team they are in now. Shared progress lives in the {@code TEAM} bucket, whose id is the
     * player's own id while solo and the team id while in a team, so joining folds {@code TEAM:<playerId>} into
     * {@code TEAM:<teamId>} and leaving copies the team bucket back out to {@code TEAM:<playerId>}. The
     * {@code PLAYER} bucket (personal claims, the book flag, {@code shared:false} items) stays keyed by the player in
     * both cases, as v1's {@code part(player)} did ({@code TeamProgress.mergeJoiner} / {@code leaveCopy}).
     * {@code settledClaimed} names team rewards of completed items that the leaver's copy keeps as claimed, so
     * leaving cannot take a once-per-team reward twice (FTBQ mergeClaimedRewards).
     */
    public boolean changedTeam(String playerId, String currentTeamId, Set<String> settledClaimed) {
        if (playerId == null || currentTeamId == null) {
            return false;
        }
        String old = owners.get(playerId);
        owners.put(playerId, currentTeamId);
        if (old == null) {
            if (currentTeamId.equals(playerId)) {
                return false;
            }
            old = playerId;
        }
        if (old.equals(currentTeamId)) {
            return false;
        }
        if (currentTeamId.equals(playerId)) {
            // leaving: the solo record is a fresh copy of the team, replacing any stale solo bucket from before
            // the join (v1 put the leaveCopy where the old solo record was, it did not merge into it)
            buckets.remove(bucketKey(Scope.TEAM, playerId));
            copyBucket(Scope.TEAM, old, Scope.TEAM, playerId, settledClaimed);
        } else if (old.equals(playerId)) {
            mergeBucket(Scope.TEAM, playerId, Scope.TEAM, currentTeamId);
            // the solo team record is folded in and gone (v1 removed it); the PLAYER bucket stays keyed by the
            // player, so personal claims and the book flag follow them without touching the team copy
            buckets.remove(bucketKey(Scope.TEAM, playerId));
        } else {
            mergeBucket(Scope.TEAM, old, Scope.TEAM, currentTeamId);
        }
        return true;
    }

    /** Folds one bucket into another: completed stages stay done, counters take the larger value, claims unite. */
    public void mergeBucket(Scope fromScope, String fromId, Scope toScope, String toId) {
        Bucket from = buckets.get(bucketKey(fromScope, fromId));
        if (from == null || bucketKey(fromScope, fromId).equals(bucketKey(toScope, toId))) {
            return;
        }
        mergeInto(from, bucket(toScope, toId));
    }

    /** Copies one bucket out to another (a team's shared progress to a leaver's solo bucket), merging into what is there. */
    public void copyBucket(Scope fromScope, String fromId, Scope toScope, String toId, Set<String> settled) {
        Bucket from = buckets.get(bucketKey(fromScope, fromId));
        if (from == null || bucketKey(fromScope, fromId).equals(bucketKey(toScope, toId))) {
            return;
        }
        Bucket to = bucket(toScope, toId);
        from.values.forEach(to.values::put);
        from.points.forEach((name, p) -> {
            PointProgress q = to.points.computeIfAbsent(name, k -> new PointProgress());
            q.experience = Math.max(q.experience, p.experience);
            q.level = Math.max(q.level, p.level);
            q.spent = Math.max(q.spent, p.spent);
            q.bonus = Math.max(q.bonus, p.bonus);
            q.exchanges = Math.max(q.exchanges, p.exchanges);
        });
        from.items.forEach((key, item) -> mergeItem(to.items.computeIfAbsent(key, k -> new ItemProgress()), item));
        mergeFlags(from.flags, to.flags);
        mergeExtras(from.extras, to.extras);
        if (settled != null) {
            for (String reward : settled) {
                int hash = reward.indexOf('#');
                String itemKey = hash < 0 ? reward : reward.substring(0, hash);
                ItemProgress item = to.items.get(itemKey);
                if (item != null) {
                    item.claimedRewards.add(reward);
                }
            }
        }
    }

    private void mergeInto(Bucket from, Bucket to) {
        from.values.forEach((k, v) -> to.values.merge(k, v, Math::max));
        from.points.forEach((name, p) -> {
            PointProgress q = to.points.computeIfAbsent(name, k -> new PointProgress());
            q.experience = Math.max(q.experience, p.experience);
            q.level = Math.max(q.level, p.level);
            q.spent = Math.max(q.spent, p.spent);
            q.bonus = Math.max(q.bonus, p.bonus);
            q.exchanges = Math.max(q.exchanges, p.exchanges);
        });
        from.items.forEach((key, item) -> mergeItem(to.items.computeIfAbsent(key, k -> new ItemProgress()), item));
        mergeFlags(from.flags, to.flags);
        mergeExtras(from.extras, to.extras);
    }

    private static void mergeExtras(Extras from, Extras to) {
        to.stages.addAll(from.stages);
        to.teamStages.addAll(from.teamStages);
        to.teamStagesApplied.addAll(from.teamStagesApplied);
        to.recent.addAll(from.recent);
        from.counts.forEach((k, v) -> to.counts.merge(k, v, Math::max));
        from.text.forEach(to.text::putIfAbsent);
        to.emergencyReadyAt = Math.max(to.emergencyReadyAt, from.emergencyReadyAt);
        to.emergencyWaitNotice |= from.emergencyWaitNotice;
    }

    private static void mergeItem(ItemProgress to, ItemProgress from) {
        from.stageTimes.forEach((stage, at) -> {
            StepTime old = to.stageTimes.get(stage);
            if (old == null || at.realTimeMillis() > old.realTimeMillis()) {
                to.stageTimes.put(stage, at);
            }
        });
        from.tasks.forEach((k, v) -> to.tasks.merge(k, v, Math::max));
        from.resetAt.forEach((k, v) -> to.resetAt.merge(k, v,
                (a, b) -> new ResetAt(a.actor(), Math.max(a.day(), b.day()))));
        from.cooldown.forEach((k, v) -> to.cooldown.merge(k, v, Math::max));
        to.claimed.addAll(from.claimed);
        to.claimedRewards.addAll(from.claimedRewards);
        to.paidSkillRewards.addAll(from.paidSkillRewards);
        to.paidV2RepeatableRewards.addAll(from.paidV2RepeatableRewards);
        from.pendingRewards.forEach((k, v) -> to.pendingRewards.merge(k, v, Math::max));
        to.owedThisRound.addAll(from.owedThisRound);
        from.rewardRolls.forEach((k, v) -> to.rewardRolls.putIfAbsent(k, v));
        from.pity.forEach((k, v) -> to.pity.merge(k, v, Math::max));
        to.repeats = Math.max(to.repeats, from.repeats);
        to.completions = Math.max(to.completions, from.completions);
        from.lastCompletionTicks.forEach((stage, tick) ->
                to.lastCompletionTicks.merge(stage, tick, Math::max));
    }

    private static void mergeFlags(Flags from, Flags to) {
        // a chapter has one state per team; when the two sides differ, closed wins so a join cannot reopen it
        from.chapterOpen.forEach((chapter, open) ->
                to.chapterOpen.merge(chapter, open, (teamOpen, joinerOpen) -> teamOpen && joinerOpen));
        to.bookLocked |= from.bookLocked;
        to.bookGiven |= from.bookGiven;
        to.rewardsBlocked |= from.rewardsBlocked;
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
            JsonObject flags = new JsonObject();
            JsonObject chapterOpen = new JsonObject();
            b.getValue().flags.chapterOpen.forEach(chapterOpen::addProperty);
            flags.add("chapter_open", chapterOpen);
            flags.addProperty("book_locked", b.getValue().flags.bookLocked);
            flags.addProperty("book_given", b.getValue().flags.bookGiven);
            flags.addProperty("rewards_blocked", b.getValue().flags.rewardsBlocked);
            data.add("flags", flags);
            JsonObject extras = new JsonObject();
            JsonArray stageList = new JsonArray();
            b.getValue().extras.stages.forEach(stageList::add);
            extras.add("stages", stageList);
            JsonArray teamStages = new JsonArray();
            b.getValue().extras.teamStages.forEach(teamStages::add);
            extras.add("team_stages", teamStages);
            JsonArray applied = new JsonArray();
            b.getValue().extras.teamStagesApplied.forEach(applied::add);
            extras.add("team_stages_applied", applied);
            JsonArray recent = new JsonArray();
            b.getValue().extras.recent.forEach(recent::add);
            extras.add("recent", recent);
            JsonObject counts = new JsonObject();
            b.getValue().extras.counts.forEach(counts::addProperty);
            extras.add("counts", counts);
            JsonObject text = new JsonObject();
            b.getValue().extras.text.forEach(text::addProperty);
            extras.add("text", text);
            extras.addProperty("emergency_ready_at", b.getValue().extras.emergencyReadyAt);
            extras.addProperty("emergency_wait_notice", b.getValue().extras.emergencyWaitNotice);
            data.add("extras", extras);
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
                if (p.isEmpty()) {
                    continue;
                }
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
                JsonObject cooldown = new JsonObject();
                p.cooldown.forEach((stage, at) -> cooldown.addProperty(String.valueOf(stage), at));
                item.add("cooldown", cooldown);
                JsonArray claimed = new JsonArray();
                p.claimed.forEach(claimed::add);
                item.add("claimed", claimed);
                JsonArray rewards = new JsonArray();
                p.claimedRewards.forEach(rewards::add);
                item.add("rewards", rewards);
                JsonObject pending = new JsonObject();
                p.pendingRewards.forEach(pending::addProperty);
                item.add("pending", pending);
                JsonArray pendingRounds = new JsonArray();
                p.owedThisRound.forEach(pendingRounds::add);
                item.add("pending_rounds", pendingRounds);
                JsonObject rolls = new JsonObject();
                p.rewardRolls.forEach(rolls::addProperty);
                item.add("rolls", rolls);
                JsonObject pity = new JsonObject();
                p.pity.forEach(pity::addProperty);
                item.add("pity", pity);
                JsonArray paid = new JsonArray();
                p.paidSkillRewards.forEach(paid::add);
                item.add("paid", paid);
                JsonArray paidV2Repeatable = new JsonArray();
                p.paidV2RepeatableRewards.forEach(paidV2Repeatable::add);
                item.add("paid_v2_repeatable", paidV2Repeatable);
                item.addProperty("repeats", p.repeats);
                item.addProperty("completions", p.completions);
                JsonObject lastTicks = new JsonObject();
                p.lastCompletionTicks.forEach((stage, tick) -> lastTicks.addProperty(String.valueOf(stage), tick));
                item.add("last_ticks", lastTicks);
                items.add(i.getKey(), item);
            }
            data.add("items", items);
            allBuckets.add(b.getKey(), data);
        }
        root.add("buckets", allBuckets);
        JsonObject ownerJson = new JsonObject();
        owners.forEach(ownerJson::addProperty);
        root.add("owners", ownerJson);
        return root;
    }

    /** Reads a saved state. Bad or partial input is skipped rather than thrown, so a corrupt save cannot trap a player. */
    public static GuideState fromJson(JsonObject o) {
        GuideState state = new GuideState();
        if (o == null) {
            return state;
        }
        JsonObject ownerJson = obj(o.get("owners"));
        if (ownerJson != null) {
            for (Map.Entry<String, JsonElement> e : ownerJson.entrySet()) {
                String team = str(e.getValue());
                if (team != null) {
                    state.owners.put(e.getKey(), team);
                }
            }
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
            JsonObject flags = obj(data.get("flags"));
            if (flags != null) {
                JsonObject chapterOpen = obj(flags.get("chapter_open"));
                if (chapterOpen != null) {
                    for (Map.Entry<String, JsonElement> c : chapterOpen.entrySet()) {
                        JsonElement e = c.getValue();
                        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
                            bucket.flags.chapterOpen.put(c.getKey(), e.getAsBoolean());
                        }
                    }
                }
                bucket.flags.bookLocked = boolOr(flags.get("book_locked"), false);
                bucket.flags.bookGiven = boolOr(flags.get("book_given"), false);
                bucket.flags.rewardsBlocked = boolOr(flags.get("rewards_blocked"), false);
            }
            JsonObject extra = obj(data.get("extras"));
            if (extra != null) {
                readStrings(extra.get("stages"), bucket.extras.stages);
                readStrings(extra.get("team_stages"), bucket.extras.teamStages);
                readStrings(extra.get("team_stages_applied"), bucket.extras.teamStagesApplied);
                readStrings(extra.get("recent"), bucket.extras.recent);
                readCounts(extra.get("counts"), bucket.extras.counts);
                readText(extra.get("text"), bucket.extras.text);
                bucket.extras.emergencyReadyAt = longOr(extra.get("emergency_ready_at"), 0L);
                bucket.extras.emergencyWaitNotice = boolOr(extra.get("emergency_wait_notice"), false);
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
                    JsonObject cooldown = obj(item.get("cooldown"));
                    if (cooldown != null) {
                        for (Map.Entry<String, JsonElement> c : cooldown.entrySet()) {
                            Integer stage = intOr(c.getKey());
                            if (stage != null) {
                                p.cooldown.put(stage, longOr(c.getValue(), 0L));
                            }
                        }
                    }
                    readStrings(item.get("claimed"), p.claimed);
                    JsonArray rewards = arr(item.get("rewards"));
                    if (rewards != null) {
                        for (JsonElement r : rewards) {
                            if (r != null && r.isJsonPrimitive() && r.getAsJsonPrimitive().isString()) {
                                p.claimedRewards.add(r.getAsString());
                            }
                        }
                    }
                    readCounts(item.get("pending"), p.pendingRewards);
                    // a save from before the round record keeps its debts, which were all owed in their round
                    p.owedThisRound.addAll(p.pendingRewards.keySet());
                    readStrings(item.get("pending_rounds"), p.owedThisRound);
                    readText(item.get("rolls"), p.rewardRolls);
                    readCounts(item.get("pity"), p.pity);
                    readStrings(item.get("paid"), p.paidSkillRewards);
                    readStrings(item.get("paid_v2_repeatable"), p.paidV2RepeatableRewards);
                    p.repeats = (int) Math.max(0, longOr(item.get("repeats"), 0L));
                    p.completions = (int) Math.max(0, longOr(item.get("completions"), 0L));
                    JsonObject lastTicks = obj(item.get("last_ticks"));
                    if (lastTicks != null) {
                        for (Map.Entry<String, JsonElement> t : lastTicks.entrySet()) {
                            Integer stage = intOr(t.getKey());
                            if (stage != null) {
                                p.lastCompletionTicks.put(stage, longOr(t.getValue(), -1L));
                            }
                        }
                    }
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

    private static void readStrings(JsonElement e, Set<String> into) {
        JsonArray array = arr(e);
        if (array == null) {
            return;
        }
        for (JsonElement one : array) {
            if (one != null && one.isJsonPrimitive() && one.getAsJsonPrimitive().isString()) {
                into.add(one.getAsString());
            }
        }
    }

    private static void readStrings(JsonElement e, Deque<String> into) {
        JsonArray array = arr(e);
        if (array == null) {
            return;
        }
        for (JsonElement one : array) {
            if (one != null && one.isJsonPrimitive() && one.getAsJsonPrimitive().isString()) {
                into.add(one.getAsString());
            }
        }
    }

    private static void readCounts(JsonElement e, Map<String, Integer> into) {
        JsonObject obj = obj(e);
        if (obj == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> one : obj.entrySet()) {
            into.put(one.getKey(), (int) Math.max(0, longOr(one.getValue(), 0L)));
        }
    }

    private static void readText(JsonElement e, Map<String, String> into) {
        JsonObject obj = obj(e);
        if (obj == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> one : obj.entrySet()) {
            String value = str(one.getValue());
            if (value != null) {
                into.put(one.getKey(), value);
            }
        }
    }

    private static boolean boolOr(JsonElement e, boolean fallback) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()
                ? e.getAsBoolean() : fallback;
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
