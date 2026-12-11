package com.kuronami.guide.progress;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.importer.FtbQuestsImporter;
import com.kuronami.guide.importer.ImportOutput;
import com.kuronami.guide.importer.PuffishImporter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rules checked on the imported fixtures (the same data the in-game check uses). */
class ProgressRulesTest {

    private static ProgressModel model;

    @BeforeAll
    static void load() throws Exception {
        ImportOutput out = new ImportOutput("t");
        FtbQuestsImporter.convert(Path.of(ProgressRulesTest.class.getResource("/fixtures/ftbquests/quests").toURI()), out);
        Map<String, JsonElement> files = new LinkedHashMap<>();
        try (Stream<Path> s = Files.list(Path.of(ProgressRulesTest.class.getResource("/fixtures/puffish/mining").toURI()))) {
            for (Path f : s.toList()) {
                files.put(f.getFileName().toString(), JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)));
            }
        }
        PuffishImporter.convert("ftb/mining", files, out);
        JsonObject bundle = new JsonObject();
        JsonObject chapters = new JsonObject();
        out.chapters.forEach((k, v) -> chapters.add("t:" + k, v));
        bundle.add("chapters", chapters);
        model = ProgressModel.of(bundle);
    }

    private static ProgressModel.Node basics(int i) {
        return model.chapters.get("t:basics").nodes.values().stream().skip(i).findFirst().orElseThrow();
    }

    @Test
    void poolSharesExperienceAndSpentPoints() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {
                  "t:a": {"points": {"per_level": 1, "start": 1, "pool": "shared"},
                           "nodes": {"n": {"cost": 1}}},
                  "t:b": {"points": {"per_level": 1, "start": 1, "pool": "shared"},
                           "nodes": {"m": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel pooled = ProgressModel.of(bundle);
        ProgressRules rules = new ProgressRules(pooled);
        PlayerProgress p = new PlayerProgress();
        ProgressModel.Chapter a = pooled.chapters.get("t:a");
        ProgressModel.Chapter b = pooled.chapters.get("t:b");
        rules.addExperience(p, a, 1);
        assertEquals(1, p.level.get(ProgressRules.key(a)));
        assertEquals(1, p.level.get(ProgressRules.key(b)));
        assertEquals(2, rules.availablePoints(p, a));
        assertEquals(2, rules.availablePoints(p, b));
        assertTrue(rules.take(p, a.nodes.get("n")));
        assertEquals(1, rules.availablePoints(p, a));
        assertEquals(1, rules.availablePoints(p, b));
    }

    @Test
    void spentLimitCapsThePointsEverAvailable() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"t:a": {"points": {"per_level": 1, "spent_limit": 2},
                                      "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel capped = ProgressModel.of(bundle);
        ProgressModel.Chapter a = capped.chapters.get("t:a");
        ProgressRules rules = new ProgressRules(capped);
        PlayerProgress p = new PlayerProgress();
        rules.addExperience(p, a, 5);
        assertEquals(2, rules.availablePoints(p, a));
    }

    @Test
    void brokenPointFieldsAreIgnoredInsteadOfThrowing() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"t:a": {"points": {"per_level": 100, "start": null, "spent_limit": "abc"},
                                      "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel m = ProgressModel.of(bundle);
        ProgressModel.Chapter a = m.chapters.get("t:a");
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        assertEquals(0, rules.availablePoints(p, a), "a start that is not a number counts as 0");
        assertEquals(1, rules.addExperience(p, a, 100));
        assertEquals(1, rules.availablePoints(p, a), "a spent_limit that is not a number is not applied");
    }

    @Test
    void nonNumericExperienceValuesUseTheLastGoodOne() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"t:a": {"points": {"per_level": {"data": {"values": [100, null, "abc", 200, {}]}}},
                                      "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel m = ProgressModel.of(bundle);
        ProgressModel.Chapter a = m.chapters.get("t:a");
        ProgressRules rules = new ProgressRules(m);
        assertEquals(100.0, rules.experienceForLevel(a, 0), 1e-9);
        assertEquals(100.0, rules.experienceForLevel(a, 1), 1e-9, "null falls back to the previous value");
        assertEquals(100.0, rules.experienceForLevel(a, 2), 1e-9, "a non-number string falls back too");
        assertEquals(200.0, rules.experienceForLevel(a, 3), 1e-9);
        assertEquals(200.0, rules.experienceForLevel(a, 4), 1e-9, "an object falls back to the previous value");
    }

    @Test
    void chapterLockHidesAndHoldsItsNodes() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"t:a": {"points": {"per_level": 1, "start": 1, "unlocked_by_default": false},
                                      "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel locked = ProgressModel.of(bundle);
        ProgressModel.Chapter a = locked.chapters.get("t:a");
        ProgressRules rules = new ProgressRules(locked);
        PlayerProgress p = new PlayerProgress();
        assertEquals(ProgressRules.State.LOCKED, rules.state(p, a.nodes.get("n")));
        p.chapterOpen.put(a.id, true);
        assertEquals(ProgressRules.State.CLAIM, rules.state(p, a.nodes.get("n")));
        p.chapterOpen.put(a.id, false);
        assertEquals(ProgressRules.State.LOCKED, rules.state(p, a.nodes.get("n")));
    }

    @Test
    void pooledExperienceSurvivesSaveAndLoad() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"t:a": {"points": {"per_level": 1, "start": 1, "pool": "shared"}, "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel pooled = ProgressModel.of(bundle);
        ProgressModel.Chapter a = pooled.chapters.get("t:a");
        ProgressRules rules = new ProgressRules(pooled);
        PlayerProgress p = new PlayerProgress();
        rules.addExperience(p, a, 3);
        JsonObject saved = ProgressJson.write(p);
        PlayerProgress back = ProgressJson.read(saved);
        assertEquals(p.level.get(ProgressRules.key(a)), back.level.get(ProgressRules.key(a)));
        assertEquals(p.xp.get(ProgressRules.key(a)), back.xp.get(ProgressRules.key(a)), 1e-9);
    }

    @Test
    void questsOpenInOrder() {
        ProgressRules rules = new ProgressRules(model);
        PlayerProgress p = new PlayerProgress();
        assertEquals(ProgressRules.State.OPEN, rules.state(p, basics(0)));
        assertEquals(ProgressRules.State.LOCKED, rules.state(p, basics(1)));
        // first task of the first quest needs 1 item: done -> completed -> rewards to claim
        p.setTask(basics(0).key, 0, 1);
        assertTrue(rules.tasksDone(p, basics(0)));
        p.completed.add(basics(0).key);
        assertEquals(ProgressRules.State.CLAIM, rules.state(p, basics(0)));
        assertEquals(ProgressRules.State.OPEN, rules.state(p, basics(1)));
        p.claimed.add(basics(0).key);
        assertEquals(ProgressRules.State.DONE, rules.state(p, basics(0)));
        // second quest needs 2: half way is PROGRESS
        p.setTask(basics(1).key, 0, 1);
        assertEquals(ProgressRules.State.PROGRESS, rules.state(p, basics(1)));
        assertEquals(0.5, rules.fraction(p, basics(1)), 1e-9);
    }

    @Test
    void crossChapterRequirementResolves() {
        ProgressModel.Chapter api = model.chapters.get("t:apiculture");
        ProgressModel.Node first = api.nodes.values().iterator().next();
        assertEquals(1, first.requires.size());
        assertTrue(first.requires.get(0).startsWith("t:basics/"));
    }

    @Test
    void skillPointsAndExclusives() {
        ProgressRules rules = new ProgressRules(model);
        ProgressModel.Chapter mining = model.chapters.get("t:skill_ftb_mining");
        PlayerProgress p = new PlayerProgress();
        ProgressModel.Node root = mining.nodes.get("root");
        ProgressModel.Node s0 = mining.nodes.get("s0");
        ProgressModel.Node s1 = mining.nodes.get("s1");
        assertEquals(0, rules.availablePoints(p, mining));
        assertEquals(ProgressRules.State.OPEN, rules.state(p, root));
        // curve level^1.5 * 100: level 0 -> 1 costs max(1, 0) = 1, level 1 -> 2 costs 100
        assertEquals(1, rules.addExperience(p, mining, 1));
        assertEquals(1, rules.availablePoints(p, mining));
        assertTrue(rules.take(p, root));
        assertEquals(ProgressRules.State.DONE, rules.state(p, root));
        assertEquals(ProgressRules.State.OPEN, rules.state(p, s0));
        rules.addExperience(p, mining, 100);
        assertEquals(ProgressRules.State.CLAIM, rules.state(p, s0));
        assertTrue(rules.take(p, s0));
        assertEquals(ProgressRules.State.EXCLUDED, rules.state(p, s1));
        assertFalse(rules.take(p, s1));
    }

    /**
     * Sequential tasks (2026-10-20): with require_sequential_tasks the second task waits until the first reaches its
     * target, so a later step can neither be counted nor submitted early.
     */
    @Test
    void respecIsRefusedWhileTheChapterIsLocked() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {
                  "t:hidden": {"points": {"per_level": 1, "unlocked_by_default": false},
                               "nodes": {"n": {"cost": 1}}},
                  "t:open": {"points": {"per_level": 1, "unlocked_by_default": true},
                             "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel m = ProgressModel.of(bundle);
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        assertFalse(rules.respecAllowed(p, m.chapters.get("t:hidden")));
        assertTrue(rules.respecAllowed(p, m.chapters.get("t:open")));
    }

    @Test
    void stopWhenMaxedRefusesExperienceAtTheCap() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {
                  "t:maxed": {"points": {"per_level": 100, "level_limit": 1, "stop_when_maxed": true},
                              "nodes": {"n": {"cost": 1}}},
                  "t:open": {"points": {"per_level": 100, "level_limit": 1},
                             "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel m = ProgressModel.of(bundle);
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        ProgressModel.Chapter maxed = m.chapters.get("t:maxed");
        assertEquals(1, rules.addExperience(p, maxed, 100));
        assertEquals(0, rules.addExperience(p, maxed, 50));
        assertEquals(0.0, p.xp.get(ProgressRules.key(maxed)));

        ProgressModel.Chapter open = m.chapters.get("t:open");
        assertEquals(1, rules.addExperience(p, open, 100));
        assertEquals(0, rules.addExperience(p, open, 50));
        assertEquals(50.0, p.xp.get(ProgressRules.key(open)));
    }

    /** A huge grant is spent by bulk division over the constant run, landing where the sequential walk would. */
    @Test
    void hugeExperienceGrantLevelsInBulk() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {
                  "t:flat": {"points": {"per_level": 100}, "nodes": {"n": {"cost": 1}}},
                  "t:list": {"points": {"per_level": {"data": {"values": [100, 100, 50]}}},
                             "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        ProgressModel m = ProgressModel.of(bundle);
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();

        ProgressModel.Chapter flat = m.chapters.get("t:flat");
        int gained = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10),
                () -> rules.addExperience(p, flat, 1_000_000_000.0));
        assertEquals(10_000_000, gained);
        assertEquals(10_000_000, (int) p.level.get(ProgressRules.key(flat)));
        assertEquals(0.0, p.xp.get(ProgressRules.key(flat)));

        // values list: 100, 100, then the tail clamps to 50
        ProgressModel.Chapter list = m.chapters.get("t:list");
        assertEquals(3, rules.addExperience(p, list, 250));
        assertEquals(3, (int) p.level.get(ProgressRules.key(list)));
        assertEquals(0.0, p.xp.get(ProgressRules.key(list)));
    }

    @Test
    void sequentialTasksWaitForTheOneBefore() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"s:c": {"nodes": {
                  "q": {"sequential_tasks": true, "tasks": [
                    {"type": "checkmark"}, {"type": "checkmark", "count": 2}, {"type": "checkmark"}]}
                }}}}""").getAsJsonObject();
        ProgressRules r = new ProgressRules(ProgressModel.of(bundle));
        ProgressModel.Node q = r.model().nodes.get("s:c/q");
        PlayerProgress p = new PlayerProgress();
        assertTrue(r.taskOpen(p, q, 0));
        assertFalse(r.taskOpen(p, q, 1), "the second task waits while the first is incomplete");
        assertFalse(r.taskOpen(p, q, 2));
        p.setTask(q.key, 0, 1);
        assertTrue(r.taskOpen(p, q, 1), "the first task done opens the second");
        assertFalse(r.taskOpen(p, q, 2), "the third still waits for the second");
        p.setTask(q.key, 1, 2);
        assertTrue(r.taskOpen(p, q, 2));
    }

    /**
     * A chapter's {@code require_sequential_tasks} applies to its quests, and a quest's own false wins over it
     * (FTB Quests' Tristate, 2026-10-20).
     */
    @Test
    void chapterSequentialDefaultIsInherited() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"s:c": {"defaults": {"sequential_tasks": true}, "nodes": {
                  "inherit": {"tasks": [{"type": "checkmark"}, {"type": "checkmark"}]},
                  "off": {"sequential_tasks": false, "tasks": [{"type": "checkmark"}, {"type": "checkmark"}]}
                }}}}""").getAsJsonObject();
        ProgressRules r = new ProgressRules(ProgressModel.of(bundle));
        ProgressModel.Node inherit = r.model().nodes.get("s:c/inherit");
        ProgressModel.Node off = r.model().nodes.get("s:c/off");
        PlayerProgress p = new PlayerProgress();
        assertTrue(inherit.sequentialTasks);
        assertFalse(r.taskOpen(p, inherit, 1), "the chapter's rule reaches a quest without its own value");
        assertFalse(off.sequentialTasks);
        assertTrue(r.taskOpen(p, off, 1), "an explicit false overrides the chapter");
    }

    /**
     * One event (a kill or a broken block) reads the open tasks once, before bumping any: finishing the first step
     * must not also finish the second step in the same event (2026-10-20 review). The server applies increments in a
     * second pass for the same reason.
     */
    @Test
    void oneEventAdvancesOnlyTasksOpenWhenItStarted() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"s:c": {"defaults": {"sequential_tasks": true}, "nodes": {
                  "q": {"tasks": [{"type": "checkmark"}, {"type": "checkmark"}]}
                }}}}""").getAsJsonObject();
        ProgressRules r = new ProgressRules(ProgressModel.of(bundle));
        ProgressModel.Node q = r.model().nodes.get("s:c/q");
        PlayerProgress p = new PlayerProgress();
        List<Integer> open = new ArrayList<>();
        for (int i = 0; i < q.tasks.size(); i++) {
            if (r.taskOpen(p, q, i)) {
                open.add(i);
            }
        }
        // the event matches every checkmark task, so only the ones open at its start move
        for (int i : open) {
            p.setTask(q.key, i, p.task(q.key, i) + 1);
        }
        assertEquals(1, p.task(q.key, 0));
        assertEquals(0, p.task(q.key, 1), "the second step was not open when the event started");
        assertTrue(r.taskOpen(p, q, 1), "only the next event may move it");
    }

    /**
     * A repeatable quest with no rewards has no claim click: completing it starts it over (2026-10-20). A cooldown is
     * kept, and a quest with rewards still waits for its claim.
     */
    @Test
    void repeatableWithoutRewardsStartsOverAtCompletion() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"s:c": {"nodes": {
                  "free": {"repeat": true, "tasks": [{"type": "kill", "entity": "minecraft:zombie"}]},
                  "cool": {"repeat": {"cooldown": 30}, "tasks": [{"type": "kill", "entity": "minecraft:zombie"}]},
                  "paid": {"repeat": true, "rewards": [{"type": "item", "item": "minecraft:stone"}],
                           "tasks": [{"type": "kill", "entity": "minecraft:zombie"}]}
                }}}}""").getAsJsonObject();
        ProgressRules r = new ProgressRules(ProgressModel.of(bundle));
        PlayerProgress p = new PlayerProgress();
        ProgressModel.Node free = r.model().nodes.get("s:c/free");
        p.completed.add(free.key);
        p.setTask(free.key, 0, 1);
        assertTrue(r.repeatAfterCompletion(p, free, 1000L, 0L));
        assertFalse(p.completed.contains(free.key), "the finished run is cleared so the quest can be done again");
        assertEquals(1, p.repeats.get(free.key).intValue());
        assertEquals(0, p.task(free.key, 0));
        ProgressModel.Node cool = r.model().nodes.get("s:c/cool");
        p.completed.add(cool.key);
        assertTrue(r.repeatAfterCompletion(p, cool, 1000L, 0L));
        assertEquals(31_000L, p.cooldown.get(cool.key).longValue(), "a repeat cooldown still applies");
        ProgressModel.Node paid = r.model().nodes.get("s:c/paid");
        p.completed.add(paid.key);
        assertFalse(r.repeatAfterCompletion(p, paid, 1000L, 0L), "a reward waits for the claim, which resets the quest");
        assertTrue(p.completed.contains(paid.key));
    }

    /** Hidden quests: secret until done, until requirements are done, or until requirements are visible (recursively). */
    @Test
    void visibility() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"v:c": {"defaults": {"hidden_until": "deps_visible"}, "nodes": {
                  "a": {"visibility": {"hidden_until": "deps_complete"}, "requires": {"nodes": ["root"]}},
                  "root": {"visibility": {"hidden_until": "none"}},
                  "b": {"requires": {"nodes": ["a"]}},
                  "secret": {"visibility": {"hidden_until": "complete"}},
                  "after3": {"visibility": {"invisible_until_tasks": 1}, "tasks": [{"type": "checkmark"}]}
                }}}}""").getAsJsonObject();
        ProgressModel m = ProgressModel.of(bundle);
        ProgressRules r = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        assertTrue(r.visible(p, m.nodes.get("v:c/root")));
        assertFalse(r.visible(p, m.nodes.get("v:c/a")), "a waits for root to be done");
        assertFalse(r.visible(p, m.nodes.get("v:c/b")), "b (chapter default deps_visible) waits for a to be visible");
        assertFalse(r.visible(p, m.nodes.get("v:c/secret")));
        assertFalse(r.visible(p, m.nodes.get("v:c/after3")));
        p.completed.add("v:c/root");
        assertTrue(r.visible(p, m.nodes.get("v:c/a")));
        assertTrue(r.visible(p, m.nodes.get("v:c/b")));
        p.setTask("v:c/after3", 0, 1);
        assertTrue(r.visible(p, m.nodes.get("v:c/after3")));
        p.completed.add("v:c/secret");
        assertTrue(r.visible(p, m.nodes.get("v:c/secret")), "done nodes are always visible");
    }

    /**
     * Per-reward claims (2026-10-20): a completed quest stays claimable until the last reward is taken, and a repeat
     * clears the per-reward marks with the rest of the node.
     */
    @Test
    void completedQuestWaitsForEveryReward() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"s:c": {"nodes": {
                  "q": {"rewards": [{"type": "item", "item": "minecraft:stone"},
                                    {"type": "item", "item": "minecraft:dirt"}]}
                }}}}""").getAsJsonObject();
        ProgressRules r = new ProgressRules(ProgressModel.of(bundle));
        ProgressModel.Node q = r.model().nodes.get("s:c/q");
        PlayerProgress p = new PlayerProgress();
        p.completed.add(q.key);
        assertEquals(ProgressRules.State.CLAIM, r.state(p, q));
        assertFalse(ProgressRules.allRewardsClaimed(p, q));
        p.claimedRewards.add(q.key + "#0");
        assertFalse(ProgressRules.allRewardsClaimed(p, q));
        assertEquals(ProgressRules.State.CLAIM, r.state(p, q), "one reward left still needs a claim");
        p.claimedRewards.add(q.key + "#1");
        assertTrue(ProgressRules.allRewardsClaimed(p, q));
        assertEquals(ProgressRules.State.DONE, r.state(p, q));
        p.clearNode(q.key);
        assertTrue(p.claimedRewards.isEmpty(), "a repeat forgets which rewards were taken");
        assertFalse(ProgressRules.allRewardsClaimed(p, q));
    }

    /**
     * A broken exchange curve is pack data, not code: a missing "data" block, a formula longer than the limit or one
     * nested too deeply falls back to the fixed xp_levels cost instead of throwing (2026-10-22 review).
     */
    @Test
    void brokenExchangeCurvesFallBackToTheFixedCost() {
        String longFormula = "1+" .repeat(200) + "1";
        String deepFormula = "(".repeat(40) + "1" + ")".repeat(40);
        String json = """
                {"chapters": {"t:a": {"points": {"exchange": {
                  "xp_levels": 5,
                  "cost_per_level": {"type": "expression"}}}}}}
                """;
        ProgressRules.Exchange missingData = ProgressRules.exchangeOf(
                ProgressModel.of(JsonParser.parseString(json).getAsJsonObject()).chapters.get("t:a"));
        assertEquals(5, missingData.costAt(3));

        JsonObject bundle = JsonParser.parseString(json).getAsJsonObject();
        JsonObject curve = bundle.getAsJsonObject("chapters").getAsJsonObject("t:a")
                .getAsJsonObject("points").getAsJsonObject("exchange").getAsJsonObject("cost_per_level");
        curve.addProperty("type", "expression");
        JsonObject data = new JsonObject();
        curve.add("data", data);
        data.addProperty("expression", longFormula);
        assertEquals(5, ProgressRules.exchangeOf(
                ProgressModel.of(bundle).chapters.get("t:a")).costAt(3));
        data.addProperty("expression", deepFormula);
        assertEquals(5, ProgressRules.exchangeOf(
                ProgressModel.of(bundle).chapters.get("t:a")).costAt(3));
    }

    /**
     * A points reward paid to another chapter is taken out of that pool on respec, so the refusal has to check that
     * pool too; else its points could be spent first and the respec would leave it overdrawn (2026-10-22 review).
     */
    @Test
    void respecChecksEveryPoolThatReceivedTheSkillsPoints() {
        ProgressModel m = ProgressModel.of(JsonParser.parseString("""
                {"chapters": {
                  "s:a": {"points": {"start": 5},
                          "nodes": {"n": {"cost": 1, "rewards": [
                            {"type": "points", "amount": 2, "chapter": "s:b"}]}}},
                  "s:b": {"points": {"start": 2}, "nodes": {"m": {"cost": 2}}}}}
                """).getAsJsonObject());
        ProgressModel.Chapter a = m.chapters.get("s:a");
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        p.taken.put(a.nodes.get("n").key, 1);
        p.spent.put(ProgressRules.key(a), 1);
        p.bonus.put(ProgressRules.key(m.chapters.get("s:b")), 2);
        p.spent.put(ProgressRules.key(m.chapters.get("s:b")), 4);
        p.paidSkillRewards.add(SkillRewardPolicy.paidKey(a.nodes.get("n"), 0, 0));
        ProgressRules.RespecPlan refused = rules.respecPlan(p, a);
        assertFalse(refused.allowed(), "the target pool cannot give the paid points back");
        assertEquals(ProgressRules.RespecRefusal.NOT_ENOUGH_POINTS, refused.refusal());
        assertEquals(ProgressRules.key(m.chapters.get("s:b")), refused.pool());
        p.spent.put(ProgressRules.key(m.chapters.get("s:b")), 2);
        assertTrue(rules.respecPlan(p, a).allowed());
    }

    /**
     * A ranked node that already has a rank does not lock itself with {@code requires.points}: Pufferfish's Skills
     * checks UNLOCKED before the point gates, and its own cost must not block the next rank (2026-10-22 review).
     */
    @Test
    void aTakenRankDoesNotLockTheNextRankWithRequiredPoints() {
        ProgressModel m = ProgressModel.of(JsonParser.parseString("""
                {"chapters": {"s:a": {"points": {}, "nodes": {
                  "n": {"cost": 1, "ranks": 2, "requires": {"points": 1}}}}}}
                """).getAsJsonObject());
        ProgressModel.Node n = m.chapters.get("s:a").nodes.get("n");
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        assertFalse(rules.unlocked(p, n), "before the first rank the point gate still applies");
        p.taken.put(n.key, 1);
        p.spent.put(ProgressRules.key(n.chapter), 1);
        assertTrue(rules.unlocked(p, n), "the spent point must not lock the second rank");
    }

    /** Paying and revoking read a points amount the same way: missing is 1, and a non-number or non-positive is 0. */
    @Test
    void pointsAmountIsSharedByGrantAndRevoke() {
        assertEquals(1, ProgressRules.pointsAmount(JsonParser.parseString("{}").getAsJsonObject()));
        assertEquals(3, ProgressRules.pointsAmount(JsonParser.parseString("""
                {"amount": 3}
                """).getAsJsonObject()));
        assertEquals(0, ProgressRules.pointsAmount(JsonParser.parseString("""
                {"amount": "3"}
                """).getAsJsonObject()));
        assertEquals(0, ProgressRules.pointsAmount(JsonParser.parseString("""
                {"amount": -2}
                """).getAsJsonObject()));
        assertEquals(0, ProgressRules.pointsAmount(JsonParser.parseString("""
                {"amount": 0}
                """).getAsJsonObject()));
    }

    /** The new per-reward marks and the first-join flag survive the save file (2026-10-20). */
    @Test
    void perRewardClaimsAndBookFlagRoundTrip() {
        PlayerProgress p = new PlayerProgress();
        p.completed.add("s:c/q");
        p.claimedRewards.add("s:c/q#0");
        p.claimedRewards.add("s:c/q#2");
        p.setBookGiven(true);
        PlayerProgress back = ProgressJson.read(ProgressJson.write(p));
        assertEquals(p.claimedRewards, back.claimedRewards);
        assertTrue(back.bookGiven());
        assertFalse(ProgressJson.read(new JsonObject()).bookGiven(), "older saves start without the gift");
    }

    /**
     * A skill that is reachable but short of required points is drawn as available rather than locked, because it is
     * only waiting for points to be earned; taking it is still refused (2026-10-22 review).
     */
    @Test
    void aSkillShortOfRequiredPointsIsOpenButCannotBeTaken() {
        ProgressModel m = ProgressModel.of(JsonParser.parseString("""
                {"chapters": {"s:a": {"points": {"start": 0}, "nodes": {
                  "n": {"cost": 1, "requires": {"points": 3}}}}}}
                """).getAsJsonObject());
        ProgressModel.Node n = m.chapters.get("s:a").nodes.get("n");
        ProgressRules rules = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        assertEquals(ProgressRules.State.OPEN, rules.state(p, n));
        assertFalse(rules.take(p, n), "the point gate still refuses the take");
        p.bonus.put(ProgressRules.key(n.chapter), 3);
        assertEquals(ProgressRules.State.CLAIM, rules.state(p, n));
        assertTrue(rules.take(p, n));
    }

    /** A malformed or non-finite experience formula falls back to the default instead of throwing or stalling (B6). */
    @Test
    void aBrokenExperienceCurveFallsBackToTheDefault() {
        ProgressModel m = ProgressModel.of(JsonParser.parseString("""
                {"chapters": {
                  "s:a": {"points": {"per_level": {"type": "expression", "data": {"expression": "level +"}}}},
                  "s:b": {"points": {"per_level": {"type": "expression", "data": {"expression": "1/0"}}}}}}
                """).getAsJsonObject());
        ProgressRules r = new ProgressRules(m);
        assertEquals(100.0, r.experienceForLevel(m.chapters.get("s:a"), 3), "a syntax error uses the default");
        assertEquals(100.0, r.experienceForLevel(m.chapters.get("s:b"), 3), "a non-finite curve uses the default");
    }

    @Test
    void exclusiveRootLocksTheOtherRoots() {
        ProgressModel m = ProgressModel.of(JsonParser.parseString("""
                {"chapters": {
                  "t:s": {"points": {"exclusive_root": true},
                          "nodes": {
                            "a": {"id": "a"},
                            "b": {"id": "b"},
                            "c": {"id": "c", "requires": {"nodes": ["a"]}}}}}}
                """).getAsJsonObject());
        ProgressRules r = new ProgressRules(m);
        PlayerProgress p = new PlayerProgress();
        ProgressModel.Chapter ch = m.chapters.get("t:s");
        assertEquals(2, ch.exclusiveRoots.size());
        assertFalse(r.excluded(p, ch.nodes.get("b")));
        p.completed.add("t:s/a");
        assertTrue(r.excluded(p, ch.nodes.get("b")), "taking one root closes the other root");
        assertFalse(r.excluded(p, ch.nodes.get("a")));
        assertFalse(r.excluded(p, ch.nodes.get("c")), "a non-root is not locked by the root choice");
    }
}
