package com.kuronami.guide.client;

import com.kuronami.guide.api.client.BookFrameRenderer;
import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideClientApi;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The frame renderer registry: registration, dispatch, one-warning failure isolation and removal. */
class FrameRendererApiTest {

    private static final ResourceLocation OK = ResourceLocation.fromNamespaceAndPath("test", "frame");
    private static final ResourceLocation BOOM = ResourceLocation.fromNamespaceAndPath("test", "boom");

    @AfterEach
    void cleanUp() {
        GuideClientApi.unregisterFrameRenderer(OK);
        GuideClientApi.unregisterFrameRenderer(BOOM);
    }

    private static FrameRenderContext context() {
        return new FrameRenderContext(null, "test:book", "single", "page",
                854, 480, 100, 50, 400, 300, 120, 80, 0.5f, 2.0);
    }

    @Test
    void registersDispatchesAndUnregisters() {
        AtomicInteger backdrops = new AtomicInteger();
        AtomicInteger foregrounds = new AtomicInteger();
        AtomicInteger clicks = new AtomicInteger();
        GuideClientApi.registerFrameRenderer(OK, new BookFrameRenderer() {
            @Override
            public void renderBackdrop(FrameRenderContext ctx) {
                backdrops.incrementAndGet();
            }

            @Override
            public boolean renderFrame(FrameRenderContext ctx) {
                return true;
            }

            @Override
            public void renderForeground(FrameRenderContext ctx) {
                foregrounds.incrementAndGet();
            }

            @Override
            public boolean mouseClicked(FrameRenderContext ctx, double mouseX, double mouseY, int button) {
                clicks.incrementAndGet();
                return true;
            }
        });

        assertTrue(GuideClientApi.hasFrameRenderer(OK.toString()));
        GuideClientApi.renderFrameBackdrop(OK.toString(), context());
        assertTrue(GuideClientApi.renderFrame(OK.toString(), context()));
        GuideClientApi.renderFrameForeground(OK.toString(), context());
        assertTrue(GuideClientApi.clickFrame(OK.toString(), context(), 10, 10, 0));
        assertEquals(1, backdrops.get());
        assertEquals(1, foregrounds.get());
        assertEquals(1, clicks.get());

        assertTrue(GuideClientApi.unregisterFrameRenderer(OK));
        assertFalse(GuideClientApi.hasFrameRenderer(OK.toString()));
        assertFalse(GuideClientApi.renderFrame(OK.toString(), context()));
    }

    @Test
    void aBrokenRendererFailsOnceAndIsSkippedAfter() {
        AtomicInteger calls = new AtomicInteger();
        GuideClientApi.registerFrameRenderer(BOOM, new BookFrameRenderer() {
            @Override
            public boolean renderFrame(FrameRenderContext ctx) {
                calls.incrementAndGet();
                throw new IllegalStateException("boom");
            }
        });

        assertFalse(GuideClientApi.renderFrame(BOOM.toString(), context()));
        assertEquals(1, calls.get());
        // the second ask does not reach the broken renderer
        assertFalse(GuideClientApi.renderFrame(BOOM.toString(), context()));
        assertEquals(1, calls.get());
        assertFalse(GuideClientApi.hasFrameRenderer(BOOM.toString()));

        // registering it again gives it a fresh chance
        GuideClientApi.registerFrameRenderer(BOOM, new BookFrameRenderer() {
            @Override
            public boolean renderFrame(FrameRenderContext ctx) {
                calls.incrementAndGet();
                return true;
            }
        });
        assertTrue(GuideClientApi.renderFrame(BOOM.toString(), context()));
        assertEquals(2, calls.get());
    }
}
