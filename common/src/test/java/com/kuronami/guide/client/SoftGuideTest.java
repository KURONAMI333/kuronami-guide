package com.kuronami.guide.client;

import com.kuronami.guide.client.BookIndexLogic.SoftChapterState;
import com.kuronami.guide.client.BookIndexLogic.SoftGuideEntry;
import com.kuronami.guide.client.BookIndexLogic.SoftGuideState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The soft-progress next stop, chapter marks, and the chapter the soft index opens on. */
class SoftGuideTest {

    private static SoftGuideEntry guided(String key, String chapter) {
        return new SoftGuideEntry(key, chapter, true);
    }

    private static SoftGuideEntry plain(String key, String chapter) {
        return new SoftGuideEntry(key, chapter, false);
    }

    @Test
    void nextStopIsTheFirstUnreachedGuidingQuestAndChaptersFollowIt() {
        List<SoftGuideEntry> entries = List.of(
                guided("a1", "a"), guided("a2", "a"), guided("a3", "a"),
                guided("b1", "b"), plain("b2", "b"), guided("c1", "c"));
        Set<String> reached = Set.of("a1", "a2", "a3");

        SoftGuideState state = BookIndexLogic.softGuideCurrent(entries, reached::contains);
        assertEquals("b1", state.currentKey());
        assertEquals("b", state.currentChapterId());
        assertEquals(SoftChapterState.REACHED, state.chapterState("a"));
        assertEquals(SoftChapterState.CURRENT, state.chapterState("b"));
        assertEquals(SoftChapterState.NONE, state.chapterState("c"));

        SoftGuideState allReached = BookIndexLogic.softGuideCurrent(entries,
                Set.of("a1", "a2", "a3", "b1", "c1")::contains);
        assertNull(allReached.currentKey());
        assertNull(allReached.currentChapterId());
        assertEquals(SoftChapterState.REACHED, allReached.chapterState("a"));
        assertEquals(SoftChapterState.REACHED, allReached.chapterState("b"));
        assertEquals(SoftChapterState.REACHED, allReached.chapterState("c"));
    }

    @Test
    void chapterWithoutGuidingQuestsStaysNone() {
        List<SoftGuideEntry> entries = List.of(plain("x", "plain"), guided("y", "guided"));
        SoftGuideState state = BookIndexLogic.softGuideCurrent(entries, key -> false);
        assertEquals("y", state.currentKey());
        assertEquals(SoftChapterState.NONE, state.chapterState("plain"));
        assertEquals(SoftChapterState.CURRENT, state.chapterState("guided"));
    }

    @Test
    void pickSoftGuideChapterPrefersArgumentThenNewStopThenRememberedThenFirst() {
        List<String> chapters = List.of("a", "b", "c");

        assertEquals("c", BookIndexLogic.pickSoftGuideChapter("c", "b", "a", "b", chapters),
                "an explicit chapter argument wins");
        assertEquals("a", BookIndexLogic.pickSoftGuideChapter("missing", "b", "a", "b", chapters),
                "the new next stop's chapter wins over the remembered one");
        assertEquals("b", BookIndexLogic.pickSoftGuideChapter(null, "a", "a", "b", chapters),
                "when the next stop is in the chapter already shown, the remembered chapter stays");
        assertEquals("a", BookIndexLogic.pickSoftGuideChapter(null, null, null, "missing", chapters),
                "with nothing remembered the first chapter opens");
        assertEquals("b", BookIndexLogic.pickSoftGuideChapter(null, null, null, "b", chapters));
    }
}
