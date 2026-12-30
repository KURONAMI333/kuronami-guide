package com.kuronami.guide.server;


import net.minecraft.server.permissions.Permissions;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Features;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;
import com.kuronami.guide.data.Stage;
import com.kuronami.guide.state.GuideOps;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.state.GuideTaskIndex;
import com.kuronami.guide.state.GuideViewPayload;
import com.kuronami.guide.Constants;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.GuideTaskType;
import com.kuronami.guide.block.DetectorTarget;
import com.kuronami.guide.config.ServerConfig;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.item.ModItems;
import com.kuronami.guide.network.ActionPayload;
import com.kuronami.guide.network.ProgressPayload;
import com.kuronami.guide.network.ProgressPayloadFit;
import com.kuronami.guide.platform.Services;
import com.kuronami.guide.progress.BlockTaskRules;
import com.kuronami.guide.progress.BuildTaskRules;
import com.kuronami.guide.progress.HintLimits;
import com.kuronami.guide.progress.ItemRequirement;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressJson;
import com.kuronami.guide.progress.PackNumbers;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.progress.ProgressRules.State;
import com.kuronami.guide.progress.ScreenCompletion;
import com.kuronami.guide.team.TeamResolver;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server side of progression: detects task progress, completes nodes, hands out rewards and sends each player their
 * progress. Loader modules forward ticks, kills, block breaks and screen actions here.
 * <p>
 * Detection follows IMPLEMENTATION.md: items every 10 ticks (FTB Quests players complained about the slow scan),
 * positions/advancements/stats every 20 ticks, kills from the death event, everything else from screen actions.
 */
public final class ProgressService {

    private static ProgressRules rules = new ProgressRules(ProgressModel.of(new JsonObject()));
    /** The file settings of the current bundle (lock text, team/auto defaults, detector delay). */
    private static com.kuronami.guide.data.FileSettings fileSettings = com.kuronami.guide.data.FileSettings.EMPTY;
    private static ProgressModel rulesFor;
    /** Events collected during a tick, sent with the next progress packet. */
    private static final Map<UUID, List<String>> PENDING = new HashMap<>();
    /** true = send this tick; false = only experience changed, sent at most every 10 ticks (mining gives XP per block). */
    private static final Map<UUID, Boolean> DIRTY = new HashMap<>();
    /** Bumped when a player's progress changes, so the restriction check knows its cached equipment answer is stale. */
    private static final Map<UUID, Long> REVISIONS = new HashMap<>();
    /**
     * The revision and world day each player's last full recheck ran at (2026-12-09 review A3): a recheck with
     * neither changed would only re-walk the catalog and find nothing new, so it is skipped. Anything that moves a
     * task or marks a player dirty bumps the revision, and a new day can end a round on its own, hence both keys.
     */
    private static final Map<UUID, long[]> RECHECKED_AT = new HashMap<>();
    /** Pack Stages answers within one tick, player → stage → has: conditions ask per node, the answer is the same. */
    private static final Map<UUID, Map<String, Boolean>> STAGE_MEMO = new HashMap<>();
    private static final Map<UUID, Integer> STAGE_MEMO_TICK = new HashMap<>();
    /** Observation tasks being watched right now: player → {@code <node key>#<task index>} → consecutive ticks. */
    private static final Map<UUID, Map<String, Integer>> OBSERVED = new HashMap<>();
    /** Player progress already migrated for one loaded data model, so a save is not folded into its pool twice. */
    /** Barrier answers for a few ticks, so walking against one does not rerun progress and team resolution every collision. */
    private static final com.kuronami.guide.progress.BarrierCache<Boolean> BARRIERS =
            new com.kuronami.guide.progress.BarrierCache<>(4, 8);
    /** Addon task types that already threw: a task is scanned every tick, so log one line per type, not per tick. */
    private static final Set<String> FAILED_ADDON_TASKS = new java.util.HashSet<>();
    /** Players already told that their restriction hints were trimmed; one line per session, not per send. */
    private static final Set<UUID> HINT_TRUNCATION_LOGGED = new java.util.HashSet<>();
    /** Players already told that their book was too large to send; cleared once a send succeeds. */
    private static final Set<UUID> TOO_LARGE_LOGGED = new java.util.HashSet<>();
    /** Players already told that their recent list was trimmed to fit the packet; one line per session. */
    private static final Set<UUID> RECENT_TRIM_LOGGED = new java.util.HashSet<>();
    /**
     * Tick of the last oversize send. A book that only grows can never fit, so retrying every 10 ticks would
     * recompress the whole thing forever; the next attempt waits {@link #TOO_LARGE_RETRY_TICKS}.
     */
    private static final Map<UUID, Integer> TOO_LARGE_AT = new HashMap<>();
    private static final int TOO_LARGE_RETRY_TICKS = 200;
    /** Addon condition types that already threw: conditions are judged on every flush, so one line per type. */
    /**
     * Screen owners whose insertion has not been rechecked yet. Hoppers can insert every tick, and one recheck of the
     * whole book plus one send to the team per inserted item is what the 2026-10-23 review flagged, so the work is
     * done once per tick in {@link #tickScreens}.
     */
    private static final Set<UUID> SCREEN_PENDING = new java.util.HashSet<>();
    /** Pack Stages names that its {@code has} command can carry as one argument; anything else is not looked up. */
    private static final java.util.regex.Pattern SAFE_STAGE =
            java.util.regex.Pattern.compile("[A-Za-z0-9_./:+-]+");

    private ProgressService() {
    }

    public static ProgressRules rules() {
        ProgressModel m = ProgressData.model();
        if (m != rulesFor) {
            rulesFor = m;
            ProgressRules.clearExchangeCurves();
            rules = new ProgressRules(m);
            fileSettings = com.kuronami.guide.data.FileSettings.of(ProgressData.settings());
        }
        return rules;
    }

    public static com.kuronami.guide.data.FileSettings fileSettings() {
        return fileSettings;
    }

    // ------------------------------------------------------------------ v2 state access

    private static GuideData guide() {
        return ProgressData.guide();
    }

    public static GuideState guideState(ServerPlayer player) {
        return GuideProgressStore.get(player.level().getServer()).state();
    }

    public static GuideState.Actor guideActor(ServerPlayer player) {
        return GuideProgressStore.get(player.level().getServer()).actor(player.level().getServer(), player.getUUID());
    }

    static GuideState.Time guideNow(ServerPlayer player) {
        return new GuideState.Time(player.level().getServer().getTickCount(), System.currentTimeMillis(),
                player.level().getOverworldClockTime());
    }

    static GuideOps guideOps() {
        return new GuideOps(guide(), ProgressData.guideRules());
    }

    /** Whether a reward type is already paid by the completed stage's value/points handling in GuideOps. */
    static boolean opsPaid(ProgressModel.Node n, JsonObject reward) {
        if (n == null || guide().item(n.key) == null) {
            return false;
        }
        String type = type(reward);
        return type.equals("value") || type.endsWith(":points") || type.equals("points");
    }

    /** The v2 gate for a task entry: chapter unlock, book lock and the stage's own opens/conditions. */
    private static boolean guideTaskAllowed(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int index) {
        Item item = guide().item(n.key);
        if (item == null) {
            return true;
        }
        GuideRules rules = ProgressData.guideRules();
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        com.kuronami.guide.data.Chapter chapter = guide().chapters().get(item.chapterId());
        if ((chapter != null && !rules.chapterUnlocked(state, actor, chapter))
                || state.bookLocked(actor, GuideState.Scope.TEAM)) {
            return false;
        }
        GuideRules.View view = rules.view(state, actor, guideNow(player), item);
        if (view.state() == GuideRules.State.LOCKED || view.state() == GuideRules.State.EXCLUDED
                || view.state() == GuideRules.State.DONE) {
            return false;
        }
        Stage stage = item.stages().get(view.stageIndex());
        return index < stage.tasks().size() && rules.taskOpen(state, actor, item, view.stageIndex(), index);
    }

    /** Pays one held-back value/points reward after its gate and the reward block have been lifted. */
    public static boolean guidePayReward(ServerPlayer player, String itemKey, JsonObject reward, int stage, int index) {
        return guideOps().payPendingReward(guideState(player), guideActor(player), itemKey, reward,
                new java.util.Random(), guideNow(player), stage, index);
    }

    /** The game-side gate a v2 pay-out still has to pass; GuideOps turns a false answer into a debt. */
    private static java.util.function.Predicate<JsonObject> guideConditions(ServerPlayer player, PlayerProgress p,
                                                                            ProgressModel.Node n) {
        return rw -> !Rewards.blocked(p, rw) && conditionsMet(player, p, n, rw, false);
    }

    /** The game side only hands out the pay-out; GuideOps keeps the mark and the debt in one place. */
    private static boolean payV2(ServerPlayer player, PlayerProgress p, GuideOps ops, GuideState state,
                                 GuideState.Actor actor, GuideOps.PayOut payout, int choice) {
        ProgressModel.Node n = rules().model().nodes.get(payout.itemKey());
        boolean paid = n != null && Rewards.give(player, p, n, payout.reward(), choice, payout.key());
        ops.settle(state, actor, payout, paid);
        return paid;
    }

    /** Pays the v2 debts that a block lift or a login made payable. */
    public static void guidePayPending(ServerPlayer player) {
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        GuideState.Time now = guideNow(player);
        PlayerProgress p = progress(player);
        boolean changed = false;
        java.util.Set<String> claimed = new java.util.LinkedHashSet<>();
        for (GuideOps.PayOut payout : ops.pendingPayables(state, actor, now, false, rw -> true)) {
            ProgressModel.Node n = rules().model().nodes.get(payout.itemKey());
            if (n == null || Rewards.blocked(p, payout.reward())
                    || !conditionsMet(player, p, n, payout.reward(), false)) {
                continue;
            }
            if (GuideRules.hasClaim(payout.reward())) {
                if (payV2(player, p, ops, state, actor, payout, -1)) {
                    claimed.add(payout.itemKey());
                }
            } else {
                ops.payPendingReward(state, actor, payout.itemKey(), payout.reward(),
                        new java.util.Random(), now, payout.stage(), payout.index());
            }
            changed = true;
        }
        for (String key : claimed) {
            // a paid debt may be the last reward of its stage, so the claim that was held back now finishes
            ProgressModel.Node n = rules().model().nodes.get(key);
            if (n != null) {
                finishClaim(player, p, n);
            }
        }
        if (changed) {
            GuideProgressStore.get(player.level().getServer()).setDirty();
        }
    }

    /** Admin command entry: an absolute task write and an explicit force both go through GuideOps. */
    public static void setGuideTask(ServerPlayer player, String itemKey, int task, long value) {
        guideOps().setTask(guideState(player), guideActor(player), itemKey, 0, task, value);
    }

    /** Takes a skill node through GuideOps, so its stage rewards and cost follow the v2 rules. */
    public static boolean guideTake(ServerPlayer player, String itemKey) {
        return guideOps().take(guideState(player), guideActor(player), guideNow(player), itemKey,
                new java.util.Random());
    }

    /** The screen's enabled state for a v2 chapter's respec button, decided from the same plan as the command. */
    public static boolean guideRespecAllowed(ServerPlayer player, String chapterId) {
        com.kuronami.guide.data.Chapter chapter = guide().chapters().get(chapterId);
        if (chapter == null) {
            return false;
        }
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        String value = GuideRules.chapterValueName(chapter);
        for (Item item : chapter.items().values()) {
            if (ops.respecPlan(state, actor, item.key(), value, true).allowed()) {
                return true;
            }
        }
        return false;
    }

    /** Refunds every taken item of a v2 chapter through GuideOps, with the screen's fee charged once. */
    public static boolean guideRespec(ServerPlayer player, String chapterId, boolean charge) {
        com.kuronami.guide.data.Chapter chapter = guide().chapters().get(chapterId);
        if (chapter == null) {
            return false;
        }
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        String value = GuideRules.chapterValueName(chapter);
        boolean changed = false;
        boolean charged = false;
        for (Item item : chapter.items().values()) {
            if (!ops.respecPlan(state, actor, item.key(), value, charge && !charged).allowed()) {
                continue;
            }
            int taken = ops.takenStages(state, actor, item);
            if (taken == 0) {
                continue;
            }
            if (ops.respec(state, actor, item.key(), value, charge && !charged)) {
                revokeGuideSkill(player, item, taken);
                changed = true;
                charged = true;
            }
        }
        if (changed) {
            GuideProgressStore.get(player.level().getServer()).setDirty();
        }
        return changed;
    }

    /** An admin reset of one v2 item: the skill's effects are taken back first, then GuideOps refunds (v1 order). */
    public static boolean guideResetNode(ServerPlayer player, String itemKey) {
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        com.kuronami.guide.data.Item item = guide().item(itemKey);
        if (item == null) {
            return false;
        }
        int taken = ops.takenStages(state, actor, item);
        // v1 takes the skill back while the paid record still says which rewards to undo; the reset clears it
        if (taken > 0) {
            revokeGuideSkill(player, item, taken);
        }
        boolean changed = ops.resetItem(state, actor, itemKey);
        if (changed) {
            GuideProgressStore.get(player.level().getServer()).setDirty();
        }
        return changed;
    }

    /** Pufferfish's erase_on_death for v2 values: only pools that ask for it lose their progress. */
    public static boolean guideEraseOnDeath(ServerPlayer player, String chapterId) {
        com.kuronami.guide.data.Chapter chapter = guide().chapters().get(chapterId);
        if (chapter == null) {
            return false;
        }
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        String own = GuideRules.chapterValueName(chapter);
        boolean changed = false;
        for (com.kuronami.guide.data.Book book : guide().books().values()) {
            for (String name : book.values().keySet()) {
                if (name.equals(own)) {
                    changed |= ops.resetOnDeath(state, actor, name);
                }
            }
        }
        for (Item item : chapter.items().values()) {
            int taken = ops.takenStages(state, actor, item);
            // v1 refunds before it takes the skill's effects back, so the scoreboard still sees the old ranks
            changed |= ops.refundItem(state, actor, item, true);
            if (taken > 0) {
                revokeGuideSkill(player, item, taken);
            }
        }
        if (changed) {
            GuideProgressStore.get(player.level().getServer()).setDirty();
        }
        return changed;
    }

