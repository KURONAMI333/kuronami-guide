package com.kuronami.guide.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure headless regression tests for v3.0.0 Phase 2:
 * two-tier {@code overview} modes (per-chapter mixed {@code tree}/{@code gallery}/{@code catalog}/{@code list},
 * density/card/unknown presets, scroll restoration), {@code scroll} unroll/stamp/atmosphere, {@code sidebar}
 * narrow auto-collapse and {@code ←}/{@code →} history, and CJK N-gram search with strict unknown non-leakage.
 */
final class V3Phase2OverhaulTest {

    @AfterEach
    void resetStaticState() {
        OverviewConfig.clearHistory();
        GuideStampEffect.resetAll();
    }

    // --- 2-1: Two-tier overview patterns, per-chapter mix, gallery presets & scroll memory ---

    @Test
    void mixedOverviewModesPerChapterAndLegacyFallback() {
        assertEquals("tree", OverviewConfig.resolveChapterOverview("tree", "gallery", "spread", "book"));
        assertEquals("gallery", OverviewConfig.resolveChapterOverview("gallery", "tree", "book_tree", "book"));
        assertEquals("catalog", OverviewConfig.resolveChapterOverview("catalog", "tree", "book_tree", "book"));
        assertEquals("list", OverviewConfig.resolveChapterOverview("list", "gallery", "book_tree", "book"));

        // Chapter without explicit overview inherits book overview -> scroll default -> legacy index_layout
        assertEquals("gallery", OverviewConfig.resolveChapterOverview(null, "gallery", "spread", "book"));
        assertEquals("gallery", OverviewConfig.resolveChapterOverview(null, null, "spread", "scroll"));
        assertEquals("tree", OverviewConfig.resolveChapterOverview(null, null, "book_tree", "book"));
        assertEquals("list", OverviewConfig.resolveChapterOverview(null, null, "spread", "book"));
    }

    @Test
    void gallerySpecParsingOverlayAndResponsiveDensitiesWithoutNarrowOverflow() {
        OverviewConfig.GallerySpec bookSpec = OverviewConfig.GallerySpec.parse(JsonParser.parseString(
                "{\"density\":\"standard\",\"card_style\":\"parchment\",\"unknown_style\":\"seal\"}"));
        OverviewConfig.GallerySpec chOverride = OverviewConfig.GallerySpec.parse(JsonParser.parseString(
                "{\"density\":\"compact\",\"card_style\":\"blueprint\"}"));
        OverviewConfig.GallerySpec merged = bookSpec.overlay(chOverride);
        assertEquals("compact", merged.density());
        assertEquals("blueprint", merged.cardStyle());
        assertEquals("seal", merged.unknownStyle(), "unset chapter field inherits book unknown_style");

        List<String> keys = List.of("a", "b", "c", "d", "e", "f", "g", "h");

        // Wide screen densities: compact=4..5, standard=3, showcase=2
        OverviewGalleryLayout.GridPlan wideCompact = OverviewGalleryLayout.layoutGallery(
                0, 0, 420, 220, new OverviewConfig.GallerySpec("compact", "parchment", "silhouette"), keys);
        OverviewGalleryLayout.GridPlan wideStd = OverviewGalleryLayout.layoutGallery(
                0, 0, 420, 220, new OverviewConfig.GallerySpec("standard", "framed", "seal"), keys);
        OverviewGalleryLayout.GridPlan wideShow = OverviewGalleryLayout.layoutGallery(
                0, 0, 420, 220, new OverviewConfig.GallerySpec("showcase", "seal", "muted"), keys);
        assertTrue(wideCompact.columns() >= 4 && wideCompact.columns() <= 5);
        assertEquals(3, wideStd.columns());
        assertEquals(2, wideShow.columns());

        // Narrow 427x240 logical viewport (~340px inner board width): zero card overflows right boundary
        for (String density : List.of("compact", "standard", "showcase")) {
            OverviewGalleryLayout.GridPlan narrow = OverviewGalleryLayout.layoutGallery(
                    10, 20, 320, 150, new OverviewConfig.GallerySpec(density, "parchment", "silhouette"), keys);
            for (OverviewGalleryLayout.CardSlot slot : narrow.cards()) {
                assertTrue(slot.x() >= 10 && slot.x() + slot.w() <= 10 + 320,
                        "card overflows narrow area for density=" + density + ": " + slot);
            }
        }

        // Catalog 2-col layout on roomy spread page, graceful 1-col collapse on narrow page
        OverviewGalleryLayout.GridPlan catWide = OverviewGalleryLayout.layoutCatalog(0, 0, 180, 160, keys);
        OverviewGalleryLayout.GridPlan catNarrow = OverviewGalleryLayout.layoutCatalog(0, 0, 130, 160, keys);
        assertEquals(2, catWide.columns());
        assertEquals(1, catNarrow.columns());
        assertEquals("", OverviewGalleryLayout.oneLineSummary("Secret Subtitle", "Secret body", true),
                "unknown entries must hide 1-line summary");
        assertEquals("Primary subtitle", OverviewGalleryLayout.oneLineSummary("Primary subtitle", "Body", false));
    }

