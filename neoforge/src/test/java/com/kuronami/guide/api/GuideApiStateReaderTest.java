package com.kuronami.guide.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.server.ConditionGauge;
import com.kuronami.guide.server.ProgressNotifier;
import com.kuronami.guide.server.ProgressService;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STAGE4_API_DESIGN sections 0-2 and 5 (Java side): conditions and state readers share one registry under one
 * id (later registration wins, either kind unregisters only its own), bounds are compared in the one gauge on
 * both routes (the display/open port and the task/reward gate), a read is memoized per tick, and progress
 * moments are delivered once per firing.
 */
class GuideApiStateReaderTest {

    @BeforeAll
    static void gameVersion() {
        SharedConstants.tryDetectVersion();
    }

    @AfterEach
    void forget() {
        GuideApi.unregisterConditionType("kguide_test:level");
        GuideApi.unregisterStateReader("kguide_test:level");
        GuideApi.unregisterConditionType("kguide_test:memo");
        GuideApi.unregisterStateReader("kguide_test:memo");
        GuideApi.unregisterConditionType("kguide_test:broken");
        GuideApi.unregisterEvent("kguide_test:bell");
        GuideApi.unregisterEvent("kguide_test:plain");
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("kguide_test", path);
    }

    @Test
    void aReaderRegistersFindsAndUnregisters() {
        StateReader reader = context -> 42;
        GuideApi.registerStateReader(id("level"),
                ReaderSpec.of(GuideField.integer("min_level", "kguide_test.field.min_level")), reader);

        assertSame(reader, GuideApi.stateReader(id("level")));
        assertTrue(GuideApi.stateReaderRegistered("kguide_test:level"));
        assertEquals(1, GuideApi.stateReaderFields(id("level")).size());
        assertEquals("min_level", GuideApi.stateReaderFields(id("level")).get(0).path());
        assertNull(GuideApi.eventSpec(id("level")));

        assertTrue(GuideApi.unregisterStateReader("kguide_test:level"));
        assertNull(GuideApi.stateReader(id("level")));
        assertFalse(GuideApi.stateReaderRegistered("kguide_test:level"));
        assertFalse(GuideApi.unregisterStateReader("kguide_test:level"), "a second unregister finds nothing");
    }

    @Test
    void conditionAndReaderShareOneTableLaterRegistrationWins() {
        GuideConditionType condition = context -> true;
        StateReader reader = context -> 7;

        GuideApi.registerStateReader(id("level"), ReaderSpec.empty(), reader);
        assertNotNull(GuideApi.stateReader(id("level")));
        assertNull(GuideApi.conditionType("kguide_test:level"));

        GuideApi.registerConditionType(id("level"), condition);
        assertNull(GuideApi.stateReader(id("level")), "the later condition replaces the reader");
        assertSame(condition, GuideApi.conditionType("kguide_test:level"));
        assertFalse(GuideApi.stateReaderRegistered("kguide_test:level"));
        assertTrue(GuideApi.unregisterConditionType("kguide_test:level"));

        GuideApi.registerConditionType(id("level"), condition);
        GuideApi.registerStateReader(id("level"), ReaderSpec.empty(), reader);
        assertNull(GuideApi.conditionType("kguide_test:level"), "the later reader replaces the condition");
        assertSame(reader, GuideApi.stateReader(id("level")));
        assertFalse(GuideApi.unregisterConditionType("kguide_test:level"),
                "unregistering the other kind leaves the reader alone");
        assertTrue(GuideApi.unregisterStateReader("kguide_test:level"));
    }

    @Test
    void aScriptRegistrationNeverTakesOverEitherKind() {
        GuideApi.registerStateReader(id("level"), ReaderSpec.empty(), context -> 1);
        assertFalse(GuideApi.registerConditionTypeById("kguide_test:level", context -> true));
        assertFalse(GuideApi.registerStateReaderById("kguide_test:level", ReaderSpec.empty(), context -> 2));
        assertEquals(1, GuideApi.stateReader(id("level")).read(new StateContext(null, null, null, new JsonObject())));
    }

