package com.kuronami.guide.api.client;

import com.google.gson.JsonObject;
import com.kuronami.guide.McBootstrap;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The screen asks an addon look every frame; the same question (same JSON, same values) is answered once. */
class GuideClientApiMemoTest {

    // Display.NONE holds ItemStack.EMPTY, whose class init needs the registries.
    @BeforeAll
    static void bootstrap() {
        McBootstrap.ensure();
    }

    @Test
    void sameQuestionIsNotReasked() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("test", "memo_task");
        AtomicInteger calls = new AtomicInteger();
        GuideClientApi.registerTaskDisplay(id, task -> {
            calls.incrementAndGet();
            return GuideClientApi.Display.NONE;
        });
        try {
            JsonObject json = new JsonObject();
            assertSame(GuideClientApi.Display.NONE, GuideClientApi.taskDisplay(id.toString(), json, 3, 10));
            assertSame(GuideClientApi.Display.NONE, GuideClientApi.taskDisplay(id.toString(), json, 3, 10));
            assertEquals(1, calls.get(), "the second identical ask is memoed");
            GuideClientApi.taskDisplay(id.toString(), json, 4, 10);
            assertEquals(2, calls.get(), "a different current value is asked again");
        } finally {
            GuideClientApi.unregisterTaskDisplay(id.toString());
        }
    }
}
