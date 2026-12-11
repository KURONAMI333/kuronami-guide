package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules.State;
import org.junit.jupiter.api.Test;

import java.util.List;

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
        assertFalse(BookIndexLogic.routesToIndex("tree"));
        assertFalse(BookIndexLogic.routesToIndex(""));
        assertFalse(BookIndexLogic.routesToIndex(null));
    }
}
