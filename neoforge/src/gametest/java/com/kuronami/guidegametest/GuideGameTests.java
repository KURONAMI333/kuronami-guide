package com.kuronami.guidegametest;

import com.kuronami.guide.CommonClass;
import com.kuronami.guide.api.EventSpec;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.PartDataContext;
import com.kuronami.guide.client.EmbeddedRecipe;
import com.kuronami.guide.client.RecipeViewer;
import com.kuronami.guide.network.ActionPayload;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartEventPayload;
import com.kuronami.guide.network.PartTagBytes;
import com.google.gson.JsonParser;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.server.PartDataService;
import com.kuronami.guide.server.PartyActions;
import com.kuronami.guide.server.ProgressService;
import com.kuronami.guidegametest.addon.AddonIds;
import com.kuronami.guidegametest.addon.TrialState;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Optional;
import java.util.UUID;

/** Uses the test data pack under {@code data/kuronami_guide_gametest/kuronami_guide/}. */
@GameTestHolder("kuronami_guide")
@PrefixGameTestTemplate(false)
public final class GuideGameTests {

    private static final String Q = "kuronami_guide_gametest:quests/";
    private static final String S = "kuronami_guide_gametest:skills";
    private static final String HELD = "kuronami_guide_gametest:held/logs";
    private static final String T = "kuronami_guide_gametest:types/";
    private static final String A = "kuronami_guide_gametest:v2_attrs/";
    private static final String LA = "kuronami_guide_gametest:locked_attrs/";
    private static final String AD = "kuronami_guide_gametest:addon/";
    private static final String PROBE = "kuronami_guide_gametest:addonprobe/";
    private static final BlockPos POS = new BlockPos(1, 1, 1);

    private static double addonEventCount(ServerPlayer p, ResourceLocation event) {
        return GuideApi.progress(p).value(AddonIds.eventValue(event));
    }

    private static boolean addonCompleted(ServerPlayer p, String key) {
        return ProgressService.progress(p).completed.contains(key);
    }

    private static long addonTask(ServerPlayer p, String key, int index) {
        return ProgressService.progress(p).task(key, index);
    }

