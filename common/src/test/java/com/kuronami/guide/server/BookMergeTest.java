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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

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
}
