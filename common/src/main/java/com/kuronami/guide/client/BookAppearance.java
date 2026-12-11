package com.kuronami.guide.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.Constants;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Where a book's own sheet may be drawn on (the spread's safe area): the sheet and book sizes, the two pages, the
 * padding inside them, the bookmark tabs along the fore-edge and the page-turn arrows. A book names its sheet with
 * {@code book_texture}; the metrics beside it come from a {@code gui/book_spread.json} next to the picture, or from
 * its size alone when Patchouli drew it.
 */
final class BookAppearance {

    private BookAppearance() {
    }

    /** One turn arrow: where it sits in the sheet ({@code x}/{@code y} of its {@code w}×{@code h} source) and the
     * size it is drawn at ({@code drawW}×{@code drawH}). */
    record Arrow(int x, int y, int w, int h, int drawW, int drawH) {
    }

    /** The safe area of one spread sheet. Page rectangles are sheet-relative; padding is inside them. */
    record Metrics(int sheetW, int sheetH, int bookW, int bookH,
                   GuidePageLayout.Rect leftPage, GuidePageLayout.Rect rightPage,
                   int padTop, int padBottom, int padOuter, int padInner,
                   int bookmarkX, int bookmarkY, int bookmarkGap,
                   Arrow arrowLeft, Arrow arrowRight) {

        /** The wide guidebook sheet (512×256) the spread screens were drawn for. */
        static final Metrics DEFAULT = new Metrics(512, 256, 376, 220,
                new GuidePageLayout.Rect(16, 14, 164, 188), new GuidePageLayout.Rect(196, 14, 164, 188),
                6, 6, 8, 8, 374, 16, 4,
                new Arrow(384, 0, 20, 18, 18, 16), new Arrow(384, 18, 20, 18, 18, 16));

        /** A Patchouli leaf (272×180): its two pages, with padding left where its art already keeps the text. */
        static final Metrics PATCHOULI_COMPAT = new Metrics(272, 180, 272, 180,
                new GuidePageLayout.Rect(15, 12, 116, 156), new GuidePageLayout.Rect(141, 12, 116, 156),
                6, 6, 8, 8, 270, 16, 4,
                new Arrow(252, 0, 20, 18, 18, 16), new Arrow(252, 18, 20, 18, 18, 16));

        /**
         * Reads metrics from a {@code book_spread.json} object. Keys are snake_case ({@code sheet_w}, {@code book_w},
         * {@code left_page} as {@code {x,y,w,h}} or {@code [x,y,w,h]}, {@code pad_top} ... {@code arrow_left} as
         * {@code {x,y,w,h,draw_w,draw_h}} or an array); a key the file leaves out keeps the default's value, field by
         * field, so a pack may restate only what it moved.
         */
        static Metrics fromJson(JsonObject json) {
            if (json == null) {
                return DEFAULT;
            }
            Metrics d = DEFAULT;
            return new Metrics(
                    intOr(json, "sheet_w", d.sheetW),
                    intOr(json, "sheet_h", d.sheetH),
                    intOr(json, "book_w", d.bookW),
                    intOr(json, "book_h", d.bookH),
                    rect(json, "left_page", d.leftPage),
                    rect(json, "right_page", d.rightPage),
                    intOr(json, "pad_top", d.padTop),
                    intOr(json, "pad_bottom", d.padBottom),
                    intOr(json, "pad_outer", d.padOuter),
                    intOr(json, "pad_inner", d.padInner),
                    intOr(json, "bookmark_x", d.bookmarkX),
                    intOr(json, "bookmark_y", d.bookmarkY),
                    intOr(json, "bookmark_gap", d.bookmarkGap),
                    arrow(json, "arrow_left", d.arrowLeft),
                    arrow(json, "arrow_right", d.arrowRight));
        }

        /** The metrics a sheet of this pixel size gets without a sidecar: Patchouli's leaf, else the wide sheet. */
        static Metrics forSize(int w, int h) {
            return w == 272 && h == 180 ? PATCHOULI_COMPAT : DEFAULT;
        }

        private static int intOr(JsonObject json, String key, int fallback) {
            JsonElement e = json.get(key);
            return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()
                    ? e.getAsInt() : fallback;
        }

        private static GuidePageLayout.Rect rect(JsonObject json, String key, GuidePageLayout.Rect fallback) {
            JsonElement e = json.get(key);
            int[] values = quad(e, fallback);
            return values == null ? fallback
                    : new GuidePageLayout.Rect(values[0], values[1], values[2], values[3]);
        }

        private static Arrow arrow(JsonObject json, String key, Arrow fallback) {
            JsonElement e = json.get(key);
            if (e != null && e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                return new Arrow(intOr(o, "x", fallback.x), intOr(o, "y", fallback.y),
                        intOr(o, "w", fallback.w), intOr(o, "h", fallback.h),
                        intOr(o, "draw_w", fallback.drawW), intOr(o, "draw_h", fallback.drawH));
            }
            int[] values = numbers(e);
            if (values == null || values.length < 4) {
                return fallback;
            }
            if (values.length >= 6 && values[2] > values[0] && values[3] >= values[1]
                    && values[3] - values[1] <= values[5] + 2) {
                // corner form [x, y, right, top, drawW, drawH]: the height is what the corners leave, else the draw's
                int h = values[3] - values[1];
                return new Arrow(values[0], values[1], values[2] - values[0], h > 0 ? h : values[5] + 2,
                        values[4], values[5]);
            }
            int drawW = values.length >= 5 ? values[4] : values[2];
            int drawH = values.length >= 6 ? values[5] : values[3];
            return new Arrow(values[0], values[1], values[2], values[3], drawW, drawH);
        }

        /** Four numbers of a {@code {x,y,w,h}} object or a {@code [x,y,w,h]} array, or null when it is neither. */
        private static int[] quad(JsonElement e, GuidePageLayout.Rect fallback) {
            if (e != null && e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                // a sidecar may also write a page by its far corner: {x, y, w, h} or {x, y, right, bottom}
                int x = intOr(o, "x", fallback.x());
                int y = intOr(o, "y", fallback.y());
                int w = o.has("w") ? intOr(o, "w", fallback.w())
                        : o.has("right") ? intOr(o, "right", fallback.x() + fallback.w()) - x : fallback.w();
                int h = o.has("h") ? intOr(o, "h", fallback.h())
                        : o.has("bottom") ? intOr(o, "bottom", fallback.y() + fallback.h()) - y : fallback.h();
                return new int[]{x, y, w, h};
            }
            int[] values = numbers(e);
            return values != null && values.length >= 4 ? values : null;
        }

        private static int[] numbers(JsonElement e) {
            if (e == null || !e.isJsonArray()) {
                return null;
            }
            JsonArray array = e.getAsJsonArray();
            List<Integer> out = new ArrayList<>(array.size());
            for (JsonElement item : array) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber()) {
                    return null;
                }
                out.add(item.getAsInt());
            }
            return out.stream().mapToInt(Integer::intValue).toArray();
        }
    }

    /** A resolved sheet and the safe area drawn on it. */
    record Resolved(ResourceLocation texture, Metrics metrics) {
    }

    /**
     * The sheet a book draws on. Its own {@code book_texture} wins when the pack ships it (a sidecar metrics file
     * beside the picture, else the metrics its size implies, Patchouli's leaf among them); without one, the pack,
     * theme and built-in {@code book_spread} pictures are tried in that order and {@code gui/book_spread.json} says
     * where their pages sit. A texture nobody ships falls back the same way, so a missing id never draws magenta.
     */
    static Resolved resolve(String bookTexture, String themeId) {
        if (bookTexture != null && !bookTexture.isBlank()) {
            ResourceLocation own = sheetId(bookTexture.trim());
            if (own != null && resource(own)) {
                Metrics sidecar = readMetrics(sidecarOf(own));
                if (sidecar != null) {
                    return new Resolved(own, sidecar);
                }
                int[] size = Tiles.textureSize(own);
                return new Resolved(own, Metrics.forSize(size[0], size[1]));
            }
        }
        ResourceLocation flat = ResourceLocation.fromNamespaceAndPath(
                Constants.MOD_ID, "textures/gui/book_spread.png");
        ResourceLocation themed = null;
        String themePath = Themes.texture(themeId, "book_spread");
        if (themePath != null) {
            ResourceLocation candidate = ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, themePath);
            themed = resource(candidate) ? candidate : null;
        }
        ResourceLocation chosen = Themes.layer(hasPackOverride(flat), themed != null) == Themes.Layer.THEME
                ? themed : flat;
        Metrics metrics = readMetrics(sidecarOf(chosen));
        if (metrics == null && themed != null) {
            metrics = readMetrics(ResourceLocation.fromNamespaceAndPath(
                    Constants.MOD_ID, "themes/" + Themes.normalize(themeId) + "/gui/book_spread.json"));
        }
        if (metrics == null) {
            metrics = readMetrics(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "gui/book_spread.json"));
        }
        if (metrics == null) {
            int[] size = Tiles.textureSize(chosen);
            metrics = Metrics.forSize(size[0], size[1]);
        }
        return new Resolved(chosen, metrics);
    }

    /** A book's texture id as a resource: a full id keeps its namespace, a bare path is this mod's own picture. */
    private static ResourceLocation sheetId(String text) {
        if (!text.contains(":")) {
            String path = text.endsWith(".png") ? text : "textures/" + text + ".png";
            return ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, path);
        }
        ResourceLocation parsed = ResourceLocation.tryParse(text);
        if (parsed == null) {
            return null;
        }
        return parsed.getPath().endsWith(".png") ? parsed
                : ResourceLocation.fromNamespaceAndPath(parsed.getNamespace(), "textures/" + parsed.getPath() + ".png");
    }

    /** The metrics file beside a picture: the same path with {@code .json} for {@code .png}. */
    private static ResourceLocation sidecarOf(ResourceLocation texture) {
        String path = texture.getPath();
        String base = path.endsWith(".png") ? path.substring(0, path.length() - 4) : path;
        return ResourceLocation.fromNamespaceAndPath(texture.getNamespace(), base + ".json");
    }

    private static boolean resource(ResourceLocation id) {
        try {
            return net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(id).isPresent();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** The metrics a JSON resource declares, or null when nobody ships it or it cannot be read. */
    private static Metrics readMetrics(ResourceLocation id) {
        var found = net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(id);
        if (found.isEmpty()) {
            return null;
        }
        try (var in = found.get().open();
             var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            return parsed != null && parsed.isJsonObject() ? Metrics.fromJson(parsed.getAsJsonObject()) : null;
        } catch (IOException | RuntimeException ex) {
            Constants.LOG.warn("Could not read book metrics {}: {}", id, ex.toString());
            return null;
        }
    }

    /** Whether a resource pack ships the flat sheet, by the same stack rule the GUI pictures use. */
    private static boolean hasPackOverride(ResourceLocation flat) {
        var rm = net.minecraft.client.Minecraft.getInstance().getResourceManager();
        var stack = rm.getResourceStack(flat);
        if (stack.isEmpty()) {
            return false;
        }
        var metrics = rm.getResourceStack(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "gui/book_spread.json"));
        if (metrics.isEmpty()) {
            return false;
        }
        List<String> sourceIds = new ArrayList<>(stack.size());
        for (var res : stack) {
            sourceIds.add(res.sourcePackId());
        }
        return Themes.packResourceId(sourceIds, metrics.get(0).sourcePackId()).isPresent();
    }
}
