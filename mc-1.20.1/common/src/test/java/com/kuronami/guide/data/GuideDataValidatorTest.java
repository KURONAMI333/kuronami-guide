package com.kuronami.guide.data;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuideDataValidatorTest {

    private static final String BOOK = """
            {"chapters": ["basics"], "values": {"insight": {"owner": "team", "start": 0}}}
            """;

    private static GuideDataValidator.Result validate(String items, Set<String> pages) {
        return validateBook(BOOK, items, pages);
    }

    private static GuideDataValidator.Result validateBook(String book, String items, Set<String> pages) {
        String chapter = """
                {"book": "t:main", "items": {%s}}
                """.formatted(items);
        GuideData data = GuideDataReader.read("t",
                Map.of("books/main.json", book), Map.of("chapters/basics.json", chapter));
        return GuideDataValidator.validate(data, pages);
    }

    private static boolean says(GuideDataValidator.Result r, String fragment) {
        return r.problems.stream().anyMatch(p -> p.message().contains(fragment));
    }

    @Test
    void wellFormedChainedStagesHaveNoProblems() {
        GuideDataValidator.Result r = validate("""
                "press": {"stages": [
                  {"tasks": [{"type": "item", "item": {"id": "minecraft:stone"}, "count": 1}],
                   "rewards": [{"type": "value", "value": "insight", "amount": {"min": 1, "max": 3}}],
                   "page": "press_basics"},
                  {"opens": {"all": [{"type": "item_stage", "item": "t:basics/press", "min": 1}]},
                   "page": "press_tungsten", "summary": "press_summary"}
                ]}
                """, Set.of("press_basics", "press_tungsten", "press_summary"));
        assertEquals(List.of(), r.problems);
        assertTrue(r.unreachableStages.isEmpty());
    }

    @Test
    void missingItemStageInAnAllGateIsAnErrorAndInAnAnyGateIsAWarning() {
        GuideDataValidator.Result all = validate("""
                "press": {"stages": [{"opens": {"all": [
                  {"type": "item_stage", "item": "t:basics/ghost", "min": 1}]}}]}
                """, Set.of());
        assertEquals(1, all.errors());
        assertEquals(0, all.warnings());
        assertTrue(says(all, "item_stage"));
        assertTrue(all.problems.get(0).format().contains("chapters/basics.json"));
        assertTrue(all.problems.get(0).format().contains(".opens"));

        GuideDataValidator.Result any = validate("""
                "press": {"stages": [{"opens": {"any": [
                  {"type": "item_stage", "item": "t:basics/ghost", "min": 1}]}}]}
                """, Set.of());
        assertEquals(0, any.errors());
        assertEquals(1, any.warnings());
    }

    @Test
    void aStagePastTheEndOfTheTargetItemIsAProblem() {
        GuideDataValidator.Result r = validate("""
                "press": {"stages": [
                  {"opens": {"all": [{"type": "item_stage", "item": "t:basics/press", "min": 2}]}}
                ]}
                """, Set.of());
        assertEquals(1, r.errors());
        assertTrue(says(r, "does not name an item and stage that exist"));
    }

    @Test
    void anUndeclaredValueIsAnErrorAndADeclaredOneIsFine() {
        GuideDataValidator.Result missing = validate("""
                "press": {"stages": [{"opens": {"type": "value", "value": "ghost", "min": 1}}]}
                """, Set.of());
        assertEquals(1, missing.errors());
        assertTrue(says(missing, "not declared in book"));

        GuideDataValidator.Result declared = validateBook("""
                {"chapters": ["basics"], "values": {
                  "insight": {"owner": "team", "start": 0},
                  "ghost": {"owner": "player", "start": 0}}}
                """, """
                "press": {"stages": [{"opens": {"type": "value", "value": "ghost", "min": 1}}]}
                """, Set.of());
        assertEquals(List.of(), declared.problems);
    }

    @Test
    void missingPagesAndSummariesAreWarnings() {
        GuideDataValidator.Result missing = validate("""
                "press": {"stages": [{"page": "press_basics", "summary": "press_summary"}]}
                """, Set.of());
        assertEquals(0, missing.errors());
        assertEquals(2, missing.warnings());
        assertTrue(says(missing, "page"));
        assertTrue(says(missing, "summary"));

        GuideDataValidator.Result present = validate("""
                "press": {"stages": [{"page": "press_basics", "summary": "press_summary"}]}
                """, Set.of("basics/press_basics", "basics/press_summary"));
        assertEquals(List.of(), present.problems);
    }

    @Test
    void aCycleOfStageGatesIsUnreachableButAChainIsNot() {
        GuideDataValidator.Result cycle = validate("""
                "a": {"stages": [{"opens": {"all": [
                  {"type": "item_stage", "item": "t:basics/b", "min": 1}]}}]},
                "b": {"stages": [{"opens": {"all": [
                  {"type": "item_stage", "item": "t:basics/a", "min": 1}]}}]}
                """, Set.of());
        assertEquals(2, cycle.errors());
        assertEquals(2, cycle.unreachableStages.size());
        assertTrue(says(cycle, "can never be opened"));

        GuideDataValidator.Result chain = validate("""
                "a": {"stages": [{}]},
                "b": {"stages": [{"opens": {"all": [
                  {"type": "item_stage", "item": "t:basics/a", "min": 1}]}}]}
                """, Set.of());
        assertEquals(List.of(), chain.problems);
    }

    @Test
    void taskConditionsAreErrorsAndRewardConditionsAreWarnings() {
        GuideDataValidator.Result r = validate("""
                "press": {"stages": [{
                  "tasks": [{"type": "checkmark", "conditions": [
                    {"type": "item_stage", "item": "t:basics/ghost", "min": 1}]}],
                  "rewards": [{"type": "value", "value": "insight", "amount": 1, "conditions": [
                    {"type": "item_stage", "item": "t:basics/ghost", "min": 1}]}]
                }]}
                """, Set.of());
        assertEquals(1, r.errors());
        assertEquals(1, r.warnings());
    }

    @Test
    void aMissingVisibleReferenceFollowsTheGateSeverity() {
        GuideDataValidator.Result all = validate("""
                "press": {"visible": {"all": [
                  {"type": "item_stage", "item": "t:basics/ghost", "min": 1}]}, "stages": [{}]}
                """, Set.of());
        assertEquals(1, all.errors());
        assertEquals(0, all.warnings());

        GuideDataValidator.Result any = validate("""
                "press": {"visible": {"any": [
                  {"type": "item_stage", "item": "t:basics/ghost", "min": 1}]}, "stages": [{}]}
                """, Set.of());
        assertEquals(0, any.errors());
        assertEquals(1, any.warnings());
    }

    @Test
    void aBrokenChildStaysInTheGateAndIsAnError() {
        GuideDataValidator.Result r = validate("""
                "press": {"stages": [{"opens": {"not": {"all": [3]}}}]}
                """, Set.of());
        assertEquals(2, r.errors(), "the broken leaf and the never-opening stage are both reported");
        assertTrue(says(r, "condition is broken"));
    }

    @Test
    void aNonNumericItemStageBoundIsAnError() {
        GuideDataValidator.Result r = validate("""
                "press": {"stages": [{"opens": {"type": "item_stage",
                  "item": "t:basics/press", "min": "many"}}]}
                """, Set.of());
        assertEquals(1, r.errors());
        assertTrue(says(r, "condition is broken"));
    }

    @Test
    void anUnpayableCostAndAnUnknownConditionAreReported() {
        GuideDataValidator.Result r = validate("""
                "press": {"stages": [{"cost": [{"type": "item", "id": "minecraft:stone"}],
                  "tasks": [{"type": "checkmark", "conditions": [{"type": "other:thing"}]}]}]}
                """, Set.of());
        assertEquals(1, r.errors());
        assertEquals(1, r.warnings());
        assertTrue(says(r, "cost cannot be paid"));
        assertTrue(says(r, "unknown condition type"));
    }

    @Test
    void aFractionalItemStageBoundWarnsButStillResolves() {
        GuideDataValidator.Result fractional = validate("""
                "press": {"stages": [{},
                  {"opens": {"all": [{"type": "item_stage", "item": "t:basics/press", "min": 1.5}]}}
                ]}
                """, Set.of());
        assertEquals(0, fractional.errors(), fractional.problems.toString());
        assertEquals(1, fractional.warnings());
        assertTrue(says(fractional, "fractional bound"));

        GuideDataValidator.Result whole = validate("""
                "press": {"stages": [{},
                  {"opens": {"all": [{"type": "item_stage", "item": "t:basics/press", "min": 1}]}}
                ]}
                """, Set.of());
        assertEquals(List.of(), whole.problems);
    }

    private static GuideDataValidator.Result validatePage(String text) {
        String chapter = """
                {"book": "t:main", "items": {"press": {"stages": [{}]}}}
                """;
        GuideData data = GuideDataReader.read("t",
                Map.of("books/main.json", BOOK), Map.of("chapters/basics.json", chapter));
        return GuideDataValidator.validate(data, Set.of(), Map.of("basics/press_basics", text));
    }

    @Test
    void aPageNamingMoreThanSixteenPiecesWarns() {
        StringBuilder page = new StringBuilder();
        for (int i = 0; i < 17; i++) {
            page.append("{part:test:p").append(i).append("}\n");
        }
        GuideDataValidator.Result r = validatePage(page.toString());
        assertEquals(0, r.errors());
        assertEquals(1, r.warnings());
        assertTrue(says(r, "17 pieces"));

        StringBuilder sixteen = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            sixteen.append("{part:test:p").append(i).append("}\n");
        }
        assertEquals(List.of(), validatePage(sixteen.toString()).problems);
    }

    @Test
    void theSamePieceRepeatedOnOnePageIsNotCountedAgain() {
        String repeated = "{part:test:p0}\n".repeat(17);
        assertEquals(List.of(), validatePage(repeated).problems);

        String bareAndFull = "{part:p0}\n".repeat(9) + "{part:minecraft:p0}\n".repeat(9);
        assertEquals(List.of(), validatePage(bareAndFull).problems,
                "a bare id and its minecraft: form are one piece");
    }

    @Test
    void aRequiresPointsWithoutADeclaredValueIsAnError() {
        GuideDataValidator.Result r = validate("""
                "press": {"requires": {"points": 3}, "stages": [{}]}
                """, Set.of());
        assertEquals(1, r.errors());
        assertTrue(says(r, "condition is broken"));
    }
}
