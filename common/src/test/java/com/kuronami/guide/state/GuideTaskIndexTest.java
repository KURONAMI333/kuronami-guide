package com.kuronami.guide.state;

import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The index behind game events must cover every stage, and only the owner's current stage may move. */
class GuideTaskIndexTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);
    private static final String FIRST = "kuronami_fi:basics/first";
    private static final String SECOND = "kuronami_fi:basics/second";
    private static final String PRESS = "kuronami_fi:machines/press";

    @Test
    void theSecondStagesCheckmarkIsIndexedButHeldUntilStageZeroIsDone() throws IOException {
        GuideData data = shippedPack();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        GuideTaskIndex index = new GuideTaskIndex(data);

        List<GuideTaskIndex.Ref> checkmarks = index.ofType("checkmark").stream()
                .filter(r -> PRESS.equals(r.itemKey())).toList();
        assertEquals(List.of(1), checkmarks.stream().map(GuideTaskIndex.Ref::stage).toList(),
                "press has a checkmark only in its second stage; the v1 bundle cannot see it");

        GuideTaskIndex.Ref secondStage = checkmarks.get(0);
        assertFalse(index.current(rules, state, SOLO, NOW, "checkmark", t -> true).contains(secondStage),
                "before stage 0 the second stage must not move");

        complete(ops, rules, state, FIRST);
        ops.addValue(state, SOLO, "insight", 1);
        ops.setTask(state, SOLO, PRESS, 0, 0, 1);
        ops.completeStage(state, SOLO, NOW, PRESS, new Random());
        complete(ops, rules, state, SECOND);

        assertEquals(GuideRules.State.OPEN, rules.view(state, SOLO, NOW, PRESS).state());
        List<GuideTaskIndex.Ref> movable = index.current(rules, state, SOLO, NOW, "checkmark", t -> true);
        assertTrue(movable.contains(secondStage), "once stage 0 is done the event can reach stage 1");

        ops.setTask(state, SOLO, PRESS, secondStage.stage(), secondStage.index(), 1);
        assertEquals(GuideRules.State.CLAIM, rules.view(state, SOLO, NOW, PRESS).state(),
                "the stage 1 count written through the ref is the one the view reads");

        ops.completeStage(state, SOLO, NOW, PRESS, secondStage.stage(), new Random());
        assertFalse(index.current(rules, state, SOLO, NOW, "checkmark", t -> true).contains(secondStage),
                "once the whole item is done its tasks stop moving");
    }

    private static void complete(GuideOps ops, GuideRules rules, GuideState state, String key) {
        int tasks = rules.data().item(key).stages().get(0).tasks().size();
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
        try (InputStream in = GuideTaskIndexTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
