package com.kuronami.questtree.client;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.state.GuideOps;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.state.GuideViewPayload;
import com.kuronami.questtree.progress.ProgressRules;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The client only decodes what the server decided; a v2-only open never reaches a client-side rule. */
class GuideClientViewTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);

    @Test
    void aV2OnlyOpenArrivesAsOpen() {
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
        new GuideOps(data, rules).addValue(state, SOLO, "insight", 2);
        JsonObject sent = GuideViewPayload.build(state, rules, SOLO, NOW, null);

        GuideClientView view = GuideClientView.read(sent);
        assertEquals(ProgressRules.State.OPEN, view.state("test:c/nested"));
        assertFalse(view.chapterLocked("test:missing"));
        assertTrue(view.visible("test:c/nested"));
    }

    @Test
    void theSecondStageCounterAndLockAreReadFromTheSentMaps() throws IOException {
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
        GuideClientView opened = GuideClientView.read(GuideViewPayload.build(state, rules, SOLO, NOW, null));
        assertEquals(ProgressRules.State.OPEN, opened.state(press));
        assertTrue(opened.taskOpen(press, 0));

        ops.setTask(state, SOLO, press, 1, 0, 1);
        GuideClientView view = GuideClientView.read(GuideViewPayload.build(state, rules, SOLO, NOW, null));
        assertEquals(1, view.progress().task(press, 0), "the stage-1 count is what the details sheet reads");
        assertEquals(1, view.completions("kuronami_fi:basics/first"));
    }

    @Test
    void aKeyTheServerDidNotSendStaysClosed() {
        GuideClientView empty = GuideClientView.read(new com.google.gson.JsonObject());
        assertEquals(ProgressRules.State.LOCKED, empty.state("test:p1/node"));
        assertFalse(empty.taskOpen("test:p1/node", 0));
        assertFalse(empty.visible("test:p1/node"));
        assertFalse(empty.canRespec("test:p1"));
    }

    @Test
    void aV1PayloadWithoutTheV2FieldsReadsOneStageAndNoReset() {
        JsonObject v1 = new JsonObject();
        JsonObject views = new JsonObject();
        JsonObject one = new JsonObject();
        one.addProperty("stage", 0);
        one.addProperty("state", "OPEN");
        views.add("test:p1/node", one);
        v1.add("views", views);

        GuideClientView view = GuideClientView.read(v1);
        assertEquals(1, view.guideStageCount("test:p1/node"));
        assertEquals(0L, view.resetAtMs("test:p1/node"));
        assertTrue(view.problems().isEmpty());
        assertEquals(1, view.guideStageCount("never:sent"), "an unknown key still answers one stage");
    }

    @Test
    void theStageCountAndResetAreReadFromTheSentView() {
        JsonObject sent = new JsonObject();
        JsonObject views = new JsonObject();
        JsonObject three = new JsonObject();
        three.addProperty("stage", 1);
        three.addProperty("state", "OPEN");
        three.addProperty("stages", 3);
        three.addProperty("reset_at_ms", 1_700_000_000_000L);
        views.add("test:p1/node", three);
        sent.add("views", views);

        GuideClientView view = GuideClientView.read(sent);
        assertEquals(1, view.guideStage("test:p1/node"));
        assertEquals(3, view.guideStageCount("test:p1/node"));
        assertEquals(1_700_000_000_000L, view.resetAtMs("test:p1/node"));
    }

    @Test
    void aStageCountBelowOneIsClampedToOne() {
        JsonObject sent = new JsonObject();
        JsonObject views = new JsonObject();
        JsonObject none = new JsonObject();
        none.addProperty("stage", 0);
        none.addProperty("stages", 0);
        views.add("test:p1/node", none);
        sent.add("views", views);

        assertEquals(1, GuideClientView.read(sent).guideStageCount("test:p1/node"));
    }

    @Test
    void theStageIndexClampsToTheStagesRead() {
        JsonObject sent = new JsonObject();
        JsonObject views = new JsonObject();
        JsonObject two = new JsonObject();
        two.addProperty("stage", 5);
        two.addProperty("stages", 2);
        views.add("test:p1/node", two);
        sent.add("views", views);

        assertEquals(1, GuideClientView.read(sent).stageIndex("test:p1/node"));
        assertEquals(0, GuideClientView.read(sent).stageIndex("never:sent"));
    }

    @Test
    void aCountdownReadsTheSameInEveryLanguage() {
        assertEquals("", GuideClientView.countdown(0, 1000));
        assertEquals("", GuideClientView.countdown(1000, 1000));
        assertEquals("", GuideClientView.countdown(999, 1000));
        assertEquals("0:01", GuideClientView.countdown(2000, 1000), "a part-second left still reads one second");
        assertEquals("12:34", GuideClientView.countdown(754_000, 0));
        assertEquals("1:02:03", GuideClientView.countdown(3_723_000, 0));
        assertEquals("10:00:00", GuideClientView.countdown(36_000_000, 0));
    }

    @Test
    void problemsAreReadInOrderWithSeverity() {
        JsonObject sent = new JsonObject();
        com.google.gson.JsonArray problems = new com.google.gson.JsonArray();
        problems.add(problem("ERROR", "chapters/c.json", "items.a.tasks", "bad task"));
        problems.add(problem("WARN", "books/main.json", "values.insight", "unknown owner"));
        sent.add("problems", problems);

        java.util.List<GuideClientView.Problem> read = GuideClientView.read(sent).problems();
        assertEquals(2, read.size());
        assertTrue(read.get(0).isError());
        assertEquals("chapters/c.json", read.get(0).file());
        assertEquals("items.a.tasks", read.get(0).path());
        assertEquals("bad task", read.get(0).message());
        assertFalse(read.get(1).isError());
        assertEquals("WARN", read.get(1).severity());
    }

    @Test
    void problemsAreImmutableToTheReader() {
        JsonObject sent = new JsonObject();
        com.google.gson.JsonArray problems = new com.google.gson.JsonArray();
        problems.add(problem("ERROR", "a.json", "x", "y"));
        sent.add("problems", problems);

        java.util.List<GuideClientView.Problem> first = GuideClientView.read(sent).problems();
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertEquals(1, GuideClientView.read(sent).problems().size());
    }

    private static JsonObject problem(String severity, String file, String path, String message) {
        JsonObject p = new JsonObject();
        p.addProperty("severity", severity);
        p.addProperty("file", file);
        p.addProperty("path", path);
        p.addProperty("message", message);
        return p;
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
        try (InputStream in = GuideClientViewTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
