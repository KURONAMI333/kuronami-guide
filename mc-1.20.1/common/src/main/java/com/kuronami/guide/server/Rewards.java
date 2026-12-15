package com.kuronami.guide.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.api.GuideRewardType;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.state.GuideClaimMark;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.progress.SkillRewardPolicy;
import com.kuronami.guide.progress.UnmappedTypes;
import com.kuronami.guide.team.TeamResolver;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.kuronami.guide.platform.ResourceIds;

/** Hands out rewards (DATA_MODEL.md "報酬"). Every reward is checked again here; nothing trusts the client. */
public final class Rewards {

    private static final RewardAttempts FAILED = new RewardAttempts();

    /**
     * The most items one item reward hands out (2026-12-09 review A-light): a pack count or random bonus beyond
     * this is clamped instead of building that many stacks on a claim. 4,096 items is 64 full stacks of 64.
     */
    public static final int MAX_ITEM_COUNT = 4096;
    /** The most a {@code random_bonus} adds on top of the count, clamped the same way as the count itself. */
    public static final int MAX_RANDOM_BONUS = 4096;

    private Rewards() {
    }

    /** Server stopping: the one-time failure memory does not carry into the next world (2026-12-09 review). */
    public static void clearState() {
        FAILED.clear();
        CURRENCY_WARNED.set(false);
    }

    /** Hands out one reward. False when it could not be paid (a missing provider or a failed payment). */
    static boolean give(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, JsonObject rw, int choice,
                        String rollKey) {
        return give(player, p, n, rw, choice, rollKey, false);
    }

    /**
     * As above. {@code ignoreBlock} is for skill rewards, which are never held back: blocking stops quest rewards
     * only (2026-10-22 review).
     */
    private static boolean give(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, JsonObject rw, int choice,
                                String rollKey, boolean ignoreBlock) {
        return give(player, p, n, rw, choice, rollKey, ignoreBlock, false);
    }

    /**
     * As above; {@code conditionsChecked} is for a reward whose condition a caller already judged, so it is not
     * judged twice (a skill reward, whose condition belongs to the member who took the skill).
     */
    private static boolean give(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, JsonObject rw, int choice,
                                String rollKey, boolean ignoreBlock, boolean conditionsChecked) {
        if (UnmappedTypes.rewardSkipped(rw)) {
            // kept by an import, and no mod registers its type: nothing is given, and the claim is settled so the
            // quest does not wait for a reward that can never be paid (2026-11-01)
            return true;
        }
        // rewards off ({@code features.rewards}) pays nothing and settles the claim, so no quest waits for it
        if (!ProgressRules.rewardsOn(n)) {
            return true;
        }
        // points off ({@code features.points}) pays no points reward either
        if ("points".equals(ProgressService.type(rw)) && !ProgressRules.pointsOn(n)) {
            return true;
        }
        if (ProgressService.opsPaid(n, rw)) {
            // GuideOps.payForStage already applied value and points rewards; paying them here would double them
            return true;
        }
        if ((!conditionsChecked && !ProgressService.conditionsMet(player, p, n, rw, false))
                || (!ignoreBlock && blocked(p, rw))) {
            return false;
        }
        try {
            return switch (ProgressService.type(rw)) {
                case "currency" -> currency(player, rw);
                case "dummy" -> {
                    // FTBQ's dummy reward: it exists to make a quest show a reward icon and does nothing
                    yield true;
                }
                case "item" -> { item(player, rw); yield true; }
                case "xp" -> { player.giveExperiencePoints(intOf(rw, "amount", 0)); yield true; }
                case "xp_levels" -> { player.giveExperienceLevels(intOf(rw, "amount", 0)); yield true; }
                case "command" -> { command(player, rw); yield true; }
                case "table" -> table(player, p, n, rw, choice, rollKey, ignoreBlock);
                case "advancement" -> { advancement(player, rw); yield true; }
                case "stage" -> { stage(player, p, rw); yield true; }
                case "attribute" -> { attribute(player, n.key, paidSlot(n, rw, rollKey), rw); yield true; }
                case "points" -> { p.bonus.merge(pointsChapter(n, rw), ProgressRules.pointsAmount(rw), Integer::sum); yield true; }
                case "tag" -> { player.addTag(ProgressService.str(rw, "tag")); yield true; }
                case "toast" -> { ProgressService.event(player, p, "toast", n.key); yield true; }
                // v2's goto: the server tells the client which item to open; the client keeps its own locked check
                case "goto" -> { gotoReward(player, rw); yield true; }
                case "scoreboard" -> { scoreboard(player, p, n, rw); yield true; }
                // FTB Quests' custom reward: its effect is addon Java code; hand the claim to QuestEvents and do nothing else
                case "custom" -> { QuestEvents.fire(player, n.key, ProgressService.guideStage(player, n.key), rw, false, -1); yield true; }
                // Kuronami's Trophies (mod-108): it gives each trophy once per player and engraves it; no dependency, only its command
                case "trophy" -> {
                    // only a valid id reaches the command line
                    if (com.kuronami.guide.platform.Services.PLATFORM.isModLoaded("kuronami_trophies")
                            && ResourceIds.tryParse(ProgressService.str(rw, "trophy")) != null && ProgressService.str(rw, "trophy").contains(":")) {
                        ServerCommands.run(player, "trophy award @s " + ProgressService.str(rw, "trophy"), 2, true);
                    }
                    yield true;
                }
                default -> {
                    GuideRewardType addon = GuideApi.rewardType(ProgressService.type(rw));
                    if (addon != null) {
                        addon.give(new GuideRewardType.RewardContext(player, ProgressService.itemIdOf(n.key),
                                ProgressService.guideStage(player, n.key), rw, choice));
                    } else {
                        Constants.LOG.warn("Reward type '{}' of {} is not supported yet", ProgressService.type(rw), n.key);
                    }
                    yield true;
                }
            };
        } catch (RuntimeException | LinkageError ex) {
            // the claim is kept: retrying a reward that always throws would only fail again, and FTB Quests also
            // spends the claim. One broken reward must not make the quest look unclaimed forever.
            if (FAILED.first(rewardKey(n, rw))) {
                Constants.LOG.error("Reward of {} failed: {}", n.key, ex.toString());
            }
            return true;
        }
    }

