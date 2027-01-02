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
 * A book's own vessel: the palette, backdrop, sounds, frame and screen it asks for, read from its {@code book.json}
 * (top level and inside {@code settings} alike). Everything here is optional; a book that writes none of it reads
 * as {@link #EMPTY} and keeps the screens exactly as they were. Parsing never throws: a value of the wrong type
 * or out of range is ignored and the safe default stays.
 * <p>
 * External resources ({@code "palette": "mymod:guide/palette.json"}, {@code "frame": "mymod:guide/frame.json"})
 * are read through the client {@link ResourceManager} by {@link #resolved(ResourceManager)}, with inline values
 * winning over the file. The read is cached for one resource reload; {@link #onResourceReload()} drops it.
 */
public record BookShell(PaletteSpec palette, BackdropSpec backdrop, SoundSpec sounds, FrameSpec frame,
                        @Nullable String screen, StyleSpec styleSpec) {

    /** The most layers one frame may stack. */
    public static final int MAX_LAYERS = 16;

    /** The most slots one canvas frame may place. */
    public static final int MAX_SLOTS = 32;

    public static final BookShell EMPTY = new BookShell(PaletteSpec.EMPTY, BackdropSpec.EMPTY,
            SoundSpec.EMPTY, FrameSpec.EMPTY, null, StyleSpec.EMPTY);

    /** A vessel written before books could name their own screen. */
    public BookShell(PaletteSpec palette, BackdropSpec backdrop, SoundSpec sounds, FrameSpec frame) {
        this(palette, backdrop, sounds, frame, null, StyleSpec.EMPTY);
    }

    /** A vessel written before v3.0.0 shell style / atmosphere / stamp animation options existed. */
    public BookShell(PaletteSpec palette, BackdropSpec backdrop, SoundSpec sounds, FrameSpec frame,
                     @Nullable String screen) {
        this(palette, backdrop, sounds, frame, screen, StyleSpec.EMPTY);
    }

    /** One reload's worth of external JSON, by resource id. */
    private static final Map<String, Optional<JsonObject>> RESOURCE_CACHE = new LinkedHashMap<>();

    public BookShell {
        palette = palette == null ? PaletteSpec.EMPTY : palette;
        backdrop = backdrop == null ? BackdropSpec.EMPTY : backdrop;
        sounds = sounds == null ? SoundSpec.EMPTY : sounds;
        frame = frame == null ? FrameSpec.EMPTY : frame;
        screen = resourceId(screen);
        styleSpec = styleSpec == null ? StyleSpec.EMPTY : styleSpec;
    }

    /** Reads every vessel key from a book's settings object; a missing or malformed entry falls back to a default. */
    public static BookShell fromJson(@Nullable JsonObject bookSettings) {
        if (bookSettings == null) {
            return EMPTY;
        }
        JsonObject settings = obj(bookSettings, "settings");
        JsonObject treeObj = obj(bookSettings, "tree");
        if (treeObj == null && settings != null) {
            treeObj = obj(settings, "tree");
        }
        String treeCardMode = treeObj != null ? str(treeObj, "card_mode") : null;
        StyleSpec style = StyleSpec.parse(pick(bookSettings, settings, "shell"), treeCardMode);
        SoundSpec sound = SoundSpec.parse(pick(bookSettings, settings, "sounds"),
                str(pick(bookSettings, settings, "open_sound")),
                str(pick(bookSettings, settings, "flip_sound")),
                style.stampSound());
        return new BookShell(
                PaletteSpec.parse(pick(bookSettings, settings, "palette")),
                BackdropSpec.parse(pick(bookSettings, settings, "backdrop")),
                sound,
                FrameSpec.parse(pick(bookSettings, settings, "frame")),
                str(pick(bookSettings, settings, "screen")),
                style);
    }

    /** Normalized shell style ({@code book}, {@code scroll}, {@code board}, {@code sidebar} or {@code canvas}). */
    public String style() {
        return styleSpec.style();
    }

    /** Normalized ambient particle preset ({@code none}, {@code petals}, {@code embers}, {@code dust} or {@code stars}). */
    public String atmosphere() {
        return styleSpec.atmosphere();
    }

    /** Normalized chapter navigation mode ({@code auto}, {@code top_tabs}, {@code drawer}, or {@code ribbon}). */
    public String chapterNav() {
        return styleSpec.chapterNav();
    }

    /** Normalized scroll detail layout mode ({@code auto}, {@code two_column}, or {@code single}). */
    public String detailLayout() {
        return styleSpec.detailLayout();
    }

    /** Normalized {@code book_tree} card mode ({@code auto}, {@code cards}, or {@code nodes}). */
    public String treeCardMode() {
        return styleSpec.treeCardMode();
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
        return new BookShell(palette.resolvedFrom(reader), backdrop, sounds, frame.resolvedFrom(reader), screen,
                styleSpec);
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
                + "|" + frame.signature() + "|sc=" + screen + "|" + styleSpec.signature());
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

    /**
     * Book shell style, scroll surface overrides, background atmosphere preset and stamp slam options read from
     * {@code "shell": { ... }} (or a plain style string {@code "shell": "scroll"}).
     */
    public record StyleSpec(String style, @Nullable String scrollTexture, @Nullable String rodTexture,
                            @Nullable String bandTexture, String atmosphere, boolean stampAnim,
                            @Nullable String stampSound, String chapterNav, String detailLayout,
                            String treeCardMode) {

        private static final Set<String> STYLES = Set.of("book", "scroll", "board", "sidebar", "canvas");

        public static final StyleSpec EMPTY = new StyleSpec("book", null, null, null, "none", true, null, "auto", "auto", "auto");

        /** Compatibility constructor before {@code shell.chapter_nav}, {@code shell.detail_layout}, and {@code tree.card_mode} existed. */
        public StyleSpec(String style, @Nullable String scrollTexture, @Nullable String rodTexture,
                         @Nullable String bandTexture, String atmosphere, boolean stampAnim,
                         @Nullable String stampSound) {
            this(style, scrollTexture, rodTexture, bandTexture, atmosphere, stampAnim, stampSound, "auto", "auto", "auto");
        }

        /** Compatibility constructor before {@code shell.detail_layout} and {@code tree.card_mode} existed. */
        public StyleSpec(String style, @Nullable String scrollTexture, @Nullable String rodTexture,
                         @Nullable String bandTexture, String atmosphere, boolean stampAnim,
                         @Nullable String stampSound, String chapterNav) {
            this(style, scrollTexture, rodTexture, bandTexture, atmosphere, stampAnim, stampSound, chapterNav, "auto", "auto");
        }

        /** Compatibility constructor before {@code tree.card_mode} existed. */
        public StyleSpec(String style, @Nullable String scrollTexture, @Nullable String rodTexture,
                         @Nullable String bandTexture, String atmosphere, boolean stampAnim,
                         @Nullable String stampSound, String chapterNav, String detailLayout) {
            this(style, scrollTexture, rodTexture, bandTexture, atmosphere, stampAnim, stampSound, chapterNav, detailLayout, "auto");
        }

        public StyleSpec {
            String s = style == null ? "book" : style.trim().toLowerCase(java.util.Locale.ROOT);
            style = STYLES.contains(s) ? s : "book";
            scrollTexture = trimmed(scrollTexture);
            rodTexture = trimmed(rodTexture);
            bandTexture = trimmed(bandTexture);
            atmosphere = GuideAtmosphere.normalize(atmosphere);
            stampSound = trimmed(stampSound);
            chapterNav = BookNavLayout.normalizeChapterNav(chapterNav);
            detailLayout = WideDetailLayout.normalizeDetailLayout(detailLayout);
            treeCardMode = BookFlowCardLayout.normalizeCardMode(treeCardMode);
        }

        @Nullable
        private static String trimmed(@Nullable String s) {
            return s == null || s.isBlank() ? null : s.trim();
        }

        static StyleSpec parse(@Nullable JsonElement e) {
            return parse(e, null);
        }

        static StyleSpec parse(@Nullable JsonElement e, @Nullable String treeCardMode) {
            if (e == null || e.isJsonNull()) {
                return treeCardMode == null ? EMPTY
                        : new StyleSpec("book", null, null, null, "none", true, null, "auto", "auto", treeCardMode);
            }
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                return new StyleSpec(e.getAsString(), null, null, null, "none", true, null, "auto", "auto", treeCardMode);
            }
            if (!e.isJsonObject()) {
                return treeCardMode == null ? EMPTY
                        : new StyleSpec("book", null, null, null, "none", true, null, "auto", "auto", treeCardMode);
            }
            JsonObject o = e.getAsJsonObject();
            Boolean anim = bool(o, "stamp_anim");
            String mode = treeCardMode != null ? treeCardMode : str(o, "tree_card_mode");
            return new StyleSpec(
                    str(o, "style"),
                    str(o, "scroll_texture"),
                    str(o, "rod_texture"),
                    str(o, "band_texture"),
                    str(o, "atmosphere"),
                    anim == null || anim,
                    str(o, "stamp_sound"),
                    str(o, "chapter_nav"),
                    str(o, "detail_layout"),
                    mode);
        }

        public String signature() {
            return digest("style|st=" + style + "|sc=" + scrollTexture + "|rd=" + rodTexture
                    + "|bd=" + bandTexture + "|at=" + atmosphere + "|sa=" + stampAnim + "|ss=" + stampSound
                    + "|cn=" + chapterNav + "|dl=" + detailLayout + "|tc=" + treeCardMode);
        }
    }

    // ------------------------------------------------------------------ sounds

    /** The book's own sounds; the old top-level {@code open_sound}/{@code flip_sound} fold in, {@code sounds.*} winning. */
    public record SoundSpec(@Nullable String open, @Nullable String close, @Nullable String flip,
                            @Nullable String click, @Nullable String stamp) {

        public static final SoundSpec EMPTY = new SoundSpec(null, null, null, null, null);

        public SoundSpec(@Nullable String open, @Nullable String close, @Nullable String flip, @Nullable String click) {
            this(open, close, flip, click, null);
        }

        static SoundSpec parse(@Nullable JsonElement e, @Nullable String legacyOpen, @Nullable String legacyFlip) {
            return parse(e, legacyOpen, legacyFlip, null);
        }

        static SoundSpec parse(@Nullable JsonElement e, @Nullable String legacyOpen, @Nullable String legacyFlip,
                               @Nullable String shellStamp) {
            JsonObject o = e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
            String open = nonBlank(str(o, "open"));
            String flip = nonBlank(str(o, "flip"));
            String stamp = nonBlank(str(o, "stamp"));
            return new SoundSpec(
                    open != null ? open : nonBlank(legacyOpen),
                    nonBlank(str(o, "close")),
                    flip != null ? flip : nonBlank(legacyFlip),
                    nonBlank(str(o, "click")),
                    stamp != null ? stamp : nonBlank(shellStamp));
        }

        @Nullable
        private static String nonBlank(@Nullable String s) {
            return s == null || s.isBlank() ? null : s.trim();
        }

        public String signature() {
            return digest("sounds|o=" + open + "|c=" + close + "|f=" + flip + "|k=" + click + "|st=" + stamp);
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
     * What the frame is drawn with: a flat fill, a nine-slice, a sheet stretched/tiled as a whole, or four corner
     * brackets ({@code "brackets"}: {@code corner} is the bracket length, {@code fill} the optional wash inside and
     * {@code edge} the bracket line). {@code corner} is null when nobody wrote one (the drawing then uses its
     * default), so an inline surface can tell "unset" apart from an explicit {@code corner: 8}.
     */
    public record SurfaceSpec(String kind, @Nullable String texture, @Nullable Integer corner, @Nullable String tint,
                              @Nullable String fill, @Nullable String edge) {

        private static final Set<String> KINDS = Set.of("solid", "nine_slice", "spread_sheet", "stretch", "none",
                "brackets");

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
                             @Nullable Boolean backButton, @Nullable Boolean breadcrumb,
                             @Nullable Boolean treeButton, @Nullable Boolean settingsButton,
                             @Nullable Boolean viewerButtons) {

        public static final ChromeSpec EMPTY = new ChromeSpec(null, null, null, null, null, null, null, null,
                null, null, null, null);

        /** The form before the header pieces were named: every piece keeps its layout's default. */
        public ChromeSpec(@Nullable Boolean bookmarks, @Nullable Boolean pageNumbers,
                          @Nullable Boolean arrows, @Nullable Boolean header, @Nullable Boolean search,
                          @Nullable Boolean sizeToggle, @Nullable Boolean libraryButton,
                          @Nullable Boolean backButton) {
            this(bookmarks, pageNumbers, arrows, header, search, sizeToggle, libraryButton, backButton,
                    null, null, null, null);
        }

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
                    bool(o, "back_button") != null ? bool(o, "back_button") : bool(o, "backButton"),
                    bool(o, "breadcrumb"),
                    bool(o, "tree_button") != null ? bool(o, "tree_button") : bool(o, "treeButton"),
                    bool(o, "settings_button") != null ? bool(o, "settings_button") : bool(o, "settingsButton"),
                    bool(o, "viewer_buttons") != null ? bool(o, "viewer_buttons") : bool(o, "viewerButtons"));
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
                    inline.backButton != null ? inline.backButton : backButton,
                    inline.breadcrumb != null ? inline.breadcrumb : breadcrumb,
                    inline.treeButton != null ? inline.treeButton : treeButton,
                    inline.settingsButton != null ? inline.settingsButton : settingsButton,
                    inline.viewerButtons != null ? inline.viewerButtons : viewerButtons);
        }

        public String signature() {
            return bookmarks + "/" + pageNumbers + "/" + arrows + "/" + header + "/" + search + "/"
                    + sizeToggle + "/" + libraryButton + "/" + backButton + "/" + breadcrumb + "/"
                    + treeButton + "/" + settingsButton + "/" + viewerButtons;
        }
    }

    // ------------------------------------------------------------------ canvas slots

    /**
     * One length on a canvas: {@code relative} is a ratio of the parent's size, otherwise it is GUI pixels. JSON may
     * write either form: {@code 0.5} and {@code "50%"} are the same ratio, {@code 16} and {@code "16px"} the same
     * pixels. A bare number above 1 is pixels, so {@code {"x": 16}} means 16px and {@code {"x": 0.04}} a 4% inset.
     * Zero is zero in both forms.
     */
    public record Coord(float value, boolean relative) {

        public static final Coord ZERO = new Coord(0f, false);

        public Coord {
            value = Float.isFinite(value) && value > 0f ? value : 0f;
            relative = relative && value > 0f;
        }

        /** The length in pixels against a parent of {@code parent} pixels. */
        public float resolve(float parent) {
            return relative ? value * Math.max(0f, parent) : value;
        }

        /** Reads a coordinate; null when the value is not a non-negative number, percentage or pixel length. */
        @Nullable
        static Coord parse(@Nullable JsonElement e) {
            if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
                return null;
            }
            if (e.getAsJsonPrimitive().isNumber()) {
                return ofNumber(e.getAsDouble());
            }
            if (e.getAsJsonPrimitive().isString()) {
                return ofText(e.getAsString());
            }
            return null;
        }

        @Nullable
        private static Coord ofNumber(double n) {
            if (!Double.isFinite(n) || n < 0) {
                return null;
            }
            if (n == 0) {
                return ZERO;
            }
            return n <= 1.0 ? new Coord((float) n, true) : new Coord((float) n, false);
        }

        @Nullable
        private static Coord ofText(@Nullable String text) {
            String s = text == null ? "" : text.trim().toLowerCase(java.util.Locale.ROOT);
            if (s.isEmpty()) {
                return null;
            }
            try {
                if (s.endsWith("%")) {
                    double percent = Double.parseDouble(s.substring(0, s.length() - 1).trim());
                    if (!Double.isFinite(percent) || percent < 0) {
                        return null;
                    }
                    return percent == 0 ? ZERO : new Coord((float) Math.min(1.0, percent / 100.0), true);
                }
                if (s.endsWith("px")) {
                    return ofNumber(Double.parseDouble(s.substring(0, s.length() - 2).trim()));
                }
                return ofNumber(Double.parseDouble(s));
            } catch (NumberFormatException ex) {
                return null;
            }
        }

        public String signature() {
            return value + (relative ? "r" : "p");
        }
    }

    /**
     * One place on a canvas frame: what it holds ({@code kind}), where ({@code x}/{@code y}/{@code w}/{@code h},
     * anchored to the frame or the whole screen), how it is backed ({@code surface}) and padded, and the options of
     * its kind ({@code exclude}, {@code mode}, {@code index}, {@code target}, {@code buttons}, {@code props}).
     * Every option is optional; a slot with no size draws nothing.
     */
    public record SlotSpec(@Nullable String id, String kind, Coord x, Coord y, Coord w, Coord h,
                           String anchor, SurfaceSpec surface, PaddingSpec padding,
                           List<String> exclude, @Nullable String mode, int index,
                           @Nullable String target, List<String> buttons, Map<String, String> props,
                           @Nullable String when) {

        public static final Set<String> KINDS = Set.of("body", "scene", "recipe", "title", "nav", "tasks",
                "related", "search", "controls", "image", "text", "part", "entity", "model_view");

        /** The form before conditional {@code when} expressions existed on canvas slots. */
        public SlotSpec(@Nullable String id, String kind, Coord x, Coord y, Coord w, Coord h,
                        String anchor, SurfaceSpec surface, PaddingSpec padding,
                        List<String> exclude, @Nullable String mode, int index,
                        @Nullable String target, List<String> buttons, Map<String, String> props) {
            this(id, kind, x, y, w, h, anchor, surface, padding, exclude, mode, index, target, buttons, props, null);
        }

        public static final Set<String> BUTTONS = Set.of("back", "library", "search", "close", "prev", "next",
                "tree");

        private static final Set<String> ANCHORS = Set.of("frame", "screen");
        private static final int MAX_EXCLUDE = 16;
        private static final int MAX_BUTTONS = 8;
        private static final int MAX_PROPS = 32;
        private static final int MAX_PROP_VALUE = 256;

        public SlotSpec {
            id = id == null || id.isBlank() ? null : id.trim();
            kind = kind == null || !KINDS.contains(kind) ? "body" : kind;
            x = x == null ? Coord.ZERO : x;
            y = y == null ? Coord.ZERO : y;
            w = w == null ? Coord.ZERO : w;
            h = h == null ? Coord.ZERO : h;
            anchor = anchor == null || !ANCHORS.contains(anchor) ? "frame" : anchor;
            surface = surface == null ? SurfaceSpec.EMPTY : surface;
            padding = padding == null ? PaddingSpec.EMPTY : padding;
            exclude = cleanList(exclude, MAX_EXCLUDE, Integer.MAX_VALUE);
            mode = mode == null || mode.isBlank() ? null : mode.trim();
            index = Math.max(0, Math.min(1024, index));
            target = target == null || target.isBlank() ? null : target.trim();
            buttons = cleanList(buttons, MAX_BUTTONS, Integer.MAX_VALUE).stream()
                    .filter(BUTTONS::contains).toList();
            Map<String, String> safe = new LinkedHashMap<>();
            if (props != null) {
                for (Map.Entry<String, String> e : props.entrySet()) {
                    if (safe.size() >= MAX_PROPS) {
                        break;
                    }
                    String key = e.getKey() == null ? "" : e.getKey().trim();
                    if (key.isEmpty() || e.getValue() == null) {
                        continue;
                    }
                    String value = e.getValue();
                    safe.put(key, value.length() > MAX_PROP_VALUE ? value.substring(0, MAX_PROP_VALUE) : value);
                }
            }
            props = Collections.unmodifiableMap(safe);
            if (when == null || when.isBlank()) {
                when = null;
            } else {
                String trimmedWhen = when.trim();
                when = trimmedWhen.length() > MAX_PROP_VALUE ? trimmedWhen.substring(0, MAX_PROP_VALUE) : trimmedWhen;
            }
        }

        private static List<String> cleanList(@Nullable List<String> values, int max, int maxLength) {
            if (values == null || values.isEmpty()) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (String value : values) {
                if (out.size() >= max) {
                    break;
                }
                if (value == null || value.isBlank()) {
                    continue;
                }
                String v = value.trim();
                out.add(v.length() > maxLength ? v.substring(0, maxLength) : v);
            }
            return List.copyOf(out);
        }

        /** Reads one slot; null when the entry is not an object or names an unknown kind. */
        @Nullable
        static SlotSpec parse(@Nullable JsonElement e) {
            if (e == null || !e.isJsonObject()) {
                return null;
            }
            JsonObject o = e.getAsJsonObject();
            String kind = str(o, "kind");
            kind = kind == null ? "body" : kind.trim().toLowerCase(java.util.Locale.ROOT);
            if (!KINDS.contains(kind)) {
                return null;
            }
            List<String> exclude = new ArrayList<>();
            JsonElement excludeJson = o.get("exclude");
            if (excludeJson != null && excludeJson.isJsonArray()) {
                for (JsonElement item : excludeJson.getAsJsonArray()) {
                    if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                        exclude.add(item.getAsString());
                    }
                }
            }
            List<String> buttons = new ArrayList<>();
            JsonElement buttonsJson = o.get("buttons");
            if (buttonsJson != null && buttonsJson.isJsonArray()) {
                for (JsonElement item : buttonsJson.getAsJsonArray()) {
                    if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                        buttons.add(item.getAsString());
                    }
                }
            }
            Map<String, String> props = new LinkedHashMap<>();
            JsonElement propsJson = o.get("props");
            if (propsJson != null && propsJson.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : propsJson.getAsJsonObject().entrySet()) {
                    JsonElement value = entry.getValue();
                    if (value != null && value.isJsonPrimitive()) {
                        props.put(entry.getKey(), value.getAsString());
                    }
                }
            }
            Integer index = integer(o, "index");
            return new SlotSpec(
                    str(o, "id"),
                    kind,
                    coordOr(o, "x"),
                    coordOr(o, "y"),
                    coordOr(o, "w"),
                    coordOr(o, "h"),
                    str(o, "anchor"),
                    SurfaceSpec.parse(o.get("surface")),
                    PaddingSpec.parse(o.get("padding")),
                    exclude,
                    str(o, "mode"),
                    index == null ? 0 : index,
                    str(o, "target"),
                    buttons,
                    props,
                    str(o, "when"));
        }

        private static Coord coordOr(JsonObject o, String key) {
            Coord c = Coord.parse(o.get(key));
            return c == null ? Coord.ZERO : c;
        }

        /** The slot's rectangle inside {@code parent} (frame or screen), clamped to its bounds. */
        public int[] rect(int parentX, int parentY, int parentW, int parentH) {
            int px = parentX + Math.round(x.resolve(parentW));
            int py = parentY + Math.round(y.resolve(parentH));
            int pw = Math.round(w.resolve(parentW));
            int ph = Math.round(h.resolve(parentH));
            return new int[] {px, py, Math.max(0, pw), Math.max(0, ph)};
        }

        public String signature() {
            return (id == null ? "" : id) + "/" + kind + "/" + x.signature() + "," + y.signature() + ","
                    + w.signature() + "," + h.signature() + "/" + anchor + "/" + surface.signature()
                    + "/" + padding.signature() + "/" + exclude + "/" + mode + "/" + index + "/" + target
                    + "/" + buttons + "/" + new TreeMap<>(props) + "/w=" + (when == null ? "" : when);
        }
    }

    /**
     * The book's frame: its layout, its size on screen, its surface and stacked layers, which chrome it keeps,
     * which renderer draws it, and (for {@code "canvas"}) the slots placed on it. A field left unset follows the
     * screen's existing default.
     */
    public record FrameSpec(@Nullable String resource, @Nullable String layout, SizeSpec width, SizeSpec height,
                            @Nullable Float aspect, @Nullable Integer navWidth, @Nullable Float navShare,
                            PaddingSpec padding, SurfaceSpec surface, List<LayerSpec> layers, ChromeSpec chrome,
                            @Nullable String renderer, List<SlotSpec> slots) {

        private static final Set<String> LAYOUTS = Set.of("single", "column", "spread", "split", "canvas");

        public static final FrameSpec EMPTY = new FrameSpec(null, null, SizeSpec.EMPTY, SizeSpec.EMPTY, null,
                null, null, PaddingSpec.EMPTY, SurfaceSpec.EMPTY, List.of(), ChromeSpec.EMPTY, null, List.of());

        /** A frame written before canvas slots existed. */
        public FrameSpec(@Nullable String resource, @Nullable String layout, SizeSpec width, SizeSpec height,
                         @Nullable Float aspect, @Nullable Integer navWidth, @Nullable Float navShare,
                         PaddingSpec padding, SurfaceSpec surface, List<LayerSpec> layers, ChromeSpec chrome,
                         @Nullable String renderer) {
            this(resource, layout, width, height, aspect, navWidth, navShare, padding, surface, layers, chrome,
                    renderer, List.of());
        }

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
            slots = slots == null ? List.of() : List.copyOf(slots.subList(0, Math.min(MAX_SLOTS, slots.size())));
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
            List<SlotSpec> slots = new ArrayList<>();
            JsonElement slotJson = o.get("slots");
            if (slotJson != null && slotJson.isJsonArray()) {
                for (JsonElement item : slotJson.getAsJsonArray()) {
                    SlotSpec slot = SlotSpec.parse(item);
                    if (slot != null && slots.size() < MAX_SLOTS) {
                        slots.add(slot);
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
                    str(o, "renderer"),
                    slots);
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
                    inline.renderer != null ? inline.renderer : renderer,
                    inline.slots.isEmpty() ? slots : inline.slots);
        }

        public String signature() {
            return "frame|r=" + resource + "|l=" + layout + "|w=" + width.signature() + "|h=" + height.signature()
                    + "|a=" + aspect + "|nw=" + navWidth + "|ns=" + navShare + "|p=" + padding.signature()
                    + "|s=" + surface.signature() + "|c=" + chrome.signature() + "|rd=" + renderer
                    + "|L=" + layers.stream().map(LayerSpec::signature).reduce("", (a, b) -> a + ";" + b)
                    + "|S=" + slots.stream().map(SlotSpec::signature).reduce("", (a, b) -> a + ";" + b);
        }
    }
}
