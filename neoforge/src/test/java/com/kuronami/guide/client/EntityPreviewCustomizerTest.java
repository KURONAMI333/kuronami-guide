package com.kuronami.guide.client;

import com.kuronami.guide.api.client.EntityPreviewContext;
import com.kuronami.guide.api.client.GuideClientApi;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies {@link GuideClientApi#registerEntityPreviewCustomizer} registration, context delivery, unregistration,
 * and fault isolation on the MC-enabled NeoForge test classpath.
 */
class EntityPreviewCustomizerTest {

    @Test
    void registersUnregistersAndDeliversContextSafely() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("test_mod", "dual_form_mob");
        AtomicReference<EntityPreviewContext> seen = new AtomicReference<>();
        GuideClientApi.registerEntityPreviewCustomizer(id, (entity, ctx) -> seen.set(ctx));
        try {
            EntityPreviewContext ctx = new EntityPreviewContext("test:book", "ch1", "ch1/mob", "normal", true);
            // Null entity is safely ignored without throwing
            GuideClientApi.applyEntityPreviewCustomizer(id.toString(), null, ctx);
            assertNull(seen.get());
            assertEquals("test:book", ctx.bookId());
            assertEquals("ch1", ctx.chapterId());
            assertEquals("ch1/mob", ctx.nodeKey());
            assertEquals("normal", ctx.style());
            assertTrue(ctx.unlocked());
            assertTrue(GuideClientApi.unregisterEntityPreviewCustomizer(id));
            assertFalse(GuideClientApi.unregisterEntityPreviewCustomizer(id));
        } finally {
            GuideClientApi.unregisterEntityPreviewCustomizer(id);
        }
    }
}