    /** Sends the open request for a v2 goto reward, reusing the quest giver's payload and its client-side gate. */
    private static void gotoReward(ServerPlayer player, JsonObject rw) {
        String target = ProgressService.str(rw, "target");
        if (target == null || target.isEmpty()) {
            return;
        }
        com.kuronami.guide.platform.Services.PLATFORM.sendToPlayer(player,
                new com.kuronami.guide.network.OpenPayload(
                        com.kuronami.guide.giver.GiverTarget.node(target).encode()));
    }

    private static final java.util.concurrent.atomic.AtomicBoolean CURRENCY_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Pays through FTB Library's currency hook, which every economy mod of that family registers with. Without an
     * economy mod the reward is taken and pays nothing (the log says why once); only a provider that fails keeps the
     * reward unclaimed, so the player can try again (2026-10-21 review).
     */
    private static boolean currency(ServerPlayer player, JsonObject rw) {
        int amount = intOf(rw, "amount", 1);
        if (amount <= 0) {
            return true;
        }
        boolean provider = com.kuronami.guide.platform.Services.PLATFORM.isModLoaded("ftblibrary")
                && FtbLibraryCurrencyBridge.available();
        boolean paid = provider && FtbLibraryCurrencyBridge.give(player, amount);
        var outcome = com.kuronami.guide.progress.CurrencyClaim.resolve(provider, paid);
        if (outcome == com.kuronami.guide.progress.CurrencyClaim.Outcome.NO_PROVIDER) {
            if (CURRENCY_WARNED.compareAndSet(false, true)) {
                Constants.LOG.warn("A currency reward paid nothing: no economy mod registered with FTB Library");
            }
            return true;
        }
        if (outcome == com.kuronami.guide.progress.CurrencyClaim.Outcome.PAID) {
            return true;
        }
        Constants.LOG.warn("A currency reward of {} failed to pay", amount);
        // the claim stays open, so the player can try again once the economy mod is back
        Cues.notice(player, "message.kuronami_guide.currency_failed", "gift");
        return false;
    }

    /**
     * An admin can stop a player from taking rewards ({@code /kguide rewards block}); tasks still count. A reward
     * with {@code "ignore_reward_blocking"} (or {@code "ignore_blocking"}) is exempt, so a pack can keep a story item
     * or a command flowing while the player is being held.
     */
    static boolean blocked(PlayerProgress p, JsonObject rw) {
        return p.rewardsBlocked() && !ProgressModel.boolOf(rw, "ignore_reward_blocking")
                && !ProgressModel.boolOf(rw, "ignore_blocking");
    }

    /**
     * A stage reward. With {@code "team": true} the stage belongs to the team record and is mirrored into Pack Stages
     * for every online member, so content outside the guide can keep using its command.
     */
    private static void stage(ServerPlayer player, PlayerProgress p, JsonObject rw) {
        String stage = ProgressService.str(rw, "stage");
        boolean add = !ProgressModel.boolOf(rw, "remove");
        if (!ProgressService.fileSettings().team(rw)) {
            if (add) {
                p.stages.add(stage);
            } else {
                p.stages.remove(stage);
            }
            ServerCommands.run(player, "pack_stages " + (add ? "add " : "remove ")
                    + player.getGameProfile().getName() + " " + stage, 2, true);
            return;
        }
        if (add) {
            p.teamStages.add(stage);
        } else {
            p.teamStages.remove(stage);
        }
        for (ServerPlayer member : TeamResolver.onlineMembers(player.server, player.getUUID())) {
            ServerCommands.run(member, "pack_stages " + (add ? "add " : "remove ")
                    + member.getGameProfile().getName() + " " + stage, 2, true);
            PlayerProgress mp = member.getUUID().equals(player.getUUID()) ? p : ProgressService.progress(member);
            if (add) {
                mp.teamStagesApplied.add(stage);
            } else {
                mp.teamStagesApplied.remove(stage);
            }
        }
    }

    /**
     * Pays quest rewards that were taken while an admin had blocked pay-outs. Called when the block is lifted. Skill
     * rewards are never blocked and never enter this list (2026-10-22 review).
     */
    static void payPending(ServerPlayer player, PlayerProgress p) {
        var model = ProgressService.rules().model();
        if (!com.kuronami.guide.progress.RewardLedger.canResolve(model)) {
            // an empty model must not read as "every node was removed" and forget the debt
            return;
        }
        boolean changed = false;
        for (String key : new ArrayList<>(p.pendingRewards.keySet())) {
            String node = com.kuronami.guide.progress.RewardLedger.pendingNode(key);
            if (ProgressData.guide().item(node) != null) {
                // v2 debts are marked, stored and re-paid by GuideOps alone; never write them through the v1 view
                continue;
            }
            int index = com.kuronami.guide.progress.RewardLedger.pendingIndex(key);
            ProgressModel.Node n = model.nodes.get(node);
            if (n == null) {
                p.pendingRewards.remove(key);
                changed = true;
                continue;
            }
            List<JsonObject> list = n.rewards;
            if (index < 0 || index >= list.size()) {
                p.pendingRewards.remove(key);
                changed = true;
                continue;
            }
            JsonObject rw = list.get(index);
            GuideState.Time now = new GuideState.Time(player.server.getTickCount(), System.currentTimeMillis(),
                    player.serverLevel().getDayTime());
            if (blocked(p, rw) || !ProgressService.conditionsMet(player, p, n, rw, false)
                    || !ProgressData.guideRules().conditionsMet(rw, ProgressService.guideState(player),
                    ProgressService.guideActor(player), now)) {
                continue;
            }
            int owed = p.pendingRewards.getOrDefault(key, 0);
            for (int paid = 0; paid < owed; paid++) {
                if (!give(player, p, n, rw, -1, key)) {
                    break;
                }
                if (owed - paid - 1 <= 0) {
                    p.pendingRewards.remove(key);
                } else {
                    p.pendingRewards.put(key, owed - paid - 1);
                }
                changed = true;
            }
        }
        if (changed) {
            GuideProgressStore.get(player.server).setDirty();
        }
    }

