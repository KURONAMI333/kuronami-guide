package com.kuronami.questtree.server;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.state.GuideProgressMirror;
import com.kuronami.guide.state.GuideState;
import com.kuronami.questtree.Constants;
import com.kuronami.questtree.data.SavedDataFiles;
import com.kuronami.questtree.progress.PlayerProgress;
import com.kuronami.questtree.progress.RewardIndexRemap;
import com.kuronami.questtree.progress.TeamProgress;
import com.kuronami.questtree.progress.TeamStoreData;
import com.kuronami.questtree.team.TeamResolver;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The progress record for stage 1c-2 (STAGE1C2_DESIGN §2). The authoritative state is a {@link GuideState} written as
 * its own JSON inside the NBT string {@code state}; the new file name keeps it clear of the old v1 {@code .dat},
 * which is neither read nor removed. A v1 working mirror is kept beside it in {@code v1_mirror} so the unchanged
 * engine can finish its work before partition D; {@link #sync()} projects that mirror into GuideState before any
 * save or client send. Team membership is resolved with {@link TeamResolver} and folded through
 * {@link GuideState#changedTeam(String, String, Set)}.
 */
public final class GuideProgressStore extends SavedData {

    private static final String NAME = "kuronami_guide_state";
    private static final Gson GSON = new Gson();
    private static volatile MinecraftServer currentServer;

    private GuideState state = new GuideState();
    private TeamStoreData mirror = new TeamStoreData();

    public GuideProgressStore() {
    }

    /** The running server, for the game-side condition port; set whenever this store is resolved. */
    public static MinecraftServer current() {
        return currentServer;
    }

    public static GuideProgressStore get(MinecraftServer server) {
        currentServer = server;
        return SavedDataFiles.get(server, NAME, GuideProgressStore::load, GuideProgressStore::new);
    }

    /** The authoritative new-state record, kept current by {@link #sync()}. */
    public GuideState state() {
        return state;
    }

    public TeamStoreData mirror() {
        return mirror;
    }

    /** Projects the v1 working record into GuideState. Safe to call repeatedly. */
    public void sync() {
        GuideProgressMirror.sync(state, mirror);
    }

    public GuideState.Actor actor(MinecraftServer server, UUID player) {
        UUID team = TeamResolver.teamId(server, player);
        return new GuideState.Actor(player.toString(), team.toString(), GuideProgressMirror.WORLD_ID);
    }

    /** The same v1 view the engine used before, with team changes folded in both records. */
    public PlayerProgress view(MinecraftServer server, UUID player) {
        UUID teamId = TeamResolver.teamId(server, player);
        if (mirror.changedTeam(player, teamId, GuideProgressStore::settledTeamRewards)) {
            setDirty();
        }
        if (state.changedTeam(player.toString(), teamId.toString(), settledStrings(player, teamId))) {
            setDirty();
        }
        return mirror.team(teamId).view(player);
    }

    public PlayerProgress viewReadOnly(MinecraftServer server, UUID player) {
        return mirror.team(TeamResolver.teamId(server, player)).view(player);
    }

    public TeamProgress team(UUID id) {
        return mirror.team(id);
    }

    public UUID teamIdOf(UUID player) {
        return mirror.teamOf(player);
    }

    public UUID settleLeave(UUID player) {
        UUID old = mirror.teamOf(player);
        if (mirror.changedTeam(player, player, GuideProgressStore::settledTeamRewards)) {
            state.changedTeam(player.toString(), player.toString(), Set.of());
            setDirty();
            return old;
        }
        return null;
    }

    public void migratePaidSkillRewards(com.kuronami.questtree.data.ProgressModel model) {
        if (mirror.migratePaidSkillRewards(model)) {
            setDirty();
        }
    }

    public boolean migratePersonalNodes(Set<String> current, boolean modelEmpty) {
        if (mirror.migratePersonalNodes(current, modelEmpty)) {
            setDirty();
            return true;
        }
        return false;
    }

    public boolean remapRewardIndices(Map<String, Map<Integer, Integer>> remaps) {
        if (remaps.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (TeamProgress team : mirror.teams.values()) {
            changed |= RewardIndexRemap.applyTo(team.shared.claimedRewards, remaps);
            changed |= remapPending(team.shared, remaps);
            changed |= RewardIndexRemap.applyTo(team.teamClaimedRewards, remaps);
            changed |= RewardIndexRemap.applyTo(team.paidSkillRewards, remaps);
            for (var part : team.players.values()) {
                changed |= RewardIndexRemap.applyTo(part.claimedRewards, remaps);
                changed |= remapPending(part, remaps);
            }
        }
        if (changed) {
            setDirty();
        }
        return changed;
    }

    private static boolean remapPending(PlayerProgress p, Map<String, Map<Integer, Integer>> remaps) {
        boolean changed = remapKeys(p.pendingRewards, remaps);
        changed |= remapKeys(p.rewardRolls, remaps);
        return changed;
    }

    private static boolean remapPending(com.kuronami.questtree.progress.PlayerPart part,
                                        Map<String, Map<Integer, Integer>> remaps) {
        boolean changed = remapKeys(part.pendingRewards, remaps);
        changed |= remapKeys(part.rewardRolls, remaps);
        return changed;
    }

    private static <V> boolean remapKeys(Map<String, V> map, Map<String, Map<Integer, Integer>> remaps) {
        if (map.isEmpty()) {
            return false;
        }
        Map<String, V> moved = new java.util.LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<String, V> e : map.entrySet()) {
            String key = RewardIndexRemap.apply(e.getKey(), remaps);
            if (key == null) {
                changed = true;
                continue;
            }
            changed |= !key.equals(e.getKey());
            moved.put(key, e.getValue());
        }
        if (changed) {
            map.clear();
            map.putAll(moved);
        }
        return changed;
    }

    public TeamStoreData copyData() {
        return TeamStoreData.fromJson(mirror.toJson());
    }

    public void replaceData(TeamStoreData replacement) {
        mirror = replacement;
        state = new GuideState();
        setDirty();
    }

    /** Team rewards of completed nodes, kept as claimed by a leaver's copy (FTBQ mergeClaimedRewards). */
    private static Set<String> settledTeamRewards(TeamProgress team, UUID player) {
        var nodes = ProgressService.rules().model().nodes;
        Set<String> out = new java.util.HashSet<>();
        for (String key : team.completedFor(player)) {
            var n = nodes.get(key);
            if (n == null) {
                continue;
            }
            for (int i = 0; i < n.rewards.size(); i++) {
                if (ProgressService.fileSettings().team(n.rewards.get(i))) {
                    out.add(key + "#" + i);
                }
            }
        }
        return out;
    }

    private static Set<String> settledStrings(UUID player, UUID teamId) {
        return Set.of();
    }

    public static GuideProgressStore load(CompoundTag tag, HolderLookup.Provider registries) {
        GuideProgressStore store = new GuideProgressStore();
        try {
            String saved = tag.getString("state");
            if (!saved.isEmpty()) {
                JsonObject json = JsonParser.parseString(saved).getAsJsonObject();
                store.state = GuideState.fromJson(json);
            }
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not read the guide progress state: {}", ex.toString());
        }
        try {
            String saved = tag.getString("v1_mirror");
            if (!saved.isEmpty()) {
                JsonObject json = JsonParser.parseString(saved).getAsJsonObject();
                store.mirror = TeamStoreData.fromJson(json);
            }
        } catch (RuntimeException ex) {
            Constants.LOG.error("Could not read the v1 progress mirror: {}", ex.toString());
        }
        store.sync();
        return store;
    }

    @Override
    public void save(File file, HolderLookup.Provider registries) {
        SavedDataFiles.saveAtomically(this, file, registries);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        sync();
        tag.putString("state", GSON.toJson(state.toJson()));
        tag.putString("v1_mirror", GSON.toJson(mirror.toJson()));
        return tag;
    }
}
