package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.progress.ProgressRules.State;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The spread index's pure helpers: its paging, its status counts and marks, its search filter and its routing. */
class BookSpreadIndexTest {

    @Test
    void pageCountFillsPages() {
        assertEquals(0, BookIndexLogic.pageCount(0, 5));
        assertEquals(1, BookIndexLogic.pageCount(1, 5));
        assertEquals(1, BookIndexLogic.pageCount(5, 5));
        assertEquals(2, BookIndexLogic.pageCount(6, 5));
        assertEquals(2, BookIndexLogic.pageCount(10, 5));
        assertEquals(3, BookIndexLogic.pageCount(11, 5));
        assertEquals(3, BookIndexLogic.pageCount(3, 0));
    }

    @Test
    void clampPageStaysInside() {
        assertEquals(0, BookIndexLogic.clampPage(0, 10, 5));
        assertEquals(1, BookIndexLogic.clampPage(1, 10, 5));
        assertEquals(1, BookIndexLogic.clampPage(2, 10, 5));
        assertEquals(1, BookIndexLogic.clampPage(99, 10, 5));
        assertEquals(0, BookIndexLogic.clampPage(-1, 10, 5));
        assertEquals(0, BookIndexLogic.clampPage(3, 0, 5));
    }

    @Test
    void pageSliceCutsInOrder() {
        List<Integer> items = List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertEquals(List.of(0, 1, 2, 3), BookIndexLogic.pageSlice(items, 0, 4));
        assertEquals(List.of(4, 5, 6, 7), BookIndexLogic.pageSlice(items, 1, 4));
        assertEquals(List.of(8, 9), BookIndexLogic.pageSlice(items, 2, 4));
        assertEquals(List.of(8, 9), BookIndexLogic.pageSlice(items, 99, 4));
        assertEquals(List.of(), BookIndexLogic.pageSlice(List.of(), 0, 4));
    }

    @Test
    void statsCountsDoneClaimAndUnread() {
        var stats = BookIndexLogic.stats(
                List.of(State.DONE, State.CLAIM, State.OPEN, State.LOCKED),
                List.of(true, false, true, false));
        assertEquals(new BookIndexLogic.Stats(4, 1, 1, 2), stats);
        assertEquals(new BookIndexLogic.Stats(0, 0, 0, 0),
                BookIndexLogic.stats(List.of(), List.of()));
        // a short read list caps the count at what both sides hold
        assertEquals(new BookIndexLogic.Stats(1, 1, 0, 0),
                BookIndexLogic.stats(List.of(State.DONE, State.OPEN), List.of(true)));
    }

    @Test
    void chapterBadgePrefersClaimThenUnreadThenDone() {
        assertEquals(BookIndexLogic.ChapterBadge.CLAIM,
                BookIndexLogic.badgeFor(new BookIndexLogic.Stats(3, 1, 1, 2)));
        assertEquals(BookIndexLogic.ChapterBadge.UNREAD,
                BookIndexLogic.badgeFor(new BookIndexLogic.Stats(3, 1, 0, 1)));
        assertEquals(BookIndexLogic.ChapterBadge.DONE,
                BookIndexLogic.badgeFor(new BookIndexLogic.Stats(3, 3, 0, 0)));
        assertEquals(BookIndexLogic.ChapterBadge.PROGRESS,
                BookIndexLogic.badgeFor(new BookIndexLogic.Stats(3, 1, 0, 0)));
        assertEquals(BookIndexLogic.ChapterBadge.PROGRESS,
                BookIndexLogic.badgeFor(new BookIndexLogic.Stats(0, 0, 0, 0)));
    }

    @Test
    void entryBadgeMarksLockedClaimDoneAndUnread() {
        assertEquals(BookIndexLogic.EntryBadge.LOCKED,
                BookIndexLogic.entryBadge(State.LOCKED, true));
        assertEquals(BookIndexLogic.EntryBadge.LOCKED,
                BookIndexLogic.entryBadge(State.EXCLUDED, false));
        assertEquals(BookIndexLogic.EntryBadge.CLAIM,
                BookIndexLogic.entryBadge(State.CLAIM, false));
        assertEquals(BookIndexLogic.EntryBadge.CLAIM,
                BookIndexLogic.entryBadge(State.CLAIM, true));
        assertEquals(BookIndexLogic.EntryBadge.DONE,
                BookIndexLogic.entryBadge(State.DONE, false));
        assertEquals(BookIndexLogic.EntryBadge.UNREAD,
                BookIndexLogic.entryBadge(State.OPEN, false));
        assertEquals(BookIndexLogic.EntryBadge.UNREAD,
                BookIndexLogic.entryBadge(State.PROGRESS, false));
        assertEquals(BookIndexLogic.EntryBadge.NONE,
                BookIndexLogic.entryBadge(State.OPEN, true));
    }