    /**
     * Re-applies shared team stages after a login, for members who were offline when the stage was granted, and
     * removes the ones this player was given while the team no longer holds them (2026-10-21 review).
     */
    static void applyTeamStages(ServerPlayer player, PlayerProgress p) {
        var plan = com.kuronami.guide.progress.StageSync.plan(p.teamStagesApplied, p.teamStages);
        Set<String> removable = new java.util.HashSet<>(plan.remove());
        // a stage this player was granted directly is in p.stages as well; losing the team's copy must not take it
        removable.removeAll(p.stages);
        for (String stage : removable) {
            ServerCommands.run(player, "pack_stages remove " + player.getGameProfile().getName() + " " + stage, 2, true);
        }
        for (String stage : plan.add()) {
            ServerCommands.run(player, "pack_stages add " + player.getGameProfile().getName() + " " + stage, 2, true);
        }
        p.teamStagesApplied.clear();
        p.teamStagesApplied.addAll(p.teamStages);
        for (String stage : p.stages) {
            ServerCommands.run(player, "pack_stages add " + player.getGameProfile().getName() + " " + stage, 2, true);
        }
    }

    /** Identifies one reward entry for the once-only log: its place in the node, or its contents for a rank reward. */
    private static String rewardKey(ProgressModel.Node n, JsonObject rw) {
        for (int i = 0; i < n.rewards.size(); i++) {
            if (n.rewards.get(i) == rw) {
                return n.key + "#" + i;
            }
        }
        return n.key + "#rank:" + rw;
    }

    /**
     * Rewards of a skill node when it is taken: the node's own rewards, or the rewards of rank {@code rank}. Skill
     * rewards are always paid on the spot, even while an admin blocks quest rewards (2026-10-22 review).
     */
    static void giveSkill(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int rank) {
        // The taker's condition decides once for the whole team, and its answer is used for every member. What the
        // team already paid is one shared record, so a respec cannot farm a one-off reward (2026-10-22 review).
        List<ServerPlayer> members = members(player);
        List<SkillRewardPolicy.Action> actions = SkillRewardPolicy.actions(rewardsOfRank(n, rank),
                rw -> ProgressService.conditionsMet(player, p, n, rw, false),
                index -> !SkillRewardPolicy.owed(p, n, rank, index));
        for (SkillRewardPolicy.Action action : actions) {
            int index = action.index();
            JsonObject rw = action.reward();
            if (action.teamWide()) {
                // attributes, tags, and the lock/unlock command pair belong to every online member
                boolean paid = true;
                for (ServerPlayer member : members) {
                    paid &= applyTeamWide(member, n, rank, index, rw);
                }
                SkillRewardPolicy.recordPaid(p, n, rank, index, paid);
            } else {
                // shared values (points) and one-off pay-outs are applied once, by the taker
                String rollKey = com.kuronami.guide.progress.RewardLedger.pendingKey(n.key, rank, index);
                boolean paid = give(player, p, n, rw, -1, rollKey, true, true);
                SkillRewardPolicy.recordPaid(p, n, rank, index, paid);
            }
        }
    }

    /** Applies one team-wide effect of a taken skill to a member, using the taker's condition answer as it is. */
    private static boolean applyTeamWide(ServerPlayer member, ProgressModel.Node n, int rank, int index,
                                         JsonObject rw) {
        try {
            switch (ProgressService.type(rw)) {
                case "attribute" -> attribute(member, n.key, rank * 100 + index, rw);
                case "tag" -> member.addTag(ProgressService.str(rw, "tag"));
                case "command" -> command(member, rw);
                default -> { }
            }
        } catch (RuntimeException ex) {
            if (FAILED.first(rewardKey(n, rw))) {
                Constants.LOG.error("Reward of {} failed for {}: {}", n.key,
                        member.getGameProfile().getName(), ex.toString());
            }
        }
        return true;
    }

    /** Rewards that must not be paid twice for the same rank, even after a respec (DATA_MODEL "スキルの振り直し"). */
    private static List<ServerPlayer> members(ServerPlayer player) {
        return new ArrayList<>(com.kuronami.guide.team.TeamResolver.onlineMembers(player.server, player.getUUID()));
    }

    /** Index of a quest reward, so two attribute rewards of one quest get separate modifiers (1000+ keeps clear of skill ranks). */
    private static int slotOf(ProgressModel.Node n, JsonObject rw) {
        for (int i = 0; i < n.rewards.size(); i++) {
            if (n.rewards.get(i) == rw) {
                return 1000 + i;
            }
        }
        return 1000;
    }

    /**
     * The modifier slot of one v2 attribute reward: its stage and its position in that stage, so two rewards of one
     * item never share a modifier. Payment, putting back and taking back all use this. 20000 and up keeps clear of
     * v1's skill ranks ({@code rank*100+i}) and quest rewards ({@code 1000+i}); a stage holds at most 100 rewards.
     */
    static int v2AttributeSlot(int stage, int index) {
        return 20000 + stage * 100 + index;
    }

    /**
     * The slot a reward being paid now goes into. A v2 pay-out names its stage and position in its roll key
     * ({@code item#stage#index}, {@link GuideOps.PayOut#key()}); it is trusted only when that position really holds
     * this reward, so a v1 key ({@code node#rank#index}) or a stray key falls back to v1's slot.
     */
    private static int paidSlot(ProgressModel.Node n, JsonObject rw, String rollKey) {
        com.kuronami.guide.data.Item item = ProgressData.guide().item(n.key);
        GuideClaimMark.Parsed parsed = item == null ? null : GuideClaimMark.parse(rollKey);
        if (parsed != null && parsed.v2() && parsed.itemKey().equals(n.key) && parsed.stage() < item.stages().size()) {
            List<JsonObject> list = item.stages().get(parsed.stage()).rewards();
            if (parsed.index() < list.size() && list.get(parsed.index()).equals(rw)) {
                return v2AttributeSlot(parsed.stage(), parsed.index());
            }
        }
        return slotOf(n, rw);
    }

    /** Number of entries of the table a table reward points at (0 when missing). */
    static int tableSize(JsonObject rw) {
        JsonObject table = ProgressService.rules().model().rewardTables.get(ProgressService.str(rw, "table"));
        return table == null || !table.has("entries") || !table.get("entries").isJsonArray()
                ? 0 : table.getAsJsonArray("entries").size();
    }

    /**
     * Puts back every attribute modifier the player earned: taken skills (each rank so far) and claimed quests. Used on
     * join and respawn, because respawning copies only base values. Fixed modifier ids make repeating it harmless.
     */
    /**
     * Recomputes the attribute modifiers of every online member of the player's team from the team's current skills:
     * all of this mod's modifiers are removed first, so none outlive a respec, reset, lock or leaving the team.
     */
    static void refreshTeamAttributes(ServerPlayer player) {
        for (ServerPlayer member : members(player)) {
            refreshAttributes(member, ProgressService.progress(member));
        }
    }

