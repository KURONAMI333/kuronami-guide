package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-Java unit tests for v2.4.0 codex & world-immersion hooks (B-1 through B-4).
 */
class CodexImmersionTest {

    private static final class StubState implements PageConditions.State {
        Set<String> doneKeys = Set.of();
        Set<String> reachedKeys = Set.of();
        Set<String> advancements = Set.of();

        @Override
        public boolean done(String key) {
            return doneKeys.contains(key);
        }

        @Override
        public boolean claimed(String key) {
            return false;
        }

        @Override
        public boolean unlocked(String key) {
            return true;
        }

        @Override
        public boolean read(String key) {
            return false;
        }

        @Override
        public int stage(String key) {
            return 0;
        }

        @Override
        public boolean reached(String key) {
            return reachedKeys.contains(key);
        }

        @Override
        public boolean advancement(String id) {
            return advancements.contains(id);
        }
    }

    private static final GuidePageLayout.Measurer SIMPLE_MEASURER = new GuidePageLayout.Measurer() {
        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            return Math.round(text.length() * 6 * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return text.isEmpty() ? List.of() : List.of(text);
        }

        @Override
        public String display(FtbText.Token token) {
            return token.text().isBlank() ? token.target() : token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 100;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int w, int h, int maxW) {
            return new GuidePageLayout.Size(Math.min(maxW, 100), 60);
        }
    };

    private static List<PageDoc.Block> parse(String raw) {
        return PageDoc.parse(FtbText.descriptionLines(raw));
    }

    // ------------------------------------------------------------------ B-1: PageConditions & 3-level :::if

    @Test
    void pageConditionsEvaluatesReachedAndNamespacedAdvancementWithLogic() {
        StubState state = new StubState();
        state.doneKeys = Set.of("mod:ch/done_one");
        state.reachedKeys = Set.of("mod:ch/self", "mod:ch/local", "other:x/y");
        state.advancements = Set.of("minecraft:story/root", "custom_mod:nether/beacon");

        assertTrue(PageConditions.eval("reached:self", "mod:ch", "mod:ch/self", state));
        assertTrue(PageConditions.eval("reached:local", "mod:ch", "mod:ch/self", state));
        assertTrue(PageConditions.eval("reached:other:x/y", "mod:ch", "mod:ch/self", state));
        assertFalse(PageConditions.eval("reached:missing", "mod:ch", "mod:ch/self", state));

        // advancement ids must preserve their namespace and never be rewritten into currentChapter
        assertTrue(PageConditions.eval("advancement:minecraft:story/root", "mod:ch", "mod:ch/self", state));
        assertTrue(PageConditions.eval("advancement:custom_mod:nether/beacon", "mod:ch", "mod:ch/self", state));
        assertFalse(PageConditions.eval("advancement:minecraft:story/mine_stone", "mod:ch", "mod:ch/self", state));

        assertTrue(PageConditions.eval(
                "reached:self && advancement:minecraft:story/root && not:advancement:minecraft:story/mine_stone",
                "mod:ch", "mod:ch/self", state));
        assertTrue(PageConditions.eval(
                "advancement:minecraft:missing || done:done_one && reached:local",
                "mod:ch", "mod:ch/self", state));
        assertFalse(PageConditions.eval(
                "not:reached:self || advancement:minecraft:missing",
                "mod:ch", "mod:ch/self", state));
    }

