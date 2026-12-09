package com.kuronami.guide.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.GuideConditionType;
import com.kuronami.guide.api.ReaderSpec;
import com.kuronami.guide.api.StateContext;
import com.kuronami.guide.api.StateReader;
import com.kuronami.guide.data.Condition;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one registry behind condition answers from other mods, and the one place their numbers are compared.
 * A boolean {@link GuideConditionType} and a numeric {@link StateReader} live in the same table under one id;
 * registering either replaces the other (the later registration wins). {@link GuideApi} is the front door:
 * its register calls land here, and both condition routes — a task's or reward's {@code conditions} list and an
 * item's display/open condition through the game port — ask here, so a registered type answers the same way
 * everywhere.
 * <p>
 * A read that cannot be made returns {@link Double#NaN} and the condition is false; a reader that throws does the
 * same for that check and is logged once per type. The same read is made at most once per server tick: a reader's
 * key is {@code (player, type, args, dimension, pos)}, a boolean condition's key is the whole leaf JSON in
 * canonical form (its handler receives that JSON, so any member may change its answer). This class is Guide's own
 * wiring, not part of the public API.
 */
public final class ConditionGauge {

    private record Entry(GuideConditionType condition, StateReader reader, ReaderSpec spec) {
    }

    private static final Map<String, Entry> ENTRIES = new ConcurrentHashMap<>();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
    private static final Map<String, Double> MEMO = new java.util.HashMap<>();
    private static long memoTick = Long.MIN_VALUE;

    private ConditionGauge() {
    }

    public static void registerCondition(String key, GuideConditionType handler) {
        ENTRIES.put(key, new Entry(handler, null, null));
        FAILED.remove(key);
        clearMemo();
    }

    public static void registerReader(String key, ReaderSpec spec, StateReader reader) {
        ENTRIES.put(key, new Entry(null, reader, spec == null ? ReaderSpec.empty() : spec));
        FAILED.remove(key);
        clearMemo();
    }

    public static boolean unregister(String key) {
        boolean removed = ENTRIES.remove(key) != null;
        if (removed) {
            FAILED.remove(key);
            clearMemo();
        }
        return removed;
    }

    /** Removes the entry only when it holds a boolean condition; a reader under the same id stays. */
    public static boolean unregisterCondition(String key) {
        Entry entry = ENTRIES.get(key);
        if (entry == null || entry.condition() == null) {
            return false;
        }
        ENTRIES.remove(key, entry);
        FAILED.remove(key);
        clearMemo();
        return true;
    }

    /** Removes the entry only when it holds a reader; a boolean condition under the same id stays. */
    public static boolean unregisterReader(String key) {
        Entry entry = ENTRIES.get(key);
        if (entry == null || entry.reader() == null) {
            return false;
        }
        ENTRIES.remove(key, entry);
        FAILED.remove(key);
        clearMemo();
        return true;
    }

    public static boolean registered(String key) {
        return ENTRIES.containsKey(key);
    }

    public static GuideConditionType condition(String key) {
        Entry entry = ENTRIES.get(key);
        return entry == null ? null : entry.condition();
    }

    public static StateReader reader(String key) {
        Entry entry = ENTRIES.get(key);
        return entry == null ? null : entry.reader();
    }

    public static ReaderSpec readerSpec(String key) {
        Entry entry = ENTRIES.get(key);
        return entry == null ? null : entry.spec();
    }

    /** Forgets the per-tick memo and the once-per-type failure marks (server stopping). */
    public static void clearRuntime() {
        FAILED.clear();
        clearMemo();
    }

    private static void clearMemo() {
        synchronized (MEMO) {
            MEMO.clear();
            memoTick = Long.MIN_VALUE;
        }
    }

    /**
     * The one comparison every registered condition goes through: a {@link Double#NaN} reading never satisfies a
     * condition; with neither bound written, a reading satisfies it when it is not zero; otherwise the reading must
     * lie inside the written bounds.
     */
    public static boolean within(double value, @Nullable Double min, @Nullable Double max) {
        if (Double.isNaN(value)) {
            return false;
        }
        if (min == null && max == null) {
            return value != 0;
        }
        return (min == null || value >= min) && (max == null || value <= max);
    }

    /**
     * Whether one leaf condition from the registry holds for this player. The five built-in kinds are not answered
     * here; callers route those first. An unknown type, a broken bound, an unreadable value and a throwing reader
     * all fail closed. {@code tick} stamps the per-tick memo; a null {@code player} reads with no level (the pure
     * tests).
     */
    public static boolean met(@Nullable ServerPlayer player, @Nullable ResourceLocation itemId, int stage,
                              JsonObject condition, boolean task, @Nullable BlockPos pos, int tick) {
        if (condition == null) {
            return false;
        }
        Condition parsed = Condition.of(condition);
        if (parsed == null || parsed.op() != Condition.Op.LEAF || parsed.leaf() == null
                || Condition.isInvalid(parsed)) {
            return false;
        }
        Condition.Leaf leaf = parsed.leaf();
        String type = leaf.type();
        if (type == null || type.isEmpty()) {
            return false;
        }
        Entry entry = ENTRIES.get(type);
        if (entry == null) {
            return false;
        }
        JsonObject args = argsOf(leaf);
        String memoKey = memoKey(player, type, args, condition, pos, itemId, stage, task, entry.reader() != null);
        synchronized (MEMO) {
            if (tick != memoTick) {
                MEMO.clear();
                memoTick = tick;
            }
            Double cached = MEMO.get(memoKey);
            if (cached != null) {
                return within(cached, leaf.min(), leaf.max());
            }
        }
        double value;
        try {
            if (entry.condition() != null) {
                value = entry.condition().test(
                        new GuideConditionType.ConditionContext(player, itemId, stage, condition, task)) ? 1 : 0;
            } else {
                value = entry.reader().read(new StateContext(player,
                        player == null ? null : player.serverLevel(), pos, args.deepCopy()));
            }
        } catch (RuntimeException | LinkageError ex) {
            if (FAILED.add(type)) {
                Constants.LOG.error("Condition '{}'{} failed (further failures of this type are silent): {}",
                        type, itemId == null ? "" : " of " + itemId, ex.toString());
            }
            value = Double.NaN;
        }
        synchronized (MEMO) {
            MEMO.put(memoKey, value);
        }
        return within(value, leaf.min(), leaf.max());
    }

    private static JsonObject argsOf(Condition.Leaf leaf) {
        JsonElement args = leaf.raw() == null ? null : leaf.raw().get("args");
        return args != null && args.isJsonObject() ? args.getAsJsonObject() : new JsonObject();
    }

    private static String memoKey(@Nullable ServerPlayer player, String type, JsonObject args, JsonObject condition,
                                  @Nullable BlockPos pos, @Nullable ResourceLocation itemId, int stage, boolean task,
                                  boolean reader) {
        StringBuilder key = new StringBuilder()
                .append(player == null ? "-" : player.getUUID().toString())
                .append('|').append(type);
        if (reader) {
            // a reader's answer depends on where it looks, never on which item carries the condition; the reader
            // receives only args, so args (not the whole leaf, whose bounds are compared after the read) key it
            key.append('|').append(args)
                    .append('|').append(player == null ? "" : player.serverLevel().dimension().location().toString())
                    .append('|').append(pos);
        } else {
            // a boolean condition's handler receives the whole leaf JSON and may read any member (args included),
            // so the leaf itself — in canonical form, member order aside — is the key; the item/stage/task context
            // the handler also receives stays in the key so one answer is never shared across different contexts
            key.append('|').append(canonical(condition))
                    .append('|').append(itemId).append('|').append(stage).append('|').append(task);
        }
        return key.toString();
    }

    /** The leaf JSON with object members in a fixed (sorted, recursive) order: two spellings of one condition,
     *  member order aside, memoize together; any member difference keys apart. */
    private static String canonical(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "null";
        }
        if (element.isJsonPrimitive()) {
            return element.toString();
        }
        if (element.isJsonArray()) {
            StringBuilder out = new StringBuilder("[");
            boolean first = true;
            for (JsonElement child : element.getAsJsonArray()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(canonical(child));
            }
            return out.append(']').toString();
        }
        JsonObject object = element.getAsJsonObject();
        List<String> keys = new ArrayList<>(object.keySet());
        Collections.sort(keys);
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (String name : keys) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(new com.google.gson.JsonPrimitive(name)).append(':').append(canonical(object.get(name)));
        }
        return out.append('}').toString();
    }
}
