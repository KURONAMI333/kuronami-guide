package com.kuronami.guide.progress;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.ProgressModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Team ownership, the join/leave rules and the FTBQ team_reward mark, checked without a running game. */
class TeamProgressTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID TEAM = UUID.fromString("00000000-0000-0000-0000-0000000000ff");

    @AfterEach
    void clearPersonalNodes() {
        PlayerProgress.setPersonalNodes(Set.of());
    }

    @Test
    void legacyPlayerBecomesSoloTeamWithoutLosingAnything() {
        PlayerProgress old = new PlayerProgress();
        old.completed.add("t:q/one");
        old.setTask("t:q/two", 0, 3);
        old.xp.put("t:mining", 12.5);
        old.claimed.add("t:q/one");
        old.claimedRewards.add("t:q/one#0");
        old.event("claim", "t:q/one", 1000);
        old.setBookGiven(true);

        TeamProgress solo = TeamProgress.fromLegacy(A, old);
        PlayerProgress view = solo.view(A);

        assertEquals(A, solo.id);
        assertTrue(view.completed.contains("t:q/one"));
        assertEquals(3, view.task("t:q/two", 0));
        assertEquals(12.5, view.xp.get("t:mining"));
        assertTrue(view.claimed.contains("t:q/one"));
        assertTrue(view.claimedRewards.contains("t:q/one#0"));
        assertTrue(view.bookGiven());
        assertEquals(1, view.recent.size());
    }

    @Test
    void teamRewardIsClaimedOnceForEveryoneButOtherClaimsStayPerPlayer() {
        TeamProgress team = new TeamProgress(TEAM);
        PlayerProgress a = team.view(A);
        PlayerProgress b = team.view(B);

        assertTrue(a.claimTeamReward("t:q/shared#0"));
        assertFalse(b.claimTeamReward("t:q/shared#0"));
        assertTrue(b.rewardClaimed("t:q/shared#0"));

        a.claimedRewards.add("t:q/shared#1");
        assertFalse(b.rewardClaimed("t:q/shared#1"));
    }

    @Test
    void joiningFoldsProgressInWithMaxPerKey() {
        TeamProgress solo = new TeamProgress(A);
        solo.shared.completed.add("t:q/a");
        solo.shared.setTask("t:q/x", 0, 5);
        solo.shared.xp.put("t:mining", 10.0);
        solo.part(A).claimedRewards.add("t:q/a#0");
        solo.teamClaimedRewards.add("t:q/team#0");

        TeamProgress team = new TeamProgress(TEAM);
        team.shared.completed.add("t:q/b");
        team.shared.setTask("t:q/x", 0, 7);
        team.shared.xp.put("t:mining", 4.0);
        team.mergeJoiner(A, solo);

        assertEquals(2, team.shared.completed.size());
        assertEquals(7, team.shared.task("t:q/x", 0));
        assertEquals(10.0, team.shared.xp.get("t:mining"));
        assertTrue(team.view(A).claimedRewards.contains("t:q/a#0"));
        assertTrue(team.view(A).rewardClaimed("t:q/team#0"));
    }

    @Test
    void completionTimesFollowTheirOwnership() {
        PlayerProgress.setPersonalNodes(Set.of("t:q/private"));
        TeamProgress team = new TeamProgress(TEAM);
        team.view(A).completedAt.put("t:q/private", 1234L);
        team.shared.completedAt.put("t:q/shared", 500L);

        assertFalse(team.view(B).completedAt.containsKey("t:q/private"));
        assertEquals(500L, team.view(B).completedAt.get("t:q/shared"));
        TeamProgress read = TeamProgress.parse(team.toJson().toString());
        assertEquals(1234L, read.view(A).completedAt.get("t:q/private"));
        assertEquals(500L, read.view(B).completedAt.get("t:q/shared"));

        TeamProgress solo = team.leaveCopy(A);
        assertEquals(1234L, solo.view(A).completedAt.get("t:q/private"));
    }

    @Test
    void personalNodesStayWithTheirPlayer() {
        PlayerProgress.setPersonalNodes(Set.of("t:q/private"));
        TeamProgress team = new TeamProgress(TEAM);

        PlayerProgress a = team.view(A);
        a.completed.add("t:q/private");
        a.completedAt.put("t:q/private", 1234L);
        a.setTask("t:q/private", 0, 4);
        a.repeats.put("t:q/private", 2);
        a.cooldown.put("t:q/private", 99L);
        a.completed.add("t:q/shared");

        PlayerProgress b = team.view(B);
        assertFalse(b.completed.contains("t:q/private"));
        assertFalse(b.completedAt.containsKey("t:q/private"));
        assertEquals(0, b.task("t:q/private", 0));
        assertFalse(b.repeats.containsKey("t:q/private"));
        assertFalse(team.shared.completed.contains("t:q/private"));
        assertTrue(team.shared.completed.contains("t:q/shared"));
        assertTrue(team.part(A).completed.contains("t:q/private"));
        assertEquals(4, team.part(A).tasks.get("t:q/private#0"));

        // the saved and synced form keeps the personal part, so a login restores it
        TeamProgress read = TeamProgress.parse(team.toJson().toString());
        assertTrue(read.view(A).completed.contains("t:q/private"));
        assertFalse(read.view(B).completed.contains("t:q/private"));
        assertEquals(4, read.view(A).task("t:q/private", 0));
        assertEquals(1234L, read.view(A).completedAt.get("t:q/private"));
        assertEquals(2, read.view(A).repeats.get("t:q/private"));
        assertEquals(99L, read.view(A).cooldown.get("t:q/private"));
    }

    @Test
    void rewardBlockingBelongsToOnePlayerAndSurvivesReload() {
        TeamProgress team = new TeamProgress(TEAM);
        team.view(A).setRewardsBlocked(true);

        assertTrue(team.view(A).rewardsBlocked());
        assertFalse(team.view(B).rewardsBlocked());
        assertTrue(TeamProgress.parse(team.toJson().toString()).view(A).rewardsBlocked());
        assertFalse(TeamProgress.parse(team.toJson().toString()).view(B).rewardsBlocked());

        JsonObject synced = ProgressJson.write(team.view(A));
        assertTrue(ProgressJson.read(synced).rewardsBlocked());
    }

    @Test
    void bookLockIsSharedAndSurvivesReloadAndSync() {
        TeamProgress team = new TeamProgress(TEAM);
        assertFalse(team.view(A).bookLocked());
        team.view(B).setBookLocked(true);

        assertTrue(team.view(A).bookLocked());
        assertTrue(TeamProgress.parse(team.toJson().toString()).view(A).bookLocked());
        JsonObject synced = ProgressJson.write(team.view(A));
        assertTrue(ProgressJson.read(synced).bookLocked());
    }

    @Test
    void teamStagesAreSharedAndSurviveJoinLeaveAndReload() {
        TeamProgress team = new TeamProgress(TEAM);
        team.view(A).teamStages.add("chapter/two");

        assertTrue(team.view(B).teamStages.contains("chapter/two"));
        TeamProgress solo = team.leaveCopy(A);
        assertTrue(solo.view(A).teamStages.contains("chapter/two"));

        TeamProgress joiner = new TeamProgress(B);
        joiner.shared.teamStages.add("chapter/one");
        team.mergeJoiner(B, joiner);
        assertTrue(team.shared.teamStages.containsAll(Set.of("chapter/one", "chapter/two")));
        assertTrue(TeamProgress.parse(team.toJson().toString()).shared.teamStages.contains("chapter/one"));
    }

    @Test
    void leavingTakesACopyAndKeepsOwnClaims() {
        TeamProgress team = new TeamProgress(TEAM);
        team.shared.completed.add("t:q/a");
        team.part(A).claimedRewards.add("t:q/a#0");

        TeamProgress solo = team.leaveCopy(A);

        assertEquals(A, solo.id);
        assertTrue(solo.shared.completed.contains("t:q/a"));
        assertTrue(solo.view(A).claimedRewards.contains("t:q/a#0"));
    }

    @Test
    void syncedJsonShowsTeamRewardAsClaimed() {
        TeamProgress team = new TeamProgress(TEAM);
        team.view(A).claimTeamReward("t:q/a#0");

        // a teammate's synced view: the team settled it, but this player did not
        JsonObject json = ProgressJson.write(team.view(B));
        PlayerProgress read = ProgressJson.read(json);

        assertTrue(read.rewardClaimed("t:q/a#0"));
        // the separate lists let the details sheet say the team, not this player, took it
        assertFalse(read.claimedRewards.contains("t:q/a#0"));
        assertTrue(read.teamClaimedRewards.contains("t:q/a#0"));
    }

    @Test
    void storeMovesAPlayerBetweenSoloAndTeam() {
        TeamStoreData store = new TeamStoreData();
        PlayerProgress solo = store.team(A).view(A);
        solo.completed.add("t:q/solo");
        store.owners.put(A, A);

        assertTrue(store.changedTeam(A, TEAM));
        assertTrue(store.team(TEAM).shared.completed.contains("t:q/solo"));
        assertFalse(store.teams.containsKey(A));

        assertTrue(store.changedTeam(A, A));
        TeamProgress back = store.team(A);
        assertNotNull(back);
        assertTrue(back.shared.completed.contains("t:q/solo"));
        assertEquals(A, store.teamOf(A));
    }

    @Test
    void leavingCannotBeUsedToTakeATeamRewardASecondTime() {
        TeamStoreData store = new TeamStoreData();
        store.team(TEAM).shared.completed.add("t:q/a");
        store.owners.put(A, TEAM);

        // the caller names the team rewards of completed nodes; the leaver's copy treats them as taken
        assertTrue(store.changedTeam(A, A, (team, player) -> java.util.Set.of("t:q/a#0")));
        assertTrue(store.team(A).view(A).rewardClaimed("t:q/a#0"));
        assertFalse(store.team(A).view(A).rewardClaimed("t:q/a#1"));
    }

    @Test
    void brokenArrayElementsAreDroppedAndTheRestOfThePlayerRecordStays() {
        JsonObject saved = JsonParser.parseString("""
                {"completed": ["t:q/a", {"bad": true}, 5, "t:q/b"],
                 "claimed": [null, "t:q/a"],
                 "claimed_rewards": [["nested"], "t:q/a#0"],
                 "team_claimed_rewards": [{"bad": 1}, "t:q/b#0"],
                 "stages": [true, "t:s"],
                 "recent": ["claim|t:q/a|1", [], "claim|t:q/b|2"]}
                """).getAsJsonObject();

        PlayerProgress read = ProgressJson.read(saved);

        assertEquals(Set.of("t:q/a", "t:q/b"), read.completed);
        assertEquals(Set.of("t:q/a"), read.claimed);
        assertEquals(Set.of("t:q/a#0"), read.claimedRewards);
        assertEquals(Set.of("t:q/b#0"), read.teamClaimedRewards);
        assertEquals(Set.of("t:s"), read.stages);
        assertEquals(2, read.recent.size());
    }

    @Test
    void brokenTeamElementsDoNotDropTheWholeTeam() {
        JsonObject root = JsonParser.parseString("""
                {"version": 2,
                 "teams": {"00000000-0000-0000-0000-0000000000ff": {
                   "shared": {"completed": ["t:q/a", {"bad": true}, 5]},
                   "team_claimed_rewards": ["t:q/a#0", {"bad": 1}],
                   "paid_skill_rewards": ["t:q/s#0", 7]}},
                 "migrations": {"ok": "hash@1", "bad": {"nested": true}},
                 "personal_nodes": ["t:q/n", {"bad": 1}, 3]}
                """).getAsJsonObject();

        TeamStoreData data = TeamStoreData.fromJson(root);

        TeamProgress team = data.teams.get(TEAM);
        assertNotNull(team, "a broken element must not take the whole team down");
        assertEquals(Set.of("t:q/a"), team.shared.completed);
        assertEquals(Set.of("t:q/a#0"), team.teamClaimedRewards);
        assertEquals(Set.of("t:q/s#0"), team.paidSkillRewards);
        assertEquals("hash@1", data.migrations.get("ok"));
        assertEquals(1, data.migrations.size());
        assertEquals(Set.of("t:q/n"), data.personalNodes);
    }

    @Test
    void aTeamWithoutAnIdUsesTheSavedMapKey() {
        JsonObject root = JsonParser.parseString("""
                {"version": 2,
                 "teams": {"00000000-0000-0000-0000-0000000000ff": {
                   "shared": {"completed": ["t:q/a"]}}}}
                """).getAsJsonObject();

        TeamStoreData data = TeamStoreData.fromJson(root);

        assertNotNull(data.teams.get(TEAM), "the map key is the team id when the record has none");
        assertEquals(Set.of("t:q/a"), data.teams.get(TEAM).shared.completed);
    }

    private static ProgressModel.Chapter lockableChapter() {
        JsonObject bundle = JsonParser.parseString("""
                {"chapters": {"t:s": {"points": {"per_level": 1, "start": 1, "unlocked_by_default": true},
                                      "nodes": {"n": {"cost": 1}}}}}
                """).getAsJsonObject();
        return ProgressModel.of(bundle).chapters.get("t:s");
    }

    @Test
    void chapterStateIsOneValueForTheWholeTeam() {
        ProgressModel.Chapter chapter = lockableChapter();
        TeamProgress team = new TeamProgress(TEAM);

        team.view(A).chapterOpen.put(chapter.id, false);

        assertFalse(ProgressRules.chapterUnlocked(team.view(B), chapter), "a teammate sees the lock");
        assertTrue(ProgressRules.chapterStateChanges(team.view(B), chapter, true),
                "a teammate's unlock is a real change, not a repeat");
        TeamProgress read = TeamProgress.parse(team.toJson().toString());
        assertFalse(ProgressRules.chapterUnlocked(read.view(B), chapter), "the state survives a reload");
        PlayerProgress synced = ProgressJson.read(ProgressJson.write(team.view(B)));
        assertFalse(ProgressRules.chapterUnlocked(synced, chapter), "the screen gets the same team value");
    }

    @Test
    void joiningKeepsAChapterClosedWhenEitherSideClosedIt() {
        TeamProgress team = new TeamProgress(TEAM);
        team.shared.chapterOpen.put("t:s", true);
        TeamProgress joiner = new TeamProgress(B);
        joiner.shared.chapterOpen.put("t:s", false);

        team.mergeJoiner(B, joiner);

        assertEquals(false, team.shared.chapterOpen.get("t:s"), "closed wins over open when two states meet");
    }

    @Test
    void legacyPerPlayerChapterStateMovesToTheTeamOnJoin() {
        JsonObject saved = JsonParser.parseString("""
                {"00000000-0000-0000-0000-00000000000a": {"chapter_open": {"t:s": false}},
                 "00000000-0000-0000-0000-00000000000b": {"chapter_open": {"t:s": true}}}
                """).getAsJsonObject();
        TeamStoreData store = TeamStoreData.fromLegacy(saved);

        assertTrue(store.changedTeam(B, A));

        assertEquals(false, store.team(A).shared.chapterOpen.get("t:s"),
                "an old save's per-player lock is carried into the team, and closed wins");
    }

    @Test
    void leavingCarriesTheTeamsChapterState() {
        TeamProgress team = new TeamProgress(TEAM);
        team.shared.chapterOpen.put("t:s", false);

        TeamProgress solo = team.leaveCopy(A);

        assertEquals(false, solo.view(A).chapterOpen.get("t:s"));
    }

    @Test
    void aTeamLockStopsARespecFromRepeatingTheLockEffects() {
        ProgressModel.Chapter chapter = lockableChapter();
        TeamProgress team = new TeamProgress(TEAM);
        team.view(A).chapterOpen.put(chapter.id, false);

        // revokeSkill asks this before it would run lock_command or remove a tag for each member
        boolean alreadyLocked = !ProgressRules.chapterUnlocked(team.view(B), chapter);
        JsonObject command = JsonParser.parseString(
                "{\"type\":\"command\",\"command\":\"say unlock\",\"lock_command\":\"say lock\"}")
                .getAsJsonObject();
        JsonObject tag = JsonParser.parseString("{\"type\":\"tag\",\"tag\":\"chapter/locked\"}")
                .getAsJsonObject();

        assertTrue(alreadyLocked, "one member's lock is the team's lock");
        assertFalse(SkillRewardPolicy.undoesEffect(command, alreadyLocked),
                "the chapter lock already ran lock_command");
        assertFalse(SkillRewardPolicy.undoesEffect(tag, alreadyLocked),
                "the chapter lock already removed the tag");
    }
}