    @Test
    void overviewScrollMemoryRestoresPerBookAndChapterAndClearsOnLogout() {
        OverviewConfig.rememberScroll("demo:codex", "demo:ch_gallery", 142.5f);
        OverviewConfig.rememberScroll("demo:codex", "demo:ch_other", 48.0f);
        assertEquals(142.5f, OverviewConfig.rememberedScroll("demo:codex", "demo:ch_gallery"), 0.01f);
        assertEquals(48.0f, OverviewConfig.rememberedScroll("demo:codex", "demo:ch_other"), 0.01f);
        assertEquals(0f, OverviewConfig.rememberedScroll("demo:codex", "demo:missing"), 0.01f);

        OverviewConfig.clearHistory();
        assertEquals(0f, OverviewConfig.rememberedScroll("demo:codex", "demo:ch_gallery"), 0.01f);
    }

    // --- 2-2: Scroll shell unroll math, BookShell.StyleSpec, stamp slam & atmosphere ---

    @Test
    void scrollUnrollEasingAndNarrowGeometryZeroOverflow() {
        assertEquals(0.0f, ScrollUnrollMath.progress(0.0, false), 0.001f);
        float mid = ScrollUnrollMath.progress(ScrollUnrollMath.UNROLL_DURATION_SEC * 0.5, false);
        assertTrue(mid > 0.5f && mid < 1.0f, "cubic ease-out at halfway exceeds 0.5: " + mid);
        assertEquals(1.0f, ScrollUnrollMath.progress(ScrollUnrollMath.UNROLL_DURATION_SEC, false), 0.001f);
        assertEquals(1.0f, ScrollUnrollMath.progress(0.01, true), 0.001f, "reduceMotion opens immediately");

        for (int[] size : new int[][]{{427, 240}, {480, 270}, {640, 360}, {960, 540}}) {
            ScrollUnrollMath.ScrollFrame f = ScrollUnrollMath.computeFrame(size[0], size[1]);
            assertTrue(f.outerX() >= 0 && f.outerX() + f.outerW() <= size[0],
                    "scroll outer X overflow at " + size[0] + "x" + size[1]);
            assertTrue(f.outerY() >= 0 && f.outerY() + f.outerH() <= size[1],
                    "scroll outer Y overflow at " + size[0] + "x" + size[1]);
            ScrollUnrollMath.UnrollState half = ScrollUnrollMath.unrollState(f, 0.5f);
            assertFalse(half.finished());
            assertTrue(half.leftRodX() < half.rightRodX());
            ScrollUnrollMath.UnrollState full = ScrollUnrollMath.unrollState(f, 1.0f);
            assertTrue(full.finished());
            assertEquals(f.paperW(), full.revealW());
        }
    }

    @Test
    void bookShellStyleSpecParsesScrollSidebarAtmosphereAndStampOptions() {
        BookShell scroll = BookShell.fromJson(JsonParser.parseString(
                "{\"shell\":{\"style\":\"scroll\",\"atmosphere\":\"petals\",\"stamp_anim\":true,"
                        + "\"stamp_sound\":\"demo:stamp\",\"scroll_texture\":\"demo:textures/gui/washi.png\"}}")
                .getAsJsonObject());
        assertEquals("scroll", scroll.style());
        assertEquals("petals", scroll.atmosphere());
        assertTrue(scroll.styleSpec().stampAnim());
        assertEquals("demo:stamp", scroll.sounds().stamp());
        assertEquals("demo:textures/gui/washi.png", scroll.styleSpec().scrollTexture());

        BookShell sidebar = BookShell.fromJson(JsonParser.parseString(
                "{\"shell\":{\"style\":\"sidebar\",\"atmosphere\":\"dust\"}}").getAsJsonObject());
        assertEquals("sidebar", sidebar.style());
        assertEquals("dust", sidebar.atmosphere());

        BookShell legacy = BookShell.fromJson(JsonParser.parseString("{}").getAsJsonObject());
        assertEquals("book", legacy.style());
        assertEquals("none", legacy.atmosphere());
    }

