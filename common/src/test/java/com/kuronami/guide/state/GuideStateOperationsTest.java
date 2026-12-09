package com.kuronami.guide.state;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The state operations the server needs before it can stop writing to PlayerProgress. */
class GuideStateOperationsTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world1");
    private static final GuideState.Actor BOB = new GuideState.Actor("bob", "team1", "world1");
    /** Solo actor: the shared scope is keyed by the player id itself while no team is joined. */
    private static final GuideState.Actor SOLO_ALICE = new GuideState.Actor("alice", "alice", "world1");
    private static final String KEY = "test:p1/press";

    /** Observations and hand-ins write an already computed count, which may be lower than the stored one. */
    @Test
    void setTaskWritesAnAbsoluteValue() {
        GuideState state = new GuideState();
        state.advanceTask(ALICE, KEY, GuideState.Scope.TEAM, 0, 0, 5);
        state.setTask(ALICE, KEY, GuideState.Scope.TEAM, 0, 0, 2);
        assertEquals(2, state.task(ALICE, KEY, GuideState.Scope.TEAM, 0, 0));
        state.setTask(ALICE, KEY, GuideState.Scope.TEAM, 0, 0, -3);
        assertEquals(0, state.task(ALICE, KEY, GuideState.Scope.TEAM, 0, 0));
    }

    /** Only overrides are stored: a chapter without one still falls back to the pack's default. */
    @Test
    void flagsRoundTripAndStayInTheirBucket() {
        GuideState state = new GuideState();
        assertNull(state.chapterOpen(ALICE, GuideState.Scope.TEAM, "test:p1"));
        state.setChapterOpen(ALICE, GuideState.Scope.TEAM, "test:p1", false);
        state.setBookLocked(ALICE, GuideState.Scope.TEAM, true);
        state.setBookGiven(ALICE, GuideState.Scope.PLAYER, true);
        state.setRewardsBlocked(ALICE, GuideState.Scope.PLAYER, true);

        GuideState back = GuideState.fromJson(state.toJson());
        assertEquals(false, back.chapterOpen(ALICE, GuideState.Scope.TEAM, "test:p1"));
        assertTrue(back.bookLocked(ALICE, GuideState.Scope.TEAM));
        assertTrue(back.bookLocked(BOB, GuideState.Scope.TEAM), "the book lock is team-wide");
        assertTrue(back.bookGiven(ALICE, GuideState.Scope.PLAYER));
        assertFalse(back.bookGiven(BOB, GuideState.Scope.PLAYER));
        assertTrue(back.rewardsBlocked(ALICE, GuideState.Scope.PLAYER));
        assertFalse(back.rewardsBlocked(BOB, GuideState.Scope.PLAYER));
    }

    /** Per-node claim, debt, roll, pity and rank records keep the reasons v1 stored them for. */
    @Test
    void rewardRecordsRoundTrip() {
        GuideState state = new GuideState();
        state.markClaimed(ALICE, KEY, GuideState.Scope.TEAM, KEY);
        state.claimReward(ALICE, KEY, GuideState.Scope.TEAM, KEY + "#0#0");
        state.addPendingReward(ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#1", 1);
        state.setRewardRoll(ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#1", "pick-2");
        state.addPity(ALICE, KEY, GuideState.Scope.PLAYER, "crate", 3);
        state.markPaidSkillReward(ALICE, KEY, GuideState.Scope.TEAM, KEY + "#1#0");
        state.setCooldown(ALICE, KEY, GuideState.Scope.TEAM, 0, 31_000L);

        GuideState back = GuideState.fromJson(state.toJson());
        assertTrue(back.claimed(ALICE, KEY, GuideState.Scope.TEAM).contains(KEY));
        assertTrue(back.rewardClaimed(ALICE, KEY, GuideState.Scope.TEAM, KEY + "#0#0"));
        assertEquals(1, back.pendingReward(ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#1"));
        assertEquals("pick-2", back.rewardRoll(ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#1"));
        assertEquals(3, back.pity(ALICE, KEY, GuideState.Scope.PLAYER, "crate"));
        assertTrue(back.paidSkillReward(ALICE, KEY, GuideState.Scope.TEAM, KEY + "#1#0"));
        assertEquals(31_000L, back.cooldown(ALICE, KEY, GuideState.Scope.TEAM, 0));
        assertTrue(back.cooldownActive(ALICE, KEY, GuideState.Scope.TEAM, 0, 30_000L));
        assertFalse(back.cooldownActive(ALICE, KEY, GuideState.Scope.TEAM, 0, 31_000L));
    }

    /**
     * Solo shared progress lives in {@code TEAM:<playerId>}: joining folds it into the team bucket and removes the
     * solo copy, leaving copies the team bucket back out as a fresh solo record (team progress made meanwhile wins,
     * the pre-join solo value cannot resurrect), and settled team rewards stay claimed in the leaver's copy.
     */
    @Test
    void changedTeamFoldsOnJoinAndCopiesOnLeave() {
        GuideState state = new GuideState();
        assertFalse(state.changedTeam("alice", "alice"), "a player never seen starts solo");
        state.advanceTask(SOLO_ALICE, KEY, GuideState.Scope.TEAM, 0, 0, 5);
        state.setValue(SOLO_ALICE, "insight", GuideState.Scope.TEAM, 7);
        state.setBookGiven(SOLO_ALICE, GuideState.Scope.PLAYER, true);
        state.claimReward(SOLO_ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#9#9");

        assertTrue(state.changedTeam("alice", "team1", Set.of()));
        assertEquals("team1", state.teamOf("alice"));
        assertEquals(5, state.task(ALICE, KEY, GuideState.Scope.TEAM, 0, 0), "the team sees the solo progress");
        assertEquals(7, state.value(ALICE, "insight", GuideState.Scope.TEAM, 0));
        assertEquals(0, state.task(SOLO_ALICE, KEY, GuideState.Scope.TEAM, 0, 0),
                "the folded solo bucket is gone, so it cannot resurrect later");
        assertTrue(state.bookGiven(ALICE, GuideState.Scope.PLAYER), "the gift flag stays personal after a join");
        assertTrue(state.rewardClaimed(ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#9#9"),
                "personal claims stay in the PLAYER bucket");
        assertFalse(state.changedTeam("alice", "team1"));

        state.setTask(ALICE, KEY, GuideState.Scope.TEAM, 0, 0, 9);
        state.setChapterOpen(ALICE, GuideState.Scope.TEAM, "test:p1", false);
        assertTrue(state.changedTeam("alice", "alice", Set.of(KEY + "#0#0")));
        assertEquals("alice", state.teamOf("alice"));
        assertEquals(9, state.task(SOLO_ALICE, KEY, GuideState.Scope.TEAM, 0, 0),
                "leaving copies the team's current progress out, not the stale pre-join solo value");
        assertEquals(7, state.value(SOLO_ALICE, "insight", GuideState.Scope.TEAM, 0));
        assertEquals(false, state.chapterOpen(SOLO_ALICE, GuideState.Scope.TEAM, "test:p1"));
        assertTrue(state.rewardClaimed(SOLO_ALICE, KEY, GuideState.Scope.TEAM, KEY + "#0#0"),
                "a settled team reward stays claimed in the copy, so it cannot be collected a second time solo");
        assertTrue(state.rewardClaimed(SOLO_ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#9#9"));

        GuideState back = GuideState.fromJson(state.toJson());
        assertEquals("alice", back.teamOf("alice"));
        assertEquals(9, back.task(SOLO_ALICE, KEY, GuideState.Scope.TEAM, 0, 0));
        assertTrue(back.rewardClaimed(SOLO_ALICE, KEY, GuideState.Scope.TEAM, KEY + "#0#0"));
    }

    /** A direct team-to-team move folds the old team's shared record into the new team's bucket. */
    @Test
    void changedTeamMoveCarriesSharedProgress() {
        GuideState state = new GuideState();
        state.changedTeam("alice", "alice");
        state.advanceTask(SOLO_ALICE, KEY, GuideState.Scope.TEAM, 0, 0, 3);
        GuideState.Actor inA = new GuideState.Actor("alice", "team1", "world1");
        GuideState.Actor inB = new GuideState.Actor("alice", "team2", "world1");

        assertTrue(state.changedTeam("alice", "team1", Set.of()));
        state.setTask(inA, KEY, GuideState.Scope.TEAM, 0, 0, 6);
        assertTrue(state.changedTeam("alice", "team2", Set.of()));
        assertEquals("team2", state.teamOf("alice"));
        assertEquals(6, state.task(inB, KEY, GuideState.Scope.TEAM, 0, 0),
                "the new team inherits the shared progress");

        assertTrue(state.changedTeam("alice", "alice", Set.of()));
        assertEquals(6, state.task(SOLO_ALICE, KEY, GuideState.Scope.TEAM, 0, 0),
                "leaving the second team copies its bucket back out");
    }

    /**
     * Paid attribute records follow their bucket: a PLAYER-scope record stays personal across join and leave,
     * a TEAM-scope record folds into the team on join and copies back out solo on leave.
     */
    @Test
    void changedTeamKeepsPaidAttributeRecords() {
        GuideState state = new GuideState();
        state.changedTeam("alice", "alice");
        state.markPaidV2RepeatableReward(SOLO_ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#0");
        state.markPaidV2RepeatableReward(SOLO_ALICE, KEY, GuideState.Scope.TEAM, KEY + "#1#0");

        assertTrue(state.changedTeam("alice", "team1", Set.of()));
        assertTrue(state.paidV2RepeatableReward(ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#0"),
                "the personal record stays personal");
        assertTrue(state.paidV2RepeatableReward(ALICE, KEY, GuideState.Scope.TEAM, KEY + "#1#0"),
                "joining folds the TEAM-scope record into the team");
        state.markPaidV2RepeatableReward(ALICE, KEY, GuideState.Scope.TEAM, KEY + "#2#0");

        assertTrue(state.changedTeam("alice", "alice", Set.of()));
        assertTrue(state.paidV2RepeatableReward(SOLO_ALICE, KEY, GuideState.Scope.PLAYER, KEY + "#0#0"));
        assertTrue(state.paidV2RepeatableReward(SOLO_ALICE, KEY, GuideState.Scope.TEAM, KEY + "#1#0"),
                "leaving copies the team's records back out");
        assertTrue(state.paidV2RepeatableReward(SOLO_ALICE, KEY, GuideState.Scope.TEAM, KEY + "#2#0"));
    }

    /** A bad record is skipped field by field, including the new flags and reward maps. */
    @Test
    void brokenRecordsDoNotThrow() {
        JsonObject broken = JsonParser.parseString("""
                {"owners": {"alice": 4, "bob": "team1"}, "buckets": {
                  "TEAM:team1": {"flags": {"chapter_open": {"test:p1": "no", "test:p2": false},
                                           "book_locked": "no"},
                                 "items": {"test:p1/press": {"cooldown": {"0": "bad", "1": 9},
                                   "pending": {"a": "bad", "b": 2}, "paid": [3, "ok"]}}}}
                }
                """).getAsJsonObject();
        GuideState state = GuideState.fromJson(broken);
        assertEquals("team1", state.teamOf("bob"));
        assertEquals("alice", state.teamOf("alice"), "a non-string owner entry falls back to solo");
        assertFalse(state.bookLocked(ALICE, GuideState.Scope.TEAM));
        assertEquals(false, state.chapterOpen(ALICE, GuideState.Scope.TEAM, "test:p2"));
        assertNull(state.chapterOpen(ALICE, GuideState.Scope.TEAM, "test:p1"));
        assertEquals(0, state.cooldown(ALICE, KEY, GuideState.Scope.TEAM, 0));
        assertEquals(9, state.cooldown(ALICE, KEY, GuideState.Scope.TEAM, 1));
        assertEquals(0, state.pendingReward(ALICE, KEY, GuideState.Scope.TEAM, "a"));
        assertEquals(2, state.pendingReward(ALICE, KEY, GuideState.Scope.TEAM, "b"));
        assertTrue(state.paidSkillReward(ALICE, KEY, GuideState.Scope.TEAM, "ok"));
        assertFalse(state.paidSkillReward(ALICE, KEY, GuideState.Scope.TEAM, "3"));
    }
}
