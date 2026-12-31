package com.kuronami.guide.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.progress.PackNumbers;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The progress packet as the client reads it. Every answer comes from a map the server sent; no rule is evaluated here.
 * {@link #progress()} is only a plain snapshot of the same values for the screens that still read fields directly.
 */
public final class GuideClientView {

    public static final GuideClientView EMPTY = new GuideClientView(new JsonObject());

    private final PlayerProgress progress;
    private final Map<String, ProgressRules.State> states = new HashMap<>();
    private final Map<String, Integer> guideStages = new HashMap<>();
    private final Map<String, Integer> stageCounts = new HashMap<>();
    private final Map<String, Long> resets = new HashMap<>();
    private final List<Problem> problems = new ArrayList<>();
    private final Map<String, Double> fractions = new HashMap<>();
    /** Open task flags by node key, then task index: read with no key string built per call (2026-12-09 review). */
    private final Map<String, Map<Integer, Boolean>> taskOpen = new HashMap<>();
    private final Map<String, Integer> points = new HashMap<>();
    private final Map<String, Integer> levels = new HashMap<>();
    private final Map<String, Integer> exchange = new HashMap<>();
    private final Map<String, Boolean> canRespec = new HashMap<>();
    private final Map<String, Integer> completions = new HashMap<>();
    private final Set<String> visible = new HashSet<>();
    private final Set<String> unlocked = new HashSet<>();
    private final Set<String> chapterLocked = new HashSet<>();
    private final Set<String> chapterHidden = new HashSet<>();
    private final Set<String> completed = new HashSet<>();
    private final Set<String> stages = new HashSet<>();
    private final Set<String> guideReached = new HashSet<>();
    private final Set<String> guideAdvancements = new HashSet<>();

    private GuideClientView(JsonObject json) {
        PlayerProgress plain = new PlayerProgress();
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "views"))) {
            JsonObject v = e.getValue().isJsonObject() ? e.getValue().getAsJsonObject() : new JsonObject();
            int stage = number(v.get("stage"), 0);
            guideStages.put(e.getKey(), stage);
            stageCounts.put(e.getKey(), Math.max(1, number(v.get("stages"), 1)));
            long reset = PackNumbers.savedLong(v.get("reset_at_ms"), 0);
            if (reset > 0) {
                resets.put(e.getKey(), reset);
            }
            states.put(e.getKey(), stateOf(text(v.get("state"))));
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "fractions"))) {
            fractions.put(e.getKey(), PackNumbers.savedDouble(e.getValue(), 0));
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "task_open"))) {
            // keys arrive as "<node key>#<index>"; split once here so a read needs no string built per call
            int cut = e.getKey().lastIndexOf('#');
            if (cut > 0) {
                try {
                    int index = Integer.parseInt(e.getKey().substring(cut + 1));
                    taskOpen.computeIfAbsent(e.getKey().substring(0, cut), k -> new HashMap<>())
                            .put(index, PackNumbers.booleanOr(e.getValue(), true));
                } catch (NumberFormatException malformed) {
                    // a key with no readable index could never answer a taskOpen(key, index) lookup anyway
                }
            }
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "points"))) {
            points.put(e.getKey(), number(e.getValue(), 0));
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "levels"))) {
            int level = number(e.getValue(), 0);
            levels.put(e.getKey(), level);
            plain.level.put(e.getKey(), level);
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "xp"))) {
            plain.xp.put(e.getKey(), PackNumbers.savedDouble(e.getValue(), 0));
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "exchange"))) {
            int used = number(e.getValue(), 0);
            exchange.put(e.getKey(), used);
            plain.exchange.put(e.getKey(), used);
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "can_respec"))) {
            canRespec.put(e.getKey(), PackNumbers.booleanOr(e.getValue(), false));
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "completions"))) {
            completions.put(e.getKey(), number(e.getValue(), 0));
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "completed_at"))) {
            long at = PackNumbers.savedLong(e.getValue(), -1);
            if (at >= 0) {
                plain.completedAt.put(e.getKey(), at);
            }
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "tasks"))) {
            if (!e.getValue().isJsonObject()) {
                continue;
            }
            int current = guideStages.getOrDefault(e.getKey(), 0);
            for (Map.Entry<String, JsonElement> task : e.getValue().getAsJsonObject().entrySet()) {
                int cut = task.getKey().indexOf('#');
                if (cut <= 0) {
                    continue;
                }
                try {
                    if (Integer.parseInt(task.getKey().substring(0, cut)) == current) {
                        plain.tasks.put(e.getKey() + "#" + task.getKey().substring(cut + 1),
                                PackNumbers.savedLong(task.getValue(), 0));
                    }
                } catch (NumberFormatException ignored) {
                    // a key from a newer server is not a stage counter
                }
            }
        }
        for (Map.Entry<String, JsonElement> e : entries(obj(json, "claims"))) {
            if (PackNumbers.booleanOr(e.getValue(), false)) {
                plain.claimedRewards.add(e.getKey());
            }
        }
        array(json, "visible").forEach(e -> {
            if (text(e) != null) {
                visible.add(text(e));
            }
        });
        array(json, "unlocked").forEach(e -> {
            if (text(e) != null) {
                unlocked.add(text(e));
            }
        });
        array(json, "chapter_locked").forEach(e -> {
            if (text(e) != null) {
                chapterLocked.add(text(e));
            }
        });
        array(json, "chapter_hidden").forEach(e -> {
            if (text(e) != null) {
                chapterHidden.add(text(e));
            }
        });
        array(json, "completed").forEach(e -> {
            String key = text(e);
            if (key != null) {
                completed.add(key);
                plain.completed.add(key);
            }
        });
        array(json, "stages").forEach(e -> {
            String key = text(e);
            if (key != null) {
                stages.add(key);
                plain.stages.add(key);
            }
        });
        array(json, "recent").forEach(e -> {
            if (text(e) != null) {
                plain.recent.addLast(text(e));
            }
        });
        array(json, "guide_reached").forEach(e -> {
            String key = text(e);
            if (key != null) {
                guideReached.add(key);
            }
        });
        array(json, "guide_advancements").forEach(e -> {
            String id = text(e);
            if (id != null) {
                guideAdvancements.add(id);
            }
        });
        JsonObject flags = obj(json, "flags");
        plain.setBookLocked(PackNumbers.booleanOr(flags.get("book_locked"), false));
        plain.setRewardsBlocked(PackNumbers.booleanOr(flags.get("rewards_blocked"), false));
        plain.setEmergencyReadyAt(PackNumbers.savedLong(flags.get("emergency_ready_at"), 0));
        for (JsonElement e : array(json, "problems")) {
            if (!e.isJsonObject()) {
                continue;
            }
            JsonObject p = e.getAsJsonObject();
            problems.add(new Problem(text(p.get("severity")), text(p.get("file")),
                    text(p.get("path")), text(p.get("message"))));
        }
        this.progress = plain;
    }

    public static GuideClientView read(JsonObject json) {
        return json == null ? EMPTY : new GuideClientView(json);
    }

    public PlayerProgress progress() {
        return progress;
    }

    public ProgressRules.State state(String key) {
        return states.getOrDefault(key, ProgressRules.State.LOCKED);
    }

    /** The stage the server sent for this key, or -1 when it is not a v2 guide item. */
    public int guideStage(String key) {
        return guideStages.getOrDefault(key, -1);
    }

    /** How many stages this key has, at least 1. A v1 server sends no count, so the strip reads a single stage. */
    public int guideStageCount(String key) {
        return stageCounts.getOrDefault(key, 1);
    }

    /** Epoch millis of the next round the server still waits for, or 0 when no round is waiting. */
    public long resetAtMs(String key) {
        return resets.getOrDefault(key, 0L);
    }

    /** The stage this key is on, clamped to {@code [0, guideStageCount-1]}; 0 when the server sent none. */
    public int stageIndex(String key) {
        int stage = guideStage(key);
        return Math.min(Math.max(stage, 0), guideStageCount(key) - 1);
    }

    /**
     * The time left until {@code atMs}, as a clock that reads the same in every language: {@code h:mm:ss} past an hour,
     * {@code m:ss} under it. A time already reached answers "" so the caller can leave it out.
     *
     * @param atMs  the epoch millis the wait ends
     * @param nowMs the current epoch millis
     * @return the clock, or "" when nothing waits
     */
    public static String countdown(long atMs, long nowMs) {
        if (atMs <= 0) {
            return "";
        }
        long left = atMs - nowMs;
        if (left <= 0) {
            return "";
        }
        long total = (left + 999) / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) {
            return h + ":" + two(m) + ":" + two(s);
        }
        return m + ":" + two(s);
    }

    private static String two(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }

    /** The problems the server attached to this view, in the order it sent them. */
    public List<Problem> problems() {
        return List.copyOf(problems);
    }

    public record Problem(String severity, String file, String path, String message) {
        public boolean isError() {
            return severity != null && severity.equalsIgnoreCase("ERROR");
        }
    }

    public double fraction(String key) {
        return fractions.getOrDefault(key, 0.0);
    }

    public boolean taskOpen(String key, int index) {
        Map<Integer, Boolean> byIndex = taskOpen.get(key);
        return byIndex != null && byIndex.getOrDefault(index, false);
    }

    public boolean canRespec(String chapterId) {
        return canRespec.getOrDefault(chapterId, false);
    }

    public int points(String key) {
        return points.getOrDefault(key, 0);
    }

    public int exchange(String key) {
        return exchange.getOrDefault(key, 0);
    }

    public int completions(String key) {
        return completions.getOrDefault(key, 0);
    }

    public boolean visible(String key) {
        return visible.contains(key);
    }

    public boolean unlocked(String key) {
        return unlocked.contains(key);
    }

    public boolean chapterLocked(String id) {
        return chapterLocked.contains(id);
    }

    public boolean chapterHidden(String id) {
        return chapterHidden.contains(id);
    }

    public boolean completed(String key) {
        return completed.contains(key);
    }

    public Set<String> completed() {
        return completed;
    }

    public Set<String> stages() {
        return stages;
    }

    /** The quest keys whose {@code reached_when} guidance condition the server currently reads as met. */
    public Set<String> guideReached() {
        return java.util.Collections.unmodifiableSet(guideReached);
    }

    /** Whether the server evaluated {@code reached_when} as true for this guide item. */
    public boolean isGuideReached(String key) {
        return key != null && guideReached.contains(key);
    }

    /** Alias for {@link #isGuideReached(String)}. */
    public boolean guideReached(String key) {
        return isGuideReached(key);
    }

    /** The referenced Minecraft advancement ids the server currently reads as completed for this player. */
    public Set<String> guideAdvancements() {
        return java.util.Collections.unmodifiableSet(guideAdvancements);
    }

    /** Whether the server sent this advancement id in {@code guide_advancements}. */
    public boolean isAdvancementDone(String id) {
        return id != null && guideAdvancements.contains(id);
    }

    private static ProgressRules.State stateOf(String name) {
        if (name != null) {
            for (ProgressRules.State s : ProgressRules.State.values()) {
                if (s.name().equals(name)) {
                    return s;
                }
            }
        }
        return ProgressRules.State.LOCKED;
    }

    private static String text(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static int number(JsonElement e, int fallback) {
        if (e == null || !e.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : fallback;
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static Set<Map.Entry<String, JsonElement>> entries(JsonObject json) {
        return json.entrySet();
    }

    private static JsonObject obj(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    private static com.google.gson.JsonArray array(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new com.google.gson.JsonArray();
    }
}