    @Test
    void stampSlamTriggersOncePerSessionResetsOnRevokeAndRespectsReduceMotion() {
        assertFalse(GuideStampEffect.shouldTrigger("demo:ch/a", true, false, true),
                "must wait until shell opening finishes");
        assertTrue(GuideStampEffect.shouldTrigger("demo:ch/a", true, true, true));
        GuideStampEffect.markPlayed("demo:ch/a");
        assertFalse(GuideStampEffect.shouldTrigger("demo:ch/a", true, true, true),
                "must not replay on revisit in the same session");

        // Revoking progress re-arms the slam for re-earning
        GuideStampEffect.syncReached("demo:ch/a", false);
        assertTrue(GuideStampEffect.shouldTrigger("demo:ch/a", true, true, true));

        GuideStampEffect.SlamPose strike = GuideStampEffect.pose(0.05, false);
        assertFalse(strike.finished());
        assertTrue(strike.scale() > 1.2f, "slam starts oversized");
        GuideStampEffect.SlamPose rebound = GuideStampEffect.pose(0.22, false);
        assertTrue(rebound.dustAlpha() > 0f, "impact rebound emits dust alpha");
        GuideStampEffect.SlamPose reduced = GuideStampEffect.pose(0.05, true);
        assertTrue(reduced.finished());
        assertEquals(1.0f, reduced.scale(), 0.001f);
    }

    @Test
    void atmosphereParticlesNormalizeAndStepDeterministically() {
        assertEquals("none", GuideAtmosphere.normalize(null));
        assertEquals("petals", GuideAtmosphere.normalize("PETALS"));
        assertEquals("embers", GuideAtmosphere.normalize("embers"));
        assertEquals("dust", GuideAtmosphere.normalize("dust"));
        assertEquals("stars", GuideAtmosphere.normalize("stars"));
        assertEquals("none", GuideAtmosphere.normalize("unknown_mode"));

        GuideAtmosphere atm = new GuideAtmosphere(42L);
        atm.setPreset("petals");
        atm.step(640, 360, 0.0);
        double y0 = atm.particle(0).y;
        atm.step(640, 360, 0.04);
        assertNotEquals(y0, atm.particle(0).y, "particles advance smoothly over time");
    }

    // --- 2-3: Sidebar shell auto-collapse & navigation history ---

    @Test
    void sidebarLayoutAutoCollapsesOnNarrowAndHistoryNavigatesBackForward() {
        SidebarBookLayout.Layout wide = SidebarBookLayout.compute(640, 360, null);
        assertTrue(wide.sidebarVisible());
        assertFalse(wide.overlaySidebar());
        assertTrue(wide.contentW() >= 380);

        SidebarBookLayout.Layout narrowAuto = SidebarBookLayout.compute(427, 240, null);
        assertTrue(narrowAuto.narrow());
        assertFalse(narrowAuto.sidebarVisible(), "narrow 427x240 auto-collapses sidebar for full reading width");
        assertTrue(narrowAuto.frameX() >= 0 && narrowAuto.frameX() + narrowAuto.frameW() <= 427);
        assertTrue(narrowAuto.frameY() >= 0 && narrowAuto.frameY() + narrowAuto.frameH() <= 240);

        SidebarBookLayout.Layout narrowOpen = SidebarBookLayout.compute(427, 240, Boolean.TRUE);
        assertTrue(narrowOpen.sidebarVisible());
        assertTrue(narrowOpen.overlaySidebar(), "toggling sidebar on narrow opens it as overlay without crushing body");

        SidebarBookLayout.History hist = new SidebarBookLayout.History();
        hist.visit("b:ch/a");
        hist.visit("b:ch/b");
        hist.visit("b:ch/c");
        assertTrue(hist.canBack());
        assertFalse(hist.canForward());
        assertEquals("b:ch/b", hist.back());
        assertTrue(hist.canForward());
        assertEquals("b:ch/c", hist.forward());
        assertEquals("b:ch/b", hist.back());
        hist.visit("b:ch/d");
        assertFalse(hist.canForward(), "visiting a new entry truncates forward history");
        assertEquals("b:ch/d", hist.current());
        assertEquals("b:ch/b", hist.back());
    }

    // --- 2-4: CJK N-gram partial search & strict unknown spoiler protection ---

