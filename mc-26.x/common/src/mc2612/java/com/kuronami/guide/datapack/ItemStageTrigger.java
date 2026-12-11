package com.kuronami.guide.datapack;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.criterion.ContextAwarePredicate;
import net.minecraft.advancements.criterion.EntityPredicate;
import net.minecraft.advancements.criterion.SimpleCriterionTrigger.SimpleInstance;
import net.minecraft.advancements.criterion.SimpleCriterionTrigger;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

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
 * stage while a teammate is offline still receives it when they join. The codec below names only the item and
 * the threshold — it reads no server state, because the client parses advancements too.
 * <p>
 * Wave X2 version adapter (26.1.2): identical to the mc263 copy except the trigger classes live in
 * {@code net.minecraft.advancements.criterion} and the player predicate is that package's
 * {@code ContextAwarePredicate} coded via {@code EntityPredicate.ADVANCEMENT_CODEC}.
 */
public final class ItemStageTrigger extends SimpleCriterionTrigger<ItemStageTrigger.TriggerInstance> {

    /** The one instance both loaders register under {@code kuronami_guide:item_stage}. */
    public static final ItemStageTrigger INSTANCE = new ItemStageTrigger();

    private ItemStageTrigger() {
    }

    @Override
    public Codec<TriggerInstance> codec() {
        return TriggerInstance.codec();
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
    public void fire(ServerPlayer player, Identifier item, int doneStages) {
        trigger(player, instance -> instance.matches(item, doneStages));
    }

    /**
     * One {@code kuronami_guide:item_stage} criterion.
     *
     * @param player    vanilla's optional player predicate
     * @param item      the item id ({@code <ns>:<chapter>/<item>}) to watch
     * @param minStage  done stages of that item at which the criterion fires (written {@code min_stage}, default 1)
     */
    public record TriggerInstance(Optional<ContextAwarePredicate> player, Identifier item, int minStage)
            implements SimpleInstance {

        /** The criterion codec: {@code player} (optional), {@code item}, {@code min_stage} (default 1). */
        public static Codec<TriggerInstance> codec() {
            return CodecHolder.CODEC;
        }

        // Built lazily: touching EntityPredicate before the game bootstraps (plain unit tests) fails, and
        // merely defining a criterion must not initialise it.
        private static final class CodecHolder {
            private static final Codec<TriggerInstance> CODEC = RecordCodecBuilder.create(instance ->
                    instance.group(
                                    EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player")
                                            .forGetter(TriggerInstance::player),
                                    Identifier.CODEC.fieldOf("item").forGetter(TriggerInstance::item),
                                    Codec.INT.optionalFieldOf("min_stage", 1).forGetter(TriggerInstance::minStage))
                            .apply(instance, TriggerInstance::new));
        }

        /** Whether this criterion names {@code itemId} and {@code doneStages} reaches its threshold. */
        public boolean matches(Identifier itemId, int doneStages) {
            return item.equals(itemId) && doneStages >= minStage;
        }
    }
}
