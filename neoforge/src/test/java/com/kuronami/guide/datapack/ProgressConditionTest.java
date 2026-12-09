package com.kuronami.guide.datapack;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The data-pack口 codecs and player pick, without a server: the {@code check} JSON round-trips untouched, the
 * referenced-params set stays empty, and the player pick takes the first server player in order (a live
 * server player cannot be built here, so the pick is judged on absent and non-player values; the positive
 * path is covered by the GameTests).
 */
class ProgressConditionTest {

    // The trigger codec reaches vanilla's player-predicate codec, which needs a bootstrapped game; its JSON
    // parsing is covered by the GameTests loading the test advancement, so only its matching is unit-tested.

    @Test
    void lootConditionCodecRoundTripsTheCheckAsWritten() {
        JsonElement check = JsonParser.parseString(
                "{\"type\":\"item_stage\",\"item\":\"example:basics/start\",\"min\":1}");
        ProgressLootCondition condition = new ProgressLootCondition(check);
        JsonElement encoded = ProgressLootCondition.CODEC.codec()
                .encodeStart(JsonOps.INSTANCE, condition).result().orElseThrow();
        assertEquals(JsonParser.parseString("{\"check\":" + check + "}"), encoded);
        ProgressLootCondition decoded = ProgressLootCondition.CODEC.codec()
                .parse(JsonOps.INSTANCE, encoded).result().orElseThrow();
        assertEquals(check, decoded.check());
    }

    @Test
    void lootConditionReferencesNoContextParams() {
        assertTrue(new ProgressLootCondition(JsonParser.parseString("{}"))
                .getReferencedContextParams().isEmpty());
    }

    @Test
    void playerPickSkipsAbsentAndNonPlayerValues() {
        assertNull(ProgressLootCondition.firstServerPlayer(null, null, null));
        assertNull(ProgressLootCondition.firstServerPlayer("a zombie", "someone", 42));
        assertNull(ProgressLootCondition.firstServerPlayer(null, new Object(), null));
    }

    @Test
    void triggerInstanceMatchesItemAndThreshold() {
        ItemStageTrigger.TriggerInstance instance = new ItemStageTrigger.TriggerInstance(
                Optional.empty(), ResourceLocation.fromNamespaceAndPath("example", "basics/start"), 2);
        ResourceLocation item = ResourceLocation.fromNamespaceAndPath("example", "basics/start");
        assertFalse(instance.matches(item, 1));
        assertTrue(instance.matches(item, 2));
        assertTrue(instance.matches(item, 3));
        assertFalse(instance.matches(ResourceLocation.fromNamespaceAndPath("example", "basics/other"), 3));
    }

}
