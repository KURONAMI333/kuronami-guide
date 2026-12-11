package com.kuronami.guide.api.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * Whole-page renderers (Wave 3): registration, dispatch, failure isolation, and the defensive copies of
 * {@link PageRenderContext}. These need Minecraft types, so they live here rather than in the pure-Java
 * {@code :common:test} suite.
 */
class GuidePageRendererApiTest {

    private static final class CountingRenderer implements GuidePageRenderer {
        final AtomicInteger renders = new AtomicInteger();
        volatile boolean clicked;
        volatile boolean throwOnRender;

        @Override
        public void render(GuiGraphics graphics, PageRenderContext context, int mouseX, int mouseY,
                           float partialTick) {
            renders.incrementAndGet();
            if (throwOnRender) {
                throw new IllegalStateException("broken renderer");
            }
        }

        @Override
        public boolean mouseClicked(PageRenderContext context, double x, double y, int button) {
            clicked = true;
            return true;
        }
    }

    private static PageRenderContext context(ResourceLocation id) {
        return new PageRenderContext(id, id, Map.of("k", "v"), false, 3, 4, 100, 90, 3, 100, null,
                new CompoundTag());
    }

    @Test
    void aRegisteredPageRendererDrawsAndAnswers() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("example", "wave3_page");
        CountingRenderer renderer = new CountingRenderer();
        try {
            assertFalse(GuideClientApi.hasPageRenderer(id.toString()));
            GuideClientApi.registerPageRenderer(id, renderer);
            assertTrue(GuideClientApi.hasPageRenderer(id.toString()));
            assertTrue(GuideClientApi.hasPageRenderer(id));
            assertTrue(GuideClientApi.renderPageRenderer(context(id), null, 0, 0, 0f));
            assertEquals(1, renderer.renders.get());
            assertTrue(GuideClientApi.clickPageRenderer(context(id), 1, 1, 0));
            assertTrue(renderer.clicked);
            assertFalse(GuideClientApi.dragPageRenderer(context(id), 0, 0, 0, 1, 1),
                    "the default pointer answers take nothing");
            assertFalse(GuideClientApi.scrollPageRenderer(context(id), 0, 0, 0, 1));
            assertFalse(GuideClientApi.keyPageRenderer(context(id), 65, 0, 0));
        } finally {
            assertTrue(GuideClientApi.unregisterPageRenderer(id.toString()));
        }
        assertFalse(GuideClientApi.hasPageRenderer(id.toString()));
        assertFalse(GuideClientApi.renderPageRenderer(context(id), null, 0, 0, 0f),
                "unregistered falls back to the ordinary body");
        assertFalse(GuideClientApi.unregisterPageRenderer(id.toString()));
    }

    @Test
    void aThrowingPageRendererIsIsolatedAndAskedAgain() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("example", "wave3_broken");
        CountingRenderer renderer = new CountingRenderer();
        renderer.throwOnRender = true;
        try {
            GuideClientApi.registerPageRenderer(id, renderer);
            assertFalse(GuideClientApi.renderPageRenderer(context(id), null, 0, 0, 0f),
                    "a failure draws the ordinary body this frame");
            assertFalse(GuideClientApi.renderPageRenderer(context(id), null, 0, 0, 0f));
            assertEquals(2, renderer.renders.get(), "the renderer is asked again next frame, not dropped");
        } finally {
            GuideClientApi.unregisterPageRenderer(id.toString());
        }
    }

    @Test
    void pageContextsCopyTheirArgumentsAndData() {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("example", "wave3_ctx");
        Map<String, String> args = new HashMap<>();
        args.put("k", "v");
        CompoundTag data = new CompoundTag();
        data.putString("mode", "fast");
        PageRenderContext ctx = new PageRenderContext(id, id, args, true, 1, 2, 30, 40, 50, 60, null, data);
        args.put("k", "changed");
        data.putString("mode", "slow");
        assertEquals("v", ctx.args().get("k"), "the arguments were copied at construction");
        assertEquals("v", ctx.arg("k"));
        assertEquals("", ctx.arg("missing"));
        assertEquals("fast", ctx.data().getString("mode"), "the data was copied at construction");
        ctx.data().putString("mode", "hacked");
        assertEquals("fast", ctx.data().getString("mode"), "each read is its own copy");
        assertTrue(ctx.spreadMode());
        assertEquals(50, ctx.rightX());
        assertEquals(60, ctx.pageWidth());
        assertThrows(NullPointerException.class,
                () -> new PageRenderContext(null, id, Map.of(), false, 0, 0, 1, 1, 0, 1, null, null));
        assertThrows(NullPointerException.class,
                () -> new PageRenderContext(id, null, Map.of(), false, 0, 0, 1, 1, 0, 1, null, null));
    }
}
