package com.kuronami.guide.state;

import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.Item;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v2's visibility gate and the two cases the login recheck must leave alone: a reading page, and an FTB Quests item
 * hidden until completion with no task to do.
 */
class GuideVisibilityTest {

    private static final String BOOK = """
            {"values": {"insight": {"owner": "team", "start": 0}}}
            """;
    private static final String READING_BOOK = """
            {"features": {"tasks": false, "rewards": false, "points": false, "auto_claim": false}}
            """;

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Time START = new GuideState.Time(0, 0);
    private static final Random LOW = new Random() {
        @Override
        public long nextLong(long bound) {
            return 0;
        }
    };

    private static GuideData data(String items) {
        return data(BOOK, items);
    }

    private static GuideData data(String book, String items) {
        return GuideDataReader.read("test", Map.of("books/main.json", book),
                Map.of("chapters/p1.json", "{\"book\":\"test:main\",\"items\":" + items + "}"));
    }

    private static GuideRules rules(GuideData data) {
        return new GuideRules(data, Set.of());
    }

    private static String key(String id) {
        return "test:p1/" + id;
    }

    @Test
    void hiddenUntilCompleteHidesUntilTheItemIsDone() {
        GuideData data = data("""
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}]}],
                       "visibility": {"hidden_until": "complete"}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();
        Item item = data.item(key("a"));

        assertFalse(rules.visible(state, ALICE, START, item));
        assertEquals("complete", rules.hiddenUntil(item));

        new GuideOps(data, rules).completeStage(state, ALICE, START, key("a"), LOW);
        assertTrue(rules.visible(state, ALICE, START, item));
        assertFalse(rules.blocksAutoComplete(item), "an item with a task is the recheck's normal case");
    }

    @Test
    void zeroTaskItemHiddenUntilCompleteIsNotCompletedOnItsOwn() {
        GuideData data = data("""
                {"a": {"stages": [{}], "visibility": {"hidden_until": "complete"}}}
                """);
        GuideRules rules = rules(data);
        Item item = data.item(key("a"));

        // the tile would otherwise read as collectable the moment the world loads
        assertEquals(GuideRules.State.CLAIM, rules.view(new GuideState(), ALICE, START, item).state());
        assertTrue(rules.blocksAutoComplete(item));
        assertFalse(rules.visible(new GuideState(), ALICE, START, item));
    }

    @Test
    void readingBookPageIsOpenAndNeverCompleted() {
        GuideData data = data(READING_BOOK, """
                {"welcome": {"stages": [{"page": "p1/welcome"}]}}
                """);
        GuideRules rules = rules(data);
        Item item = data.item(key("welcome"));

        assertEquals(GuideRules.State.OPEN, rules.view(new GuideState(), ALICE, START, item).state());
        assertTrue(rules.isReadingOnly(item));
        assertTrue(rules.blocksAutoComplete(item));
    }

    @Test
    void emptyPageWithAPageIsReadAsReadingEvenWithoutTheFeatureFlag() {
        GuideData data = data("""
                {"welcome": {"page": "p1/welcome", "stages": [{"page": "p1/welcome"}]}}
                """);
        GuideRules rules = rules(data);
        assertTrue(rules.isReadingOnly(data.item(key("welcome"))));
    }

    @Test
    void invisibleUntilTasksCountsOnlyTasksThatCanRun() {
        GuideData data = data("""
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}, {"type": "checkmark"}]}],
                       "visibility": {"invisible_until_tasks": 1}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();
        Item item = data.item(key("a"));

        assertFalse(rules.visible(state, ALICE, START, item));
        new GuideOps(data, rules).advanceTask(state, ALICE, key("a"), 0, 0, 1);
        assertTrue(rules.visible(state, ALICE, START, item));
    }

    @Test
    void depsCompleteOpensTheItemAfterItsGate() {
        GuideData data = data("""
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}]}]},
                 "b": {"stages": [{"tasks": [{"type": "checkmark"}]}],
                       "opens": {"type": "item_stage", "item": "test:p1/a", "min": 1},
                       "visibility": {"hidden_until": "deps_complete"}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();

        assertFalse(rules.visible(state, ALICE, START, data.item(key("b"))));
        new GuideOps(data, rules).completeStage(state, ALICE, START, key("a"), LOW);
        assertTrue(rules.visible(state, ALICE, START, data.item(key("b"))));
    }

    @Test
    void requirementLoopDoesNotRecurseForever() {
        GuideData data = data("""
                {"a": {"stages": [{"tasks": [{"type": "checkmark"}]}], "requires": {"nodes": ["b"]}},
                 "b": {"stages": [{"tasks": [{"type": "checkmark"}]}], "requires": {"nodes": ["a"]}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();

        // neither side can show while the other is hidden; the point is that the call returns
        assertFalse(rules.visible(state, ALICE, START, data.item(key("a"))));
        assertFalse(rules.visible(state, ALICE, START, data.item(key("b"))));
    }

    @Test
    void rootAndSkillChapterBreakTheRequirementChain() {
        GuideData data = data("""
                {"hidden": {"stages": [{"tasks": [{"type": "checkmark"}]}],
                            "visibility": {"hidden_until": "complete"}},
                 "root": {"root": true, "stages": [{"tasks": [{"type": "checkmark"}]}],
                          "requires": {"nodes": ["hidden"]}},
                 "leaf": {"stages": [{"tasks": [{"type": "checkmark"}]}],
                          "requires": {"nodes": ["hidden"]}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();

        assertTrue(rules.visible(state, ALICE, START, data.item(key("root"))));
        assertFalse(rules.visible(state, ALICE, START, data.item(key("leaf"))));
    }

    @Test
    void readingParentDoesNotLockChildReadingEntry() {
        GuideData data = data(READING_BOOK, """
                {"parent": {"stages": [{"page": "p1/parent"}]},
                 "child": {"requires": {"nodes": ["parent"]}, "stages": [{"page": "p1/child"}]}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();

        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, data.item(key("parent"))).state());
        assertEquals(GuideRules.State.OPEN, rules.view(state, ALICE, START, data.item(key("child"))).state(),
                "a Modonomicon parent->child reading arrow must not lock the child entry forever");
    }

    @Test
    void explicitHiddenUntilNoneStillHidesBehindInvisibleParent() {
        GuideData data = data("""
                {"secret": {"stages": [{"tasks": [{"type": "checkmark"}]}],
                            "visibility": {"hidden_until": "complete"}},
                 "child": {"stages": [{"tasks": [{"type": "checkmark"}]}],
                           "requires": {"nodes": ["secret"]},
                           "visibility": {"hidden_until": "none"}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();

        assertFalse(rules.visible(state, ALICE, START, data.item(key("child"))),
                "hidden_until=none overrides chapter defaults only; transitive hidden-parent rule still applies");
        new GuideOps(data, rules).completeStage(state, ALICE, START, key("secret"), LOW);
        assertTrue(rules.visible(state, ALICE, START, data.item(key("child"))));
    }

    @Test
    void v2SkillChapterWithBookPointsKeepsBidirectionalNodesVisible() {
        String skillBook = """
                {"values": {"test:p1": {"owner": "player", "level_limit": 10}}}
                """;
        GuideData data = data(skillBook, """
                {"a": {"stages": [{"cost": [{"value": "test:p1", "amount": 1}]}],
                       "requires": {"nodes": ["b"]}},
                 "b": {"stages": [{"cost": [{"value": "test:p1", "amount": 1}]}],
                       "requires": {"nodes": ["a"]}}}
                """);
        GuideRules rules = rules(data);
        GuideState state = new GuideState();

        assertTrue(rules.visible(state, ALICE, START, data.item(key("a"))),
                "v2 skill chapters declared via book values must be exempt from requirement-cycle hiding");
        assertTrue(rules.visible(state, ALICE, START, data.item(key("b"))));
    }
}
