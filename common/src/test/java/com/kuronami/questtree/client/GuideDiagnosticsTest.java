package com.kuronami.questtree.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A page shows the problems the server filed under its chapter, its markdown page, or nothing at all. */
class GuideDiagnosticsTest {

    private static final String CHAPTER = "kuronami_fi:basics";

    @Test
    void aProblemFiledUnderTheItemPathStaysOnThePage() {
        GuideClientView.Problem problem = problem("ERROR", "chapters/basics.json",
                "chapters.basics.items.first.stages[0].page", "page does not exist");
        assertEquals(List.of(problem), GuideDiagnostics.forPage(List.of(problem), CHAPTER, "first"));
    }

    @Test
    void aProblemForAnotherItemWithASimilarIdIsLeftOut() {
        GuideClientView.Problem similar = problem("ERROR", "chapters/basics.json",
                "chapters.basics.items.first_steps.stages[0]", "broken");
        GuideClientView.Problem other = problem("ERROR", "chapters/basics.json",
                "chapters.basics.items.second.stages[0]", "broken");
        assertEquals(List.of(), GuideDiagnostics.forPage(List.of(similar, other), CHAPTER, "first"));
    }

    @Test
    void aProblemForAnotherChapterWithTheSameItemIdIsLeftOut() {
        GuideClientView.Problem problem = problem("ERROR", "chapters/machines.json",
                "chapters.machines.items.first.stages[0]", "broken");
        assertEquals(List.of(), GuideDiagnostics.forPage(List.of(problem), CHAPTER, "first"));
    }

    @Test
    void aProblemInThePagesMarkdownFileFollowsThePage() {
        GuideClientView.Problem problem = problem("WARN", "pages/basics/first.md", "line 4",
                "unknown field");
        assertEquals(List.of(problem), GuideDiagnostics.forPage(List.of(problem), CHAPTER, "first"));
    }

    @Test
    void aProblemRepeatedUnderBothKeysAppearsOnce() {
        GuideClientView.Problem problem = problem("WARN", "pages/basics/first.md",
                "kuronami_fi:basics/first", "markdown page and chapter JSON both define the item");
        assertEquals(List.of(problem), GuideDiagnostics.forPage(List.of(problem, problem), CHAPTER, "first"));
    }

    @Test
    void theOrderTheServerSentIsKept() {
        GuideClientView.Problem first = problem("ERROR", "chapters/basics.json",
                "chapters.basics.items.first.stages[0]", "one");
        GuideClientView.Problem second = problem("WARN", "pages/basics/first.md", "line 2", "two");
        List<GuideClientView.Problem> kept = GuideDiagnostics.forPage(List.of(first, second), CHAPTER, "first");
        assertEquals(List.of(first, second), kept);
    }

    @Test
    void noProblemsAndNoNodeAnswerNothing() {
        assertTrue(GuideDiagnostics.forPage(List.of(), CHAPTER, "first").isEmpty());
        assertTrue(GuideDiagnostics.forPage(List.of(problem("ERROR", "a.json", "x", "y")), CHAPTER, null).isEmpty());
        assertTrue(GuideDiagnostics.forPage(List.of(problem("ERROR", "a.json", "x", "y")), CHAPTER, "").isEmpty());
    }

    private static GuideClientView.Problem problem(String severity, String file, String path, String message) {
        return new GuideClientView.Problem(severity, file, path, message);
    }
}
