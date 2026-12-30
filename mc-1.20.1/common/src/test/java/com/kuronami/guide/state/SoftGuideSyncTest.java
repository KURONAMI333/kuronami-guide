package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.client.GuideClientView;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** reached_when is evaluated on the server and reaches the client as guide_reached, never as a client rule. */
class SoftGuideSyncTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);

    private static GuideData data() {
        return GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"icon": {"id": "minecraft:book"}, "features": {"soft_progress": true},
                         "values": {"insight": {"owner": "team", "start": 0}}}
                        """),
                Map.of("chapters/c.json", """
                        {"book": "test:main", "items": {
                          "soft_a": {"reached_when": {"type": "value", "value": "insight", "min": 1},
                                     "stages": [{"tasks": [{"type": "checkmark"}]}]},
                          "plain": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}}
                        """));
    }

    @Test
    void reachedWhenIsSentAsGuideReachedKeys() {
        GuideData data = data();
        GuideRules rules = new GuideRules(data, Set.of());
        GuideOps ops = new GuideOps(data, rules);
        GuideState state = new GuideState();

        JsonObject before = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertFalse(before.has("guide_reached"), "nothing reached yet, so the map is omitted");

        ops.addValue(state, SOLO, "insight", 1);
        JsonObject after = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        JsonArray reached = after.getAsJsonArray("guide_reached");
        assertEquals(1, reached.size());
        assertEquals("test:c/soft_a", reached.get(0).getAsString());

        GuideClientView view = GuideClientView.read(after);
        assertTrue(view.isGuideReached("test:c/soft_a"));
        assertFalse(view.isGuideReached("test:c/plain"));
    }

    @Test
    void bundleCarriesSoftProgressFlagAndDropsTheCondition() {
        GuideData data = data();
        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        JsonObject bundle = mapped.bundle();

        JsonObject features = bundle.getAsJsonObject("book_settings").getAsJsonObject("test:main")
                .getAsJsonObject("features");
        assertTrue(features.has("soft_progress"));
        assertTrue(features.get("soft_progress").getAsBoolean());

        JsonObject nodes = bundle.getAsJsonObject("chapters").getAsJsonObject("test:c").getAsJsonObject("nodes");
        JsonObject soft = nodes.getAsJsonObject("soft_a");
        assertFalse(soft.has("reached_when"), "the client must not receive the raw condition");
        assertTrue(soft.get("has_reached_when").getAsBoolean());
        assertFalse(nodes.getAsJsonObject("plain").has("has_reached_when"));
    }

    @Test
    void softProgressIsOffByDefaultInEveryPreset() {
        for (String preset : new String[]{"quest_tree", "guidebook", "minimal"}) {
            JsonObject json = JsonParser.parseString("{\"preset\": \"" + preset + "\"}").getAsJsonObject();
            assertFalse(com.kuronami.guide.data.Features.of(json).softProgress(), preset);
        }
        JsonObject on = JsonParser.parseString("{\"soft_progress\": true}").getAsJsonObject();
        assertTrue(com.kuronami.guide.data.Features.of(on).softProgress());
    }
}
