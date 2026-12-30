package com.kuronami.guide.state;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.client.GuideClientView;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.data.GuideDataValidator;
import com.kuronami.guide.data.Item;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reader, validator, bundle mapper, and server-authoritative {@code guide_reached} sync for soft-progress
 * {@code reached_when} items (no save bloat, live advancement updates).
 */
class SoftGuideSyncTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000);

    @Test
    void readerValidatorAndBundleMapperHandleReachedWhen() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"preset": "guidebook", "features": {"soft_progress": true}}
                        """),
                Map.of("chapters/c1.json", """
                        {"book": "test:main",
                         "items": {
                           "first": {"reached_when": {"type": "advancement", "advancement": "minecraft:story/root"}},
                           "second": {"reached_when": {"type": "item_stage", "item": "first", "min": 1}},
                           "plain": {}
                         }}
                        """));

        Item first = data.item("test:c1/first");
        Item second = data.item("test:c1/second");
        Item plain = data.item("test:c1/plain");
        assertNotNull(first.reachedWhen());
        assertNotNull(second.reachedWhen());
        assertEquals("test:c1/first", second.reachedWhen().leaf().item(),
                "relative item_stage ref resolves against the chapter");
        assertEquals(null, plain.reachedWhen());

        // validator catches broken refs in reached_when
        GuideData broken = GuideDataReader.read("test",
                Map.of("books/main.json", "{}"),
                Map.of("chapters/c1.json", """
                        {"book": "test:main",
                         "items": {"bad": {"reached_when": {"type": "item_stage", "item": "missing", "min": 1}}}}
                        """));
        GuideDataValidator.Result checked = GuideDataValidator.validate(broken, Set.of());
        assertTrue(checked.errors() > 0);
        assertTrue(checked.problems.stream().anyMatch(p -> p.path().endsWith(".reached_when")));

        // mapper strips raw reached_when and sets has_reached_when: true only when present
        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        JsonObject nodes = mapped.bundle().getAsJsonObject("chapters")
                .getAsJsonObject("test:c1").getAsJsonObject("nodes");
        JsonObject firstNode = nodes.getAsJsonObject("first");
        JsonObject plainNode = nodes.getAsJsonObject("plain");
        assertFalse(firstNode.has("reached_when"));
        assertTrue(firstNode.get("has_reached_when").getAsBoolean());
        assertFalse(plainNode.has("reached_when"));
        assertFalse(plainNode.has("has_reached_when"));
    }

    @Test
    void payloadEvaluatesReachedWhenLiveAndOmitsEmptyArray() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"preset": "guidebook", "features": {"soft_progress": true}}
                        """),
                Map.of("chapters/c1.json", """
                        {"book": "test:main",
                         "items": {
                           "mine_wood": {"reached_when": {"type": "advancement", "advancement": "minecraft:story/mine_stone"}},
                           "smelt_iron": {"reached_when": {"type": "advancement", "advancement": "minecraft:story/smelt_iron"}},
                           "reference": {}
                         }}
                        """));

        Set<String> earned = new HashSet<>();
        GameConditions port = (leaf, state, actor, now) ->
                "advancement".equals(leaf.type()) ? earned.contains(leaf.value()) : null;
        GuideRules rules = new GuideRules(data, Set.of(), port);
        GuideState state = new GuideState();

        // nothing reached -> guide_reached omitted
        JsonObject emptyPayload = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertFalse(emptyPayload.has("guide_reached"));
        GuideClientView emptyView = GuideClientView.read(emptyPayload);
        assertFalse(emptyView.guideReached("test:c1/mine_wood"));
        assertFalse(emptyView.guideReached("test:c1/reference"));

        // earn one advancement -> only that key appears in guide_reached; GuideState stays empty
        earned.add("minecraft:story/mine_stone");
        JsonObject reachedPayload = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertTrue(reachedPayload.has("guide_reached"));
        JsonArray arr = reachedPayload.getAsJsonArray("guide_reached");
        assertEquals(1, arr.size());
        assertEquals("test:c1/mine_wood", arr.get(0).getAsString());

        GuideClientView reachedView = GuideClientView.read(reachedPayload);
        assertTrue(reachedView.guideReached("test:c1/mine_wood"));
        assertFalse(reachedView.guideReached("test:c1/smelt_iron"));
        assertFalse(reachedView.guideReached("test:c1/reference"));

        // revoke advancement -> omitted again (no persistent save state left behind)
        earned.remove("minecraft:story/mine_stone");
        JsonObject revokedPayload = GuideViewPayload.build(state, rules, SOLO, NOW, null);
        assertFalse(revokedPayload.has("guide_reached"));
        assertFalse(GuideClientView.read(revokedPayload).guideReached("test:c1/mine_wood"));
        assertEquals(0, state.completions(SOLO, "test:c1/mine_wood", GuideState.Scope.TEAM));
    }
}