    /** Takes back the attributes, tags and lock commands a v2 skill gave, without touching the point ledger twice. */
    private static void revokeGuideSkill(ServerPlayer player, Item item, int taken) {
        ProgressModel.Node n = rules().model().nodes.get(item.key());
        if (n == null) {
            return;
        }
        Rewards.revokeGuideEffects(player, n, taken, progress(player).paidSkillRewards);
    }

    /** Experience from game events goes through GuideOps, including the nothing-left rule for a point chapter. */
    public static int guideAddExperience(ServerPlayer player, String chapterId, double amount) {
        com.kuronami.guide.data.Chapter chapter = guide().chapters().get(chapterId);
        String name = chapter == null ? chapterId : GuideRules.chapterValueName(chapter);
        return guideOps().addExperience(guideState(player), guideActor(player), name, amount, guideNow(player));
    }

    /** Admin command entry for a chapter override; a repeated command must not re-run its reward commands. */
    public static boolean setGuideChapterOpen(ServerPlayer player, String chapterId, boolean open) {
        return guideOps().setChapterOpen(guideState(player), guideActor(player), chapterId, open);
    }

    /** The sequential-task gate, taken from GuideRules when the node came from a v2 book. */
    private static boolean taskOpen(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int index) {
        return guideTaskAllowed(player, p, n, index) && rules().taskOpen(p, n, index);
    }

    /** Completes the current guide stage through GuideOps; force is only the admin's explicit override. */
    private static boolean completeGuide(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, boolean force) {
        Item item = guide().item(n.key);
        if (item == null) {
            return false;
        }
        GuideRules rules = ProgressData.guideRules();
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideState.Time now = guideNow(player);
        GuideOps ops = guideOps();
        GuideRules.View view = rules.view(state, actor, now, item);
        int stage = view.state() == GuideRules.State.DONE ? item.stages().size() - 1 : view.stageIndex();
        if (stage < 0 || stage >= item.stages().size() || (!force && view.state() != GuideRules.State.CLAIM)) {
            return false;
        }
        Stage current = item.stages().get(stage);
        // the round start clears a stage's time, so a completed stage is one whose completion count grew
        int completionsBefore = state.completions(actor, n.key, rules.itemScope(item));
        java.util.Random random = new java.util.Random();
        // a skill short of required_points is shown OPEN but refused here; only an admin override passes it
        java.util.List<GuideOps.PayOut> external = force
                ? ops.completeStage(state, actor, now, n.key, stage, random, true)
                : ops.completePlayerStage(state, actor, now, n.key, random);
        int completionsAfter = state.completions(actor, n.key, rules.itemScope(item));
        if (completionsAfter <= completionsBefore) {
            return false;
        }
        event(player, p, "complete", n.key, null, stage);
        // a personal value/points reward is owed to every member, as v1's team:false rewards are
        java.util.Map<String, ServerPlayer> byActor = new java.util.HashMap<>();
        java.util.List<GuideState.Actor> otherActors = new java.util.ArrayList<>();
        for (ServerPlayer member : TeamResolver.onlineMembers(player.level().getServer(), player.getUUID())) {
            if (!member.getUUID().equals(player.getUUID())) {
                GuideState.Actor memberActor = guideActor(member);
                otherActors.add(memberActor);
                byActor.put(memberActor.playerId(), member);
            }
        }
        for (int i = 0; i < current.rewards().size(); i++) {
            JsonObject rw = current.rewards().get(i);
            String type = ProgressService.type(rw);
            if (!opsPaid(n, rw)) {
                continue;
            }
            com.kuronami.guide.data.ValueDecl decl = rules.declaration(
                    "value".equals(type) ? str(rw, "value") : null);
            if (decl != null && decl.owner() == com.kuronami.guide.data.ValueDecl.Owner.PLAYER) {
                // each member's own game gate decides whether its share is paid or kept as a debt
                ops.payRewardToMembers(state, otherActors, n.key, rw, random, now, stage, i, member -> {
                    ServerPlayer owner = byActor.get(member.playerId());
                    if (owner == null) {
                        return reward -> false;
                    }
                    return guideConditions(owner, progress(owner), n);
                });
            }
        }
        if (stage > 0) {
            // A later stage has no node-wide claim click: GuideOps paid its value rewards and returns its external
            // rewards here, each with the index it holds in the stage, so two rewards with the same content keep
            // their own receipt and debt. A failed hand-out is owed, never quietly dropped (review's third pass). A
            // stage with no pay-out here already started its next round at completion; one that is still owed keeps
            // its claim and waits, and the debt's payment finishes the claim (guidePayPending -> finishClaim).
            for (GuideOps.PayOut payout : external) {
                payV2(player, p, ops, state, actor, payout, -1);
            }
            if (!external.isEmpty()) {
                ops.repeatAfterClaim(state, actor, n.key, stage, now,
                        ProgressRules.worldDay(player.level().getOverworldClockTime()));
            }
        } else {
            autoRewards(player, p, n);
        }
        GuideProgressStore.get(player.level().getServer()).setDirty();
        return true;
    }

    public static PlayerProgress progress(ServerPlayer player) {
        if (ServerPlayers.isFake(player)) {
            // a machine stand-in gets no record at all; the caller may read an empty progress and write nothing
            return new PlayerProgress();
        }
        // build the rule index before any view is made, so personal-node keys are current for the first joiner
        // after a data reload (2026-10-21 review)
        rules();
        // the store resolves the player's current team (solo = their UUID) and folds a join/leave in on the way
        GuideProgressStore store = GuideProgressStore.get(player.level().getServer());
        UUID before = store.teamIdOf(player.getUUID());
        UUID current = TeamResolver.teamId(player.level().getServer(), player.getUUID());
        PlayerProgress p = store.view(player.level().getServer(), player.getUUID());
        if (!before.equals(current)) {
            teamChanged(player.level().getServer(), player.getUUID(), before, current, Set.of());
        }
        return p;
    }

