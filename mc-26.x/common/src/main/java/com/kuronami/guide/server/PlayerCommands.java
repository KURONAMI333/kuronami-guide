package com.kuronami.guide.server;


import net.minecraft.server.permissions.Permissions;

import com.kuronami.guide.Constants;
import com.kuronami.guide.block.BarrierTeleport;
import com.kuronami.guide.block.DetectorTarget;
import com.kuronami.guide.data.ProgressModel;
import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.team.TeamResolver;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.players.NameAndId;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Admin commands on players' progress (what FTB Quests' {@code /ftbquests change_progress} and Pufferfish's Skills'
 * {@code /puffish_skills skills|points|experience} offer), also usable from command rewards and functions:
 * <pre>
 * /kguide reset &lt;players&gt; [chapter|node]      forget progress (all, one chapter, one node)
 * /kguide complete &lt;players&gt; &lt;node&gt;           finish a quest's tasks (rewards stay claimable)
 * /kguide complete_all &lt;players&gt;               finish every quest (skills are left alone)
 * /kguide progress &lt;players&gt; &lt;node&gt; &lt;task&gt; &lt;value&gt;  set one task's counter (task counted from 1)
 * /kguide book_lock &lt;players&gt; on|off           close/open the book for a whole team
 * /kguide book &lt;book_id&gt;                       give yourself a guide book bound to that book
 * /kguide respec &lt;players&gt; &lt;chapter&gt;          give back every point spent in a skill chapter
 * /kguide points &lt;players&gt; &lt;chapter&gt; &lt;n&gt;      add (or remove) spendable points
 * /kguide experience &lt;players&gt; &lt;chapter&gt; &lt;n&gt;  add experience to a skill chapter
 * /kguide lock|unlock &lt;players&gt; &lt;chapter&gt;    hide/show one chapter for those players
 * /kguide team_stage add|remove &lt;players&gt; &lt;stage&gt;  grant/revoke a shared team stage
 * /kguide rewards block|unblock|status &lt;players&gt;  stop/allow taking rewards (tasks still count)
 * /kguide block task &lt;players&gt; &lt;node&gt;          give a block that opens that quest
 * /kguide block barrier &lt;players&gt; node|stage &lt;key&gt;  give a gate that opens for that quest/stage
 * </pre>
 * Ids are {@code <namespace>:<chapter>} and {@code <namespace>:<chapter>/<node>}.
 */
final class PlayerCommands {

