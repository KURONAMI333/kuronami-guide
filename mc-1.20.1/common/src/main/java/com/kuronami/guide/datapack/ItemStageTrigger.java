package com.kuronami.guide.datapack;

import com.google.gson.JsonObject;
import com.kuronami.guide.Constants;
import com.kuronami.guide.platform.ResourceIds;
import net.minecraft.advancements.critereon.AbstractCriterionTriggerInstance;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.DeserializationContext;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;

/**
 * The advancement trigger {@code kuronami_guide:item_stage}: fires when a guide item's done stages reach a
 * threshold. A data pack writes it as an ordinary criterion:
 * <pre>{@code
 * {"trigger":"kuronami_guide:item_stage",
 *  "conditions":{"item":"example:basics/start","min_stage":1}}
 * }</pre>
 * The optional {@code player} member is vanilla's {@code ContextAwarePredicate}, taken as usual.
 * <p>
 * The trigger fires from the server ({@code ProgressAdvancements}): once when a stage advances, for every
 * online player who shares that item, and once at login for what is already done, so a player who completes a
 * stage while a teammate is offline still receives it when they join. The instance names only the item and
 * the threshold — it reads no server state, because the client parses advancements too.
 */
public final class ItemStageTrigger extends SimpleCriterionTrigger<ItemStageTrigger.TriggerInstance> {

    /** The one instance both loaders register under {@code kuronami_guide:item_stage}. */
    public static final ItemStageTrigger INSTANCE = new ItemStageTrigger();

    private final ResourceLocation id;

    private ItemStageTrigger() {
        this.id = ResourceIds.parse(Constants.MOD_ID + ":item_stage");
    }

    @Override
    public ResourceLocation getId() {
        return id;
    }

    @Override
    protected TriggerInstance createInstance(JsonObject json, ContextAwarePredicate predicate,
                                             DeserializationContext context) {
        ResourceLocation item = ResourceIds.parse(GsonHelper.getAsString(json, "item"));
        int minStage = GsonHelper.getAsInt(json, "min_stage", 1);
        return new TriggerInstance(id, predicate, item, minStage);
    }

    /**
     * Fires for one player whose done stages for {@code item} are {@code doneStages}; criteria naming another
     * item or a higher threshold do not match. Vanilla grants a criterion once, so firing again for the same
     * item at the same threshold changes nothing.
     *
     * @param player     the player to test the criteria for
     * @param item       the item id ({@code <ns>:<chapter>/<item>}) the stage advanced on
     * @param doneStages stages of the item done for this player right now
     */
    public void fire(ServerPlayer player, ResourceLocation item, int doneStages) {
        trigger(player, instance -> instance.matches(item, doneStages));
    }

    /**
     * One {@code kuronami_guide:item_stage} criterion.
     */
    public static class TriggerInstance extends AbstractCriterionTriggerInstance {

        private final ResourceLocation item;
        private final int minStage;

        public TriggerInstance(ResourceLocation triggerId, ContextAwarePredicate player, ResourceLocation item,
                               int minStage) {
            super(triggerId, player);
            this.item = item;
            this.minStage = minStage;
        }

        /** Vanilla's optional player predicate. */
        public ContextAwarePredicate player() {
            return getPlayerPredicate();
        }

        /** The item id ({@code <ns>:<chapter>/<item>}) this criterion watches. */
        public ResourceLocation item() {
            return item;
        }

        /** The done stages of the item at which the criterion fires (written {@code min_stage}, default 1). */
        public int minStage() {
            return minStage;
        }

        /** Whether this criterion names {@code itemId} and {@code doneStages} reaches its threshold. */
        public boolean matches(ResourceLocation itemId, int doneStages) {
            return item.equals(itemId) && doneStages >= minStage;
        }
    }
}