    static void refreshAttributes(ServerPlayer player, PlayerProgress p) {
        clearAttributes(player);
        reapplyAttributes(player, p);
    }

    /** Removes every attribute modifier this mod added, whatever node it came from. */
    static void clearAttributes(ServerPlayer player) {
        for (Holder<Attribute> attr : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            AttributeInstance inst = player.getAttribute(attr.value());
            if (inst == null) {
                continue;
            }
            for (AttributeModifier m : new ArrayList<>(inst.getModifiers())) {
                if (m.getName().startsWith(Constants.MOD_ID + ":")) {
                    inst.removeModifier(m.getId());
                }
            }
        }
    }

    static void reapplyAttributes(ServerPlayer player, PlayerProgress p) {
        var model = ProgressService.rules().model();
        for (var e : p.taken.entrySet()) {
            ProgressModel.Node n = model.nodes.get(e.getKey());
            // a locked chapter's rewards were taken back by the lock; only open chapters put them back (PS showCategory)
            if (n != null && ProgressRules.chapterUnlocked(p, n.chapter)) {
                for (int rank = 0; rank < e.getValue(); rank++) {
                    List<JsonObject> list = rewardsOfRank(n, rank);
                    // only what was actually paid is put back; conditions are not judged again here
                    for (int i = 0; i < list.size(); i++) {
                        // a taken rank (v1 or v2) is paid by giveSkill and recorded in paidSkillRewards, not as a
                        // claim mark, so v2 skills are put back here too; the marks loop below covers claimed rewards
                        if (ProgressService.type(list.get(i)).equals("attribute")
                                && p.paidSkillRewards.contains(SkillRewardPolicy.paidKey(n, rank, i))) {
                            attribute(player, n.key, rank * 100 + i, list.get(i));
                        }
                    }
                }
                updateScoreboard(player, p, n, e.getValue());
            }
        }
        // claimed quests, and repeatable quests claimed before (a repeat clears "claimed" and the per-reward marks).
        // Rewards claimed one by one (2026-10-20) put back only the attribute rewards that were actually taken.
        java.util.Set<String> claimedOnce = new java.util.HashSet<>(p.claimed);
        p.repeats.forEach((k, v) -> {
            if (v > 0) {
                claimedOnce.add(k);
            }
        });
        for (String key : claimedOnce) {
            ProgressModel.Node n = model.nodes.get(key);
            // a v2 item's attributes are put back from its stage marks below; its collected mark covers no reward
            if (n != null && ProgressData.guide().item(n.key) == null
                    && ProgressRules.chapterUnlocked(p, n.chapter)) {
                for (JsonObject rw : n.rewards) {
                    if (ProgressService.type(rw).equals("attribute")
                            && ProgressService.conditionsMet(player, p, n, rw, false)) {
                        attribute(player, n.key, slotOf(n, rw), rw);
                    }
                }
            }
        }
        java.util.Set<String> marks = new java.util.HashSet<>(p.claimedRewards);
        marks.addAll(p.teamClaimedRewards);
        for (String mark : marks) {
            GuideClaimMark.Parsed parsed = GuideClaimMark.parse(mark);
            if (parsed == null) {
                continue;
            }
            ProgressModel.Node n = model.nodes.get(parsed.itemKey());
            if (n == null) {
                continue;
            }
            if (parsed.v2()) {
                // a v2 reward was gated when it was paid; its stage and position come from the mark itself
                if (ProgressData.guide().item(n.key) != null
                        && ProgressRules.chapterUnlocked(p, n.chapter)) {
                    reapplyV2Mark(player, n, parsed);
                }
                continue;
            }
            if (claimedOnce.contains(n.key)) {
                // a wholly claimed node already put every attribute back above
                continue;
            }
            int index = parsed.index();
            if (index < n.rewards.size()) {
                JsonObject rw = n.rewards.get(index);
                if (ProgressService.type(rw).equals("attribute")
                        && ProgressService.conditionsMet(player, p, n, rw, false)) {
                    attribute(player, n.key, slotOf(n, rw), rw);
                }
            }
        }
        // repeatable v2 items claimed before: a new round cleared the stage marks, but what was paid stays (v1's
        // claimedOnce). A round only starts over at a claim, so a repeat count above 0 means the stage was claimed;
        // an admin reset sets the count back to 0. A reward still owed was never paid and is not put back.
        GuideState state = ProgressService.guideState(player);
        GuideState.Actor actor = ProgressService.guideActor(player);
        com.kuronami.guide.state.GuideOps ops = ProgressService.guideOps();
        p.repeats.forEach((key, count) -> {
            com.kuronami.guide.data.Item item = ProgressData.guide().item(key);
            ProgressModel.Node n = model.nodes.get(key);
            if (count <= 0 || item == null || n == null || !ProgressRules.chapterUnlocked(p, n.chapter)) {
                return;
            }
            for (int stage = 0; stage < item.stages().size(); stage++) {
                com.kuronami.guide.data.Stage st = item.stages().get(stage);
                if (st.lifetime() == null) {
                    continue; // a stage without rounds keeps its marks, which the loop above already read
                }
                List<JsonObject> list = st.rewards();
                for (int i = 0; i < list.size(); i++) {
                    JsonObject rw = list.get(i);
                    if (!ProgressService.type(rw).equals("attribute")
                            || state.pendingReward(actor, key, ops.rewardScope(key, rw),
                                    com.kuronami.guide.state.GuideOps.pendingKey(key, stage, i)) > 0) {
                        continue;
                    }
                    // Per-player tracking for repeatable attribute rewards: only reapply if this player
                    // actually received it in a completed round (cleared by admin reset, not round restart)
                    String rewardKey = com.kuronami.guide.state.GuideOps.pendingKey(key, stage, i);
                    if (!state.paidV2RepeatableReward(actor, key, ops.rewardScope(key, rw), rewardKey)) {
                        continue;
                    }
                    attribute(player, n.key, v2AttributeSlot(stage, i), rw);
                }
            }
        });
    }

