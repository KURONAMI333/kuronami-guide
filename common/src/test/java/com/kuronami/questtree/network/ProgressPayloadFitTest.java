package com.kuronami.questtree.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The 2026-10-24 fix: a progress packet over the limit is fitted by cutting the oldest recent entries. */
class ProgressPayloadFitTest {

    private static String text(Random random, int chars) {
        StringBuilder out = new StringBuilder(chars);
        for (int i = 0; i < chars; i++) {
            out.append((char) ('a' + random.nextInt(26)));
        }
        return out.toString();
    }

    private static JsonObject progressWithRecent(int count, int chars, long seed) {
        Random random = new Random(seed);
        JsonObject progress = new JsonObject();
        JsonArray completed = new JsonArray();
        completed.add("pack:chapter/first");
        completed.add("pack:chapter/second");
        progress.add("completed", completed);
        JsonObject tasks = new JsonObject();
        tasks.addProperty("pack:chapter/first#0", 5);
        progress.add("tasks", tasks);
        progress.addProperty("level", 3);
        JsonArray recent = new JsonArray();
        // newest first, like PlayerProgress.recent
        for (int i = 0; i < count; i++) {
            recent.add("complete|pack:chapter/node_" + i + "|" + text(random, chars));
        }
        progress.add("recent", recent);
        return progress;
    }

    @Test
    void recentIsCutOldestFirstUntilThePacketFits() {
        JsonObject progress = progressWithRecent(20, 200, 1);
        int payloadMax = 2048;
        ProgressPayloadFit.Result result = ProgressPayloadFit.fit(progress, payloadMax);

        assertFalse(result.tooLarge(payloadMax));
        assertTrue(result.data().length <= payloadMax);
        assertTrue(result.droppedRecent() > 0);
        JsonArray kept = result.json().getAsJsonArray("recent");
        assertEquals(20 - result.droppedRecent(), kept.size());
        for (int i = 0; i < kept.size(); i++) {
            assertEquals(progress.getAsJsonArray("recent").get(i).toString(), kept.get(i).toString(),
                "newest entries stay");
        }
        // the caller's JSON is not changed
        assertEquals(20, progress.getAsJsonArray("recent").size());
    }

    @Test
    void everyKeyOutsideRecentIsKeptAtItsValue() {
        JsonObject progress = progressWithRecent(20, 200, 2);
        ProgressPayloadFit.Result result = ProgressPayloadFit.fit(progress, 2048);

        assertTrue(result.droppedRecent() > 0);
        for (Map.Entry<String, JsonElement> entry : progress.entrySet()) {
            if (entry.getKey().equals("recent")) {
                continue;
            }
            assertEquals(entry.getValue().toString(), result.json().get(entry.getKey()).toString(),
                    entry.getKey());
        }
    }

    @Test
    void anEmptyRecentListIsReturnedAsItIsAndStillTooLarge() {
        Random random = new Random(3);
        JsonObject progress = new JsonObject();
        JsonArray recent = new JsonArray();
        progress.add("recent", recent);
        JsonArray completed = new JsonArray();
        for (int i = 0; i < 3000; i++) {
            completed.add("pack:chapter/node_" + i + "_" + text(random, 30));
        }
        progress.add("completed", completed);

        ProgressPayloadFit.Result result = ProgressPayloadFit.fit(progress, 1024);

        assertEquals(0, result.droppedRecent());
        assertTrue(result.tooLarge(1024));
        assertSame(progress, result.json());
    }

    @Test
    void aPacketThatAlreadyFitsIsLeftAlone() {
        JsonObject progress = progressWithRecent(3, 10, 4);
        ProgressPayloadFit.Result result = ProgressPayloadFit.fit(progress, ProgressPayload.MAX);

        assertEquals(0, result.droppedRecent());
        assertSame(progress, result.json());
        assertEquals(ProgressPayloadFit.compress(progress.toString()).length, result.data().length);
    }

    private static JsonObject guideViewWithRecent(int nodes, int recentCount) {
        JsonObject progress = new JsonObject();
        JsonObject views = new JsonObject();
        JsonObject fractions = new JsonObject();
        JsonObject tasks = new JsonObject();
        for (int i = 0; i < nodes; i++) {
            String key = "pack:chapter/node_" + i;
            JsonObject view = new JsonObject();
            view.addProperty("stage", 0);
            view.addProperty("state", "OPEN");
            views.add(key, view);
            fractions.addProperty(key, 0.5);
            JsonObject counts = new JsonObject();
            counts.addProperty("0#0", i);
            tasks.add(key, counts);
        }
        progress.add("views", views);
        progress.add("fractions", fractions);
        progress.add("tasks", tasks);
        JsonArray recent = new JsonArray();
        for (int i = 0; i < recentCount; i++) {
            recent.add("complete|pack:chapter/node_" + i + "|" + text(new Random(i), 80));
        }
        progress.add("recent", recent);
        return progress;
    }

    @Test
    void theGuideViewShapeFitsByCuttingOnlyItsRecentList() {
        JsonObject progress = guideViewWithRecent(20, 40);
        JsonObject withoutRecent = progress.deepCopy();
        withoutRecent.add("recent", new JsonArray());
        int full = ProgressPayloadFit.compress(progress.toString()).length;
        int bare = ProgressPayloadFit.compress(withoutRecent.toString()).length;
        assertTrue(full > bare, "the recent list is what makes this shape too big");
        int payloadMax = bare + (full - bare) / 2;
        ProgressPayloadFit.Result result = ProgressPayloadFit.fit(progress, payloadMax);

        assertFalse(result.tooLarge(payloadMax));
        assertTrue(result.droppedRecent() > 0);
        for (String key : new String[]{"views", "fractions", "tasks"}) {
            assertEquals(progress.get(key).toString(), result.json().get(key).toString(),
                    key + " is never dropped to fit");
        }
        assertEquals(40 - result.droppedRecent(), result.json().getAsJsonArray("recent").size());
    }

    @Test
    void aGuideViewTooLargeWithoutRecentStaysTooLarge() {
        JsonObject progress = guideViewWithRecent(3000, 0);
        ProgressPayloadFit.Result result = ProgressPayloadFit.fit(progress, 1024);

        assertEquals(0, result.droppedRecent());
        assertTrue(result.tooLarge(1024));
    }
}