    private static final SuggestionProvider<CommandSourceStack> CHAPTERS = (c, b) ->
            Suggest.suggest(ProgressService.rules().model().chapters.keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> BOOKS = (c, b) ->
            Suggest.suggest(ProgressData.guide().books().keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> SKILL_CHAPTERS = (c, b) ->
            Suggest.suggest(ProgressService.rules().model().chapters.values().stream()
                    .filter(ProgressModel.Chapter::isSkills).map(ch -> ch.id), b);
    private static final SuggestionProvider<CommandSourceStack> ANY = (c, b) -> Suggest.suggest(
            java.util.stream.Stream.concat(ProgressService.rules().model().chapters.keySet().stream(),
                    ProgressService.rules().model().nodes.keySet().stream()), b);
    private static final SuggestionProvider<CommandSourceStack> NODES = (c, b) ->
            Suggest.suggest(ProgressService.rules().model().nodes.keySet(), b);
    /** Quests and each of their tasks, in the {@code node#index} form the detector stores. */
    private static final SuggestionProvider<CommandSourceStack> DETECTOR_TARGETS = (c, b) -> {
        List<String> targets = new ArrayList<>();
        for (ProgressModel.Node n : ProgressService.rules().model().nodes.values()) {
            targets.add(n.key);
            for (int i = 0; i < n.tasks.size(); i++) {
                targets.add(n.key + "#" + i);
            }
        }
        return Suggest.suggest(targets, b);
    };

    private PlayerCommands() {
    }

    static void register(CommandDispatcher<CommandSourceStack> d) {
        // the root is shared with ProgressCommands (party commands are open to everyone), so each admin literal carries its own gate
        d.register(Commands.literal(Constants.COMMAND)
                .then(Commands.literal("reset").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(c -> each(c, (p, pr) -> resetAll(p, pr), (p, pr) -> {
                                    clearOwnClaims(p, pr);
                                    pr.clearPersonalAll();
                                    resetGuideItems(p, null);
                                }))
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(ANY)
                                        .executes(c -> each(c, (p, pr) -> reset(p, pr, id(c)),
                                        (p, pr) -> {
                                            clearOwnClaims(p, pr, id(c));
                                            pr.clearPersonalNode(id(c));
                                            resetGuideItems(p, id(c));
                                        })))))
                .then(Commands.literal("complete").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(NODES)
                                        .executes(c -> each(c, (p, pr) -> complete(p, pr, id(c)))))))
                .then(Commands.literal("complete_all").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(c -> each(c, PlayerCommands::completeAll))))
                .then(Commands.literal("progress").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(NODES)
                                        .then(Commands.argument("task", IntegerArgumentType.integer(1))
                                                .then(Commands.argument("value", LongArgumentType.longArg(0))
                                                        .executes(c -> each(c, (p, pr) -> setProgress(c, pr))))))))
                .then(Commands.literal("book_lock").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.literal("on").executes(c -> bookLock(c, true)))
                                .then(Commands.literal("off").executes(c -> bookLock(c, false)))))
                .then(Commands.literal("book").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("book_id", IdentifierArgument.id()).suggests(BOOKS)
                                .executes(c -> giveBook(c, IdentifierArgument.getId(c, "book_id").toString()))))
                .then(Commands.literal("respec").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(SKILL_CHAPTERS)
                                        .executes(c -> each(c, (p, pr) -> respec(p, pr, id(c)))))))
                .then(Commands.literal("lock").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(CHAPTERS)
                                        .executes(c -> each(c, (p, pr) -> chapterOpen(c, p, pr, false))))))
                .then(Commands.literal("unlock").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(CHAPTERS)
                                        .executes(c -> each(c, (p, pr) -> chapterOpen(c, p, pr, true))))))
                .then(Commands.literal("points").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(SKILL_CHAPTERS)
                                        .then(Commands.argument("amount", IntegerArgumentType.integer())
                                                .executes(c -> each(c, (p, pr) -> pr.bonus.merge(ProgressRules.key(chapter(c)),
                                                        IntegerArgumentType.getInteger(c, "amount"), Integer::sum)))))))
                .then(Commands.literal("block").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.literal("task")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.argument("node", IdentifierArgument.id()).suggests(NODES)
                                                .executes(c -> giveBlock(c, true)))))
                        .then(Commands.literal("barrier")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.literal("node")
                                                .then(Commands.argument("node", IdentifierArgument.id()).suggests(NODES)
                                                        .executes(c -> giveBarrier(c, "node", id(c, "node"), null))
                                                        .then(teleport((c, destination) ->
                                                                giveBarrier(c, "node", id(c, "node"), destination)))))
                                        .then(Commands.literal("stage")
                                                .then(Commands.argument("stage", StringArgumentType.word())
                                                        .executes(c -> giveBarrier(c, "stage",
                                                                StringArgumentType.getString(c, "stage"), null))
                                                        .then(teleport((c, destination) -> giveBarrier(c, "stage",
                                                                StringArgumentType.getString(c, "stage"), destination)))))))
                        .then(Commands.literal("detector")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.argument("target", StringArgumentType.string()).suggests(DETECTOR_TARGETS)
                                                .executes(c -> giveDetector(c,
                                                        StringArgumentType.getString(c, "target"), 8))
                                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 64))
                                                        .executes(c -> giveDetector(c,
                                                                StringArgumentType.getString(c, "target"),
                                                                IntegerArgumentType.getInteger(c, "radius"))))))))
                .then(Commands.literal("rewards").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.literal("block")
                                .then(Commands.argument("players", GameProfileArgument.gameProfile())
                                        .executes(c -> rewardsBlocked(c, true))))
                        .then(Commands.literal("unblock")
                                .then(Commands.argument("players", GameProfileArgument.gameProfile())
                                        .executes(c -> rewardsBlocked(c, false))))
                        .then(Commands.literal("status")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .executes(PlayerCommands::rewardsStatus))))
                .then(Commands.literal("team_stage").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.literal("add")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.argument("stage", StringArgumentType.word())
                                                .executes(c -> each(c, (p, pr) -> teamStage(p, pr,
                                                        StringArgumentType.getString(c, "stage"), true))))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.argument("stage", StringArgumentType.word())
                                                .executes(c -> each(c, (p, pr) -> teamStage(p, pr,
                                                        StringArgumentType.getString(c, "stage"), false)))))))
                .then(Commands.literal("experience").requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("id", IdentifierArgument.id()).suggests(SKILL_CHAPTERS)
                                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0))
                                                .executes(c -> each(c, (p, pr) -> {
                                                    int levels = ProgressService.rules().addExperience(pr, chapter(c),
                                                            DoubleArgumentType.getDouble(c, "amount"));
                                                    if (levels > 0) {
                                                        ProgressService.event(p, pr, "level", chapter(c).id + "/");
                                                    }
                                                })))))));
    }

    private static String id(CommandContext<CommandSourceStack> c) {
        return IdentifierArgument.getId(c, "id").toString();
    }

    private static String id(CommandContext<CommandSourceStack> c, String name) {
        return IdentifierArgument.getId(c, name).toString();
    }

    private static ProgressModel.Chapter chapter(CommandContext<CommandSourceStack> c) {
        ProgressModel.Chapter ch = ProgressService.rules().model().chapters.get(id(c));
        if (ch == null) {
            throw new IllegalArgumentException("Unknown chapter " + id(c));
        }
        return ch;
    }

    private static int each(CommandContext<CommandSourceStack> c, BiConsumer<ServerPlayer, PlayerProgress> change) throws CommandSyntaxException {
        return each(c, change, null);
    }

    /**
     * Runs the change once per team, then re-checks, saves and syncs to every online member. Selecting several players
     * of one team must not apply a shared change twice (a reset would revoke rewards twice, points would double).
     * {@code perMember} runs for every target first, for the parts that stay with one player (claims), so resetting a
     * whole party also clears each member's own claims.
     */
    private static int each(CommandContext<CommandSourceStack> c, BiConsumer<ServerPlayer, PlayerProgress> change,
                            BiConsumer<ServerPlayer, PlayerProgress> perMember) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        try {
            if (perMember != null) {
                for (ServerPlayer p : players) {
                    perMember.accept(p, ProgressService.progress(p));
                }
            }
            Map<UUID, ServerPlayer> firstOfTeam = new LinkedHashMap<>();
            for (ServerPlayer p : players) {
                firstOfTeam.putIfAbsent(TeamResolver.teamId(p.level().getServer(), p.getUUID()), p);
            }
            for (ServerPlayer p : firstOfTeam.values()) {
                PlayerProgress pr = ProgressService.progress(p);
                change.accept(p, pr);
                // shared skills changed for every member: recompute their attribute modifiers from the new state
                Rewards.refreshTeamAttributes(p);
                GuideProgressStore.get(p.level().getServer()).setDirty();
                ProgressService.recheck(p, pr);
                ProgressService.markDirty(p);
                ProgressService.flushTeam(p);
            }
        } catch (IllegalArgumentException ex) {
            c.getSource().sendFailure(Component.literal(ex.getMessage()));
            return 0;
        }
        int n = players.size();
        c.getSource().sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.changed",
                "Progress changed for %s players", n), true);
        return n;
    }

    /**
     * A full reset forgets the player's own v1 claims and recent list before the shared record is reset. v2 items are
     * skipped here: their marks, debts and taken stages live in GuideState and are cleared per selected member by
     * {@link #resetGuideItems}, because a v1-shaped write on a v2 item would use the wrong key.
     */
    private static void clearOwnClaims(ServerPlayer p, PlayerProgress pr) {
        for (String key : new ArrayList<>(pr.claimed)) {
            if (!isGuideKey(key)) {
                pr.claimed.remove(key);
            }
        }
        for (String key : new ArrayList<>(pr.claimedRewards)) {
            if (!isGuideKey(key)) {
                pr.claimedRewards.remove(key);
            }
        }
        for (String key : new ArrayList<>(pr.pendingRewards.keySet())) {
            if (!isGuideKey(key)) {
                pr.pendingRewards.remove(key);
            }
        }
        for (String key : new ArrayList<>(pr.rewardRolls.keySet())) {
            if (!isGuideKey(key)) {
                pr.rewardRolls.remove(key);
            }
        }
        pr.recent.clear();
    }

    /** One chapter or node reset clears only the v1 claims that belong to it, for every selected member. */
    private static void clearOwnClaims(ServerPlayer p, PlayerProgress pr, String id) {
        ProgressModel model = ProgressService.rules().model();
        if (model.chapters.containsKey(id)) {
            for (ProgressModel.Node n : model.chapters.get(id).nodes.values()) {
                clearOwnClaims(pr, n.key);
            }
        } else if (model.nodes.containsKey(id)) {
            clearOwnClaims(pr, model.nodes.get(id).key);
        }
    }

    private static void clearOwnClaims(PlayerProgress pr, String nodeKey) {
        if (isGuideKey(nodeKey)) {
            return;
        }
        pr.claimed.remove(nodeKey);
        pr.claimedRewards.removeIf(k -> k.startsWith(nodeKey + "#"));
        for (String key : new ArrayList<>(pr.pendingRewards.keySet())) {
            if (key.startsWith(nodeKey + "#")) {
                pr.pendingRewards.remove(key);
            }
        }
        for (String key : new ArrayList<>(pr.rewardRolls.keySet())) {
            if (key.startsWith(nodeKey + "#")) {
                pr.rewardRolls.remove(key);
            }
        }
    }

    /** v1 reward records key an item as {@code item} or {@code item#stage#index}; a v2 item goes through GuideOps. */
    private static boolean isGuideKey(String key) {
        int hash = key.indexOf('#');
        return ProgressData.guide().item(hash < 0 ? key : key.substring(0, hash)) != null;
    }

    /**
     * Resets the v2 items for one selected member. A team reward's shared stage times are cleared by the first call,
     * while each member's own receipt ({@code team:false}), debts and round count live in their own bucket, so every
     * selected member needs their own call. A member the command did not select keeps their marks, as v1's
     * {@code each} did with each player's claims.
     */
    private static void resetGuideItems(ServerPlayer p, String id) {
        ProgressModel model = ProgressService.rules().model();
        if (id == null) {
            for (ProgressModel.Chapter ch : model.chapters.values()) {
                for (ProgressModel.Node n : ch.nodes.values()) {
                    resetGuideItem(p, n);
                }
            }
        } else if (model.chapters.containsKey(id)) {
            for (ProgressModel.Node n : model.chapters.get(id).nodes.values()) {
                resetGuideItem(p, n);
            }
        } else if (model.nodes.containsKey(id)) {
            resetGuideItem(p, model.nodes.get(id));
        }
    }

    private static void resetGuideItem(ServerPlayer p, ProgressModel.Node n) {
        if (ProgressData.guide().item(n.key) != null) {
            ProgressService.guideResetNode(p, n.key);
        }
    }

    /**
     * FTB Quests' {@code change_progress complete-all}: every quest's tasks reach their targets. Skill chapters are
     * left alone, because their nodes are taken with points rather than with task counters.
     */
    private static void completeAll(ServerPlayer p, PlayerProgress pr) {
        for (ProgressModel.Node n : ProgressService.rules().model().nodes.values()) {
            if (!n.chapter.isSkills()) {
                complete(p, pr, n.id);
            }
        }
    }

    /**
     * FTB Quests has no partial value (its change_progress only completes or resets), so this is the KQT addition:
     * one task's counter is set to a value clamped to the task's target. The node is then rechecked, which completes
     * it when every task is done and pays its automatic rewards once.
     */
    private static void setProgress(CommandContext<CommandSourceStack> c, PlayerProgress pr) {
        String nodeId = id(c);
        ProgressModel.Node n = ProgressService.rules().model().nodes.get(nodeId);
        if (n == null) {
            throw new IllegalArgumentException("Unknown node " + nodeId);
        }
        int index = IntegerArgumentType.getInteger(c, "task") - 1;
        if (index < 0 || index >= n.tasks.size()) {
            throw new IllegalArgumentException("Node " + nodeId + " has no task " + (index + 1));
        }
        long value = TaskWrite.clamped(n.tasks.get(index), LongArgumentType.getLong(c, "value"));
        if (ProgressData.guide().item(n.key) != null
                && c.getSource().getEntity() instanceof ServerPlayer actor) {
            ProgressService.setGuideTask(actor, n.key, index, value);
        } else {
            TaskWrite.records(pr, n, index, value, ProgressRules.target(n.tasks.get(index)));
        }
    }

    /**
     * FTB Quests' {@code locked}: the book is closed for a whole team. Like FTB Quests' team data, nothing moves while
     * it is on: task progress, submissions and reward claims are refused, and the client shows a toast and a lock
     * sound instead of the book.
     */
    private static int bookLock(CommandContext<CommandSourceStack> c, boolean locked) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        Map<UUID, ServerPlayer> firstOfTeam = new LinkedHashMap<>();
        for (ServerPlayer p : players) {
            firstOfTeam.putIfAbsent(TeamResolver.teamId(p.level().getServer(), p.getUUID()), p);
        }
        for (ServerPlayer p : firstOfTeam.values()) {
            PlayerProgress pr = ProgressService.progress(p);
            if (pr.bookLocked() == locked) {
                continue;
            }
            pr.setBookLocked(locked);
            GuideProgressStore.get(p.level().getServer()).setDirty();
            ProgressService.markDirty(p);
            ProgressService.flushTeam(p);
        }
        int n = players.size();
        c.getSource().sendSuccess(() -> Component.translatableWithFallback(locked
                        ? "commands.kuronami_guide.book_lock.locked"
                        : "commands.kuronami_guide.book_lock.unlocked",
                locked ? "Locked the guide book for %s players" : "Unlocked the guide book for %s players", n), true);
        return n;
    }

    private static void resetAll(ServerPlayer p, PlayerProgress pr) {
        for (ProgressModel.Chapter ch : ProgressService.rules().model().chapters.values()) {
            for (ProgressModel.Node n : ch.nodes.values()) {
                resetNode(p, pr, n);
            }
        }
        // a full reset forgets everything stored about skills, including the team's chapter lock overrides
        ProgressRules.clearAll(pr);
    }

    /**
     * Pufferfish's Skills' category lock/unlock: a team-wide override of {@code points.unlocked_by_default}.
     * Locking hides the chapter and takes back its rewards (attributes, scoreboard, command/tag unlocks) while keeping
     * the skills unlocked; unlocking puts back the rewards of every open chapter. Every member of the player's team
     * sees and gets the same state.
     */
    private static void chapterOpen(CommandContext<CommandSourceStack> c, ServerPlayer p, PlayerProgress pr, boolean open) {
        ProgressModel.Chapter ch = chapter(c);
        if (ProgressData.guide().chapters().containsKey(ch.id)) {
            if (ProgressService.setGuideChapterOpen(p, ch.id, open)) {
                if (open) {
                    Rewards.reapplyChapter(p, pr, ch);
                } else {
                    Rewards.revokeChapter(p, pr, ch);
                }
            }
            return;
        }
        if (!ProgressRules.chapterStateChanges(pr, ch, open)) {
            // already in the requested state: running its commands again would duplicate their effects (2026-10-22 review)
            return;
        }
        pr.chapterOpen.put(ch.id, open);
        if (open) {
            Rewards.reapplyChapter(p, pr, ch);
        } else {
            Rewards.revokeChapter(p, pr, ch);
        }
    }

    private static void reset(ServerPlayer p, PlayerProgress pr, String id) {
        ProgressModel model = ProgressService.rules().model();
        if (model.chapters.containsKey(id)) {
            resetChapter(p, pr, model.chapters.get(id));
        } else if (model.nodes.containsKey(id)) {
            resetNode(p, pr, model.nodes.get(id));
        } else {
            throw new IllegalArgumentException("Unknown chapter or node " + id);
        }
    }

    static void resetChapter(ServerPlayer p, PlayerProgress pr, ProgressModel.Chapter ch) {
        for (ProgressModel.Node n : ch.nodes.values()) {
            resetNode(p, pr, n);
        }
        // resetNode already subtracted this chapter's share of a shared spent counter; the pool's experience, level
        // and extra points stay because they belong to every chapter in the pool (2026-10-20 review)
        ProgressRules.resetChapterData(pr, ch);
    }

    /**
     * Pufferfish's Skills' {@code erase_on_death}: a chapter without a pool starts over completely; a pooled chapter
     * erases its whole pool and revokes the skills of every chapter in it, and each erased chapter also forgets the
     * team's lock override (Pufferfish's Skills has no pool equivalent).
     */
    static void eraseOnDeath(ServerPlayer p, PlayerProgress pr, ProgressModel.Chapter ch) {
        if (ProgressData.guide().chapters().containsKey(ch.id)) {
            ProgressService.guideEraseOnDeath(p, ch.id);
            return;
        }
        if (!ProgressRules.isPooled(ch)) {
            resetChapter(p, pr, ch);
            ProgressRules.eraseChapterData(pr, ProgressService.rules().model(), ch);
            return;
        }
        String pool = ProgressRules.key(ch);
        for (ProgressModel.Chapter other : ProgressService.rules().model().chapters.values()) {
            if (pool.equals(ProgressRules.key(other))) {
                resetChapter(p, pr, other);
            }
        }
        ProgressRules.eraseChapterData(pr, ProgressService.rules().model(), ch);
    }

    private static int giveBlock(CommandContext<CommandSourceStack> c, boolean task) throws CommandSyntaxException {
        boolean stage = !task && c.getNodes().stream().anyMatch(n -> "stage".equals(n.getNode().getName()));
        String key = stage ? StringArgumentType.getString(c, "stage") : id(c, "node");
        if (!stage && !ProgressService.rules().model().nodes.containsKey(key)) {
            // a chapter id is not a node: the gate asks whether the quest itself was completed
            return unknown(c, key);
        }
        var stack = task ? com.kuronami.guide.block.ModBlocks.taskItem(key)
                : com.kuronami.guide.block.ModBlocks.barrierItem(stage ? "stage" : "node", key);
        return give(c, stack, key);
    }

    private static int giveBarrier(CommandContext<CommandSourceStack> c, String mode, String key,
                                   BarrierTeleport teleport) throws CommandSyntaxException {
        if ("node".equals(mode) && !ProgressService.rules().model().nodes.containsKey(key)) {
            return unknown(c, key);
        }
        if (teleport != null && !dimensionExists(c, teleport.dimension())) {
            c.getSource().sendFailure(Component.translatable("commands.kuronami_guide.unknown_dimension",
                    teleport.dimension()));
            return 0;
        }
        return give(c, com.kuronami.guide.block.ModBlocks.barrierItem(mode, key, teleport), key);
    }

    private static int giveDetector(CommandContext<CommandSourceStack> c, String target, int radius)
            throws CommandSyntaxException {
        DetectorTarget parsed;
        try {
            parsed = DetectorTarget.parse(target);
        } catch (IllegalArgumentException ex) {
            return unknown(c, target);
        }
        ProgressModel.Node n = ProgressService.rules().model().nodes.get(parsed.node());
        if (n == null || parsed.isTask() && parsed.task() >= n.tasks.size()) {
            return unknown(c, target);
        }
        String label = parsed.isTask() ? parsed.node() + "#" + parsed.task() : parsed.node();
        return give(c, com.kuronami.guide.block.ModBlocks.detectorItem(label, radius), label);
    }

    private static int giveBook(CommandContext<CommandSourceStack> c, String bookId) throws CommandSyntaxException {
        com.kuronami.guide.data.Book book = ProgressData.guide().books().get(bookId);
        if (book == null) {
            return unknown(c, bookId);
        }
        ServerPlayer player = c.getSource().getPlayerOrException();
        var stack = com.kuronami.guide.item.GuideBookItem.ofBook(bookId, bookModelOf(book));
        if (!stack.isEmpty()) {
            if (!player.getInventory().add(stack)) {
                Drops.drop(player, stack, false);
            }
        }
        c.getSource().sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.book_given",
                "Gave guide book %s to %s", bookId, player.getGameProfile().name()), true);
        return 1;
    }

    /** The book's own {@code book_model} (its custom model data), when the author wrote one. */
    private static String bookModelOf(com.kuronami.guide.data.Book book) {
        var raw = book.raw();
        if (raw != null && raw.has("book_model") && raw.get("book_model").isJsonPrimitive()) {
            String value = raw.get("book_model").getAsString();
            return value == null || value.isBlank() ? null : value;
        }
        return null;
    }

    private static int unknown(CommandContext<CommandSourceStack> c, String key) {
        c.getSource().sendFailure(Component.translatable("commands.kuronami_guide.giver.unknown", key));
        return 0;
    }

    private static int give(CommandContext<CommandSourceStack> c, net.minecraft.world.item.ItemStack stack, String label)
            throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        for (ServerPlayer p : players) {
            var copy = stack.copy();
            if (!p.getInventory().add(copy)) {
                Drops.drop(p, copy, false);
            }
        }
        c.getSource().sendSuccess(() -> Component.translatableWithFallback("commands.kuronami_guide.block_given",
                "Gave %s block(s) for %s", players.size(), label), true);
        return players.size();
    }

    private static boolean dimensionExists(CommandContext<CommandSourceStack> c, String dimension) {
        Identifier id = Identifier.tryParse(dimension);
        return id != null && c.getSource().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id)) != null;
    }

    @FunctionalInterface
    private interface TeleportAction {
        int apply(CommandContext<CommandSourceStack> c, BarrierTeleport destination) throws CommandSyntaxException;
    }

    /** {@code ... teleport <dimension> <pos> [relative] [facing <yaw> <pitch>]}; the plain form is absolute. */
    private static LiteralArgumentBuilder<CommandSourceStack> teleport(TeleportAction action) {
        return Commands.literal("teleport")
                .then(Commands.argument("dimension", IdentifierArgument.id())
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(c -> action.apply(c, destination(c, false, false)))
                                .then(facing(action, false))
                                .then(Commands.literal("relative")
                                        .executes(c -> action.apply(c, destination(c, true, false)))
                                        .then(facing(action, true)))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> facing(TeleportAction action, boolean relative) {
        return Commands.literal("facing")
                .then(Commands.argument("yaw", FloatArgumentType.floatArg(-180F, 180F))
                        .then(Commands.argument("pitch", FloatArgumentType.floatArg(-90F, 90F))
                                .executes(c -> action.apply(c, destination(c, relative, true)))));
    }

    private static BarrierTeleport destination(CommandContext<CommandSourceStack> c, boolean relative, boolean withFacing) {
        BlockPos pos = BlockPosArgument.getBlockPos(c, "pos");
        String dimension = IdentifierArgument.getId(c, "dimension").toString();
        Float yaw = withFacing ? FloatArgumentType.getFloat(c, "yaw") : null;
        Float pitch = withFacing ? FloatArgumentType.getFloat(c, "pitch") : null;
        return new BarrierTeleport(relative, dimension, pos.getX(), pos.getY(), pos.getZ(), yaw, pitch);
    }

    /** The reward flag belongs to one player, so this does not fold players of one team together like {@link #each}. */
    private static int rewardsBlocked(CommandContext<CommandSourceStack> c, boolean blocked) throws CommandSyntaxException {
        // offline players too: an admin may block someone who is not logged in, and the block must hold at their login
        Collection<NameAndId> players = GameProfileArgument.getGameProfiles(c, "players");
        MinecraftServer server = c.getSource().getServer();
        for (NameAndId profile : players) {
            ServerPlayer online = server.getPlayerList().getPlayer(profile.id());
            PlayerProgress pr;
            if (online != null) {
                pr = ProgressService.progress(online);
            } else if (profile.id() != null) {
                // for an offline player the record is still theirs alone; the team fold happens at login as usual
                pr = GuideProgressStore.get(server).view(server, profile.id());
            } else {
                continue;
            }
            pr.setRewardsBlocked(blocked);
            if (!blocked && online != null) {
                Rewards.payPending(online, pr);
                ProgressService.guidePayPending(online);
            }
            GuideProgressStore.get(server).setDirty();
            if (online != null) {
                ProgressService.markDirty(online);
                ProgressService.flush(online);
            }
        }
        c.getSource().sendSuccess(() -> Component.translatableWithFallback(
                blocked ? "commands.kuronami_guide.rewards_blocked" : "commands.kuronami_guide.rewards_unblocked",
                blocked ? "Rewards blocked for %s players" : "Rewards allowed for %s players", players.size()), true);
        return players.size();
    }

    private static int rewardsStatus(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        for (ServerPlayer p : players) {
            boolean blocked = ProgressService.progress(p).rewardsBlocked();
            Component state = Component.translatableWithFallback(blocked
                            ? "commands.kuronami_guide.rewards_state_blocked"
                            : "commands.kuronami_guide.rewards_state_open", blocked ? "blocked" : "open");
            p.sendSystemMessage(Component.translatableWithFallback("commands.kuronami_guide.rewards_status",
                    "%s: rewards %s", p.getGameProfile().name(), state));
        }
        return players.size();
    }

    private static void teamStage(ServerPlayer p, PlayerProgress pr, String stage, boolean add) {
        if (add) {
            pr.teamStages.add(stage);
        } else {
            pr.teamStages.remove(stage);
        }
        for (ServerPlayer member : TeamResolver.onlineMembers(p.level().getServer(), p.getUUID())) {
            ServerCommands.run(member, "pack_stages " + (add ? "add " : "remove ")
                    + member.getGameProfile().name() + " " + stage, 2, true);
        }
    }

    private static void resetNode(ServerPlayer p, PlayerProgress pr, ProgressModel.Node n) {
        if (ProgressData.guide().item(n.key) != null) {
            // GuideOps refunds and clears the node, then the skill's attributes, tags and commands are taken back
            ProgressService.guideResetNode(p, n.key);
            return;
        }
        // take the node out before revoking: the scoreboard reward reads how many of its definition are still taken
        Integer taken = pr.taken.remove(n.key);
        if (taken != null && taken > 0) {
            Rewards.revokeSkill(p, pr, n, taken);
        } else {
            Rewards.removeAttributes(p, n);
        }
        if (taken != null && n.chapter.isSkills()) {
            // give the points back, as a chapter reset or respec would
            pr.spent.computeIfPresent(ProgressRules.key(n.chapter), (k, v) -> Math.max(0, v - Math.max(0, n.cost) * taken));
        }
        pr.clearNode(n.key);
        pr.repeats.remove(n.key);
        pr.cooldown.remove(n.key);
        pr.resetAt.remove(n.key);
    }

    private static void complete(ServerPlayer p, PlayerProgress pr, String id) {
        ProgressModel.Node n = ProgressService.rules().model().nodes.get(id);
        if (n == null) {
            throw new IllegalArgumentException("Unknown node " + id);
        }
        if (ProgressData.guide().item(n.key) != null) {
            // an explicit admin completion must pass the same force path as the detector block
            ProgressService.forceProgress(p, n.key);
            return;
        }
        for (int i = 0; i < n.tasks.size(); i++) {
            pr.setTask(n.key, i, com.kuronami.guide.progress.ProgressRules.target(n.tasks.get(i)));
        }
        if (n.tasks.isEmpty() && !n.chapter.isSkills() && !pr.completed.contains(n.key)) {
            // task-less quests: complete with their automatic rewards, like a normal completion
            pr.completed.add(n.key);
            pr.completedAt.put(n.key, System.currentTimeMillis());
            ProgressService.event(p, pr, "complete", n.key);
            ProgressService.autoRewards(p, pr, n);
        }
    }

    /** Refunds a skill chapter: every taken node is given back with its attribute bonuses; experience and level stay. */
    private static void respec(ServerPlayer p, PlayerProgress pr, String id) {
        ProgressModel.Chapter ch = ProgressService.rules().model().chapters.get(id);
        if (ch == null || !ch.isSkills()) {
            throw new IllegalArgumentException("Unknown skill chapter " + id);
        }
        // the command is an admin action and does not charge the pack's screen fee
        respec(p, pr, ch, false);
    }

    /**
     * The screen's respec (2026-10-21): with {@code charge}, the pack's {@code points.respec.cost} is taken in points
     * after the refund. Returns false when the player may not respec now (locked chapter, nothing taken, too few points).
     */
    static boolean respec(ServerPlayer p, PlayerProgress pr, ProgressModel.Chapter ch, boolean charge) {
        if (ProgressData.guide().chapters().containsKey(ch.id)) {
            return ProgressService.guideRespec(p, ch.id, charge);
        }
        if (charge && !ProgressService.rules().canRespec(pr, ch)) {
            return false;
        }
        // refund before the nodes are removed: the amount is the chapter's taken nodes (2026-10-20 review)
        ProgressRules.refundChapterSpent(pr, ch);
        for (ProgressModel.Node n : ch.nodes.values()) {
            Integer taken = pr.taken.remove(n.key);
            if (taken != null) {
                Rewards.revokeSkill(p, pr, n, taken);
            }
        }
        int cost = charge ? ProgressRules.respecCost(ch) : 0;
        if (cost > 0) {
            pr.spent.merge(ProgressRules.key(ch), cost, Integer::sum);
        }
        return true;
    }
}