    /** Puts back one attribute reward a v2 item paid at {@code stage}: stage 0 is the item's own rewards (ranks[0]), later stages are its ranks. */
    private static void reapplyV2Mark(ServerPlayer player, ProgressModel.Node n, GuideClaimMark.Parsed parsed) {
        int stage = parsed.stage();
        int index = parsed.index();
        // a one-stage item has no ranks and rewardsOfRank gives its own rewards; a staged item's ranks[k] is stage k
        if (stage < 0 || stage >= Math.max(1, n.ranks)) {
            return;
        }
        List<JsonObject> list = rewardsOfRank(n, stage);
        if (index >= list.size()) {
            return;
        }
        JsonObject rw = list.get(index);
        if (ProgressService.type(rw).equals("attribute")) {
            attribute(player, n.key, v2AttributeSlot(stage, index), rw);
        }
    }

    /** Removes the attribute modifiers a node gave (all ranks, quest rewards), for resets and respec. */
    /**
     * Takes a skill back ({@code taken} ranks of it): attribute bonuses go, each command reward runs its
     * {@code lock_command}, and tag rewards are removed, as Pufferfish's Skills does on a respec.
     */
    static void revokeSkill(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int taken) {
        // points are shared, and giveSkill paid them only for the taker: take them back once, before the member
        // loop can run the per-player effects (a respec before this point is refused when they were already spent).
        Map<String, Integer> before = new HashMap<>(p.bonus);
        ProgressService.rules().revokePoints(p, n, taken);
        // the paid record is shared, so read it once: every member still undoes the tag or lock_command it received
        java.util.Set<String> paid = new java.util.HashSet<>(p.paidSkillRewards);
        // an admin respec/reset does not go through the screen's affordability check, so an overdraft must at least
        // leave a trace instead of quietly showing 0 points (2026-10-22 review)
        for (Map.Entry<String, Integer> e : p.bonus.entrySet()) {
            if (e.getValue() < 0 && !e.getValue().equals(before.get(e.getKey()))) {
                Constants.LOG.warn("Points bonus of {} went negative ({} = {}) after taking back {}",
                        player.getGameProfile().getName(), e.getKey(), e.getValue(), n.key);
            }
        }
        // a locked chapter already took its command and tag effects back; running them again would duplicate
        // the lock_command or remove a tag twice (2026-10-22 review)
        boolean alreadyLocked = !ProgressRules.chapterUnlocked(p, n.chapter);
        for (ServerPlayer member : members(player)) {
            PlayerProgress mp = member.getUUID().equals(player.getUUID()) ? p : ProgressService.progress(member);
            revokeSkillOne(member, mp, n, taken, paid, alreadyLocked);
        }
        // revocable rewards are re-applied by taking the rank again; one-off rewards keep their record
        SkillRewardPolicy.clearRevoked(p, n, taken);
    }

    /**
     * Undoes the per-member effects of a v2 skill (attributes, tags, lock commands) after a respec or a death erase.
     * GuideOps already returned the points, so this path never runs {@link #revokeSkill}'s point write.
     */
    static void revokeGuideEffects(ServerPlayer player, ProgressModel.Node n, int taken, java.util.Set<String> paid) {
        PlayerProgress own = ProgressService.progress(player);
        boolean alreadyLocked = !ProgressRules.chapterUnlocked(own, n.chapter);
        for (ServerPlayer member : members(player)) {
            revokeSkillOne(member, ProgressService.progress(member), n, taken, paid, alreadyLocked);
        }
        // as in v1's revokeSkill: a revocable record goes so taking the rank again pays it again
        SkillRewardPolicy.clearRevoked(own, n, taken);
        refreshTeamAttributes(player);
    }

    private static void revokeSkillOne(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int taken,
                                       java.util.Set<String> paid, boolean alreadyLocked) {
        removeAttributesOne(player, n);
        int ranks = Math.max(1, Math.min(taken, Math.max(1, n.ranks)));
        for (int rank = 0; rank < ranks; rank++) {
            List<JsonObject> list = rewardsOfRank(n, rank);
            for (int index = 0; index < list.size(); index++) {
                JsonObject rw = list.get(index);
                if (!paid.contains(SkillRewardPolicy.paidKey(n, rank, index))
                        || !SkillRewardPolicy.revocable(rw)) {
                    // never paid for this reward, or a one-off gift that stays with the player
                    continue;
                }
                if (!SkillRewardPolicy.undoesEffect(rw, alreadyLocked)) {
                    // the chapter lock already ran lock_command and removed the tag; only the records are cleaned up
                    continue;
                }
                try {
                    switch (ProgressService.type(rw)) {
                        case "command" -> run(player, rw, ProgressService.str(rw, "lock_command"));
                        case "tag" -> player.removeTag(ProgressService.str(rw, "tag"));
                        default -> { }
                    }
                } catch (RuntimeException ex) {
                    Constants.LOG.error("Taking back a reward of {} failed: {}", n.key, ex.toString());
                }
            }
        }
        // the score is the number of still-unlocked instances of the reward's definition (PS RewardUpdateContext)
        updateScoreboard(player, p, n, taken);
    }

    /**
     * Pufferfish's Skills' {@code lockCategory}: the skills stay unlocked, but their rewards are taken back and every
     * scoreboard reward goes to zero on the hidden category. Every paid record stays: unlocking puts the attribute,
     * tag and unlock command back from it through {@link #reapplyChapter} (2026-10-22 review).
     */
    static void revokeChapter(ServerPlayer player, PlayerProgress p, ProgressModel.Chapter c) {
        java.util.Set<String> paid = new java.util.HashSet<>(p.paidSkillRewards);
        for (ServerPlayer member : members(player)) {
            // each member's own claims and pending rewards decide what that member had and is still owed
            PlayerProgress mp = member.getUUID().equals(player.getUUID()) ? p : ProgressService.progress(member);
            revokeChapterOne(member, mp, c, paid);
        }
    }

