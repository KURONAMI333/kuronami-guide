package com.kuronami.guide.api;

import com.google.gson.JsonParser;
import com.kuronami.guide.server.ProgressValidator;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The addon-facing registry as the validator sees it: a registered type is not reported, an absent one is. */
class GuideApiTest {

    private static final ResourceLocation TASK = ResourceLocation.fromNamespaceAndPath("kguide_test", "counter");
    private static final ResourceLocation REWARD = ResourceLocation.fromNamespaceAndPath("kguide_test", "prize");
    private static final ResourceLocation CONDITION = ResourceLocation.fromNamespaceAndPath("kguide_test", "enabled");

    private static ProgressValidator.Result validate(String type, String condition) {
        var bundle = JsonParser.parseString("""
                {"chapters": {"t:api": {"nodes": {"q": {
                  "tasks": [{"type": "%s", "count": 1, "conditions": [{"type": "%s"}]}],
                  "rewards": [{"type": "%s", "conditions": [{"type": "%s"}]}]
                }}}}}""".formatted(type, condition, REWARD, condition)).getAsJsonObject();
        return ProgressValidator.validate(bundle, Map.of());
    }

    @Test
    void registeredTypesAndConditionsAreAccepted() {
        GuideApi.registerTaskType(TASK, context -> context.currentProgress());
        GuideApi.registerRewardType(REWARD, context -> {
        });
        GuideApi.registerConditionType(CONDITION, context -> true);

        ProgressValidator.Result result = validate(TASK.toString(), CONDITION.toString());
        assertTrue(GuideApi.taskTypeRegistered(TASK.toString()));
        assertTrue(GuideApi.rewardTypeRegistered(REWARD.toString()));
        assertFalse(GuideApi.conditionTypeRegistered("kguide_test:missing"));
        assertEquals(0, result.errors(), result.problems.toString());
        assertEquals(0, result.warnings(), result.problems.toString());
    }

    @Test
    void builtInAndRegisteredConditionsMixInOneList() {
        GuideApi.registerConditionType(CONDITION, context -> true);
        var bundle = JsonParser.parseString("""
                {"chapters": {"t:mix": {"nodes": {"q": {
                  "tasks": [{"type": "item", "count": 1, "item": "minecraft:stone",
                             "conditions": [{"type": "stage", "stage": "s"}, {"type": "%s"}]}],
                  "rewards": [{"type": "xp", "amount": 1,
                               "conditions": [{"type": "score", "objective": "points", "min": 1}, {"type": "%s"}]}]
                }}}}}""".formatted(CONDITION, CONDITION)).getAsJsonObject();
        ProgressValidator.Result result = ProgressValidator.validate(bundle, Map.of());
        assertEquals(0, result.errors(), result.problems.toString());
        assertEquals(0, result.warnings(), result.problems.toString());
    }

    @Test
    void aScriptCannotTakeOverAJavaType() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("kguide_test", "script_dup");
        GuideTaskType javaHandler = context -> 7;
        GuideApi.registerTaskType(id, javaHandler);

        assertFalse(GuideApi.registerTaskTypeById(id.toString(), context -> 8),
                "a script registration is refused instead of replacing Java's handler");
        assertSame(javaHandler, GuideApi.taskType(id.toString()));
        assertTrue(GuideApi.unregisterTaskType(id.toString()), "the script reload can still forget its own id");
    }

    @Test
    void lookupsUseTheSameDefaultNamespaceAsRegistration() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("minecraft", "kguide_probe");
        GuideTaskType handler = context -> 1;
        GuideApi.registerTaskType(id, handler);
        assertTrue(GuideApi.taskTypeRegistered("kguide_probe"));
        assertSame(handler, GuideApi.taskType("kguide_probe"));
        assertSame(handler, GuideApi.taskType(id.toString()), "the full id still finds it");
        assertFalse(GuideApi.taskTypeRegistered(null));
    }

    @Test
    void anAbsentAddonIsReportedButDoesNotDropTheNode() {
        ProgressValidator.Result result = validate("kguide_test:missing_task", "kguide_test:missing");
        assertEquals(1, result.errors(), "an unknown task type is an error, as before");
        assertTrue(result.problems.stream().anyMatch(p -> p.message().contains("not registered")),
                result.problems.toString());
        assertTrue(result.droppedNodes.contains("t:api/q"));
    }
}
