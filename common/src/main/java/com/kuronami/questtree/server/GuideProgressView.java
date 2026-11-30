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
                    for (GuideState.TaskKey key : state.progress(actor, item.key(), rules.itemScope(item)).tasks().keySet()) {
                        if (key.stage() == 0) {
                            out.add(item.key() + "#" + key.task());
                        }
                    }
                }
                return out;
            }
        };
        p.completed = new ViewSet<>() {
            @Override protected Set<String> backing() {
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
                if (r.item == null) {
                    return 0L;
                }
                int last = Math.max(0, data.item(r.item).stages().size() - 1);
                GuideState.StepTime at = state.stageTime(actor, r.item, r.scope, last);
                return at == null ? 0L : at.realTimeMillis();
            }
            @Override protected void write(ScopeRef r, Long value) {
                if (r.item == null) {
                    return;
                }
                int last = Math.max(0, data.item(r.item).stages().size() - 1);
                GuideState.Scope scope = r.scope;
                GuideState.StepTime old = state.stageTime(actor, r.item, scope, last);
                state.setStageTime(actor, r.item, scope, last,
                        new GuideState.StepTime(old == null ? 0 : old.gameTick(), value));
            }
            @Override protected void erase(ScopeRef r) { }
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
        p.claimed = claimedSet(state, rules, data, actor, false);
        p.claimedRewards = claimedSet(state, rules, data, actor, true);
        p.teamClaimedRewards = claimedSet(state, rules, data, actor, true);
        p.paidSkillRewards = new ViewSet<>() {
            @Override protected Set<String> backing() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    out.addAll(state.paidSkillRewards(actor, item.key(), rules.itemScope(item)));
                }
                return out;
            }
            @Override protected void write(String key, boolean add) {
                ScopeRef r = ScopeRef.reward(key);
                if (r.item != null && add) {
                    ops.markPaidReward(state, actor, r.item, r.stage, r.index);
                }
            }
        };
        p.taken = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return ScopeRef.item(key); }
            @Override protected Integer read(ScopeRef r) {
                if (r.item == null) {
                    return 0;
                }
                int rank = 0;
                for (int s = 0; s < data.item(r.item).stages().size(); s++) {
                    if (state.stageTime(actor, r.item, r.scope, s) != null) {
                        rank = s + 1;
                    }
                }
                return rank;
            }
            @Override protected void write(ScopeRef r, Integer value) {
                if (r.item == null) {
                    return;
                }
                GuideState.Time now = GuideProgressView.now();
                for (int s = 1; s < value; s++) {
                    if (state.stageTime(actor, r.item, r.scope, s) == null) {
                        state.setStageTime(actor, r.item, r.scope, s,
                                new GuideState.StepTime(now.gameTick(), now.realTimeMillis()));
                    }
                }
            }
            @Override protected void erase(ScopeRef r) { }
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
            @Override protected void erase(ScopeRef r) { }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (ValueDecl decl : allValues(data)) {
                    out.add(decl.name());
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
            @Override protected Set<String> keys() { return new LinkedHashSet<>(); }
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
            @Override protected Set<String> keys() { return new LinkedHashSet<>(); }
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
            @Override protected Set<String> keys() { return new LinkedHashSet<>(); }
        };
        p.chapterOpen = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, GuideState.Scope.TEAM); }
            @Override protected Boolean read(ScopeRef r) { return state.chapterOpen(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, Boolean value) {
                state.setChapterOpen(actor, r.scope, r.item, value);
            }
            @Override protected void erase(ScopeRef r) { }
            @Override protected Set<String> keys() { return new LinkedHashSet<>(); }
        };
        p.stages = state.stages(actor, GuideState.Scope.PLAYER);
        p.teamStages = state.teamStages(actor, GuideState.Scope.TEAM);
        p.teamStagesApplied = state.teamStagesApplied(actor, GuideState.Scope.PLAYER);
        p.pendingRewards = countMap(state, actor);
        p.rewardRolls = textMap(state, actor);
        p.pity = new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, GuideState.Scope.PLAYER); }
            @Override protected Integer read(ScopeRef r) { return state.extraCount(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, Integer value) {
                state.setExtraCount(actor, r.scope, r.item, value);
            }
            @Override protected void erase(ScopeRef r) { state.setExtraCount(actor, r.scope, r.item, 0); }
            @Override protected Set<String> keys() { return new LinkedHashSet<>(state.extras(GuideState.Scope.PLAYER, actor.playerId()).countKeys()); }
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
                java.util.Deque<String> recent = state.recent(actor, GuideState.Scope.PLAYER);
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

    private static GuideState.Time now() {
        return new GuideState.Time(0, System.currentTimeMillis());
    }

    private static Iterable<ValueDecl> allValues(GuideData data) {
        Set<ValueDecl> out = new LinkedHashSet<>();
        data.books().values().forEach(book -> out.addAll(book.values().values()));
        return out;
    }

    private static Set<String> claimedSet(GuideState state, GuideRules rules, GuideData data,
                                          GuideState.Actor actor, boolean rewards) {
        return new ViewSet<>() {
            @Override protected Set<String> backing() {
                Set<String> out = new LinkedHashSet<>();
                for (Item item : data.items().values()) {
                    GuideState.Scope scope = rules.itemScope(item);
                    if (rewards) {
                        out.addAll(state.progress(actor, item.key(), scope).claimedRewards());
                    } else {
                        out.addAll(state.claimed(actor, item.key(), scope));
                    }
                }
                return out;
            }
            @Override protected void write(String key, boolean add) {
                ScopeRef r = ScopeRef.reward(key);
                if (r.item == null) {
                    return;
                }
                GuideData g = ProgressData.guide();
                Item item = g.item(r.item);
                if (item == null) {
                    return;
                }
                if (rewards) {
                    // The game-side ledger uses the v1 key; keeping that spelling makes rewardClaimed() and a
                    // reloaded view agree on what has already been paid.
                    if (add) {
                        state.claimReward(actor, item.key(), rules.itemScope(item), key);
                    }
                } else if (add) {
                    state.markClaimed(actor, item.key(), rules.itemScope(item), item.key());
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
                GuideState.PointProgress p = state.pointProgress(actor, r.item, r.scope);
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
            @Override protected void erase(ScopeRef r) { }
            @Override protected Set<String> keys() {
                Set<String> out = new LinkedHashSet<>();
                for (ValueDecl decl : allValues(ProgressData.guide())) {
                    if (decl.isPoints()) {
                        out.add(decl.name());
                    }
                }
                return out;
            }
        };
    }

    private static Map<String, Integer> countMap(GuideState state, GuideState.Actor actor) {
        return new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, GuideState.Scope.PLAYER); }
            @Override protected Integer read(ScopeRef r) { return state.extraCount(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, Integer value) {
                state.setExtraCount(actor, r.scope, r.item, value);
            }
            @Override protected void erase(ScopeRef r) { state.setExtraCount(actor, r.scope, r.item, 0); }
            @Override protected Set<String> keys() {
                return new LinkedHashSet<>(state.extras(GuideState.Scope.PLAYER, actor.playerId()).countKeys());
            }
        };
    }

    private static Map<String, String> textMap(GuideState state, GuideState.Actor actor) {
        return new ViewMap<>() {
            @Override protected ScopeRef ref(String key) { return new ScopeRef(key, 0, 0, GuideState.Scope.PLAYER); }
            @Override protected String read(ScopeRef r) { return state.extraText(actor, r.scope, r.item); }
            @Override protected void write(ScopeRef r, String value) { state.setExtraText(actor, r.scope, r.item, value); }
            @Override protected void erase(ScopeRef r) { state.setExtraText(actor, r.scope, r.item, null); }
            @Override protected Set<String> keys() {
                return new LinkedHashSet<>(state.extras(GuideState.Scope.PLAYER, actor.playerId()).textKeys());
            }
        };
    }

    /** A resolved v1 key: the item or value name plus the two indices a node/reward key may carry. */
    private record ScopeRef(String item, int stage, int index, GuideState.Scope scope) {
        static ScopeRef item(String key) {
            Item found = ProgressData.guide().item(key);
            GuideState.Scope scope = found == null
                    ? GuideState.Scope.TEAM : ProgressData.guideRules().itemScope(found);
            return new ScopeRef(key, 0, 0, scope);
        }

        static ScopeRef task(String key) {
            int hash = key.lastIndexOf('#');
            if (hash < 0) {
                return item(key);
            }
            ScopeRef base = item(key.substring(0, hash));
            try {
                return new ScopeRef(base.item, 0, Integer.parseInt(key.substring(hash + 1)), base.scope);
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
                int stage = parts.length == 4 ? Integer.parseInt(parts[1]) : 0;
                int index = Integer.parseInt(parts[parts.length - 1]);
                return new ScopeRef(base.item, stage, index, base.scope);
            } catch (NumberFormatException ex) {
                return base;
            }
        }

        static ScopeRef value(String name) {
            ValueDecl decl = ProgressData.guideRules().declaration(name);
            return new ScopeRef(name, 0, 0,
                    decl == null ? GuideState.Scope.TEAM : GuideRules.scope(decl.owner()));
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
    }

    private abstract static class ViewSet<E> extends AbstractSet<E> {

        protected abstract Set<E> backing();

        protected abstract void write(E value, boolean add);

        @Override public Iterator<E> iterator() {
            return backing().iterator();
        }

        @Override public int size() {
            return backing().size();
        }

        @Override public boolean contains(Object value) {
            return backing().contains(value);
        }

        @SuppressWarnings("unchecked")
        @Override public boolean add(E value) {
            boolean was = backing().contains(value);
            write(value, true);
            return !was;
        }

        @Override public boolean remove(Object value) {
            boolean was = backing().contains(value);
            if (value != null) {
                @SuppressWarnings("unchecked") E one = (E) value;
                write(one, false);
            }
            return was;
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
