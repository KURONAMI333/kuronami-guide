package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.data.ValueDecl;
import com.kuronami.guide.state.GuideOps;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.Constants;
import com.kuronami.guide.data.SavedDataFiles;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.RewardIndexRemap;
import com.kuronami.guide.progress.TeamProgress;
import com.kuronami.guide.progress.TeamStoreData;
import com.kuronami.guide.team.TeamResolver;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.io.File;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The progress record for stage 1c-2 (STAGE1C2_DESIGN §2). {@link GuideState} is the only saved record; the old
 * {@code kuronami_guide.dat} is neither read nor removed. A transient v1-shaped view lets the unchanged game code
 * read and write through {@link GuideProgressView}, so no v1 working record is kept in memory or in the file.
 */
public final class GuideProgressStore extends SavedData {

    private static final String NAME = "kuronami_guide_state";
    public static final String WORLD_ID = "world";
    private static volatile MinecraftServer currentServer;

    private GuideState state = new GuideState();
    /** Only a migration run uses the v1 file shape as its input and output; never used for ordinary progress. */
    private TeamStoreData migrationData = new TeamStoreData();
    /** An unreadable save is renamed aside before the next write, never silently overwritten. */
    private boolean quarantine;

    public GuideProgressStore() {
    }

    /** The running server, for the game-side condition port; set whenever this store is resolved. */
    public static MinecraftServer current() {
        return currentServer;
    }

    public static GuideProgressStore get(MinecraftServer server) {
        currentServer = server;
        return SavedDataFiles.get(server, NAME, GuideProgressStore::load, GuideProgressStore::new, s -> s.flush(server));
    }

    /** The server stopped: a closed single-player world must not stay reachable (and uncollectable) through this. */
    public static void clearCurrentServer() {
        currentServer = null;
    }

    public GuideState state() {
        return state;
    }

    public GuideState.Actor actor(MinecraftServer server, UUID player) {
        UUID team = TeamResolver.teamId(server, player);
        return new GuideState.Actor(player.toString(), team.toString(), WORLD_ID);
    }

    /** Reads the current team and folds a join or leave into the new state on the way. */
    public PlayerProgress view(MinecraftServer server, UUID player) {
        UUID teamId = TeamResolver.teamId(server, player);
        boolean changed = teamId.equals(player)
                ? state.changedTeam(player.toString(), player.toString(), settledTeamRewards(player.toString()))
                : state.changedTeam(player.toString(), teamId.toString());
        if (changed) {
            setDirty();
        }
        return GuideProgressView.of(state, actor(server, player));
    }

    public PlayerProgress viewReadOnly(MinecraftServer server, UUID player) {
        return GuideProgressView.of(state, actor(server, player));
    }

    public UUID teamIdOf(UUID player) {
        return UUID.fromString(state.teamOf(player.toString()));
    }

    public UUID settleLeave(UUID player) {
        String old = state.teamOf(player.toString());
        if (state.changedTeam(player.toString(), player.toString(), settledTeamRewards(player.toString()))) {
            setDirty();
            return UUID.fromString(old);
        }
        return null;
    }

    /**
     * Team rewards ({@code "team": true}) of the stages the player's current team completed, keyed
     * {@code item#stage#index}. A leaver's solo copy keeps them as claimed, so leaving cannot take a
     * once-per-team reward a second time (v1 {@code ProgressStore.settledTeamRewards}). Empty while already solo,
     * which is the common case on every view, so no pack walk runs then.
     */
    private Set<String> settledTeamRewards(String playerId) {
        String oldTeam = state.teamOf(playerId);
        if (oldTeam.equals(playerId)) {
            return Set.of();
        }
        GuideData data = ProgressData.guide();
        GuideRules rules = ProgressData.guideRules();
        GuideState.Actor actor = new GuideState.Actor(playerId, oldTeam, WORLD_ID);
        Set<String> out = new HashSet<>();
        for (Item item : data.items().values()) {
            GuideState.Scope scope = rules.itemScope(item);
            for (Stage stage : item.stages()) {
                if (state.stageTime(actor, item.key(), scope, stage.index()) == null) {
                    continue;
                }
                for (int i = 0; i < stage.rewards().size(); i++) {
                    JsonObject reward = stage.rewards().get(i);
                    if (GuideRules.hasClaim(reward) && rules.rewardScope(item, reward) == GuideState.Scope.TEAM) {
                        out.add(GuideOps.rewardKey(item.key(), stage.index(), i));
                    }
                }
            }
        }
        return out;
    }

