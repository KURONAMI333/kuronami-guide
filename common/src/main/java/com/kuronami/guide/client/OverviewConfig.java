package com.kuronami.guide.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure configuration and session-scroll state for the v3.0.0 two-tier {@code overview} pattern system
 * ({@code gallery}, {@code tree}, {@code catalog}, {@code list}). Game-independent so every resolution rule,
 * per-chapter override and scroll-restoration path is verified in plain JUnit without booting Minecraft.
 */
public final class OverviewConfig {

    private static final Map<String, Float> SAVED_SCROLL = new ConcurrentHashMap<>();

    private OverviewConfig() {
    }

    /**
     * Gallery card grid configuration:
     * <ul>
     *   <li>{@code density}: {@code compact} (4-5 cols), {@code standard} (3 cols, default), {@code showcase} (2 cols + 1-line summary)</li>
     *   <li>{@code cardStyle}: {@code parchment} (default), {@code framed}, {@code seal}, {@code blueprint}</li>
     *   <li>{@code unknownStyle}: {@code silhouette} (default), {@code seal}, {@code muted}</li>
     * </ul>
     */
    public record GallerySpec(String density, String cardStyle, String unknownStyle,
                              boolean densityExplicit, boolean cardStyleExplicit, boolean unknownStyleExplicit,
                              String galleryMode, boolean galleryModeExplicit) {

        public static final GallerySpec DEFAULT = new GallerySpec(
                "standard", "parchment", "silhouette", false, false, false, "auto", false);

        public GallerySpec(String density, String cardStyle, String unknownStyle) {
            this(density, cardStyle, unknownStyle, true, true, true, "auto", false);
        }

        public GallerySpec(String density, String cardStyle, String unknownStyle,
                           boolean densityExplicit, boolean cardStyleExplicit, boolean unknownStyleExplicit) {
            this(density, cardStyle, unknownStyle, densityExplicit, cardStyleExplicit, unknownStyleExplicit,
                    "auto", false);
        }

        public GallerySpec {
            density = normalizeDensity(density);
            cardStyle = normalizeCardStyle(cardStyle);
            unknownStyle = normalizeUnknownStyle(unknownStyle);
            galleryMode = OverviewAdaptiveLayout.normalizeGalleryMode(galleryMode);
        }

        public static String normalizeDensity(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return "standard";
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "compact" -> "compact";
                case "showcase" -> "showcase";
                default -> "standard";
            };
        }