    @Test
    void cjkNgramSearchRanksTitleOverItemOverBodyAndNeverLeaksUnknownEntries() {
        List<GuideSearchModal.Entry> entries = List.of(
                new GuideSearchModal.Entry("k:body", "基礎手順", "第1章",
                        GuideSearch.normalizeQuery("基礎手順 第1章 溶鉱炉を焚く方法"),
                        "溶鉱炉を焚く方法", ""),
                new GuideSearchModal.Entry("k:item", "鍛冶素材", "第1章",
                        GuideSearch.normalizeQuery("鍛冶素材 第1章 溶鉱炉 鉄インゴット"),
                        "鉄を精錬する", GuideSearch.normalizeQuery("溶鉱炉 鉄インゴット")),
                new GuideSearchModal.Entry("k:title_sub", "高熱溶鉱炉の構造", "第1章",
                        GuideSearch.normalizeQuery("高熱溶鉱炉の構造 第1章 火力を保つ"),
                        "火力を保つ", ""),
                new GuideSearchModal.Entry("k:title_exact", "溶鉱炉", "第1章",
                        GuideSearch.normalizeQuery("溶鉱炉 第1章 概要"),
                        "概要", ""),
                // Unknown entry constructed with safe masked haystack only (as GuideSearchOverlay does)
                new GuideSearchModal.Entry("k:unknown", "???", "秘伝",
                        GuideSearch.normalizeQuery("??? 秘伝"), "", "")
        );

        // Tiered ranking: exact title > substring title > item name > body
        List<GuideSearchModal.Hit> ranked = GuideSearchModal.search(entries, "溶鉱炉");
        assertEquals(List.of("k:title_exact", "k:title_sub", "k:item", "k:body"),
                ranked.stream().map(GuideSearchModal.Hit::key).toList());

        // CJK 2-gram partial match without particle 'の': "高熱溶鉱炉構造" finds "高熱溶鉱炉の構造"
        List<GuideSearchModal.Hit> ngramHits = GuideSearchModal.search(entries, "高熱溶鉱炉構造");
        assertFalse(ngramHits.isEmpty(), "CJK 2-gram query must find particle-omitted Japanese title");
        assertEquals("k:title_sub", ngramHits.get(0).key());

        // Unknown entry never leaks secret text even on N-gram queries
        assertTrue(ranked.stream().noneMatch(h -> "k:unknown".equals(h.key())));
        assertTrue(GuideSearchModal.search(entries, "秘伝の奥義").stream()
                .noneMatch(h -> "k:unknown".equals(h.key()) && h.snippet().contains("奥義")));
    }

    @Test
    void unifiedBookRoutePrioritizesCustomCanvasScrollSidebarSplitIndexTree() {
        assertEquals(BookIndexLogic.BookRoute.CUSTOM_SCREEN,
                BookIndexLogic.resolveBookRoute("my:screen", true, "scroll", true, "gallery"));
        assertEquals(BookIndexLogic.BookRoute.CANVAS,
                BookIndexLogic.resolveBookRoute(null, true, "scroll", true, "gallery"));
        // scroll / sidebar take priority even when overview / index_layout is omitted!
        assertEquals(BookIndexLogic.BookRoute.SCROLL,
                BookIndexLogic.resolveBookRoute(null, false, "scroll", false, null));
        assertEquals(BookIndexLogic.BookRoute.SIDEBAR,
                BookIndexLogic.resolveBookRoute(null, false, "sidebar", false, null));
        assertEquals(BookIndexLogic.BookRoute.SPLIT,
                BookIndexLogic.resolveBookRoute(null, false, "book", true, "spread"));
        assertEquals(BookIndexLogic.BookRoute.SPREAD_INDEX,
                BookIndexLogic.resolveBookRoute(null, false, "book", false, "gallery"));
        assertEquals(BookIndexLogic.BookRoute.TREE,
                BookIndexLogic.resolveBookRoute(null, false, "book", false, null));
    }

    @Test
    void sidebarHistoryPeekDoesNotMutateCursorUntilCommit() {
        SidebarBookLayout.History h = new SidebarBookLayout.History();
        h.visit("ch/a");
        h.visit("ch/b");
        assertEquals("ch/a", h.peekBack());
        assertEquals("ch/b", h.current(), "peekBack must not mutate cursor if navigation fails");
        assertEquals("ch/a", h.back());
        assertEquals("ch/b", h.peekForward());
        assertEquals("ch/a", h.current(), "peekForward must not mutate cursor if navigation fails");
        assertEquals("ch/b", h.forward());
    }
}
