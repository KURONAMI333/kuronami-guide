package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.Condition;
import com.kuronami.guide.state.GameConditions;
import com.kuronami.guide.state.GuideState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Server implementation of the condition port (STAGE1C2_DESIGN §7-5). A v2 leaf the pure rules do not know carries its
 * original JSON, which is exactly a v1 condition, so the existing five built-ins (item, advancement, score, stage and
 * party size) answer it, and a kind an installed addon registered answers through the same registry the task and
 * reward gates use. A kind neither side can answer (a typo, or the owning addon is not installed) returns null —
 * unknown — instead of false, so {@code not(unknown)} stays unsatisfied here exactly as it does on a client with no
 * port. No running server or online player likewise answers null rather than a false the client cannot reproduce.
 */
public final class ServerGameConditions implements GameConditions {

    private final Supplier<MinecraftServer> server;

    public ServerGameConditions(Supplier<MinecraftServer> server) {
        this.server = server;
    }

    @Override
    public Boolean evaluate(Condition.Leaf leaf, GuideState state, GuideState.Actor actor, GuideState.Time now) {
        if (leaf == null || leaf.type() == null || leaf.raw() == null || actor == null || actor.playerId() == null) {
            return null;
        }
        if (!QuestConditions.isBuiltIn(leaf.type()) && !ConditionGauge.registered(leaf.type())) {
            return null;
        }
        MinecraftServer game = server.get();
        if (game == null) {
            return null;
        }
        try {
            UUID id = UUID.fromString(actor.playerId());
            ServerPlayer player = game.getPlayerList().getPlayer(id);
            if (player == null) {
                return null;
            }
            JsonObject condition = leaf.raw();
            if ("advancement".equals(leaf.type()) && leaf.value() != null && !leaf.value().isEmpty()
                    && !condition.has("advancement")) {
                // a leaf built in code carries the id in its value, not yet in the raw JSON the game side reads;
                // an advancement that is not registered answers false there, never error
                condition = condition.deepCopy();
                condition.addProperty("advancement", leaf.value());
            }
            return ProgressService.gameCondition(player, condition);
        } catch (IllegalArgumentException ignored) {
            // a non-player actor (a machine stand-in in a test) has no game-side answer
            return null;
        }
    }
}