    @Test
    void matchingIndicesFiltersTitles() {
        List<String> titles = List.of("Apple", "banana", "Cherry");
        assertEquals(List.of(0, 1), BookIndexLogic.matchingIndices(titles, "a"));
        assertEquals(List.of(0), BookIndexLogic.matchingIndices(titles, "AP"));
        assertEquals(List.of(0, 1, 2), BookIndexLogic.matchingIndices(titles, ""));
        assertEquals(List.of(0, 1, 2), BookIndexLogic.matchingIndices(titles, null));
        assertEquals(List.of(0, 1), BookIndexLogic.matchingIndices(titles, "  a  "));
        assertEquals(List.of(), BookIndexLogic.matchingIndices(titles, "plum"));
    }

    @Test
    void unreadByCountsWhatThePredicateMisses() {
        assertEquals(2, BookIndexLogic.unreadBy(List.of("a", "b", "c"), i -> i == 0));
        assertEquals(0, BookIndexLogic.unreadBy(List.of("a"), i -> true));
        assertEquals(0, BookIndexLogic.unreadBy(List.of(), i -> false));
    }

    @Test
    void onlySpreadAndFlatIndexesRouteHere() {
        assertTrue(BookIndexLogic.routesToIndex("spread"));
        assertTrue(BookIndexLogic.routesToIndex("index"));
        assertTrue(BookIndexLogic.routesToIndex("book_tree"));
        assertFalse(BookIndexLogic.routesToIndex("tree"));
        assertFalse(BookIndexLogic.routesToIndex(""));
        assertFalse(BookIndexLogic.routesToIndex(null));
    }

    @Test
    void bookTreeIsItsOwnIndexLayout() {
        assertTrue(BookIndexLogic.isBookTree("book_tree"));
        assertFalse(BookIndexLogic.isBookTree("tree"));
        assertFalse(BookIndexLogic.isBookTree("spread"));
        assertFalse(BookIndexLogic.isBookTree("index"));
        assertFalse(BookIndexLogic.isBookTree(""));
        assertFalse(BookIndexLogic.isBookTree(null));
    }

    @Test
    void bookTreeLayoutSurvivesTheBookMeta() {
        // the client's JSON path as far as it runs without the game: the features object, then BookMeta's layout
        // rules (ClientModel.bookMeta itself cannot load here: it drags the whole game-bound client class in)
        ClientModel.BookMeta meta = metaFrom("{\"index_layout\": \"book_tree\"}");
        assertEquals("book_tree", meta.indexLayout());
        assertEquals("book_tree", BookIndexLogic.indexLayoutOf(meta.indexLayout()));
        // an unknown name still falls back to the plain tree
        assertEquals("tree", metaFrom("{\"index_layout\": \"bogus\"}").indexLayout());
    }

    /** A book's form from one features object, through the client's own JSON reader and BookMeta's constructor. */
    private static ClientModel.BookMeta metaFrom(String featuresJson) {
        JsonObject features = JsonParser.parseString(featuresJson).getAsJsonObject();
        ClientModel.BookFeatures switches = ClientModel.BookFeatures.of(features);
        return new ClientModel.BookMeta("kuronami_guide:test", "Test", null, null, switches.pageLayout(),
                switches.indexLayout(), null, null, null, null, null, null, Map.of(), null, null, null,
                BookShell.EMPTY, true, null, true, switches);
    }

    @Test
    void alwaysHiddenChaptersDropOutOfEveryList() {
        // the chapter list is filtered once, before any page is cut, so the hidden one reaches no list at all
        List<String> chapters = List.of("first", "secret", "second", "third");
        assertEquals(List.of("first", "second", "third"),
                BookIndexLogic.withoutAlwaysHidden(chapters, id -> id, id -> id.equals("secret")));
        assertEquals(chapters, BookIndexLogic.withoutAlwaysHidden(chapters, id -> id, id -> false));
        assertEquals(List.of(), BookIndexLogic.withoutAlwaysHidden(chapters, id -> id, id -> true));
    }

