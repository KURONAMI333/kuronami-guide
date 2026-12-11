package com.kuronami.guide.api;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import com.kuronami.guide.platform.ResourceIds;

/**
 * A task type supplied by another mod. The progress is this type's own count, in the same units as
 * {@code ProgressRules.target(task)}; the server stores and completes it like the built-in types.
 * <p>
 * Register once, from the mod constructor or common setup:
 * <pre>{@code
 * ResourceLocation id = ResourceIds.fromNamespaceAndPath("example", "level");
 * GuideApi.registerTaskType(id, context -> context.player().experienceLevel);
 * }</pre>
 * The JSON shape of the task is the addon's; Guide only reads {@code type}, {@code count}/{@code amount} and
 * {@code conditions} unless the handler asks for more. The handler runs on the server thread about every 20 ticks.
 * <p>
 * The context carries only public values: the item's id and its stage index, never Guide's internal book model, so a
 * handler can be written against this API alone.
 */
public interface GuideTaskType {

    /** How far along this task is for the player now. Returning a value at or above the target completes it. */
    long progress(TaskContext context);

    /**
     * One task check: who is being checked, which item and stage the task belongs to, and where the task stands.
     *
     * @param player          the player whose progress is read
     * @param itemId          the item's id ({@code <ns>:<chapter>/<item>}), or null when the task has no item
     * @param stage           the index of the stage owning the task, or -1 when there is no item
     * @param task            the task's own JSON object as written by the pack
     * @param index           the task's position inside its stage
     * @param currentProgress the count Guide has stored for this task so far
     * @param maxProgress     the count this task needs to complete
     */
    record TaskContext(ServerPlayer player, @Nullable ResourceLocation itemId, int stage, JsonObject task, int index,
                       long currentProgress, long maxProgress) {

        /** The task's JSON, under its older name. */
        public JsonObject data() {
            return task;
        }
    }
}
