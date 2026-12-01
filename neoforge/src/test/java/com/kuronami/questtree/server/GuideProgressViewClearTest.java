package com.kuronami.questtree.server;

import com.kuronami.guide.state.GuideState;
import com.kuronami.questtree.progress.PlayerProgress;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The v1 engine still calls {@code clear()} on the maps the view hands it. {@code entrySet()} returns a fresh copy, so
 * the inherited {@code AbstractMap.clear()} would silently clear nothing.
 */
class GuideProgressViewClearTest {

    private static final GuideState.Actor ALICE = new GuideState.Actor("alice", "team1", "world");
    private static final String ITEM = "test:p1/node";
    private static final String CHAPTER = "test:p1";

    @Test
    void clearingAViewMapErasesTheStateItsKeysName() {
        GuideState state = new GuideState();
        state.setRepeats(ALICE, ITEM, GuideState.Scope.TEAM, 3);
        state.setChapterOpen(ALICE, GuideState.Scope.TEAM, CHAPTER, true);
        PlayerProgress p = GuideProgressView.of(state, ALICE);

        assertEquals(3, p.repeats.get(ITEM).intValue());
        assertEquals(Boolean.TRUE, p.chapterOpen.get(CHAPTER));

        p.repeats.clear();
        p.chapterOpen.clear();

        assertEquals(0, state.repeats(ALICE, ITEM, GuideState.Scope.TEAM));
        assertNull(state.chapterOpen(ALICE, GuideState.Scope.TEAM, CHAPTER));
    }
}
