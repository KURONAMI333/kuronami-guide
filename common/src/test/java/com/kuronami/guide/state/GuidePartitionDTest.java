package com.kuronami.guide.state;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Partition D: the shipped test pack's v2-only gates are judged by GuideRules on the server side, and the stage
 * completion, cost and value rewards are applied by GuideOps to GuideState. No v1 working record is involved.
 */
class GuidePartitionDTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);
    private static final String FIRST = "kuronami_fi:basics/first";
    private static final String SECOND = "kuronami_fi:basics/second";
    private static final String PRESS = "kuronami_fi:machines/press";
    private static final String GATED = "kuronami_fi:machines/gated";

    private record Fixture(GuideData data, GuideRules rules, GuideOps ops, GuideState state) {
    }

    @Test
    void aValueGateOpensOnlyWhenTheDeclaredValueIsHighEnough() throws IOException {
        Fixture f = fixture();
        assertEquals(GuideRules.State.LOCKED, f.rules().view(f.state(), SOLO, NOW, GATED).state(),
                "the gate needs insight >= 5");

        f.ops().addValue(f.state(), SOLO, "insight", 4);
        assertEquals(GuideRules.State.LOCKED, f.rules().view(f.state(), SOLO, NOW, GATED).state());

        f.ops().addValue(f.state(), SOLO, "insight", 1);
        assertEquals(GuideRules.State.OPEN, f.rules().view(f.state(), SOLO, NOW, GATED).state());

        f.ops().setTask(f.state(), SOLO, GATED, 0, 0, 1);
        assertEquals(GuideRules.State.CLAIM, f.rules().view(f.state(), SOLO, NOW, GATED).state());
        f.ops().completeStage(f.state(), SOLO, NOW, GATED, new Random());
        assertEquals(GuideRules.State.DONE, f.rules().view(f.state(), SOLO, NOW, GATED).state());
        assertNotNull(f.state().stageTime(SOLO, GATED, f.rules().itemScope(f.data().item(GATED)), 0));
    }

    @Test
    void aTwoStageItemOpensItsSecondStageAndPaysCostAndValueReward() throws IOException {
        Fixture f = fixture();
        GuideState.Scope scope = f.rules().itemScope(f.data().item(PRESS));
        assertEquals(GuideRules.State.LOCKED, f.rules().view(f.state(), SOLO, NOW, PRESS).state());

        complete(f, FIRST);
        assertEquals(GuideRules.State.OPEN, f.rules().view(f.state(), SOLO, NOW, PRESS).state(),
                "stage 0 opens once first is done");

        f.ops().addValue(f.state(), SOLO, "insight", 1);
        f.ops().setTask(f.state(), SOLO, PRESS, 0, 0, 1);
        assertEquals(GuideRules.State.CLAIM, f.rules().view(f.state(), SOLO, NOW, PRESS).state());
        f.ops().completeStage(f.state(), SOLO, NOW, PRESS, new Random());

        assertEquals(1.0, f.state().value(SOLO, "kuronami_fi:insight", GuideRules.scope(
                f.rules().declaration("insight").owner()), 0.0),
                "the stage cost takes one and its value reward gives one back");

        assertEquals(GuideRules.State.LOCKED, f.rules().view(f.state(), SOLO, NOW, PRESS).state(),
                "stage 1 waits for second, which the v1 mapper cannot express");
        complete(f, SECOND);
        f.ops().setTask(f.state(), SOLO, PRESS, 1, 0, 1);
        assertEquals(GuideRules.State.CLAIM, f.rules().view(f.state(), SOLO, NOW, PRESS).state(),
                "stage 1's own opens condition is judged by GuideRules");
        f.ops().completeStage(f.state(), SOLO, NOW, PRESS, 1, new Random());
        assertEquals(GuideRules.State.CLAIM, f.rules().view(f.state(), SOLO, NOW, PRESS).state(),
                "the stage 0 value reward has not been collected yet");
        assertEquals(2, f.state().completions(SOLO, PRESS, scope));
    }

    @Test
    void anAdminForceCompletesAgainWhereAPlayerEventIsBlocked() throws IOException {
        Fixture f = fixture();
        f.ops().setTask(f.state(), SOLO, FIRST, 0, 0, 1);
        assertEquals(1, f.ops().completeStage(f.state(), SOLO, NOW, FIRST, new Random()).size());
        assertTrue(f.ops().completeStage(f.state(), SOLO, NOW, FIRST, new Random()).isEmpty(),
                "a player event cannot finish the same stage twice in one tick");
        assertNotNull(f.ops().completeStage(f.state(), SOLO, NOW, FIRST, new Random(), true),
                "the admin's force bypasses that guard");
        assertEquals(1, f.ops().completeStage(f.state(), SOLO, NOW, FIRST, new Random(), true).size());
    }

    private static void complete(Fixture f, String key) {
        int tasks = f.data().item(key).stages().get(0).tasks().size();
        for (int i = 0; i < tasks; i++) {
            f.ops().setTask(f.state(), SOLO, key, 0, i, 1);
        }
        f.ops().completeStage(f.state(), SOLO, NOW, key, new Random());
    }

    private static Fixture fixture() throws IOException {
        String root = "/fixtures/kuronami_guide_testpack/";
        GuideData data = GuideDataReader.read("kuronami_fi",
                Map.of("books/main.json", fixture(root + "data/kuronami_fi/kuronami_guide/books/main.json")),
                Map.of(
                        "chapters/basics.json", fixture(root + "data/kuronami_fi/kuronami_guide/chapters/basics.json"),
                        "chapters/machines.json", fixture(root + "data/kuronami_fi/kuronami_guide/chapters/machines.json")));
        GuideRules rules = new GuideRules(data, Set.of());
        return new Fixture(data, rules, new GuideOps(data, rules), new GuideState());
    }

    private static String fixture(String path) throws IOException {
        try (InputStream in = GuidePartitionDTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
