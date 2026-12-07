package com.kuronami.guide.bridge;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bundle keeps the pack's own group id (including the empty first group) and carries the reading flags. */
class GuideBundleMapperGroupTest {

    private static GuideBundleMapper.Result map(String book, String chapter) {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", book),
                Map.of("chapters/p1.json", chapter));
        return GuideBundleMapper.map(data, new JsonObject());
    }

    @Test
    void aChapterWithoutAGroupFallsBackToItsBook() {
        GuideBundleMapper.Result mapped = map("{}", """
                {"book": "test:main", "items": {}}
                """);
        JsonObject chapter = mapped.bundle().getAsJsonObject("chapters").getAsJsonObject("test:p1");
        assertEquals("test:main", chapter.get("group").getAsString());
    }

    @Test
    void anEmptyGroupIsKeptAsThePacksFirstGroup() {
        GuideBundleMapper.Result mapped = map("{}", """
                {"book": "test:main", "group": "", "order": 4, "items": {}}
                """);
        JsonObject chapter = mapped.bundle().getAsJsonObject("chapters").getAsJsonObject("test:p1");
        assertTrue(chapter.has("group"), "the empty group is a real group, not a missing one");
        assertEquals("", chapter.get("group").getAsString());
        assertEquals(4, chapter.get("order").getAsInt());
    }

    @Test
    void aBooksTitleNamesItsGroup() {
        GuideBundleMapper.Result mapped = map("""
                {"title": "Dire Things"}
                """, """
                {"book": "test:main", "items": {}}
                """);
        JsonObject group = mapped.bundle().getAsJsonArray("groups").get(0).getAsJsonObject();
        assertEquals("Dire Things", group.get("title").getAsString());
    }

    @Test
    void aBookWithoutATitleFallsBackToItsName() {
        GuideBundleMapper.Result mapped = map("""
                {"name": "Test Guide"}
                """, """
                {"book": "test:main", "items": {}}
                """);
        JsonObject group = mapped.bundle().getAsJsonArray("groups").get(0).getAsJsonObject();
        assertEquals("Test Guide", group.get("title").getAsString());
    }

    @Test
    void aBlankOrNullTitleFallsBackToName() {
        GuideBundleMapper.Result blank = map("""
                {"title": "   ", "name": "Fallback Guide"}
                """, """
                {"book": "test:main", "items": {}}
                """);
        assertEquals("Fallback Guide",
                blank.bundle().getAsJsonArray("groups").get(0).getAsJsonObject().get("title").getAsString());

        GuideBundleMapper.Result nil = map("""
                {"title": null, "name": "Null Fallback"}
                """, """
                {"book": "test:main", "items": {}}
                """);
        assertEquals("Null Fallback",
                nil.bundle().getAsJsonArray("groups").get(0).getAsJsonObject().get("title").getAsString());
    }

    @Test
    void readingFeaturesReachTheChapterAndItsItems() {
        GuideBundleMapper.Result mapped = map("""
                {"features": {"tasks": false, "rewards": false, "points": false, "auto_claim": false}}
                """, """
                {"book": "test:main", "items": {"a": {"stages": [{"page": "p1/welcome"}]}}}
                """);
        JsonObject bundle = mapped.bundle();
        JsonObject chapter = bundle.getAsJsonObject("chapters").getAsJsonObject("test:p1");
        JsonObject item = chapter.getAsJsonObject("nodes").getAsJsonObject("a");

        assertFalse(chapter.getAsJsonObject("features").get("tasks").getAsBoolean());
        assertFalse(chapter.getAsJsonObject("features").get("auto_claim").getAsBoolean());
        assertFalse(item.getAsJsonObject("features").get("tasks").getAsBoolean());
        assertFalse(item.getAsJsonObject("features").get("rewards").getAsBoolean());
    }

    @Test
    void aBooksThemeAndAccentReachItsSettingsAndItsChaptersNameTheBook() {
        GuideBundleMapper.Result mapped = map("""
                {"theme": "arcane", "accent": "#FFD8A84E"}
                """, """
                {"book": "test:main", "items": {}}
                """);
        JsonObject bundle = mapped.bundle();
        JsonObject perBook = bundle.getAsJsonObject("book_settings").getAsJsonObject("test:main");
        assertEquals("arcane", perBook.get("theme").getAsString());
        assertEquals("#FFD8A84E", perBook.get("accent").getAsString());
        JsonObject chapter = bundle.getAsJsonObject("chapters").getAsJsonObject("test:p1");
        assertEquals("test:main", chapter.get("book").getAsString());
    }

    @Test
    void aBlankOrAbsentThemeAndAccentAreNotCopiedButTheChapterStillNamesItsBook() {
        GuideBundleMapper.Result mapped = map("""
                {"theme": "   ", "accent": ""}
                """, """
                {"book": "test:main", "items": {}}
                """);
        JsonObject bundle = mapped.bundle();
        JsonObject perBook = bundle.getAsJsonObject("book_settings").getAsJsonObject("test:main");
        assertFalse(perBook.has("theme"), "a blank theme names no look");
        assertFalse(perBook.has("accent"), "a blank accent names no colour");
        JsonObject chapter = bundle.getAsJsonObject("chapters").getAsJsonObject("test:p1");
        assertEquals("test:main", chapter.get("book").getAsString());
    }

    @Test
    void defaultFeaturesKeepTasksOn() {
        GuideBundleMapper.Result mapped = map("{}", """
                {"book": "test:main", "items": {"a": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}}
                """);
        JsonObject item = mapped.bundle().getAsJsonObject("chapters").getAsJsonObject("test:p1")
                .getAsJsonObject("nodes").getAsJsonObject("a");
        assertTrue(item.getAsJsonObject("features").get("tasks").getAsBoolean());
        assertTrue(item.getAsJsonObject("features").get("points").getAsBoolean());
    }
}
