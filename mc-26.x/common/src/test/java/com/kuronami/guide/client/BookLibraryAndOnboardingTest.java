package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Features;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.server.TranslationCleanup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pure-Java unit tests for v2.6.0 library hub, onboarding, cross-book links, tree labels, goal hint, and fixes (KG-M1..M6). */
final class BookLibraryAndOnboardingTest {

    @Test
    void libraryLayoutPlacesFeaturedHeroAndResponsiveHandbookGridWithoutOverlap() {
        List<BookLibraryLayout.BookSpec> sevenBooks = List.of(
                new BookLibraryLayout.BookSpec("pack:chronicle", true, null, true, true),
                new BookLibraryLayout.BookSpec("pack:alchemy", false, "Handbooks", true, false),
                new BookLibraryLayout.BookSpec("pack:forging", false, "Handbooks", true, false),
                new BookLibraryLayout.BookSpec("pack:botany", false, "Handbooks", true, false),
                new BookLibraryLayout.BookSpec("pack:runes", false, "Handbooks", true, false),
                new BookLibraryLayout.BookSpec("pack:machinery", false, "Reference", true, false),
                new BookLibraryLayout.BookSpec("pack:bestiary", false, "Reference", true, false)
        );

        // Wide screen (1920x1080 @ scale 3 -> 640x360): 3 columns
        BookLibraryLayout.Plan wide = BookLibraryLayout.layout(640, 360, true, true, sevenBooks);
        assertEquals(3, wide.columns());
        assertEquals(7, wide.cards().size());
        assertEquals(2, wide.categories().size());
        assertNotNull(wide.backButton());
        assertNotNull(wide.searchButton());
        assertEquals(wide.gridX(), wide.backButton().x());
        assertEquals(wide.gridX(), wide.searchButton().x());
        assertEquals(Math.min(wide.gridW(), BookLibraryLayout.SEARCH_BAR_MAX_W), wide.searchButton().w());
        assertEquals(wide.gridW(), wide.cards().get(0).rect().w());
        assertTrue(wide.cards().get(0).featured());
        assertNoOverlaps(wide);

        // Compact 854x480 @ scale 2 -> 427x240: 2 columns, scrollable without overlap
        BookLibraryLayout.Plan narrow = BookLibraryLayout.layout(427, 240, false, true, sevenBooks);
        assertEquals(2, narrow.columns());
        assertNull(narrow.backButton());
        assertTrue(narrow.gridX() >= 0 && narrow.gridX() + narrow.gridW() <= 427);
        assertEquals(7, narrow.cards().size());
        assertNoOverlaps(narrow);

        // Legacy pack with no summaries uses compact 56px card height
        BookLibraryLayout.Plan legacy = BookLibraryLayout.layout(500, 300, false, false, List.of(
                new BookLibraryLayout.BookSpec("a:one", false, null, false, false),
                new BookLibraryLayout.BookSpec("b:two", false, null, false, false)
        ));
        assertEquals(BookLibraryLayout.HANDBOOK_COMPACT_H, legacy.cards().get(0).rect().h());
    }

    private static void assertNoOverlaps(BookLibraryLayout.Plan plan) {
        for (int i = 0; i < plan.cards().size(); i++) {
            GuidePageLayout.Rect a = plan.cards().get(i).rect();
            assertTrue(a.x() >= 0 && a.right() <= plan.screenW(), "Card out of horizontal bounds: " + a);
            for (int j = i + 1; j < plan.cards().size(); j++) {
                GuidePageLayout.Rect b = plan.cards().get(j).rect();
                boolean overlap = a.x() < b.right() && a.right() > b.x()
                        && a.y() < b.bottom() && a.bottom() > b.y();
                assertFalse(overlap, "Cards overlap: " + a + " vs " + b);
            }
            for (BookLibraryLayout.PlacedCategory cat : plan.categories()) {
                GuidePageLayout.Rect c = cat.rect();
                boolean overlap = a.x() < c.right() && a.right() > c.x()
                        && a.y() < c.bottom() && a.bottom() > c.y();
                assertFalse(overlap, "Card overlaps category: " + a + " vs " + c);
            }
        }
    }

