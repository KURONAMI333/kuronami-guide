package com.kuronami.guide.state;

import com.google.gson.JsonParser;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.Item;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** §4 rules that can be judged without the game, moved from ProgressRules into the pure layer. */
class GuideRulesMigrationTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Time NOW = new GuideState.Time(0, 0);

    private static GuideData data(String book, String chapter) {
        return GuideDataReader.read("test", Map.of("books/main.json", book),
                Map.of("chapters/p1.json", chapter));
    }

    private static final String OPEN_BOOK = "{\"order\":\"sequential\"}";

    private static Item item(GuideData data, String id) {
        return data.item("test:p1/" + id);
    }

    /** FTB Quests' require_sequential_tasks (2026-10-20): a later task waits for the one written before it. */
    @Test
    void sequentialTasksWaitForTheOneBefore() {
        GuideData data = data(OPEN_BOOK, """
                {"book":"test:main","items":{"q":{"stages":[{"tasks":[
                  {"type":"checkmark"},{"type":"checkmark","count":2},{"type":"checkmark"}]}]}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        Item q = item(data, "q");
        assertTrue(rules.taskOpen(state, ALICE, q, 0, 0));
        assertFalse(rules.taskOpen(state, ALICE, q, 0, 1));
        assertFalse(rules.taskOpen(state, ALICE, q, 0, 2));
        state.setTask(ALICE, q.key(), GuideState.Scope.TEAM, 0, 0, 1);
        assertTrue(rules.taskOpen(state, ALICE, q, 0, 1));
        assertFalse(rules.taskOpen(state, ALICE, q, 0, 2), "the third still waits for the second");
        state.setTask(ALICE, q.key(), GuideState.Scope.TEAM, 0, 1, 2);
        assertTrue(rules.taskOpen(state, ALICE, q, 0, 2));
        assertFalse(rules.taskOpen(state, ALICE, q, 0, 3), "an index past the list never opens");
    }

    /** An event must read the set of open tasks before it bumps any (2026-10-20 review). */
    @Test
    void oneEventAdvancesOnlyTheTasksOpenWhenItStarted() {
        GuideData data = data(OPEN_BOOK, """
                {"book":"test:main","items":{"q":{"stages":[{"tasks":[
                  {"type":"checkmark"},{"type":"checkmark"}]}]}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        Item q = item(data, "q");
        List<Integer> open = new ArrayList<>();
        for (int i = 0; i < q.stages().get(0).tasks().size(); i++) {
            if (rules.taskOpen(state, ALICE, q, 0, i)) {
                open.add(i);
            }
        }
        assertEquals(List.of(0), open);
        for (int i : open) {
            state.advanceTask(ALICE, q.key(), GuideState.Scope.TEAM, 0, i, 1);
        }
        assertEquals(1, state.task(ALICE, q.key(), GuideState.Scope.TEAM, 0, 0));
        assertEquals(0, state.task(ALICE, q.key(), GuideState.Scope.TEAM, 0, 1));
        assertTrue(rules.taskOpen(state, ALICE, q, 0, 1), "only the next event may move it");
    }

    /** An explicit false wins over the book's sequential order, like v1's Tristate (2026-10-20). */
    @Test
    void itemFlagOverridesBookOrder() {
        GuideData data = data(OPEN_BOOK, """
                {"book":"test:main","items":{"q":{"sequential_tasks":false,"stages":[{"tasks":[
                  {"type":"checkmark"},{"type":"checkmark"}]}]}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        assertTrue(rules.taskOpen(new GuideState(), ALICE, item(data, "q"), 0, 1));
    }

    /** A skipped import type neither opens nor holds back the task after it (2026-11-01). */
    @Test
    void skippedTaskDoesNotBlockTheOneAfterIt() {
        GuideData data = data(OPEN_BOOK, """
                {"book":"test:main","items":{"q":{"stages":[{"tasks":[
                  {"type":"unmapped"},{"type":"checkmark"}]}]}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        Item q = item(data, "q");
        assertFalse(rules.taskOpen(state, ALICE, q, 0, 0, i -> i == 0));
        assertTrue(rules.taskOpen(state, ALICE, q, 0, 1, i -> i == 0));
    }

    /** Pufferfish's category lock: a team override wins over unlocked_by_default, and repeats do not fire again. */
    @Test
    void chapterLockAndCommandIdempotency() {
        GuideData data = data("{}", """
                {"book":"test:main","points":{"start":0,"per_level":1,"unlocked_by_default":false},"items":{}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        assertFalse(ops.chapterUnlocked(state, ALICE, "test:p1"));
        assertTrue(ops.setChapterOpen(state, ALICE, "test:p1", true));
        assertTrue(ops.chapterUnlocked(state, ALICE, "test:p1"));
        assertFalse(ops.setChapterOpen(state, ALICE, "test:p1", true), "the unlock command must not fire twice");
        assertTrue(ops.setChapterOpen(state, ALICE, "test:p1", false));
        assertFalse(ops.setChapterOpen(state, ALICE, "test:p1", false));
        assertTrue(rules.chapterStateChanges(state, ALICE,
                data.chapters().get("test:p1"), true));
    }

    /** FTB Quests' only_from_crafting (2026-10-22 release review) and repeatable hand-ins. */
    @Test
    void craftedOnlyAndConsumes() {
        assertTrue(GuideRules.craftedOnly(JsonParser.parseString("{\"only_from_crafting\":true}").getAsJsonObject()));
        assertFalse(GuideRules.craftedOnly(JsonParser.parseString("{\"type\":\"item\"}").getAsJsonObject()));
        GuideData data = data("{}", """
                {"book":"test:main","defaults":{"consume_items":true},"items":{
                  "plain":{"stages":[{"tasks":[{"type":"item"}]}]},
                  "repeat":{"stages":[{"lifetime":{"reset_after":10},"tasks":[{"type":"item"}]}]}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        assertTrue(rules.consumes(item(data, "plain"), item(data, "plain").stages().get(0),
                JsonParser.parseString("{\"type\":\"item\"}").getAsJsonObject()), "the chapter default is consume");
        assertTrue(rules.consumes(item(data, "repeat"), item(data, "repeat").stages().get(0),
                JsonParser.parseString("{\"type\":\"item\",\"consume\":false}").getAsJsonObject()));
        assertTrue(rules.consumes(item(data, "plain"), item(data, "plain").stages().get(0),
                JsonParser.parseString("{\"type\":\"xp\"}").getAsJsonObject()));
        assertFalse(rules.consumes(item(data, "plain"), item(data, "plain").stages().get(0),
                JsonParser.parseString("{\"type\":\"kill\"}").getAsJsonObject()));
    }

    /** Kill, checkmark, hand-in and xp tasks are work; position and advancement tasks are met again at once. */
    @Test
    void hasRepeatableWorkMatchesOnlyActionsAndHandIns() {
        com.kuronami.guide.data.Stage kill = data("{}", """
                {"book":"test:main","items":{"q":{"stages":[{"tasks":[{"type":"kill"}]}]}}}
                """).item("test:p1/q").stages().get(0);
        assertTrue(GuideRules.hasRepeatableWork(kill));
        com.kuronami.guide.data.Stage optional = data("{}", """
                {"book":"test:main","items":{"q":{"stages":[{"tasks":[{"type":"kill","optional":true}]}]}}}
                """).item("test:p1/q").stages().get(0);
        assertFalse(GuideRules.hasRepeatableWork(optional));
        com.kuronami.guide.data.Stage position = data("{}", """
                {"book":"test:main","items":{"q":{"stages":[{"tasks":[{"type":"position"}]}]}}}
                """).item("test:p1/q").stages().get(0);
        assertFalse(GuideRules.hasRepeatableWork(position));
    }

    /** A chapter with nothing left to take stops granting experience (players asked for this, REQUESTS.md). */
    @Test
    void nothingLeftStopsExperience() {
        GuideData data = data("{}", """
                {"book":"test:main","points":{"start":0,"per_level":1},"items":{
                  "q":{"stages":[{"tasks":[{"type":"checkmark"}]}]}}}
                """);
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        assertFalse(rules.nothingLeft(state, ALICE, "test:p1", NOW));
        assertEquals(1, ops.addExperience(state, ALICE, "p1", 1, NOW));
        ops.completeStage(state, ALICE, NOW, "test:p1/q", new Random());
        assertTrue(rules.nothingLeft(state, ALICE, "test:p1", NOW));
        assertEquals(0, ops.addExperience(state, ALICE, "p1", 1, NOW));
    }
}
