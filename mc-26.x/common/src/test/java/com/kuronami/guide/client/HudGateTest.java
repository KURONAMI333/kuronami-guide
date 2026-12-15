package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A book's {@code features.hud} gates the automatic HUD rows; a pin still shows the quest. */
class HudGateTest {

    @Test
    void featuresHudDefaultsToTrueAndReadsFalse() {
        JsonObject off = JsonParser.parseString("{\"features\":{\"hud\":false}}").getAsJsonObject();
        JsonObject plain = JsonParser.parseString("{}").getAsJsonObject();
        assertFalse(HudGate.hudFlag(off.getAsJsonObject("features"), off));
        assertTrue(HudGate.hudFlag(plain, plain));
        JsonObject topLevel = JsonParser.parseString("{\"hud\":false}").getAsJsonObject();
        assertFalse(HudGate.hudFlag(null, topLevel));
        assertTrue(HudGate.hudFlag(null, null));
    }

    @Test
    void aHudLessBookIsNotEnabledButTheFallbacksStayShown() {
        assertFalse(HudGate.enabled("b1", false));
        assertTrue(HudGate.enabled("b1", true));
        assertTrue(HudGate.enabled("b1", null));
        assertTrue(HudGate.enabled(null, false));
        assertTrue(HudGate.enabled(null, null));
    }
}
