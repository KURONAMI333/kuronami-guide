package com.kuronami.guide.client;

import com.kuronami.guide.scene.SceneSpec;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for v3.0.0 Phase 3: universal 3D {@code {model_view}} parsing & layout, AABB auto-fit scaling,
 * {@code {scene}} spatial box annotations, {@code {drops}} parsing & layout, and headless {@code kg_layout_audit}.
 */
class V3Phase3OverhaulTest {

    @Test
    void modelViewParsesAllFourModesAndDefaults() {
        PageDoc.ModelView item = PageDoc.parseModelViewSpec(
                "minecraft:diamond_sword mode=item scale=auto rotate=true yaw=-40 pitch=20 height=110 name=\"Blade\"");
        assertNotNull(item);
        assertEquals("item", item.mode());
        assertEquals("minecraft:diamond_sword", item.target());
        assertTrue(item.autoScale());
        assertEquals(1.0f, item.scale(), 0.001f);
        assertEquals(-40f, item.yaw(), 0.001f);
        assertEquals(20f, item.pitch(), 0.001f);
        assertEquals(110, item.height());
        assertEquals("Blade", item.name());

        PageDoc.ModelView armor = PageDoc.parseModelViewSpec(
                "mode=armor_set head=minecraft:iron_helmet chest=minecraft:iron_chestplate legs=minecraft:iron_leggings feet=minecraft:iron_boots mainhand=minecraft:iron_sword");
        assertNotNull(armor);
        assertEquals("armor_set", armor.mode());
        assertEquals("minecraft:iron_helmet", armor.head());
        assertEquals("minecraft:iron_sword", armor.mainhand());

        // Auto-detects armor_set when head/chest specified without explicit mode
        PageDoc.ModelView autoArmor = PageDoc.parseModelViewSpec("head=minecraft:golden_helmet");
        assertNotNull(autoArmor);
        assertEquals("armor_set", autoArmor.mode());

        PageDoc.ModelView block = PageDoc.parseModelViewSpec(
                "minecraft:blast_furnace mode=block block_state=\"facing=south,lit=true\" scale=1.25");
        assertNotNull(block);
        assertEquals("block", block.mode());
        assertEquals("facing=south,lit=true", block.blockState());
        assertFalse(block.autoScale());
        assertEquals(1.25f, block.scale(), 0.001f);

        PageDoc.ModelView entity = PageDoc.parseModelViewSpec(
                "minecraft:iron_golem mode=entity style=silhouette tint=#1A1715 scale=auto");
        assertNotNull(entity);
        assertEquals("entity", entity.mode());
        assertEquals("silhouette", entity.style());
        assertEquals(0xFF1A1715, entity.tint());
        assertTrue(entity.autoScale());

        // Full description parsing emits ModelView block
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines(
                "Intro\n{model_view:minecraft:netherite_sword mode=item height=96}\nAfter"));
        assertTrue(blocks.stream().anyMatch(b -> b instanceof PageDoc.ModelView));
    }

    @Test
    void aabbAutoFitNormalizesTinyStandardWideAndBossEntitiesIntoTargetBand() {
        int boxX = 20, boxY = 10, boxW = 140, boxH = 100;
        ModelStageMath.EntityFit cod = ModelStageMath.fitEntityAabb(0.5, 0.3, 0.5, boxX, boxY, boxW, boxH, 1.0f, 0f);
        ModelStageMath.EntityFit human = ModelStageMath.fitEntityAabb(0.6, 1.8, 0.6, boxX, boxY, boxW, boxH, 1.0f, 0f);
        ModelStageMath.EntityFit golem = ModelStageMath.fitEntityAabb(1.4, 2.7, 1.4, boxX, boxY, boxW, boxH, 1.0f, 0f);
        ModelStageMath.EntityFit ravager = ModelStageMath.fitEntityAabb(1.95, 2.2, 1.95, boxX, boxY, boxW, boxH, 1.0f, 0f);

        // Smaller mob gets much larger pixel-per-block scale than towering boss
        assertTrue(cod.size() > human.size(), "small fish must scale up larger per-block than humanoid");
        assertTrue(human.size() > golem.size(), "humanoid must scale larger per-block than iron golem");

        // All four fit cleanly inside 78% of box height/width (never clipping out of stage)
        assertTrue(cod.size() * 0.3 <= boxH * 0.82);
        assertTrue(human.size() * 1.8 <= boxH * 0.82);
        assertTrue(golem.size() * 2.7 <= boxH * 0.82);
        assertTrue(ravager.size() * 2.2 <= boxH * 0.82);

        // Explicit scale multiplier scales linearly for backwards compatibility
        ModelStageMath.EntityFit doubled = ModelStageMath.fitEntityAabb(0.6, 1.8, 0.6, boxX, boxY, boxW, boxH, 2.0f, 0f);
        assertEquals(human.size() * 2.0f, doubled.size(), 0.01f);

        // Spin math rests for 3000ms after drag release, then resumes smoothly without jump
        assertEquals(90f, ModelStageMath.spinYaw(-35f, true, false, true, 90f, 1000L, 3500L), 0.001f);
        assertEquals(120f, ModelStageMath.spinYaw(-35f, true, false, true, 90f, 1000L, 5000L), 0.001f);
    }

    @Test
    void sceneSpecSupportsPosLabelAndThemeDefaultColorOnBoxAnnotations() {
        String json = """
                {
                  "title": "Annotated Rig",
                  "blocks": [
                    {"pos": [0, 0, 0], "state": "minecraft:stone"},
                    {"pos": [1, 1, 1], "state": "minecraft:blast_furnace"}
                  ],
                  "annotations": [
                    {"pos": [1, 1, 1], "label": "Core Chamber", "text": "Insert fuel here."},
                    {"from": [0, 0, 0], "to": [2, 1, 2], "label": "Base Plate", "text": "Foundation", "color": "#FFAA00"}
                  ]
                }
                """;
        SceneSpec.Result res = SceneSpec.parse(json);
        assertTrue(res.ok(), "errors: " + res.errors());
        assertEquals(2, res.spec().annotations().size());

        SceneSpec.BoxAnnotation first = (SceneSpec.BoxAnnotation) res.spec().annotations().get(0);
        assertEquals(1.0, first.from().x(), 0.001);
        assertEquals(2.0, first.to().x(), 0.001);
        assertEquals(2.0, first.to().y(), 0.001);
        assertEquals("Core Chamber", first.label());
        assertEquals("Core Chamber\nInsert fuel here.", first.hoverText());
        assertTrue(first.useThemeColor(), "omitted color should defer to active theme accent");

        SceneSpec.BoxAnnotation second = (SceneSpec.BoxAnnotation) res.spec().annotations().get(1);
        assertEquals("#FFAA00", second.color());
        assertFalse(second.useThemeColor(), "explicit color must not be overridden by theme accent");
        assertEquals("Base Plate\nFoundation", second.hoverText());
    }

    @Test
    void dropsBlockParsesCountsChancesAndLayoutsCleanly() {
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines(
                "{drops:minecraft:iron_ingot*2@50%,minecraft:poppy@25%,minecraft:emerald*3 title=\"Loot Table\"}"));
        assertEquals(1, blocks.size());
        PageDoc.Drops drops = (PageDoc.Drops) blocks.get(0);
        assertEquals("Loot Table", drops.title());
        assertEquals(3, drops.entries().size());
        assertEquals("minecraft:iron_ingot", drops.entries().get(0).target());
        assertEquals(2, drops.entries().get(0).count());
        assertEquals("50%", drops.entries().get(0).chance());
        assertEquals("minecraft:poppy", drops.entries().get(1).target());
        assertEquals(1, drops.entries().get(1).count());
        assertEquals("25%", drops.entries().get(1).chance());
        assertEquals("minecraft:emerald", drops.entries().get(2).target());
        assertEquals(3, drops.entries().get(2).count());
        assertEquals("", drops.entries().get(2).chance());

        GuidePageLayout.PlacedDrops placed = GuidePageLayout.layoutDropsAt(
                drops, 0, 0, 160, GuideLayoutAudit.HEADLESS_MEASURER, 1f);
        assertTrue(placed.h() > 30);
        assertTrue(placed.cols() >= 3);
    }

    @Test
    void headlessLayoutAuditDetectsDefectsAndPassesCleanContentAndBuiltInThemes() {
        // 1. All 5 built-in themes pass WCAG contrast & luminance checks with zero FAILs
        List<GuideLayoutAudit.Finding> themeFindings = GuideLayoutAudit.auditBuiltInThemes();
        long themeFails = themeFindings.stream().filter(f -> "FAIL".equals(f.severity())).count();
        assertEquals(0, themeFails, "Built-in themes must have zero WCAG FAILs: " + themeFindings);

        // 2. Clean short entry produces zero FAILs across all locales & viewports
        List<GuideLayoutAudit.Finding> clean = GuideLayoutAudit.auditEntry(
                "ch/clean", "基礎", "携行ランタン", "夜の灯り",
                "## 概要\n暗闇を照らす安定した光源です。", "ja_jp");
        assertEquals(0, clean.stream().filter(f -> "FAIL".equals(f.severity())).count());

        // 3. Extremely long heading triggers HEADING_WRAP_OR_TRUNC detection
        List<GuideLayoutAudit.Finding> longHead = GuideLayoutAudit.auditEntry(
                "ch/long", "Chapter",
                "An Extraordinarily Verbose Multiline Entry Title That Definitely Exceeds Two Lines In Narrow View",
                "", "Body text.", "en_us");
        assertTrue(longHead.stream().anyMatch(f -> f.kind() == GuideLayoutAudit.CheckKind.HEADING_WRAP_OR_TRUNC));

        // 4. CJK line-start kinsoku detector catches leading '。' and 1-char dangling orphan
        List<GuideLayoutAudit.Finding> cjkFindings = new java.util.ArrayList<>();
        GuidePageLayout.Line l1 = new GuidePageLayout.Line(0, 10, List.of(
                new GuidePageLayout.Piece(FtbText.Token.text("長い本文の行"), "長い本文の行", 0, 0, 54, 9, false, false)));
        GuidePageLayout.Line l2 = new GuidePageLayout.Line(12, 10, List.of(
                new GuidePageLayout.Piece(FtbText.Token.text("。"), "。", 0, 12, 9, 9, false, false)));
        GuideLayoutAudit.checkLinesForCjk(List.of(l1, l2), "ch/cjk", "ja_jp", "narrow_427x240", cjkFindings);
        assertTrue(cjkFindings.stream().anyMatch(f -> f.kind() == GuideLayoutAudit.CheckKind.CJK_KINSOKU_OR_ORPHAN));
    }

    @Test
    void headlessLayoutAuditDirectorySmokeHandlesTemporaryPackCleanly() throws Exception {
        Path tmp = Files.createTempDirectory("kg_audit_smoke");
        try {
            Path chapters = tmp.resolve("chapters");
            Path scenes = tmp.resolve("scenes");
            Path lang = tmp.resolve("lang");
            Files.createDirectories(chapters);
            Files.createDirectories(scenes);
            Files.createDirectories(lang);
            Files.writeString(lang.resolve("ja_jp.json"), "{\"t.ch\":\"第1章\",\"t.e1\":\"項目1\",\"t.d1\":\"説明文です。\"}");
            Files.writeString(lang.resolve("en_us.json"), "{\"t.ch\":\"Chapter 1\",\"t.e1\":\"Entry 1\",\"t.d1\":\"Clean description.\"}");
            Files.writeString(chapters.resolve("ch1.json"),
                    "{\"title\":\"t.ch\",\"items\":{\"e1\":{\"title\":\"t.e1\",\"description\":\"t.d1\"}}}");
            Files.writeString(scenes.resolve("s1.json"),
                    "{\"blocks\":[{\"pos\":[0,0,0],\"state\":\"minecraft:stone\"}],\"annotations\":[{\"pos\":[0,0,0],\"label\":\"Stone\",\"text\":\"Base\"}]}");
            GuideLayoutAudit.AuditReport report = GuideLayoutAudit.auditDirectory(tmp, "smoke");
            assertEquals(1, report.chaptersScanned());
            assertEquals(1, report.entriesScanned());
            assertEquals(1, report.scenesScanned());
            assertEquals(0, report.crashes());
        } finally {
            try (var walk = Files.walk(tmp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) { }
                });
            }
        }
    }
}