    @Test
    void librarySettingsAndBookMetaMetadataRoundTrip() {
        JsonObject settings = JsonParser.parseString("""
                {
                  "library": {
                    "title": "guide.pack.lib.title",
                    "subtitle": "guide.pack.lib.sub",
                    "open_mode": "last_or_library",
                    "inventory_button": "library",
                    "icon": {"id": "minecraft:nether_star"},
                    "backdrop": {"blur": false, "scrim": "#88100C18"},
                    "palette": {"accent": "#D4AC5A", "panel": "#1E1B24"}
                  }
                }
                """).getAsJsonObject();
        Map<String, String> lang = Map.of(
                "guide.pack.lib.title", "Arcane Library",
                "guide.pack.lib.sub", "Seven volumes of craft",
                "progression.pack.book.chronicle.summary", "Auto resolved chronicle summary",
                "progression.pack.ch1.start.goal", "Build your first furnace"
        );

        ClientModel.LibrarySettings ls = ClientModel.LibrarySettings.parse(settings, lang::get);
        assertEquals("Arcane Library", ls.title());
        assertEquals("Seven volumes of craft", ls.subtitle());
        assertEquals("last_or_library", ls.openMode());
        assertTrue(ls.isLibraryInventoryButton());
        assertTrue(ls.hasExplicitLook());
        assertNotNull(ls.icon());

        // Book summary auto-fallback and explicit inline
        assertEquals("Auto resolved chronicle summary",
                ClientText.resolveBookSummary(null, "pack:chronicle", lang::get));
        assertEquals("Explicit text",
                ClientText.resolveBookSummary("Explicit text", "pack:chronicle", lang::get));

        // Node goal auto-fallback and explicit blank suppression
        assertEquals("Build your first furnace",
                ClientText.resolveNodeGoal(null, false, "pack", "ch1", "start", lang::get));
        assertNull(ClientText.resolveNodeGoal("", true, "pack", "ch1", "start", lang::get));

        // GuideBundleMapper forwards v2.6.0 book fields & show_goal_hint
        JsonObject rawBook = JsonParser.parseString("""
                {
                  "title": "Chronicle",
                  "summary": "Main story",
                  "role": "featured",
                  "category": "Core",
                  "first_open": "cover",
                  "node_labels": "milestones",
                  "features": {"soft_progress": true, "show_goal_hint": false}
                }
                """).getAsJsonObject();
        Book book = new Book("pack:chronicle", "pack", "chronicle", new JsonObject(), "free",
                Map.of(), Features.ofBookJson(rawBook), new JsonObject(), List.of(), false, rawBook);
        GuideBundleMapper.Result res = GuideBundleMapper.map(
                new GuideData(Map.of(book.id(), book), Map.of(), Map.of(), Map.of()), new JsonObject());
        JsonObject perBook = res.bundle().getAsJsonObject("book_settings").getAsJsonObject("pack:chronicle");
        assertEquals("Main story", perBook.get("summary").getAsString());
        assertEquals("featured", perBook.get("role").getAsString());
        assertEquals("Core", perBook.get("category").getAsString());
        assertEquals("cover", perBook.get("first_open").getAsString());
        assertEquals("milestones", perBook.get("node_labels").getAsString());
        assertFalse(perBook.getAsJsonObject("features").get("show_goal_hint").getAsBoolean());

        ClientModel.BookMeta meta = new ClientModel.BookMeta(
                "pack:chronicle", "Chronicle", null, null, "spread", "book_tree",
                null, null, null, null, null, null, Map.of(), null, null, null,
                BookShell.EMPTY, true, null, false,
                ClientModel.BookFeatures.of(perBook.getAsJsonObject("features")),
                perBook.get("summary").getAsString(), perBook.get("role").getAsString(),
                perBook.get("category").getAsString(), perBook.get("first_open").getAsString(),
                perBook.get("node_labels").getAsString());
        assertTrue(meta.isFeatured());
        assertEquals("cover", meta.firstOpen());
        assertEquals("milestones", meta.nodeLabels());
        assertFalse(meta.showGoalHint());

        // TranslationCleanup protects .book.<name>.summary and .goal keys
        Set<String> used = TranslationCleanup.used(res.bundle());
        assertTrue(used.contains("progression.pack.book.chronicle.summary"));
    }

