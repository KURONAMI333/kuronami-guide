package com.kuronami.guide.api;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * What one {@link StateReader} call may look at: the player being judged, their level, the block the condition was
 * opened from when Guide knows one, and the condition's own {@code args} object.
 *
 * @param player the player the condition judges
 * @param level  the player's level (the reader's world), or null when there is no player
 * @param pos    the block the page or condition was opened from, when Guide supplies one; most conditions supply
 *               none, and a reader that needs a position returns {@link Double#NaN} then
 * @param args   the condition's {@code "args"} object as written by the pack; an empty object when the condition
 *               carries no object {@code args}
 */
public record StateContext(ServerPlayer player, ServerLevel level, @Nullable BlockPos pos, JsonObject args) {

    public StateContext {
        args = args == null ? new JsonObject() : args;
    }
}