    /**
     * Pufferfish's Skills' {@code unlockCategory}: the effects a lock took back are applied again, to every member,
     * from the records the lock kept, and the attribute modifiers are recomputed from them (2026-10-22 review).
     */
    static void reapplyChapter(ServerPlayer player, PlayerProgress p, ProgressModel.Chapter c) {
        for (ServerPlayer member : members(player)) {
            PlayerProgress mp = member.getUUID().equals(player.getUUID()) ? p : ProgressService.progress(member);
            for (ProgressModel.Node n : c.nodes.values()) {
                int taken = mp.taken.getOrDefault(n.key, 0);
                for (JsonObject rw : SkillRewardPolicy.reapplyOnUnlock(n, mp.paidSkillRewards, taken)) {
                    try {
                        switch (ProgressService.type(rw)) {
                            case "tag" -> member.addTag(ProgressService.str(rw, "tag"));
                            case "command" -> command(member, rw);
                            default -> { }
                        }
                    } catch (RuntimeException ex) {
                        Constants.LOG.error("Putting back a reward of {} failed for {}: {}", n.key,
                                member.getGameProfile().getName(), ex.toString());
                    }
                }
            }
        }
        refreshTeamAttributes(player);
    }

    private static void revokeChapterOne(ServerPlayer player, PlayerProgress p, ProgressModel.Chapter c,
                                         java.util.Set<String> paid) {
        for (ProgressModel.Node n : c.nodes.values()) {
            int taken = p.taken.getOrDefault(n.key, 0);
            if (taken > 0) {
                // this is the lock itself, so it must run every lock_command and remove every tag
                revokeSkillOne(player, p, n, taken, paid, false);
            } else if (p.claimed.contains(n.key)) {
                removeAttributesOne(player, n);
            }
            // a locked chapter shows no score, whatever its skills still are
            for (JsonObject rw : n.rewards) {
                if (ProgressService.type(rw).equals("scoreboard")) {
                    setScoreboard(player, rw, 0);
                }
            }
        }
    }

    static void removeAttributes(ServerPlayer player, ProgressModel.Node n) {
        for (ServerPlayer member : members(player)) {
            removeAttributesOne(member, n);
        }
    }

    private static void removeAttributesOne(ServerPlayer player, ProgressModel.Node n) {
        // v1 skills: rank rewards at rank * 100 + i
        int ranks = Math.max(1, n.ranks);
        for (int rank = 0; rank < ranks; rank++) {
            List<JsonObject> list = rewardsOfRank(n, rank);
            for (int i = 0; i < list.size(); i++) {
                removeAttribute(player, list.get(i), modifierId(n.key, rank * 100 + i));
            }
        }
        // v1 quest rewards: at 1000 + i
        for (int i = 0; i < n.rewards.size(); i++) {
            removeAttribute(player, n.rewards.get(i), modifierId(n.key, 1000 + i));
        }
        // v2 items (skills and claim items): stages use v2AttributeSlot
        com.kuronami.guide.data.Item guideItem = ProgressData.guide().item(n.key);
        if (guideItem != null) {
            for (int stage = 0; stage < guideItem.stages().size(); stage++) {
                List<JsonObject> stageRewards = guideItem.stages().get(stage).rewards();
                for (int i = 0; i < stageRewards.size(); i++) {
                    JsonObject rw = stageRewards.get(i);
                    if (ProgressService.type(rw).equals("attribute")) {
                        removeAttribute(player, rw, modifierId(n.key, v2AttributeSlot(stage, i)));
                    }
                }
            }
        }
    }

    private static void removeAttribute(ServerPlayer player, JsonObject rw, UUID id) {
        if (!ProgressService.type(rw).equals("attribute")) {
            return;
        }
        ResourceLocation rl = ResourceIds.tryParse(ProgressService.str(rw, "attribute"));
        Holder<Attribute> attr = rl == null ? null
                : BuiltInRegistries.ATTRIBUTE.getHolder(ResourceKey.create(Registries.ATTRIBUTE, rl)).orElse(null);
        AttributeInstance inst = attr == null ? null : player.getAttribute(attr.value());
        if (inst != null) {
            inst.removeModifier(id);
        }
    }

    private static List<JsonObject> rewardsOfRank(ProgressModel.Node n, int rank) {
        if (n.ranks > 0 && n.json.has("ranks")) {
            JsonElement r = n.json.getAsJsonArray("ranks").get(Math.min(rank, n.ranks - 1));
            List<JsonObject> list = new ArrayList<>();
            if (r.isJsonObject() && r.getAsJsonObject().has("rewards")) {
                for (JsonElement e : r.getAsJsonObject().getAsJsonArray("rewards")) {
                    list.add(e.getAsJsonObject());
                }
            }
            return list;
        }
        return n.rewards;
    }

    static boolean item(ServerPlayer player, JsonObject rw) {
        List<ItemStack> stacks = itemStacks(player, rw);
        if (stacks.isEmpty()) {
            return false;
        }
        // FTB Quests' only_one: a reward for an item the player already carries is not given again
        if (ProgressModel.boolOf(rw, "only_one") && player.getInventory().contains(new ItemStack(stacks.get(0).getItem()))) {
            return true;
        }
        for (ItemStack st : stacks) {
            if (!player.getInventory().add(st) || !st.isEmpty()) {
                player.drop(st, false);
            }
        }
        return true;
    }

    /** The stacks an item reward pays, split by max stack size; empty when the id or count is unusable. */
    public static List<ItemStack> itemStacks(ServerPlayer player, JsonObject rw) {
        JsonElement it = rw.get("item");
        String id;
        int count = 1;
        if (it == null) {
            return List.of();
        }
        if (it.isJsonPrimitive() && it.getAsJsonPrimitive().isString()) {
            id = it.getAsString();
        } else if (it.isJsonObject()) {
            JsonObject o = it.getAsJsonObject();
            id = o.has("id") && o.get("id").isJsonPrimitive()
                    && o.get("id").getAsJsonPrimitive().isString() ? o.get("id").getAsString() : "";
            count = intOf(o, "count", 1);
        } else {
            return List.of();
        }
        // clamp a pack's counts before they become stacks: an extreme value must not freeze or starve a claim
        count = Math.max(0, Math.min(count, MAX_ITEM_COUNT));
        int bonus = Math.max(0, Math.min(intOf(rw, "random_bonus", 0), MAX_RANDOM_BONUS));
        if (bonus > 0) {
            count += player.getRandom().nextInt(bonus + 1);
        }
        count = Math.min(count, MAX_ITEM_COUNT + MAX_RANDOM_BONUS);
        ResourceLocation rl = ResourceIds.tryParse(id);
        Item item = rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
        if (item == Items.AIR) {
            Constants.LOG.warn("Reward item '{}' does not exist", id);
            return List.of();
        }
        if (count <= 0) {
            return List.of();
        }
        List<ItemStack> out = new ArrayList<>();
        int max = new ItemStack(item).getMaxStackSize();
        while (count > 0) {
            ItemStack st = new ItemStack(item, Math.min(count, max));
            count -= st.getCount();
            out.add(st);
        }
        return out;
    }

