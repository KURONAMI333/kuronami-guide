package com.kuronami.guide.config;

import com.google.gson.JsonObject;
import com.kuronami.guide.progress.RewardPermission;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Server config defaults and per-key fallback behaviour. */
class ServerConfigTest {

    @Test
    void defaultsDisableFirstJoinBookDelivery() {
        List<String> reset = new ArrayList<>();

        ServerConfig.Values values = ServerConfig.valuesOf(new JsonObject(), reset);

        assertFalse(values.giveBook());
        assertFalse(values.dropBook());
        assertEquals(RewardPermission.DEFAULT, values.rewardPermission());
        assertTrue(values.validationReport());
        assertTrue(reset.isEmpty());
    }

    @Test
    void explicitTrueEnablesFirstJoinBookDelivery() {
        JsonObject o = new JsonObject();
        o.addProperty("give_book_on_first_join", true);
        List<String> reset = new ArrayList<>();

        ServerConfig.Values values = ServerConfig.valuesOf(o, reset);

        assertTrue(values.giveBook());
        assertTrue(reset.isEmpty());
    }

    @Test
    void brokenGiveBookValueFallsBackToFalse() {
        JsonObject o = new JsonObject();
        o.add("give_book_on_first_join", new JsonObject());
        List<String> reset = new ArrayList<>();

        ServerConfig.Values values = ServerConfig.valuesOf(o, reset);

        assertFalse(values.giveBook());
        assertEquals(List.of("give_book_on_first_join"), reset);
    }

    @Test
    void aBrokenKeyFallsBackToItsDefaultWithoutResettingTheOthers() {
        JsonObject o = new JsonObject();
        o.addProperty("give_book_on_first_join", true);
        o.addProperty("drop_book_on_death", true);
        o.add("reward_command_permission_level", new JsonObject());
        o.addProperty("validation_report", false);
        List<String> reset = new ArrayList<>();

        ServerConfig.Values values = ServerConfig.valuesOf(o, reset);

        assertTrue(values.giveBook());
        assertTrue(values.dropBook());
        assertEquals(RewardPermission.DEFAULT, values.rewardPermission());
        assertFalse(values.validationReport());
        assertEquals(List.of("reward_command_permission_level"), reset);
    }

    @Test
    void aNonNumericPermissionFallsBackAndGoodKeysStillApply() {
        JsonObject o = new JsonObject();
        o.addProperty("reward_command_permission_level", "not a number");
        o.addProperty("validation_report", false);
        List<String> reset = new ArrayList<>();

        ServerConfig.Values values = ServerConfig.valuesOf(o, reset);

        assertFalse(values.giveBook());
        assertEquals(RewardPermission.DEFAULT, values.rewardPermission());
        assertFalse(values.validationReport());
        assertEquals(List.of("reward_command_permission_level"), reset);
    }
}
