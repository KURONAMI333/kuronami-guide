package com.kuronami.guide.api;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * A condition type supplied by another mod, registered with {@code GuideApi.registerConditionType(id, type)}:
 * <pre>{@code
 * GuideApi.registerConditionType(id, context -> context.player().experienceLevel >= 30);
 * }</pre>
 * A JSON entry {@code {"type": "yourmod:level", ...}} then gates the task or reward that lists it.
 * <p>
 * The five built-in kinds ({@code stage}, {@code score}, {@code item}, {@code advancement}, {@code party_size}) are
 * judged by the same gauge without registration, so one {@code conditions} array may mix them with registered kinds.
 * A registered id is matched with its namespace. An unregistered type fails closed, so a pack that names a missing
 * addon does not silently hand out its rewards.
 * <p>
 * A boolean condition is the 0/1 special shape of a {@link StateReader}: a pack may also write
 * {@code "min"}/{@code "max"} bounds next to it, and Guide compares the 0/1 against them in the one place that does
 * the comparison. Registering a reader and a condition under the same id replaces one with the other; the later
 * registration wins. The handler runs on the server thread; throwing makes that one check false and is logged once
 * per type.
 */
public interface GuideConditionType {

    boolean test(ConditionContext context);

    /**
     * One condition check.
     *
     * @param player    the player the condition judges
     * @param itemId    the item the condition is attached to ({@code <ns>:<chapter>/<item>}), or null for a
     *                  restriction and for an item's own display/open condition, which attach to no item here
     * @param stage     the index of the stage owning the condition, or -1 when {@code itemId} is null
     * @param condition the condition's own JSON object as written by the pack (its {@code type}, {@code args} and
     *                  {@code min}/{@code max} members included)
     * @param task      true for a task condition, false for a reward or restriction condition
     */
    record ConditionContext(ServerPlayer player, @Nullable ResourceLocation itemId, int stage, JsonObject condition,
                            boolean task) {

        /** The condition's JSON, under its older name. */
        public JsonObject data() {
            return condition;
        }
    }
}
