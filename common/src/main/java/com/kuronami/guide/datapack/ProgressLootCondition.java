package com.kuronami.guide.datapack;

import com.google.gson.JsonElement;
import com.kuronami.guide.server.ProgressAdvancements;
import com.mojang.serialization.Codec;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * The loot/predicate condition {@code kuronami_guide:progress}: whether one guide condition holds for the player
 * a loot context is about. A data pack writes it like any other condition:
 * <pre>{@code
 * {"condition":"kuronami_guide:progress",
 *  "check":{"type":"item_stage","item":"example:basics/start","min":1}}
 * }</pre>
 * {@code check} is the same JSON as a guide condition — {@code item_stage}, {@code value}, {@code all}/
 * {@code any}/{@code not}, and types other mods registered — judged by the one condition evaluator
 * ({@link ProgressAdvancements#checkMet}), so there is no second format to learn.
 * <p>
 * The player is resolved in this order: {@link LootContextParams#THIS_ENTITY} when it is a server player, then
 * {@link LootContextParams#LAST_DAMAGE_PLAYER} when the context carries it, then
 * {@link LootContextParams#ATTACKING_ENTITY} when it is a server player. When the context has no player at all
 * the condition is false (fail closed); wrap it in {@code minecraft:inverted} where a player-less context
 * should pass. {@link #getReferencedContextParams()} stays empty on purpose: an optional player that may be
 * absent must not fail a loot table's own load-time validation in contexts that never carry one.
 */
public record ProgressLootCondition(JsonElement check) implements LootItemCondition {

    /** The raw guide-condition JSON, carried through the codec without interpreting it. */
    private static final Codec<JsonElement> JSON_ELEMENT = Codec.PASSTHROUGH.xmap(
            dynamic -> dynamic.convert(JsonOps.INSTANCE).getValue(),
            element -> new Dynamic<>(JsonOps.INSTANCE, element));

    /** The codec: one {@code check} member holding the guide condition JSON as written. */
    public static final MapCodec<ProgressLootCondition> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(JSON_ELEMENT.fieldOf("check").forGetter(ProgressLootCondition::check))
                    .apply(instance, ProgressLootCondition::new));

    /** The registered type object both loaders put in {@code LOOT_CONDITION_TYPE} under {@code kuronami_guide:progress}. */
    public static final LootItemConditionType TYPE = new LootItemConditionType(CODEC);

    @Override
    public LootItemConditionType getType() {
        return TYPE;
    }

    @Override
    public boolean test(LootContext context) {
        ServerPlayer player = playerOf(context);
        return player != null && ProgressAdvancements.checkMet(player, check);
    }

    /** Empty on purpose (see the class doc): no context shape is required to load. */
    @Override
    public Set<LootContextParam<?>> getReferencedContextParams() {
        return Set.of();
    }

    /**
     * The player this context is about: this entity, else the last-damage player when present, else the
     * attacking entity — each only when it is a server player; null when none of them is.
     */
    static @Nullable ServerPlayer playerOf(LootContext context) {
        Object thisEntity = context.hasParam(LootContextParams.THIS_ENTITY)
                ? context.getParam(LootContextParams.THIS_ENTITY) : null;
        Object lastDamagePlayer = context.hasParam(LootContextParams.LAST_DAMAGE_PLAYER)
                ? context.getParam(LootContextParams.LAST_DAMAGE_PLAYER) : null;
        Object attackingEntity = context.hasParam(LootContextParams.ATTACKING_ENTITY)
                ? context.getParam(LootContextParams.ATTACKING_ENTITY) : null;
        return firstServerPlayer(thisEntity, lastDamagePlayer, attackingEntity);
    }

    /** The first of the three context values that is a server player, in the order given; null when none is. */
    static @Nullable ServerPlayer firstServerPlayer(@Nullable Object thisEntity,
                                                    @Nullable Object lastDamagePlayer,
                                                    @Nullable Object attackingEntity) {
        if (thisEntity instanceof ServerPlayer player) {
            return player;
        }
        if (lastDamagePlayer instanceof ServerPlayer player) {
            return player;
        }
        if (attackingEntity instanceof ServerPlayer player) {
            return player;
        }
        return null;
    }
}
