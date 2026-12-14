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
        // Map.copyOf does not keep an order: two mods' books would list in whatever order the copy chose. Sort by
        // book id so every reader (and every test) sees the same deterministic order.
        Map<String, Book> orderedBooks = new LinkedHashMap<>();
        books.keySet().stream().sorted().forEach(id -> orderedBooks.put(id, books.get(id)));
        return new GuideData(java.util.Collections.unmodifiableMap(orderedBooks),
                Map.copyOf(chapters), Map.copyOf(items), Map.copyOf(sources));
    }

    /**
     * Folds each extending book into its final target and moves its chapters over. Every book's final target is
     * resolved from the snapshot taken before any book is removed (visited set per chain, cycles kept as
     * written), so a three-deep chain settles on its last book in any read order and the removal of folded
     * books cannot shrink the work bound mid-merge.
     */
    private static void resolveExtends(Map<String, Book> books, Map<String, Chapter> chapters) {
        Map<String, String> immediate = new LinkedHashMap<>();
        for (Book book : books.values()) {
            String targetId = book.extend();
            if (targetId != null && !targetId.isBlank()) {
                immediate.put(book.id(), targetId);
            }
        }
        Map<String, String> finalOf = new LinkedHashMap<>();
        Map<String, Integer> depthOf = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : immediate.entrySet()) {
            String id = e.getKey();
            String targetId = e.getValue();
            if (targetId.equals(id)) {
                warn("Guide book {} extends itself; the extend is ignored", id);
                continue;
            }
            Set<String> visited = new LinkedHashSet<>();
            String current = id;
            String end = null;
            int hops = 0;
            while (true) {
                String next = immediate.get(current);
                if (next == null) {
                    end = current;
                    break;
                }
                if (!visited.add(current)) {
                    end = null;
                    break;
                }
                hops++;
                if (next.equals(current)) {
                    end = null;
                    break;
                }
                if (!books.containsKey(next)) {
                    warn("Guide book {} extends {} which was not found; the book is kept as written", id, next);
                    end = null;
                    break;
                }
                current = next;
            }
            if (end == null) {
                if (visited.size() > 1) {
                    warn("Guide book {} is part of an extend cycle; the books are kept as written", id);
                }
                continue;
            }
            if (!end.equals(id)) {
                finalOf.put(id, end);
                depthOf.put(id, hops);
            }
        }
        // Fold shallow books first so a deeper extending book's keys win per key, as a chain read in order would.
        List<String> extending = new ArrayList<>(finalOf.keySet());
        extending.sort((a, b) -> Integer.compare(depthOf.getOrDefault(a, 0), depthOf.getOrDefault(b, 0)));
        for (String id : extending) {
            Book book = books.get(id);
            String end = finalOf.get(id);
            Book target = end == null ? null : books.get(end);
            if (book == null || target == null) {
                continue;
            }
            books.put(end, foldSettingsMacros(target).mergedWith(book));
        }
        for (String id : extending) {
            books.remove(id);
        }
        for (Map.Entry<String, Chapter> e : new ArrayList<>(chapters.entrySet())) {
            Chapter chapter = e.getValue();
            String end = finalOf.get(chapter.bookId());
            if (end != null) {
                chapters.put(e.getKey(), new Chapter(chapter.id(),
                        chapter.namespace(), chapter.name(), end, chapter.layout(), chapter.raw(),
                        chapter.features(), chapter.items()));
            }
        }
    }

    /**
     * A target carrying macros only in its {@code settings.macros} keeps them beside the extending book's
     * top-level macros: {@link Book#mergedWith} joins the macro maps per key, so the settings copy is folded
     * into the map first (the book's own top-level macros still win per key).
     */
    private static Book foldSettingsMacros(Book target) {
        com.google.gson.JsonObject settings = target.settings();
        com.google.gson.JsonObject settingMacros = settings != null && settings.has("macros")
                && settings.get("macros").isJsonObject() ? settings.getAsJsonObject("macros") : null;
        if (settingMacros == null || settingMacros.size() == 0) {
            return target;
        }
        Map<String, String> macros = new LinkedHashMap<>();
        for (Map.Entry<String, com.google.gson.JsonElement> e : settingMacros.entrySet()) {
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                macros.put(e.getKey(), e.getValue().getAsString());
            }
        }
        if (target.macros() != null) {
            macros.putAll(target.macros());
        }
        if (macros.equals(target.macros())) {
            return target;
        }
        return new Book(target.id(), target.namespace(), target.name(), target.icon(), target.order(),
                target.values(), target.features(), target.settings(), target.chapters(), target.implicit(),
                target.raw(), macros, target.extend());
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