    /**
     * A player moved between teams (joined, left, was kicked, or FTB Teams changed under us). Everyone who shares
     * either team is marked for a send and has their attribute modifiers recomputed, because the shared skills changed
     * for them. {@code extra} adds players the resolver can no longer list (members of a disbanded party).
     */
    static void teamChanged(MinecraftServer server, UUID player, UUID oldTeam, UUID newTeam, java.util.Collection<UUID> extra) {
        Set<UUID> ids = new LinkedHashSet<>();
        ids.add(player);
        ids.addAll(extra);
        ids.addAll(TeamResolver.members(server, oldTeam));
        ids.addAll(TeamResolver.members(server, newTeam));
        for (UUID id : ids) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online == null) {
                continue;
            }
            DIRTY.put(id, true);
            REVISIONS.merge(id, 1L, Long::sum);
            Rewards.refreshAttributes(online, progress(online));
        }
        for (UUID id : ids) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null) {
                flush(online);
            }
        }
    }

    // ------------------------------------------------------------------ entry points

    /** Join or data reload: re-check everything and send the full state. */
    public static void onJoin(ServerPlayer player) {
        if (ServerPlayers.isFake(player)) {
            return;
        }
        // the client starts with no team: never skip the first view because a previous session had the same one
        TeamSync.forget(player.getUUID());
        PlayerProgress p = progress(player);
        Rewards.applyTeamStages(player, p);
        // drop every modifier first: ones left from a skill the team no longer has must not survive the login
        Rewards.refreshAttributes(player, p);
        recheck(player, p);
        if (!p.rewardsBlocked()) {
            // a block lifted while this player was offline is paid at their next login
            Rewards.payPending(player, p);
            guidePayPending(player);
        }
        giveBookOnce(player, p);
        // stages advanced while this player was offline may have granted them an item_stage criterion
        ProgressAdvancements.catchUp(player);
        markDirty(player);
        flush(player);
        // the join check runs before the player list has the player, so the party rows built now show them offline,
        // to themselves and to their teammates; send the views again once the login has finished
        net.minecraft.server.MinecraftServer server = player.level().getServer();
        server.execute(() -> TeamSync.broadcast(server));
    }

    /**
     * The first-join guide book (2026-10-20), once per player and only while the server config asks for it. A full
     * inventory drops it at the player rather than losing it; the flag is set either way so it is not given twice.
     */
    private static void giveBookOnce(ServerPlayer player, PlayerProgress p) {
        if (p.bookGiven() || !ServerConfig.giveBookOnFirstJoin() || ModItems.guideBook() == null) {
            return;
        }
        if (!shouldGiveStarterBook(guide().books().values(), !rules().model().chapters.isEmpty())) {
            return;
        }
        ItemStack book = new ItemStack(ModItems.guideBook());
        if (!player.getInventory().add(book)) {
            Drops.drop(player, book, false);
        }
        p.setBookGiven(true);
        GuideProgressStore.get(player.level().getServer()).setDirty();
        markDirty(player);
    }

    /**
     * Whether a pack wants its guide book handed out on first join: a pack without books only gets one once it has
     * chapters to show, and a pack with books only when one of them is a book the item can actually open.
     */
    static boolean shouldGiveStarterBook(Collection<Book> books, boolean hasChapters) {
        return StarterBookRule.shouldGive(books, hasChapters);
    }

    /**
     * Drops the guide book for a dead player when the server config asks for it (2026-10-22). Keep-inventory means
     * the player keeps the book, so dropping another one would leave them with two.
     */
    public static void onDeath(ServerPlayer player) {
        boolean keep = player.level().getGameRules().get(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY);
        if (!shouldGiveStarterBook(guide().books().values(), !rules().model().chapters.isEmpty())) {
            return;
        }
        if (!DeathRules.dropBook(ServerConfig.dropBookOnDeath(), keep, false) || ModItems.guideBook() == null) {
            return;
        }
        Drops.drop(player, new ItemStack(ModItems.guideBook()), true);
    }

    /** Respawning copies only base attribute values, so skill and quest attribute modifiers are put back. */
    public static void onRespawn(ServerPlayer player, boolean died) {
        PlayerProgress p = progress(player);
        Rewards.refreshAttributes(player, p);
        if (died) {
            for (ProgressModel.Chapter c : rules().model().chapters.values()) {
                if (!c.isSkills()) {
                    continue;
                }
                // "erase_on_death" (Pufferfish's Skills): the whole chapter starts over, skills and points included
                if (ProgressModel.boolOf(c.points, "erase_on_death")) {
                    PlayerCommands.eraseOnDeath(player, p, c);
                    GuideProgressStore.get(player.level().getServer()).setDirty();
                    markDirty(player);
                    continue;
                }
                // "reset_on_death": the experience towards the next level is lost (levels and points stay)
                String key = ProgressRules.key(c);
                if (ProgressModel.boolOf(c.points, "reset_on_death") && p.xp.getOrDefault(key, 0.0) > 0) {
                    p.xp.put(key, 0.0);
                    GuideProgressStore.get(player.level().getServer()).setDirty();
                    markDirty(player);
                }
            }
            recheck(player, p);
        }
    }

    public static void onPlayerTick(ServerPlayer player) {
        if (ServerPlayers.isFake(player)) {
            return;
        }
        long t = player.level().getServer().getTickCount();
        // "observation" counts consecutive ticks of looking at the target, so it is read every tick and only written
        // every 10 ticks (writing every tick would send a progress packet every tick)
        scanObservation(player, t % 10 == 0);
        if (t % 10 == 0) {
            PlayerProgress p = progress(player);
            scanItems(player, p);
            if (t % 20 == 0) {
                scanWorld(player, p);
            }
            recheck(player, p);
        }
        flush(player);
    }

    /** Runs every periodic check now (inventory, position, advancements, stats) and sends the result. */
    public static void checkNow(ServerPlayer player) {
        PlayerProgress p = progress(player);
        scanItems(player, p);
        scanObservation(player, true);
        scanWorld(player, p);
        recheck(player, p);
        flush(player);
    }

    public static void onKill(ServerPlayer player, Entity killed) {
        if (ServerPlayers.isFake(player)) {
            return;
        }
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            // FTB Quests' locked book stops progress, not just opening: TeamData.isLocked() gates bump/claim/submit
            return;
        }
        // Only kill tasks can move. The old loop walked every node before finding that out, and rechecked even for a
        // kill no task names (2026-10-22 release review).
        boolean changed = false;
        // which tasks may move is read before anything is bumped: one kill must not finish two sequential steps
        List<GuideTaskIndex.Ref> hits = guideRefs(player, "kill", (ref, t) ->
                conditionsMet(player, p, guideNode(ref), t, true) && entityMatches(player, t, killed));
        for (GuideTaskIndex.Ref hit : hits) {
            guideBump(player, hit, guideValue(player, hit) + 1);
            changed = true;
        }
        SkillExperience.onKill(player, p, killed);
        if (changed) {
            recheck(player, p);
        }
    }

    /**
     * Fires one named event for a player (STAGE4_API_DESIGN section 1): the event's accumulated counter grows in
     * its spec's owner scope, and the event tasks open for this player right now count the firing. Which tasks may
     * move is read before anything is written, so one firing cannot finish two sequential steps ({@link #onKill}'s
     * rule). A fake player, or a locked book, records nothing.
     *
     * @return whether the event was recorded
     */
    public static boolean guideEvent(ServerPlayer player, Identifier eventId, long amount) {
        if (player == null || eventId == null || ServerPlayers.isFake(player)) {
            return false;
        }
        if (amount <= 0) {
            Constants.LOG.debug("Event '{}' fired with amount {}; non-positive amounts are ignored", eventId, amount);
            return false;
        }
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            // FTB Quests' locked book stops progress, not just opening: a locked player fires nothing
            return false;
        }
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        double total = ProgressAccess.addEventValue(state, actor, eventId, amount);
        GuideProgressStore.get(player.level().getServer()).setDirty();
        var spec = GuideApi.eventSpec(eventId);
        List<GuideTaskIndex.Ref> refs = guideRefs(player, ProgressAccess.EVENT_TASK_TYPE, (ref, t) ->
                ProgressAccess.eventMatches(t, eventId) && conditionsMet(player, p, guideNode(ref), t, true));
        boolean changed = false;
        for (ProgressAccess.Planned planned : ProgressAccess.planEvent(ProgressData.guideRules(), state, actor,
                spec, total, amount, refs)) {
            guideBump(player, planned.ref(), planned.value());
            changed = true;
        }
        ProgressNotifier.fireProgress(new com.kuronami.guide.api.ProgressEvent(
                com.kuronami.guide.api.ProgressEvent.Kind.EVENT_COUNTED, player, null,
                ProgressAccess.eventValueId(eventId), -1));
        if (changed) {
            recheck(player, p);
        }
        return true;
    }

    /** A block was broken (survival or creative). Counts "break" tasks, capped at the target. */
    public static void onBlockBreak(ServerPlayer player, BlockState state) {
        if (ServerPlayers.isFake(player)) {
            return;
        }
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            return;
        }
        List<GuideTaskIndex.Ref> refs = guideRefs(player, "break", (ref, t) ->
                conditionsMet(player, p, guideNode(ref), t, true) && blockMatches(blockSpec(t), state));
        if (refs.isEmpty()) {
            return;
        }
        for (GuideTaskIndex.Ref ref : refs) {
            long target = GuideRules.target(ref.task());
            long had = guideValue(player, ref);
            if (had < target) {
                guideBump(player, ref, BlockTaskRules.next(had, target));
            }
        }
        if (!refs.isEmpty()) {
            recheck(player, p);
        }
    }

    /**
     * A player placed a block. Counts "place_block" tasks, capped at the target, and completes "build" tasks whose
     * layout now stands around the placed block. Only the placement itself is checked, never a tick scan.
     */
    public static void onBlockPlace(ServerPlayer player, BlockState state, BlockPos pos) {
        if (ServerPlayers.isFake(player)) {
            return;
        }
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            return;
        }
        List<GuideTaskIndex.Ref> placeRefs = guideRefs(player, "place_block", (ref, t) ->
                conditionsMet(player, p, guideNode(ref), t, true) && blockMatches(blockSpec(t), state));
        List<GuideTaskIndex.Ref> buildRefs = guideRefs(player, "build", (ref, t) ->
                conditionsMet(player, p, guideNode(ref), t, true)
                        && BuildTaskRules.matchesAnchor(t, idOf(state.getBlock()),
                        tag -> blockTagMatches("#" + tag, state.getBlock()))
                        && BuildTaskRules.matches(t, blockAt(player, pos)));
        for (GuideTaskIndex.Ref ref : placeRefs) {
            long target = GuideRules.target(ref.task());
            long had = guideValue(player, ref);
            if (had < target) {
                guideBump(player, ref, BlockTaskRules.next(had, target));
            }
        }
        for (GuideTaskIndex.Ref ref : buildRefs) {
            guideBump(player, ref, 1);
        }
        if (!placeRefs.isEmpty() || !buildRefs.isEmpty()) {
            recheck(player, p);
        }
    }

    /** The blocks around a placed block, for a "build" task's offsets. */
    private static BuildTaskRules.BlockAt blockAt(ServerPlayer player, BlockPos origin) {
        ServerLevel level = player.level();
        return new BuildTaskRules.BlockAt() {
            @Override
            public String id(int dx, int dy, int dz) {
                BlockState state = stateOrNull(dx, dy, dz);
                return state == null ? "" : idOf(state.getBlock());
            }

            @Override
            public boolean tag(int dx, int dy, int dz, String tag) {
                BlockState state = stateOrNull(dx, dy, dz);
                return state != null && blockTagMatches("#" + tag, state.getBlock());
            }

            /** An unloaded target is read as "not there", so one placement never loads chunks from the server tick. */
            private BlockState stateOrNull(int dx, int dy, int dz) {
                BlockPos at = origin.offset(dx, dy, dz);
                return level.hasChunkAt(at) ? level.getBlockState(at) : null;
            }
        };
    }

    private static String idOf(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    // ------------------------------------------------------------------ interaction tasks (2026-10-21)

    private static final Map<String, Optional<CompoundTag>> NBT_FILTERS = new HashMap<>();

    /** A crafted result was taken out of a crafting grid. Counts the result's size, so one recipe can finish "4 planks". */
    public static void onCraft(ServerPlayer player, ItemStack stack) {
        onCraft(player, stack, "");
    }

    /** A crafted result and the recipe that produced it (empty when the menu did not expose one). */
    public static void onCraft(ServerPlayer player, ItemStack stack, String recipe) {
        if (stack != null && !stack.isEmpty()) {
            interaction(player, "craft", stack, null, null, null, stack.getCount(), recipe);
        }
    }

    /** An item was used (food, potion, bucket, bow, ...). Counts the action once, not the stack size. */
    public static void onUseItem(ServerPlayer player, ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            interaction(player, "use_item", stack, null, null, null, 1, "");
        }
    }

    /** A block was right-clicked (placed against, opened, or used). */
    public static void onRightClickBlock(ServerPlayer player, BlockState state) {
        if (state != null) {
            interaction(player, "right_click_block", null, state, null, null, 1, "");
        }
    }

    /** A player interacted with an entity (right-click, including feeding and mounting). */
    public static void onInteractEntity(ServerPlayer player, Entity target) {
        if (target != null) {
            interaction(player, "interact_entity", null, null, target, null, 1, "");
        }
    }

    public static void onTame(ServerPlayer player, Entity target) {
        if (target != null) {
            interaction(player, "tame", null, null, target, null, 1, "");
        }
    }

    /** Two animals bred; vanilla's love cause (the player who fed one) gets the credit. */
    public static void onBreed(ServerLevel level, Animal first, Animal second) {
        ServerPlayer player = first.getLoveCause();
        if (player == null) {
            player = second.getLoveCause();
        }
        if (player != null) {
            interaction(player, "breed", null, null, first, second, 1, "");
        }
    }

    /** A player mounted an entity. */
    public static void onRide(ServerPlayer player, Entity vehicle) {
        if (vehicle != null) {
            interaction(player, "ride", null, null, vehicle, null, 1, "");
        }
    }

    /** An item entity was picked up. Counts the picked-up size. */
    public static void onPickup(ServerPlayer player, ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            interaction(player, "pickup", stack, null, null, null, stack.getCount(), "");
        }
    }

    /**
     * Counts one interaction task. {@code kind} is the concrete type (craft, use_item, ...); the generic
     * {@code interaction} type is included when its {@code action} matches. Every field is optional: an empty item,
     * block or entity matches any of them, as in the other task types.
     */
    private static void interaction(ServerPlayer player, String kind, ItemStack stack, BlockState state,
                                    Entity entity, Entity other, int amount, String recipe) {
        if (amount <= 0 || ServerPlayers.isFake(player)) {
            return;
        }
        if (progress(player).bookLocked()) {
            return;
        }
        PlayerProgress p = progress(player);
        java.util.function.BiPredicate<GuideTaskIndex.Ref, JsonObject> matches = (ref, t) -> {
            if (!conditionsMet(player, p, guideNode(ref), t, true)) {
                return false;
            }
            if (type(t).equals("item")) {
                return kind.equals("craft") && GuideRules.craftedOnly(t)
                        && !com.kuronami.guide.progress.ScreenRules.screenOnly(t)
                        && ItemRequirement.of(t).matches(stack, player.registryAccess());
            }
            String wanted = type(t).equals("interaction") ? interactionKind(t) : type(t);
            return kind.equals(wanted) && interactionMatches(player, t, kind, stack, state, entity, other, recipe);
        };
        List<GuideTaskIndex.Ref> hits = new ArrayList<>(guideRefs(player, kind, matches));
        hits.addAll(guideRefs(player, "interaction", matches));
        if (kind.equals("craft")) {
            // item tasks with only_from_crafting: the inventory scan skips them, so the craft itself counts
            hits.addAll(guideRefs(player, "item", matches));
        }
        if (hits.isEmpty()) {
            return;
        }
        for (GuideTaskIndex.Ref ref : hits) {
            long target = GuideRules.target(ref.task());
            long had = guideValue(player, ref);
            if (had < target) {
                guideBump(player, ref, Math.min(had + amount, target));
            }
        }
        recheck(player, p);
    }

    /**
     * The one gauge for conditions: a built-in kind is judged by {@link QuestConditions}, a kind it does not know is
     * looked up in {@link GuideApi}'s registry, and a kind in neither fails closed. Task and reward gates all
     * come through here.
     */
    public static boolean conditionsMet(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, JsonObject holder,
                                         boolean task) {
        return QuestConditions.allMet(holder, new Conditions(player, p),
                condition -> addonCondition(player, n, condition, task));
    }

    /**
     * The game-side answer for a condition the v2 rules hand back (§7-5). It reuses the same five built-ins as v1;
     * pack stages come from the game rather than this transient progress view, so no saved record is needed here.
     */
    public static boolean gameCondition(ServerPlayer player, JsonObject condition) {
        if (!QuestConditions.isBuiltIn(str(condition, "type"))) {
            // a kind the five built-ins do not answer belongs to the registry: the display/open route asks the
            // same table the task and reward gates ask, so a registered type means the same everywhere
            return ConditionGauge.met(player, null, -1, condition, false, null, tickOf(player));
        }
        return QuestConditions.met(condition, new Conditions(player, new PlayerProgress()));
    }

    private static boolean addonCondition(ServerPlayer player, ProgressModel.Node n, JsonObject condition, boolean task) {
        // neither a built-in kind nor a registered addon type: the gauge fails closed, as the validator warns
        return ConditionGauge.met(player, n == null ? null : itemIdOf(n.key),
                n == null ? -1 : guideStage(player, n.key), condition, task, null, tickOf(player));
    }

    /** The memo tick for condition reads; a playerless read (the pure tests) reads at tick 0. */
    private static int tickOf(ServerPlayer player) {
        return player == null || player.level().getServer() == null ? 0 : player.level().getServer().getTickCount();
    }

    /** The public id of an item key, or null when the key is not a resource location. */
    static Identifier itemIdOf(String itemKey) {
        return itemKey == null ? null : Identifier.tryParse(itemKey);
    }

    /** The stage an item is currently on for this player, or -1 when the item or its view has none. */
    static int guideStage(ServerPlayer player, String itemKey) {
        Item item = itemKey == null ? null : guide().item(itemKey);
        if (item == null) {
            return -1;
        }
        return ProgressData.guideRules().view(guideState(player), guideActor(player), guideNow(player), item)
                .stageIndex();
    }

    private record Conditions(ServerPlayer player, PlayerProgress progress) implements QuestConditions.Context {
        @Override
        public boolean hasStage(String stage) {
            return progress.stages.contains(stage) || progress.teamStages.contains(stage)
                    || ProgressService.hasStage(player, stage);
        }

        @Override
        public long score(String objective) {
            var obj = player.level().getScoreboard().getObjective(objective);
            return obj == null ? 0 : player.level().getScoreboard().getOrCreatePlayerScore(player, obj).get();
        }

        @Override
        public boolean hasItem(JsonObject condition) {
            if (!condition.has("item")) {
                return false;
            }
            ItemRequirement requirement = ItemRequirement.of(condition);
            long need = Math.max(1, condition.has("count") && condition.get("count").isJsonPrimitive()
                    ? condition.get("count").getAsLong() : 1);
            return countItems(player, requirement) >= need;
        }

        @Override
        public boolean advancementDone(String advancement, String criterion) {
            return ProgressService.advancementDone(player, advancement, criterion);
        }

        @Override
        public int partySize() {
            // the player counts even at login, before the player list has them (the join check runs there)
            java.util.Set<ServerPlayer> members = new java.util.LinkedHashSet<>(
                    TeamResolver.onlineMembers(player.level().getServer(), player.getUUID()));
            members.add(player);
            return members.size();
        }
    }

    private static String interactionKind(JsonObject t) {
        String action = str(t, "action");
        return action.isEmpty() ? str(t, "kind") : action;
    }

    private static boolean interactionMatches(ServerPlayer player, JsonObject t, String kind, ItemStack stack,
                                              BlockState state, Entity entity, Entity other, String recipe) {
        return switch (kind) {
            case "craft" -> {
                String wanted = str(t, "recipe");
                if (!wanted.isEmpty() && !wanted.equals(recipe)) {
                    yield false;
                }
                yield !t.has("item") || stack != null && ItemRequirement.of(t).matches(stack, player.registryAccess());
            }
            case "use_item", "pickup" -> !t.has("item") || stack != null && ItemRequirement.of(t).matches(stack, player.registryAccess());
            case "right_click_block" -> state != null && blockMatches(blockSpec(t), state);
            default -> {
                if (entity == null) {
                    yield false;
                }
                yield entityMatches(player, t, entity) || other != null && entityMatches(player, t, other);
            }
        };
    }

    /** A kill (or interaction) task's entity filters: type/tag, custom name, and an optional SNBT subset. */
    static boolean entityMatches(ServerPlayer player, JsonObject task, Entity entity) {
        String tag = str(task, "entity_tag");
        if (!tag.isEmpty()) {
            if (!entityTypeTagMatches(tag.startsWith("#") ? tag : "#" + tag, entity.getType())) {
                return false;
            }
        } else if (!entityMatches(str(task, "entity"), entity.getType())) {
            return false;
        }
        // FTB Quests writes the kill task's name filter as custom_name; an edited book may use the older name
        String name = str(task, "name");
        if (name.isEmpty()) {
            name = str(task, "custom_name");
        }
        if (!name.isEmpty()) {
            String actual = entity instanceof ServerPlayer other
                    ? other.getGameProfile().name()
                    : entity.getCustomName() == null ? "" : entity.getCustomName().getString();
            if (!name.equals(actual)) {
                return false;
            }
        }
        String nbt = str(task, "nbt");
        if (!nbt.isEmpty()) {
            Optional<CompoundTag> filter = NBT_FILTERS.computeIfAbsent(nbt, text -> {
                try {
                    return Optional.of(TagParser.parseCompoundFully(text));
                } catch (CommandSyntaxException e) {
                    return Optional.empty();
                }
            });
            var tagOut = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                    net.minecraft.util.ProblemReporter.DISCARDING, entity.level().registryAccess());
            entity.saveWithoutId(tagOut);
            if (filter.isEmpty() || !NbtUtils.compareNbt(filter.get(), tagOut.buildResult(), true)) {
                return false;
            }
        }
        return true;
    }

    public static void onAction(ServerPlayer player, ActionPayload a) {
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            // claim, claim_reward, exchange and submit all arrive here; FTB Quests refuses them while locked
            flush(player);
            return;
        }
        ProgressRules r = rules();
        ProgressModel.Node n = r.model().nodes.get(a.node());
        if (n != null && !ProgressRules.chapterUnlocked(p, n.chapter)) {
            flush(player);
            return;
        }
        boolean changed = false;
        switch (a.action()) {
            case "claim" -> {
                if (n != null) {
                    int before = claimMarks(p);
                    claim(player, p, n, a.index());
                    changed = claimMarks(p) != before;
                }
            }
            case "claim_reward" -> {
                if (n != null) {
                    int before = claimMarks(p);
                    claimOne(player, p, n, a.index(), a.choice());
                    changed = claimMarks(p) != before;
                }
            }
            // Emergency items do not touch quest progress, so the book does not need a re-check for them.
            case "emergency" -> emergency(player, p);
            case "claim_all", "claim_chapter" -> {
                // claim_chapter names a chapter in the node field: the header's button claims that chapter only
                // (2026-10-20); claim_all takes every chapter
                String only = a.action().equals("claim_chapter") ? a.node() : null;
                int before = claimMarks(p);
                for (ProgressModel.Node m : r.model().nodes.values()) {
                    if (r.state(p, m) == State.CLAIM && !m.chapter.isSkills() && !ProgressModel.excludedFromClaimAll(m)
                            && (only == null || m.chapter.id.equals(only))) {
                        claim(player, p, m, -1);
                    }
                }
                changed = claimMarks(p) != before;
            }
            case "take" -> {
                boolean taken = n != null && (ProgressData.guide().item(n.key) != null
                        ? guideTake(player, n.key) : r.take(p, n));
                if (taken) {
                    Rewards.giveSkill(player, p, n, p.taken.getOrDefault(n.key, 1) - 1);
                    event(player, p, "take", n.key);
                    changed = true;
                }
            }
            case "submit" -> {
                GuideTaskIndex.Ref ref = guideRef(player, a.node(), a.index());
                if (n != null && ref != null && validTask(n, a.index())
                        && conditionsMet(player, p, n, ref.task(), true)
                        && !com.kuronami.guide.progress.ScreenRules.screenOnly(ref.task())
                        && guideConsumes(ref)) {
                    long before = guideValue(player, ref);
                    submit(player, p, n, ref);
                    changed = guideValue(player, ref) != before;
                }
            }
            case "check" -> {
                GuideTaskIndex.Ref ref = guideRef(player, a.node(), a.index());
                if (n != null && ref != null && validTask(n, a.index())
                        && conditionsMet(player, p, n, ref.task(), true) && manual(ref.task())) {
                    JsonObject task = ref.task();
                    long max = GuideRules.target(task);
                    long current = guideValue(player, ref);
                    long next = com.kuronami.guide.progress.CustomTaskResult.buttonProgress(current, max);
                    if (type(task).equals("custom")) {
                        // FTB Quests' custom task is Java code registered by an addon: a listener may set the progress
                        // or complete it. Only with no listener for the task does the button itself make progress, as
                        // before; a listener that leaves it alone is still in charge (2026-10-20 review).
                        boolean listened = QuestEvents.hasListener(QuestEvents.taskKey(ref.itemKey(), ref.stage(), a.index()))
                                || QuestEvents.hasAnyListener();
                        var result = QuestEvents.fire(player, ref.itemKey(), ref.stage(), task, true, a.index(), current, max);
                        next = listened ? (result.handled() ? result.progress() : current) : next;
                    }
                    if (next != current) {
                        guideBump(player, ref, next);
                        changed = true;
                    }
                }
            }
            case "exchange" -> {
                // the skills screen's buy button: spend vanilla levels for one point (DATA_MODEL points.exchange)
                ProgressModel.Chapter c = r.model().chapters.get(a.node());
                if (c != null && !TeamResolver.isOwner(player.level().getServer(), player.getUUID())) {
                    refuseSharedAction(player);
                } else if (c != null) {
                    int before = p.exchange.getOrDefault(c.id, 0);
                    exchange(player, p, c);
                    changed = p.exchange.getOrDefault(c.id, 0) != before;
                }
            }
            case "respec" -> {
                // the skills screen's respec button: give back every point taken in the chapter, for points.respec.cost
                ProgressModel.Chapter c = r.model().chapters.get(a.node());
                if (c != null && (ProgressData.guide().chapters().containsKey(c.id)
                        ? !guideRespecAllowed(player, c.id) : !ProgressRules.respecAllowed(p, c))) {
                    // the chapter id rides in the node field, so the top-of-method guard never saw it: a client that
                    // skips the disabled button must still be refused (2026-10-22 release review)
                    return;
                }
                if (c != null && !TeamResolver.isOwner(player.level().getServer(), player.getUUID())) {
                    refuseSharedAction(player);
                } else if (c != null && PlayerCommands.respec(player, p, c, true)) {
                    GuideProgressStore.get(player.level().getServer()).setDirty();
                    markDirty(player);
                    changed = true;
                }
            }
            default -> Constants.LOG.debug("Unknown progression action {}", a.action());
        }
        // A no-op (nothing claimable, hand-in with no items, exchange without levels) used to re-check the whole book
        // and resend progress anyway; only a real change needs that (2026-10-22 release review).
        if (changed) {
            recheck(player, p);
        }
        flush(player);
    }

    /** A cheap count of claim bookkeeping, to tell whether a claim action actually paid something. */
    private static int claimMarks(PlayerProgress p) {
        return p.claimed.size() + p.claimedRewards.size() + p.teamClaimedRewards.size();
    }

    /**
     * Tells the player why a shared skill action did nothing. The server refuses a non-owner silently, which on a solo
     * world whose FTB Teams manager failed to load looks like a dead button and gives nothing to report (2026-10-22
     * review).
     */
    private static void refuseSharedAction(ServerPlayer player) {
        boolean known = !TeamResolver.managedByFtbTeams()
                || TeamResolver.teamOwner(player.level().getServer(), TeamResolver.teamId(player.level().getServer(), player.getUUID())) != null;
        Cues.notice(player, known
                ? "message.kuronami_guide.team_owner_only"
                : "message.kuronami_guide.owner_unknown", "team");
    }

    /**
     * One exchange purchase: the chapter's {@code points.exchange.xp_levels} vanilla levels become one point, up to
     * {@code level_limit} purchases (2026-10-20). Pufferfish's Skills computes a cost per exchange level; the data
     * model keeps a fixed cost, which is what packs write.
     */
    private static void exchange(ServerPlayer player, PlayerProgress p, ProgressModel.Chapter c) {
        // the limit is counted per pool key, and a locked chapter cannot be bought into: the action names a chapter,
        // so the node-level lock check at the top of onAction never saw it (2026-10-20 review)
        if (!ProgressRules.canExchange(p, c, player.experienceLevel)) {
            return;
        }
        player.giveExperienceLevels(-ProgressRules.exchangeCost(p, c));
        ProgressRules.applyExchange(p, c);
        GuideProgressStore.get(player.level().getServer()).setDirty();
        markDirty(player);
    }

    // ------------------------------------------------------------------ detection

    /** Tasks a click can move: FTB Quests' {@code checkmark}, and {@code custom} when it enables its button. */
    private static boolean manual(JsonObject task) {
        String type = type(task);
        return type.equals("checkmark") || type.equals("custom")
                && task.has("enable_button") && task.get("enable_button").getAsBoolean();
    }

    /** Whether the node's tasks may move now: visible, unlocked, not excluded, not done. */
    private static boolean working(ProgressRules r, PlayerProgress p, ProgressModel.Node n) {
        if (!ProgressRules.chapterUnlocked(p, n.chapter) || n.tasks.isEmpty() || p.completed.contains(n.key)) {
            return false;
        }
        State s = r.state(p, n);
        if (s == State.EXCLUDED) {
            return false;
        }
        return s != State.LOCKED;
    }

    private static void scanItems(ServerPlayer player, PlayerProgress p) {
        if (p.bookLocked()) {
            return;
        }
        Map<String, Long> held = new HashMap<>();
        // FTBQ counts what a member holds toward the team's value and only ever raises it (ItemTask.submitTask), so one
        // member with an empty bag cannot undo another's count. A solo player keeps the "what you hold now" rule.
        boolean team = TeamResolver.members(player.level().getServer(), TeamResolver.teamId(player.level().getServer(), player.getUUID())).size() > 1;
        // only these three kinds move from the bag: select them by type before any condition is judged
        // (2026-12-09 review A3), instead of judging every kind in the catalog and dropping most of them
        List<GuideTaskIndex.Ref> refs = guideRefsOfTypes(player, List.of("item", "fluid", "energy"), (ref, t) -> {
            if (guideConsumes(ref) || !conditionsMet(player, p, guideNode(ref), t, true)) {
                return false;
            }
            // only_from_crafting and task_screen_only: the bag must not move these, a craft or a screen does
            return !(type(t).equals("item") && (GuideRules.craftedOnly(t)
                    || com.kuronami.guide.progress.ScreenRules.screenOnly(t)));
        });
        for (GuideTaskIndex.Ref ref : refs) {
            JsonObject t = ref.task();
            String ty = type(t);
            if (!ty.equals("item") && !ty.equals("fluid") && !ty.equals("energy")) {
                continue;
            }
            String key = switch (ty) {
                case "item" -> "i:" + ItemRequirement.of(t).key();
                case "fluid" -> "f:" + fluidSpec(t);
                default -> "e";
            };
            long target = GuideRules.target(t);
            Long now = held.get(key);
            if (now == null) {
                now = switch (ty) {
                    case "fluid" -> inventoryFluid(player, fluidSpec(t));
                    case "energy" -> inventoryEnergy(player);
                    default -> (long) countItems(player, ItemRequirement.of(t));
                };
                held.put(key, now);
            }
            // the count is what you hold now: it goes down when items are crafted away, so it never looks as if
            // every log picked up added to it (2026-10-16, the player read a stuck 8/16 that way). Counting items
            // "obtained" instead was rejected: drops, chests, machines and reversible recipes all give ways to
            // inflate it that no one can foresee. Reaching the target once still finishes the task, like FTB Quests
            long had = guideValue(player, ref);
            long capped = Math.min(now, target);
            if (had < target && (team ? capped > had : capped != had)) {
                guideBump(player, ref, capped);
            }
        }
    }

    /**
     * Watches "observation" tasks: how many ticks in a row the player has kept the target under the crosshair. A miss
     * resets the run, like FTB Quests. Progress is written every 10 ticks ({@code persist}), and immediately once a
     * run reaches the target so the task finishes without the player having to look away.
     */
    private static void scanObservation(ServerPlayer player, boolean persist) {
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            return;
        }
        List<GuideTaskIndex.Ref> refs = guideRefs(player, "observation", (ref, t) -> true);
        if (refs.isEmpty()) {
            return;
        }
        for (GuideTaskIndex.Ref ref : refs) {
            JsonObject t = ref.task();
            boolean conditions = conditionsMet(player, p, guideNode(ref), t, true);
            if (!conditions) {
                continue;
            }
            long target = GuideRules.target(t);
            if (guideValue(player, ref) >= target) {
                continue;
            }
            String key = ref.itemKey() + "#" + ref.stage() + "#" + ref.index();
            Map<String, Integer> seen = OBSERVED.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
            int run = observing(player, t) ? Math.min(seen.getOrDefault(key, 0) + 1, (int) target) : 0;
            seen.put(key, run);
            if (persist || run >= target) {
                long before = guideValue(player, ref);
                if (ObservationWrite.writes(before, run, conditions)) {
                    // quiet write: a look that lasts a while would otherwise send a packet every tick
                    guideOps().setTask(guideState(player), guideActor(player), ref.itemKey(), ref.stage(), ref.index(), run);
                    GuideProgressStore.get(player.level().getServer()).setDirty();
                    markExperienceDirty(player);
                    ProgressModel.Node n = guideNode(ref);
                    if (ObservationWrite.announces(before, run, target, conditions) && n != null
                            && ref.index() < n.tasks.size()) {
                        ProgressNotifier.fireTask(player, itemIdOf(ref.itemKey()), ref.index());
                    }
                    if (ObservationWrite.rechecks(before, run, target, conditions)) {
                        recheck(player, p);
                    }
                }
            }
        }
    }

    private static GuideTaskIndex guideIndex;
    private static GuideData guideIndexData;

    /**
     * The tasks of one type that may move for this player now. The index comes from every stage of the guide data, not
     * from the stage-0-only v1 bundle, and is rebuilt only on a data reload.
     */
    private static List<GuideTaskIndex.Ref> guideRefs(ServerPlayer player, String type,
                                                       java.util.function.BiPredicate<GuideTaskIndex.Ref, JsonObject> match) {
        GuideData data = guide();
        if (guideIndex == null || guideIndexData != data) {
            guideIndex = new GuideTaskIndex(data);
            guideIndexData = data;
        }
        List<GuideTaskIndex.Ref> base = guideIndex.current(ProgressData.guideRules(), guideState(player),
                guideActor(player), guideNow(player), type, t -> true);
        List<GuideTaskIndex.Ref> out = new ArrayList<>();
        for (GuideTaskIndex.Ref ref : base) {
            if (match.test(ref, ref.task())) {
                out.add(ref);
            }
        }
        return out;
    }

    /** The loaded task index, rebuilt only on a data reload. */
    private static GuideTaskIndex guideIndex() {
        GuideData data = guide();
        if (guideIndex == null || guideIndexData != data) {
            guideIndex = new GuideTaskIndex(data);
            guideIndexData = data;
        }
        return guideIndex;
    }

    /**
     * The refs of only the named types that may move for this player now (2026-12-09 review A3): the periodic
     * scans select by type first, so conditions are judged only for kinds the scan can actually move.
     */
    private static List<GuideTaskIndex.Ref> guideRefsOfTypes(ServerPlayer player, java.util.Collection<String> types,
                                                             java.util.function.BiPredicate<GuideTaskIndex.Ref, JsonObject> match) {
        List<GuideTaskIndex.Ref> base = guideIndex().currentTypes(ProgressData.guideRules(), guideState(player),
                guideActor(player), guideNow(player), types, t -> true);
        List<GuideTaskIndex.Ref> out = new ArrayList<>();
        for (GuideTaskIndex.Ref ref : base) {
            if (match.test(ref, ref.task())) {
                out.add(ref);
            }
        }
        return out;
    }

    /** The v1 node of an item, for condition and event handlers that still take one. */
    private static ProgressModel.Node guideNode(GuideTaskIndex.Ref ref) {
        return rules().model().nodes.get(ref.itemKey());
    }

    /** A task of the item's current stage, for the actions that name a node and a task index. */
    private static GuideTaskIndex.Ref guideRef(ServerPlayer player, String key, int index) {
        Item item = guide().item(key);
        if (item == null) {
            return null;
        }
        GuideRules rules = ProgressData.guideRules();
        GuideRules.View view = rules.view(guideState(player), guideActor(player), guideNow(player), item);
        if (view.state() == GuideRules.State.DONE || view.state() == GuideRules.State.LOCKED
                || view.state() == GuideRules.State.EXCLUDED || view.stageIndex() >= item.stages().size()) {
            return null;
        }
        Stage stage = item.stages().get(view.stageIndex());
        return index < 0 || index >= stage.tasks().size()
                ? null : new GuideTaskIndex.Ref(key, view.stageIndex(), index, stage.tasks().get(index));
    }

    private static long guideValue(ServerPlayer player, GuideTaskIndex.Ref ref) {
        Item item = guide().item(ref.itemKey());
        return item == null ? 0
                : ProgressData.guideRules().task(guideState(player), guideActor(player), item, ref.stage(), ref.index());
    }

    /** Writes a task count into the ref's own stage, keeping the event-once rule of {@link #bump}. */
    private static void guideBump(ServerPlayer player, GuideTaskIndex.Ref ref, long value) {
        Item item = guide().item(ref.itemKey());
        if (item == null) {
            return;
        }
        long target = GuideRules.target(ref.task());
        long before = guideValue(player, ref);
        guideOps().setTask(guideState(player), guideActor(player), ref.itemKey(), ref.stage(), ref.index(), value);
        ProgressModel.Node n = guideNode(ref);
        if (before < target && value >= target && ref.index() < (n == null ? 0 : n.tasks.size())) {
            ProgressNotifier.fireTask(player, itemIdOf(ref.itemKey()), ref.index());
        }
        GuideProgressStore.get(player.level().getServer()).setDirty();
        markDirty(player);
    }

    /** Whether a ref's task takes the items (the v2 form of {@code ProgressRules.consumes}). */
    private static boolean guideConsumes(GuideTaskIndex.Ref ref) {
        Item item = guide().item(ref.itemKey());
        Stage stage = item == null || ref.stage() >= item.stages().size() ? null : item.stages().get(ref.stage());
        return ProgressData.guideRules().consumes(item, stage, ref.task());
    }

    /** Whether the player is looking at the task's target right now. */
    private static boolean observing(ServerPlayer player, JsonObject t) {
        String kind = str(t, "observe_type");
        String target = str(t, "target");
        if (target.isEmpty()) {
            return false;
        }
        if (kind.isEmpty()) {
            kind = "block";
        }
        return switch (kind) {
            case "block", "block_tag", "block_state" -> {
                double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
                HitResult hit = player.pick(reach, 1.0F, false);
                yield hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult b
                        && blockMatches(player, kind, target, player.level().getBlockState(b.getBlockPos()));
            }
            case "block_entity", "block_entity_type" -> {
                double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
                HitResult hit = player.pick(reach, 1.0F, false);
                if (hit.getType() != HitResult.Type.BLOCK || !(hit instanceof BlockHitResult b)) {
                    yield false;
                }
                var be = player.level().getBlockEntity(b.getBlockPos());
                if (be == null) {
                    yield false;
                }
                if (kind.equals("block_entity_type")) {
                    yield blockEntityTypeMatches(target, be);
                }
                // block_entity: a block at the looked-at position that holds contents, matched as id, tag or state;
                // an NBT tail on the target is FTB Quests' contents filter and is compared against the block
                // entity's saved NBT when one is written
                String spec = target;
                String nbtText = null;
                int brace = spec.indexOf('{');
                if (brace >= 0) {
                    nbtText = spec.substring(brace);
                    spec = spec.substring(0, brace);
                }
                String subKind = spec.startsWith("#") ? "block_tag" : spec.contains("[") ? "block_state" : "block";
                if (!blockMatches(player, subKind, spec, player.level().getBlockState(b.getBlockPos()))) {
                    yield false;
                }
                if (nbtText == null || nbtText.isBlank()) {
                    yield true;
                }
                java.util.Optional<CompoundTag> filter = NBT_FILTERS.computeIfAbsent(nbtText, text -> {
                    try {
                        return java.util.Optional.of(TagParser.parseCompoundFully(text));
                    } catch (CommandSyntaxException e) {
                        return java.util.Optional.empty();
                    }
                });
                yield filter.isPresent() && NbtUtils.compareNbt(filter.get(),
                        be.saveWithoutMetadata(player.level().registryAccess()), true);
            }
            case "entity_type", "entity_type_tag" -> {
                double reach = player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
                Vec3 eye = player.getEyePosition();
                // a wall in between hides the entity: stop the look where the first block is
                HitResult wall = player.pick(reach, 1.0F, false);
                if (wall.getType() == HitResult.Type.BLOCK) {
                    reach = Math.min(reach, wall.getLocation().distanceTo(eye));
                }
                Vec3 end = eye.add(player.getViewVector(1.0F).scale(reach));
                EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, new AABB(eye, end).inflate(1.0),
                        e -> !e.isSpectator() && e.isPickable(), reach * reach);
                if (hit == null) {
                    yield false;
                }
                EntityType<?> type = hit.getEntity().getType();
                yield kind.equals("entity_type_tag") ? entityTypeTagMatches(target, type) : entityMatches(target, type);
            }
            default -> false;
        };
    }

    private static void scanWorld(ServerPlayer player, PlayerProgress p) {
        ProgressRules r = rules();
        ServerLevel level = player.level();
        // a locked book stops progress, not the calendar: a daily/weekly round still ends while the book is locked,
        // and waiting for the first scan after an unlock would keep a finished round alive for that long (2026-10-27)
        boolean swept = guideOps().sweepResets(guideState(player),
                GuideRules.worldDay(level.getOverworldClockTime()));
        if (swept || r.sweepResets(p, r.model(), ProgressRules.worldDay(level.getOverworldClockTime()))) {
            GuideProgressStore.get(player.level().getServer()).setDirty();
            // a day or a week came, so a repeatable quest starts over: the client has to hear about it without
            // waiting for the player's next kill or pickup (2026-10-25)
            markDirty(player);
        }
        if (p.bookLocked()) {
            return;
        }
        BlockPos pos = player.blockPosition();
        // the kinds this scan reads itself, plus any kind an addon registered a handler for (asked through the
        // same default branch below); every other kind could only ever read as "no move here", so its conditions
        // are not judged on every pass (2026-12-09 review A3)
        java.util.Set<String> worldTypes = new java.util.LinkedHashSet<>(List.of("dimension", "biome", "structure",
                "location", "advancement", "stat", "stage", "reach_day", ProgressAccess.EVENT_TASK_TYPE));
        for (String candidate : guideIndex().types()) {
            if (GuideApi.taskType(candidate) != null) {
                worldTypes.add(candidate);
            }
        }
        List<GuideTaskIndex.Ref> refs = guideRefsOfTypes(player, worldTypes, (ref, t) ->
                conditionsMet(player, p, guideNode(ref), t, true));
        for (GuideTaskIndex.Ref ref : refs) {
            JsonObject t = ref.task();
            int i = ref.index();
            ProgressModel.Node n = guideNode(ref);
            long value = switch (type(t)) {
                case "dimension" -> level.dimension().identifier().toString().equals(str(t, "dimension")) ? 1 : 0;
                case "biome" -> biomeMatches(level, pos, str(t, "biome")) ? 1 : 0;
                case "structure" -> structureMatches(level, pos, str(t, "structure")) ? 1 : 0;
                case "location" -> inside(player, t) ? 1 : 0;
                case "advancement" -> advancementDone(player, str(t, "advancement"), str(t, "criterion")) ? 1 : 0;
                case "stat" -> stat(player, str(t, "stat"));
                case "stage" -> (p.stages.contains(str(t, "stage"))
                        || ProgressModel.boolOf(t, "team") && p.teamStages.contains(str(t, "stage"))
                        || hasStage(player, str(t, "stage"))) ? 1 : 0;
                case "reach_day" -> ProgressRules.dayReached(level.getOverworldClockTime(),
                        PackNumbers.savedLong(t.get("day"), 0)) ? 1 : 0;
                case ProgressAccess.EVENT_TASK_TYPE -> {
                    // a total task reads its accumulated counter, so one opened late catches up here; a live task
                    // moves only when the event fires (guideEvent)
                    Identifier ev = ProgressAccess.eventIdOf(t);
                    yield ev != null && ProgressAccess.modeOf(t, GuideApi.eventSpec(ev)) == com.kuronami.guide.api.EventSpec.Mode.TOTAL
                            ? (long) ProgressAccess.eventTotal(guideState(player), guideActor(player), ev) : -1;
                }
                default -> {
                    GuideTaskType addon = GuideApi.taskType(type(t));
                    if (addon == null) {
                        yield -1;
                    }
                    try {
                        yield addon.progress(new GuideTaskType.TaskContext(
                                player, itemIdOf(ref.itemKey()), ref.stage(), t, i,
                                guideValue(player, ref), GuideRules.target(t)));
                    } catch (RuntimeException | LinkageError ex) {
                        if (FAILED_ADDON_TASKS.add(type(t))) {
                            Constants.LOG.error("Task '{}' of {} failed: {}", type(t), ref.itemKey(), ex.toString());
                        }
                        yield -1;
                    }
                }
            };
            if (value < 0) {
                continue;
            }
            long now = Math.min(value, GuideRules.target(t));
            if (now > guideValue(player, ref)) {
                guideBump(player, ref, now);
            }
        }
    }

    /** Hands in items (or experience) for a task that consumes them, writing to the ref's own stage. */
    private static void submit(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, GuideTaskIndex.Ref ref) {
        JsonObject t = ref.task();
        long target = GuideRules.target(t);
        long have = guideValue(player, ref);
        if (have >= target) {
            return;
        }
        long missing = target - have;
        if (type(t).equals("item")) {
            ItemRequirement requirement = ItemRequirement.of(t);
            long taken = 0;
            var inv = player.getInventory();
            // main inventory and hotbar only: never take worn armour or the offhand item
            for (int s = 0; s < net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE && s < inv.getContainerSize() && taken < missing; s++) {
                ItemStack st = inv.getItem(s);
                if (!st.isEmpty() && requirement.matches(st, player.registryAccess())) {
                    int n2 = (int) Math.min(st.getCount(), missing - taken);
                    st.shrink(n2);
                    taken += n2;
                }
            }
            if (taken > 0) {
                guideBump(player, ref, have + taken);
                event(player, p, "submit", n.key);
            }
        } else if (type(t).equals("xp")) {
            boolean points = ProgressModel.boolOf(t, "points");
            // totalExperience is a running counter (not reduced by enchanting), so count the points the player has now
            long take = points ? Math.min(missing, currentPoints(player)) : Math.min(missing, player.experienceLevel);
            if (take > 0) {
                if (points) {
                    player.giveExperiencePoints((int) -take);
                } else {
                    player.giveExperienceLevels((int) -take);
                }
                guideBump(player, ref, have + take);
                event(player, p, "submit", n.key);
            }
        }
    }

    private static long currentPoints(ServerPlayer player) {
        long sum = 0;
        for (int lv = 0; lv < player.experienceLevel; lv++) {
            sum += lv >= 30 ? 112 + (lv - 30) * 9 : lv >= 15 ? 37 + (lv - 15) * 5 : 7 + lv * 2;
        }
        return sum + (long) (player.experienceProgress * player.getXpNeededForNextLevel());
    }

    /**
     * Writes a task's progress and announces the TASK event once it first reaches the target. Conditions are not
     * judged here: every caller has already judged them, and a hand-in has already taken the items by the time it
     * writes, so re-judging would drop the progress of a condition that names the item just handed over
     * (2026-10-22 review). The observation scan keeps its own guard in {@link ObservationWrite}.
     */
    private static void bump(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int i, long value) {
        long target = ProgressRules.target(n.tasks.get(i));
        if (TaskWrite.records(p, n, i, value, target)) {
            ProgressNotifier.fireTask(player, itemIdOf(n.key), i);
        }
        GuideProgressStore.get(player.level().getServer()).setDirty();
        markDirty(player);
    }

    /**
     * A task screen changed the owner's progress (2026-10-22): write it through the owner's current team, complete any
     * node the insertion finished, and send the change to everyone online in that team. If the owner is offline only
     * the save is marked dirty: completing with another member as the actor would pay the owner's rewards into that
     * member's inventory, and {@link #onJoin} rechecks the owner at their next login anyway (2026-10-23 review).
     */
    public static void screenChanged(MinecraftServer server, UUID owner) {
        GuideProgressStore.get(server).setDirty();
        SCREEN_PENDING.add(owner);
    }

    /**
     * Ends the tick for the screens that took items in it: one recheck and one send per owner, however many items
     * went in. A screen that finished nothing is still sent, because the numbers on the face come from the progress.
     */
    public static void tickScreens(MinecraftServer server) {
        if (SCREEN_PENDING.isEmpty()) {
            return;
        }
        List<UUID> owners = List.copyOf(SCREEN_PENDING);
        SCREEN_PENDING.clear();
        for (UUID owner : owners) {
            ServerPlayer actor = server.getPlayerList().getPlayer(owner);
            if (!ScreenCompletion.shouldCompleteNow(actor != null)) {
                continue;
            }
            PlayerProgress p = GuideProgressStore.get(server).view(server, owner);
            recheck(actor, p);
            markDirty(actor);
            flush(actor);
        }
    }

    /**
     * Completes every node whose tasks are done, repeatedly, because completing one can open the next (and nodes
     * without tasks complete as soon as they are open, like FTB Quests).
     */
    static void recheck(ServerPlayer player, PlayerProgress p) {
        // Nothing that moves progress has changed since the last full walk (and the day has not turned, which can
        // end a round on its own): walking the whole catalog again would find the same states (2026-12-09 review
        // A3). The stamp is taken before the walk, so a change made by the walk itself still re-runs next time.
        long revision = REVISIONS.getOrDefault(player.getUUID(), 0L);
        long day = ProgressRules.worldDay(player.level().getOverworldClockTime());
        long[] stamped = RECHECKED_AT.get(player.getUUID());
        if (stamped != null && stamped[0] == revision && stamped[1] == day) {
            return;
        }
        RECHECKED_AT.put(player.getUUID(), new long[]{revision, day});
        ProgressRules r = rules();
        boolean changed = true;
        int guard = 0;
        while (changed && guard++ < 64) {
            changed = false;
            for (ProgressModel.Node n : r.model().nodes.values()) {
                if (guide().item(n.key) != null) {
                    if (n.chapter.isSkills() && n.tasks.isEmpty()) {
                        continue;
                    }
                    // a reading page, and an FTB Quests item hidden until completion with nothing to do, must not
                    // finish on its own at login; the player opens the page or an admin completes it
                    if (ProgressData.guideRules().blocksAutoComplete(guide().item(n.key))) {
                        continue;
                    }
                    changed |= completeGuide(player, p, n, false);
                    continue;
                }
                if (n.chapter.isSkills() && n.tasks.isEmpty() || p.completed.contains(n.key)) {
                    continue;
                }
                State s = r.state(p, n);
                if (s == State.LOCKED || s == State.EXCLUDED || !r.unlocked(p, n)) {
                    continue;
                }
                if (r.tasksDone(p, n)) {
                    long doneAt = System.currentTimeMillis();
                    p.completed.add(n.key);
                    p.completedAt.put(n.key, doneAt);
                    event(player, p, "complete", n.key);
                    autoRewards(player, p, n);
                    // nothing to claim means no claim click: the completion itself starts the quest over
                    r.repeatAfterCompletion(p, n, doneAt, ProgressRules.worldDay(player.level().getOverworldClockTime()));
                    changed = true;
                }
            }
        }
        if (guard > 1) {
            GuideProgressStore.get(player.level().getServer()).setDirty();
        }
    }

    /**
     * Rewards marked {@code "auto": true} are handed out at completion, one by one since 2026-10-20; the quest stays
     * claimable while another (manual) reward waits.
     */
    static void autoRewards(ServerPlayer player, PlayerProgress p, ProgressModel.Node n) {
        if (n.rewards.isEmpty()) {
            return;
        }
        if (guide().item(n.key) != null) {
            // v2: GuideOps decides every mark and debt; the game side only hands out what it returns
            GuideState state = guideState(player);
            GuideOps ops = guideOps();
            GuideState.Time now = guideNow(player);
            int stage = ops.claimedStage(state, guideActor(player), n.key, now);
            boolean changed = false;
            for (ServerPlayer member : TeamResolver.onlineMembers(player.level().getServer(), player.getUUID())) {
                PlayerProgress mp = progress(member);
                GuideState.Actor memberActor = guideActor(member);
                for (GuideOps.PayOut payout : ops.claimables(state, memberActor, now, n.key, stage,
                        rw -> GuideOps.autoReward(rw) || fileSettings().auto(rw), guideConditions(member, mp, n))) {
                    if (payout.scope() == GuideState.Scope.TEAM
                            && !member.getUUID().equals(player.getUUID())) {
                        continue;
                    }
                    payV2(member, mp, ops, state, memberActor, payout, -1);
                    changed = true;
                }
            }
            if (changed) {
                GuideProgressStore.get(player.level().getServer()).setDirty();
            }
            finishClaim(player, p, n);
            return;
        }
        // FTBQ Reward.forceProgress: a non-team auto reward goes to every online member, a team reward only to the
        // player whose progress completed it. Offline members get nothing, as in FTBQ (no catch-up on login)
        String repeatKey = n.key;
        int repeatsBefore = p.repeats.getOrDefault(repeatKey, 0);
        List<PlayerProgress> others = new ArrayList<>();
        for (ServerPlayer member : TeamResolver.onlineMembers(player.level().getServer(), player.getUUID())) {
            if (member.getUUID().equals(player.getUUID())) {
                continue;
            }
            PlayerProgress pm = progress(member);
            giveAuto(member, pm, n, false);
            if (ProgressRules.allRewardsClaimed(pm, n, i -> !conditionsMet(member, pm, n, n.rewards.get(i), false))) {
                pm.claimed.add(n.key);
            }
            others.add(pm);
        }
        giveAuto(player, p, n, true);
        finishClaim(player, p, n);
        if (p.repeats.getOrDefault(repeatKey, 0) > repeatsBefore) {
            // the team's quest started over: the other members' marks for this round go with it
            for (PlayerProgress pm : others) {
                pm.claimed.remove(n.key);
                // also the other members' per-reward marks and table rolls, keeping the ones a pending table still
                // needs (2026-10-22 review)
                pm.clearRewardMarks(n.key);
            }
        }
    }

    private static void giveAuto(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, boolean actor) {
        if (p.bookLocked() || fileSettings().suppressAllAutoclaiming) {
            return;
        }
        for (int i = 0; i < n.rewards.size(); i++) {
            JsonObject rw = n.rewards.get(i);
            String key = n.key + "#" + i;
            if (!fileSettings().auto(rw) || p.rewardClaimed(key) || !conditionsMet(player, p, n, rw, false)) {
                continue;
            }
            if (fileSettings().team(rw) && !actor) {
                continue;
            }
            int rewardIndex = i;
            boolean blocked = Rewards.blocked(p, rw);
            if (com.kuronami.guide.progress.RewardLedger.claim(p, rw, n.key, rewardIndex,
                    com.kuronami.guide.progress.RewardLedger.QUEST_RANK, true, blocked,
                    () -> Rewards.give(player, p, n, rw, -1,
                            com.kuronami.guide.progress.RewardLedger.pendingKey(n.key, com.kuronami.guide.progress.RewardLedger.QUEST_RANK, rewardIndex)))) {
                GuideProgressStore.get(player.level().getServer()).setDirty();
            }
        }
    }

    /**
     * Takes every reward still waiting on a completed node (the claim button and "claim all"). A choice table without
     * its option claimed yet leaves the whole node waiting, as before per-reward claims existed.
     */
    private static void claim(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int choice) {
        if (guide().item(n.key) != null) {
            claimGuide(player, p, n, choice);
            return;
        }
        if (!p.completed.contains(n.key) || p.claimed.contains(n.key)) {
            return;
        }
        for (JsonObject rw : n.rewards) {
            if (Rewards.blocked(p, rw) && com.kuronami.guide.progress.RewardLedger.blockedChoice(true, rw)) {
                Cues.notice(player, "message.kuronami_guide.choice_blocked", "gift");
                return;
            }
            if (choiceMissing(rw, choice)) {
                return;
            }
        }
        for (int i = 0; i < n.rewards.size(); i++) {
            String key = n.key + "#" + i;
            JsonObject rw = n.rewards.get(i);
            if (p.rewardClaimed(key) || !conditionsMet(player, p, n, rw, false)) {
                continue;
            }
            int rewardIndex = i;
            boolean rewardPaid = com.kuronami.guide.progress.RewardLedger.claim(p, rw, n.key, rewardIndex,
                    com.kuronami.guide.progress.RewardLedger.QUEST_RANK, true, Rewards.blocked(p, rw),
                    () -> Rewards.give(player, p, n, rw, choice,
                            com.kuronami.guide.progress.RewardLedger.pendingKey(n.key, com.kuronami.guide.progress.RewardLedger.QUEST_RANK, rewardIndex)));
            if (rewardPaid) {
                event(player, p, "reward", n.key, String.valueOf(rewardIndex));
            }
        }
        GuideProgressStore.get(player.level().getServer()).setDirty();
        finishClaim(player, p, n);
    }

    /**
     * The v2 claim button: GuideOps names the stage whose click this is and keeps every mark and debt; the game side
     * only hands out what it returns. A reward that cannot be paid now becomes a debt instead of a lost click.
     */
    private static void claimGuide(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int choice) {
        com.kuronami.guide.data.Item item = guide().item(n.key);
        if (item == null) {
            return;
        }
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        GuideState.Time now = guideNow(player);
        int stage = ops.claimedStage(state, actor, n.key, now);
        if (stage < 0 || stage >= item.stages().size()) {
            return;
        }
        // RC6: v1's claim verified completed before paying; v2 must check stageTime so uncompleted stages don't pay
        if (state.stageTime(actor, n.key, ops.rules().itemScope(item), stage) == null) {
            return;
        }
        // a choice table without a stored pick cannot be paid later, so refuse the whole click as v1 does
        for (JsonObject rw : item.stages().get(stage).rewards()) {
            if (Rewards.blocked(p, rw) && ops.blockedChoice(rw, true)) {
                Cues.notice(player, "message.kuronami_guide.choice_blocked", "gift");
                return;
            }
            if (choiceMissing(rw, choice)) {
                return;
            }
        }
        for (GuideOps.PayOut payout : ops.claimables(state, actor, now, n.key, stage, null,
                guideConditions(player, p, n))) {
            if (payV2(player, p, ops, state, actor, payout, choice)) {
                event(player, p, "reward", n.key, String.valueOf(payout.index()));
            }
        }
        GuideProgressStore.get(player.level().getServer()).setDirty();
        finishClaim(player, p, n);
    }

    /** Takes one reward from the details sheet (FTB Quests' per-reward claim, 2026-10-20). */
    private static void claimOne(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int index, int choice) {
        if (guide().item(n.key) != null) {
            claimGuideOne(player, p, n, index, choice);
            return;
        }
        if (!p.completed.contains(n.key) || p.claimed.contains(n.key) || index < 0 || index >= n.rewards.size()) {
            return;
        }
        String key = n.key + "#" + index;
        if (p.rewardClaimed(key)) {
            return;
        }
        JsonObject rw = n.rewards.get(index);
        if (Rewards.blocked(p, rw) && com.kuronami.guide.progress.RewardLedger.blockedChoice(true, rw)) {
            Cues.notice(player, "message.kuronami_guide.choice_blocked", "gift");
            return;
        }
        if (choiceMissing(rw, choice) || !conditionsMet(player, p, n, rw, false)) {
            return;
        }
        boolean paid = com.kuronami.guide.progress.RewardLedger.claim(p, rw, n.key, index,
                com.kuronami.guide.progress.RewardLedger.QUEST_RANK, true, Rewards.blocked(p, rw),
                () -> Rewards.give(player, p, n, rw, choice,
                        com.kuronami.guide.progress.RewardLedger.pendingKey(n.key, com.kuronami.guide.progress.RewardLedger.QUEST_RANK, index)));
        if (!paid) {
            return;
        }
        event(player, p, "reward", n.key, String.valueOf(index));
        GuideProgressStore.get(player.level().getServer()).setDirty();
        finishClaim(player, p, n);
    }

    /** One v2 reward of the stage this click belongs to; the index is the stage's own reward index. */
    private static void claimGuideOne(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int index,
                                      int choice) {
        com.kuronami.guide.data.Item item = guide().item(n.key);
        if (item == null) {
            return;
        }
        GuideState state = guideState(player);
        GuideState.Actor actor = guideActor(player);
        GuideOps ops = guideOps();
        GuideState.Time now = guideNow(player);
        int stage = ops.claimedStage(state, actor, n.key, now);
        if (stage < 0 || stage >= item.stages().size()) {
            return;
        }
        // RC6: v1's claim verified completed before paying; v2 must check stageTime so uncompleted stages don't pay
        if (state.stageTime(actor, n.key, ops.rules().itemScope(item), stage) == null) {
            return;
        }
        java.util.List<JsonObject> rewards = item.stages().get(stage).rewards();
        if (index < 0 || index >= rewards.size()) {
            return;
        }
        JsonObject rw = rewards.get(index);
        if (!GuideRules.hasClaim(rw) || ops.rewardClaimed(state, actor, n.key, stage, index)) {
            return;
        }
        if (Rewards.blocked(p, rw) && ops.blockedChoice(rw, true)) {
            Cues.notice(player, "message.kuronami_guide.choice_blocked", "gift");
            return;
        }
        if (choiceMissing(rw, choice)) {
            return;
        }
        GuideOps.PayOut payout = new GuideOps.PayOut(n.key, stage, index, rw, ops.rewardScope(n.key, rw));
        if (!guideConditions(player, p, n).test(rw)) {
            // the same single debt the claim button records, so a later block lift pays it once
            ops.defer(state, actor, payout);
            GuideProgressStore.get(player.level().getServer()).setDirty();
            return;
        }
        if (payV2(player, p, ops, state, actor, payout, choice)) {
            event(player, p, "reward", n.key, String.valueOf(index));
            GuideProgressStore.get(player.level().getServer()).setDirty();
            finishClaim(player, p, n);
        }
    }

    /** A choice table needs the player to pick a valid option before anything on the node is claimed. */
    private static boolean choiceMissing(JsonObject rw, int choice) {
        return type(rw).equals("table") && "choice".equals(str(rw, "mode"))
                && (choice < 0 || choice >= Rewards.tableSize(rw));
    }

    /** Marks the node claimed and starts a repeat once its last reward was taken. */
    private static void finishClaim(ServerPlayer player, PlayerProgress p, ProgressModel.Node n) {
        if (guide().item(n.key) != null) {
            // v2 keeps every mark and the next round in GuideOps; a stage still owing a reward stays open
            GuideOps ops = guideOps();
            GuideState state = guideState(player);
            GuideState.Actor actor = guideActor(player);
            GuideState.Time now = guideNow(player);
            int stage = ops.claimedStage(state, actor, n.key, now);
            if (!ops.finishClaim(state, actor, n.key, stage, now,
                    ProgressRules.worldDay(player.level().getOverworldClockTime()))) {
                return;
            }
            event(player, p, "claim", n.key, null, stage);
            GuideProgressStore.get(player.level().getServer()).setDirty();
            return;
        }
        if (p.claimed.contains(n.key)
                || !ProgressRules.allRewardsClaimed(p, n, i -> !conditionsMet(player, p, n, n.rewards.get(i), false))) {
            return;
        }
        p.claimed.add(n.key);
        rules().repeatAfterClaim(p, n, System.currentTimeMillis(),
                ProgressRules.worldDay(player.level().getOverworldClockTime()));
        event(player, p, "claim", n.key);
        GuideProgressStore.get(player.level().getServer()).setDirty();
    }

    // ------------------------------------------------------------------ sending

    /**
     * One event for every online member of the team, so a completion or claim is seen by everyone who shares it.
     * The event also goes into each member's recent list (stored by UUID, so an offline member keeps it).
     */
    static void event(ServerPlayer player, PlayerProgress p, String kind, String node) {
        event(player, p, kind, node, null);
    }

    /** {@code detail} goes in the event's third field instead of the actor (a reward index, 2026-10-22). */
    static void event(ServerPlayer player, PlayerProgress p, String kind, String node, String detail) {
        // complete/claim carry the item's actual current stage (0 for a v1-only item, which has the one stage)
        int stage = kind.equals("complete") || kind.equals("claim") ? Math.max(0, guideStage(player, node)) : -1;
        event(player, p, kind, node, detail, stage);
    }

    /** {@code stage} is the stage index a completion or claim is about, for the outward progress event. */
    static void event(ServerPlayer player, PlayerProgress p, String kind, String node, String detail, int stage) {
        MinecraftServer server = player.level().getServer();
        UUID teamId = TeamResolver.teamId(server, player.getUUID());
        GuideState state = GuideProgressStore.get(server).state();
        long now = System.currentTimeMillis();
        Set<UUID> members = new LinkedHashSet<>(TeamResolver.members(server, teamId));
        members.add(player.getUUID());
        Set<UUID> recipients = com.kuronami.guide.progress.ProgressEvents.recipients(
                kind, player.getUUID(), members);
        for (UUID id : members) {
            // reward events drive a toast, not the Recent list: one entry per reward would push out the quests
            if (!kind.equals("reward")) {
                GuideState.Actor recipient = new GuideState.Actor(id.toString(), teamId.toString(),
                        GuideProgressStore.WORLD_ID);
                java.util.Deque<String> recent = state.recent(recipient, GuideState.Scope.PLAYER);
                recent.addFirst(kind + "|" + node + "|" + now);
                while (recent.size() > PlayerProgress.RECENT_MAX) {
                    recent.removeLast();
                }
            }
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null && recipients.contains(id)) {
                String third = detail != null ? detail : player.getUUID().toString();
                // the wire caps one event at 1024 UTF-8 bytes and one packet at 64 events: cut here, where the
                // event is queued, so encoding can never fail on the tick (2026-12-09 review A2)
                String text = HintLimits.truncateBytes(kind + "|" + node + "|" + third, 1024);
                List<String> queued = PENDING.computeIfAbsent(id, k -> new ArrayList<>());
                while (queued.size() >= 64) {
                    queued.remove(0);
                }
                queued.add(text);
                DIRTY.put(id, true);
            }
        }
        GuideProgressStore.get(server).setDirty();
        // the outward moments: one completion, one claim, from this one place each
        switch (kind) {
            case "complete" -> ProgressNotifier.fireProgress(new com.kuronami.guide.api.ProgressEvent(
                    com.kuronami.guide.api.ProgressEvent.Kind.STAGE_ADVANCED, player, itemIdOf(node), null, stage));
            case "claim" -> ProgressNotifier.fireProgress(new com.kuronami.guide.api.ProgressEvent(
                    com.kuronami.guide.api.ProgressEvent.Kind.CLAIMED, player, itemIdOf(node), null, stage));
            default -> {
            }
        }
    }

    /**
     * The pack's emergency items: one use per cooldown, paid from {@code progression/settings.json} (2026-10-22).
     * No node and no conditions: it exists for a player who is stuck without the means to continue.
     */
    private static void emergency(ServerPlayer player, PlayerProgress p) {
        long now = System.currentTimeMillis();
        long until = p.emergencyReadyAt();
        if (until > now) {
            // the rail button already shows the remaining minutes; no text
            return;
        }
        java.util.List<JsonObject> items = ProgressData.emergencyItems();
        if (items.isEmpty()) {
            // the button is hidden when there is nothing to hand out; no text
            return;
        }
        boolean given = false;
        for (JsonObject rw : items) {
            given |= Rewards.item(player, rw);
        }
        if (!given) {
            // a broken item list must not start the wait without handing anything out
            return;
        }
        p.setEmergencyReadyAt(now + ProgressData.emergencyCooldownMs());
        p.setEmergencyWaitNotice(false);
        GuideProgressStore.get(player.level().getServer()).setDirty();
        markDirty(player);
        flush(player);
    }

    /**
     * Re-sends the view to this player when an advancement criterion changed and any guide item tracks
     * {@code reached_when} (no toast, no sound, no save write).
     */
    public static void onAdvancementChanged(ServerPlayer player) {
        if (player == null || player.connection == null || ServerPlayers.isFake(player)) {
            return;
        }
        for (Item item : guide().items().values()) {
            if (item.reachedWhen() != null) {
                DIRTY.put(player.getUUID(), true);
                REVISIONS.merge(player.getUUID(), 1L, Long::sum);
                return;
            }
        }
    }

    /** Marks every online member of the player's team, because the change was to shared progress. */
    static void markDirty(ServerPlayer player) {
        // the player itself is always marked: at login it is not in the player list yet, so the team lookup misses it
        // and the first view would never be sent until some later change (2026-12-02, empty book right after joining)
        java.util.Set<ServerPlayer> members = new java.util.LinkedHashSet<>(
                TeamResolver.onlineMembers(player.level().getServer(), player.getUUID()));
        if (player.connection != null) {
            // a call after logout must not bring back the entries onLogout dropped
            members.add(player);
        }
        for (ServerPlayer member : members) {
            DIRTY.put(member.getUUID(), true);
            REVISIONS.merge(member.getUUID(), 1L, Long::sum);
            BARRIERS.clear(member.getUUID());
        }
    }

    /**
     * How many times this player's progress was marked for sending: the restriction check's equipment cache keys on
     * it, and the GameTests read it to see that a joining player is marked for the first view.
     */
    public static long revision(UUID player) {
        return REVISIONS.getOrDefault(player, 0L);
    }

    /** Experience is shared too: every member is marked, but only for the 10-tick (non-urgent) send. */
    static void markExperienceDirty(ServerPlayer player) {
        for (ServerPlayer member : TeamResolver.onlineMembers(player.level().getServer(), player.getUUID())) {
            DIRTY.putIfAbsent(member.getUUID(), false);
            REVISIONS.merge(member.getUUID(), 1L, Long::sum);
        }
    }

    /** Sends the current shared progress to every online member now (used after a command or a party change). */
    static void flushTeam(ServerPlayer player) {
        for (ServerPlayer member : TeamResolver.onlineMembers(player.level().getServer(), player.getUUID())) {
            flush(member);
        }
    }

    /** The payload is decided on the server: the client only reads the maps built here. */
    private static JsonObject guideView(ServerPlayer player) {
        GuideProgressStore store = GuideProgressStore.get(player.level().getServer());
        GuideState.Actor actor = store.actor(player.level().getServer(), player.getUUID());
        GuideState.Time now = new GuideState.Time(player.level().getServer().getTickCount(), System.currentTimeMillis());
        return GuideViewPayload.build(store.state(), ProgressData.guideRules(), actor, now, adminExtras(player));
    }

    /**
     * Problems are for the pack's author, not for players: only an operator receives them with the view. They ride in
     * the same payload so the screens can show what the last validation found without a second request. ERRORs come
     * first, then WARNINGs, and the list stops at 40 so one broken pack cannot make the progress packet too large.
     */
    private static JsonObject adminExtras(ServerPlayer player) {
        if (!player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            return null;
        }
        List<ProgressValidator.Problem> found = ProgressData.problems();
        if (found.isEmpty()) {
            return null;
        }
        JsonArray out = new JsonArray();
        for (ProgressValidator.Severity severity : new ProgressValidator.Severity[]{
                ProgressValidator.Severity.ERROR, ProgressValidator.Severity.WARNING}) {
            for (ProgressValidator.Problem p : found) {
                if (out.size() >= 40) {
                    break;
                }
                if (p.severity() != severity || isLegacyV1BridgeWarning(p)) {
                    continue;
                }
                JsonObject one = new JsonObject();
                one.addProperty("severity", severity.name());
                one.addProperty("file", p.file());
                one.addProperty("path", p.path());
                one.addProperty("message", p.message());
                out.add(one);
            }
        }
        if (out.isEmpty()) {
            return null;
        }
        JsonObject extras = new JsonObject();
        extras.add("problems", out);
        return extras;
    }

    /** Drops obsolete v1-bridge migration notices that v2 runtime already handles natively, keeping real pack errors. */
    private static boolean isLegacyV1BridgeWarning(ProgressValidator.Problem p) {
        if (p.severity() != ProgressValidator.Severity.WARNING || p.message() == null) {
            return false;
        }
        String m = p.message();
        return m.contains("not paid by v1")
                || m.contains("v1 ranks cannot hold")
                || m.contains("cannot be expressed in v1")
                || m.contains("unknown reward type \"value\"")
                || m.contains("unknown reward type \"goto\"");
    }

    /** Sends the player's progress if anything changed since the last send. */
    public static void flush(ServerPlayer player) {
        int tick = player.level().getServer().getTickCount();
        Boolean urgent = DIRTY.get(player.getUUID());
        if (urgent == null || (!urgent && tick % 10 != 0)) {
            return;
        }
        Integer tooLargeAt = TOO_LARGE_AT.get(player.getUUID());
        if (tooLargeAt != null && tick - tooLargeAt < TOO_LARGE_RETRY_TICKS) {
            return;
        }
        // measure before taking anything off the queues: an oversize payload must not swallow the queued events,
        // which include the completion toast and its sound and cannot be rebuilt later (2026-10-23 review).
        // The queued events are peeked (not taken) and measured into the same budget as the data, with the hint
        // reserve kept whole, so data + events + hints stay under the payload limit together (2026-12-09 review A2).
        List<String> queuedEvents = PENDING.getOrDefault(player.getUUID(), List.of());
        List<String> events = new ArrayList<>();
        for (int i = Math.max(0, queuedEvents.size() - 64); i < queuedEvents.size(); i++) {
            events.add(HintLimits.truncateBytes(queuedEvents.get(i), 1024));
        }
        int dataBudget = Math.max(0, ProgressPayload.MAX - HintLimits.eventBytes(events)
                - HintLimits.RESERVED_BYTES);
        ProgressPayloadFit.Result fit = ProgressPayloadFit.fit(guideView(player), dataBudget);
        byte[] data = fit.data();
        if (fit.droppedRecent() > 0 && !fit.tooLarge(dataBudget)
                && RECENT_TRIM_LOGGED.add(player.getUUID())) {
            // the recent list is display-only, so it is cut before the progress itself would ever be
            Constants.LOG.warn("Recent list for {} was trimmed: {} oldest entries left out to fit the progress packet",
                    player.getGameProfile().name(), fit.droppedRecent());
        }
        if (data.length > dataBudget) {
            // stay dirty so a later send tries again: a silent stop would leave the client's book stale until the
            // next change, which the player reads as "clicking does nothing"
            DIRTY.put(player.getUUID(), false);
            TOO_LARGE_AT.put(player.getUUID(), tick);
            if (TOO_LARGE_LOGGED.add(player.getUUID())) {
                Constants.LOG.error("Progress of {} is too large to send ({} bytes compressed)",
                        player.getGameProfile().name(), data.length);
                reportTooLarge(player, data.length);
            }
            return;
        }
        DIRTY.remove(player.getUUID());
        TOO_LARGE_AT.remove(player.getUUID());
        TOO_LARGE_LOGGED.remove(player.getUUID());
        PENDING.remove(player.getUUID());
        List<String> hints = Restrictions.lockedHints(player);
        HintLimits.Result limited = HintLimits.limit(hints, data.length,
                HintLimits.eventBytes(events), ProgressPayload.MAX);
        if ((limited.dropped() > 0 || limited.shortened() > 0) && HINT_TRUNCATION_LOGGED.add(player.getUUID())) {
            Constants.LOG.warn("Restriction hints for {} were trimmed: {} sent, {} dropped, {} shortened",
                    player.getGameProfile().name(), limited.hints().size(), limited.dropped(), limited.shortened());
        }
        ProgressPayload payload = new ProgressPayload(data, List.copyOf(events), limited.hints());
        Services.PLATFORM.sendToPlayer(player, payload);
        // the party row and the shared-quest labels come from the same update as the progress they describe
        TeamSync.send(player);
    }

    /**
     * A payload over the limit leaves the client book on its old state, so the first failure is said out loud instead
     * of only logged: the player hears that the book is stale, and online operators get the name and the size.
     */
    private static void reportTooLarge(ServerPlayer player, int bytes) {
        player.sendSystemMessage(Component.translatable("commands.kuronami_guide.progress.too_large"));
        Component line = Component.translatable("commands.kuronami_guide.progress.too_large.op",
                player.getGameProfile().name(), bytes);
        for (ServerPlayer other : player.level().getServer().getPlayerList().getPlayers()) {
            if (other != player && other.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                other.sendSystemMessage(line);
            }
        }
    }

    public static void onLogout(ServerPlayer player) {
        PENDING.remove(player.getUUID());
        DIRTY.remove(player.getUUID());
        SCREEN_PENDING.remove(player.getUUID());
        OBSERVED.remove(player.getUUID());
        REVISIONS.remove(player.getUUID());
        RECHECKED_AT.remove(player.getUUID());
        STAGE_MEMO.remove(player.getUUID());
        STAGE_MEMO_TICK.remove(player.getUUID());
        HINT_TRUNCATION_LOGGED.remove(player.getUUID());
        TOO_LARGE_LOGGED.remove(player.getUUID());
        RECENT_TRIM_LOGGED.remove(player.getUUID());
        TOO_LARGE_AT.remove(player.getUUID());
        BARRIERS.clear(player.getUUID());
        TeamSync.forget(player.getUUID());
        // logout fires before the server removes the player, so they must be excluded from "online" explicitly
        TeamSync.broadcast(player.level().getServer(), player.getUUID());
    }

    /** Server stopping: the anti-farming windows are runtime state and must not outlive the server (2026-10-20). */
    public static void onServerStopping() {
        SkillExperience.clearState();
        Rewards.clearState();
        GuideProgressStore.clearCurrentServer();
        FAILED_ADDON_TASKS.clear();
        NBT_FILTERS.clear();
        PENDING.clear();
        DIRTY.clear();
        REVISIONS.clear();
        RECHECKED_AT.clear();
        STAGE_MEMO.clear();
        STAGE_MEMO_TICK.clear();
        TOO_LARGE_AT.clear();
        OBSERVED.clear();
        HINT_TRUNCATION_LOGGED.clear();
        TOO_LARGE_LOGGED.clear();
        RECENT_TRIM_LOGGED.clear();
        ConditionGauge.clearRuntime();
        SCREEN_PENDING.clear();
        TeamSync.clear();
    }

    // ------------------------------------------------------------------ matching helpers

    public static String type(JsonObject o) {
        return o.has("type") ? o.get("type").getAsString() : "";
    }

    static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static boolean validTask(ProgressModel.Node n, int i) {
        return i >= 0 && i < n.tasks.size();
    }

    /**
     * An item task's matcher as one string: an item id, {@code #tag}, or {@code ~expression} for an FTB Filter System
     * smart filter. FTB Quests packs (ATM10: 437 tasks) ask for "any of these" through a smart filter item; until
     * 2026-10-20 its id was compared as it stood, so only the filter item itself counted and those tasks could not be done.
     */
    static String itemSpec(JsonObject task) {
        return ItemRequirement.of(task).spec();
    }

    /** A fluid task's matcher as one string: a fluid id, or {@code #tag}. */
    static String fluidSpec(JsonObject task) {
        return spec(task.get("fluid"));
    }

    /** A block task's matcher as one string: a block id, or {@code #tag} (empty = any block). */
    static String blockSpec(JsonObject task) {
        return spec(task.get("block"));
    }

    private static String spec(JsonElement e) {
        if (e == null) {
            return "";
        }
        if (e.isJsonPrimitive()) {
            return e.getAsString();
        }
        JsonObject o = e.getAsJsonObject();
        if (o.has("tag")) {
            return "#" + o.get("tag").getAsString();
        }
        if (o.has("id")) {
            return o.get("id").getAsString();
        }
        return o.has("fluid") ? o.get("fluid").getAsString() : "";
    }

    private static int countItems(ServerPlayer player, ItemRequirement requirement) {
        int c = 0;
        var inv = player.getInventory();
        for (int s = 0; s < inv.getContainerSize(); s++) {
            ItemStack st = inv.getItem(s);
            if (requirement.matches(st, player.registryAccess())) {
                c += st.getCount();
            }
        }
        return c;
    }

    /** Fluid in mB held across the inventory (buckets count as 1000). */
    private static long inventoryFluid(ServerPlayer player, String spec) {
        if (spec.isEmpty()) {
            return 0;
        }
        long total = 0;
        var inv = player.getInventory();
        for (int s = 0; s < inv.getContainerSize(); s++) {
            ItemStack st = inv.getItem(s);
            if (!st.isEmpty()) {
                total += Services.ITEM_STORAGE.fluidAmount(st, spec);
            }
        }
        return total;
    }

    /** The energy of the fullest single carried item (FE), not the sum: FTB Quests reads one battery at a time. */
    private static long inventoryEnergy(ServerPlayer player) {
        long max = 0;
        var inv = player.getInventory();
        for (int s = 0; s < inv.getContainerSize(); s++) {
            ItemStack st = inv.getItem(s);
            if (!st.isEmpty()) {
                max = Math.max(max, Services.ITEM_STORAGE.energyStored(st));
            }
        }
        return max;
    }

    /** A "break" or "place_block" task's block matcher; an empty spec matches any block. */
    static boolean blockMatches(String spec, BlockState state) {
        Block block = state.getBlock();
        return BlockTaskRules.matches(spec, BuiltInRegistries.BLOCK.getKey(block).toString(),
                tag -> blockTagMatches("#" + tag, block));
    }

    /** An "observation" task's block matcher, where {@code kind} picks id, tag or exact block state. */
    private static boolean blockMatches(ServerPlayer player, String kind, String spec, BlockState state) {
        return switch (kind) {
            case "block_tag" -> blockTagMatches(spec, state.getBlock());
            case "block_state" -> {
                try {
                    yield BlockStateParser.parseForBlock(player.level().holderLookup(Registries.BLOCK), spec, false).blockState() == state;
                } catch (CommandSyntaxException e) {
                    yield false;
                }
            }
            default -> blockMatches(spec, state);
        };
    }

    private static boolean blockTagMatches(String spec, Block block) {
        String id = spec.startsWith("#") ? spec.substring(1) : spec;
        Identifier rl = Identifier.tryParse(id);
        return rl != null && block.builtInRegistryHolder().is(TagKey.create(Registries.BLOCK, rl));
    }

    /** A {@code block_entity_type} observation target against the block entity under the crosshair: id or #tag. */
    private static boolean blockEntityTypeMatches(String spec, net.minecraft.world.level.block.entity.BlockEntity be) {
        var type = be.getType();
        if (spec.startsWith("#")) {
            Identifier rl = Identifier.tryParse(spec.substring(1));
            return rl != null && type.builtInRegistryHolder()
                    .is(TagKey.create(Registries.BLOCK_ENTITY_TYPE, rl));
        }
        Identifier key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
        return key != null && key.toString().equals(spec.contains(":") ? spec : "minecraft:" + spec);
    }

    private static boolean entityTypeTagMatches(String spec, EntityType<?> type) {
        String id = spec.startsWith("#") ? spec.substring(1) : spec;
        Identifier rl = Identifier.tryParse(id);
        return rl != null && type.builtInRegistryHolder().is(TagKey.create(Registries.ENTITY_TYPE, rl));
    }

    static boolean entityMatches(String spec, EntityType<?> type) {
        if (spec.isEmpty()) {
            return true;
        }
        if (spec.startsWith("#")) {
            Identifier id = Identifier.tryParse(spec.substring(1));
            return id != null && type.builtInRegistryHolder().is(TagKey.create(Registries.ENTITY_TYPE, id));
        }
        return BuiltInRegistries.ENTITY_TYPE.getKey(type).toString().equals(spec);
    }

    private static boolean biomeMatches(ServerLevel level, BlockPos pos, String spec) {
        if (spec.isEmpty()) {
            return false;
        }
        var biome = level.getBiome(pos);
        if (spec.startsWith("#")) {
            Identifier id = Identifier.tryParse(spec.substring(1));
            return id != null && biome.is(TagKey.create(Registries.BIOME, id));
        }
        Identifier id = Identifier.tryParse(spec);
        return id != null && biome.is(id);
    }

    private static boolean structureMatches(ServerLevel level, BlockPos pos, String spec) {
        if (spec.isEmpty() || !level.isLoaded(pos)) {
            return false;
        }
        if (spec.startsWith("#")) {
            Identifier id = Identifier.tryParse(spec.substring(1));
            return id != null && Structures.hasPieceAtTag(level, pos, TagKey.create(Registries.STRUCTURE, id));
        }
        Identifier id = Identifier.tryParse(spec);
        return id != null && Structures.hasPieceAt(level, pos, id);
    }

    private static boolean inside(ServerPlayer player, JsonObject t) {
        String dim = str(t, "dimension");
        if (!dim.isEmpty() && !ProgressModel.boolOf(t, "ignore_dimension")
                && !player.level().dimension().identifier().toString().equals(dim)) {
            return false;
        }
        int[] at = ints(t.get("position"));
        int[] size = ints(t.get("size"));
        if (at.length < 3) {
            return false;
        }
        int sx = size.length >= 3 ? size[0] : 1;
        int sy = size.length >= 3 ? size[1] : 1;
        int sz = size.length >= 3 ? size[2] : 1;
        BlockPos p = player.blockPosition();
        return p.getX() >= at[0] && p.getX() < at[0] + sx && p.getY() >= at[1] && p.getY() < at[1] + sy
                && p.getZ() >= at[2] && p.getZ() < at[2] + sz;
    }

    private static int[] ints(JsonElement e) {
        if (e == null || !e.isJsonArray()) {
            return new int[0];
        }
        JsonArray a = e.getAsJsonArray();
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsInt();
        }
        return out;
    }

    private static boolean advancementDone(ServerPlayer player, String id, String criterion) {
        Identifier rl = Identifier.tryParse(id);
        MinecraftServer server = player.level().getServer();
        AdvancementHolder h = rl == null ? null : server.getAdvancements().get(rl);
        if (h == null) {
            return false;
        }
        AdvancementProgress prog = player.getAdvancements().getOrStartProgress(h);
        if (criterion.isEmpty()) {
            return prog.isDone();
        }
        var c = prog.getCriterion(criterion);
        return c != null && c.isDone();
    }

    private static long stat(ServerPlayer player, String id) {
        Identifier rl = Identifier.tryParse(id);
        if (rl == null || !BuiltInRegistries.CUSTOM_STAT.containsKey(rl)) {
            return 0;
        }
        return player.getStats().getValue(Stats.CUSTOM.get(BuiltInRegistries.CUSTOM_STAT.getValue(rl)));
    }

    /** The admin command's explicit override: force completion even past the same-tick repeat guard. */
    public static boolean forceProgress(ServerPlayer player, String target) {
        return progressTarget(player, target, true);
    }

    /**
     * The detector block fills tasks and then takes the ordinary completion route: a block is not an admin command,
     * so it must not pass locks, gates or the repeat guard (2026-11-30 review).
     */
    public static boolean detectProgress(ServerPlayer player, String target) {
        return progressTarget(player, target, false);
    }

    private static boolean progressTarget(ServerPlayer player, String target, boolean admin) {
        if (ServerPlayers.isFake(player)) {
            return false;
        }
        DetectorTarget parsed;
        try {
            parsed = DetectorTarget.parse(target);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        ProgressModel.Node n = rules().model().nodes.get(parsed.node());
        if (n == null) {
            return false;
        }
        if (parsed.isTask() && parsed.task() >= n.tasks.size()) {
            return false;
        }
        PlayerProgress p = progress(player);
        if (p.bookLocked()) {
            return false;
        }
        boolean guide = guide().item(n.key) != null;
        if (guide) {
            // Only an admin's explicit force goes through with force=true, past the same-tick guard.
            GuideOps ops = guideOps();
            if (!admin && !ops.detectAllowed(guideState(player), guideActor(player), n.key, guideNow(player))) {
                return false;
            }
            if (parsed.isTask()) {
                ops.setTask(guideState(player), guideActor(player), n.key, 0, parsed.task(),
                        GuideRules.target(n.tasks.get(parsed.task())));
            } else {
                for (int i = 0; i < n.tasks.size(); i++) {
                    ops.setTask(guideState(player), guideActor(player), n.key, 0, i,
                            GuideRules.target(n.tasks.get(i)));
                }
            }
            completeGuide(player, p, n, admin);
        } else {
            if (parsed.isTask()) {
                bump(player, p, n, parsed.task(), ProgressRules.target(n.tasks.get(parsed.task())));
            } else {
                for (int i = 0; i < n.tasks.size(); i++) {
                    bump(player, p, n, i, ProgressRules.target(n.tasks.get(i)));
                }
                if (admin && n.tasks.isEmpty() && !n.chapter.isSkills() && !p.completed.contains(n.key)) {
                    // task-less quests complete on their own, like the complete command
                    long doneAt = System.currentTimeMillis();
                    p.completed.add(n.key);
                    p.completedAt.put(n.key, doneAt);
                    event(player, p, "complete", n.key);
                    autoRewards(player, p, n);
                    rules().repeatAfterCompletion(p, n, doneAt,
                            ProgressRules.worldDay(player.level().getOverworldClockTime()));
                }
            }
            recheck(player, p);
        }
        Rewards.refreshTeamAttributes(player);
        GuideProgressStore.get(player.level().getServer()).setDirty();
        markDirty(player);
        flushTeam(player);
        return true;
    }

    /**
     * Whether a quest barrier opens for this player: the named node is complete, or the named stage is held. The
     * answer is remembered for a few ticks and dropped whenever progress or a stage changes; the lookup itself never
     * folds a team change, because a collision can happen while the player is moving (2026-10-21 review).
     */
    public static boolean barrierAllows(ServerPlayer player, String mode, String key) {
        int tick = player.level().getServer().getTickCount();
        Boolean cached = BARRIERS.get(player.getUUID(), mode, key, tick);
        if (cached != null) {
            return cached;
        }
        PlayerProgress p = GuideProgressStore.get(player.level().getServer()).viewReadOnly(player.level().getServer(), player.getUUID());
        java.util.Set<String> stages = new java.util.HashSet<>(p.stages);
        stages.addAll(p.teamStages);
        if ("stage".equals(mode) && !stages.contains(key) && hasStage(player, key)) {
            stages.add(key);
        }
        boolean allowed;
        Item guideItem = guide().item(key);
        if ("node".equals(mode) && guideItem != null) {
            allowed = ProgressData.guideRules().doneOnce(guideItem, guideState(player), guideActor(player));
        } else {
            allowed = com.kuronami.guide.progress.BarrierRule.allows(mode, key, p.completed, stages);
        }
        BARRIERS.put(player.getUUID(), mode, key, tick, allowed);
        return allowed;
    }

    static boolean hasStage(ServerPlayer player, String stage) {
        if (stage.isEmpty() || !Services.PLATFORM.isModLoaded("pack_stages")) {
            return false;
        }
        // the name is one command argument: a space or quote would add or split arguments instead of naming a stage
        if (!SAFE_STAGE.matcher(stage).matches()) {
            return false;
        }
        // one command per stage per player per tick (2026-12-09 review A3): conditions ask about the same stage
        // for every node they judge in a tick, and the answer cannot change inside it
        UUID id = player.getUUID();
        int tick = player.level().getServer().getTickCount();
        if (STAGE_MEMO_TICK.getOrDefault(id, -1) != tick) {
            STAGE_MEMO_TICK.put(id, tick);
            STAGE_MEMO.remove(id);
        }
        Map<String, Boolean> memo = STAGE_MEMO.computeIfAbsent(id, k -> new HashMap<>());
        Boolean cached = memo.get(stage);
        if (cached != null) {
            return cached;
        }
        boolean has = ServerCommands.run(player, "pack_stages has " + player.getGameProfile().name() + " " + stage, 2, true) > 0;
        memo.put(stage, has);
        return has;
    }
}
