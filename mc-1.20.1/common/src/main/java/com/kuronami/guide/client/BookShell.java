package com.kuronami.guide.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * A book's own vessel: the palette, backdrop, sounds and frame it asks for, read from its {@code book.json}
 * (top level and inside {@code settings} alike). Everything here is optional; a book that writes none of it reads
 * as {@link #EMPTY} and keeps the screens exactly as they were. Parsing never throws: a value of the wrong type
 * or out of range is ignored and the safe default stays.
 * <p>
 * External resources ({@code "palette": "mymod:guide/palette.json"}, {@code "frame": "mymod:guide/frame.json"})
 * are read through the client {@link ResourceManager} by {@link #resolved(ResourceManager)}, with inline values
 * winning over the file. The read is cached for one resource reload; {@link #onResourceReload()} drops it.
 */
public record BookShell(PaletteSpec palette, BackdropSpec backdrop, SoundSpec sounds, FrameSpec frame) {

    /** The most layers one frame may stack. */
    public static final int MAX_LAYERS = 16;

    public static final BookShell EMPTY = new BookShell(PaletteSpec.EMPTY, BackdropSpec.EMPTY,
            SoundSpec.EMPTY, FrameSpec.EMPTY);

    /** One reload's worth of external JSON, by resource id. */
    private static final Map<String, Optional<JsonObject>> RESOURCE_CACHE = new LinkedHashMap<>();

    public BookShell {
        palette = palette == null ? PaletteSpec.EMPTY : palette;
        backdrop = backdrop == null ? BackdropSpec.EMPTY : backdrop;
        sounds = sounds == null ? SoundSpec.EMPTY : sounds;
        frame = frame == null ? FrameSpec.EMPTY : frame;
    }

    /** Reads every vessel key from a book's settings object; a missing or malformed entry falls back to a default. */
    public static BookShell fromJson(@Nullable JsonObject bookSettings) {
        if (bookSettings == null) {
            return EMPTY;
        }
        JsonObject settings = obj(bookSettings, "settings");
        return new BookShell(
                PaletteSpec.parse(pick(bookSettings, settings, "palette")),
                BackdropSpec.parse(pick(bookSettings, settings, "backdrop")),
                SoundSpec.parse(pick(bookSettings, settings, "sounds"),
                        str(pick(bookSettings, settings, "open_sound")),
                        str(pick(bookSettings, settings, "flip_sound"))),
                FrameSpec.parse(pick(bookSettings, settings, "frame")));
    }

    /** This shell with its external palette and frame files read and merged under the inline values. */
    public BookShell resolved(@Nullable ResourceManager rm) {
        return resolvedFrom(rm == null ? null : id -> readJson(rm, id));
    }

    /**
     * The same over any reader of JSON files by id: the client passes its {@link ResourceManager}, tests pass a map
     * lookup, so the merging is checked without the game on the classpath.
     */
    public BookShell resolvedFrom(@Nullable JsonReader reader) {
        return new BookShell(palette.resolvedFrom(reader), backdrop, sounds, frame.resolvedFrom(reader));
    }

    /** Reads one JSON file by resource id; null when it is absent or not an object. */
    @FunctionalInterface
    public interface JsonReader {
        @Nullable
        JsonObject read(String resourceId);
    }

    /** A deterministic key over everything the shell changes, for memo tables that must not collide. */
    public String signature() {
        return digest(palette.signature() + "|" + backdrop.signature() + "|" + sounds.signature()
                + "|" + frame.signature());
    }

    /** Client resource reload: external palette and frame files may have changed, so forget them. */
    public static void onResourceReload() {
        RESOURCE_CACHE.clear();
    }

    // ------------------------------------------------------------------ shared JSON reading

    @Nullable
    static JsonObject obj(@Nullable JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
    }

    @Nullable
    static JsonElement pick(@Nullable JsonObject top, @Nullable JsonObject settings, String key) {
        if (top != null && top.has(key)) {
            return top.get(key);
        }
        return settings == null ? null : settings.get(key);
    }

    @Nullable
    static String str(@Nullable JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    @Nullable
    static String str(@Nullable JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    @Nullable
    static Boolean bool(@Nullable JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : null;
    }

    @Nullable
    static Integer integer(@Nullable JsonObject o, String... keys) {
        for (String key : keys) {
            JsonElement e = o == null ? null : o.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                continue;
            }
            double d = e.getAsDouble();
            if (!Double.isFinite(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
                continue;
            }
            return (int) Math.round(d);
        }
        return null;
    }

    @Nullable
    static Float decimal(@Nullable JsonObject o, String... keys) {
        for (String key : keys) {
            JsonElement e = o == null ? null : o.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                continue;
            }
            float f = e.getAsFloat();
            if (Float.isFinite(f)) {
                return f;
            }
        }
        return null;
    }

    /** A resource id, or null when the text is blank or not a legal id ({@code ns:path}). */
    @Nullable
    static String resourceId(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String id = text.trim();
        return RESOURCE_ID.matcher(id).matches() ? id : null;
    }

    private static final java.util.regex.Pattern RESOURCE_ID =
            java.util.regex.Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /** A colour written as text ({@code #RGB}, {@code #RRGGBB}, {@code #AARRGGBB}), or null when it is not one. */
    @Nullable
    static String colorText(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String s = text.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() != 3 && s.length() != 6 && s.length() != 8) {
            return null;
        }
        try {
            Long.parseLong(s, 16);
            return "#" + s.toUpperCase(java.util.Locale.ROOT);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    @Nullable
    private static JsonObject readJson(ResourceManager rm, String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            return null;
        }
        String key = location.toString();
        Optional<JsonObject> cached = RESOURCE_CACHE.get(key);
        if (cached != null) {
            return cached.orElse(null);
        }
        JsonObject out = null;
        try {
            Optional<Resource> res = rm.getResource(location);
            if (res.isPresent()) {
                try (BufferedReader reader = res.get().openAsReader()) {
                    JsonElement parsed = JsonParser.parseReader(reader);
                    if (parsed.isJsonObject()) {
                        out = parsed.getAsJsonObject();
                    }
                }
            }
        } catch (Exception ex) {
            // a missing or broken file is no error: the inline values still apply
            out = null;
        }
        RESOURCE_CACHE.put(key, Optional.ofNullable(out));
        return out;
    }

    static String digest(String canonical) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                out.append(Character.forDigit((hash[i] >> 4) & 0xF, 16));
                out.append(Character.forDigit(hash[i] & 0xF, 16));
            }
            return out.toString();
        } catch (Exception ex) {
            return canonical;
        }
    }

    // ------------------------------------------------------------------ palette

    /**
     * One book's palette layer: a resource reference, inline colour keys, and the radius/pixel switches. Colours
     * use the same keys as {@code gui/palette.json}.
     */
    public record PaletteSpec(@Nullable String resource, Map<String, String> colors,
                              @Nullable Integer cornerRadius, @Nullable Boolean pixelStyle) {

        public static final PaletteSpec EMPTY = new PaletteSpec(null, Map.of(), null, null);

        public PaletteSpec {
            Map<String, String> safe = new LinkedHashMap<>();
            if (colors != null) {
                for (Map.Entry<String, String> e : colors.entrySet()) {
                    String key = e.getKey() == null ? "" : e.getKey().trim();
                    if (!key.isEmpty() && e.getValue() != null) {
                        safe.put(key, e.getValue());
                    }
                }
            }
            colors = Collections.unmodifiableMap(safe);
            cornerRadius = cornerRadius == null ? null : clamp(cornerRadius, 0, 64);
        }

        static PaletteSpec parse(@Nullable JsonElement e) {
            if (e == null || e.isJsonNull()) {
                return EMPTY;
            }
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                return new PaletteSpec(resourceId(e.getAsString()), Map.of(), null, null);
            }
            if (!e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            Map<String, String> colors = new LinkedHashMap<>();
            JsonObject inline = obj(o, "colors");
            if (inline != null) {
                for (Map.Entry<String, JsonElement> entry : inline.entrySet()) {
                    String value = str(entry.getValue());
                    if (!entry.getKey().isBlank() && value != null) {
                        colors.put(entry.getKey(), value);
                    }
                }
            } else {
                for (Map.Entry<String, JsonElement> entry : o.entrySet()) {
                    if ("resource".equals(entry.getKey()) || "corner_radius".equals(entry.getKey())
                            || "pixel_style".equals(entry.getKey())) {
                        continue;
                    }
                    String value = str(entry.getValue());
                    if (!entry.getKey().isBlank() && value != null) {
                        colors.put(entry.getKey(), value);
                    }
                }
            }
            return new PaletteSpec(resourceId(str(o, "resource")), colors,
                    integer(o, "corner_radius"), bool(o, "pixel_style"));
        }

        /** The file's colours under the inline ones; the inline radius and pixel switch win when written. */
        public PaletteSpec resolved(@Nullable ResourceManager rm) {
            return rm == null ? this : resolvedFrom(id -> readJson(rm, id));
        }

        /** The same over any JSON reader; see {@link JsonReader}. */
        public PaletteSpec resolvedFrom(@Nullable JsonReader reader) {
            if (resource == null || reader == null) {
                return this;
            }
            JsonObject external = reader.read(resource);
            if (external == null) {
                return this;
            }
            Map<String, String> merged = new LinkedHashMap<>();
            Integer corner = null;
            Boolean pixel = null;
            JsonObject colorsObj = obj(external, "colors");
            if (colorsObj != null) {
                for (Map.Entry<String, JsonElement> entry : colorsObj.entrySet()) {
                    String value = str(entry.getValue());
                    if (value != null) {
                        merged.put(entry.getKey(), value);
                    }
                }
                corner = integer(external, "corner_radius");
                pixel = bool(external, "pixel_style");
            } else {
                for (Map.Entry<String, JsonElement> entry : external.entrySet()) {
                    if ("corner_radius".equals(entry.getKey())) {
                        corner = integer(external, entry.getKey());
                    } else if ("pixel_style".equals(entry.getKey())) {
                        pixel = bool(external, entry.getKey());
                    } else {
                        String value = str(entry.getValue());
                        if (value != null) {
                            merged.put(entry.getKey(), value);
                        }
                    }
                }
            }
            merged.putAll(colors);
            return new PaletteSpec(resource, merged,
                    cornerRadius != null ? cornerRadius : corner,
                    pixelStyle != null ? pixelStyle : pixel);
        }

        /** The merged colours as the palette JSON the drawing code already reads. */
        public JsonObject colorsJson() {
            JsonObject out = new JsonObject();
            for (Map.Entry<String, String> e : new TreeMap<>(colors).entrySet()) {
                out.addProperty(e.getKey(), e.getValue());
            }
            return out;
        }

        public String signature() {
            StringBuilder b = new StringBuilder("palette|r=").append(resource == null ? "" : resource);
            for (Map.Entry<String, String> e : new TreeMap<>(colors).entrySet()) {
                b.append('|').append(e.getKey()).append('=').append(e.getValue());
            }
            return digest(b.append("|c=").append(cornerRadius).append("|p=").append(pixelStyle).toString());
        }
    }

    // ------------------------------------------------------------------ backdrop

    /** How the world behind the book is treated: blur on by default, and the scrim colour over it. */
    public record BackdropSpec(@Nullable Boolean blur, @Nullable String scrim) {

        public static final BackdropSpec EMPTY = new BackdropSpec(null, null);

        static BackdropSpec parse(@Nullable JsonElement e) {
            if (e == null || e.isJsonNull()) {
                return EMPTY;
            }
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                return new BackdropSpec(null, scrimText(e.getAsString()));
            }
            if (!e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            return new BackdropSpec(bool(o, "blur"), scrimText(str(o, "scrim")));
        }

        /** {@code true} unless the book turned the blur off. */
        public boolean blurOr(boolean fallback) {
            return blur == null ? fallback : blur;
        }

        /** The scrim as written, or the fallback when the book names none. */
        public String scrimOr(String fallback) {
            return scrim == null ? fallback : scrim;
        }

        @Nullable
        private static String scrimText(@Nullable String text) {
            if (text == null) {
                return null;
            }
            String s = text.trim();
            if ("none".equalsIgnoreCase(s) || "transparent".equalsIgnoreCase(s)) {
                return s.toLowerCase(java.util.Locale.ROOT);
            }
            return colorText(s);
        }

        public String signature() {
            return digest("backdrop|b=" + blur + "|s=" + scrim);
        }
    }

    // ------------------------------------------------------------------ sounds

    /** The book's own sounds; the old top-level {@code open_sound}/{@code flip_sound} fold in, {@code sounds.*} winning. */
    public record SoundSpec(@Nullable String open, @Nullable String close, @Nullable String flip,
                            @Nullable String click) {

        public static final SoundSpec EMPTY = new SoundSpec(null, null, null, null);

        static SoundSpec parse(@Nullable JsonElement e, @Nullable String legacyOpen, @Nullable String legacyFlip) {
            JsonObject o = e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
            String open = nonBlank(str(o, "open"));
            String flip = nonBlank(str(o, "flip"));
            return new SoundSpec(
                    open != null ? open : nonBlank(legacyOpen),
                    nonBlank(str(o, "close")),
                    flip != null ? flip : nonBlank(legacyFlip),
                    nonBlank(str(o, "click")));
        }

        @Nullable
        private static String nonBlank(@Nullable String s) {
            return s == null || s.isBlank() ? null : s.trim();
        }

        public String signature() {
            return digest("sounds|o=" + open + "|c=" + close + "|f=" + flip + "|k=" + click);
        }
    }

    // ------------------------------------------------------------------ frame

    /** A minimum, maximum and share of the screen for one dimension. */
    public record SizeSpec(@Nullable Integer min, @Nullable Integer max, @Nullable Float share) {

        public static final SizeSpec EMPTY = new SizeSpec(null, null, null);

        public SizeSpec {
            min = min == null ? null : Math.max(1, min);
            max = max == null ? null : Math.max(1, max);
            share = share == null || !Float.isFinite(share) ? null : clamp(share, 0f, 1f);
            if (min != null && max != null && min > max) {
                min = null;
                max = null;
            }
        }

        static SizeSpec parse(@Nullable JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            return new SizeSpec(integer(o, "min"), integer(o, "max"), decimal(o, "share"));
        }

        SizeSpec overlay(SizeSpec inline) {
            return inline == null ? this : new SizeSpec(
                    inline.min != null ? inline.min : min,
                    inline.max != null ? inline.max : max,
                    inline.share != null ? inline.share : share);
        }

        public String signature() {
            return min + "/" + max + "/" + share;
        }
    }

    /** The frame's inner margins, in GUI pixels. */
    public record PaddingSpec(@Nullable Integer top, @Nullable Integer bottom, @Nullable Integer left,
                              @Nullable Integer right) {

        public static final PaddingSpec EMPTY = new PaddingSpec(null, null, null, null);

        public PaddingSpec {
            top = pad(top);
            bottom = pad(bottom);
            left = pad(left);
            right = pad(right);
        }

        @Nullable
        private static Integer pad(@Nullable Integer value) {
            return value == null ? null : clamp(value, 0, 64);
        }

        static PaddingSpec parse(@Nullable JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            return new PaddingSpec(integer(o, "top"), integer(o, "bottom"),
                    integer(o, "left"), integer(o, "right"));
        }

        PaddingSpec overlay(PaddingSpec inline) {
            if (inline == null) {
                return this;
            }
            return new PaddingSpec(
                    inline.top != null ? inline.top : top,
                    inline.bottom != null ? inline.bottom : bottom,
                    inline.left != null ? inline.left : left,
                    inline.right != null ? inline.right : right);
        }

        public String signature() {
            return top + "/" + bottom + "/" + left + "/" + right;
        }
    }

    /**
     * What the frame is drawn with: a flat fill, a nine-slice, or a sheet stretched/tiled as a whole.
     * {@code corner} is null when nobody wrote one (the drawing then uses its default of 8), so an inline surface
     * can tell "unset" apart from an explicit {@code corner: 8}.
     */
    public record SurfaceSpec(String kind, @Nullable String texture, @Nullable Integer corner, @Nullable String tint,
                              @Nullable String fill, @Nullable String edge) {

        private static final Set<String> KINDS = Set.of("solid", "nine_slice", "spread_sheet", "stretch", "none");

        public static final SurfaceSpec EMPTY = new SurfaceSpec("solid", null, null, null, null, null);

        public SurfaceSpec {
            kind = kind == null || !KINDS.contains(kind) ? "solid" : kind;
            texture = trimmed(texture);
            corner = corner == null ? null : clamp(corner, 0, 64);
            tint = tint == null ? null : colorText(tint);
            fill = fill == null ? null : colorText(fill);
            edge = edge == null ? null : colorText(edge);
        }

        @Nullable
        private static String trimmed(@Nullable String s) {
            return s == null || s.isBlank() ? null : s.trim();
        }

        static SurfaceSpec parse(@Nullable JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            String kind = str(o, "kind");
            Integer corner = integer(o, "corner");
            return new SurfaceSpec(kind == null ? "solid" : kind.trim().toLowerCase(java.util.Locale.ROOT),
                    str(o, "texture"), corner,
                    str(o, "tint"), str(o, "fill"), str(o, "edge"));
        }

        SurfaceSpec overlay(SurfaceSpec inline) {
            if (inline == null) {
                return this;
            }
            boolean inlineEmpty = inline.equals(EMPTY);
            if (inlineEmpty) {
                return this;
            }
            // every field the inline surface wrote wins, including an explicit kind "solid" over the file's
            // nine_slice; a field it left unset keeps the file's
            return new SurfaceSpec(
                    inline.kind != null ? inline.kind : kind,
                    inline.texture != null ? inline.texture : texture,
                    inline.corner != null ? inline.corner : corner,
                    inline.tint != null ? inline.tint : tint,
                    inline.fill != null ? inline.fill : fill,
                    inline.edge != null ? inline.edge : edge);
        }

        public String signature() {
            return kind + "/" + texture + "/" + corner + "/" + tint + "/" + fill + "/" + edge;
        }
    }

    /** One picture stacked around the frame at a named stage, with optional drift and pulse. */
    public record LayerSpec(String stage, String texture, String mode, int corner, @Nullable String tint,
                            float scrollX, float scrollY, float pulseSpeed, float pulseMin, float pulseMax) {

        private static final Set<String> STAGES = Set.of("before_frame", "after_frame", "after_content");
        private static final Set<String> MODES = Set.of("stretch", "tile", "center", "nine_slice");

        public LayerSpec {
            stage = stage == null || !STAGES.contains(stage) ? "after_frame" : stage;
            mode = mode == null || !MODES.contains(mode) ? "stretch" : mode;
            texture = texture == null ? "" : texture.trim();
            corner = clamp(corner, 0, 64);
            tint = colorText(tint);
            scrollX = Float.isFinite(scrollX) ? scrollX : 0f;
            scrollY = Float.isFinite(scrollY) ? scrollY : 0f;
            pulseSpeed = Float.isFinite(pulseSpeed) ? Math.max(0f, pulseSpeed) : 0f;
            float lo = Float.isFinite(pulseMin) ? clamp(pulseMin, 0f, 1f) : 1f;
            float hi = Float.isFinite(pulseMax) ? clamp(pulseMax, 0f, 1f) : 1f;
            pulseMin = Math.min(lo, hi);
            pulseMax = Math.max(lo, hi);
        }

        @Nullable
        static LayerSpec parse(@Nullable JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return null;
            }
            JsonObject o = e.getAsJsonObject();
            String texture = str(o, "texture");
            if (texture == null || texture.isBlank()) {
                return null;
            }
            return new LayerSpec(str(o, "stage"), texture, str(o, "mode"),
                    integer(o, "corner") == null ? 8 : integer(o, "corner"),
                    str(o, "tint"),
                    floatOr(o, 0f, "scroll_x", "scrollX"),
                    floatOr(o, 0f, "scroll_y", "scrollY"),
                    floatOr(o, 0f, "pulse_speed", "pulseSpeed"),
                    floatOr(o, 1f, "pulse_min", "pulseMin"),
                    floatOr(o, 1f, "pulse_max", "pulseMax"));
        }

        private static float floatOr(JsonObject o, float fallback, String... keys) {
            Float value = decimal(o, keys);
            return value == null ? fallback : value;
        }

        public String signature() {
            return stage + "/" + texture + "/" + mode + "/" + corner + "/" + tint + "/" + scrollX + "/" + scrollY
                    + "/" + pulseSpeed + "/" + pulseMin + "/" + pulseMax;
        }
    }

    /** Which of the frame's chrome pieces are drawn; {@code null} keeps that layout's own default. */
    public record ChromeSpec(@Nullable Boolean bookmarks, @Nullable Boolean pageNumbers,
                             @Nullable Boolean arrows, @Nullable Boolean header, @Nullable Boolean search,
                             @Nullable Boolean sizeToggle, @Nullable Boolean libraryButton,
                             @Nullable Boolean backButton) {

        public static final ChromeSpec EMPTY = new ChromeSpec(null, null, null, null, null, null, null, null);

        static ChromeSpec parse(@Nullable JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            return new ChromeSpec(
                    bool(o, "bookmarks"),
                    bool(o, "page_numbers") != null ? bool(o, "page_numbers") : bool(o, "pageNumbers"),
                    bool(o, "arrows"),
                    bool(o, "header"),
                    bool(o, "search"),
                    bool(o, "size_toggle") != null ? bool(o, "size_toggle") : bool(o, "sizeToggle"),
                    bool(o, "library_button") != null ? bool(o, "library_button") : bool(o, "libraryButton"),
                    bool(o, "back_button") != null ? bool(o, "back_button") : bool(o, "backButton"));
        }

        ChromeSpec overlay(ChromeSpec inline) {
            if (inline == null) {
                return this;
            }
            return new ChromeSpec(
                    inline.bookmarks != null ? inline.bookmarks : bookmarks,
                    inline.pageNumbers != null ? inline.pageNumbers : pageNumbers,
                    inline.arrows != null ? inline.arrows : arrows,
                    inline.header != null ? inline.header : header,
                    inline.search != null ? inline.search : search,
                    inline.sizeToggle != null ? inline.sizeToggle : sizeToggle,
                    inline.libraryButton != null ? inline.libraryButton : libraryButton,
                    inline.backButton != null ? inline.backButton : backButton);
        }

        public String signature() {
            return bookmarks + "/" + pageNumbers + "/" + arrows + "/" + header + "/" + search + "/"
                    + sizeToggle + "/" + libraryButton + "/" + backButton;
        }
    }

    /**
     * The book's frame: its layout, its size on screen, its surface and stacked layers, which chrome it keeps and
     * which renderer draws it. A field left unset follows the screen's existing default.
     */
    public record FrameSpec(@Nullable String resource, @Nullable String layout, SizeSpec width, SizeSpec height,
                            @Nullable Float aspect, @Nullable Integer navWidth, @Nullable Float navShare,
                            PaddingSpec padding, SurfaceSpec surface, List<LayerSpec> layers, ChromeSpec chrome,
                            @Nullable String renderer) {

        private static final Set<String> LAYOUTS = Set.of("single", "column", "spread", "split");

        public static final FrameSpec EMPTY = new FrameSpec(null, null, SizeSpec.EMPTY, SizeSpec.EMPTY, null,
                null, null, PaddingSpec.EMPTY, SurfaceSpec.EMPTY, List.of(), ChromeSpec.EMPTY, null);

        public FrameSpec {
            resource = resource == null ? null : resourceId(resource);
            layout = layout == null || !LAYOUTS.contains(layout.trim().toLowerCase(java.util.Locale.ROOT))
                    ? null : layout.trim().toLowerCase(java.util.Locale.ROOT);
            width = width == null ? SizeSpec.EMPTY : width;
            height = height == null ? SizeSpec.EMPTY : height;
            aspect = aspect == null || !Float.isFinite(aspect) || aspect <= 0f ? null : aspect;
            navWidth = navWidth == null ? null : Math.max(0, navWidth);
            navShare = navShare == null || !Float.isFinite(navShare) ? null : clamp(navShare, 0f, 1f);
            padding = padding == null ? PaddingSpec.EMPTY : padding;
            surface = surface == null ? SurfaceSpec.EMPTY : surface;
            layers = layers == null ? List.of() : List.copyOf(layers.subList(0, Math.min(MAX_LAYERS, layers.size())));
            chrome = chrome == null ? ChromeSpec.EMPTY : chrome;
            renderer = renderer == null ? null : resourceId(renderer);
        }

        static FrameSpec parse(@Nullable JsonElement e) {
            if (e == null || e.isJsonNull()) {
                return EMPTY;
            }
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                return new FrameSpec(resourceId(e.getAsString()), null, SizeSpec.EMPTY, SizeSpec.EMPTY, null,
                        null, null, PaddingSpec.EMPTY, SurfaceSpec.EMPTY, List.of(), ChromeSpec.EMPTY, null);
            }
            if (!e.isJsonObject()) {
                return EMPTY;
            }
            JsonObject o = e.getAsJsonObject();
            List<LayerSpec> layers = new ArrayList<>();
            JsonElement layerJson = o.get("layers");
            if (layerJson != null && layerJson.isJsonArray()) {
                for (JsonElement item : layerJson.getAsJsonArray()) {
                    LayerSpec layer = LayerSpec.parse(item);
                    if (layer != null && layers.size() < MAX_LAYERS) {
                        layers.add(layer);
                    }
                }
            }
            return new FrameSpec(
                    resourceId(str(o, "resource")),
                    str(o, "layout"),
                    SizeSpec.parse(o.get("width")),
                    SizeSpec.parse(o.get("height")),
                    decimal(o, "aspect"),
                    integer(o, "nav_width", "navWidth"),
                    decimal(o, "nav_share", "navShare"),
                    PaddingSpec.parse(o.get("padding")),
                    SurfaceSpec.parse(o.get("surface")),
                    layers,
                    ChromeSpec.parse(o.get("chrome")),
                    str(o, "renderer"));
        }

        /** The file's frame under the inline fields; the inline layers replace the file's when any are written. */
        public FrameSpec resolved(@Nullable ResourceManager rm) {
            return rm == null ? this : resolvedFrom(id -> readJson(rm, id));
        }

        /** The same over any JSON reader; see {@link JsonReader}. */
        public FrameSpec resolvedFrom(@Nullable JsonReader reader) {
            if (resource == null || reader == null) {
                return this;
            }
            JsonObject external = reader.read(resource);
            if (external == null) {
                return this;
            }
            return parse(external).overlay(this);
        }

        FrameSpec overlay(FrameSpec inline) {
            if (inline == null) {
                return this;
            }
            return new FrameSpec(
                    inline.resource != null ? inline.resource : resource,
                    inline.layout != null ? inline.layout : layout,
                    width.overlay(inline.width),
                    height.overlay(inline.height),
                    inline.aspect != null ? inline.aspect : aspect,
                    inline.navWidth != null ? inline.navWidth : navWidth,
                    inline.navShare != null ? inline.navShare : navShare,
                    padding.overlay(inline.padding),
                    surface.overlay(inline.surface),
                    inline.layers.isEmpty() ? layers : inline.layers,
                    chrome.overlay(inline.chrome),
                    inline.renderer != null ? inline.renderer : renderer);
        }

        public String signature() {
            return "frame|r=" + resource + "|l=" + layout + "|w=" + width.signature() + "|h=" + height.signature()
                    + "|a=" + aspect + "|nw=" + navWidth + "|ns=" + navShare + "|p=" + padding.signature()
                    + "|s=" + surface.signature() + "|c=" + chrome.signature() + "|rd=" + renderer
                    + "|L=" + layers.stream().map(LayerSpec::signature).reduce("", (a, b) -> a + ";" + b);
        }
    }
}
