package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Chapter;
import com.kuronami.guide.data.Features;
import com.kuronami.guide.data.GuideData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookMergeTest {

    private static Book book(String id, String namespace, String name, List<String> chapters, String extend) {
        return new Book(id, namespace, name, new JsonObject(), "free", Map.of(), Features.DEFAULT,
                new JsonObject(), chapters, false, new JsonObject(), Map.of(), extend);
    }

    private static Chapter chapter(String id, String namespace, String name, String bookId) {
        return new Chapter(id, namespace, name, bookId, "tree", new JsonObject(), Features.DEFAULT, Map.of());
    }

    private static GuideData part(Map<String, Book> books, Map<String, Chapter> chapters) {
        return new GuideData(books, chapters, Map.of(), Map.of());
    }

    @Test
    void extendAcrossPartsFoldsIntoTheTargetBook() {
        GuideData alpha = part(
                Map.of("alpha:main", book("alpha:main", "alpha", "main", List.of("c1"), null)),
                Map.of("alpha:c1", chapter("alpha:c1", "alpha", "c1", "alpha:main")));
        GuideData beta = part(
                Map.of("beta:extra", book("beta:extra", "beta", "extra", List.of("c2"), "alpha:main")),
                Map.of("beta:c2", chapter("beta:c2", "beta", "c2", "beta:extra")));

        GuideData merged = BookMerge.merge(List.of(alpha, beta));

        assertNull(merged.books().get("beta:extra"), "the extending book never stands on its own");
        assertEquals(List.of("c1", "c2"), merged.books().get("alpha:main").chapters());
        assertEquals("alpha:main", merged.chapters().get("beta:c2").bookId());
    }

    @Test
    void extendWithAMissingTargetKeepsTheBookAlone() {
        GuideData beta = part(
                Map.of("beta:extra", book("beta:extra", "beta", "extra", List.of("c2"), "alpha:gone")),
                Map.of("beta:c2", chapter("beta:c2", "beta", "c2", "beta:extra")));

        GuideData merged = BookMerge.merge(List.of(beta));

        assertNotNull(merged.books().get("beta:extra"));
        assertEquals(List.of("c2"), merged.books().get("beta:extra").chapters());
    }

    @Test
    void sameBookIdFromTwoPartsMergesInsteadOfReplacing() {
        GuideData one = part(
                Map.of("alpha:main", book("alpha:main", "alpha", "main", List.of("c1"), null)),
                Map.of("alpha:c1", chapter("alpha:c1", "alpha", "c1", "alpha:main")));
        GuideData two = part(
                Map.of("alpha:main", book("alpha:main", "alpha", "main", List.of("c2"), null)),
                Map.of("alpha:c2", chapter("alpha:c2", "alpha", "c2", "alpha:main")));

        GuideData merged = BookMerge.merge(List.of(one, two));

        assertEquals(List.of("c1", "c2"), merged.books().get("alpha:main").chapters());
    }

    @Test
    void threeDeepExtendChainFoldsIntoTheFinalBookInAnyReadOrder() {
        // b (extends c) is read before a (extends b): the whole chain must still land on c
        Map<String, Book> books = new java.util.LinkedHashMap<>();
        books.put("ns:b", book("ns:b", "ns", "b", List.of("pb"), "ns:c"));
        books.put("ns:a", book("ns:a", "ns", "a", List.of("pa"), "ns:b"));
        books.put("ns:c", book("ns:c", "ns", "c", List.of("pc"), null));
        Map<String, Chapter> chapters = new java.util.LinkedHashMap<>();
        chapters.put("ns:pa", chapter("ns:pa", "ns", "pa", "ns:a"));
        chapters.put("ns:pb", chapter("ns:pb", "ns", "pb", "ns:b"));
        chapters.put("ns:pc", chapter("ns:pc", "ns", "pc", "ns:c"));

        GuideData merged = BookMerge.merge(List.of(part(books, chapters)));

        assertEquals(1, merged.books().size(), "both extending books fold into the final target");
        assertEquals(List.of("pc", "pb", "pa"), merged.books().get("ns:c").chapters());
        assertEquals("ns:c", merged.chapters().get("ns:pa").bookId());
        assertEquals("ns:c", merged.chapters().get("ns:pb").bookId());
    }

    @Test
    void extendPresetNeverReplacesTheTargetBookFeatures() {
        Book target = new Book("alpha:main", "alpha", "main", new JsonObject(), "free", Map.of(),
                Features.GUIDEBOOK, new JsonObject(), List.of("c1"), false, new JsonObject(), Map.of(), null);
        JsonObject extraRaw = com.google.gson.JsonParser.parseString(
                "{\"preset\": \"minimal\", \"features\": {\"preset\": \"minimal\", \"hud\": true}}")
                .getAsJsonObject();
        Book extra = new Book("beta:extra", "beta", "extra", new JsonObject(), "free", Map.of(),
                Features.MINIMAL, new JsonObject(), List.of("c2"), false, extraRaw, Map.of(), "alpha:main");
        Book merged = target.mergedWith(extra);
        assertTrue(merged.features().hud(), "the explicitly written key still overlays");
        assertTrue(merged.features().lookupKey(), "the guidebook base stays: minimal never replaced it");
        assertTrue(merged.features().sceneControls());
        assertFalse(merged.features().tasks());

        JsonObject presetOnly = com.google.gson.JsonParser.parseString("{\"preset\": \"minimal\"}")
                .getAsJsonObject();
        Book presetExtra = new Book("beta:extra", "beta", "extra", new JsonObject(), "free", Map.of(),
                Features.MINIMAL, new JsonObject(), List.of(), false, presetOnly, Map.of(), "alpha:main");
        assertEquals(Features.GUIDEBOOK, target.mergedWith(presetExtra).features(),
                "a top-level preset with no features object changes nothing");
    }

    @Test
    void cyclicExtendKeepsBothBooks() {
        Map<String, Book> books = new java.util.LinkedHashMap<>();
        books.put("ns:a", book("ns:a", "ns", "a", List.of("pa"), "ns:b"));
        books.put("ns:b", book("ns:b", "ns", "b", List.of("pb"), "ns:a"));

        GuideData merged = BookMerge.merge(List.of(part(books, Map.of())));

        assertEquals(2, merged.books().size(), "a cycle folds nothing instead of looping");
    }
}
