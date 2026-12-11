package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bookmarks: pinning and unpinning, the ten the fore-edge holds, and one book's marks apart from another's. */
class BookBookmarksTest {

    @Test
    void togglePinsAndUnpins(@TempDir Path tmp) {
        BookBookmarks marks = new BookBookmarks(tmp.resolve("marks.json"));

        assertTrue(marks.toggle("book", "book/a"));
        assertTrue(marks.contains("book", "book/a"));
        assertEquals(List.of("book/a"), marks.list("book"));

        assertFalse(marks.toggle("book", "book/a"));
        assertFalse(marks.contains("book", "book/a"));
        assertTrue(marks.list("book").isEmpty());
    }

    @Test
    void theEleventhPinIsRefusedWithoutPushingOneOut(@TempDir Path tmp) {
        BookBookmarks marks = new BookBookmarks(tmp.resolve("marks.json"));
        for (int i = 0; i < BookBookmarks.MAX_BOOKMARKS; i++) {
            assertTrue(marks.toggle("book", "book/n" + i));
        }

        assertFalse(marks.toggle("book", "book/extra"));
        assertFalse(marks.contains("book", "book/extra"));
        assertTrue(marks.contains("book", "book/n0"));
        assertEquals(BookBookmarks.MAX_BOOKMARKS, marks.list("book").size());
    }

    @Test
    void booksKeepTheirOwnMarks(@TempDir Path tmp) {
        BookBookmarks marks = new BookBookmarks(tmp.resolve("marks.json"));
        marks.toggle("one", "shared/page");
        marks.toggle("two", "shared/page");

        marks.remove("one", "shared/page");
        assertFalse(marks.contains("one", "shared/page"));
        assertTrue(marks.contains("two", "shared/page"));
    }

    @Test
    void survivesAsJsonAndReloads(@TempDir Path tmp) {
        Path file = tmp.resolve("marks.json");
        BookBookmarks marks = new BookBookmarks(file);
        marks.toggle("book", "book/a");
        marks.toggle("book", "book/b");

        assertEquals(List.of("book/a", "book/b"), new BookBookmarks(file).list("book"));
    }

    @Test
    void tabColoursRotateBySlot() {
        assertEquals(0, BookBookmarks.colorIndex(0));
        assertEquals(1, BookBookmarks.colorIndex(1));
        assertEquals(2, BookBookmarks.colorIndex(2));
        assertEquals(3, BookBookmarks.colorIndex(3));
        assertEquals(0, BookBookmarks.colorIndex(4));
        assertEquals(3, BookBookmarks.colorIndex(-1));
    }
}
