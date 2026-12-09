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

/** Partition B: the new record, its team fold, the client bridge and the force path. */
class GuidePartitionBTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Actor TEAM = new GuideState.Actor("p", "team", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);

    /**
     * §2: the JSON the SavedData writes into its NBT string round trips. The NBT wrapper itself cannot be built in
     * the common test source set (no Minecraft classes there), so the game-independent payload is checked here.
     */
    @Test
    void savedDataJsonRoundTrip() {
        GuideState state = new GuideState();
        state.setTask(SOLO, "q", GuideState.Scope.TEAM, 0, 0, 7);
        state.markStageDone(SOLO, "q", GuideState.Scope.TEAM, 0, new GuideState.Time(1, 2));
        state.setBookLocked(SOLO, GuideState.Scope.TEAM, true);
        state.setOwner("p", "team");

        JsonObject saved = state.toJson();
        assertFalse(saved.has("teams"), "the old v1 record is not part of the new state");
        GuideState loaded = GuideState.fromJson(saved);
        assertEquals(7, loaded.task(SOLO, "q", GuideState.Scope.TEAM, 0, 0));
        assertEquals(new GuideState.StepTime(1, 2),
                loaded.stageTime(SOLO, "q", GuideState.Scope.TEAM, 0));
        assertTrue(loaded.bookLocked(SOLO, GuideState.Scope.TEAM));
        assertEquals("team", loaded.teamOf("p"));
    }

    /**
     * §7 team marks: solo shared progress starts in {@code TEAM:<player>}, folds into the team on join and is
     * copied back out on leave; the player's own PLAYER-bucket claim survives both moves.
     */
    @Test
    void joiningAndLeavingKeepPersonalClaims() {
        GuideState state = new GuideState();
        state.setTask(SOLO, "q", GuideState.Scope.TEAM, 0, 0, 3);
        state.claimReward(SOLO, "q", GuideState.Scope.PLAYER, "q#0");

        assertTrue(state.changedTeam("p", "team"));
        assertEquals("team", state.teamOf("p"));
        assertEquals(3, state.task(TEAM, "q", GuideState.Scope.TEAM, 0, 0), "the solo record folded into the team");
        assertEquals(0, state.task(SOLO, "q", GuideState.Scope.TEAM, 0, 0), "the folded solo bucket is gone");
        assertTrue(state.rewardClaimed(SOLO, "q", GuideState.Scope.PLAYER, "q#0"),
                "TeamProgress.mergeJoiner keeps part(player)'s claims");

        state.setTask(TEAM, "q", GuideState.Scope.TEAM, 0, 0, 5);
        assertTrue(state.changedTeam("p", "p"));
        assertEquals("p", state.teamOf("p"));
        assertEquals(5, state.task(SOLO, "q", GuideState.Scope.TEAM, 0, 0),
                "leaving copies the team's current progress out, not the stale solo value");
        assertTrue(state.rewardClaimed(SOLO, "q", GuideState.Scope.PLAYER, "q#0"),
                "TeamProgress.leaveCopy copies the member's own part");
    }

    /** §4: the shipped test pack's first quest completes and hands back the apple reward through GuideOps. */
    @Test
    void testPackFirstQuestCompletesAndPays() throws IOException {
        GuideData data = shippedPack();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String first = "kuronami_fi:basics/first";
        state.setTask(SOLO, first, rules.itemScope(data.item(first)), 0, 0, 1);

        assertEquals(GuideRules.State.CLAIM, rules.view(state, SOLO, NOW, first).state());
        var rewards = ops.completeStage(state, SOLO, NOW, first, new Random());
        assertEquals(1, rewards.size());
        assertEquals("item", rewards.get(0).reward().get("type").getAsString());
        assertEquals("minecraft:apple",
                rewards.get(0).reward().getAsJsonObject("item").get("id").getAsString());

        // the same completion is in the payload the client now reads
        JsonObject json = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertTrue(contains(json.getAsJsonArray("completed"), first));
        assertEquals("CLAIM", json.getAsJsonObject("views").getAsJsonObject(first).get("state").getAsString(),
                "the reward of the finished item is still waiting to be collected");
    }

    /** An item closed by a v2 condition is never sent as done, so the screen keeps it shut. */
    @Test
    void closedItemIsSentAsLocked() throws IOException {
        GuideData data = shippedPack();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideState state = new GuideState();
        String gated = "kuronami_fi:machines/gated";
        assertEquals(GuideRules.State.LOCKED, rules.view(state, SOLO, NOW, gated).state());

        JsonObject json = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertFalse(contains(json.getAsJsonArray("completed"), gated));
        assertEquals("LOCKED", json.getAsJsonObject("views").getAsJsonObject(gated).get("state").getAsString());
    }

    /** §7: a player event cannot complete the same stage twice in one tick, but an admin force can. */
    @Test
    void forceBypassesTheSameTickGuard() {
        GuideData data = GuideDataReader.read("test", Map.of("books/main.json", "{}"),
                Map.of("chapters/p1.json", """
                        {"book":"test:main","items":{"q":{"stages":[
                          {"tasks":[{"type":"item","item":{"id":"minecraft:stone"},"count":1}],
                           "rewards":[{"type":"toast","message":"again"}]}]}}}
                        """));
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();
        String key = "test:p1/q";
        state.setTask(SOLO, key, rules.itemScope(data.item(key)), 0, 0, 1);

        assertEquals(1, ops.completeStage(state, SOLO, NOW, key, 0, new Random()).size());
        assertTrue(ops.completeStage(state, SOLO, NOW, key, 0, new Random()).isEmpty(),
                "no cooldown and no work to redo: the same tick must not complete it again");
        assertEquals(1, ops.completeStage(state, SOLO, NOW, key, 0, new Random(), true).size(),
                "the admin's explicit force goes through a path without the guard");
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
        try (InputStream in = GuidePartitionBTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static boolean contains(JsonArray array, String value) {
        for (var e : array) {
            if (e.isJsonPrimitive() && value.equals(e.getAsString())) {
                return true;
            }
        }
        return false;
    }
}
