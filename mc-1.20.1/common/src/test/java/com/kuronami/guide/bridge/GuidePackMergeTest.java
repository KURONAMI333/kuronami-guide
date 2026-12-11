package com.kuronami.guide.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The pack's own chapter groups and settings decide the bundle's order; book-only values fill the gaps. */
class GuidePackMergeTest {

    private static JsonArray groups(String json) {
        return JsonParser.parseString(json).getAsJsonArray();
    }

    private static JsonObject settings(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    void packGroupsComeFirstInTheirDeclaredOrderThenNewBookGroups() {
        JsonArray merged = GuidePackMerge.mergeGroups(
                groups("""
                        [{"id": "late", "order": 2}, {"id": "early", "order": 1}]
                        """),
                groups("""
                        [{"id": "late", "order": 9}, {"id": "book_only", "order": 3}]
                        """));

        assertEquals(3, merged.size());
        assertEquals("early", merged.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(0, merged.get(0).getAsJsonObject().get("order").getAsInt());
        assertEquals("late", merged.get(1).getAsJsonObject().get("id").getAsString());
        assertEquals(1, merged.get(1).getAsJsonObject().get("order").getAsInt(),
                "the pack's order wins over the book's and is normalised sequentially");
        assertEquals("book_only", merged.get(2).getAsJsonObject().get("id").getAsString());
        assertEquals(2, merged.get(2).getAsJsonObject().get("order").getAsInt(),
                "book groups must sort strictly after pack groups");
    }

    @Test
    void collidingOrdersAcrossNamespacesAreAssignedDistinctSequentialOrders() {
        JsonArray merged = GuidePackMerge.mergeGroups(
                groups("""
                        [{"id": "ns1_a", "order": 0}, {"id": "ns2_a", "order": 0}, {"id": "ns1_b"}]
                        """),
                groups("""
                        [{"id": "modonomicon:dict", "order": 0, "title": "Dict"}]
                        """));
        assertEquals(4, merged.size());
        assertEquals("ns1_a", merged.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(0, merged.get(0).getAsJsonObject().get("order").getAsInt());
        assertEquals("ns2_a", merged.get(1).getAsJsonObject().get("id").getAsString());
        assertEquals(1, merged.get(1).getAsJsonObject().get("order").getAsInt());
        assertEquals("ns1_b", merged.get(2).getAsJsonObject().get("id").getAsString());
        assertEquals(2, merged.get(2).getAsJsonObject().get("order").getAsInt());
        assertEquals("modonomicon:dict", merged.get(3).getAsJsonObject().get("id").getAsString());
        assertEquals(3, merged.get(3).getAsJsonObject().get("order").getAsInt());
    }

    @Test
    void groupsWithoutOrderKeepTheFilesOrderAfterOrderedOnes() {
        JsonArray merged = GuidePackMerge.mergeGroups(
                groups("""
                        [{"id": "first"}, {"id": "second"}, {"id": "ordered", "order": 1}]
                        """),
                new JsonArray());

        assertEquals("ordered", merged.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("first", merged.get(1).getAsJsonObject().get("id").getAsString());
        assertEquals("second", merged.get(2).getAsJsonObject().get("id").getAsString());
    }

    @Test
    void duplicatePackGroupIdsAreWrittenOnce() {
        JsonArray merged = GuidePackMerge.mergeGroups(
                groups("""
                        [{"id": "a", "title": "one"}, {"id": "a", "title": "two"}]
                        """),
                new JsonArray());
        assertEquals(1, merged.size());
        assertEquals("one", merged.get(0).getAsJsonObject().get("title").getAsString());
    }

    @Test
    void settingsKeepTheMappersValueAndAddPackOnlyKeys() {
        JsonObject merged = GuidePackMerge.mergeSettings(
                settings("""
                        {"title": "Pack", "only_in_pack": true}
                        """),
                settings("""
                        {"title": "Book", "auto_claim": "enabled"}
                        """));

        assertEquals("Book", merged.get("title").getAsString(), "a feature already decided is not overwritten");
        assertEquals("enabled", merged.get("auto_claim").getAsString());
        assertEquals("true", merged.get("only_in_pack").getAsString());
        assertFalse(merged.has("missing"));
    }

    @Test
    void noPackFilesLeavesTheMappersValuesUntouched() {
        JsonArray groups = groups("""
                [{"id": "book", "order": 0}]
                """);
        JsonObject settings = settings("""
                {"auto_claim": "enabled"}
                """);

        assertEquals(groups.toString(), GuidePackMerge.mergeGroups(new JsonArray(), groups).toString());
        assertEquals(settings.toString(), GuidePackMerge.mergeSettings(null, settings).toString());
    }
}