        public static String normalizeCardStyle(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return "parchment";
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "framed" -> "framed";
                case "seal" -> "seal";
                case "blueprint" -> "blueprint";
                default -> "parchment";
            };
        }

        public static String normalizeUnknownStyle(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return "silhouette";
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "seal" -> "seal";
                case "muted" -> "muted";
                default -> "silhouette";
            };
        }

        /** Parses a {@code "gallery"} JSON object; missing or invalid keys fall back cleanly to defaults. */
        public static GallerySpec parse(@Nullable JsonElement element) {
            if (element == null || !element.isJsonObject()) {
                return DEFAULT;
            }
            JsonObject o = element.getAsJsonObject();
            String d = stringOrNull(o, "density");
            String c = stringOrNull(o, "card_style");
            if (c == null) {
                c = stringOrNull(o, "card_preset");
            }
            String u = stringOrNull(o, "unknown_style");
            if (u == null) {
                u = stringOrNull(o, "unknown_card_style");
            }
            String gm = stringOrNull(o, "gallery_mode");
            if (gm == null) {
                gm = stringOrNull(o, "card_layout");
            }
            return new GallerySpec(
                    d == null ? "standard" : d,
                    c == null ? "parchment" : c,
                    u == null ? "silhouette" : u,
                    d != null, c != null, u != null,
                    gm == null ? "auto" : gm, gm != null);
        }

        /** Overlays a chapter-level override on top of this book-level spec, keeping unset fields inherited. */
        public GallerySpec overlay(@Nullable GallerySpec chapterOverride) {
            if (chapterOverride == null) {
                return this;
            }
            return new GallerySpec(
                    chapterOverride.densityExplicit ? chapterOverride.density : density,
                    chapterOverride.cardStyleExplicit ? chapterOverride.cardStyle : cardStyle,
                    chapterOverride.unknownStyleExplicit ? chapterOverride.unknownStyle : unknownStyle,
                    densityExplicit || chapterOverride.densityExplicit,
                    cardStyleExplicit || chapterOverride.cardStyleExplicit,
                    unknownStyleExplicit || chapterOverride.unknownStyleExplicit,
                    chapterOverride.galleryModeExplicit ? chapterOverride.galleryMode : galleryMode,
                    galleryModeExplicit || chapterOverride.galleryModeExplicit);
        }
    }

    /**
     * Normalises an {@code overview} value to {@code gallery}, {@code tree}, {@code catalog} or {@code list}.
     * Returns {@code null} when unset or blank so callers can fall back to book/legacy defaults.
     */
    @Nullable
    public static String normalizeOverview(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "gallery" -> "gallery";
            case "tree", "book_tree" -> "tree";
            case "catalog" -> "catalog";
            case "list", "spread", "index" -> "list";
            default -> null;
        };
    }

    /**
     * Parses an {@code "overview"} element that may be either a plain string ({@code "gallery"}) or an object
     * carrying {@code "mode"} / {@code "style"} (plus optional nested gallery options).
     */
    @Nullable
    public static String parseOverviewMode(@Nullable JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return normalizeOverview(element.getAsString());
        }
        if (element.isJsonObject()) {
            JsonObject o = element.getAsJsonObject();
            String mode = stringOrNull(o, "mode");
            if (mode == null) {
                mode = stringOrNull(o, "style");
            }
            return normalizeOverview(mode);
        }
        return null;
    }

    /** Parses gallery overrides from either a dedicated {@code "gallery"} object or inside an {@code "overview"} object. */
    @Nullable
    public static GallerySpec parseGalleryFrom(@Nullable JsonObject holder) {
        if (holder == null) {
            return null;
        }
        if (holder.has("gallery") && holder.get("gallery").isJsonObject()) {
            return GallerySpec.parse(holder.get("gallery"));
        }
        if (holder.has("overview") && holder.get("overview").isJsonObject()) {
            JsonObject ov = holder.getAsJsonObject("overview");
            if (ov.has("gallery") && ov.get("gallery").isJsonObject()) {
                return GallerySpec.parse(ov.get("gallery"));
            }
            if (ov.has("density") || ov.has("card_style") || ov.has("card_preset")
                    || ov.has("unknown_style") || ov.has("unknown_card_style")
                    || ov.has("gallery_mode") || ov.has("card_layout")) {
                return GallerySpec.parse(ov);
            }
        }
        return null;
    }

    /**
     * Resolves the effective overview pattern for a chapter:
     * <ol>
     *   <li>Explicit chapter {@code overview} wins (allowing mixed {@code tree}/{@code gallery}/{@code catalog} in one book).</li>
     *   <li>Explicit book {@code overview} wins next.</li>
     *   <li>Scroll shells default to {@code gallery} when no overview was named.</li>
     *   <li>Legacy {@code index_layout} maps cleanly ({@code book_tree} -&gt; {@code tree}, {@code spread}/{@code index} -&gt; {@code list}).</li>
     * </ol>
     */
    public static String resolveChapterOverview(@Nullable String chapterOverview, @Nullable String bookOverview,
                                                @Nullable String legacyIndexLayout, @Nullable String shellStyle) {
        String ch = normalizeOverview(chapterOverview);
        if (ch != null) {
            return ch;
        }
        String bk = normalizeOverview(bookOverview);
        if (bk != null) {
            return bk;
        }
        if ("scroll".equalsIgnoreCase(shellStyle)) {
            return "gallery";
        }
        String legacy = normalizeOverview(legacyIndexLayout);
        return legacy != null ? legacy : "list";
    }

    /** Remembers the scroll offset (or page index) of an overview so returning from a detail page restores position. */
    public static void rememberScroll(@Nullable String bookId, @Nullable String chapterId, float scroll) {
        String key = scrollKey(bookId, chapterId);
        if (key != null) {
            SAVED_SCROLL.put(key, Math.max(0f, scroll));
        }
    }

    /** Last saved scroll offset for {@code (bookId, chapterId)}, or {@code 0f} when none was saved yet. */
    public static float rememberedScroll(@Nullable String bookId, @Nullable String chapterId) {
        String key = scrollKey(bookId, chapterId);
        if (key == null) {
            return 0f;
        }
        return SAVED_SCROLL.getOrDefault(key, 0f);
    }

    /** Clears remembered overview scroll positions (called on client logout / model reset). */
    public static void clearHistory() {
        SAVED_SCROLL.clear();
    }

    @Nullable
    private static String scrollKey(@Nullable String bookId, @Nullable String chapterId) {
        if (bookId == null || bookId.isBlank()) {
            return null;
        }
        return bookId + "|" + (chapterId == null ? "" : chapterId);
    }

    @Nullable
    private static String stringOrNull(JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive() || !o.get(key).getAsJsonPrimitive().isString()) {
            return null;
        }
        String v = o.get(key).getAsString().trim();
        return v.isEmpty() ? null : v;
    }
}
