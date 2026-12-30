package com.kuronami.guide.client;

import com.kuronami.guide.client.BookIndexLogic.SoftChapterState;
import com.kuronami.guide.client.BookIndexLogic.SoftGuideEntry;
import com.kuronami.guide.client.BookIndexLogic.SoftGuideState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Pure soft-progress signpost rules: single current step, reached marks, chapter states, and auto-landing. */
class SoftGuideTest {

    @Test
    void untrackedEntriesProduceNoCurrentAndNoReached() {
        List<SoftGuideEntry> entries = List.of(
                new SoftGuideEntry("ns:ch1/a", "ns:ch1", false),
                new SoftGuideEntry("ns:ch1/b", "ns:ch1", false));
        SoftGuideState state = BookIndexLogic.softGuideCurrent(entries, k -> false);
        assertNull(state.currentKey());
        assertNull(state.currentChapterId());
        assertEquals(SoftChapterState.NONE, state.chapterState("ns:ch1"));
    }

    @Test
    void firstUnreachedTrackedEntryBecomesSingleCurrent() {
        List<SoftGuideEntry> entries = List.of(
                new SoftGuideEntry("ns:ch1/intro", "ns:ch1", false),
                new SoftGuideEntry("ns:ch1/step1", "ns:ch1", true),
                new SoftGuideEntry("ns:ch1/step2", "ns:ch1", true),
                new SoftGuideEntry("ns:ch1/step3", "ns:ch1", true),
                new SoftGuideEntry("ns:ch2/step4", "ns:ch2", true),
                new SoftGuideEntry("ns:ch3/ref", "ns:ch3", false));
        Set<String> reached = Set.of("ns:ch1/step1");

        SoftGuideState state = BookIndexLogic.softGuideCurrent(entries, reached::contains);
        assertEquals("ns:ch1/step2", state.currentKey());
        assertEquals("ns:ch1", state.currentChapterId());
        assertEquals(SoftChapterState.CURRENT, state.chapterState("ns:ch1"));
        assertEquals(SoftChapterState.NONE, state.chapterState("ns:ch2"));
        assertEquals(SoftChapterState.NONE, state.chapterState("ns:ch3"));
    }

    @Test
    void completedChaptersShowReachedEvenWhenEarlierChapterIsCurrent() {
        List<SoftGuideEntry> entries = List.of(
                new SoftGuideEntry("ns:ch1/a", "ns:ch1", true),
                new SoftGuideEntry("ns:ch2/a", "ns:ch2", true),
                new SoftGuideEntry("ns:ch3/a", "ns:ch3", true));
        Set<String> reached = Set.of("ns:ch1/a", "ns:ch3/a");

        SoftGuideState state = BookIndexLogic.softGuideCurrent(entries, reached::contains);
        assertEquals("ns:ch2/a", state.currentKey());
        assertEquals("ns:ch2", state.currentChapterId());
        assertEquals(SoftChapterState.REACHED, state.chapterState("ns:ch1"));
        assertEquals(SoftChapterState.CURRENT, state.chapterState("ns:ch2"));
        assertEquals(SoftChapterState.REACHED, state.chapterState("ns:ch3"));
    }

    @Test
    void allTrackedReachedClearsCurrentAndMarksTrackedChaptersReached() {
        List<SoftGuideEntry> entries = List.of(
                new SoftGuideEntry("ns:ch1/a", "ns:ch1", true),
                new SoftGuideEntry("ns:ch2/a", "ns:ch2", false),
                new SoftGuideEntry("ns:ch3/a", "ns:ch3", true));
        Set<String> reached = Set.of("ns:ch1/a", "ns:ch3/a");

        SoftGuideState state = BookIndexLogic.softGuideCurrent(entries, reached::contains);
        assertNull(state.currentKey());
        assertNull(state.currentChapterId());
        assertEquals(SoftChapterState.REACHED, state.chapterState("ns:ch1"));
        assertEquals(SoftChapterState.NONE, state.chapterState("ns:ch2"));
        assertEquals(SoftChapterState.REACHED, state.chapterState("ns:ch3"));
    }

    @Test
    void pickSoftGuideChapterAutoLandsAndRespectsManualSwitchUntilProgressMoves() {
        List<String> chapters = List.of("ns:ch1", "ns:ch2", "ns:ch3", "ns:ch4");

        // explicit chapter parameter always wins when valid
        assertEquals("ns:ch3", BookIndexLogic.pickSoftGuideChapter("ns:ch3", "ns:ch2", "ns:ch2", "ns:ch1", chapters));
        // first open lands on current chapter
        assertEquals("ns:ch2", BookIndexLogic.pickSoftGuideChapter(null, null, "ns:ch2", null, chapters));
        // manual switch to ch3 stays while current chapter is still ch2
        assertEquals("ns:ch3", BookIndexLogic.pickSoftGuideChapter(null, "ns:ch2", "ns:ch2", "ns:ch3", chapters));
        // once current advances to ch4, auto-landing jumps to ch4
        assertEquals("ns:ch4", BookIndexLogic.pickSoftGuideChapter(null, "ns:ch2", "ns:ch4", "ns:ch3", chapters));
        // when all milestones are reached, fall back to remembered chapter or first chapter
        assertEquals("ns:ch3", BookIndexLogic.pickSoftGuideChapter(null, "ns:ch4", null, "ns:ch3", chapters));
        assertEquals("ns:ch1", BookIndexLogic.pickSoftGuideChapter(null, null, null, null, chapters));
        // stale remembered chapter falls back cleanly
        assertEquals("ns:ch2", BookIndexLogic.pickSoftGuideChapter(null, null, "ns:ch2", "ns:removed", chapters));
        assertEquals("ns:ch1", BookIndexLogic.pickSoftGuideChapter(null, "ns:ch2", "ns:ch2", "ns:removed", chapters));
        assertEquals("ns:ch1", BookIndexLogic.pickSoftGuideChapter(null, null, null, "ns:removed", chapters));
    }
}
