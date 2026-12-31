package com.kuronami.guide.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.kuronami.guide.client.BookShell;
import com.kuronami.guide.client.GuideClientView;
import com.kuronami.guide.state.GuideRules;
import com.kuronami.guide.state.GuideState;
import com.kuronami.guide.state.GuideViewPayload;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B-1: extraction of advancement references across page text, item metadata, book shells and canvas slots,
 * server-side evaluation via {@link GuideRules}, payload sync in {@link GuideViewPayload}, client decoding in
 * {@link GuideClientView}, and {@link BookShell.SlotSpec} conditional {@code when} support.
 */
class AdvancementRefsSyncTest {

    private static final GuideState.Actor SOLO = new GuideState.Actor("p", "p", "world");
    private static final GuideState.Time NOW = new GuideState.Time(100, 1000L);

    @Test
    void extractFromExpressionFindsAllAdvancementsWithLogic() {
        assertTrue(AdvancementRefs.extractFromExpression(null).isEmpty());
        assertTrue(AdvancementRefs.extractFromExpression("   ").isEmpty());
        assertTrue(AdvancementRefs.extractFromExpression("reached:self&&done:other").isEmpty());

        Set<String> found = AdvancementRefs.extractFromExpression(
                "not:advancement:minecraft:story/root && (advancement:mod_a:path/one || advancement:mod-b:sub.2)");
        assertEquals(
                Set.of("minecraft:story/root", "mod_a:path/one", "mod-b:sub.2"),
                found);
    }

    @Test
    void extractFromTextFindsNestedIfsAndInlineWhenAttrs() {
        String prose = """
                :::if reached:self
                  :::if advancement:test:tier_one
                    :::if not:advancement:minecraft:nether/find_fortress
                    Secret
                    :::
                  :::
                :::
                {button:event=test:go label="Go" when="advancement:test:btn_dq"}
                {button:event=test:go2 label="Go2" when='advancement:test:btn_sq'}
                {button:event=test:go3 label="Go3" when=advancement:test:btn_uq}
                """;
        Set<String> found = AdvancementRefs.extractFromText(prose);
        assertEquals(
                Set.of("test:tier_one", "minecraft:nether/find_fortress",
                        "test:btn_dq", "test:btn_sq", "test:btn_uq"),
                found);
        assertTrue(AdvancementRefs.extractFromText(null).isEmpty());
        assertTrue(AdvancementRefs.extractFromText("").isEmpty());
    }

