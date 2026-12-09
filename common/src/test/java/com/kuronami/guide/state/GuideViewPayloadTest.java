package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The server sends the states the client shows: no v2 condition is left for the client to judge. */
class GuideViewPayloadTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);

    @Test
    void nestedAllAndNotGatesOpenOnTheServer() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"values":{"insight":{"owner":"team","start":0}}}
                        """),
                Map.of("chapters/c.json", """
                        {"book":"test:main","items":{"nested":{
                          "opens":{"all":[{"type":"value","value":"insight","min":2},
                                          {"not":{"type":"mod_loaded","mod":"no_such_mod"}}]},
                          "tasks":[{"type":"checkmark"}]}}}
                        """));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        String key = "test:c/nested";

        JsonObject before = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertEquals("LOCKED", before.getAsJsonObject("views").getAsJsonObject(key).get("state").getAsString(),
                "a locked tile is still visible, but it is not unlocked");
        assertFalse(has(before.getAsJsonArray("unlocked"), key));

        new GuideOps(data, rules).addValue(state, SOLO, "insight", 2);
        JsonObject after = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertEquals("OPEN", after.getAsJsonObject("views").getAsJsonObject(key).get("state").getAsString(),
                "all/not are evaluated here, so the tile arrives open");
        assertTrue(has(after.getAsJsonArray("visible"), key));
        assertTrue(has(after.getAsJsonArray("unlocked"), key));
    }

    @Test
    void theSecondStageOfTheShippedTwoStageItemIsSentAsOpen() throws IOException {
        GuideData data = shippedPack();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String press = "kuronami_fi:machines/press";

        complete(ops, state, "kuronami_fi:basics/first");
        ops.addValue(state, SOLO, "insight", 1);
        ops.setTask(state, SOLO, press, 0, 0, 1);
        ops.completeStage(state, SOLO, NOW, press, new Random());
        complete(ops, state, "kuronami_fi:basics/second");

        JsonObject out = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        JsonObject view = out.getAsJsonObject("views").getAsJsonObject(press);
        assertEquals(1, view.get("stage").getAsInt());
        assertEquals("OPEN", view.get("state").getAsString());
        assertTrue(out.getAsJsonObject("tasks").getAsJsonObject(press).has("1#0"),
                "the stage-1 counter is sent under its own stage");
        assertTrue(out.getAsJsonObject("task_open").has(press + "#0"));
    }

    @Test
    void everyMapTheScreensReadIsPresent() throws IOException {
        GuideData data = shippedPack();
        GuideRules rules = new GuideRules(data, Set.of());
        JsonObject out = GuideViewPayload.build(new GuideState(), rules, SOLO, NOW, null);
        for (String key : new String[]{"views", "fractions", "visible", "unlocked", "task_open",
                "chapter_locked", "chapter_hidden", "points", "levels", "xp", "exchange", "tasks",
                "claims", "completions", "completed", "completed_at", "stages", "recent", "flags"}) {
            assertTrue(out.has(key), key + " is part of the sent shape");
        }
        assertEquals(0, out.getAsJsonObject("views").getAsJsonObject("kuronami_fi:machines/gated")
                .get("stage").getAsInt());
        assertFalse(has(out.getAsJsonArray("chapter_hidden"), "test:missing"));
    }

    /** Building a payload for a player who never had a record must not write an empty bucket into the save. */
    @Test
    void payloadForNeverSeenPlayerCreatesNoBucket() throws IOException {
        GuideData data = shippedPack();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();

        GuideViewPayload.build(state, rules, SOLO, NOW, null);

        org.junit.jupiter.api.Assertions.assertTrue(state.ownersOf(GuideState.Scope.PLAYER).isEmpty(),
                "no PLAYER bucket is created by merely asking");
        org.junit.jupiter.api.Assertions.assertTrue(state.ownersOf(GuideState.Scope.TEAM).isEmpty(),
                "no TEAM bucket is created by merely asking");
        assertFalse(state.toJson().getAsJsonObject("buckets").has("PLAYER:p"),
                "the saved shape carries no record for the never-seen player");
    }

    private static void complete(GuideOps ops, GuideState state, String key) {
        int tasks = ops.rules().data().item(key).stages().get(0).tasks().size();
        for (int i = 0; i < tasks; i++) {
            ops.setTask(state, SOLO, key, 0, i, 1);
        }
        ops.completeStage(state, SOLO, NOW, key, new Random());
    }

    private static GuideData shippedPack() throws IOException {
        String root = "/fixtures/kuronami_guide_testpack/";
        return GuideDataReader.read("kuronami_fi",
                Map.of("books/main.json", fixture(root + "data/kuronami_fi/kuronami_guide/books/main.json")),
                Map.of(
                        "chapters/basics.json", fixture(root + "data/kuronami_fi/kuronami_guide/chapters/basics.json"),
                        "chapters/machines.json", fixture(root + "data/kuronami_fi/kuronami_guide/chapters/machines.json")));
    }

    private static String fixture(String path) throws IOException {
        try (InputStream in = GuideViewPayloadTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static boolean has(JsonArray array, String value) {
        for (var e : array) {
            if (e.isJsonPrimitive() && value.equals(e.getAsString())) {
                return true;
            }
        }
        return false;
    }
}
