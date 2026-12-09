package com.kuronami.guide.api;

import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.server.ProgressAccess;
import com.kuronami.guide.state.GuideOps;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.state.GuideTaskIndex;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STAGE4_API_DESIGN sections 1-2 and 5 (Java side): {@code kuronami_guide:event} tasks count live or from the
 * accumulated counter, one firing cannot finish two sequential steps, an unregistered event still accumulates,
 * the counter's owner scope is its spec's, and the outward read ({@code progress().item()} states and
 * {@code value()} numbers) maps the internal view 1:1. Driven through the pure core ({@link ProgressAccess}
 * overloads that take no player), the same plan the server path writes through.
 */
class GuideEventProgressTest {

    private static final String BOOK = """
            {"values": {"insight": {"owner": "team", "start": 0},
                        "warp": {"owner": "player", "start": 0},
                        "skill": {"owner": "team", "start": 2, "per_level": 100}}}
            """;

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world1");
    private static final GuideState.Time START = new GuideState.Time(0, 0);
    private static final GuideState.Scope TEAM = GuideState.Scope.TEAM;
    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static final String EVENT = "kuronami_guide:event";
    private static final ResourceLocation BELL = ResourceLocation.fromNamespaceAndPath("example", "bell");
    private static final ResourceLocation ORPHAN = ResourceLocation.fromNamespaceAndPath("example", "orphan");
    private static final ResourceLocation MINE = ResourceLocation.fromNamespaceAndPath("example", "mine");

    @BeforeAll
    static void gameVersion() {
        SharedConstants.tryDetectVersion();
    }

    @AfterEach
    void forget() {
        GuideApi.unregisterEvent("example:mine");
    }