    @Test
    void readerBoundsAreComparedInTheOneGauge() {
        GuideApi.registerStateReader(id("level"), ReaderSpec.empty(), context -> 7);

        assertTrue(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"min\": 7}"), false, null, 1));
        assertTrue(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"min\": 1, \"max\": 7}"), false, null, 2));
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"min\": 8}"), false, null, 3));
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"max\": 6}"), false, null, 4));
        assertTrue(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\"}"), false, null, 5), "no bounds: a nonzero reading holds");
    }

    @Test
    void aBooleanConditionIsTheZeroOneShapeOfAReader() {
        GuideApi.registerConditionType(id("level"), context -> true);
        assertTrue(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"min\": 1}"), false, null, 1));
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"max\": 0}"), false, null, 2));

        GuideApi.registerConditionType(id("level"), context -> false);
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\"}"), false, null, 3));
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"min\": 1}"), false, null, 4));
    }

    @Test
    void anUnreadableReadingAndAnUnknownTypeFailClosed() {
        GuideApi.registerStateReader(id("level"), ReaderSpec.empty(), context -> Double.NaN);
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"min\": 0}"), false, null, 1));
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\"}"), false, null, 2));
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:absent\"}"), false, null, 3),
                "an unregistered type fails closed");
    }

    @Test
    void aBrokenBoundFailsClosedOnBothKinds() {
        GuideApi.registerStateReader(id("broken"), ReaderSpec.empty(), context -> 99);
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:broken\", \"min\": \"lots\"}"), false, null, 1),
                "a bound that cannot be read invalidates the condition instead of opening it");
        GuideApi.registerConditionType(id("level"), context -> true);
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:level\", \"max\": \"lots\"}"), false, null, 2));
    }

    @Test
    void theSameReadIsMemoizedPerTick() {
        AtomicInteger reads = new AtomicInteger();
        GuideApi.registerStateReader(id("memo"), ReaderSpec.of(GuideField.text("x", "kguide_test.field.x")),
                context -> {
                    reads.incrementAndGet();
                    return 3;
                });
        JsonObject plain = json("{\"type\": \"kguide_test:memo\"}");
        JsonObject withArgs = json("{\"type\": \"kguide_test:memo\", \"args\": {\"x\": \"a\"}}");

        assertTrue(ConditionGauge.met(null, null, -1, plain, false, null, 100));
        assertTrue(ConditionGauge.met(null, null, -1, plain, false, null, 100));
        assertEquals(1, reads.get(), "the second read in the same tick is served from the memo");
        assertTrue(ConditionGauge.met(null, null, -1, plain, false, null, 101));
        assertEquals(2, reads.get(), "the next tick reads again");
        assertTrue(ConditionGauge.met(null, null, -1, withArgs, false, null, 101));
        assertEquals(3, reads.get(), "different args are a different read");
        assertTrue(ConditionGauge.met(null, null, -1, withArgs, false, null, 101));
        assertEquals(3, reads.get());
    }

    @Test
    void theDisplayRouteAndTheTaskGateAskTheSameTable() {
        GuideApi.registerStateReader(id("level"), ReaderSpec.empty(), context -> 7);
        JsonObject inside = json("{\"type\": \"kguide_test:level\", \"min\": 5}");
        JsonObject outside = json("{\"type\": \"kguide_test:level\", \"min\": 10}");

        // the display/open route: GuideRules hands unknown leaves to the game port, which is gameCondition
        Condition display = Condition.of(inside);
        assertTrue(ProgressService.gameCondition(null, display.leaf().raw()), "display route, inside the bound");
        assertFalse(ProgressService.gameCondition(null, Condition.of(outside).leaf().raw()),
                "display route, outside the bound");

        // the task/reward route: ProgressService.conditionsMet with no node (a restriction)
        assertTrue(ProgressService.conditionsMet(null, new PlayerProgress(), null,
                json("{\"conditions\": [{\"type\": \"kguide_test:level\", \"min\": 5}]}"), false));
        assertFalse(ProgressService.conditionsMet(null, new PlayerProgress(), null,
                json("{\"conditions\": [{\"type\": \"kguide_test:level\", \"min\": 10}]}"), false));
    }

    @Test
    void eventSpecsRegisterReplaceAndUnregister() {
        assertNull(GuideApi.eventSpec(id("bell")));
        GuideApi.registerEvent(id("bell"),
                new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.PLAYER, false));
        EventSpec spec = GuideApi.eventSpec(id("bell"));
        assertEquals(EventSpec.Mode.TOTAL, spec.mode());
        assertEquals(EventSpec.Owner.PLAYER, spec.owner());

        assertFalse(GuideApi.registerEventById("kguide_test:bell", null),
                "a script registration does not replace an existing spec");
        GuideApi.registerEvent(id("bell"), null);
        EventSpec defaults = GuideApi.eventSpec(id("bell"));
        assertEquals(EventSpec.Mode.LIVE, defaults.mode(), "a null spec means the default mode");
        assertEquals(EventSpec.Owner.PLAYER, defaults.owner(),
                "the owner stays the first one registered this session, even under a null spec");

        assertTrue(GuideApi.unregisterEvent("kguide_test:bell"));
        assertNull(GuideApi.eventSpec(id("bell")));
        assertFalse(GuideApi.unregisterEvent("kguide_test:bell"));
    }

    @Test
    void theOwnerIsStickyWithinASession() {
        var own = id("own");
        assertEquals(EventSpec.Owner.TEAM, GuideApi.eventOwner(own), "never registered: team-owned");
        GuideApi.registerEvent(own, new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.PLAYER, false));
        assertEquals(EventSpec.Owner.PLAYER, GuideApi.eventOwner(own));

        GuideApi.registerEvent(own, new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, true));
        EventSpec spec = GuideApi.eventSpec(own);
        assertEquals(EventSpec.Owner.PLAYER, spec.owner(), "re-registering cannot move the counter's bucket");
        assertEquals(EventSpec.Mode.TOTAL, spec.mode(), "mode still follows the newest spec");
        assertTrue(spec.clientAllowed(), "clientAllowed still follows the newest spec");

        assertTrue(GuideApi.unregisterEvent("kguide_test:own"));
        assertNull(GuideApi.eventSpec(own));
        assertEquals(EventSpec.Owner.PLAYER, GuideApi.eventOwner(own),
                "unregistering forgets the spec, not the owner");

        assertTrue(GuideApi.registerEventById("kguide_test:own", null),
                "a script may register again after an unregister");
        assertEquals(EventSpec.Owner.PLAYER, GuideApi.eventSpec(own).owner(),
                "the remembered owner still applies");
        GuideApi.unregisterEvent("kguide_test:own");
    }

    @Test
    void aBooleanConditionIsKeyedByItsWholeLeafNotJustArgs() {
        AtomicInteger calls = new AtomicInteger();
        GuideApi.registerConditionType(id("memo"), context -> {
            calls.incrementAndGet();
            JsonObject leaf = context.condition();
            return leaf.has("item") && "a".equals(leaf.get("item").getAsString());
        });
        JsonObject a = json("{\"type\": \"kguide_test:memo\", \"item\": \"a\"}");
        JsonObject b = json("{\"type\": \"kguide_test:memo\", \"item\": \"b\"}");
        JsonObject aReordered = json("{\"item\": \"a\", \"type\": \"kguide_test:memo\"}");

        assertTrue(ConditionGauge.met(null, null, -1, a, false, null, 200));
        assertFalse(ConditionGauge.met(null, null, -1, b, false, null, 200),
                "a member outside args changes the answer, so the memo must not share the first read");
        assertEquals(2, calls.get());
        assertTrue(ConditionGauge.met(null, null, -1, a, false, null, 200));
        assertEquals(2, calls.get(), "the identical leaf in the same tick is still memoized");
        assertTrue(ConditionGauge.met(null, null, -1, aReordered, false, null, 200));
        assertEquals(2, calls.get(), "member order alone does not make a new read");
    }

    @Test
    void aReaderOrConditionThrowingLinkageErrorFailsTheCheckNotTheServer() {
        GuideApi.registerStateReader(id("broken"), ReaderSpec.empty(), context -> {
            throw new NoClassDefFoundError("a class the addon needed is absent");
        });
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:broken\"}"), false, null, 1),
                "a reader whose linkage fails reads as unreadable, not as a crash");

        GuideApi.registerConditionType(id("broken"), context -> {
            throw new UnsatisfiedLinkError("no native lib");
        });
        assertFalse(ConditionGauge.met(null, null, -1,
                json("{\"type\": \"kguide_test:broken\"}"), false, null, 2));
    }

    @Test
    void aListenerThrowingLinkageErrorIsSkippedAndOthersStillRun() throws Exception {
        List<ProgressEvent> seen = new ArrayList<>();
        AutoCloseable bad = GuideApi.onProgress(event -> {
            throw new NoClassDefFoundError("missing");
        });
        AutoCloseable good = GuideApi.onProgress(seen::add);
        try {
            ProgressNotifier.fireProgress(new ProgressEvent(ProgressEvent.Kind.CLAIMED, null, id("p1/q"), null, 0));
            assertEquals(1, seen.size(), "a listener whose linkage fails is skipped, the next still runs");
        } finally {
            bad.close();
            good.close();
        }
    }

    @Test
    void aProgressMomentIsDeliveredOncePerFiring() throws Exception {
        List<ProgressEvent> seen = new ArrayList<>();
        AutoCloseable handle = GuideApi.onProgress(seen::add);
        try {
            ProgressNotifier.fireProgress(new ProgressEvent(ProgressEvent.Kind.STAGE_ADVANCED, null,
                    id("p1/q"), null, 1));
            assertEquals(1, seen.size(), "one firing reaches the listener once");
            assertEquals(ProgressEvent.Kind.STAGE_ADVANCED, seen.get(0).kind());
            assertEquals(1, seen.get(0).stage());
        } finally {
            handle.close();
        }
        ProgressNotifier.fireProgress(new ProgressEvent(ProgressEvent.Kind.STAGE_ADVANCED, null,
                id("p1/q"), null, 1));
        assertEquals(1, seen.size(), "a closed handle stops delivery");

        List<ProgressEvent> again = new ArrayList<>();
        Consumer<ProgressEvent> listener = again::add;
        GuideApi.onProgress(listener);
        assertTrue(GuideApi.removeProgressListener(listener));
        ProgressNotifier.fireProgress(new ProgressEvent(ProgressEvent.Kind.CLAIMED, null, id("p1/q"), null, 0));
        assertTrue(again.isEmpty());
    }
}