    @Test
    void rowCapacityCountsRowsAboveTheFooter() {
        assertEquals(5, BookIndexLogic.rowCapacity(100, 200, 16, 2));
        assertEquals(1, BookIndexLogic.rowCapacity(200, 200, 16, 2));
        assertEquals(1, BookIndexLogic.rowCapacity(220, 200, 16, 2));
        // a full page's last row ends at or above the footer, and one row more would cross it
        int footer = 128;
        int leftCap = BookIndexLogic.rowCapacity(51, footer, 16, 2);
        assertTrue(51 + leftCap * 16 + (leftCap - 1) * 2 <= footer);
        assertTrue(51 + (leftCap + 1) * 16 + leftCap * 2 > footer);
    }

    @Test
    void patchouliRowsFitTheirPages() {
        BookAppearance.Metrics m = BookAppearance.Metrics.forSize(272, 180);
        int contentH = m.leftPage().h() - m.padTop() - m.padBottom();
        int footer = contentH - 16;
        // the left page's rows start under header, progress and heading; the right's under search and heading
        int leftCap = BookIndexLogic.rowCapacity(18 + 22 + 11, footer, 16, 2);
        int rightCap = BookIndexLogic.rowCapacity(18 + 11, footer, 16, 2);
        assertEquals(4, leftCap);
        assertEquals(5, rightCap);
        assertEquals(4, BookIndexLogic.pageCount(16, leftCap));
        assertEquals(4, BookIndexLogic.pageCount(20, rightCap));
    }

    @Test
    void chapterProgressFollowsTasksAndProgressBar() {
        // the guidebook and minimal presets turn both off: no claim, done or n/m mark
        assertFalse(BookIndexLogic.chapterProgressShown(false, false));
        assertTrue(BookIndexLogic.chapterProgressShown(true, false));
        assertTrue(BookIndexLogic.chapterProgressShown(false, true));
        assertTrue(BookIndexLogic.chapterProgressShown(true, true));
    }

    @Test
    void aBreadcrumbOfOnlyEllipsesSaysNothing() {
        assertFalse(BookIndexLogic.crumbHasText(null));
        assertFalse(BookIndexLogic.crumbHasText(""));
        assertFalse(BookIndexLogic.crumbHasText("..."));
        assertFalse(BookIndexLogic.crumbHasText("…"));
        assertTrue(BookIndexLogic.crumbHasText("Ch..."));
        assertTrue(BookIndexLogic.crumbHasText("章"));
    }

    private static ClientModel.BookMeta meta(String id, boolean openWithoutBook) {
        return new ClientModel.BookMeta(id, id, null, null, "column", "tree", null, null, null, null,
                null, null, Map.of(), null, null, null, BookShell.EMPTY, openWithoutBook, null, true);
    }

    @Test
    void openableBooksKeepsOnlyTheOnesAllowedWithoutTheItem() {
        BookIndexLogic.VisibleBook a = new BookIndexLogic.VisibleBook("mod_a:guide", "A", List.of());
        BookIndexLogic.VisibleBook b = new BookIndexLogic.VisibleBook("mod_b:guide", "B", List.of());
        BookIndexLogic.VisibleBook c = new BookIndexLogic.VisibleBook("mod_c:guide", "C", List.of());
        List<BookIndexLogic.VisibleBook> all = List.of(a, b, c);
        assertEquals(List.of(), BookIndexLogic.openableBooks(all, id -> meta(id, false)));
        assertEquals(List.of(b), BookIndexLogic.openableBooks(all, id -> meta(id, id.equals("mod_b:guide"))));
        assertEquals(List.of(a, c), BookIndexLogic.openableBooks(all, id -> meta(id, !id.equals("mod_b:guide"))));
        // a book with no form written stays openable: the default is true
        assertEquals(all, BookIndexLogic.openableBooks(all, id -> null));
    }

    @Test
    void aReadingOnlyBookKeepsOnlyTheReadersSettings() {
        // no tasks and no HUD: a guidebook or a minimal book keeps the reading rows only
        assertTrue(BookIndexLogic.isReadingOnlySettings(ClientModel.BookFeatures.of(json("{\"tasks\": false, \"hud\": false}"))));
        assertFalse(BookIndexLogic.isReadingOnlySettings(ClientModel.BookFeatures.of(json("{\"tasks\": true, \"hud\": false}"))));
        assertFalse(BookIndexLogic.isReadingOnlySettings(ClientModel.BookFeatures.of(json("{\"tasks\": false, \"hud\": true}"))));
        assertFalse(BookIndexLogic.isReadingOnlySettings(ClientModel.BookFeatures.DEFAULT), "a quest book keeps every row");
        assertFalse(BookIndexLogic.isReadingOnlySettings(null), "an unknown book keeps every row");
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }
}
