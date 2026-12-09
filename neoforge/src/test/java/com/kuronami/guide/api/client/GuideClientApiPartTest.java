package com.kuronami.guide.api.client;

import com.kuronami.guide.client.PartClient;
import com.kuronami.guide.network.PartDataRequestPayload;
import com.kuronami.guide.network.PartEventPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The client part registry and its failure handling (frame only, log once). */
class GuideClientApiPartTest {

    @AfterEach
    void cleanUp() {
        GuideClientApi.unregisterPart("test:meter");
        GuideClientApi.unregisterPart("test:boom");
        GuideClientApi.PART_FAILURES_LOGGED.clear();
    }

    private static PagePart okPart() {
        return new PagePart() {
            @Override public int measure(PartContext ctx, int maxWidth) {
                return 42;
            }

            @Override public void render(PartContext ctx, GuiGraphics g, int x, int y, int width,
                                         int mouseX, int mouseY) {
                // No drawing needed for the test.
            }
        };
    }

    private static class BoomPart implements PagePart {
        int measures;

        @Override public int measure(PartContext ctx, int maxWidth) {
            measures++;
            throw new IllegalStateException("boom");
        }

        @Override public void render(PartContext ctx, GuiGraphics g, int x, int y, int width,
                                     int mouseX, int mouseY) {
            throw new IllegalStateException("boom");
        }

        @Override public boolean mouseClicked(PartContext ctx, double x, double y, int button) {
            throw new IllegalStateException("boom");
        }
    }

    private static PartContext ctx(String id) {
        return new PartContext("guide:a", ResourceLocation.parse(id), Map.of(), new CompoundTag());
    }

    @Test
    void registerAndQuery() {
        assertFalse(GuideClientApi.hasPart("test:meter"));
        GuideClientApi.registerPart(ResourceLocation.parse("test:meter"), okPart());
        assertTrue(GuideClientApi.hasPart("test:meter"));
        assertTrue(GuideClientApi.unregisterPart("test:meter"));
        assertFalse(GuideClientApi.hasPart("test:meter"));
    }

    @Test
    void measureCallsThePart() {
        GuideClientApi.registerPart(ResourceLocation.parse("test:meter"), okPart());
        assertEquals(42, GuideClientApi.measurePart(ctx("test:meter"), 100));
    }

    @Test
    void unregisteredPartMeasuresZeroAndRenderIsNoop() {
        assertEquals(0, GuideClientApi.measurePart(ctx("test:none"), 100));
        assertFalse(GuideClientApi.renderPart(ctx("test:none"), null, 0, 0, 100, 0, 0));
        assertFalse(GuideClientApi.clickPart(ctx("test:none"), 1, 1, 0));
    }

    @Test
    void throwingPartDrawsFrameFallbackAndIsNotDisabled() {
        BoomPart boom = new BoomPart();
        GuideClientApi.registerPart(ResourceLocation.parse("test:boom"), boom);
        assertEquals(GuideClientApi.PART_FAILURE_HEIGHT, GuideClientApi.measurePart(ctx("test:boom"), 100));
        assertEquals(GuideClientApi.PART_FAILURE_HEIGHT, GuideClientApi.measurePart(ctx("test:boom"), 100));
        assertEquals(2, boom.measures, "the part is asked again after a failure");
        assertTrue(GuideClientApi.PART_FAILURES_LOGGED.contains("test:boom"));
        assertEquals(1, GuideClientApi.PART_FAILURES_LOGGED.size(),
            "logged once per part id");
        assertFalse(GuideClientApi.clickPart(ctx("test:boom"), 1, 1, 0));
        assertFalse(GuideClientApi.renderPart(ctx("test:boom"), null, 0, 0, 100, 0, 0));
    }

    @Test
    void linkageErrorPartDrawsFrameFallbackAndIsNotDisabled() {
        PagePart broken = new PagePart() {
            @Override public int measure(PartContext ctx, int maxWidth) {
                throw new NoClassDefFoundError("missing renderer");
            }

            @Override public void render(PartContext ctx, GuiGraphics g, int x, int y, int width,
                                         int mouseX, int mouseY) {
                throw new NoClassDefFoundError("missing renderer");
            }

            @Override public boolean mouseClicked(PartContext ctx, double x, double y, int button) {
                throw new NoClassDefFoundError("missing renderer");
            }
        };
        GuideClientApi.registerPart(ResourceLocation.parse("test:boom"), broken);
        assertEquals(GuideClientApi.PART_FAILURE_HEIGHT, GuideClientApi.measurePart(ctx("test:boom"), 100),
                "a linkage failure draws the frame, it does not take the page down");
        assertFalse(GuideClientApi.clickPart(ctx("test:boom"), 1, 1, 0));
        assertFalse(GuideClientApi.renderPart(ctx("test:boom"), null, 0, 0, 100, 0, 0));
        assertTrue(GuideClientApi.PART_FAILURES_LOGGED.contains("test:boom"));
    }

    @Test
    void sendEventDelegatesToSender() {
        AtomicReference<PartEventPayload> sent = new AtomicReference<>();
        var previous = PartClient.eventSender;
        try {
            PartClient.eventSender = sent::set;
            GuideClientApi.sendEvent(ResourceLocation.parse("test:tap"));
            assertEquals("test:tap", sent.get().event());
        } finally {
            PartClient.eventSender = previous;
        }
    }

    @Test
    void requestPartDataDelegatesToSender() {
        AtomicReference<PartDataRequestPayload> asked = new AtomicReference<>();
        var previous = PartClient.requestSender;
        try {
            PartClient.requestSender = asked::set;
            GuideClientApi.requestPartData(ctx("test:meter"));
            assertEquals("guide:a", asked.get().page());
            assertEquals(1, asked.get().parts().size());
            assertEquals("test:meter", asked.get().parts().get(0).id());
        } finally {
            PartClient.requestSender = previous;
        }
    }
}