    @Test
    void threeLevelNestedIfParsesAndExpandsConditionals() {
        String raw = """
                :::if reached:self
                  L1-top
                  :::if advancement:minecraft:story/root
                    L2-top
                    :::if done:leaf
                    L3-then
                    :::else
                    L3-else
                    :::
                  :::else
                  L2-else
                  :::
                :::else
                L1-else
                :::
                """;
        List<PageDoc.Block> parsed = parse(raw);
        assertEquals(1, parsed.size());
        PageDoc.Conditional l1 = assertInstanceOf(PageDoc.Conditional.class, parsed.get(0));
        assertEquals("reached:self", l1.condition());
        assertEquals(2, l1.thenBlocks().size());
        PageDoc.Conditional l2 = assertInstanceOf(PageDoc.Conditional.class, l1.thenBlocks().get(1));
        assertEquals("advancement:minecraft:story/root", l2.condition());
        assertEquals(2, l2.thenBlocks().size());
        PageDoc.Conditional l3 = assertInstanceOf(PageDoc.Conditional.class, l2.thenBlocks().get(1));
        assertEquals("done:leaf", l3.condition());
        assertEquals(1, l3.thenBlocks().size());
        assertEquals(1, l3.elseBlocks().size());

        StubState state = new StubState();
        state.reachedKeys = Set.of("mod:ch/entry");
        state.advancements = Set.of("minecraft:story/root");

        GuidePageLayout.Measurer condMeasurer = new GuidePageLayout.Measurer() {
            @Override public int lineHeight(float scale) { return SIMPLE_MEASURER.lineHeight(scale); }
            @Override public int width(String text, float scale) { return SIMPLE_MEASURER.width(text, scale); }
            @Override public List<String> wrap(String t, int fw, int w, float s) { return SIMPLE_MEASURER.wrap(t, fw, w, s); }
            @Override public String display(FtbText.Token token) { return SIMPLE_MEASURER.display(token); }
            @Override public int sceneHeight(String target, int width) { return 100; }
            @Override public GuidePageLayout.Size imageSize(String t, int w, int h, int mw) {
                return SIMPLE_MEASURER.imageSize(t, w, h, mw);
            }
            @Override
            public boolean conditionTrue(String condition) {
                return PageConditions.eval(condition, "mod:ch", "mod:ch/entry", state);
            }
        };

        List<PageDoc.Block> expanded = GuidePageLayout.expandConditionals(parsed, condMeasurer);
        assertEquals(3, expanded.size());
        assertEquals("L1-top", PageDoc.plainText(((PageDoc.Paragraph) expanded.get(0)).tokens()));
        assertEquals("L2-top", PageDoc.plainText(((PageDoc.Paragraph) expanded.get(1)).tokens()));
        assertEquals("L3-else", PageDoc.plainText(((PageDoc.Paragraph) expanded.get(2)).tokens()));
    }

    // ------------------------------------------------------------------ B-2: Entity styles, tint, parseEntitySpec, SlotSpec

    @Test
    void entityViewParsesStyleSilhouetteAndTintFormats() {
        PageDoc.EntityView normal = assertInstanceOf(PageDoc.EntityView.class,
                parse("{entity_view:minecraft:cow style=normal}").get(0));
        assertEquals("normal", normal.style());
        assertNull(normal.tint());

        PageDoc.EntityView sil = assertInstanceOf(PageDoc.EntityView.class,
                parse("{entity_view:minecraft:warden style=silhouette tint=#1A1715}").get(0));
        assertEquals("silhouette", sil.style());
        assertEquals(0xFF1A1715, sil.tint());

        PageDoc.EntityView ink = assertInstanceOf(PageDoc.EntityView.class,
                parse("{entity_view:minecraft:allay style=ink tint=#804A423A}").get(0));
        assertEquals("ink", ink.style());
        assertEquals(0x804A423A, ink.tint());

        PageDoc.EntityView silFlag = assertInstanceOf(PageDoc.EntityView.class,
                parse("{entity_view:minecraft:pig silhouette=true tint=#F0A}").get(0));
        assertEquals("silhouette", silFlag.style());
        assertEquals(0xFFFF00AA, silFlag.tint());

        // explicit style wins over silhouette=true
        PageDoc.EntityView inkWins = assertInstanceOf(PageDoc.EntityView.class,
                parse("{entity_view:minecraft:pig style=ink silhouette=true}").get(0));
        assertEquals("ink", inkWins.style());

        // legacy 7- and 8-arg constructors keep normal + null tint
        PageDoc.EntityView legacy7 = new PageDoc.EntityView("minecraft:pig", 1f, 0f, true, -45f, "", 100);
        PageDoc.EntityView legacy8 = new PageDoc.EntityView("minecraft:pig", 1f, 0f, true, -45f, "", 100, "{}");
        assertEquals("normal", legacy7.style());
        assertNull(legacy7.tint());
        assertEquals("normal", legacy8.style());
        assertNull(legacy8.tint());
    }

