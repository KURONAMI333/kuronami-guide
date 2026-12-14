package com.kuronami.guide.client;

import com.kuronami.guide.api.client.FrameRenderContext;
import com.kuronami.guide.api.client.GuideClientApi;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * A book's frame as it is worked out and drawn: where it sits on screen ({@link #computeFrameRect}), the split
 * view's navigation width, the pulse of a decoration, and the backdrop, surface, stacked layers and foreground.
 * <p>
 * Everything here is optional: a book that writes no frame reads as {@link BookShell#EMPTY} and every screen keeps
 * the drawing it had. The rectangle arithmetic is pure Java (no game class), so it is tested without a client.
 */
final class FrameDraw {

    private FrameDraw() {
    }

    /** The split layout's default share of the screen width. */
    static final float SPLIT_W_SHARE = 0.82f;
    /** The split layout's default share of the screen height. */
    static final float SPLIT_H_SHARE = 0.88f;
    /** The split layout's default navigation share of the frame width. */
    static final float SPLIT_NAV_SHARE = 0.28f;
    /** The narrowest navigation pane, unless the frame itself is narrower than twice that. */
    static final int SPLIT_NAV_MIN = 96;

    // ------------------------------------------------------------------ pure geometry

    /**
     * The frame's rectangle on a screen: the width and height the book asks for (share of the screen, clamped by
     * min and max), then shrunk to the book's aspect ratio inside that box and centred. A single page with no size
     * or aspect written is the sheet {@link GuidePageLayout} has always used, pixel for pixel.
     */
    static GuidePageLayout.Rect computeFrameRect(int screenW, int screenH, BookShell.FrameSpec frame,
                                                 boolean splitMode) {
        int sw = Math.max(1, screenW);
        int sh = Math.max(1, screenH);
        BookShell.FrameSpec f = frame == null ? BookShell.FrameSpec.EMPTY : frame;

        int w;
        int h;
        if (splitMode) {
            w = fit(f.width(), sw, 260, 560, SPLIT_W_SHARE);
            h = fit(f.height(), sh, 160, Math.max(1, sh - 32), SPLIT_H_SHARE);
        } else if (f.width().equals(BookShell.SizeSpec.EMPTY) && f.height().equals(BookShell.SizeSpec.EMPTY)) {
            // nothing written: exactly the sheet GuidePageLayout.layout builds
            w = GuidePageLayout.pageWidth(sw);
            h = clamp(sh - 36, Math.min(180, Math.max(140, sh - 12)), sh - 28);
        } else {
            // a written dimension follows its own fields, the screen filling whatever it leaves open
            w = f.width().equals(BookShell.SizeSpec.EMPTY) ? GuidePageLayout.pageWidth(sw) : fit(f.width(), sw, 1, sw, 1f);
            h = f.height().equals(BookShell.SizeSpec.EMPTY)
                    ? clamp(sh - 36, Math.min(180, Math.max(140, sh - 12)), sh - 28)
                    : fit(f.height(), sh, 1, sh, 1f);
        }

        if (f.aspect() != null && f.aspect() > 0f) {
            float aspect = f.aspect();
            int maxW = Math.max(1, Math.min(w, sw));
            int maxH = Math.max(1, Math.min(h, sh));
            int aw = maxW;
            int ah = maxH;
            if (aw / (float) ah > aspect) {
                aw = Math.max(1, Math.round(ah * aspect));
            } else {
                ah = Math.max(1, Math.round(aw / aspect));
            }
            w = Math.min(aw, maxW);
            h = Math.min(ah, maxH);
        }

        int x = (sw - w) / 2;
        int y = (sh - h) / 2;
        return new GuidePageLayout.Rect(x, y, w, h);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** One dimension: the book's share of the screen, clamped to the book's bounds (or the layout's defaults). */
    private static int fit(BookShell.SizeSpec spec, int screen, int defMin, int defMax, float defShare) {
        BookShell.SizeSpec size = spec == null ? BookShell.SizeSpec.EMPTY : spec;
        int max = Math.max(1, size.max() != null ? size.max() : defMax);
        // the minimum never asks for more than the screen: a written or default minimum wider than the GUI
        // would push the frame past both edges on a tiny screen
        int min = Math.max(1, Math.min(size.min() != null ? size.min() : defMin, Math.min(max, screen)));
        float share = size.share() != null ? size.share() : defShare;
        int value = Math.round(screen * share);
        return Math.max(min, Math.min(max, value));
    }

    /** The narrowest page pane the split view leaves beside its navigation, when the frame can hold both. */
    static final int SPLIT_CONTENT_MIN = 120;

    /**
     * The split view's navigation width: the book's fixed width when it writes one, else its share of the frame.
     * Always between {@link #SPLIT_NAV_MIN} (or the frame's half, if that is narrower) and half the frame, and
     * never so wide that the page beside it loses its own minimum.
     */
    static int splitNavWidth(int frameW, BookShell.FrameSpec frame) {
        int w = Math.max(1, frameW);
        int half = Math.max(1, w / 2);
        int min = Math.min(SPLIT_NAV_MIN, half);
        BookShell.FrameSpec f = frame == null ? BookShell.FrameSpec.EMPTY : frame;
        int wanted = f.navWidth() != null
                ? f.navWidth()
                : Math.round(w * (f.navShare() != null ? f.navShare() : SPLIT_NAV_SHARE));
        int nav = Math.max(min, Math.min(half, wanted));
        int maxNav = Math.max(min, w - SPLIT_CONTENT_MIN);
        return Math.max(1, Math.min(nav, maxNav));
    }

    /** A pulse between {@code min} and {@code max}: a sine of {@code speed} turns a second, at {@code elapsed}. */
    static float pulseAlpha(float speed, float min, float max, double elapsedSeconds) {
        float lo = Math.max(0f, Math.min(1f, Math.min(min, max)));
        float hi = Math.max(0f, Math.min(1f, Math.max(min, max)));
        if (!(speed > 0f) || !Double.isFinite(elapsedSeconds)) {
            return hi;
        }
        double wave = (Math.sin(elapsedSeconds * speed * Math.PI * 2.0) + 1.0) / 2.0;
        float value = (float) (lo + (hi - lo) * wave);
        return Math.max(lo, Math.min(hi, value));
    }

    // ------------------------------------------------------------------ backdrop

    /**
     * The world behind the book: the blur (unless the book turned it off) and the scrim colour, then whatever a
     * registered frame renderer draws under everything.
     */
    static void drawBackdrop(GuiGraphics g, int screenW, int screenH, BookShell shell,
                             FrameRenderContext ctx, Runnable defaultBlur) {
        BookShell safe = shell == null ? BookShell.EMPTY : shell;
        if (!Boolean.FALSE.equals(safe.backdrop().blur()) && defaultBlur != null) {
            defaultBlur.run();
        }
        String scrim = safe.backdrop().scrim();
        if (scrim == null) {
            Tiles.ground(g, screenW, screenH, Ui.GROUND_SCRIM);
        } else if (!"none".equalsIgnoreCase(scrim) && !"transparent".equalsIgnoreCase(scrim)) {
            Integer color = color(scrim);
            if (color == null) {
                Tiles.ground(g, screenW, screenH, Ui.GROUND_SCRIM);
            } else if ((color >>> 24) != 0) {
                g.fill(0, 0, screenW, screenH, color);
            }
        }
        GuideClientApi.renderFrameBackdrop(safe.frame().renderer(), ctx);
    }

    // ------------------------------------------------------------------ frame surface and layers

    /**
     * The frame itself: the layers staged before it, then either a registered renderer's frame or the book's own
     * surface (or the screen's ordinary frame when it asks for neither), then the layers staged after it.
     */
    static void drawFrame(GuiGraphics g, BookShell.FrameSpec frame, FrameRenderContext ctx, Runnable defaultFrame) {
        BookShell.FrameSpec f = frame == null ? BookShell.FrameSpec.EMPTY : frame;
        drawLayers(g, f, ctx, "before_frame");
        if (!GuideClientApi.renderFrame(f.renderer(), ctx)) {
            BookShell.SurfaceSpec surface = f.surface();
            if (surface == null || surface.equals(BookShell.SurfaceSpec.EMPTY)) {
                if (defaultFrame != null) {
                    defaultFrame.run();
                }
            } else {
                drawSurface(g, surface, ctx);
            }
        }
        drawLayers(g, f, ctx, "after_frame");
    }

    /** The frame's foreground decoration, clipped to the frame, then a registered renderer's foreground. */
    static void drawForeground(GuiGraphics g, BookShell.FrameSpec frame, FrameRenderContext ctx) {
        BookShell.FrameSpec f = frame == null ? BookShell.FrameSpec.EMPTY : frame;
        g.enableScissor(ctx.frameX(), ctx.frameY(), ctx.frameRight(), ctx.frameBottom());
        try {
            drawLayers(g, f, ctx, "after_content");
            GuideClientApi.renderFrameForeground(f.renderer(), ctx);
        } finally {
            g.disableScissor();
        }
    }

    private static void drawSurface(GuiGraphics g, BookShell.SurfaceSpec surface, FrameRenderContext ctx) {
        drawSurface(g, ctx.frameX(), ctx.frameY(), ctx.frameW(), ctx.frameH(), surface);
    }

    /**
     * One surface in any rectangle: the same drawing a frame uses (flat fill, nine-slice, stretched sheet, corner
     * brackets), so a canvas slot is backed exactly like the frame around it. An empty surface draws nothing: the
     * caller decides what "no surface written" means (the frame keeps the screen's default, a slot stays clear).
     * {@code "brackets"} draws four corner marks ({@code corner} long, 10 by default) in {@code edge}, with the
     * optional {@code fill} as a wash inside them.
     */
    public static void drawSurface(GuiGraphics g, int x, int y, int w, int h, BookShell.SurfaceSpec surface) {
        if (g == null || surface == null || surface.equals(BookShell.SurfaceSpec.EMPTY)) {
            return;
        }
        String kind = surface.kind() == null ? "solid" : surface.kind();
        if ("none".equals(kind) || w <= 0 || h <= 0) {
            return;
        }
        ResourceLocation texture = surface.texture() == null ? null : ResourceLocation.tryParse(surface.texture());
        int[] size = texture == null ? null : size(texture);
        boolean usable = size != null && size[0] > 0 && size[1] > 0;
        int tint = surface.tint() == null ? 0xFFFFFFFF : argb(surface.tint());
        switch (kind) {
            case "nine_slice" -> {
                if (!usable) {
                    drawSolid(g, x, y, w, h, surface);
                    return;
                }
                int corner = Math.max(1, Math.min(surface.corner() == null ? 8 : surface.corner(),
                        Math.min(size[0], size[1]) / 2));
                if (w < 2 * corner + 1 || h < 2 * corner + 1) {
                    drawSolid(g, x, y, w, h, surface);
                    return;
                }
                withTint(tint, () -> nineSlice(g, texture, x, y, w, h, corner, size[0], size[1]));
            }
            case "stretch", "spread_sheet" -> {
                if (!usable) {
                    drawSolid(g, x, y, w, h, surface);
                    return;
                }
                withTint(tint, () -> g.blit(texture, x, y, w, h, 0f, 0f, size[0], size[1], size[0], size[1]));
            }
            case "brackets" -> drawBrackets(g, x, y, w, h, surface);
            default -> drawSolid(g, x, y, w, h, surface);
        }
    }

    private static void drawSolid(GuiGraphics g, int x, int y, int w, int h, BookShell.SurfaceSpec surface) {
        int fill = surface.fill() == null ? Ui.PANEL : argb(surface.fill());
        int edge = surface.edge() == null ? Ui.HAIRLINE : argb(surface.edge());
        int radius = Math.max(0, surface.corner() == null ? 8 : surface.corner());
        if ((fill >>> 24) != 0) {
            Ui.surface(g, x, y, w, h, radius, fill);
        }
        if ((edge >>> 24) != 0) {
            Ui.outline(g, x, y, w, h, radius, edge);
        }
    }

    /**
     * Four corner marks, the keyboard-focus look of a hologram: a 1px horizontal and vertical arm at each corner,
     * {@code corner} long (10 by default, never more than half the shorter side). The optional {@code fill} is a
     * wash behind them; with none written the marks float on whatever is behind.
     */
    private static void drawBrackets(GuiGraphics g, int x, int y, int w, int h, BookShell.SurfaceSpec surface) {
        int fill = surface.fill() == null ? 0 : argb(surface.fill());
        if ((fill >>> 24) != 0) {
            g.fill(x, y, x + w, y + h, fill);
        }
        int edge = surface.edge() == null ? Ui.ACCENT : argb(surface.edge());
        if ((edge >>> 24) == 0) {
            return;
        }
        int wanted = surface.corner() == null ? 10 : surface.corner();
        int c = Math.min(wanted, Math.min(w, h) / 2);
        if (c <= 0) {
            return;
        }
        int right = x + w;
        int bottom = y + h;
        // top-left and top-right
        g.fill(x, y, x + c, y + 1, edge);
        g.fill(x, y, x + 1, y + c, edge);
        g.fill(right - c, y, right, y + 1, edge);
        g.fill(right - 1, y, right, y + c, edge);
        // bottom-left and bottom-right
        g.fill(x, bottom - 1, x + c, bottom, edge);
        g.fill(x, bottom - c, x + 1, bottom, edge);
        g.fill(right - c, bottom - 1, right, bottom, edge);
        g.fill(right - 1, bottom - c, right, bottom, edge);
    }

    private static void drawLayers(GuiGraphics g, BookShell.FrameSpec frame, FrameRenderContext ctx, String stage) {
        if (frame == null || ctx == null) {
            return;
        }
        for (BookShell.LayerSpec layer : frame.layers()) {
            if (stage.equals(layer.stage())) {
                drawLayer(g, layer, ctx);
            }
        }
    }

    private static void drawLayer(GuiGraphics g, BookShell.LayerSpec layer, FrameRenderContext ctx) {
        ResourceLocation texture = layer.texture() == null || layer.texture().isBlank()
                ? null : ResourceLocation.tryParse(layer.texture());
        if (texture == null) {
            return;
        }
        int[] size = size(texture);
        int tw = size[0];
        int th = size[1];
        if (tw <= 0 || th <= 0 || ctx.frameW() <= 0 || ctx.frameH() <= 0) {
            return;
        }
        int base = layer.tint() == null ? 0xFFFFFFFF : argb(layer.tint());
        float pulse = pulseAlpha(layer.pulseSpeed(), layer.pulseMin(), layer.pulseMax(), ctx.elapsedSeconds());
        float alpha = ((base >>> 24) & 255) / 255f * pulse;
        int tint = (base & 0x00FFFFFF) | (Math.round(alpha * 255f) << 24);
        int x = ctx.frameX();
        int y = ctx.frameY();
        int w = ctx.frameW();
        int h = ctx.frameH();
        switch (layer.mode()) {
            case "tile" -> withTint(tint, () -> {
                int offX = (int) Math.floor(layer.scrollX() * ctx.elapsedSeconds());
                int offY = (int) Math.floor(layer.scrollY() * ctx.elapsedSeconds());
                int startX = x - Math.floorMod(offX, tw);
                int startY = y - Math.floorMod(offY, th);
                g.enableScissor(x, y, x + w, y + h);
                try {
                    for (int tx = startX; tx < x + w; tx += tw) {
                        for (int ty = startY; ty < y + h; ty += th) {
                            g.blit(texture, tx, ty, tw, th, 0f, 0f, tw, th, tw, th);
                        }
                    }
                } finally {
                    g.disableScissor();
                }
            });
            case "center" -> withTint(tint, () -> {
                int cw = Math.min(tw, w);
                int ch = Math.min(th, h);
                int cx = x + (w - cw) / 2;
                int cy = y + (h - ch) / 2;
                g.blit(texture, cx, cy, cw, ch, (tw - cw) / 2f, (th - ch) / 2f, cw, ch, tw, th);
            });
            case "nine_slice" -> {
                int corner = Math.max(1, Math.min(layer.corner(), Math.min(tw, th) / 2));
                if (w >= 2 * corner + 1 && h >= 2 * corner + 1) {
                    withTint(tint, () -> nineSlice(g, texture, x, y, w, h, corner, tw, th));
                }
            }
            default -> withTint(tint, () -> g.blit(texture, x, y, w, h, 0f, 0f, tw, th, tw, th));
        }
    }

    /** The texture as a nine-slice with {@code corner}-pixel corners. */
    private static void nineSlice(GuiGraphics g, ResourceLocation texture, int x, int y, int w, int h,
                                  int corner, int tw, int th) {
        // the middle cell must keep at least one texel of UV width/height, or its edge samples wrap
        int c = Math.min(corner, Math.max(0, (Math.min(tw, th) - 1) / 2));
        int mw = w - 2 * c;
        int mh = h - 2 * c;
        int mtw = tw - 2 * c;
        int mth = th - 2 * c;
        g.blit(texture, x, y, c, c, 0f, 0f, c, c, tw, th);
        g.blit(texture, x + c, y, mw, c, c, 0f, mtw, c, tw, th);
        g.blit(texture, x + w - c, y, c, c, tw - c, 0f, c, c, tw, th);
        g.blit(texture, x, y + c, c, mh, 0f, c, c, mth, tw, th);
        g.blit(texture, x + c, y + c, mw, mh, c, c, mtw, mth, tw, th);
        g.blit(texture, x + w - c, y + c, c, mh, tw - c, c, c, mth, tw, th);
        g.blit(texture, x, y + h - c, c, c, 0f, th - c, c, c, tw, th);
        g.blit(texture, x + c, y + h - c, mw, c, c, th - c, mtw, c, tw, th);
        g.blit(texture, x + w - c, y + h - c, c, c, tw - c, th - c, c, c, tw, th);
    }

    /** Draws with a tint, always putting the shader colour back, whatever the drawing does. */
    private static void withTint(int argb, Runnable draw) {
        float a = ((argb >>> 24) & 255) / 255f;
        float r = ((argb >> 16) & 255) / 255f;
        float green = ((argb >> 8) & 255) / 255f;
        float b = (argb & 255) / 255f;
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(r, green, b, a);
        try {
            draw.run();
        } finally {
            // the colour is ours to put back; blend belongs to the caller, so it is left as it was found
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
    }

    // ------------------------------------------------------------------ colour and texture caches

    private static final Map<ResourceLocation, int[]> SIZES = new HashMap<>();

    /** A texture's pixel size, read through {@link Tiles} once per reload ({0, 0} when it is missing). */
    private static int[] size(ResourceLocation id) {
        return SIZES.computeIfAbsent(id, k -> {
            int[] read = Tiles.textureSize(k);
            return read == null || read.length < 2 ? new int[]{0, 0} : read;
        });
    }

    /** A resource reload may have replaced the packs: forget every texture size. */
    static void onResourceReload() {
        SIZES.clear();
    }

    /** A colour text ({@code #RGB}, {@code #RRGGBB}, {@code #AARRGGBB}) as ARGB; null when it is not one. */
    static Integer color(String text) {
        String normalized = BookShell.colorText(text);
        if (normalized == null) {
            return null;
        }
        String s = normalized.substring(1);
        try {
            if (s.length() == 3) {
                int r = Integer.parseInt(s.substring(0, 1), 16);
                int g = Integer.parseInt(s.substring(1, 2), 16);
                int b = Integer.parseInt(s.substring(2, 3), 16);
                return 0xFF000000 | (r * 17) << 16 | (g * 17) << 8 | (b * 17);
            }
            if (s.length() == 6) {
                return 0xFF000000 | Integer.parseInt(s, 16);
            }
            if (s.length() == 8) {
                return (int) Long.parseLong(s, 16);
            }
        } catch (NumberFormatException ignored) {
            // not a colour after all
        }
        return null;
    }

    /** The same as {@link #color} but 0 when it is not one. */
    static int argb(String text) {
        Integer c = color(text);
        return c == null ? 0 : c;
    }
}
