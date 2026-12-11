package com.kuronami.guide.server;

import com.kuronami.guide.Constants;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.Item;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Combines the per-namespace reads. A book id carried by two parts merges instead of replacing, and a book whose
 * {@code extend} names a book of another part folds into that target (its chapters follow), so an extending book
 * never stands on its own. A missing extend target only warns and keeps the book as written.
 */
final class BookMerge {

    private BookMerge() {
    }

    static GuideData merge(List<GuideData> parts) {
        Map<String, Book> books = new LinkedHashMap<>();
        Map<String, Chapter> chapters = new LinkedHashMap<>();
        Map<String, Item> items = new LinkedHashMap<>();
        Map<String, GuideData.Source> sources = new LinkedHashMap<>();
        for (GuideData part : parts) {
            for (Book book : part.books().values()) {
                Book existing = books.get(book.id());
                books.put(book.id(), existing == null ? book : existing.mergedWith(book));
            }
            chapters.putAll(part.chapters());
            items.putAll(part.items());
            sources.putAll(part.sources());
        }
        resolveExtends(books, chapters);
        return new GuideData(Map.copyOf(books), Map.copyOf(chapters), Map.copyOf(items), Map.copyOf(sources));
    }

    /** Folds each extending book into its target book and moves its chapters over; chains settle in a few passes. */
    private static void resolveExtends(Map<String, Book> books, Map<String, Chapter> chapters) {
        Set<String> settled = new LinkedHashSet<>();
        boolean progressed = true;
        int guard = 0;
        while (progressed && guard++ <= books.size() + 1) {
            progressed = false;
            for (String id : new ArrayList<>(books.keySet())) {
                if (settled.contains(id)) {
                    continue;
                }
                Book book = books.get(id);
                if (book == null) {
                    continue;
                }
                String targetId = book.extend();
                if (targetId == null || targetId.isBlank()) {
                    settled.add(id);
                    continue;
                }
                if (targetId.equals(id)) {
                    warn("Guide book {} extends itself; the extend is ignored", id);
                    settled.add(id);
                    continue;
                }
                Book target = books.get(targetId);
                if (target == null) {
                    warn("Guide book {} extends {} which was not found; the book is kept as written",
                            id, targetId);
                    settled.add(id);
                    continue;
                }
                books.put(targetId, target.mergedWith(book));
                books.remove(id);
                for (Map.Entry<String, Chapter> e : new ArrayList<>(chapters.entrySet())) {
                    Chapter chapter = e.getValue();
                    if (id.equals(chapter.bookId())) {
                        chapters.put(e.getKey(), new Chapter(chapter.id(),
                                chapter.namespace(), chapter.name(), targetId, chapter.layout(), chapter.raw(),
                                chapter.features(), chapter.items()));
                    }
                }
                settled.remove(targetId);
                progressed = true;
            }
        }
    }

    /** A failure to write the log must never fail the merge itself. */
    private static void warn(String format, Object... args) {
        try {
            Constants.LOG.warn(format, args);
        } catch (Throwable ignored) {
            // no logger on this classpath (unit tests): the merge goes on without a word
        }
    }
}
