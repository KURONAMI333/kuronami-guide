package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A broken pack source (operations of the wrong shape, a syntax-broken or over-deep expression, a test against the
 * wrong type) gives no experience and throws nothing into the tick (2026-12-09 review A1).
 */
class SkillExperienceTest {

    private static JsonObject data(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    void operationsThatAreNotAnArrayGiveNoExperience() {
        JsonObject broken = data("""
                {"variables": {"v": {"operations": "mine"}},
                 "experience": "v"}""");
        assertEquals(0, SkillExperience.amount("t", broken, Map.of()));
    }

    @Test
    void anOperationThatIsNotAnObjectGivesNoExperience() {
        JsonObject broken = data("""
                {"variables": {"v": {"operations": ["get_x", {"type": "get_x"}]}},
                 "experience": "v"}""");
        assertEquals(0, SkillExperience.amount("t", broken, Map.of("x", 3.0)));
    }

    @Test
    void aVariableThatIsNotAnObjectGivesNoExperience() {
        JsonObject broken = data("""
                {"variables": {"v": 7},
                 "experience": "v + 1"}""");
        assertEquals(1, SkillExperience.amount("t", broken, Map.of()));
    }

    @Test
    void aSyntaxBrokenExpressionGivesNoExperience() {
        JsonObject broken = data("{\"experience\": \"1 +\"}");
        assertEquals(0, SkillExperience.amount("t", broken, Map.of()));
    }

    @Test
    void anOverDeepExpressionGivesNoExperience() {
        String deep = "(".repeat(40) + "1" + ")".repeat(40);
        JsonObject broken = data("{\"experience\": \"" + deep + "\"}");
        assertEquals(0, SkillExperience.amount("t", broken, Map.of()));
    }

    @Test
    void anExperienceCaseWithAMissingExpressionGivesNoExperience() {
        JsonObject broken = data("{\"experience\": [{\"condition\": \"true\"}]}");
        assertEquals(0, SkillExperience.amount("t", broken, Map.of()));
    }

    @Test
    void aTestAgainstTheWrongKindOfValueGivesNoExperience() {
        JsonObject broken = data("""
                {"variables": {"v": {"operations": [
                    {"type": "get_thing"},
                    {"type": "puffish_skills:test", "data": {"block": 12}}]}},
                 "experience": "v * 5"}""");
        assertEquals(0, SkillExperience.amount("t", broken, Map.of("thing", "a string")));
    }

    @Test
    void aWellFormedSourceStillPays() {
        JsonObject ok = data("""
                {"variables": {"v": {"operations": [{"type": "get_x"}]}},
                 "experience": "v * 2"}""");
        assertEquals(6, SkillExperience.amount("t", ok, Map.of("x", 3.0)));
    }

    @Test
    void aConditionalSourceStillPaysItsFirstMatchingCase() {
        JsonObject ok = data("""
                {"experience": [{"condition": "1 = 2", "expression": "9"},
                                {"condition": "true", "expression": "4"}]}""");
        assertEquals(4, SkillExperience.amount("t", ok, new HashMap<>()));
    }
}