    private static void command(ServerPlayer player, JsonObject rw) {
        // Pufferfish's Skills keeps the command of a skill reward as "unlock_command" (and its undo as "lock_command")
        String cmd = rw.has("command") ? ProgressService.str(rw, "command") : ProgressService.str(rw, "unlock_command");
        run(player, rw, cmd);
    }

    private static void run(ServerPlayer player, JsonObject rw, String cmd) {
        if (cmd.isEmpty()) {
            return;
        }
        // FTB Quests writes the player as {p}; Pufferfish's Skills commands run as the player (@s)
        cmd = cmd.replace("{p}", player.getGameProfile().getName());
        // The data pack author decides what runs, as with FTB Quests and Pufferfish's Skills, but the server setting
        // caps the level: an edited-in level-4 command must not run at 4 unless the owner allows it (2026-10-22 review).
        int level = com.kuronami.guide.progress.RewardPermission.cap(
                intOf(rw, "permission_level", com.kuronami.guide.progress.RewardPermission.DEFAULT),
                com.kuronami.guide.config.ServerConfig.rewardCommandPermission());
        ServerCommands.run(player, cmd, level, !rw.has("silent") || ProgressModel.boolOf(rw, "silent"));
    }

    /** Pays one entry of a loot crate's table. The entry has no quest, so it gets a node made for this one pay-out. */
    public static boolean crateEntry(ServerPlayer player, PlayerProgress p, JsonObject rw, String tableId) {
        ProgressModel.Node n = ProgressModel.crateNode(tableId, rw);
        return give(player, p, n, rw, -1, "crate:" + tableId, false, false);
    }

    /**
     * A reward table. Ordinarily the roll result is granted here at claim time. A reward carrying
     * {@code "as_crate": true} (FTB Quests' loot reward at a table with crate settings) instead hands out the crate
     * item itself, to open later; without crate settings there is no crate to give and the contents arrive directly.
     */
    private static boolean table(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, JsonObject rw,
                                 int choice, String rollKey, boolean ignoreBlock) {
        JsonObject table = ProgressService.rules().model().rewardTables.get(ProgressService.str(rw, "table"));
        if (table == null || !table.has("entries")) {
            Constants.LOG.warn("Reward table '{}' of {} does not exist", ProgressService.str(rw, "table"), n.key);
            return true;
        }
        if (!table.get("entries").isJsonArray()) {
            Constants.LOG.warn("Reward table '{}' of {} has no usable entries; nothing is paid",
                    ProgressService.str(rw, "table"), n.key);
            return false;
        }
        List<RewardTableEdit.Entry> entries = RewardTableEdit.entries(table);
        boolean payable = false;
        for (RewardTableEdit.Entry entry : entries) {
            if (entry.reward() != null) {
                payable = true;
                break;
            }
        }
        // FTB Quests' loot reward with "as_crate": the crate item itself is the payout, to open later; a table
        // without crate settings has no crate to give, so its contents are paid directly as before. Decided
        // before the payable check below, so a crate table whose entries are all empty still hands out the crate.
        boolean asCrate = ProgressModel.boolOf(rw, "as_crate");
        ItemStack crate = asCrate ? LootCrates.stack(ProgressService.str(rw, "table")) : ItemStack.EMPTY;
        RewardGate.TableGate gate = RewardGate.tableGate(asCrate, payable, !crate.isEmpty());
        if (gate == RewardGate.TableGate.PAY_CRATE) {
            if (!player.getInventory().add(crate) || !crate.isEmpty()) {
                player.drop(crate, false);
            }
            return true;
        }
        if (gate == RewardGate.TableGate.FAIL) {
            Constants.LOG.warn("Reward table '{}' of {} has no usable entries; nothing is paid",
                    ProgressService.str(rw, "table"), n.key);
            return false;
        }
        String key = rollKey == null || rollKey.isEmpty() ? n.key : rollKey;
        String mode = rw.has("mode") ? rw.get("mode").getAsString() : "random";
        switch (mode) {
            case "all" -> {
                // every entry is paid once; a retry after a failure skips the entries already paid
                List<Integer> all = new ArrayList<>();
                for (int i = 0; i < entries.size(); i++) {
                    all.add(i);
                }
                return com.kuronami.guide.progress.RewardPayout.pay(p, key + ">all", all,
                        (index, position) -> {
                            JsonObject reward = entries.get(index).reward();
                            return reward == null || give(player, p, n, reward, -1,
                                    key + ">all>" + position, ignoreBlock);
                        });
            }
            case "choice" -> {
                if (choice < 0 || choice >= entries.size() || entries.get(choice).reward() == null) {
                    return false;
                }
                return give(player, p, n, entries.get(choice).reward(), -1, key + ">choice", ignoreBlock);
            }
            default -> {
                // FTB Quests: a random reward never rolls "empty" (only a loot crate's table uses empty_weight), and
                // entries with weight 0 are always granted outside the rolls (2026-10-20 review)
                boolean loot = mode.equals("loot");
                double empty = loot && table.has("empty_weight") ? table.get("empty_weight").getAsDouble() : 0;
                List<Double> weights = new ArrayList<>();
                for (RewardTableEdit.Entry entry : entries) {
                    weights.add(entry.reward() == null ? 0 : entry.weight());
                }
                String picksKey = key + ">rolls";
                List<Integer> picks = com.kuronami.guide.progress.RewardRoll.decode(p.rewardRolls.get(picksKey));
                if (picks == null) {
                    com.kuronami.guide.progress.PityRules.Settings pity = loot
                            ? com.kuronami.guide.progress.PityRules.settings(table, weights) : null;
                    if (pity == null) {
                        picks = com.kuronami.guide.progress.RewardRoll.roll(weights, empty, loot,
                                intOf(table, "rolls", 1), () -> player.getRandom().nextDouble());
                    } else {
                        String tableId = ProgressService.str(rw, "table");
                        com.kuronami.guide.progress.PityRules.Result result =
                                com.kuronami.guide.progress.PityRules.roll(weights, empty, true,
                                        intOf(table, "rolls", 1), p.pity.getOrDefault(tableId, 0), pity,
                                        () -> player.getRandom().nextDouble());
                        picks = result.picks();
                        if (result.misses() <= 0) {
                            p.pity.remove(tableId);
                        } else {
                            p.pity.put(tableId, result.misses());
                        }
                    }
                    // decide and record before paying, so a failed entry does not make the next attempt roll again
                    p.rewardRolls.put(picksKey, com.kuronami.guide.progress.RewardRoll.encode(picks));
                }
                boolean paid = com.kuronami.guide.progress.RewardPayout.pay(p, key, picks,
                        (index, position) -> {
                            if (index < 0 || index >= entries.size()) {
                                return true;
                            }
                            JsonObject reward = entries.get(index).reward();
                            return reward == null || give(player, p, n, reward, -1, key + ">" + position, ignoreBlock);
                        });
                if (paid) {
                    p.rewardRolls.remove(picksKey);
                }
                return paid;
            }
        }
    }