    /** Reward indices move on an editor publish; the claim marks live in this state now. */
    public boolean remapRewardIndices(Map<String, Map<Integer, Integer>> remaps) {
        if (remaps.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (GuideState.Scope scope : GuideState.Scope.values()) {
            for (String owner : state.ownersOf(scope)) {
                GuideState.Actor actor = scope == GuideState.Scope.PLAYER
                        ? new GuideState.Actor(owner, state.teamOf(owner), WORLD_ID)
                        : new GuideState.Actor("", owner, WORLD_ID);
                for (String item : remaps.keySet()) {
                    GuideState.ItemProgress progress = state.peekProgress(actor, item, scope);
                    if (progress == null) {
                        continue;
                    }
                    Set<String> old = progress.claimedRewards();
                    for (String mark : new java.util.ArrayList<>(old)) {
                        String moved = RewardIndexRemap.apply(mark, remaps);
                        if (moved != null && !moved.equals(mark)) {
                            state.claimReward(actor, item, scope, moved);
                            state.clearRewardClaim(actor, item, scope, mark);
                            changed = true;
                        }
                    }
                    for (String key : new java.util.ArrayList<>(progress.pendingRewards().keySet())) {
                        String moved = RewardIndexRemap.apply(key, remaps);
                        if (moved != null && !moved.equals(key)) {
                            int owed = state.pendingReward(actor, item, scope, key);
                            state.addPendingReward(actor, item, scope, key, -owed);
                            state.addPendingReward(actor, item, scope, moved, owed);
                            changed = true;
                        }
                    }
                }
                GuideState.Extras extras = state.extras(scope, actor.id(scope));
                for (String key : new java.util.ArrayList<>(extras.countKeys())) {
                    String moved = RewardIndexRemap.apply(key, remaps);
                    if (moved != null && !moved.equals(key)) {
                        state.setExtraCount(actor, scope, moved, state.extraCount(actor, scope, key));
                        state.setExtraCount(actor, scope, key, 0);
                        changed = true;
                    }
                }
                for (String key : new java.util.ArrayList<>(extras.textKeys())) {
                    String moved = RewardIndexRemap.apply(key, remaps);
                    if (moved != null && !moved.equals(key)) {
                        state.setExtraText(actor, scope, moved, state.extraText(actor, scope, key));
                        state.setExtraText(actor, scope, key, null);
                        changed = true;
                    }
                }
            }
        }
        if (changed) {
            setDirty();
        }
        return changed;
    }

    /** The v1 shape used only by the two progress migrations, built from the current state. */
    public TeamStoreData copyData() {
        TeamStoreData data = new TeamStoreData();
        data.migrations.putAll(migrationData.migrations);
        data.personalNodes.addAll(migrationData.personalNodes);
        for (Map.Entry<String, String> e : state.owners().entrySet()) {
            data.owners.put(UUID.fromString(e.getKey()), UUID.fromString(e.getValue()));
        }
        for (String owner : state.ownersOf(GuideState.Scope.TEAM)) {
            GuideState.Actor actor = new GuideState.Actor("", owner, WORLD_ID);
            TeamProgress team = data.team(UUID.fromString(owner));
            copyFields(GuideProgressView.of(state, actor), team.shared, null);
            team.shared.teamStages.addAll(state.teamStages(actor, GuideState.Scope.TEAM));
        }
        for (String owner : state.ownersOf(GuideState.Scope.PLAYER)) {
            GuideState.Actor actor = new GuideState.Actor(owner, state.teamOf(owner), WORLD_ID);
            PlayerProgress source = GuideProgressView.of(state, actor);
            TeamProgress team = data.team(UUID.fromString(state.teamOf(owner)));
            copyFields(source, team.shared, team.part(UUID.fromString(owner)));
        }
        return data;
    }

    private static void copyFields(PlayerProgress from, PlayerProgress shared, com.kuronami.guide.progress.PlayerPart part) {
        shared.completed.addAll(from.completed);
        shared.completedAt.putAll(from.completedAt);
        shared.tasks.putAll(from.tasks);
        shared.taken.putAll(from.taken);
        shared.xp.putAll(from.xp);
        shared.level.putAll(from.level);
        shared.spent.putAll(from.spent);
        shared.bonus.putAll(from.bonus);
        shared.exchange.putAll(from.exchange);
        shared.repeats.putAll(from.repeats);
        shared.cooldown.putAll(from.cooldown);
        shared.resetAt.putAll(from.resetAt);
        shared.chapterOpen.putAll(from.chapterOpen);
        shared.teamStages.addAll(from.teamStages);
        shared.paidSkillRewards.addAll(from.paidSkillRewards);
        if (part != null) {
            part.claimed.addAll(from.claimed);
            part.claimedRewards.addAll(from.claimedRewards);
            part.completed.addAll(from.completed);
            part.tasks.putAll(from.tasks);
            part.recent.addAll(from.recent);
            part.stages.addAll(from.stages);
            part.teamStagesApplied.addAll(from.teamStagesApplied);
            part.pendingRewards.putAll(from.pendingRewards);
            part.rewardRolls.putAll(from.rewardRolls);
            part.pity.putAll(from.pity);
            part.bookGiven = from.bookGiven();
            part.rewardsBlocked = from.rewardsBlocked();
            part.emergencyReadyAt = from.emergencyReadyAt();
            part.emergencyWaitNotice = from.emergencyWaitNotice();
        }
    }

    /** Applies a migration run's v1 input directly to GuideState; the v1 shape is only a file format here. */
    public void replaceData(TeamStoreData replacement) {
        migrationData = replacement;
        for (Map.Entry<UUID, UUID> e : replacement.owners.entrySet()) {
            state.changedTeam(e.getKey().toString(), e.getValue().toString());
        }
        for (Map.Entry<UUID, TeamProgress> e : replacement.teams.entrySet()) {
            String teamId = e.getValue().id.toString();
            applyFields(teamId, GuideState.Scope.TEAM, e.getValue().shared, true);
            for (Map.Entry<UUID, com.kuronami.guide.progress.PlayerPart> p : e.getValue().players.entrySet()) {
                applyFields(p.getKey().toString(), GuideState.Scope.PLAYER,
                        PlayerProgress.view(e.getValue().shared, p.getValue(),
                                e.getValue().teamClaimedRewards, e.getValue().paidSkillRewards), false);
            }
        }
        setDirty();
    }

    private void applyFields(String ownerId, GuideState.Scope scope, PlayerProgress from, boolean team) {
        GuideState.Actor actor = team
                ? new GuideState.Actor("", ownerId, WORLD_ID)
                : new GuideState.Actor(ownerId, state.teamOf(ownerId), WORLD_ID);
        for (Map.Entry<String, Long> e : from.tasks.entrySet()) {
            String[] parts = split(e.getKey());
            if (parts != null) {
                state.setTask(actor, parts[0], scope, 0, Integer.parseInt(parts[2]), e.getValue());
            }
        }
        for (String node : from.completed) {
            long at = from.completedAt.getOrDefault(node, 0L);
            if (state.stageTime(actor, node, scope, 0) == null) {
                state.markStageDone(actor, node, scope, 0, new GuideState.Time(0, at));
            }
        }
        for (Map.Entry<String, Integer> e : from.taken.entrySet()) {
            for (int rank = 1; rank < e.getValue(); rank++) {
                if (state.stageTime(actor, e.getKey(), scope, rank) == null) {
                    state.setStageTime(actor, e.getKey(), scope, rank, new GuideState.StepTime(0, 0));
                }
            }
        }
        for (Map.Entry<String, Double> e : from.xp.entrySet()) {
            ValueDecl decl = ProgressData.guideRules().declaration(e.getKey());
            if (decl != null && decl.isPoints()) {
                state.setLevelAndExperience(actor, e.getKey(), scope,
                        from.level.getOrDefault(e.getKey(), 0), e.getValue());
            } else {
                state.setValue(actor, e.getKey(), scope, e.getValue());
            }
        }
        for (Map.Entry<String, Integer> e : from.spent.entrySet()) {
            state.addSpent(actor, e.getKey(), scope, e.getValue());
        }
        for (Map.Entry<String, Integer> e : from.bonus.entrySet()) {
            state.addBonus(actor, e.getKey(), scope, e.getValue());
        }
        for (Map.Entry<String, Integer> e : from.exchange.entrySet()) {
            for (int i = 0; i < e.getValue(); i++) {
                state.incrementExchange(actor, e.getKey(), scope);
            }
        }
        from.repeats.forEach((k, v) -> state.setRepeats(actor, k, scope, v));
        from.cooldown.forEach((k, v) -> state.setCooldown(actor, k, scope, 0, v));
        from.resetAt.forEach((k, v) -> state.setResetAt(actor, k, scope, 0, v));
        if (team) {
            from.chapterOpen.forEach((k, v) -> state.setChapterOpen(actor, GuideState.Scope.TEAM, k, v));
            state.setBookLocked(actor, GuideState.Scope.TEAM, from.bookLocked());
        } else {
            state.setBookGiven(actor, GuideState.Scope.PLAYER, from.bookGiven());
            state.setRewardsBlocked(actor, GuideState.Scope.PLAYER, from.rewardsBlocked());
            from.pendingRewards.forEach((k, v) -> {
                String[] parts = split(k);
                if (parts != null) {
                    state.addPendingReward(actor, parts[0], scope, k, v);
                }
            });
            from.rewardRolls.forEach((k, v) -> state.setExtraText(actor, scope, k, v));
            from.pity.forEach((k, v) -> state.setExtraCount(actor, scope, k, v));
            state.setEmergencyReadyAt(actor, scope, from.emergencyReadyAt());
            state.setEmergencyWaitNotice(actor, scope, from.emergencyWaitNotice());
            state.stages(actor, scope).addAll(from.stages);
            state.teamStagesApplied(actor, scope).addAll(from.teamStagesApplied);
            state.recent(actor, scope).addAll(from.recent);
        }
        state.teamStages(actor, scope).addAll(from.teamStages);
        for (String reward : from.claimedRewards) {
            String[] parts = split(reward);
            if (parts != null) {
                state.claimReward(actor, parts[0], scope, reward);
            }
        }
        for (String id : from.claimed) {
            state.markClaimed(actor, id, scope, id);
        }
        for (String paid : from.paidSkillRewards) {
            String[] parts = split(paid);
            if (parts != null) {
                state.markPaidSkillReward(actor, parts[0], scope, paid);
            }
        }
    }

    /** Splits a v1 key into item, rank and reward/task index; a plain node key yields rank and index zero. */
    private static String[] split(String key) {
        String[] parts = key.split("#", -1);
        if (parts.length < 1 || parts.length > 3) {
            return null;
        }
        try {
            int rank = parts.length > 2 ? Integer.parseInt(parts[1]) : 0;
            int index = parts.length > 1 ? Integer.parseInt(parts[parts.length - 1]) : 0;
            return new String[]{parts[0], String.valueOf(rank), String.valueOf(index)};
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public static GuideProgressStore load(CompoundTag tag, HolderLookup.Provider registries) {
        GuideProgressStore store = new GuideProgressStore();
        JsonObject assembled = new JsonObject();
        JsonObject buckets = new JsonObject();
        CompoundTag saved = tag.getCompoundOrEmpty("buckets");
        for (String name : saved.keySet()) {
            if (!name.startsWith("bucket:")) {
                continue;
            }
            com.google.gson.JsonElement parsed = com.kuronami.guide.progress.JsonTags.fromTag(saved.get(name));
            if (!parsed.isJsonObject()) {
                throw new IllegalStateException("bucket " + name + " is not a record");
            }
            for (Map.Entry<String, com.google.gson.JsonElement> e : parsed.getAsJsonObject().entrySet()) {
                buckets.add(e.getKey(), e.getValue());
            }
        }
        assembled.add("buckets", buckets);
        assembled.add("owners", com.kuronami.guide.progress.JsonTags.fromTag(tag.get("owners")));
        if (tag.contains("state")) {
            // the old one-string record cannot be trusted to fit or to stay readable; keep it only as a marker
            throw new IllegalStateException("a single-string guide progress record is no longer supported");
        }
        store.state = GuideState.fromJson(assembled);
        return store;
    }

    /** Writes this store to its own file when dirty; driven by the server tick through SavedDataFiles. */
    public void flush(MinecraftServer server) {
        java.io.File file = SavedDataFiles.path(server, NAME).toFile();
        if (quarantine) {
            java.nio.file.Path aside = java.nio.file.Path.of(file.getAbsolutePath() + ".corrupt-"
                    + System.currentTimeMillis());
            try {
                if (file.exists()) {
                    java.nio.file.Files.move(file.toPath(), aside, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    Constants.LOG.error("Moved an unreadable guide progress save to {}", aside);
                }
            } catch (java.io.IOException ex) {
                Constants.LOG.error("Could not move the unreadable guide progress save aside: {}", ex.toString());
            }
            quarantine = false;
        }
        SavedDataFiles.saveAtomically(this, file, () -> write(new CompoundTag()));
    }

    public CompoundTag write(CompoundTag tag) {
        // one compound per bucket: a single writeUTF string capped at 65,535 bytes would fail the whole save
        // for a large book (2026-10-22 release review, carried over to the new store).
        JsonObject root = state.toJson();
        CompoundTag buckets = new CompoundTag();
        JsonObject all = root.getAsJsonObject("buckets");
        for (Map.Entry<String, com.google.gson.JsonElement> e : all.entrySet()) {
            JsonObject one = new JsonObject();
            one.add(e.getKey(), e.getValue());
            buckets.put("bucket:" + e.getKey(), com.kuronami.guide.progress.JsonTags.toTag(one));
        }
        tag.put("buckets", buckets);
        tag.put("owners", com.kuronami.guide.progress.JsonTags.toTag(root.get("owners")));
        return tag;
    }
}