    private static GuideData data(String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", BOOK),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":" + items + "}"));
    }

    private static String key(String id) {
        return "test:p1/" + id;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("test", path);
    }

    private static String eventTask(String event, int count) {
        return "{\"type\": \"" + EVENT + "\", \"event\": \"" + event + "\", \"count\": " + count + "}";
    }

    /** One firing the way the server path does it: the counter grows, then the open tasks that name it move. */
    private static void fire(GuideRules rules, GuideState state, GuideState.Actor actor, GuideTaskIndex index,
                             ResourceLocation event, long delta) {
        ProgressAccess.addEventValue(state, actor, event, delta);
        ProgressAccess.applyEvent(rules, state, actor, START, index, event, delta);
    }

    private static long task(GuideRules rules, GuideState state, GuideState.Actor actor, GuideData data,
                             String item, int stage, int index) {
        return rules.task(state, actor, data.item(key(item)), stage, index);
    }

    @Test
    void aLiveTaskCountsFiringsWhileOpenAndClampsAtItsTarget() {
        GuideData data = data("{\"bell\": {\"stages\": [{\"tasks\": [" + eventTask("example:bell", 3) + "]}]}}");
        GuideRules rules = new GuideRules(data, Set.of());
        GuideTaskIndex index = new GuideTaskIndex(data);
        GuideState state = new GuideState();

        fire(rules, state, ALICE, index, BELL, 2);
        assertEquals(2, task(rules, state, ALICE, data, "bell", 0, 0));
        fire(rules, state, ALICE, index, BELL, 2);
        assertEquals(3, task(rules, state, ALICE, data, "bell", 0, 0), "a firing never overshoots the target");
        assertEquals(GuideApi.State.CLAIM,
                ProgressAccess.itemView(rules, id("p1/bell"), state, ALICE, START).state());
    }

    @Test
    void aTotalTaskCatchesUpAfterItsStageOpensALiveOneDoesNot() {
        GuideData data = data("""
                {"gatedlive": {"stages": [{"opens": {"type": "value", "value": "insight", "min": 5},
                    "tasks": [%s]}]},
                 "gatedtotal": {"stages": [{"opens": {"type": "value", "value": "insight", "min": 5},
                    "tasks": [{"type": "%s", "event": "example:bell", "count": 2, "mode": "total"}]}]}}
                """.formatted(eventTask("example:bell", 2), EVENT));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideTaskIndex index = new GuideTaskIndex(data);
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        assertEquals(GuideApi.State.LOCKED,
                ProgressAccess.itemView(rules, id("p1/gatedtotal"), state, ALICE, START).state());
        fire(rules, state, ALICE, index, BELL, 2);
        assertEquals(0, task(rules, state, ALICE, data, "gatedlive", 0, 0), "a locked task does not move");
        assertEquals(0, task(rules, state, ALICE, data, "gatedtotal", 0, 0));

        ops.addValue(state, ALICE, "insight", 5);
        fire(rules, state, ALICE, index, BELL, 1);
        assertEquals(1, task(rules, state, ALICE, data, "gatedlive", 0, 0),
                "live counts only the firing after the stage opened");
        assertEquals(2, task(rules, state, ALICE, data, "gatedtotal", 0, 0),
                "total reads the counter, firings before the unlock included");
    }

    @Test
    void oneFiringCannotFinishTwoSequentialSteps() {
        GuideData data = data("""
                {"seq": {"sequential_tasks": true, "stages": [{"tasks": [%s, %s]}]}}
                """.formatted(eventTask("example:bell", 1), eventTask("example:bell", 1)));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideTaskIndex index = new GuideTaskIndex(data);
        GuideState state = new GuideState();

        fire(rules, state, ALICE, index, BELL, 5);
        assertEquals(1, task(rules, state, ALICE, data, "seq", 0, 0));
        assertEquals(0, task(rules, state, ALICE, data, "seq", 0, 1),
                "which tasks may move is read before anything is written, so the second step waits");

        fire(rules, state, ALICE, index, BELL, 1);
        assertEquals(1, task(rules, state, ALICE, data, "seq", 0, 1));
    }

    @Test
    void anUnregisteredEventStillAccumulatesAndCountsLive() {
        GuideData data = data("{\"orphan\": {\"stages\": [{\"tasks\": ["
                + eventTask("example:orphan", 2) + "]}]}}");
        GuideRules rules = new GuideRules(data, Set.of());
        GuideTaskIndex index = new GuideTaskIndex(data);
        GuideState state = new GuideState();

        assertNull(GuideApi.eventSpec(ORPHAN));
        fire(rules, state, ALICE, index, ORPHAN, 2);
        assertEquals(2, task(rules, state, ALICE, data, "orphan", 0, 0));
        assertEquals(2, ProgressAccess.eventTotal(state, ALICE, ORPHAN), 1e-9);
        assertEquals(2, ProgressAccess.eventTotal(state, BOB, ORPHAN), 1e-9,
                "the default counter is team-wide");
    }

    @Test
    void theCounterFollowsItsSpecOwnerScope() {
        GuideData data = data("{\"mine\": {\"stages\": [{\"tasks\": ["
                + eventTask("example:mine", 1) + "]}]}}");
        GuideRules rules = new GuideRules(data, Set.of());
        GuideTaskIndex index = new GuideTaskIndex(data);
        GuideState state = new GuideState();

        GuideApi.registerEvent(MINE, new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.PLAYER, false));
        try {
            fire(rules, state, ALICE, index, MINE, 1);
            assertEquals(1, task(rules, state, ALICE, data, "mine", 0, 0));
            assertEquals(1, ProgressAccess.eventTotal(state, ALICE, MINE), 1e-9);
            assertEquals(0, ProgressAccess.eventTotal(state, BOB, MINE), 1e-9,
                    "a player-owned counter does not leak to the team");
            assertEquals(1, ProgressAccess.value(rules, ProgressAccess.eventValueId(MINE), false, state, ALICE), 1e-9);
            assertEquals(0, ProgressAccess.value(rules, ProgressAccess.eventValueId(MINE), false, state, BOB), 1e-9);
        } finally {
            GuideApi.unregisterEvent("example:mine");
        }
    }

    @Test
    void theOwnerSurvivesUnregisterAndReregistration() {
        ResourceLocation own = ResourceLocation.fromNamespaceAndPath("example", "own");
        GuideData data = data("{\"own\": {\"stages\": [{\"tasks\": ["
                + eventTask("example:own", 1) + "]}]}}");
        GuideRules rules = new GuideRules(data, Set.of());
        GuideTaskIndex index = new GuideTaskIndex(data);
        GuideState state = new GuideState();
        try {
            GuideApi.registerEvent(own, new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.PLAYER, false));
            ProgressAccess.addEventValue(state, ALICE, own, 3);

            GuideApi.unregisterEvent("example:own");
            assertEquals(3, ProgressAccess.eventTotal(state, ALICE, own), 1e-9,
                    "after unregistering, the counter is still read where it was accumulated");
            assertEquals(0, ProgressAccess.eventTotal(state, BOB, own), 1e-9);
            ProgressAccess.addEventValue(state, ALICE, own, 1);
            assertEquals(4, ProgressAccess.eventTotal(state, ALICE, own), 1e-9,
                    "further firings still land in the first owner's bucket");
            assertEquals(0, ProgressAccess.eventTotal(state, BOB, own), 1e-9);

            GuideApi.registerEvent(own, new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));
            assertEquals(EventSpec.Owner.PLAYER, GuideApi.eventSpec(own).owner(),
                    "re-registering under another owner cannot move the bucket");
            fire(rules, state, ALICE, index, own, 1);
            assertEquals(5, ProgressAccess.eventTotal(state, ALICE, own), 1e-9);
            assertEquals(1, task(rules, state, ALICE, data, "own", 0, 0),
                    "the task still counts the firing in the remembered bucket");
        } finally {
            GuideApi.unregisterEvent("example:own");
        }
    }

    @Test
    void aNonPositiveAmountNeverMovesACounter() {
        GuideState state = new GuideState();
        ProgressAccess.addEventValue(state, ALICE, BELL, 4);
        assertEquals(4, ProgressAccess.addEventValue(state, ALICE, BELL, -1), 1e-9,
                "a negative amount is ignored, not subtracted");
        assertEquals(4, ProgressAccess.addEventValue(state, ALICE, BELL, 0), 1e-9, "zero is ignored");
        assertEquals(4, ProgressAccess.eventTotal(state, ALICE, BELL), 1e-9);
    }

    @Test
    void itemViewCoversTheSixStates() {
        GuideData data = data("""
                {"plain": {"stages": [{"tasks": [{"type": "checkmark"}, {"type": "checkmark"}]}]},
                 "gated": {"stages": [{"opens": {"type": "value", "value": "insight", "min": 5},
                                      "tasks": [{"type": "checkmark"}]}]},
                 "exa": {"exclusive_with": ["exb"], "stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "exb": {"exclusive_with": ["exa"], "stages": [{"tasks": [{"type": "checkmark"}]}]}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        assertEquals(new StageView(GuideApi.State.OPEN, 0, 0),
                ProgressAccess.itemView(rules, id("p1/plain"), state, ALICE, START));
        assertEquals(GuideApi.State.LOCKED,
                ProgressAccess.itemView(rules, id("p1/gated"), state, ALICE, START).state());

        ops.advanceTask(state, ALICE, key("plain"), 0, 0, 1);
        assertEquals(GuideApi.State.PROGRESS,
                ProgressAccess.itemView(rules, id("p1/plain"), state, ALICE, START).state());

        ops.advanceTask(state, ALICE, key("plain"), 0, 1, 1);
        assertEquals(GuideApi.State.CLAIM,
                ProgressAccess.itemView(rules, id("p1/plain"), state, ALICE, START).state());

        ops.completeStage(state, ALICE, START, key("plain"), LOW);
        assertEquals(new StageView(GuideApi.State.DONE, 0, 1),
                ProgressAccess.itemView(rules, id("p1/plain"), state, ALICE, START));

        ops.completeStage(state, ALICE, START, key("exa"), LOW);
        assertEquals(GuideApi.State.EXCLUDED,
                ProgressAccess.itemView(rules, id("p1/exb"), state, ALICE, START).state());

        assertEquals(new StageView(GuideApi.State.LOCKED, -1, 0),
                ProgressAccess.itemView(rules, id("p1/absent"), state, ALICE, START),
                "an id that names no item reads locked at stage -1");
    }

    @Test
    void valueReadsDeclaredScopesPointsAndEventCounters() {
        GuideData data = data("{\"plain\": {\"stages\": [{\"tasks\": [{\"type\": \"checkmark\"}]}]}}");
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        ops.addValue(state, ALICE, "insight", 7);
        assertEquals(7, ProgressAccess.value(rules, id("insight"), false, state, ALICE), 1e-9);
        assertEquals(7, ProgressAccess.value(rules, id("insight"), false, state, BOB), 1e-9,
                "a team value reads the same for the whole team");
        assertEquals(7, ProgressAccess.value(rules, id("insight"), true, state, ALICE), 1e-9,
                "raw is the same number for a plain value");

        ops.addValue(state, ALICE, "warp", 3);
        assertEquals(3, ProgressAccess.value(rules, id("warp"), false, state, ALICE), 1e-9);
        assertEquals(0, ProgressAccess.value(rules, id("warp"), false, state, BOB), 1e-9,
                "a player value stays with its player");

        state.setLevelAndExperience(ALICE, "test:skill", TEAM, 3, 0);
        state.addBonus(ALICE, "test:skill", TEAM, 1);
        state.addSpent(ALICE, "test:skill", TEAM, 2);
        assertEquals(4, ProgressAccess.value(rules, id("skill"), false, state, ALICE), 1e-9,
                "points read as the points that can be spent now: start 2 + level 3 + bonus 1 - spent 2");
        assertEquals(6, ProgressAccess.value(rules, id("skill"), true, state, ALICE), 1e-9,
                "rawValue reads the pool behind them, before what was spent");

        ProgressAccess.addEventValue(state, ALICE, ORPHAN, 4);
        assertEquals(4, ProgressAccess.value(rules, ProgressAccess.eventValueId(ORPHAN), false, state, BOB), 1e-9,
                "an event counter id reads the accumulated total in its spec's owner scope");

        assertTrue(Double.isNaN(ProgressAccess.value(rules, id("nope"), false, state, ALICE)),
                "an id that is neither a declared value nor an event counter reads NaN");
        assertTrue(Double.isNaN(ProgressAccess.value(rules, null, false, state, ALICE)));
    }
}