    private static void advancement(ServerPlayer player, JsonObject rw) {
        ResourceLocation rl = ResourceIds.tryParse(ProgressService.str(rw, "advancement"));
        Advancement h = rl == null ? null : player.server.getAdvancements().getAdvancement(rl);
        if (h == null) {
            return;
        }
        String crit = ProgressService.str(rw, "criterion");
        AdvancementProgress prog = player.getAdvancements().getOrStartProgress(h);
        if (!crit.isEmpty()) {
            player.getAdvancements().award(h, crit);
            return;
        }
        for (String c : prog.getRemainingCriteria()) {
            player.getAdvancements().award(h, c);
        }
    }

    /**
     * Permanent attribute modifier with a fixed id per node and slot, so taking the same skill twice (or reloading)
     * replaces instead of stacking.
     */
    static void attribute(ServerPlayer player, String nodeKey, int slot, JsonObject rw) {
        ResourceLocation rl = ResourceIds.tryParse(ProgressService.str(rw, "attribute"));
        Holder<Attribute> attr = rl == null ? null
                : BuiltInRegistries.ATTRIBUTE.getHolder(ResourceKey.create(Registries.ATTRIBUTE, rl)).orElse(null);
        if (attr == null) {
            Constants.LOG.warn("Attribute '{}' does not exist", ProgressService.str(rw, "attribute"));
            return;
        }
        AttributeInstance inst = player.getAttribute(attr.value());
        if (inst == null) {
            return;
        }
        UUID id = modifierId(nodeKey, slot);
        double value = 0;
        JsonElement savedValue = rw.get("value");
        if (savedValue != null) {
            if (savedValue.isJsonPrimitive() && savedValue.getAsJsonPrimitive().isNumber()) {
                value = savedValue.getAsDouble();
            } else {
                Constants.LOG.warn("Attribute reward of {} has a value that is not a number; using 0", nodeKey);
            }
        }
        inst.removeModifier(id);
        inst.addPermanentModifier(new AttributeModifier(id, Constants.MOD_ID + ":" + modifierPath(nodeKey, slot),
                value, operation(ProgressService.str(rw, "operation"))));
    }

    /** The path of a node's attribute slot, as the 1.21 {@code kuronami_guide:<path>} modifier id's path. */
    private static String modifierPath(String nodeKey, int slot) {
        return (nodeKey.replace(':', '/') + "/" + slot).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
    }

    static UUID modifierId(String nodeKey, int slot) {
        return UUID.nameUUIDFromBytes((Constants.MOD_ID + ":" + modifierPath(nodeKey, slot))
                .getBytes(StandardCharsets.UTF_8));
    }

    private static AttributeModifier.Operation operation(String s) {
        return switch (s) {
            case "multiply_base", "addition_multiplied_base", "add_multiplied_base" -> AttributeModifier.Operation.MULTIPLY_BASE;
            case "multiply_total", "add_multiplied_total" -> AttributeModifier.Operation.MULTIPLY_TOTAL;
            default -> AttributeModifier.Operation.ADDITION;
        };
    }

    /**
     * Pufferfish's Skills' scoreboard reward: set the player's score (not add to it), so claiming twice gives the same
     * number. {@code objective} is the current key; {@code scoreboard} is the name books written before it used.
     */
    private static void scoreboard(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, JsonObject rw) {
        if (n.chapter.isSkills()) {
            // Pufferfish's Skills' ScoreboardReward sets the count of unlocked instances of the definition
            setScoreboard(player, rw, ProgressRules.definitionCount(p, n));
        } else {
            setScoreboard(player, rw, intOf(rw, "value", intOf(rw, "amount", 0)));
        }
    }

    private static void setScoreboard(ServerPlayer player, JsonObject rw, int value) {
        String name = ProgressService.str(rw, "objective");
        if (name.isEmpty()) {
            name = ProgressService.str(rw, "scoreboard");
        }
        if (name.isEmpty()) {
            return;
        }
        var objective = player.getScoreboard().getObjective(name);
        if (objective != null) {
            player.getScoreboard().getOrCreatePlayerScore(player.getStringUUID(), objective).setScore(value);
        }
    }

    /** Puts the scoreboard rewards of the ranks this player took back to their definition count. */
    private static void updateScoreboard(ServerPlayer player, PlayerProgress p, ProgressModel.Node n, int taken) {
        if (!n.chapter.isSkills() || taken <= 0) {
            return;
        }
        int count = ProgressRules.definitionCount(p, n);
        int ranks = Math.max(1, Math.min(taken, Math.max(1, n.ranks)));
        for (int rank = 0; rank < ranks; rank++) {
            for (JsonObject rw : rewardsOfRank(n, rank)) {
                if (ProgressService.type(rw).equals("scoreboard")) {
                    setScoreboard(player, rw, count);
                }
            }
        }
    }

    private static String pointsChapter(ProgressModel.Node n, JsonObject rw) {
        String c = ProgressService.str(rw, "chapter");
        if (c.isEmpty()) {
            return ProgressRules.key(n.chapter);
        }
        ProgressModel.Chapter target = ProgressService.rules().model().chapters.get(c);
        return target == null ? c : ProgressRules.key(target);
    }

    private static int intOf(JsonObject o, String k, int def) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber()
                ? (int) o.get(k).getAsDouble() : def;
    }
}
