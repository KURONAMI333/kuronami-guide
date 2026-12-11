package com.kuronami.guide.api;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * A reward type supplied by another mod, registered with {@code GuideApi.registerRewardType(id, type)}:
 * <pre>{@code
 * GuideApi.registerRewardType(id, context -> context.player().giveExperienceLevels(5));
 * }</pre>
 * The handler runs on the server after the claim was accepted; it must do its own permission and range checks and
 * must not trust the client. Exceptions are caught by Guide and logged, like the built-in rewards.
 * <p>
 * The context carries only public values: the item's id and its stage index, never Guide's internal book model.
 */
public interface GuideRewardType {

    void give(RewardContext context);

    /**
     * One reward claim.
     *
     * @param player  the player receiving the reward
     * @param itemId  the item's id ({@code <ns>:<chapter>/<item>}), or null when the reward has no item (a reward
     *                table entry)
     * @param stage   the index of the stage owning the reward, or -1 when there is no item
     * @param reward  the reward's own JSON object as written by the pack
     * @param choice  the chosen table slot, or -1 when no choice applies
     */
    record RewardContext(ServerPlayer player, @Nullable ResourceLocation itemId, int stage, JsonObject reward,
                         int choice) {

        /** The reward's JSON, under its older name. */
        public JsonObject data() {
            return reward;
        }
    }
}