    @Test
    void bookOpenHistoryPersistsAndHonorsOpenModes(@TempDir Path tempDir) {
        Path file = tempDir.resolve("history.json");
        BookOpenHistory h1 = new BookOpenHistory(file);
        assertFalse(h1.hasOpenedBook("pack:chronicle"));
        assertNull(h1.lastBookId());

        List<String> books = List.of("pack:a", "pack:chronicle", "pack:b");
        // First open before any history
        assertNull(BookOpenHistory.selectInitialBook("library", null, books, "pack:chronicle"));
        assertNull(BookOpenHistory.selectInitialBook("last_or_library", null, books, "pack:chronicle"));
        assertEquals("pack:chronicle",
                BookOpenHistory.selectInitialBook("featured_or_last", null, books, "pack:chronicle"));

        h1.recordOpen("pack:chronicle");
        h1.recordChapter("pack:chronicle", "pack:ch2");
        h1.recordOpen("pack:b");
        h1.recordChapter("pack:b", "pack:b_ch3");
        assertTrue(h1.hasOpenedBook("pack:chronicle"));
        assertEquals("pack:b", h1.lastBookId());
        assertEquals("pack:ch2", h1.lastChapter("pack:chronicle"));
        assertEquals("pack:b_ch3", h1.lastChapter("pack:b"));

        // Reload from disk verifies atomic persistence of opened set, last book, and per-book last chapter
        BookOpenHistory h2 = new BookOpenHistory(file);
        assertTrue(h2.hasOpenedBook("pack:chronicle"));
        assertEquals("pack:b", h2.lastBookId());
        assertEquals("pack:ch2", h2.lastChapter("pack:chronicle"));
        assertEquals("pack:b_ch3", h2.lastChapter("pack:b"));

        // Subsequent opens with history
        assertNull(BookOpenHistory.selectInitialBook("library", h2.lastBookId(), books, "pack:chronicle"));
        assertEquals("pack:b",
                BookOpenHistory.selectInitialBook("last_or_library", h2.lastBookId(), books, "pack:chronicle"));
        assertEquals("pack:b",
                BookOpenHistory.selectInitialBook("featured_or_last", h2.lastBookId(), books, "pack:chronicle"));
    }

    @Test
    void linkTokenAliasAndThreeStageResolutionWorkAcrossBooks() {
        List<FtbText.Line> lines = FtbText.descriptionLines(
                "See {link:other:book_id Other Book} and {link:other:ch/node#sec Entry}.");
        assertEquals(1, lines.size());
        List<FtbText.Token> tokens = lines.get(0).tokens();
        FtbText.Token bookLink = tokens.stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.QUEST && "other:book_id".equals(t.target()))
                .findFirst().orElseThrow();
        assertEquals("Other Book", bookLink.text());
        FtbText.Token nodeLink = tokens.stream()
                .filter(t -> t.kind() == FtbText.Token.Kind.QUEST && "other:ch/node#sec".equals(t.target()))
                .findFirst().orElseThrow();
        assertEquals("Entry", nodeLink.text());

        Set<String> nodes = Set.of("pack:ch1/intro", "other:ch/node");
        Set<String> chapters = Set.of("pack:ch1", "other:ch");
        Set<String> books = Set.of("pack:main", "other:book_id");

        GuideLinks.ResolvedLink rNode = GuideLinks.resolveTarget("other:ch/node#sec", "pack:ch1",
                nodes::contains, chapters::contains, books::contains);
        assertEquals(GuideLinks.ResolvedLink.Kind.NODE, rNode.kind());
        assertEquals("other:ch/node", rNode.id());
        assertEquals("sec", rNode.section());

        GuideLinks.ResolvedLink rChap = GuideLinks.resolveTarget("other:ch", "pack:ch1",
                nodes::contains, chapters::contains, books::contains);
        assertEquals(GuideLinks.ResolvedLink.Kind.CHAPTER, rChap.kind());
        assertEquals("other:ch", rChap.id());

