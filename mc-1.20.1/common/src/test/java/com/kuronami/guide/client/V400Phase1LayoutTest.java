package com.kuronami.guide.client;

import com.kuronami.guide.scene.GuideScene;
import com.kuronami.guide.scene.SceneOptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-Java layout tests for v4.0.0 Phase 1: Pillar 2 left-page 3D dominance (69–74%), single-pass non-mutating
 * {@link GuidePageLayout.PlacedScene#frameH()}, horizontal padding relaxation clamped inside {@code pageRect},
 * unified bar options, and Foundation 0 responsive {@link GuideLayoutAudit}.
 */
final class V400Phase1LayoutTest {

    private static final GuidePageLayout.Measurer MEASURER = new GuidePageLayout.Measurer() {
        @Override
        public int lineHeight(float scale) {
            return Math.max(1, Math.round(9f * scale));
        }

        @Override
        public int width(String text, float scale) {
            if (text == null || text.isEmpty()) {
                return 0;
            }
            int w = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '§' && i + 1 < text.length()) {
                    i++;
                    continue;
                }
                w += c > 0x7F ? 9 : 6;
            }
            return Math.round(w * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            return GuidePageLayout.wrapLines(text == null ? "" : text, firstWidth, width, s -> width(s, scale));
        }

        @Override
        public String display(FtbText.Token token) {
            return token.text() == null ? "" : token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 116; // 98px default frame + 18px controls
        }

        @Override
        public int sceneControlsHeight(String target) {
            return GuideScene.CONTROLS;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredW, int declaredH, int maxWidth) {
            return new GuidePageLayout.Size(Math.min(maxWidth, 120), 80);
        }
    };

    private static SpreadPageLayout.Input soloSceneInput() {
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines(
                "{scene:example:workbench}\n\n"
                        + "## Details\n\n"
                        + "A detailed explanation paragraph that flows naturally onto the facing right page."));
        return new SpreadPageLayout.Input("Chapter One", "Crafting Bench", "Optional subtitle",
                true, false, false, true, true, false, 0, 0, blocks,
                null, null, List.of(), List.of(), 1.0f, BookShell.ChromeSpec.EMPTY, false, 0);
    }

    @Test
    void soloHeroSceneClaims69To80PercentOfLeftPageAcrossKeyViewports() {
        // Real available contentRect heights (excluding footer): 427x240 -> 156px, 569x320 -> 232px, 640x360 -> 272px
        int[][] viewports = {{427, 240, 95}, {569, 320, 170}, {640, 360, 210}};
        for (int[] vp : viewports) {
            BookAppearance.Metrics mt = BookAppearance.responsive(vp[0], vp[1], BookAppearance.Metrics.DEFAULT, false);
            SpreadPageLayout.Document doc = SpreadPageLayout.layout(mt, MEASURER, vp[0], vp[1], soloSceneInput());
            assertFalse(doc.spreads().isEmpty());
            SpreadPageLayout.PageSide left = doc.spreads().get(0).left();
            SpreadPageLayout.PageSide right = doc.spreads().get(0).right();

            GuidePageLayout.PlacedScene placed = left.blocks().stream()
                    .filter(b -> b instanceof GuidePageLayout.PlacedScene)
                    .map(b -> (GuidePageLayout.PlacedScene) b)
                    .findFirst().orElseThrow(() -> new AssertionError("expected scene on Page 1"));

            assertTrue(placed.showControls());
            assertEquals(placed.h() - GuideScene.CONTROLS, placed.frameH(),
                    "frameH must exclude control bar height cleanly");
            assertTrue(placed.frameH() >= vp[2],
                    "expected frameH >= " + vp[2] + " at " + vp[0] + "x" + vp[1] + ", got " + placed.frameH());
            // Horizontal padding relaxed by 4px each side while strictly clamped inside pageRect
            assertTrue(placed.w() > left.contentRect().w(),
                    "solo hero scene should widen beyond inner contentW");
            assertTrue(placed.x() >= left.pageRect().x() + 2 && placed.x() + placed.w() <= left.pageRect().right() - 2,
                    "widened scene must remain strictly inside left pageRect");
            // Never spills into footer
            assertTrue(placed.y() + placed.h() <= left.footerRect().y(),
                    "scene + bar must stay above footer");
            // Compact 1-row hero header uses 16px icon
            assertNotNull(left.header().heroIcon());
            assertEquals(16, left.header().heroIcon().w());
            // Subsequent heading/prose cleanly flows to Page 2 (right page)
            assertFalse(right.blocks().isEmpty(), "following details should flow onto Page 2");
        }
    }

    @Test
    void multiScenePageDoesNotTriggerSoloHeroStretch() {
        List<PageDoc.Block> blocks = PageDoc.parse(FtbText.descriptionLines("{scene:example:a}\n\n{scene:example:b}"));
        assertFalse(SpreadPageLayout.isSoloHeroScenePage(blocks));

        BookAppearance.Metrics mt = BookAppearance.responsive(569, 320, BookAppearance.Metrics.DEFAULT, false);
        SpreadPageLayout.Input input = new SpreadPageLayout.Input("Ch", "Two Scenes", null,
                true, false, false, false, false, false, 0, 0, blocks,
                null, null, List.of(), List.of(), 1.0f, BookShell.ChromeSpec.EMPTY, false, 0);
        SpreadPageLayout.Document doc = SpreadPageLayout.layout(mt, MEASURER, 569, 320, input);
        SpreadPageLayout.PageSide left = doc.spreads().get(0).left();
        assertEquals(24, left.header().heroIcon().w(), "non-solo page keeps standard 24px hero icon");
        GuidePageLayout.PlacedScene first = (GuidePageLayout.PlacedScene) left.blocks().get(0);
        assertEquals(left.contentRect().w(), first.w(), "non-solo scene keeps standard content width");
        assertEquals(98, first.frameH(), "non-solo scene keeps its natural frame height");
    }

    @Test
    void unifiedBarOptionsPreserveLegacyMethodsAndConsolidateExpandAndReset() {
        SceneOptions plain = SceneOptions.DEFAULT;
        assertFalse(plain.controlsRowShown(false));
        assertTrue(plain.resetEscapesToCorner(false));
        // Unified bar replaces floating corner chips whenever expand/reset/annotations/layers/materials exist
        assertTrue(plain.unifiedBarShown(false, false, true));
        assertTrue(plain.unifiedBarShown(false, true, false));
        SceneOptions noControls = new SceneOptions(false, true, true, true, true, true, true);
        assertFalse(noControls.unifiedBarShown(true, true, true));
    }

    @Test
    void guideLayoutAuditUsesResponsiveMetricsAcrossViewports() {
        List<GuideLayoutAudit.Finding> findings = GuideLayoutAudit.auditEntry(
                "example:kitchen", "Chapter", "Kitchen Bench", "Craft",
                "{scene:example:workbench}\n\nParagraph text that wraps cleanly across responsive widths.",
                "en_us");
        long fails = findings.stream().filter(f -> "FAIL".equals(f.severity())).count();
        assertEquals(0, fails, "responsive audit should have 0 FAILs: " + findings);
    }
}
