package com.kuronami.questtree.server;

import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.ValueDecl;
import com.kuronami.guide.state.GuideOps;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.questtree.progress.PlayerProgress;
import net.minecraft.server.MinecraftServer;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A transient {@link PlayerProgress} shape backed entirely by {@link GuideState}. The game engine keeps reading and
 * writing the familiar v1 fields, but every write lands in the new state at once: there is no v1 working record to
 * save, mirror or flush. Views are cheap and never reused, so two callers never share a stale copy.
 */
final class GuideProgressView {

    private GuideProgressView() {
    }

    static PlayerProgress of(MinecraftServer server, UUID player) {
        GuideProgressStore store = GuideProgressStore.get(server);
        return of(store.state(), store.actor(server, player));
    }

    static PlayerProgress of(GuideState state, GuideState.Actor actor) {
        GuideData data = ProgressData.guide();
        GuideRules rules = ProgressData.guideRules();
        GuideOps ops = new GuideOps(data, rules);
        PlayerProgress p = new PlayerProgress();

        p.tasks = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.task(key); }
            @Override protected Long read(ScopeRef r) {
                return r.item == null ? 0L : state.task(actor, r.item, r.scope, 0, r.index);
            }
            @Override protected void write(ScopeRef r, Long value) {
                if (r.item != null) {
                    ops.setTask(state, actor, r.item, 0, r.index, value);
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.setTask(actor, r.item, r.scope, 0, r.index, 0);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    GuideState.ItemProgress p = state.peekProgress(actor, item.key(), rules.itemScope(item));
                    if (p == null) {
                        continue;
                    }
                    for (GuideState.TaskKey key : p.tasks().keySet()) {
                        if (key.stage() == 0) {
                            out.add(item.key() + "#" + key.task());
                        }
                    }
                }
                return out;
            }
        };
        p.completed = new ViewSet<>() {
            @Override protected Set<String> compute() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    if (rules.doneStages(item, state, actor, GuideProgressView.now()) > 0) {
                        out.add(item.key());
                    }
                }
                return out;
            }
            @Override protected void write(String key, boolean add) {
                Item item = data.item(key);
                if (item == null) {
                    return;
                }
                GuideState.Scope scope = rules.itemScope(item);
                if (add) {
                    if (state.stageTime(actor, key, scope, 0) == null) {
                        state.markStageDone(actor, key, scope, 0, GuideProgressView.now());
                    }
                } else {
                    state.resetStage(actor, key, scope, 0);
                }
            }
        };
        p.completedAt = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.item(key); }
            @Override protected Long read(ScopeRef r) {
                Item item = r.item == null ? null : data.item(r.item);
                if (item == null) {
                    return 0L;
                }
                int last = Math.max(0, item.stages().size() - 1);
                GuideState.StepTime at = state.stageTime(actor, r.item, r.scope, last);
                return at == null ? 0L : at.realTimeMillis();
            }
            @Override protected void write(ScopeRef r, Long value) {
                Item item = r.item == null ? null : data.item(r.item);
                if (item == null) {
                    return;
                }
                int last = Math.max(0, item.stages().size() - 1);
                GuideState.Scope scope = r.scope;
                GuideState.StepTime old = state.stageTime(actor, r.item, scope, last);
                state.setStageTime(actor, r.item, scope, last,
                        new GuideState.StepTime(old == null ? 0 : old.gameTick(), value));
            }
            @Override protected void erase(ScopeRef r) {
                Item item = r.item == null ? null : ProgressData.guide().item(r.item);
                if (item != null) {
                    state.clearStageTime(actor, r.item, r.scope, Math.max(0, item.stages().size() - 1));
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    if (state.stageTime(actor, item.key(), rules.itemScope(item), 0) != null) {
                        out.add(item.key());
                    }
                }
                return out;
            }
        };
        p.claimed = claimedSet(state, rules, data, actor, false, null);
        // v1's reward's own "team" flag chooses the bucket: team:false pays every member, team:true pays once.
        p.claimedRewards = claimedSet(state, rules, data, actor, true, GuideState.Scope.PLAYER);
        p.teamClaimedRewards = claimedSet(state, rules, data, actor, true, GuideState.Scope.TEAM);
        p.paidSkillRewards = new ViewSet<>() {
            @Override protected Set<String> compute() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    out.addAll(state.paidSkillRewards(actor, item.key(), rules.itemScope(item)));
                }
                return out;
            }
            @Override protected void write(String key, boolean add) {
                ScopeRef r = ScopeRef.reward(key);
                Item item = r.item == null ? null : data.item(r.item);
                if (item == null) {
                    return;
                }
                String mark = item.key() + "#" + r.stage + "#" + r.index;
                if (add) {
                    ops.markPaidReward(state, actor, r.item, r.stage, r.index);
                } else {
                    state.clearPaidSkillReward(actor, r.item, rules.itemScope(item), mark);
                }
            }
        };
        p.taken = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.item(key); }
            /** v1's taken map holds a node only once a rank is taken; rank 0 is "not taken", not a present key. */
            @Override public boolean containsKey(Object key) {
                Integer rank = key instanceof String ? read(ref((String) key)) : null;
                return rank != null && rank > 0;
            }
            @Override protected Integer read(ScopeRef r) {
                Item item = r.item == null ? null : data.item(r.item);
                if (item == null) {
                    return 0;
                }
                int rank = 0;
                for (int s = 0; s < item.stages().size(); s++) {
                    if (state.stageTime(actor, r.item, r.scope, s) != null) {
                        rank = s + 1;
                    }
                }
                return rank;
            }
            @Override protected void write(ScopeRef r, Integer value) {
                Item item = r.item == null ? null : data.item(r.item);
                if (item == null) {
                    return;
                }
                GuideState.Time now = GuideProgressView.now();
                for (int s = 1; s < value && s < item.stages().size(); s++) {
                    if (state.stageTime(actor, r.item, r.scope, s) == null) {
                        state.setStageTime(actor, r.item, r.scope, s,
                                new GuideState.StepTime(now.gameTick(), now.realTimeMillis()));
                    }
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.clearTaken(actor, r.item, r.scope);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                p.completed.forEach(out::add);
                return out;
            }
        };
        p.xp = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.value(key); }
            @Override protected Double read(ScopeRef r) {
                ValueDecl decl = rules.declaration(r.item);
                if (decl == null) {
                    return 0.0;
                }
                return decl.isPoints() ? state.experience(actor, r.item, r.scope)
                        : state.value(actor, r.item, r.scope, decl.start());
            }
            @Override protected void write(ScopeRef r, Double value) {
                ValueDecl decl = rules.declaration(r.item);
                if (decl == null) {
                    return;
                }
                if (decl.isPoints()) {
                    state.setLevelAndExperience(actor, r.item, r.scope, state.level(actor, r.item, r.scope), value);
                } else {
                    state.setValue(actor, r.item, r.scope, value);
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    ValueDecl decl = rules.declaration(r.item);
                    if (decl != null && decl.isPoints()) {
                        state.clearPoints(actor, r.item, r.scope);
                    } else {
                        state.clearValue(actor, r.item, r.scope);
                    }
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    out.addAll(state.valueNames(actor, scope));
                    out.addAll(state.pointNames(actor, scope));
                }
                return out;
            }
        };
        p.level = pointMap(state, rules, actor, 1);
        p.spent = pointMap(state, rules, actor, 2);
        p.bonus = pointMap(state, rules, actor, 3);
        p.exchange = pointMap(state, rules, actor, 4);
        p.repeats = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.item(key); }
            @Override protected Integer read(ScopeRef r) {
                return r.item == null ? 0 : state.repeats(actor, r.item, r.scope);
            }
            @Override protected void write(ScopeRef r, Integer value) {
                if (r.item != null) {
                    state.setRepeats(actor, r.item, r.scope, value);
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.setRepeats(actor, r.item, r.scope, 0);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    out.addAll(state.knownItems(actor, scope));
                }
                return out;
            }
        };
        p.cooldown = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.item(key); }
            @Override protected Long read(ScopeRef r) {
                return r.item == null ? 0L : state.cooldown(actor, r.item, r.scope, 0);
            }
            @Override protected void write(ScopeRef r, Long value) {
                if (r.item != null) {
                    state.setCooldown(actor, r.item, r.scope, 0, value);
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.setCooldown(actor, r.item, r.scope, 0, 0);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    for (String item : state.knownItems(actor, scope)) {
                        if (!state.cooldownStages(actor, item, scope).isEmpty()) {
                            out.add(item);
                        }
                    }
                }
                return out;
            }
        };
        p.resetAt = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.item(key); }
            @Override protected Long read(ScopeRef r) {
                Long day = r.item == null ? null : state.resetAt(actor, r.item, r.scope, 0);
                return day == null ? 0L : day;
            }
            @Override protected void write(ScopeRef r, Long value) {
                if (r.item != null) {
                    state.setResetAt(actor, r.item, r.scope, 0, value);
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.clearResetAt(actor, r.item, r.scope, 0);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    for (String item : state.knownItems(actor, scope)) {
                        if (!state.resetAtStages(actor, item, scope).isEmpty()) {
                            out.add(item);
                        }
                    }
                }
                return out;
            }
        };
        p.chapterOpen = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, GuideState.Scope.TEAM, key); }
            @Override protected Boolean read(ScopeRef r) { return state.chapterOpen(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, Boolean value) {
                state.setChapterOpen(actor, r.scope, r.item, value);
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.clearChapterOpen(actor, r.scope, r.item);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    out.addAll(state.chapterOpenNames(actor, scope));
                }
                return out;
            }
        };
        GuideState.Scope extrasScope = extrasScope(actor);
        p.stages = state.stages(actor, extrasScope);
        p.teamStages = state.teamStages(actor, GuideState.Scope.TEAM);
        p.teamStagesApplied = state.teamStagesApplied(actor, extrasScope);
        p.pendingRewards = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) {
                ScopeRef base = ScopeRef.reward(key);
                return base.item == null ? new ScopeRef(key, -1, -1, extrasScope, key) : base;
            }
            @Override protected Integer read(ScopeRef r) {
                return r.item == null ? 0 : state.pendingReward(actor, r.item, r.scope, r.raw());
            }
            @Override protected void write(ScopeRef r, Integer value) {
                if (r.item != null) {
                    if (data.item(r.item) != null) {
                        // v2 debts are decided by GuideOps: the view cannot know the reward's stage or scope
                        throw new IllegalStateException("v2 pending rewards must go through GuideOps: " + r.raw());
                    }
                    state.addPendingReward(actor, r.item, r.scope, r.raw(), value == null ? 0 : value);
                }
            }
            @Override protected void erase(ScopeRef r) {
                write(r, 0);
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    out.addAll(state.pendingRewardKeys(actor, scope));
                }
                return out;
            }
        };
        p.rewardRolls = textMap(state, actor, extrasScope);
        p.pity = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, extrasScope, key); }
            @Override protected Integer read(ScopeRef r) { return state.extraCount(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, Integer value) {
                state.setExtraCount(actor, r.scope, r.item, value);
            }
            @Override protected void erase(ScopeRef r) { state.setExtraCount(actor, r.scope, r.item, 0); }
            @Override protected Set<String> keys() { return new LinkedHashSet<>(state.extras(extrasScope, actor.id(extrasScope)).countKeys()); }
        };
        p.setHooks(new PlayerProgress.Hooks() {
            @Override public boolean bookGiven() { return state.bookGiven(actor, GuideState.Scope.PLAYER); }
            @Override public void bookGiven(boolean value) { state.setBookGiven(actor, GuideState.Scope.PLAYER, value); }
            @Override public boolean bookLocked() { return state.bookLocked(actor, GuideState.Scope.TEAM); }
            @Override public void bookLocked(boolean value) { state.setBookLocked(actor, GuideState.Scope.TEAM, value); }
            @Override public boolean rewardsBlocked() { return state.rewardsBlocked(actor, GuideState.Scope.PLAYER); }
            @Override public void rewardsBlocked(boolean value) { state.setRewardsBlocked(actor, GuideState.Scope.PLAYER, value); }
            @Override public long emergencyReadyAt() { return state.emergencyReadyAt(actor, GuideState.Scope.PLAYER); }
            @Override public void emergencyReadyAt(long at) { state.setEmergencyReadyAt(actor, GuideState.Scope.PLAYER, at); }
            @Override public boolean emergencyWaitNotice() { return state.emergencyWaitNotice(actor, GuideState.Scope.PLAYER); }
            @Override public void emergencyWaitNotice(boolean shown) { state.setEmergencyWaitNotice(actor, GuideState.Scope.PLAYER, shown); }
            @Override public void event(String kind, String node, long time) {
                java.util.Deque<String> recent = state.recent(actor, extrasScope);
                recent.addFirst(kind + "|" + node + "|" + time);
                while (recent.size() > PlayerProgress.RECENT_MAX) {
                    recent.removeLast();
                }
                p.recent.addFirst(kind + "|" + node + "|" + time);
                while (p.recent.size() > PlayerProgress.RECENT_MAX) {
                    p.recent.removeLast();
                }
            }
        });
        return p;
    }

    /** A team-shaped view keeps its extras in the team bucket; it has no player id to key a record by. */
    private static GuideState.Scope extrasScope(GuideState.Actor actor) {
        return actor.playerId() == null || actor.playerId().isEmpty()
                ? GuideState.Scope.TEAM : GuideState.Scope.PLAYER;
    }

    private static GuideState.Time now() {
        return new GuideState.Time(0, System.currentTimeMillis());
    }

    private static Set<String> claimedSet(GuideState state, GuideRules rules, GuideData data,
                                          GuideState.Actor actor, boolean rewards, GuideState.Scope rewardScope) {
        return new ViewSet<>() {
            @Override protected Set<String> compute() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    GuideState.Scope scope = rewards && rewardScope != null
                            ? rewardScope : GuideState.Scope.PLAYER;
                    if (rewards) {
                        out.addAll(state.rewardMarks(actor, item.key(), scope));
                    } else {
                        out.addAll(state.claimed(actor, item.key(), GuideState.Scope.PLAYER));
                        // the item's collected mark used to live in the item bucket; still read it until a round
                        // start drops it
                        if (rules.itemScope(item) != GuideState.Scope.PLAYER) {
                            out.addAll(state.claimed(actor, item.key(), rules.itemScope(item)));
                        }
                    }
                }
                return out;
            }
            @Override protected void write(String key, boolean add) {
                ScopeRef r = ScopeRef.reward(key);
                Item item = r.item == null ? null : data.item(r.item);
                if (item == null) {
                    return;
                }
                if (rewards) {
                    // v2 claims are decided by GuideOps alone; a v1-shaped write here would use the wrong key
                    // (item#index) and the wrong bucket, so refuse instead of silently corrupting the record.
                    throw new IllegalStateException("v2 reward marks must go through GuideOps: " + key);
                }
                // the item's collected mark is per member now; an older item-bucket mark is cleared with it
                if (add) {
                    state.markItemClaimed(actor, item.key());
                } else {
                    state.clearItemClaimed(actor, item.key(), rules.itemScope(item));
                }
            }
        };
    }

    private static Map<String, Integer> pointMap(GuideState state, GuideRules rules, GuideState.Actor actor,
                                                 int field) {
        return new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.value(key); }
            @Override protected Integer read(ScopeRef r) {
                ValueDecl decl = rules.declaration(r.item);
                if (decl == null || !decl.isPoints()) {
                    return 0;
                }
                GuideState.PointProgress p = state.peekPoints(actor, r.item, r.scope);
                if (p == null) {
                    return 0;
                }
                return switch (field) {
                    case 1 -> p.level();
                    case 2 -> p.spent();
                    case 3 -> p.bonus();
                    default -> p.exchanges();
                };
            }
            @Override protected void write(ScopeRef r, Integer value) {
                ValueDecl decl = rules.declaration(r.item);
                if (decl == null || !decl.isPoints()) {
                    return;
                }
                switch (field) {
                    case 1 -> state.setLevelAndExperience(actor, r.item, r.scope, value,
                            state.experience(actor, r.item, r.scope));
                    case 2 -> state.addSpent(actor, r.item, r.scope, value - state.spent(actor, r.item, r.scope));
                    case 3 -> state.addBonus(actor, r.item, r.scope, value - state.bonus(actor, r.item, r.scope));
                    default -> {
                        int delta = value - state.exchanges(actor, r.item, r.scope);
                        for (int i = 0; i < delta; i++) {
                            state.incrementExchange(actor, r.item, r.scope);
                        }
                    }
                }
            }
            @Override protected void erase(ScopeRef r) {
                if (r.item != null) {
                    state.clearPoints(actor, r.item, r.scope);
                }
            }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (GuideState.Scope scope : GuideState.Scope.values()) {
                    out.addAll(state.pointNames(actor, scope));
                }
                return out;
            }
        };
    }

    private static Map<String, Integer> countMap(GuideState state, GuideState.Actor actor, GuideState.Scope extrasScope) {
        return new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, extrasScope, key); }
            @Override protected Integer read(ScopeRef r) { return state.extraCount(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, Integer value) {
                state.setExtraCount(actor, r.scope, r.item, value);
            }
            @Override protected void erase(ScopeRef r) { state.setExtraCount(actor, r.scope, r.item, 0); }
            @Override protected Set<String> keys() {
                return new LinkedHashSet<>(state.extras(extrasScope, actor.id(extrasScope)).countKeys());
            }
        };
    }

    private static Map<String, String> textMap(GuideState state, GuideState.Actor actor, GuideState.Scope extrasScope) {
        return new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, extrasScope, key); }
            @Override protected String read(ScopeRef r) { return state.extraText(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, String value) { state.setExtraText(actor, r.scope, r.item, value); }
            @Override protected void erase(ScopeRef r) { state.setExtraText(actor, r.scope, r.item, null); }
            @Override protected Set<String> keys() {
                return new LinkedHashSet<>(state.extras(extrasScope, actor.id(extrasScope)).textKeys());
            }
        };
    }

    /** A resolved v1 key: the item or value name plus the two indices a node/reward key may carry. */
    private record ScopeRef(String item, int stage, int index, GuideState.Scope scope, String raw) {
        static ScopeRef item(String key) {
            Item found = ProgressData.guide().item(key);
            GuideState.Scope scope = found == null
                    ? GuideState.Scope.TEAM : ProgressData.guideRules().itemScope(found);
            return new ScopeRef(key, 0, 0, scope, key);
        }

        static ScopeRef task(String key) {
            int hash = key.lastIndexOf('#');
            if (hash < 0) {
                return item(key);
            }
            ScopeRef base = item(key.substring(0, hash));
            try {
                return new ScopeRef(base.item, 0, Integer.parseInt(key.substring(hash + 1)), base.scope, key);
            } catch (NumberFormatException ex) {
                return base;
            }
        }

        static ScopeRef reward(String key) {
            String[] parts = key.split("#", -1);
            if (parts.length < 2 || parts.length > 4) {
                return item(key);
            }
            ScopeRef base = item(parts[0]);
            try {
                int stage = parts.length >= 3 ? Integer.parseInt(parts[1]) : 0;
                int index = Integer.parseInt(parts[parts.length - 1]);
                return new ScopeRef(base.item, stage, index, base.scope, key);
            } catch (NumberFormatException ex) {
                return base;
            }
        }

        static ScopeRef value(String name) {
            ValueDecl decl = ProgressData.guideRules().declaration(name);
            return new ScopeRef(name, 0, 0,
                    decl == null ? GuideState.Scope.TEAM : GuideRules.scope(decl.owner()), name);
        }
    }

    private abstract static class ViewMap<K, V> extends AbstractMap<K, V> {

        protected abstract ScopeRef ref(String key);

        protected abstract V read(ScopeRef r);

        protected abstract void write(ScopeRef r, V value);

        protected abstract void erase(ScopeRef r);

        protected abstract Set<K> keys();

        @SuppressWarnings("unchecked")
        private ScopeRef asRef(Object key) {
            return ref((String) key);
        }

        @Override public V get(Object key) {
            return key instanceof String ? read(asRef(key)) : null;
        }

        @Override public V put(K key, V value) {
            V old = key instanceof String ? read(asRef(key)) : null;
            if (key instanceof String) {
                write(asRef(key), value);
            }
            return old;
        }

        @Override public V remove(Object key) {
            V old = key instanceof String ? read(asRef(key)) : null;
            if (key instanceof String) {
                erase(asRef(key));
            }
            return old;
        }

        @Override public boolean containsKey(Object key) {
            return key instanceof String && read(asRef(key)) != null;
        }

        @Override public Set<Entry<K, V>> entrySet() {
            Set<Entry<K, V>> out = new LinkedHashSet<>();
            for (K key : keys()) {
                V value = get(key);
                if (value != null) {
                    out.add(new SimpleEntry<>(key, value));
                }
            }
            return out;
        }

        /** {@code entrySet()} is a fresh copy, so {@link AbstractMap#clear()} would clear nothing. Erase each key. */
        @Override public void clear() {
            for (K key : new LinkedHashSet<>(keys())) {
                erase(asRef(key));
            }
        }
    }

    private abstract static class ViewSet<E> extends AbstractSet<E> {

        protected abstract Set<E> compute();

        protected abstract void write(E value, boolean add);

        private Set<E> cached;

        /** One scan per view: the v1 engine asks contains/size/iterator in a single pass. */
        private Set<E> backing() {
            if (cached == null) {
                cached = compute();
            }
            return cached;
        }

        @Override public Iterator<E> iterator() {
            return java.util.Collections.unmodifiableSet(backing()).iterator();
        }

        @Override public int size() {
            return backing().size();
        }

        @Override public boolean contains(Object value) {
            return backing().contains(value);
        }

        @SuppressWarnings("unchecked")
        @Override public boolean add(E value) {
            boolean was = backing().add(value);
            write(value, true);
            return !was;
        }

        @SuppressWarnings("unchecked")
        @Override public boolean remove(Object value) {
            boolean was = backing().remove(value);
            if (value != null) {
                @SuppressWarnings("unchecked") E one = (E) value;
                write(one, false);
            }
            return was;
        }

        @Override public boolean removeIf(java.util.function.Predicate<? super E> filter) {
            boolean changed = false;
            for (E value : new java.util.ArrayList<>(backing())) {
                if (filter.test(value)) {
                    changed |= remove(value);
                }
            }
            return changed;
        }

        @Override public void clear() {
            for (E value : new java.util.ArrayList<>(backing())) {
                remove(value);
            }
        }

        @Override public boolean addAll(Collection<? extends E> values) {
            boolean changed = false;
            for (E value : values) {
                changed |= add(value);
            }
            return changed;
        }
    }
}