    @Test
    void parseEntitySpecHandlesValidAndInvalidSpecs() {
        assertNull(PageDoc.parseEntitySpec(null));
        assertNull(PageDoc.parseEntitySpec("   "));
        assertNull(PageDoc.parseEntitySpec("INVALID_TARGET"));

        PageDoc.EntityView ev = PageDoc.parseEntitySpec(
                "minecraft:enderman scale=1.5 height=120 style=silhouette tint=#223344 rotate=false");
        assertNotNull(ev);
        assertEquals("minecraft:enderman", ev.entityId());
        assertEquals(1.5f, ev.scale(), 0.001f);
        assertEquals(120, ev.height());
        assertEquals("silhouette", ev.style());
        assertEquals(0xFF223344, ev.tint());
        assertFalse(ev.rotate());
    }

    @Test
    void slotSpecAcceptsEntityKind() {
        assertTrue(BookShell.SlotSpec.KINDS.contains("entity"));
        BookShell shell = BookShell.fromJson(JsonParser.parseString("""
                {
                  "frame": {
                    "layout": "canvas",
                    "slots": [
                      {
                        "id": "boss_preview",
                        "kind": "entity",
                        "x": "10px",
                        "y": "20px",
                        "w": 120,
                        "h": 140,
                        "target": "minecraft:warden style=silhouette tint=#1A1715",
                        "props": {"style": "silhouette"}
                      }
                    ]
                  }
                }
                """).getAsJsonObject());
        assertEquals(1, shell.frame().slots().size());
        BookShell.SlotSpec slot = shell.frame().slots().get(0);
        assertEquals("entity", slot.kind());
        assertEquals("minecraft:warden style=silhouette tint=#1A1715", slot.target());
        assertEquals("silhouette", slot.props().get("style"));
    }

    // ------------------------------------------------------------------ B-3: EntryCodex unknown/stamps + {stamp}

    @Test
    void isUnknownActiveDefaultsToNotReachedSelfAndRespectsExplicitWhen() {
        StubState state = new StubState();
        assertFalse(EntryCodex.isUnknownActive(false, null, "mod:ch", "mod:ch/a", state));
        assertFalse(EntryCodex.isUnknownActive(true, null, "mod:ch", "mod:ch/a", null));

        // omitted unknown_when -> "not:reached:self"
        assertTrue(EntryCodex.isUnknownActive(true, null, "mod:ch", "mod:ch/a", state));
        assertTrue(EntryCodex.isUnknownActive(true, "  ", "mod:ch", "mod:ch/a", state));

        state.reachedKeys = Set.of("mod:ch/a");
        assertFalse(EntryCodex.isUnknownActive(true, null, "mod:ch", "mod:ch/a", state));

        // explicit unknown_when overrides default
        assertTrue(EntryCodex.isUnknownActive(true, "not:advancement:test:seen", "mod:ch", "mod:ch/a", state));
        state.advancements = Set.of("test:seen");
        assertFalse(EntryCodex.isUnknownActive(true, "not:advancement:test:seen", "mod:ch", "mod:ch/a", state));
    }

