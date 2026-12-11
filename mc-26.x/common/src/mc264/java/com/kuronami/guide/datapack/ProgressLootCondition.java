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
import net.minecraft.world.level.storage.loot.ValidationContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import org.jetbrains.annotations.Nullable;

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
 * should pass. No context params are required to load, on purpose: an optional player that may be absent must
 * not fail a loot table's own load-time validation in contexts that never carry one.
 * <p>
 * Wave X2 version adapter (26.4): {@code LootItemCondition} no longer extends {@code LootContextUser} there,
 * so {@link #constantValue} returns null (the result depends on the context's player, so it is never constant
 * at load time) and {@link #validate} is a no-op; the mcLate copy holds the 26.3 shape.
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

    @Override
    public MapCodec<ProgressLootCondition> codec() {
        return CODEC;
    }

    @Override
    public @Nullable Boolean constantValue(LootItemCondition.ConstantConditionEvaluationContext context) {
        return null; // depends on the context's player, so never constant at load time
    }

    @Override
    public void validate(ValidationContext context) {
        // No context params are required to load (see the class doc): an absent player just makes test() false.
    }

    @Override
    public boolean test(LootContext context) {
        ServerPlayer player = playerOf(context);
        return player != null && ProgressAdvancements.checkMet(player, check);
    }

    /**
     * The player this context is about: this entity, else the last-damage player when present, else the
     * attacking entity — each only when it is a server player; null when none of them is.
     */
    static @Nullable ServerPlayer playerOf(LootContext context) {
        Object thisEntity = context.hasParameter(LootContextParams.THIS_ENTITY)
                ? context.getOptional(LootContextParams.THIS_ENTITY) : null;
        Object lastDamagePlayer = context.hasParameter(LootContextParams.LAST_DAMAGE_PLAYER)
                ? context.getOptional(LootContextParams.LAST_DAMAGE_PLAYER) : null;
        Object attackingEntity = context.hasParameter(LootContextParams.ATTACKING_ENTITY)
                ? context.getOptional(LootContextParams.ATTACKING_ENTITY) : null;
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
