package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The read record: single and bulk marks, the counts, the saved file and a broken one. */
class BookReadStateTest {

    @Test
    void marksAndCounts(@TempDir Path tmp) {
        BookReadState state = new BookReadState(tmp.resolve("read.json"));
        List<String> nodes = List.of("b/a", "b/b", "b/c");

        assertFalse(state.isRead("b/a"));
        assertEquals(3, state.unreadCount(nodes));
        assertEquals(0, state.readCount(nodes));

        state.markRead("b/a");
        assertTrue(state.isRead("b/a"));
        assertEquals(2, state.unreadCount(nodes));
        assertEquals(1, state.readCount(nodes));

        state.markAllRead(nodes);
        assertEquals(0, state.unreadCount(nodes));
        assertEquals(3, state.readCount(nodes));

        state.clear();
        assertEquals(3, state.unreadCount(nodes));
        assertFalse(state.isRead("b/a"));
    }

    @Test
    void survivesAsJsonAndReloads(@TempDir Path tmp) {
        Path file = tmp.resolve("read.json");
        BookReadState state = new BookReadState(file);
        state.markRead("b/a");
        state.markRead("b/b");

        BookReadState reread = new BookReadState(file);
        assertTrue(reread.isRead("b/a"));
        assertTrue(reread.isRead("b/b"));
        assertFalse(reread.isRead("b/c"));
    }

    @Test
    void aBrokenFileReadsAsNothingRead(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("read.json");
        Files.writeString(file, "this is not json", StandardCharsets.UTF_8);

        BookReadState state = new BookReadState(file);
        assertFalse(state.isRead("b/a"));

        state.markRead("b/a");
        assertTrue(new BookReadState(file).isRead("b/a"));
    }

    @Test
    void readByDefaultCountsAsRead(@TempDir Path tmp) {
        BookReadState state = new BookReadState(tmp.resolve("read.json"));
        List<String> nodes = List.of("b/a", "b/b", "b/c");

        assertTrue(state.isRead("b/a", true));
        assertFalse(state.isRead("b/a", false));
        assertEquals(2, state.unreadCount(nodes, java.util.Set.of("b/a")));
        assertEquals(1, state.readCount(nodes, java.util.Set.of("b/a")));
        assertEquals(3, state.unreadCount(nodes));
    }

    @Test
    void markAllReadSkipsReadByDefaultKeys(@TempDir Path tmp) {
        Path file = tmp.resolve("read.json");
        BookReadState state = new BookReadState(file);
        List<String> nodes = List.of("b/a", "b/b", "b/c");

        state.markAllRead(nodes, java.util.Set.of("b/a"));

        assertFalse(state.isRead("b/a"), "a read-by-default key is not persisted");
        assertTrue(state.isRead("b/b"));
        assertEquals(3, state.readCount(nodes, java.util.Set.of("b/a")));
        assertEquals(0, state.unreadCount(nodes, java.util.Set.of("b/a")));

        BookReadState reread = new BookReadState(file);
        assertFalse(reread.isRead("b/a"));
        assertTrue(reread.isRead("b/b"));
        assertEquals(2, reread.readCount(nodes));
    }
}