    @Test
    void parseStampsHandlesSingleAndArrayClampingAndPageSizeZero() {
        JsonObject item = JsonParser.parseString("""
                {
                  "stamp": {"texture": "test:textures/single.png", "size": 2, "page_size": 0, "position": "top_left"},
                  "stamps": [
                    {"texture": "invalid-no-colon", "when": "reached:self"},
                    {"texture": "test:textures/s1.png", "size": 99, "page_size": 4, "position": "bottom_left"},
                    {"texture": "test:textures/s2.png", "page_size": 200, "position": "unknown_pos", "when": "done:self"}
                  ]
                }
                """).getAsJsonObject();

        List<EntryCodex.StampSpec> stamps = EntryCodex.parseStamps(item);
        assertEquals(3, stamps.size());

        EntryCodex.StampSpec first = stamps.get(0);
        assertEquals("test:textures/single.png", first.texture());
        assertEquals("reached:self", first.when());
        assertEquals("top_left", first.position());
        assertEquals(6, first.size()); // clamped from 2 -> 6
        assertEquals(0, first.pageSize()); // 0 stays 0 (disabled on page)

        EntryCodex.StampSpec second = stamps.get(1);
        assertEquals(24, second.size()); // clamped from 99 -> 24
        assertEquals(12, second.pageSize()); // clamped from 4 -> 12
        assertEquals("bottom_left", second.position());

        EntryCodex.StampSpec third = stamps.get(2);
        assertEquals(10, third.size()); // default when omitted
        assertEquals(64, third.pageSize()); // clamped from 200 -> 64
        assertEquals("top_right", third.position()); // invalid position falls back
        assertEquals("done:self", third.when());
    }

    @Test
    void activeStampPrefersLaterTrueEntryAndCornerPositionPlacesAllFourCorners() {
        StubState state = new StubState();
        List<EntryCodex.StampSpec> stamps = List.of(
                new EntryCodex.StampSpec("test:textures/seen.png", "reached:self", "top_right", 10, 28),
                new EntryCodex.StampSpec("test:textures/mastered.png", "done:self", "bottom_right", 12, 32),
                new EntryCodex.StampSpec("test:textures/secret.png", "advancement:test:secret", "top_left", 10, 0));

        assertNull(EntryCodex.activeStamp(stamps, "mod:ch", "mod:ch/a", state));

        state.reachedKeys = Set.of("mod:ch/a");
        assertEquals("test:textures/seen.png",
                EntryCodex.activeStamp(stamps, "mod:ch", "mod:ch/a", state).texture());

        state.doneKeys = Set.of("mod:ch/a");
        assertEquals("test:textures/mastered.png",
                EntryCodex.activeStamp(stamps, "mod:ch", "mod:ch/a", state).texture());

        state.advancements = Set.of("test:secret");
        assertEquals("test:textures/secret.png",
                EntryCodex.activeStamp(stamps, "mod:ch", "mod:ch/a", state).texture());

        assertArrayEquals(new int[]{88, 12}, EntryCodex.cornerPosition(10, 10, 90, 60, 10, "top_right", 2));
        assertArrayEquals(new int[]{12, 12}, EntryCodex.cornerPosition(10, 10, 90, 60, 10, "top_left", 2));
        assertArrayEquals(new int[]{88, 58}, EntryCodex.cornerPosition(10, 10, 90, 60, 10, "bottom_right", 2));
        assertArrayEquals(new int[]{12, 58}, EntryCodex.cornerPosition(10, 10, 90, 60, 10, "bottom_left", 2));
    }

