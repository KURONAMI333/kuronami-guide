package com.kuronami.guide.state;

import com.kuronami.questtree.progress.PlayerPart;
import com.kuronami.questtree.progress.PlayerProgress;
import com.kuronami.questtree.progress.TeamProgress;
import com.kuronami.questtree.progress.TeamStoreData;

import java.util.Map;

/**
 * Copies the client-visible fields of the retained v1 working record into {@link GuideState} before a projection or a
 * save. This is the partition-B bridge only: the engine still mutates the v1 record in memory, while every value the
 * client reads is sourced from GuideState through {@link GuideStateProjection}. Partition D removes the v1 record and
 * this class with it.
 */
public final class GuideProgressMirror {

    public static final String WORLD_ID = "world";

    private GuideProgressMirror() {
    }

    public static void sync(GuideState state, TeamStoreData data) {
        for (Map.Entry<java.util.UUID, java.util.UUID> e : data.owners.entrySet()) {
            state.setOwner(e.getKey().toString(), e.getValue().toString());
        }
        for (Map.Entry<java.util.UUID, TeamProgress> e : data.teams.entrySet()) {
            String teamId = e.getKey().toString();
            GuideState.Actor team = new GuideState.Actor("", teamId, WORLD_ID);
            syncShared(state, team, e.getValue().shared);
            for (Map.Entry<java.util.UUID, PlayerPart> p : e.getValue().players.entrySet()) {
                syncPersonal(state, new GuideState.Actor(p.getKey().toString(), teamId, WORLD_ID), p.getValue());
            }
        }
    }

    private static void syncShared(GuideState state, GuideState.Actor actor, PlayerProgress p) {
        for (Map.Entry<String, Long> e : p.tasks.entrySet()) {
            TaskRef ref = TaskRef.of(e.getKey());
            if (ref != null) {
                state.setTask(actor, ref.item, GuideState.Scope.TEAM, 0, ref.task, e.getValue());
            }
        }
        for (String node : p.completed) {
            long at = p.completedAt.getOrDefault(node, 0L);
            GuideState.StepTime at0 = new GuideState.StepTime(0, at);
            state.setStageTime(actor, node, GuideState.Scope.TEAM, 0, at0);
            int ranks = p.taken.getOrDefault(node, 1);
            for (int rank = 1; rank < ranks; rank++) {
                state.setStageTime(actor, node, GuideState.Scope.TEAM, rank, at0);
            }
            state.setCompletions(actor, node, GuideState.Scope.TEAM, 1);
        }
        for (String reward : p.claimedRewards) {
            int hash = reward.indexOf('#');
            if (hash > 0) {
                state.claimReward(actor, reward.substring(0, hash), GuideState.Scope.TEAM, reward);
            }
        }
        p.xp.forEach((name, xp) -> state.setValue(actor, name, GuideState.Scope.TEAM, xp));
        for (String name : p.level.keySet()) {
            state.setPointProgress(actor, name, GuideState.Scope.TEAM,
                    p.xp.getOrDefault(name, 0.0), p.level.getOrDefault(name, 0),
                    p.spent.getOrDefault(name, 0), p.bonus.getOrDefault(name, 0),
                    p.exchange.getOrDefault(name, 0));
        }
        p.chapterOpen.forEach((chapter, open) ->
                state.setChapterOpen(actor, GuideState.Scope.TEAM, chapter, open));
        p.repeats.forEach((node, n) -> {
            TaskRef ref = TaskRef.of(node);
            if (ref != null) {
                state.setRepeats(actor, ref.item, GuideState.Scope.TEAM, n);
            }
        });
        p.cooldown.forEach((node, at) -> {
            TaskRef ref = TaskRef.of(node);
            if (ref != null) {
                state.setCooldown(actor, ref.item, GuideState.Scope.TEAM, 0, at);
            }
        });
        p.resetAt.forEach((node, day) -> {
            TaskRef ref = TaskRef.of(node);
            if (ref != null) {
                state.setResetAt(actor, ref.item, GuideState.Scope.TEAM, 0, day);
            }
        });
        state.setBookLocked(actor, GuideState.Scope.TEAM, p.bookLocked());
    }

    private static void syncPersonal(GuideState state, GuideState.Actor actor, PlayerPart part) {
        for (Map.Entry<String, Long> e : part.tasks.entrySet()) {
            TaskRef ref = TaskRef.of(e.getKey());
            if (ref != null) {
                state.setTask(actor, ref.item, GuideState.Scope.PLAYER, 0, ref.task, e.getValue());
            }
        }
        for (String node : part.completed) {
            long at = part.completedAt.getOrDefault(node, 0L);
            state.setStageTime(actor, node, GuideState.Scope.PLAYER, 0, new GuideState.StepTime(0, at));
            state.setCompletions(actor, node, GuideState.Scope.PLAYER, 1);
        }
        for (String reward : part.claimedRewards) {
            int hash = reward.indexOf('#');
            if (hash > 0) {
                state.claimReward(actor, reward.substring(0, hash), GuideState.Scope.PLAYER, reward);
            }
        }
        part.pity.forEach((table, n) -> {
            for (int i = 0; i < n; i++) {
                state.addPity(actor, table, GuideState.Scope.PLAYER, table, 1);
            }
        });
        state.setBookGiven(actor, GuideState.Scope.PLAYER, part.bookGiven);
        state.setRewardsBlocked(actor, GuideState.Scope.PLAYER, part.rewardsBlocked);
    }

    private record TaskRef(String item, int task) {
        static TaskRef of(String key) {
            int hash = key.lastIndexOf('#');
            if (hash <= 0 || hash == key.length() - 1) {
                return null;
            }
            try {
                return new TaskRef(key.substring(0, hash), Integer.parseInt(key.substring(hash + 1)));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
    }
}