    /**
     * A plain ServerPlayer with a real (embedded) connection. GameTest's own mock player is an anonymous ServerPlayer
     * subclass; KQT treats subclasses as machine stand-ins and gives them no progress record (FakePlayers), which made
     * every GameTest fail. The test side creates the exact class a person has, so nothing in the game changes.
     */
    private static ServerPlayer realPlayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "test-mock-player");
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer p = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        return p;
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer p = realPlayer(helper);
        p.setGameMode(GameType.SURVIVAL);
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(POS));
        p.moveTo(at.x, at.y, at.z);
        return p;
    }

    private static void act(ServerPlayer p, String action, String node, int index) {
        CommonClass.onAction(p, new ActionPayload(action, node, index));
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        return p.getInventory().countItem(item);
    }

    /** Removes up to {@code amount} of an item from the player's inventory (main slots and hotbar). */
    private static void take(ServerPlayer p, net.minecraft.world.item.Item item, int amount) {
        var inv = p.getInventory();
        for (int s = 0; s < inv.getContainerSize() && amount > 0; s++) {
            ItemStack st = inv.getItem(s);
            if (!st.isEmpty() && st.is(item)) {
                int n = Math.min(st.getCount(), amount);
                st.shrink(n);
                amount -= n;
            }
        }
    }

    /** Holding the items completes the quest; the reward waits for the claim; requirements open the next quests. */
    @GameTest(template = "empty3x3x3")
    public static void itemTaskThenClaim(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        p.getInventory().add(new ItemStack(Items.IRON_INGOT, 2));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.completed.contains(Q + "ingots"), "completed with 2 of 3 ingots");
        helper.assertTrue(pr.task(Q + "ingots", 0) == 2, "task counter should be 2, was " + pr.task(Q + "ingots", 0));
        p.getInventory().add(new ItemStack(Items.IRON_INGOT, 1));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(Q + "ingots"), "not completed with 3 ingots");
        helper.assertTrue(count(p, Items.DIAMOND) == 0, "reward given before claiming");
        helper.assertTrue(count(p, Items.IRON_INGOT) == 3, "non-consuming task took the items");
        act(p, "claim", Q + "ingots", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.DIAMOND) == 2, "claim did not give 2 diamonds");
        act(p, "claim", Q + "ingots", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.DIAMOND) == 2, "claimed twice");
        // the checkmark quest opened by "ingots": auto reward of 10 xp
        int xp = p.totalExperience;
        act(p, "check", Q + "tick", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(Q + "tick") && pr.claimed.contains(Q + "tick"), "checkmark + auto reward failed");
        helper.assertTrue(p.totalExperience == xp + 10, "auto xp reward missing");
        helper.succeed();
    }

    /** Claiming before completion pays nothing and does not mark the quest as claimed. */
    @GameTest(template = "empty3x3x3")
    public static void claimBeforeCompletionPaysNothing(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        // Do not give any iron ingots - try to claim immediately
        act(p, "claim", Q + "ingots", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.DIAMOND) == 0, "claim paid diamonds before completion");
        helper.assertTrue(!pr.claimed.contains(Q + "ingots"), "claimed set before completion");
        helper.succeed();
    }

    /** A locked quest's tasks do not move; a consuming task takes items only on submit. */
    @GameTest(template = "empty3x3x3")
    public static void submitConsumesOnlyWhenOpen(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        p.getInventory().add(new ItemStack(Items.GOLD_INGOT, 5));
        act(p, "submit", Q + "hand_in", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.GOLD_INGOT) == 5, "submitted to a locked quest");
        act(p, "check", Q + "tick", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.completed.contains(Q + "tick"), "checked a locked quest");
        p.getInventory().add(new ItemStack(Items.IRON_INGOT, 3));
        ProgressService.checkNow(p);
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.GOLD_INGOT) == 5, "consuming task took items without submit");
        act(p, "submit", Q + "hand_in", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.GOLD_INGOT) == 3, "submit should take exactly 2, left " + count(p, Items.GOLD_INGOT));
        helper.assertTrue(pr.completed.contains(Q + "hand_in"), "hand_in not completed");
        act(p, "claim", Q + "hand_in", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(p.getTags().contains("pp_cmd"), "command reward did not run");
        helper.succeed();
    }

    /** Kills count; an exclusive pick closes the other side; a quest without tasks completes and auto-claims. */
    @GameTest(template = "empty3x3x3")
    public static void killExclusiveAndFree(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        Zombie z = helper.spawn(EntityType.ZOMBIE, POS);
        CommonClass.onKill(p, z);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(Q + "zombie"), "kill task not completed");
        act(p, "check", Q + "left", 0);
        act(p, "check", Q + "right", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(Q + "left") && !pr.completed.contains(Q + "right"), "exclusive group not enforced");
        helper.assertTrue(pr.completed.contains(Q + "free") && count(p, Items.APPLE) == 1, "task-less quest did not complete with auto reward");
        z.discard();
        helper.succeed();
    }

    /** A choice table needs a pick; the pick decides the reward. */
    @GameTest(template = "empty3x3x3")
    public static void choiceReward(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        act(p, "check", Q + "pick", 0);
        act(p, "claim_all", "", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.claimed.contains(Q + "pick"), "choice reward claimed without a pick");
        act(p, "claim", Q + "pick", 1);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.LAPIS_LAZULI) == 5 && count(p, Items.EMERALD) == 0, "wrong choice given");
        helper.succeed();
    }

    /** Mining logs and ripe wheat gives experience with Pufferfish's Skills' conditions; points buy skills with attributes. */
    @GameTest(template = "empty3x3x3")
    public static void skillExperienceAndTake(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        CommonClass.onBlockBroken(p, Blocks.STONE.defaultBlockState());
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(S, 0.0) == 0 && pr.level.getOrDefault(S, 0) == 0, "stone gave experience");
        CommonClass.onBlockBroken(p, Blocks.WHEAT.defaultBlockState());
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(S, 0.0) == 0, "unripe wheat gave experience");
        CommonClass.onBlockBroken(p, Blocks.OAK_LOG.defaultBlockState());
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(S, 0.0) == 5, "log should give 5, got " + pr.xp.get(S));
        CommonClass.onBlockBroken(p, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.level.getOrDefault(S, 0) == 1 && pr.xp.getOrDefault(S, 0.0) == 5,
                "ripe wheat should level up once (level " + pr.level.get(S) + ", xp " + pr.xp.get(S) + ")");
        double health = p.getAttributeValue(Attributes.MAX_HEALTH);
        act(p, "take", S + "/next", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.taken.containsKey(S + "/next"), "took a locked skill");
        act(p, "take", S + "/root", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.taken.getOrDefault(S + "/root", 0) == 1, "root not taken");
        helper.assertTrue(p.getAttributeValue(Attributes.MAX_HEALTH) == health + 2, "attribute reward missing");
        act(p, "take", S + "/next", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.taken.containsKey(S + "/next"), "took a skill without points");
        helper.succeed();
    }

    /** The mixins fire: crafting, smelting, eating and fishing give experience (separate chapter, 1000 per level). */
    @GameTest(template = "empty3x3x3")
    public static void mixinSources(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        String c = "kuronami_guide_gametest:crafts";
        var result = new net.minecraft.world.inventory.ResultContainer();
        var craft = new net.minecraft.world.inventory.ResultSlot(p, new net.minecraft.world.inventory.TransientCraftingContainer(p.inventoryMenu, 2, 2),
                result, 0, 0, 0);
        result.setItem(0, new ItemStack(Items.STICK, 4));
        craft.onTake(p, craft.remove(4));
        // the second call of a partial shift-click comes with removeCount already 0 and must not count again
        craft.onTake(p, new ItemStack(Items.STICK, 2));
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(c, 0.0) == 1, "craft gave " + pr.xp.get(c));
        var furnaceInv = new net.minecraft.world.SimpleContainer(3);
        var furnace = new net.minecraft.world.inventory.FurnaceResultSlot(p, furnaceInv, 2, 0, 0);
        furnaceInv.setItem(2, new ItemStack(Items.IRON_INGOT));
        furnace.onTake(p, furnace.remove(1));
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(c, 0.0) == 21, "smelt: " + pr.xp.get(c));
        ItemStack bread = new ItemStack(Items.BREAD);
        p.eat(p.level(), bread, bread.get(net.minecraft.core.component.DataComponents.FOOD));
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(c, 0.0) == 521, "bread (5 nutrition) should add 500: " + pr.xp.get(c));
        var hook = new net.minecraft.world.entity.projectile.FishingHook(p, p.level(), 0, 0);
        net.minecraft.advancements.CriteriaTriggers.FISHING_ROD_HOOKED.trigger(p, new ItemStack(Items.FISHING_ROD), hook,
                java.util.List.of(new ItemStack(Items.COD)));
        hook.discard();
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.level.getOrDefault(c, 0) == 1 && pr.xp.getOrDefault(c, 0.0) == 521, "fish should level up: level "
                + pr.level.get(c) + " xp " + pr.xp.get(c));
        helper.succeed();
    }

    private static void levels(ServerPlayer p, int n) {
        for (int i = 0; i < n * 2; i++) {
            CommonClass.onBlockBroken(p, Blocks.OAK_LOG.defaultBlockState());
        }
    }

    /** Pufferfish's Skills command rewards: taking runs unlock_command, a respec runs lock_command and drops tag rewards. */
    @GameTest(template = "empty3x3x3")
    public static void unlockAndLockCommands(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        act(p, "take", "kuronami_guide_gametest:staged/gate", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.taken.getOrDefault("kuronami_guide_gametest:staged/gate", 0) == 1, "skill with a starting point not taken");
        helper.assertTrue(p.getTags().contains("qt_unlocked"), "unlock_command did not run");
        helper.assertTrue(p.getTags().contains("qt_tagged"), "tag reward not given");
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(2).withSuppressedOutput(),
                "kguide respec @s kuronami_guide_gametest:staged");
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.taken.containsKey("kuronami_guide_gametest:staged/gate"), "respec did not give the skill back");
        helper.assertTrue(!p.getTags().contains("qt_unlocked"), "lock_command did not run on respec");
        helper.assertTrue(!p.getTags().contains("qt_tagged"), "tag reward not removed on respec");
        helper.succeed();
    }

    /** Ranked skills: a partly ranked node stays open (not done) and keeps earning; ranks stack; respawn restores modifiers. */
    @GameTest(template = "empty3x3x3")
    public static void ranksAndRespawn(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        levels(p, 1);
        double armor = p.getAttributeValue(Attributes.ARMOR);
        act(p, "take", S + "/ranked", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.taken.getOrDefault(S + "/ranked", 0) == 1, "first rank not taken");
        helper.assertTrue(ProgressService.rules().state(pr, ProgressService.rules().model().nodes.get(S + "/ranked"))
                == com.kuronami.guide.progress.ProgressRules.State.OPEN, "partly ranked node without points should be OPEN");
        levels(p, 1);
        act(p, "take", S + "/ranked", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.taken.getOrDefault(S + "/ranked", 0) == 2, "second rank not taken");
        helper.assertTrue(p.getAttributeValue(Attributes.ARMOR) == armor + 3, "ranks should stack to +3 armor, got "
                + (p.getAttributeValue(Attributes.ARMOR) - armor));
        // respawn copies only base values: simulate by removing our modifiers, then the respawn hook puts them back
        var inst = p.getAttribute(Attributes.ARMOR);
        inst.getModifiers().stream().map(m -> m.id()).toList().forEach(inst::removeModifier);
        helper.assertTrue(p.getAttributeValue(Attributes.ARMOR) == armor, "modifiers not removed");
        CommonClass.onRespawn(p, false);
        helper.assertTrue(p.getAttributeValue(Attributes.ARMOR) == armor + 3, "respawn did not restore skill modifiers");
        helper.succeed();
    }

    /** A node with tasks inside a skill chapter is claimed like a quest; "take" on it does nothing (no repeated rewards). */
    @GameTest(template = "empty3x3x3")
    public static void questInSkillChapter(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        act(p, "check", S + "/quest_in_skill", 0);
        int xp = p.totalExperience;
        act(p, "take", S + "/quest_in_skill", 0);
        act(p, "take", S + "/quest_in_skill", 0);
        // v2: taken means "stage completed"; a node with tasks completes stage 0 on check, so take does not apply
        // verify XP unchanged and no reward from take
        helper.assertTrue(p.totalExperience == xp, "take should not give xp on a task node");
        act(p, "claim", S + "/quest_in_skill", -1);
        act(p, "claim", S + "/quest_in_skill", -1);
        helper.assertTrue(p.totalExperience == xp + 7, "claim should give 7 xp once");
        helper.succeed();
    }

    /** An out-of-range choice keeps the quest claimable instead of swallowing the reward. */
    @GameTest(template = "empty3x3x3")
    public static void badChoiceIndex(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        act(p, "check", Q + "pick", 0);
        act(p, "claim", Q + "pick", 7);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.claimed.contains(Q + "pick"), "claimed with an invalid choice");
        act(p, "claim", Q + "pick", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.EMERALD) == 1, "valid choice after an invalid one failed");
        helper.succeed();
    }

    /** Damage taken and dealt, healing and statistics give experience through the real game paths. */
    @GameTest(template = "empty3x3x3")
    public static void bodySources(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        String c = "kuronami_guide_gametest:body";
        // fresh players are spawn-protected; falling out of the world bypasses that (and armour)
        p.hurt(p.damageSources().fellOutOfWorld(), 2);
        pr = ProgressService.progress(p);
        double afterHurt = pr.xp.getOrDefault(c, 0.0);
        helper.assertTrue(afterHurt == 2000, "take_damage 2 should give 2000, got " + afterHurt);
        p.heal(1);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(c, 0.0) == afterHurt + 10, "heal 1 should give 10: " + pr.xp.get(c));
        p.awardStat(net.minecraft.stats.Stats.JUMP);
        p.awardStat(net.minecraft.stats.Stats.WALK_ONE_CM, 50);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.xp.getOrDefault(c, 0.0) == afterHurt + 11, "only the jump stat should count: " + pr.xp.get(c));
        Zombie z = helper.spawn(EntityType.ZOMBIE, POS);
        z.hurt(p.damageSources().playerAttack(p), 3);
        pr = ProgressService.progress(p);
        double dealt = pr.xp.getOrDefault(c, 0.0) - afterHurt - 11;
        helper.assertTrue(dealt > 0 && dealt <= 300, "deal_damage should give up to 300 (3 minus armour) * 100, got " + dealt);
        z.discard();
        helper.succeed();
    }

    private static int cmd(ServerPlayer p, String command) {
        var src = p.createCommandSourceStack().withPermission(2).withSuppressedOutput();
        try {
            return p.server.getCommands().getDispatcher().execute(command, src);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException(command + ": " + e.getMessage(), e);
        }
    }

    /** A repeatable quest starts over after each claim, up to its max. */
    @GameTest(template = "empty3x3x3")
    public static void repeatable(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        // v2: repeat requires crossing a tick boundary; chain with runAfterDelay(1)
        helper.runAfterDelay(1, () -> {
            act(p, "check", Q + "daily", 0);
            act(p, "claim", Q + "daily", -1);
            helper.runAfterDelay(1, () -> {
                act(p, "check", Q + "daily", 0);
                act(p, "claim", Q + "daily", -1);
                helper.runAfterDelay(1, () -> {
                    // third iteration should be rejected (max 2)
                    act(p, "check", Q + "daily", 0);
                    act(p, "claim", Q + "daily", -1);
                    PlayerProgress pr = ProgressService.progress(p);
                    helper.assertTrue(count(p, Items.BREAD) == 2, "max 2 should give 2 breads, got " + count(p, Items.BREAD));
                    helper.assertTrue(pr.claimed.contains(Q + "daily"), "after the last repeat the quest should stay claimed");
                    helper.succeed();
                });
            });
        });
    }

    /** Admin commands: complete, reset, points, experience, respec (with attribute removal). */
    @GameTest(template = "empty3x3x3")
    public static void commands(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        cmd(p, "kguide complete @s " + Q + "ingots");
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(Q + "ingots"), "complete did not complete");
        cmd(p, "kguide reset @s " + Q + "ingots");
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.completed.contains(Q + "ingots") && pr.task(Q + "ingots", 0) == 0, "reset node failed");
        cmd(p, "kguide points @s " + S + " 2");
        double health = p.getAttributeValue(Attributes.MAX_HEALTH);
        act(p, "take", S + "/root", 0);
        act(p, "take", S + "/next", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.taken.containsKey(S + "/root") && pr.taken.containsKey(S + "/next"), "points command did not give 2 points");
        helper.assertTrue(p.getAttributeValue(Attributes.MAX_HEALTH) == health + 2, "root attribute missing");
        cmd(p, "kguide respec @s " + S);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.taken.isEmpty() && pr.spent.getOrDefault(S, 0) == 0, "respec did not refund");
        helper.assertTrue(p.getAttributeValue(Attributes.MAX_HEALTH) == health, "respec left the attribute");
        cmd(p, "kguide experience @s " + S + " 25");
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.level.getOrDefault(S, 0) == 2 && pr.xp.getOrDefault(S, 0.0) == 5, "experience command: level "
                + pr.level.get(S) + " xp " + pr.xp.get(S));
        // death loses the experience towards the next level ("reset_on_death"), not levels
        CommonClass.onRespawn(p, true);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.level.getOrDefault(S, 0) == 2 && pr.xp.getOrDefault(S, 0.0) == 0, "reset_on_death failed");
        cmd(p, "kguide reset @s");
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.level.isEmpty() && pr.bonus.isEmpty() && pr.completed.isEmpty(), "full reset failed");
        helper.succeed();
    }

    /** A repeat keeps the quests after it open; item tasks of repeatable quests are hand-ins, so held items do not loop. */
    @GameTest(template = "empty3x3x3")
    public static void repeatKeepsDependents(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        act(p, "check", Q + "daily", 0);
        act(p, "claim", Q + "daily", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.completed.contains(Q + "daily"), "daily should have started over");
        act(p, "check", Q + "after_daily", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(Q + "after_daily"), "quest after a repeated one got locked again");
        p.getInventory().add(new ItemStack(Items.WHEAT, 10));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(!pr.completed.contains(Q + "wheat_again"), "repeatable item task completed from held items");
        act(p, "submit", Q + "wheat_again", 0);
        act(p, "claim", Q + "wheat_again", -1);
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(count(p, Items.WHEAT) == 8 && !pr.completed.contains(Q + "wheat_again"), "hand-in or repeat wrong: wheat "
                + count(p, Items.WHEAT));
        helper.succeed();
    }

    /** Resetting one skill node gives its points back; "complete" on a task-less quest runs its automatic rewards. */
    @GameTest(template = "empty3x3x3")
    public static void resetNodeRefunds(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        cmd(p, "kguide points @s " + S + " 1");
        act(p, "take", S + "/root", 0);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.spent.getOrDefault(S, 0) == 1, "root not bought");
        cmd(p, "kguide reset @s " + S + "/root");
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.spent.getOrDefault(S, 0) == 0 && !pr.taken.containsKey(S + "/root"), "node reset did not refund");
        act(p, "check", Q + "left", 0);
        cmd(p, "kguide reset @s " + Q + "free");
        cmd(p, "kguide complete @s " + Q + "free");
        helper.assertTrue(count(p, Items.APPLE) >= 1, "complete on a task-less quest skipped its auto reward");
        helper.succeed();
    }

    /** A trophy reward without Kuronami's Trophies installed does nothing and does not block the other rewards. */
    @GameTest(template = "empty3x3x3")
    public static void trophyWithoutTrophyMod(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        act(p, "check", Q + "trophy_q", 0);
        act(p, "claim", Q + "trophy_q", -1);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.claimed.contains(Q + "trophy_q") && count(p, Items.STICK) == 1, "claim with a trophy reward failed");
        helper.succeed();
    }

    /** A non-consuming item task shows what is held now: it falls when items leave the inventory. */
    @GameTest(template = "empty3x3x3")
    public static void heldItemTaskGoesDown(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        p.getInventory().add(new ItemStack(Items.OAK_LOG, 2));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(HELD, 0) == 2, "counter should be 2, was " + pr.task(HELD, 0));
        take(p, Items.OAK_LOG, 1);
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(HELD, 0) == 1, "counter should fall to 1 after removing a log, was " + pr.task(HELD, 0));
        p.getInventory().add(new ItemStack(Items.OAK_LOG, 2));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(HELD, 0) == 3, "counter should be 3 after holding 3, was " + pr.task(HELD, 0));
        helper.succeed();
    }

    /** A fluid task counts the fluid held: an empty bucket is nothing, a water bucket is 1000 mB (one bucket). */
    @GameTest(template = "empty3x3x3")
    public static void fluidTask(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        p.getInventory().add(new ItemStack(Items.BUCKET));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "fluid_q", 0) == 0 && !pr.completed.contains(T + "fluid_q"),
                "an empty bucket counted as water: " + pr.task(T + "fluid_q", 0));
        p.getInventory().add(new ItemStack(Items.WATER_BUCKET));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "fluid_q", 0) == 1000, "a water bucket should be 1000 mB, was " + pr.task(T + "fluid_q", 0));
        helper.assertTrue(pr.completed.contains(T + "fluid_q"), "fluid task not completed at 1000 mB");
        helper.succeed();
    }

    /** An energy task reads the fullest carried store; the companion mod gives a redstone block a full 1000 FE. */
    @GameTest(template = "empty3x3x3")
    public static void energyTask(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        p.getInventory().add(new ItemStack(Items.REDSTONE));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "energy_q", 0) == 0 && !pr.completed.contains(T + "energy_q"),
                "an item without energy counted: " + pr.task(T + "energy_q", 0));
        p.getInventory().add(new ItemStack(Items.REDSTONE_BLOCK));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "energy_q", 0) == 1000, "the 1000 FE store should count, was " + pr.task(T + "energy_q", 0));
        helper.assertTrue(pr.completed.contains(T + "energy_q"), "energy task not completed at 1000 FE");
        helper.succeed();
    }

    /** An observation task needs the target under the crosshair for its ticks in a row; looking away resets the run. */
    @GameTest(template = "empty3x3x3")
    public static void observationTask(GameTestHelper helper) {
        ServerPlayer p = realPlayer(helper);
        p.setGameMode(GameType.SURVIVAL);
        BlockPos stone = new BlockPos(1, 2, 1);
        helper.setBlock(stone, Blocks.STONE);
        // stand half a block south of the stone with the eyes at its middle (eye height 1.62), looking straight north
        BlockPos abs = helper.absolutePos(stone);
        p.moveTo(abs.getX() + 0.5, abs.getY() - 1.12, abs.getZ() - 0.5, 0.0F, 0.0F);
        PlayerProgress pr = ProgressService.progress(p);
        ProgressService.checkNow(p);
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "observe_q", 0) == 2 && pr.completed.contains(T + "observe_q"),
                "two ticks in a row should complete the task, was " + pr.task(T + "observe_q", 0));
        // a miss starts the run over instead of leaving it to finish later
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        long run = pr.task(T + "observe_reset_q", 0);
        helper.assertTrue(run >= 1 && !pr.completed.contains(T + "observe_reset_q"),
                "looking at the block should count towards the 200 tick task, was " + run);
        p.moveTo(abs.getX() + 0.5, abs.getY() - 1.12, abs.getZ() + 1.5, 0.0F, 0.0F);
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "observe_reset_q", 0) == 0, "a miss should start the run over, was " + pr.task(T + "observe_reset_q", 0));
        helper.succeed();
    }

    private static double maxHealth(ServerPlayer p) {
        return p.getAttributeValue(Attributes.MAX_HEALTH);
    }

    /** A v2 skill's attribute reward comes on take, survives a reapply, goes on respec and comes back on a retake. */
    @GameTest(template = "empty3x3x3")
    public static void v2SkillAttributeFollowsTakeAndRespec(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        helper.assertTrue(maxHealth(p) == 20, "base max health should be 20, was " + maxHealth(p));
        act(p, "take", A + "skill", 0);
        helper.assertTrue(maxHealth(p) == 22, "take did not add 2 max health, was " + maxHealth(p));
        CommonClass.onRespawn(p, false);
        helper.assertTrue(maxHealth(p) == 22, "reapply after take lost or doubled it: " + maxHealth(p));
        cmd(p, "kguide respec @s kuronami_guide_gametest:v2_attrs");
        helper.assertTrue(maxHealth(p) == 20, "respec left the attribute: " + maxHealth(p));
        act(p, "take", A + "skill", 0);
        helper.assertTrue(maxHealth(p) == 22, "retake did not add it again: " + maxHealth(p));
        helper.succeed();
    }

    /** A v2 claim's attribute reward comes on the claim, and a reapply keeps exactly one copy. */
    @GameTest(template = "empty3x3x3")
    public static void v2ClaimAttributeFollowsClaim(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        act(p, "check", A + "gift", 0);
        act(p, "claim", A + "gift", -1);
        helper.assertTrue(maxHealth(p) == 22, "claim did not add 2 max health, was " + maxHealth(p));
        CommonClass.onRespawn(p, false);
        helper.assertTrue(maxHealth(p) == 22, "reapply after claim lost or doubled it: " + maxHealth(p));
        helper.succeed();
    }

    /** Resetting one v2 item runs without an error and takes its attribute reward back. */
    @GameTest(template = "empty3x3x3")
    public static void v2ResetAttributeGoesBack(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        act(p, "check", A + "gift", 0);
        act(p, "claim", A + "gift", -1);
        helper.assertTrue(maxHealth(p) == 22, "claim did not add 2 max health, was " + maxHealth(p));
        cmd(p, "kguide reset @s " + A + "gift");
        helper.assertTrue(maxHealth(p) == 20, "reset left the attribute: " + maxHealth(p));
        helper.succeed();
    }

    /** A v2 skill's tag comes with the take and goes with an admin reset. */
    @GameTest(template = "empty3x3x3")
    public static void v2ResetTakesTheTagBack(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        String tag = "kuronami_guide_gametest:marked";
        helper.assertFalse(p.getTags().contains(tag), "the player started with the tag");
        act(p, "take", A + "marked", 0);
        helper.assertTrue(p.getTags().contains(tag), "take did not add the tag");
        cmd(p, "kguide reset @s " + A + "marked");
        helper.assertFalse(p.getTags().contains(tag), "reset left the tag");
        helper.succeed();
    }

    /** Two max health +2 rewards of one v2 item are two modifiers: paid, put back and reset as a pair. */
    @GameTest(template = "empty3x3x3")
    public static void v2TwoSameAttributeRewardsKeepTheirOwnSlots(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        helper.assertTrue(maxHealth(p) == 20, "base max health should be 20, was " + maxHealth(p));
        act(p, "check", A + "dual_attr", 0);
        act(p, "claim", A + "dual_attr", -1);
        helper.assertTrue(maxHealth(p) == 24, "two +2 rewards should give 24, was " + maxHealth(p));
        CommonClass.onRespawn(p, false);
        helper.assertTrue(maxHealth(p) == 24, "putting back changed max health: " + maxHealth(p));
        cmd(p, "kguide reset @s " + A + "dual_attr");
        helper.assertTrue(maxHealth(p) == 20, "reset left a modifier: " + maxHealth(p));
        helper.succeed();
    }

    /** A repeating v2 item keeps the attribute it paid once its next round clears the marks; a reset takes it back. */
    @GameTest(template = "empty3x3x3")
    public static void v2RepeatingItemKeepsItsAttributeAcrossRounds(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        helper.assertTrue(maxHealth(p) == 20, "base max health should be 20, was " + maxHealth(p));
        act(p, "check", A + "repeat_attr", 0);
        act(p, "claim", A + "repeat_attr", -1);
        helper.assertTrue(maxHealth(p) == 22, "the claim did not add 2 max health: " + maxHealth(p));
        int rounds = ProgressService.progress(p).repeats.getOrDefault(A + "repeat_attr", 0);
        helper.assertTrue(rounds >= 1, "the claim did not start the next round: " + rounds);
        CommonClass.onRespawn(p, false);
        helper.assertTrue(maxHealth(p) == 22, "putting back after the next round started gave " + maxHealth(p));
        cmd(p, "kguide reset @s " + A + "repeat_attr");
        helper.assertTrue(maxHealth(p) == 20, "reset left the attribute: " + maxHealth(p));
        CommonClass.onRespawn(p, false);
        helper.assertTrue(maxHealth(p) == 20, "putting back after a reset gave " + maxHealth(p));
        helper.succeed();
    }

    /** A locked chapter does not reapply v2 attribute rewards on respawn/login (中2). */
    @GameTest(template = "empty3x3x3")
    public static void v2LockedChapterDoesNotReapplyAttribute(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        helper.assertTrue(maxHealth(p) == 20, "base max health should be 20, was " + maxHealth(p));
        // Unlock the chapter first (it starts locked by default)
        cmd(p, "kguide unlock @s kuronami_guide_gametest:locked_attrs");
        // Take the skill to get the attribute
        act(p, "take", LA + "locked_skill", 0);
        helper.assertTrue(maxHealth(p) == 22, "take did not add 2 max health, was " + maxHealth(p));
        // Lock the chapter again - this should revoke the attribute
        cmd(p, "kguide lock @s kuronami_guide_gametest:locked_attrs");
        helper.assertTrue(maxHealth(p) == 20, "lock did not remove the attribute, was " + maxHealth(p));
        // Respawn should NOT reapply the attribute because the chapter is locked
        CommonClass.onRespawn(p, false);
        helper.assertTrue(maxHealth(p) == 20, "reapply after lock gave attribute back: " + maxHealth(p));
        // Unlock again should reapply the attribute
        cmd(p, "kguide unlock @s kuronami_guide_gametest:locked_attrs");
        helper.assertTrue(maxHealth(p) == 22, "unlock did not reapply the attribute: " + maxHealth(p));
        helper.succeed();
    }

    /** A shared repeating v2 item with team:false attribute only reapplies for players who claimed it (推測4). */
    @GameTest(template = "empty3x3x3")
    public static void v2RepeatableTeamFalseAttributePerPlayer(GameTestHelper helper) {
        ServerPlayer p1 = player(helper);
        ServerPlayer p2 = player(helper);
        String chapter = "kuronami_guide_gametest:repeatable_team_false_attrs";
        String item = chapter + "/shared_repeat_attr";
        helper.assertTrue(maxHealth(p1) == 20, "p1 base max health should be 20, was " + maxHealth(p1));
        helper.assertTrue(maxHealth(p2) == 20, "p2 base max health should be 20, was " + maxHealth(p2));
        // p1 claims the reward, p2 does not
        act(p1, "check", item, 0);
        act(p1, "claim", item, -1);
        helper.assertTrue(maxHealth(p1) == 22, "p1 claim did not add 2 max health: " + maxHealth(p1));
        helper.assertTrue(maxHealth(p2) == 20, "p2 should not have the attribute yet: " + maxHealth(p2));
        // Next round starts (p1's claim advances the shared repeat count)
        int rounds = ProgressService.progress(p1).repeats.getOrDefault(item, 0);
        helper.assertTrue(rounds >= 1, "the claim did not start the next round: " + rounds);
        // Respawn - only p1 should get the attribute reapplied
        CommonClass.onRespawn(p1, false);
        CommonClass.onRespawn(p2, false);
        helper.assertTrue(maxHealth(p1) == 22, "p1 reapply lost the attribute: " + maxHealth(p1));
        helper.assertTrue(maxHealth(p2) == 20, "p2 should not get attribute they didn't claim: " + maxHealth(p2));
        // Admin reset clears both
        cmd(p1, "kguide reset @s " + item);
        helper.assertTrue(maxHealth(p1) == 20, "reset left p1's attribute: " + maxHealth(p1));
        helper.assertTrue(maxHealth(p2) == 20, "p2 should still be at base: " + maxHealth(p2));
        CommonClass.onRespawn(p1, false);
        CommonClass.onRespawn(p2, false);
        helper.assertTrue(maxHealth(p1) == 20, "p1 reapply after reset gave attribute: " + maxHealth(p1));
        helper.assertTrue(maxHealth(p2) == 20, "p2 reapply after reset gave attribute: " + maxHealth(p2));
        helper.succeed();
    }

    /** A break task counts blocks broken in the real game path, and stops at its target. */
    @GameTest(template = "empty3x3x3")
    public static void breakTask(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        PlayerProgress pr = ProgressService.progress(p);
        helper.setBlock(POS, Blocks.DIRT);
        p.gameMode.destroyBlock(helper.absolutePos(POS));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "break_q", 0) == 0, "dirt counted for a stone task: " + pr.task(T + "break_q", 0));
        for (int i = 0; i < 2; i++) {
            helper.setBlock(POS, Blocks.STONE);
            p.gameMode.destroyBlock(helper.absolutePos(POS));
        }
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.completed.contains(T + "break_q"), "break task not completed after 2 stone: " + pr.task(T + "break_q", 0));
        helper.setBlock(POS, Blocks.STONE);
        p.gameMode.destroyBlock(helper.absolutePos(POS));
        ProgressService.checkNow(p);
        pr = ProgressService.progress(p);
        helper.assertTrue(pr.task(T + "break_q", 0) == 2, "the counter should stay at the target, was " + pr.task(T + "break_q", 0));
        helper.succeed();
    }

    /**
     * A joining player is marked for the first send even though the data pack sync that runs the join check comes
     * before the player is in the player list (2026-12-02: the book was empty right after joining until some later
     * change, because the team lookup found nobody to mark).
     */
    @GameTest(template = "empty3x3x3")
    public static void joinMarksThePlayerForTheFirstView(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        long marks = ProgressService.revision(p.getUUID());
        helper.assertTrue(marks > 0, "the join should mark the player for sending, marks were " + marks);
        helper.succeed();
    }

    // ---------------------------------------------------------------- data-pack口: progress condition + item_stage trigger

    private static final net.minecraft.resources.ResourceLocation STAGE_PREDICATE =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("kuronami_guide_gametest", "stage_reached");
    private static final net.minecraft.resources.ResourceLocation STAGE_ADVANCEMENT =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("kuronami_guide_gametest", "stage_reached");

    /** The score the item_stage advancement's reward function counts grants on (tests share one scoreboard). */
    private static void ensureStageScore(ServerPlayer p) {
        if (p.getServer().getScoreboard().getObjective("kg_stage") == null) {
            cmd(p, "scoreboard objectives add kg_stage dummy");
        }
        cmd(p, "scoreboard players set #kg_stage kg_stage 0");
    }

    private static int stageScore(ServerPlayer p) {
        return cmd(p, "scoreboard players get #kg_stage kg_stage");
    }

    /** Completing the ingots quest (3 iron ingots held) advances its first stage. */
    private static void completeIngots(ServerPlayer p) {
        p.getInventory().add(new ItemStack(Items.IRON_INGOT, 3));
        ProgressService.checkNow(p);
    }

    /**
     * The progress loot condition through {@code /execute if predicate}: the conditional scoreboard write
     * does not land before the item's stage and lands after it.
     */
    @GameTest(template = "empty3x3x3")
    public static void progressPredicateFollowsItemStage(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        if (p.getServer().getScoreboard().getObjective("kg_stage") == null) {
            cmd(p, "scoreboard objectives add kg_stage dummy");
        }
        String run = "execute if predicate kuronami_guide_gametest:stage_reached run scoreboard players set #kg_stage kg_stage 1";
        cmd(p, "scoreboard players set #kg_stage kg_stage 0");
        helper.assertTrue(cmd(p, run) == 0, "predicate passed before the stage was done");
        helper.assertTrue(cmd(p, "scoreboard players get #kg_stage kg_stage") == 0,
                "conditional write landed before the stage was done");
        completeIngots(p);
        helper.assertTrue(ProgressService.progress(p).completed.contains(Q + "ingots"), "ingots not completed");
        helper.assertTrue(cmd(p, run) == 1, "predicate failed after the stage was done");
        helper.assertTrue(cmd(p, "scoreboard players get #kg_stage kg_stage") == 1,
                "conditional write did not land after the stage was done");
        helper.succeed();
    }

    /**
     * A block loot context (origin and block state, no entity) has no player, so the progress condition is
     * false even though the stage is done — and true once inverted.
     */
    @GameTest(template = "empty3x3x3")
    public static void progressPredicateWithoutPlayerIsFalse(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        completeIngots(p);
        helper.assertTrue(ProgressService.progress(p).completed.contains(Q + "ingots"), "ingots not completed");
        ServerLevel level = helper.getLevel();
        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,
                        Vec3.atCenterOf(helper.absolutePos(POS)))
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_STATE,
                        Blocks.STONE.defaultBlockState())
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.TOOL,
                        new ItemStack(Items.STONE_PICKAXE))
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.BLOCK);
        net.minecraft.world.level.storage.loot.LootContext context =
                new net.minecraft.world.level.storage.loot.LootContext.Builder(params).create(java.util.Optional.empty());
        var predicate = level.getServer().reloadableRegistries().lookup()
                .lookupOrThrow(net.minecraft.core.registries.Registries.PREDICATE)
                .get(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.PREDICATE, STAGE_PREDICATE))
                .orElseThrow(() -> new IllegalStateException("predicate missing"))
                .value();
        helper.assertFalse(predicate.test(context), "progress condition passed with no player in the context");
        helper.assertTrue(new net.minecraft.world.level.storage.loot.predicates.InvertedLootItemCondition(predicate)
                .test(context), "inverted progress condition should pass with no player in the context");
        helper.succeed();
    }

    /** Advancing the item's stage grants the item_stage advancement criterion. */
    @GameTest(template = "empty3x3x3")
    public static void itemStageTriggerFiresOnStageAdvance(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        ensureStageScore(p);
        var advancement = helper.getLevel().getServer().getAdvancements().get(STAGE_ADVANCEMENT);
        helper.assertTrue(advancement != null, "stage_reached advancement not loaded");
        helper.assertFalse(p.getAdvancements().getOrStartProgress(advancement).isDone(),
                "advancement done before the stage");
        completeIngots(p);
        helper.assertTrue(ProgressService.progress(p).completed.contains(Q + "ingots"), "ingots not completed");
        helper.assertTrue(p.getAdvancements().getOrStartProgress(advancement).isDone(),
                "item_stage trigger did not grant the advancement");
        helper.assertTrue(stageScore(p) == 1, "reward function should have run once, score was " + stageScore(p));
        helper.succeed();
    }

    /**
     * The login catch-up must not fire the trigger a second time for a stage that already fired it live:
     * re-running the join handling after the advance leaves the reward score at one grant.
     */
    @GameTest(template = "empty3x3x3")
    public static void itemStageTriggerDoesNotFireTwice(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        ensureStageScore(p);
        completeIngots(p);
        helper.assertTrue(stageScore(p) == 1, "live firing should grant once, score was " + stageScore(p));
        CommonClass.onSyncToPlayer(p);
        helper.assertTrue(stageScore(p) == 1, "login catch-up fired a second time, score was " + stageScore(p));
        CommonClass.onSyncToPlayer(p);
        helper.assertTrue(stageScore(p) == 1, "repeated catch-up fired again, score was " + stageScore(p));
        helper.succeed();
    }

    /**
     * The page talks to one viewer: EMI first, then REI, then JEI, and that viewer's embed is the one drawn.
     * Runs here rather than in the unit tests, which compile without the game classes these signatures name.
     */
    @GameTest(template = "empty3x3x3")
    public static void viewerHolderChoosesEmiThenReiThenJei(GameTestHelper helper) {
        EmbeddedRecipe emiRecipe = dummyRecipe(10, 10);
        EmbeddedRecipe reiRecipe = dummyRecipe(20, 20);
        EmbeddedRecipe jeiRecipe = dummyRecipe(30, 30);
        RecipeViewer emi = dummyViewer(emiRecipe);
        RecipeViewer rei = dummyViewer(reiRecipe);
        RecipeViewer jei = dummyViewer(jeiRecipe);
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("minecraft", "iron_pickaxe");
        try {
            RecipeViewer.Holder.set("jei", jei);
            RecipeViewer.Holder.set("rei", rei);
            RecipeViewer.Holder.set("emi", emi);
            helper.assertTrue(RecipeViewer.Holder.get() == emi, "EMI did not win over REI and JEI");
            helper.assertTrue(RecipeViewer.Holder.get().embed(id).orElseThrow() == emiRecipe, "EMI embed not handed over");
            RecipeViewer.Holder.set("emi", null);
            helper.assertTrue(RecipeViewer.Holder.get() == rei, "REI did not win over JEI once EMI was gone");
            helper.assertTrue(RecipeViewer.Holder.get().embed(id).orElseThrow() == reiRecipe, "REI embed not handed over");
            RecipeViewer.Holder.set("rei", null);
            helper.assertTrue(RecipeViewer.Holder.get() == jei, "JEI was not the last resort");
            helper.assertTrue(RecipeViewer.Holder.get().embed(id).orElseThrow() == jeiRecipe, "JEI embed not handed over");
            RecipeViewer.Holder.set("jei", null);
            helper.assertTrue(RecipeViewer.Holder.get() == null, "a viewer stayed chosen with none registered");
        } finally {
            RecipeViewer.Holder.set("emi", null);
            RecipeViewer.Holder.set("rei", null);
            RecipeViewer.Holder.set("jei", null);
        }
        helper.succeed();
    }

    /**
     * A client-fired part event counts only when its spec allows a client origin, exactly once per firing; a
     * forbidden or unregistered event is dropped before it counts. (The per-tick cap is PartRateLimiterTest's.)
     */
    @GameTest(template = "empty3x3x3")
    public static void partEventsAreGatedServerSide(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        var tap = net.minecraft.resources.ResourceLocation.parse("kqt_part_test:tap");
        var secret = net.minecraft.resources.ResourceLocation.parse("kqt_part_test:secret");
        var tapValue = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                "kuronami_guide", "event/kqt_part_test/tap");
        var secretValue = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                "kuronami_guide", "event/kqt_part_test/secret");
        var noneValue = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                "kuronami_guide", "event/kqt_part_test/none");
        try {
            GuideApi.registerEvent(tap, new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.PLAYER, true));
            GuideApi.registerEvent(secret, new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.PLAYER, false));
            firePartEvent(p, "kqt_part_test:tap");
            firePartEvent(p, "kqt_part_test:tap");
            firePartEvent(p, "kqt_part_test:tap");
            double tapCount = GuideApi.progress(p).value(tapValue);
            helper.assertTrue(tapCount == 3, "allowed client events should count 3, was " + tapCount);
            firePartEvent(p, "kqt_part_test:secret");
            firePartEvent(p, "kqt_part_test:secret");
            firePartEvent(p, "kqt_part_test:none");
            firePartEvent(p, "kqt_part_test:none");
            double secretCount = GuideApi.progress(p).value(secretValue);
            helper.assertTrue(Double.isNaN(secretCount) || secretCount == 0,
                    "a forbidden client event counted: " + secretCount);
            double noneCount = GuideApi.progress(p).value(noneValue);
            helper.assertTrue(Double.isNaN(noneCount) || noneCount == 0,
                    "an unregistered client event counted: " + noneCount);
            // (the per-tick cap itself is covered by PartRateLimiterTest; asserting it here would race the
            //  real-time 50 ms window the cap counts in)
        } finally {
            GuideApi.unregisterEvent("kqt_part_test:tap");
            GuideApi.unregisterEvent("kqt_part_test:secret");
        }
        helper.succeed();
    }

    /** Part data is evaluated on the server for the opening player, and an oversize snapshot answers empty. */
    @GameTest(template = "empty3x3x3")
    public static void partDataEvaluatesForTheOpeningPlayer(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        var asked = new java.util.concurrent.atomic.AtomicBoolean();
        var seenPos = new java.util.concurrent.atomic.AtomicReference<net.minecraft.core.BlockPos>();
        try {
            GuideApi.registerPartData(net.minecraft.resources.ResourceLocation.parse("kqt_part_test:count"), ctx -> {
                asked.set(true);
                net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
                tag.putInt("count", 5);
                tag.putString("label", ctx.arg("label"));
                tag.putString("player", ctx.player() == null ? "" : ctx.player().getName().getString());
                if (ctx.pos() != null) {
                    seenPos.set(ctx.pos());
                }
                return tag;
            });
            net.minecraft.nbt.CompoundTag tag = GuideApi.evaluatePartData(
                    net.minecraft.resources.ResourceLocation.parse("kqt_part_test:count"),
                    new PartDataContext(p, java.util.Map.of("label", "rings")));
            helper.assertTrue(tag.getInt("count") == 5, "the provider tag did not come back");
            helper.assertTrue("rings".equals(tag.getString("label")), "the provider did not see the page argument");
            helper.assertTrue("test-mock-player".equals(tag.getString("player")),
                    "the provider did not see the opening player");
            // the wire path evaluates the provider too (the reply itself is the client's to read), and hands it the
            // block the page was opened from when that block is next to the player
            net.minecraft.core.BlockPos near = p.blockPosition().above();
            CommonClass.onPartDataRequest(p, new PartDataRequestPayload("guide:a",
                    java.util.List.of(new PartDataRequestPayload.Entry("kqt_part_test:count",
                            PartTagBytes.toBytes(PartTagBytes.tagOf(java.util.Map.of("label", "rings"))))),
                    java.util.Optional.of(near)));
            helper.assertTrue(asked.get(), "the data request never reached the provider");
            helper.assertTrue(near.equals(seenPos.get()), "the provider did not see the block the page was opened from");
            // a block the player could not be looking at is dropped before any provider sees it
            helper.assertTrue(PartDataService.checkedOrigin(p, near) != null, "a block beside the player was refused");
            helper.assertTrue(PartDataService.checkedOrigin(p, p.blockPosition().offset(40, 0, 0)) == null,
                    "a block 40 blocks away was kept");
            helper.assertTrue(PartDataService.checkedOrigin(p, new net.minecraft.core.BlockPos(29_000_000, 64, 0)) == null,
                    "an unloaded block was kept");
            helper.assertTrue(PartDataService.checkedOrigin(p, null) == null, "no block became a block");
            // an oversize snapshot is cut to empty before it travels
            net.minecraft.nbt.CompoundTag big = new net.minecraft.nbt.CompoundTag();
            byte[] blob = new byte[PartTagBytes.MAX_DATA_BYTES];
            java.util.Arrays.fill(blob, (byte) 7);
            big.put("blob", new net.minecraft.nbt.ByteArrayTag(blob));
            helper.assertTrue(PartDataService.sanitize("kqt_part_test:count", big).isEmpty(),
                    "oversize part data was not cut to empty");
        } finally {
            GuideApi.unregisterPartData("kqt_part_test:count");
        }
        helper.succeed();
    }

    private static void firePartEvent(ServerPlayer p, String event) {
        CommonClass.onPartEvent(p, new PartEventPayload(event));
    }

    private static EmbeddedRecipe dummyRecipe(int w, int h) {
        return new EmbeddedRecipe() {
            @Override public int width() { return w; }
            @Override public int height() { return h; }
            @Override public void render(net.minecraft.client.gui.GuiGraphics g, int x, int y, int mouseX, int mouseY,
                    float partialTick) {
            }
        };
    }

    private static RecipeViewer dummyViewer(EmbeddedRecipe recipe) {
        return new RecipeViewer() {
            @Override public void showRecipes(ItemStack stack) {
            }
            @Override public void showUses(ItemStack stack) {
            }
            @Override public boolean typing() { return false; }
            @Override public ItemStack underMouse() { return null; }
            @Override public Optional<EmbeddedRecipe> embed(net.minecraft.resources.ResourceLocation recipeId) {
                return Optional.ofNullable(recipe);
            }
        };
    }

    // ---------------------------------------------------------------- stage-4 trial addon (fantasyindustrial)

    private static final ResourceLocation ADDON_WRENCH_PREDICATE =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide_gametest", "addon_wrench");
    private static final ResourceLocation ADDON_WRENCH_ADVANCEMENT =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide_gametest", "addon_wrench");

    /** The trial events complete their book items live or in total, exactly as their specs declare. */
    @GameTest(template = "empty3x3x3")
    public static void addonEventsLiveAndTotalCompleteTasks(GameTestHelper helper) {
        TrialState.reset();
        try {
            ServerPlayer p = player(helper);
            ProgressService.progress(p);

            GuideApi.event(p, AddonIds.MINED_MANGANESE, 2);
            ProgressService.checkNow(p);
            helper.assertTrue(addonTask(p, AD + "manganese", 0) == 2,
                    "total task should read the counter at 2, was " + addonTask(p, AD + "manganese", 0));
            helper.assertTrue(!addonCompleted(p, AD + "manganese"), "manganese completed before its count");
            helper.assertTrue(addonEventCount(p, AddonIds.MINED_MANGANESE) == 2,
                    "mined_manganese counter should be 2, was " + addonEventCount(p, AddonIds.MINED_MANGANESE));
            GuideApi.event(p, AddonIds.MINED_MANGANESE, 1);
            ProgressService.checkNow(p);
            helper.assertTrue(addonCompleted(p, AD + "manganese"), "total manganese task did not complete");

            GuideApi.event(p, AddonIds.LIQUEFIED_CRYSTAL, 1);
            helper.assertTrue(addonCompleted(p, AD + "smelter"), "live liquefied_crystal did not complete the smelter");
            GuideApi.event(p, AddonIds.CONNECTED_PIPE, 1);
            helper.assertTrue(addonCompleted(p, AD + "fluid_pipe"), "connected_pipe did not complete the fluid pipe item");
            helper.assertTrue(addonCompleted(p, AD + "item_pipe"), "connected_pipe did not complete the item pipe item");
            GuideApi.event(p, AddonIds.STORED_AETHER, 1);
            helper.assertTrue(addonCompleted(p, AD + "tank"), "total stored_aether did not complete the tank item");
            GuideApi.event(p, AddonIds.EQUIPPED_CONTAINER, 1);
            helper.assertTrue(addonCompleted(p, AD + "container"), "player-owned equipped_container did not complete");
            GuideApi.event(p, AddonIds.CRAFTED_GUN, 1);
            helper.assertTrue(addonCompleted(p, AD + "gun"), "total crafted_gun did not complete the gun item");
            helper.succeed();
        } finally {
            TrialState.reset();
        }
    }

    /** One event firing moves only the first of two sequential tasks that name the same event. */
    @GameTest(template = "empty3x3x3")
    public static void addonSequentialTasksDoNotSkip(GameTestHelper helper) {
        TrialState.reset();
        try {
            ServerPlayer p = player(helper);
            ProgressService.progress(p);
            GuideApi.event(p, AddonIds.CONNECTED_PIPE, 1);
            ProgressService.checkNow(p);
            helper.assertTrue(addonTask(p, PROBE + "seq_probe", 0) == 1, "first sequential task should be done");
            helper.assertTrue(addonTask(p, PROBE + "seq_probe", 1) == 0,
                    "one firing skipped into the second sequential task");
            helper.assertTrue(!addonCompleted(p, PROBE + "seq_probe"), "sequence completed after one firing");
            GuideApi.event(p, AddonIds.CONNECTED_PIPE, 1);
            helper.assertTrue(addonCompleted(p, PROBE + "seq_probe"), "second firing did not finish the sequence");
            helper.succeed();
        } finally {
            TrialState.reset();
        }
    }

    /** A registered reader gates both the display route and a task condition, through the same table. */
    @GameTest(template = "empty3x3x3")
    public static void addonReaderGatesTaskAndDisplayRoutes(GameTestHelper helper) {
        TrialState.reset();
        TrialState.setMachine("press", false);
        ServerPlayer p = player(helper);
        ProgressService.progress(p);
        helper.runAfterDelay(1, () -> {
            var stopped = JsonParser.parseString(
                    "{\"type\":\"fantasyindustrial:machine_running\",\"args\":{\"machine\":\"press\"},\"min\":1}")
                    .getAsJsonObject();
            helper.assertFalse(ProgressService.gameCondition(p, stopped),
                    "display route read a stopped machine as running");
            act(p, "check", PROBE + "reader_probe", 0);
            helper.assertTrue(!addonCompleted(p, PROBE + "reader_probe"),
                    "task condition passed for a stopped machine");
            TrialState.setMachine("press", true);
            helper.runAfterDelay(1, () -> {
                var running = JsonParser.parseString(
                        "{\"type\":\"fantasyindustrial:machine_running\",\"args\":{\"machine\":\"press\"},\"min\":1}")
                        .getAsJsonObject();
                helper.assertTrue(ProgressService.gameCondition(p, running),
                        "display route did not read the running machine");
                var maxed = JsonParser.parseString(
                        "{\"type\":\"fantasyindustrial:machine_running\",\"args\":{\"machine\":\"press\"},\"max\":0}")
                        .getAsJsonObject();
                helper.assertFalse(ProgressService.gameCondition(p, maxed),
                        "display route ignored the max bound");
                act(p, "check", PROBE + "reader_probe", 0);
                helper.assertTrue(addonCompleted(p, PROBE + "reader_probe"),
                        "task condition did not pass for the running machine");
                TrialState.reset();
                helper.succeed();
            });
        });
    }

    /** A bound that cannot be read invalidates the whole condition instead of opening it. */
    @GameTest(template = "empty3x3x3")
    public static void addonInvalidBoundFailsClosed(GameTestHelper helper) {
        TrialState.reset();
        try {
            TrialState.setTank("main", TrialState.TANK_CAPACITY);
            ServerPlayer p = player(helper);
            ProgressService.progress(p);
            var broken = JsonParser.parseString(
                    "{\"type\":\"fantasyindustrial:tank_level\",\"args\":{\"tank\":\"main\"},\"min\":\"lots\"}")
                    .getAsJsonObject();
            helper.assertFalse(ProgressService.gameCondition(p, broken),
                    "a broken bound opened the display route");
            act(p, "check", PROBE + "invalid_probe", 0);
            helper.assertTrue(!addonCompleted(p, PROBE + "invalid_probe"),
                    "a broken bound opened the task gate");
            helper.succeed();
        } finally {
            TrialState.reset();
        }
    }

    /** Only the trial event whose spec allows a client origin counts when a part fires it. */
    @GameTest(template = "empty3x3x3")
    public static void addonClientEventGateAndWrenchCompletion(GameTestHelper helper) {
        TrialState.reset();
        try {
            ServerPlayer p = player(helper);
            ProgressService.progress(p);
            firePartEvent(p, "fantasyindustrial:face_toggled");
            firePartEvent(p, "fantasyindustrial:face_toggled");
            helper.assertTrue(addonEventCount(p, AddonIds.FACE_TOGGLED) == 2,
                    "allowed client event should count 2, was " + addonEventCount(p, AddonIds.FACE_TOGGLED));
            helper.assertTrue(addonCompleted(p, AD + "wrench"), "client-fired face_toggled did not complete the wrench");
            firePartEvent(p, "fantasyindustrial:crafted_gun");
            firePartEvent(p, "fantasyindustrial:crafted_gun");
            double crafted = addonEventCount(p, AddonIds.CRAFTED_GUN);
            helper.assertTrue(Double.isNaN(crafted) || crafted == 0,
                    "a client-forbidden event counted from a part: " + crafted);
            helper.assertTrue(!addonCompleted(p, AD + "gun"), "gun completed from a forbidden client event");
            helper.succeed();
        } finally {
            TrialState.reset();
        }
    }

    /** The trial part providers answer from the trial table for the opening player and the page arguments. */
    @GameTest(template = "empty3x3x3")
    public static void addonPartDataComesFromTrialState(GameTestHelper helper) {
        TrialState.reset();
        try {
            ServerPlayer p = player(helper);
            ProgressService.progress(p);
            TrialState.setSlots("press", 2, 3, 80);
            TrialState.setMachine("press", true);
            TrialState.setTank("main", 1234);
            TrialState.setWarehouse("minecraft:iron_ingot", 7);
            TrialState.setFace("north", false);
            TrialState.setContainer(p.getUUID(), "chest", 321);

            var slots = GuideApi.evaluatePartData(AddonIds.MACHINE_SLOTS,
                    new PartDataContext(p, java.util.Map.of("machine", "press")));
            helper.assertTrue(slots.getInt("input_slots") == 2, "machine_slots input count missing");
            helper.assertTrue(slots.getInt("output_slots") == 3, "machine_slots output count missing");
            helper.assertTrue(slots.getInt("yield_percent") == 80, "machine_slots yield missing");
            helper.assertTrue(slots.getInt("running") == 1, "machine_slots running flag missing");

            var tank = GuideApi.evaluatePartData(AddonIds.AETHER_BAR,
                    new PartDataContext(p, java.util.Map.of("tank", "main")));
            helper.assertTrue(tank.getLong("value") == 1234, "aether_bar tank value missing");
            helper.assertTrue(tank.getLong("capacity") == TrialState.TANK_CAPACITY, "aether_bar capacity missing");

            var worn = GuideApi.evaluatePartData(AddonIds.AETHER_BAR,
                    new PartDataContext(p, java.util.Map.of("slot", "chest")));
            helper.assertTrue(worn.getLong("value") == 321, "aether_bar container value is not the opening player's");

            var warehouse = GuideApi.evaluatePartData(AddonIds.WAREHOUSE_LIST,
                    new PartDataContext(p, java.util.Map.of()));
            int iron = 0;
            for (net.minecraft.nbt.Tag entry : warehouse.getList("entries", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                var row = (net.minecraft.nbt.CompoundTag) entry;
                if ("minecraft:iron_ingot".equals(row.getString("id"))) {
                    iron = row.getInt("count");
                }
            }
            helper.assertTrue(iron == 7, "warehouse_list iron count should be 7, was " + iron);

            var face = GuideApi.evaluatePartData(AddonIds.FACE_BUTTON,
                    new PartDataContext(p, java.util.Map.of("face", "north")));
            helper.assertTrue(face.getInt("extracting") == 0, "face_button should read the north face as intake");
            helper.succeed();
        } finally {
            TrialState.reset();
        }
    }

    /** The datapack progress predicate follows the trial wrench item's stage. */
    @GameTest(template = "empty3x3x3")
    public static void addonProgressPredicateFollowsWrench(GameTestHelper helper) {
        TrialState.reset();
        try {
            ServerPlayer p = player(helper);
            ProgressService.progress(p);
            ensureStageScore(p);
            String run = "execute if predicate kuronami_guide_gametest:addon_wrench "
                    + "run scoreboard players set #kg_stage kg_stage 1";
            cmd(p, "scoreboard players set #kg_stage kg_stage 0");
            helper.assertTrue(cmd(p, run) == 0, "addon predicate passed before the wrench stage");
            GuideApi.event(p, AddonIds.FACE_TOGGLED, 2);
            helper.assertTrue(addonCompleted(p, AD + "wrench"), "wrench item did not complete");
            helper.assertTrue(cmd(p, run) == 1, "addon predicate failed after the wrench stage");
            helper.succeed();
        } finally {
            TrialState.reset();
        }
    }

    /** The item_stage trigger fires for the online team and catches a later joiner up on sync. */
    @GameTest(template = "empty3x3x3")
    public static void addonItemStageTeamFireAndLoginCatchup(GameTestHelper helper) {
        TrialState.reset();
        ServerPlayer p1 = player(helper);
        ServerPlayer p2 = player(helper);
        ProgressService.progress(p1);
        ProgressService.progress(p2);
        ensureStageScore(p1);
        var server = helper.getLevel().getServer();
        var advancement = server.getAdvancements().get(ADDON_WRENCH_ADVANCEMENT);
        helper.assertTrue(advancement != null, "addon_wrench advancement not loaded");
        helper.assertTrue(PartyActions.create(server, p1.getUUID()).ok(), "party create failed");
        helper.assertTrue(PartyActions.invite(server, p1.getUUID(), p2.getUUID()).ok(), "party invite failed");
        helper.assertTrue(PartyActions.accept(server, p2.getUUID()).ok(), "party accept failed");
        helper.assertFalse(p2.getAdvancements().getOrStartProgress(advancement).isDone(),
                "teammate advancement done before completion");
        GuideApi.event(p1, AddonIds.FACE_TOGGLED, 2);
        ProgressService.checkNow(p1);
        ProgressService.checkNow(p2);
        helper.assertTrue(p1.getAdvancements().getOrStartProgress(advancement).isDone(),
                "actor did not get the team item_stage advancement");
        helper.assertTrue(p2.getAdvancements().getOrStartProgress(advancement).isDone(),
                "teammate did not get the team item_stage advancement live");

        ServerPlayer p3 = player(helper);
        ProgressService.progress(p3);
        helper.assertTrue(PartyActions.invite(server, p1.getUUID(), p3.getUUID()).ok(), "late invite failed");
        helper.assertTrue(PartyActions.accept(server, p3.getUUID()).ok(), "late accept failed");
        helper.assertFalse(p3.getAdvancements().getOrStartProgress(advancement).isDone(),
                "late joiner was already caught up before sync");
        CommonClass.onSyncToPlayer(p3);
        helper.assertTrue(p3.getAdvancements().getOrStartProgress(advancement).isDone(),
                "late joiner did not catch up on sync");
        PartyActions.disband(server, p1.getUUID());
        TrialState.reset();
        helper.succeed();
    }

    /**
     * Shared progress survives team changes end to end: the solo ingot count folds into the party when the player
     * joins, the completion made inside the party carries back out solo on leaving, and the pre-join solo value
     * (2 of 3) never resurrects over the team's completed state.
     */
    @GameTest(template = "empty3x3x3")
    public static void soloProgressFoldsIntoTeamAndSurvivesLeave(GameTestHelper helper) {
        ServerPlayer p1 = player(helper);
        ServerPlayer p2 = player(helper);
        ProgressService.progress(p1);
        ProgressService.progress(p2);
        p1.getInventory().add(new ItemStack(Items.IRON_INGOT, 2));
        ProgressService.checkNow(p1);
        helper.assertTrue(ProgressService.progress(p1).task(Q + "ingots", 0) == 2,
                "solo task should be 2, was " + ProgressService.progress(p1).task(Q + "ingots", 0));
        helper.assertFalse(ProgressService.progress(p1).completed.contains(Q + "ingots"),
                "solo player completed with 2 of 3 ingots");

        var server = helper.getLevel().getServer();
        helper.assertTrue(PartyActions.create(server, p1.getUUID()).ok(), "party create failed");
        helper.assertTrue(PartyActions.invite(server, p1.getUUID(), p2.getUUID()).ok(), "party invite failed");
        helper.assertTrue(PartyActions.accept(server, p2.getUUID()).ok(), "party accept failed");
        helper.assertTrue(ProgressService.progress(p2).task(Q + "ingots", 0) == 2,
                "teammate should see the folded solo task 2, was "
                        + ProgressService.progress(p2).task(Q + "ingots", 0));

        p1.getInventory().add(new ItemStack(Items.IRON_INGOT, 1));
        ProgressService.checkNow(p1);
        ProgressService.checkNow(p2);
        helper.assertTrue(ProgressService.progress(p1).completed.contains(Q + "ingots"),
                "the third ingot in the party did not complete the quest");
        helper.assertTrue(ProgressService.progress(p2).task(Q + "ingots", 0) == 3,
                "teammate task should be 3, was " + ProgressService.progress(p2).task(Q + "ingots", 0));

        helper.assertTrue(PartyActions.leave(server, p1.getUUID()).ok(), "leaving the party failed");
        PlayerProgress solo = ProgressService.progress(p1);
        helper.assertTrue(solo.completed.contains(Q + "ingots"),
                "the completion made in the party did not carry back out solo");
        helper.assertTrue(solo.task(Q + "ingots", 0) == 3,
                "solo task should stay 3 after leaving, was " + solo.task(Q + "ingots", 0));
        PartyActions.leave(server, p2.getUUID());
        helper.succeed();
    }

    /** Placing and removing task_screen_1 and task_screen_3 succeeds with ModBlocks.taskScreenAux wired on NeoForge. */
    @GameTest(template = "empty3x3x3")
    public static void taskScreenPlacementAndRemoval(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ServerLevel level = helper.getLevel();
        var screen1 = com.kuronami.guide.block.ModBlocks.taskScreen(1);
        var screen3 = com.kuronami.guide.block.ModBlocks.taskScreen(3);
        var auxBlock = com.kuronami.guide.block.ModBlocks.taskScreenAux();
        helper.assertTrue(screen1 != null, "ModBlocks.taskScreen(1) must be wired");
        helper.assertTrue(screen3 != null, "ModBlocks.taskScreen(3) must be wired");
        helper.assertTrue(auxBlock != null, "ModBlocks.taskScreenAux() must be wired");

        BlockPos corePos = helper.absolutePos(new BlockPos(1, 1, 1));
        net.minecraft.core.Direction facing = net.minecraft.core.Direction.NORTH;
        for (BlockPos scan : com.kuronami.guide.block.TaskScreenBlock.screenPositions(corePos, 3, facing)) {
            level.setBlock(scan, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        }

        // 1x1 task screen: places without aux blocks and removes cleanly
        var state1 = screen1.defaultBlockState().setValue(com.kuronami.guide.block.TaskScreenBlock.FACING, facing);
        level.setBlock(corePos, state1, net.minecraft.world.level.block.Block.UPDATE_ALL);
        screen1.setPlacedBy(level, corePos, state1, p, new ItemStack(com.kuronami.guide.block.ModBlocks.taskScreenItem(1)));
        helper.assertTrue(level.getBlockState(corePos).is(screen1), "task_screen_1 was not placed");
        helper.assertTrue(level.getBlockEntity(corePos) instanceof com.kuronami.guide.block.TaskScreenBlockEntity,
                "task_screen_1 missing block entity");
        level.destroyBlock(corePos, false);
        helper.assertTrue(level.getBlockState(corePos).isAir(), "task_screen_1 was not removed");

        // 3x3 task screen: places 8 aux blocks linked to the core and clears all of them when removed
        var state3 = screen3.defaultBlockState().setValue(com.kuronami.guide.block.TaskScreenBlock.FACING, facing);
        level.setBlock(corePos, state3, net.minecraft.world.level.block.Block.UPDATE_ALL);
        screen3.setPlacedBy(level, corePos, state3, p, new ItemStack(com.kuronami.guide.block.ModBlocks.taskScreenItem(3)));
        int auxCount = 0;
        BlockPos sampleAux = null;
        for (BlockPos scan : com.kuronami.guide.block.TaskScreenBlock.screenPositions(corePos, 3, facing)) {
            if (scan.equals(corePos)) {
                helper.assertTrue(level.getBlockState(scan).is(screen3), "task_screen_3 core missing");
                continue;
            }
            helper.assertTrue(level.getBlockState(scan).is(auxBlock), "expected task_screen_aux at " + scan);
            helper.assertTrue(level.getBlockEntity(scan) instanceof com.kuronami.guide.block.TaskScreenAuxBlockEntity aux
                    && aux.core().isPresent() && aux.core().get().getBlockPos().equals(corePos),
                    "aux block entity missing core link at " + scan);
            sampleAux = scan.immutable();
            auxCount++;
        }
        helper.assertTrue(auxCount == 8, "expected 8 aux blocks for 3x3 screen, got " + auxCount);

        // Removing an aux block tears down the core and every remaining aux block
        helper.assertTrue(sampleAux != null, "sampleAux was null");
        level.destroyBlock(sampleAux, false);
        for (BlockPos scan : com.kuronami.guide.block.TaskScreenBlock.screenPositions(corePos, 3, facing)) {
            helper.assertTrue(level.getBlockState(scan).isAir(), "screen block left behind at " + scan);
        }
        helper.succeed();
    }
}