        GuideLinks.ResolvedLink rBook = GuideLinks.resolveTarget("other:book_id", "pack:ch1",
                nodes::contains, chapters::contains, books::contains);
        assertEquals(GuideLinks.ResolvedLink.Kind.BOOK, rBook.kind());
        assertEquals("other:book_id", rBook.id());
    }

    @Test
    void secondaryLabelsAvoidCollisionsAndRespectZoomThreshold() {
        GuidePageLayout.Rect t1 = new GuidePageLayout.Rect(40, 60, 22, 22);
        GuidePageLayout.Rect t2 = new GuidePageLayout.Rect(160, 60, 22, 22);
        GuidePageLayout.Rect t3 = new GuidePageLayout.Rect(160, 88, 22, 22); // blocks below t2
        GuidePageLayout.Rect currentPill = new GuidePageLayout.Rect(30, 84, 56, 13); // blocks below t1

        List<BookTreeLayout.LabelCandidate> cands = List.of(
                new BookTreeLayout.LabelCandidate("n1", t1, 48, 11),
                new BookTreeLayout.LabelCandidate("n2", t2, 54, 11)
        );
        List<GuidePageLayout.Rect> allTiles = List.of(t1, t2, t3);

        // Zoomed out below 0.65 -> empty
        assertTrue(BookTreeLayout.secondaryLabels(cands, allTiles, currentPill, 300, 180, 0.55).isEmpty());

        // Zoom >= 0.65 -> both flip above cleanly with zero collision
        List<BookTreeLayout.PlacedLabel> placed = BookTreeLayout.secondaryLabels(
                cands, allTiles, currentPill, 300, 180, 0.9);
        assertEquals(2, placed.size());
        assertEquals(t1.y() - 2 - 11, placed.get(0).rect().y());
        assertEquals(t2.y() - 2 - 11, placed.get(1).rect().y());
    }

    @Test
    void firstSummaryLineStripsMarkupAndTakesFirstSentence() {
        String raw = """
                :::if reached:self
                ## Overview
                {item:minecraft:iron_ingot}
                Forge &6iron ingots&r using a {link:pack:furnace blast furnace}. Second sentence ignored.
                """;
        assertEquals("Forge iron ingots using a blast furnace.", ClientText.firstSummaryLine(raw, 48));

        String jp = "最初の溶鉱炉を組み上げ、鉄のインゴットを精錬する。次の文は省略される。";
        assertEquals("最初の溶鉱炉を組み上げ、鉄のインゴットを精錬する。", ClientText.firstSummaryLine(jp, 48));

        String longLine = "This is a very long opening description sentence without punctuation that must be trimmed safely";
        String trimmed = ClientText.firstSummaryLine(longLine, 24);
        assertNotNull(trimmed);
        assertTrue(trimmed.length() <= 24);
        assertTrue(trimmed.endsWith("…"));
    }

    @Test
    void pixelIconDrawnSizePrevents64pxExplosionForHighResFallbacks() {
        assertEquals(12f, Tiles.pixelIconDrawnSize(11f, 12));
        assertEquals(8f, Tiles.pixelIconDrawnSize(8f, 8));
        assertEquals(9f, Tiles.pixelIconDrawnSize(9f, 64));
        assertEquals(12f, Tiles.pixelIconDrawnSize(12f, 64));
        assertEquals(6f, Tiles.pixelIconDrawnSize(6f, 12));
        assertEquals(9f, Tiles.pixelIconDrawnSize(9f, 0));
    }

    @Test
    void inventoryShelfButtonCountConsolidatesInLibraryMode() {
        assertEquals(7, InventoryButtonLayout.shelfButtonCount(7, false, false));
        assertEquals(1, InventoryButtonLayout.shelfButtonCount(7, true, false));
        assertEquals(1, InventoryButtonLayout.shelfButtonCount(1, true, false));
        assertEquals(0, InventoryButtonLayout.shelfButtonCount(0, true, false));
        assertEquals(1, InventoryButtonLayout.shelfButtonCount(0, true, true));
    }

    @Test
    void libraryLayoutAndBookHistoryGuaranteeReadOnlyPlayerUiAndCorruptRecovery(@TempDir Path tempDir) throws Exception {
        // Corrupt history file never throws and resets cleanly
        Path corrupt = tempDir.resolve("corrupt-history.json");
        java.nio.file.Files.writeString(corrupt, "{not valid json");
        BookOpenHistory recovered = new BookOpenHistory(corrupt);
        assertNull(recovered.lastBookId());
        assertNull(recovered.lastChapter("pack:a"));
        recovered.recordOpen("pack:a");
        recovered.recordChapter("pack:a", "pack:ch1");
        assertEquals("pack:ch1", new BookOpenHistory(corrupt).lastChapter("pack:a"));

        // Player-only library plan exposes strictly back, search, categories, and book cards (zero admin/editor chrome)
        BookLibraryLayout.Plan plan = BookLibraryLayout.layout(640, 360, false, false, List.of(
                new BookLibraryLayout.BookSpec("pack:a", true, null, true, false),
                new BookLibraryLayout.BookSpec("pack:b", false, "Ref", true, false)
        ));
        assertNull(plan.backButton());
        assertNotNull(plan.searchButton());
        assertEquals(2, plan.cards().size());
        assertEquals(1, plan.categories().size());
    }
}