    @Test
    void pageDocStampParsesAndLayoutsAtAlignedPosition() {
        List<PageDoc.Block> blocks = parse(
                "{stamp:test:textures/seal.png size=36 align=center}\n"
                        + "{stamp:test:textures/big.png size=999 align=left}\n"
                        + "{stamp:test:textures/tiny.png size=2}");
        assertEquals(3, blocks.size());

        PageDoc.Stamp center = assertInstanceOf(PageDoc.Stamp.class, blocks.get(0));
        assertEquals("test:textures/seal.png", center.texture());
        assertEquals(36, center.size());
        assertEquals(PageDoc.Align.CENTER, center.align());

        PageDoc.Stamp left = assertInstanceOf(PageDoc.Stamp.class, blocks.get(1));
        assertEquals(96, left.size());
        assertEquals(PageDoc.Align.LEFT, left.align());

        PageDoc.Stamp tiny = assertInstanceOf(PageDoc.Stamp.class, blocks.get(2));
        assertEquals(12, tiny.size());
        assertEquals(PageDoc.Align.RIGHT, tiny.align());

        GuidePageLayout.PlacedStamp placedCenter = GuidePageLayout.layoutStampAt(center, 20, 50, 200);
        assertEquals(20, placedCenter.x());
        assertEquals(50, placedCenter.y());
        assertEquals(200, placedCenter.w());
        assertEquals(36, placedCenter.h());
        assertEquals(20 + (200 - 36) / 2, placedCenter.drawX());
        assertEquals(50, placedCenter.drawY());
        assertEquals(36, placedCenter.size());

        GuidePageLayout.PlacedStamp placedLeft = GuidePageLayout.layoutStampAt(left, 20, 100, 80);
        assertEquals(80, placedLeft.size(), "stamp size clamps to available column width");
        assertEquals(20, placedLeft.drawX());

        GuidePageLayout.PlacedStamp placedRight = GuidePageLayout.layoutStampAt(tiny, 20, 200, 200);
        assertEquals(20 + 200 - 12, placedRight.drawX());
    }

    // ------------------------------------------------------------------ B-4: EntryCodex.stripMetrics

    @Test
    void stripMetricsClampsGeometryAndAutoFollowsSelection() {
        EntryCodex.StripMetrics defaults = EntryCodex.stripMetrics(10, 200, 30, 5, 0, null, -1, true);
        assertEquals(56, defaults.cardW(), "non-positive rawCardW falls back to 56");
        assertEquals(30, defaults.cardH(), "null/non-positive rawCardH fills innerH");
        assertEquals(6, defaults.gap(), "negative rawGap falls back to 6");
        assertEquals(14, defaults.arrowW());
        assertEquals(24, defaults.trackX());
        assertEquals(172, defaults.trackW());

        EntryCodex.StripMetrics clampedRange = EntryCodex.stripMetrics(0, 200, 40, 4, 240, 80, 99, true);
        assertEquals(160, clampedRange.cardW(), "card_w max clamp is 160");
        assertEquals(40, clampedRange.cardH(), "card_h clamps to innerH");
        assertEquals(32, clampedRange.gap(), "gap max clamp is 32");

        EntryCodex.StripMetrics minCard = EntryCodex.stripMetrics(0, 40, 30, 3, 5, 10, 0, true);
        assertEquals(28, minCard.cardW(), "card_w min clamp is 28");
        assertEquals(20, minCard.cardH(), "card_h min clamp is 20");
        assertEquals(0, minCard.gap());
        assertEquals(0, minCard.arrowW(), "arrows hide when innerW < 48");

        // 10 cards * 50px + 9 gaps * 6px = 554 totalW; trackW = 200 - 28 = 172; maxScroll = 382
        EntryCodex.StripMetrics nav = EntryCodex.stripMetrics(10, 200, 36, 10, 50, 30, 6, true);
        assertEquals(14, nav.arrowW());
        assertEquals(172, nav.trackW());
        assertEquals(554, nav.totalW());
        assertEquals(382, nav.maxScroll());
        assertEquals(24, nav.cardX(0, 0));
        assertEquals(24 + 56 - 20, nav.cardX(1, 20));
        assertEquals(0, nav.clampScroll(-50));
        assertEquals(382, nav.clampScroll(999));

        // item 4 starts at 4 * 56 = 224, ends at 274 > 172 -> scroll advances to 274 - 172 = 102
        int scrolledRight = nav.scrollToInclude(4, 0);
        assertEquals(102, scrolledRight);
        // item 3 (168..218) is already fully inside [102..274] -> unchanged
        assertEquals(102, nav.scrollToInclude(3, scrolledRight));
        // item 1 starts at 56 < 102 -> scrolls back to 56
        assertEquals(56, nav.scrollToInclude(1, scrolledRight));
        // invalid negative index preserves clamped scroll
        assertEquals(102, nav.scrollToInclude(-1, scrolledRight));
    }
}
