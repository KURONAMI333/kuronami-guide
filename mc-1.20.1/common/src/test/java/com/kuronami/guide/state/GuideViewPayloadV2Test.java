package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The additive v2 fields the client reads: stage counts on the tile, the next reset time when one is still ahead, and
 * the problems an operator receives with the view. The older keys stay untouched.
 */
class GuideViewPayloadV2Test {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1_000_000L);

    @Test
    void viewCarriesTheTotalNumberOfStages() {
        GuideData data = data("""
                {"items": {
                  "one": {"tasks": [{"type": "checkmark"}]},
                  "three": {"stages": [
                    {"tasks": [{"type": "checkmark"}]},
                    {"tasks": [{"type": "checkmark"}]},
                    {"tasks": [{"type": "checkmark"}]}]}}}
                """);
        JsonObject views = GuideViewPayload.build(new GuideState(), new GuideRules(data, Set.of()),
                SOLO, NOW, null).getAsJsonObject("views");
        assertEquals(1, views.getAsJsonObject("test:c/one").get("stages").getAsInt());
        assertEquals(3, views.getAsJsonObject("test:c/three").get("stages").getAsInt());
    }

    @Test
    void cooldownResetIsCompletedAtPlusResetAfterAndDropsOnExpiry() {
        String key = "test:c/wait";
        GuideOps ops = ops("""
                {"items": {"wait": {"tasks": [{"type": "checkmark"}], "lifetime": {"reset_after": 10}}}}
                """);
        GuideState state = new GuideState();
        ops.setTask(state, SOLO, key, 0, 0, 1);
        ops.completeStage(state, SOLO, NOW, key, new Random());

        JsonObject running = GuideViewPayload.build(state, ops.rules(), SOLO, NOW, null);
        long expected = NOW.realTimeMillis() + 10_000L;
        assertEquals(expected, running.getAsJsonObject("views").getAsJsonObject(key)
                .get("reset_at_ms").getAsLong());

        JsonObject expired = GuideViewPayload.build(state, ops.rules(), SOLO,
                new GuideState.Time(100, expected), null);
        assertFalse(expired.getAsJsonObject("views").getAsJsonObject(key).has("reset_at_ms"),
                "a reset that has come is no longer sent");
    }

    @Test
    void dailyAndWeeklyResetsSendTheirNextBoundary() {
        String dailyKey = "test:c/daily";
        GuideOps daily = ops("""
                {"items": {"daily": {"tasks": [{"type": "checkmark"}], "lifetime": {"reset": "daily"}}}}
                """);
        GuideState dailyState = new GuideState();
        daily.setTask(dailyState, SOLO, dailyKey, 0, 0, 1);
        daily.completeStage(dailyState, SOLO, NOW, dailyKey, new Random());
        long dayTicks = 1L * 24000L - NOW.gameTick();
        assertEquals(NOW.realTimeMillis() + dayTicks * 50L,
                GuideViewPayload.build(dailyState, daily.rules(), SOLO, NOW, null)
                        .getAsJsonObject("views").getAsJsonObject(dailyKey).get("reset_at_ms").getAsLong());

        String weeklyKey = "test:c/weekly";
        GuideOps weekly = ops("""
                {"items": {"weekly": {"tasks": [{"type": "checkmark"}], "lifetime": {"reset": "weekly"}}}}
                """);
        GuideState weeklyState = new GuideState();
        weekly.setTask(weeklyState, SOLO, weeklyKey, 0, 0, 1);
        weekly.completeStage(weeklyState, SOLO, NOW, weeklyKey, new Random());
        long weekTicks = 7L * 24000L - NOW.gameTick();
        assertEquals(NOW.realTimeMillis() + weekTicks * 50L,
                GuideViewPayload.build(weeklyState, weekly.rules(), SOLO, NOW, null)
                        .getAsJsonObject("views").getAsJsonObject(weeklyKey).get("reset_at_ms").getAsLong());
    }

    /**
     * The stored reset day is a world-day boundary written from {@code dayTime}, so the remaining time comes from
     * {@code dayTime} — a monotonic game tick that a restart or {@code /time set} moved must not eat the reset.
     */
    @Test
    void dailyResetCountsDownFromDayTimeNotGameTick() {
        String dailyKey = "test:c/daily";
        GuideOps daily = ops("""
                {"items": {"daily": {"tasks": [{"type": "checkmark"}], "lifetime": {"reset": "daily"}}}}
                """);
        GuideState state = new GuideState();
        daily.setTask(state, SOLO, dailyKey, 0, 0, 1);
        daily.completeStage(state, SOLO, NOW, dailyKey, new Random());
        // midday of day 0, while the monotonic game tick has run far past the boundary
        GuideState.Time midday = new GuideState.Time(999_999_999L, 2_000_000L, 12_000L);
        long remainingTicks = 24_000L - 12_000L;
        assertEquals(midday.realTimeMillis() + remainingTicks * 50L,
                GuideViewPayload.build(state, daily.rules(), SOLO, midday, null)
                        .getAsJsonObject("views").getAsJsonObject(dailyKey).get("reset_at_ms").getAsLong());
    }

    @Test
    void aRepeatAtItsMaxSendsNoReset() {
        String key = "test:c/once";
        GuideOps ops = ops("""
                {"items": {"once": {"tasks": [{"type": "checkmark"}],
                  "lifetime": {"reset_after": 10, "max": 1}}}}
                """);
        GuideState state = new GuideState();
        ops.setTask(state, SOLO, key, 0, 0, 1);
        ops.completeStage(state, SOLO, NOW, key, new Random());
        assertFalse(GuideViewPayload.build(state, ops.rules(), SOLO, NOW, null)
                .getAsJsonObject("views").getAsJsonObject(key).has("reset_at_ms"));
    }

    @Test
    void adminProblemsRideAlongWithoutDroppingAnyExistingKey() {
        GuideData data = data("""
                {"items": {"a": {"tasks": [{"type": "checkmark"}]}}}
                """);
        JsonArray problems = new JsonArray();
        JsonObject one = new JsonObject();
        one.addProperty("severity", "ERROR");
        one.addProperty("file", "chapters/c.json");
        one.addProperty("path", "items.a.tasks");
        one.addProperty("message", "bad task");
        problems.add(one);
        JsonObject extras = new JsonObject();
        extras.add("problems", problems);

        JsonObject out = GuideViewPayload.build(new GuideState(), new GuideRules(data, Set.of()),
                SOLO, NOW, extras);
        assertEquals(1, out.getAsJsonArray("problems").size());
        assertEquals("ERROR", out.getAsJsonArray("problems").get(0).getAsJsonObject()
                .get("severity").getAsString());
        for (String key : new String[]{"views", "fractions", "visible", "unlocked", "task_open",
                "chapter_locked", "chapter_hidden", "points", "levels", "xp", "exchange", "tasks",
                "claims", "completions", "completed", "completed_at", "stages", "recent", "flags"}) {
            assertTrue(out.has(key), key + " is still part of the sent shape");
        }
        assertEquals(1, out.getAsJsonObject("views").getAsJsonObject("test:c/a")
                .get("stages").getAsInt());
    }

    private static GuideOps ops(String chapter) {
        GuideData data = data(chapter);
        GuideRules rules = new GuideRules(data, Set.of());
        return new GuideOps(data, rules);
    }

    private static GuideData data(String chapter) {
        return GuideDataReader.read("test",
                Map.of("books/main.json", "{\"values\": {}}"),
                Map.of("chapters/c.json", chapter));
    }
}
