package com.kuronami.guide.api;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * Wave 1 (1.20.1) placeholder for the addon registry seam. The real {@code GuideApi} names Minecraft types
 * ({@code ResourceLocation}, {@code ServerPlayer}) and lands with the loader port in Wave 2; until then the
 * string-keyed registry below carries the same predicate answers the pure validators and importers consult:
 * nothing is registered unless a caller registers it here, and the version moves on every change.
 */
public final class GuideApi {

    /** A registered task handler. Wave 1 keeps only the registration; Wave 2 runs handlers against a player. */
    @FunctionalInterface
    public interface TaskHandler {
        int apply(Object context);
    }

    /** A registered reward handler. Wave 1 keeps only the registration; Wave 2 runs handlers against a player. */
    @FunctionalInterface
    public interface RewardHandler {
        void apply(Object context);
    }

    /** How far one entry has got, as the API names it. */
    public enum State {
        DONE,
        CLAIM,
        PROGRESS,
        OPEN,
        LOCKED,
        EXCLUDED
    }

    /** A capability of this API build, answered by {@link #supports(Feature)}. */
    public enum Feature {
        EVENTS,
        STATE_READERS,
        PROGRESS_READ,
        PARTS,
        CUSTOM_PAGES
    }

    private static final Set<String> TASKS = ConcurrentHashMap.newKeySet();
    private static final Set<String> REWARDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> CONDITIONS = ConcurrentHashMap.newKeySet();
    private static final Set<String> READERS = ConcurrentHashMap.newKeySet();
    private static final AtomicLong VERSION = new AtomicLong();

    private GuideApi() {
    }

    /** The API version of this build. A method on purpose: callers must not bake it in. */
    public static int apiVersion() {
        return 3;
    }

    /** Whether this build carries {@code feature}. */
    public static boolean supports(Feature feature) {
        return feature != null;
    }

    /** String form, for a script bridge. A script never replaces an existing type. */
    public static boolean registerTaskTypeById(String id, TaskHandler type) {
        if (id == null || type == null || !TASKS.add(id)) {
            return false;
        }
        VERSION.incrementAndGet();
        return true;
    }

    /** String form, for a script bridge. A script never replaces an existing type. */
    public static boolean registerRewardTypeById(String id, RewardHandler type) {
        if (id == null || type == null || !REWARDS.add(id)) {
            return false;
        }
        VERSION.incrementAndGet();
        return true;
    }

    /** Removes a type an addon registered, for a script reload. Returns whether one was there. */
    public static boolean unregisterTaskType(String id) {
        boolean removed = id != null && TASKS.remove(id);
        if (removed) {
            VERSION.incrementAndGet();
        }
        return removed;
    }

    /** Removes a type an addon registered, for a script reload. Returns whether one was there. */
    public static boolean unregisterRewardType(String id) {
        boolean removed = id != null && REWARDS.remove(id);
        if (removed) {
            VERSION.incrementAndGet();
        }
        return removed;
    }

    /** A number that changes whenever a task, reward, condition or reader type is registered or removed. */
    public static long registryVersion() {
        return VERSION.get();
    }

    public static boolean taskTypeRegistered(String id) {
        return id != null && TASKS.contains(id);
    }

    public static boolean rewardTypeRegistered(String id) {
        return id != null && REWARDS.contains(id);
    }

    public static boolean conditionTypeRegistered(String id) {
        return id != null && CONDITIONS.contains(id);
    }

    public static boolean stateReaderRegistered(String id) {
        return id != null && READERS.contains(id);
    }
}