    @Test
    void collectAllGathersRefsFromItemsStagesBooksAndCanvasSlots() {
        assertTrue(AdvancementRefs.collectAll(null).isEmpty());

        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {
                          "icon": {"id": "minecraft:book"},
                          "sync_advancements": ["minecraft:story/root", "invalid-no-namespace"],
                          "frame": {
                            "layout": "canvas",
                            "slots": [
                              {"kind": "entity", "target": "minecraft:warden", "when": "advancement:test:slot_top"}
                            ]
                          },
                          "settings": {
                            "sync_advancements": ["test:settings_sync"],
                            "frame": {
                              "slots": [
                                {"kind": "text", "when": "not:advancement:test:slot_settings"}
                              ]
                            }
                          }
                        }
                        """),
                Map.of("chapters/c.json", """
                        {
                          "book": "test:main",
                          "items": {
                            "entry": {
                              "subtitle": ":::if advancement:test:sub_adv\\nSub\\n:::",
                              "description": [
                                ":::if done:self",
                                ":::if advancement:test:desc_nested",
                                "Unlocked",
                                ":::",
                                ":::"
                              ],
                              "unknown_when": "not:advancement:test:unknown_gate",
                              "stamp": {"texture": "test:textures/s1.png", "when": "advancement:test:stamp_single"},
                              "stamps": [
                                {"texture": "test:textures/s2.png", "when": "advancement:test:stamp_arr_1"},
                                {"texture": "test:textures/s3.png", "when": "reached:self&&advancement:test:stamp_arr_2"}
                              ],
                              "stages": [
                                {
                                  "description": ":::if advancement:test:stage_desc\\nStage\\n:::",
                                  "tasks": [{"type": "checkmark"}]
                                }
                              ]
                            }
                          }
                        }
                        """));

        Set<String> all = AdvancementRefs.collectAll(data);
        assertEquals(
                Set.of(
                        "test:desc_nested",
                        "test:sub_adv",
                        "test:unknown_gate",
                        "test:stamp_single",
                        "test:stamp_arr_1",
                        "test:stamp_arr_2",
                        "test:stage_desc",
                        "minecraft:story/root",
                        "test:settings_sync",
                        "test:slot_top",
                        "test:slot_settings"),
                all);
    }

    @Test
    void guideRulesReportsHooksAndEvaluatesAdvancementDone() {
        GuideData plainData = GuideDataReader.read("test",
                Map.of("books/main.json", "{}"),
                Map.of("chapters/c.json", """
                        {"book": "test:main", "items": {"plain": {"tasks": [{"type": "checkmark"}]}}}
                        """));
        GuideRules plainRules = new GuideRules(plainData, Set.of());
        assertTrue(plainRules.referencedAdvancements().isEmpty());
        assertFalse(plainRules.hasAdvancementHooks());
        assertFalse(plainRules.advancementDone("minecraft:story/root", new GuideState(), SOLO, NOW));

        GuideData reachedOnly = GuideDataReader.read("test",
                Map.of("books/main.json", "{}"),
                Map.of("chapters/c.json", """
                        {"book": "test:main", "items": {
                          "soft": {"reached_when": {"type": "mod_loaded", "mod": "minecraft"},
                                   "tasks": [{"type": "checkmark"}]}
                        }}
                        """));
        GuideRules reachedRules = new GuideRules(reachedOnly, Set.of("minecraft"));
        assertTrue(reachedRules.referencedAdvancements().isEmpty());
        assertTrue(reachedRules.hasAdvancementHooks());

        GuideData advData = GuideDataReader.read("test",
                Map.of("books/main.json", "{\"sync_advancements\": [\"minecraft:story/root\", \"test:later\"]}"),
                Map.of("chapters/c.json", "{\"book\": \"test:main\", \"items\": {}}"));
        Set<String> completed = Set.of("minecraft:story/root");
        GuideRules advRules = new GuideRules(advData, Set.of(), (leaf, state, actor, now) ->
                "advancement".equals(leaf.type())
                        && leaf.raw() != null
                        && "advancement".equals(leaf.raw().get("type").getAsString())
                        && leaf.value().equals(leaf.raw().get("advancement").getAsString())
                        && completed.contains(leaf.value()));

        assertEquals(Set.of("minecraft:story/root", "test:later"), advRules.referencedAdvancements());
        assertTrue(advRules.hasAdvancementHooks());
        assertTrue(advRules.advancementDone("minecraft:story/root", new GuideState(), SOLO, NOW));
        assertFalse(advRules.advancementDone("test:later", new GuideState(), SOLO, NOW));
        assertFalse(advRules.advancementDone("   ", new GuideState(), SOLO, NOW));
        assertFalse(advRules.advancementDone(null, new GuideState(), SOLO, NOW));
    }

    @Test
    void payloadIncludesSatisfiedAdvancementsAndOmitsWhenEmpty() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", "{\"sync_advancements\": [\"minecraft:story/root\", \"test:missing\"]}"),
                Map.of("chapters/c.json", "{\"book\": \"test:main\", \"items\": {}}"));
        GuideState state = new GuideState();

        GuideRules noneDone = new GuideRules(data, Set.of(), (leaf, s, a, t) -> false);
        JsonObject emptyPayload = GuideViewPayload.build(state, noneDone, SOLO, NOW, null);
        assertFalse(emptyPayload.has("guide_advancements"), "empty guide_advancements must be omitted");

        GuideClientView emptyView = GuideClientView.read(emptyPayload);
        assertTrue(emptyView.guideAdvancements().isEmpty());
        assertFalse(emptyView.isAdvancementDone("minecraft:story/root"));

        GuideRules oneDone = new GuideRules(data, Set.of(), (leaf, s, a, t) ->
                "advancement".equals(leaf.type()) && "minecraft:story/root".equals(leaf.value()));
        JsonObject syncedPayload = GuideViewPayload.build(state, oneDone, SOLO, NOW, null);
        assertTrue(syncedPayload.has("guide_advancements"));
        JsonArray arr = syncedPayload.getAsJsonArray("guide_advancements");
        assertEquals(1, arr.size());
        assertEquals("minecraft:story/root", arr.get(0).getAsString());

        GuideClientView syncedView = GuideClientView.read(syncedPayload);
        assertEquals(Set.of("minecraft:story/root"), syncedView.guideAdvancements());
        assertTrue(syncedView.isAdvancementDone("minecraft:story/root"));
        assertFalse(syncedView.isAdvancementDone("test:missing"));
        assertFalse(syncedView.isAdvancementDone(null));
        assertThrows(UnsupportedOperationException.class,
                () -> syncedView.guideAdvancements().add("other:id"));
    }

    @Test
    void slotSpecParsesWhenClampsTo256AffectsSignatureAndKeepsLegacyConstructor() {
        String longWhen = "  " + "a".repeat(300) + "  ";
        BookShell shell = BookShell.fromJson(com.google.gson.JsonParser.parseString("""
                {
                  "frame": {
                    "layout": "canvas",
                    "slots": [
                      {"id": "s1", "kind": "text", "w": 100, "h": 40, "when": "%s"},
                      {"id": "s2", "kind": "text", "w": 100, "h": 40, "when": "   "}
                    ]
                  }
                }
                """.formatted(longWhen)).getAsJsonObject());

        List<BookShell.SlotSpec> slots = shell.frame().slots();
        assertEquals(2, slots.size());
        assertEquals(256, slots.get(0).when().length());
        assertEquals("a".repeat(256), slots.get(0).when());
        assertNull(slots.get(1).when());

        BookShell.SlotSpec legacy = new BookShell.SlotSpec(
                "s1", "text", BookShell.Coord.ZERO, BookShell.Coord.ZERO,
                BookShell.Coord.ZERO, BookShell.Coord.ZERO, "frame",
                BookShell.SurfaceSpec.EMPTY, BookShell.PaddingSpec.EMPTY,
                List.of(), null, 0, null, List.of(), Map.of());
        assertNull(legacy.when());

        BookShell.SlotSpec withWhen = new BookShell.SlotSpec(
                "s1", "text", BookShell.Coord.ZERO, BookShell.Coord.ZERO,
                BookShell.Coord.ZERO, BookShell.Coord.ZERO, "frame",
                BookShell.SurfaceSpec.EMPTY, BookShell.PaddingSpec.EMPTY,
                List.of(), null, 0, null, List.of(), Map.of(), "advancement:minecraft:story/root");
        assertEquals("advancement:minecraft:story/root", withWhen.when());
        assertNotEquals(legacy.signature(), withWhen.signature());
    }
}
