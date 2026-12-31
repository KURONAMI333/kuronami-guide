package com.kuronami.guide.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java rules for codex entry appearance (B-3 {@code unknown_*} / {@code stamp} / {@code stamps}) and horizontal
 * scroll-strip navigation geometry (B-4 {@code mode: "strip"}). No Minecraft runtime imports so JUnit tests exercise
 * every edge case directly.
 */
public final class EntryCodex {

    private static final Pattern RESOURCE_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Set<String> POSITIONS = Set.of("top_right", "top_left", "bottom_right", "bottom_left");

    /** One conditional stamp attached to an entry ({@code stamp} or an element of {@code stamps}). */
    public record StampSpec(String texture, String when, String position, int size, int pageSize) {
        public StampSpec {
            texture = texture == null ? "" : texture.strip();
            when = when == null || when.isBlank() ? "reached:self" : when.strip();
            String pos = position == null ? "top_right" : position.strip().toLowerCase(Locale.ROOT);
            position = POSITIONS.contains(pos) ? pos : "top_right";
            if (size <= 0) {
                size = 10;
            }
            size = Math.max(6, Math.min(24, size));
            if (pageSize < 0) {
                pageSize = 28;
            } else if (pageSize > 0) {
                pageSize = Math.max(12, Math.min(64, pageSize));
            }
        }
    }

    /** Horizontal scroll-strip layout metrics for Canvas {@code nav} {@code mode: "strip"}. */
    public record StripMetrics(int cardW, int cardH, int gap, int arrowW, int trackX, int trackW,
                               int totalW, int maxScroll) {
        public int cardX(int index, int scroll) {
            return trackX + index * (cardW + gap) - scroll;
        }

        public int clampScroll(int scroll) {
            return Math.max(0, Math.min(maxScroll, scroll));
        }

        /** Adjusts {@code currentScroll} minimally so {@code selectedIndex} sits inside the visible track. */
        public int scrollToInclude(int selectedIndex, int currentScroll) {
            int clamped = clampScroll(currentScroll);
            if (selectedIndex < 0 || trackW <= 0) {
                return clamped;
            }
            int itemStart = selectedIndex * (cardW + gap);
            int itemEnd = itemStart + cardW;
            if (itemStart < clamped) {
                return clampScroll(itemStart);
            }
            if (itemEnd > clamped + trackW) {
                return clampScroll(itemEnd - trackW);
            }
            return clamped;
        }
    }

    private EntryCodex() {
    }

    /** Parses both {@code "stamp": {...}} and {@code "stamps": [...]} from one item JSON. */
    public static List<StampSpec> parseStamps(@Nullable JsonObject itemJson) {
        if (itemJson == null) {
            return List.of();
        }
        List<StampSpec> out = new ArrayList<>();
        StampSpec single = parseStampObject(itemJson.get("stamp"));
        if (single != null) {
            out.add(single);
        }
        JsonElement arr = itemJson.get("stamps");
        if (arr != null && arr.isJsonArray()) {
            for (JsonElement elem : arr.getAsJsonArray()) {
                StampSpec parsed = parseStampObject(elem);
                if (parsed != null) {
                    out.add(parsed);
                }
            }
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    @Nullable
    private static StampSpec parseStampObject(@Nullable JsonElement elem) {
        if (elem == null || !elem.isJsonObject()) {
            return null;
        }
        JsonObject o = elem.getAsJsonObject();
        String tex = str(o, "texture");
        if (tex == null || !RESOURCE_ID.matcher(tex.strip()).matches()) {
            return null;
        }
        String when = str(o, "when");
        String pos = str(o, "position");
        int size = intOr(o, "size", 10);
        int pageSize = intOr(o, "page_size", 28);
        return new StampSpec(tex.strip(), when, pos, size, pageSize);
    }

    /**
     * Returns the last stamp whose {@code when} condition holds (later entries in {@code stamps} take precedence),
     * or null when none match.
     */
    @Nullable
    public static StampSpec activeStamp(@Nullable List<StampSpec> stamps, @Nullable String chapterId,
                                        @Nullable String nodeKey, @Nullable PageConditions.State state) {
        if (stamps == null || stamps.isEmpty() || state == null) {
            return null;
        }
        for (int i = stamps.size() - 1; i >= 0; i--) {
            StampSpec spec = stamps.get(i);
            if (spec != null && !spec.texture().isBlank()
                    && PageConditions.eval(spec.when(), chapterId, nodeKey, state)) {
                return spec;
            }
        }
        return null;
    }

    /**
     * Whether an entry's unknown placeholder ({@code unknown_icon} / {@code unknown_title}) is active right now.
     * When {@code unknownWhen} is omitted/blank and {@code hasUnknown} is true, defaults to {@code "not:reached:self"}.
     */
    public static boolean isUnknownActive(boolean hasUnknown, @Nullable String unknownWhen,
                                          @Nullable String chapterId, @Nullable String nodeKey,
                                          @Nullable PageConditions.State state) {
        if (!hasUnknown || state == null) {
            return false;
        }
        String expr = unknownWhen == null || unknownWhen.isBlank() ? "not:reached:self" : unknownWhen;
        return PageConditions.eval(expr, chapterId, nodeKey, state);
    }

    /** Computes the top-left drawing coordinates {@code [dx, dy]} for a square corner stamp inside {@code x,y,w,h}. */
    public static int[] cornerPosition(int x, int y, int w, int h, int size, @Nullable String position, int pad) {
        String pos = position == null ? "top_right" : position.strip().toLowerCase(Locale.ROOT);
        int dx = switch (pos) {
            case "top_left", "bottom_left" -> x + pad;
            default -> x + Math.max(0, w - size - pad);
        };
        int dy = switch (pos) {
            case "bottom_left", "bottom_right" -> y + Math.max(0, h - size - pad);
            default -> y + pad;
        };
        return new int[]{dx, dy};
    }

    /** Computes horizontal scroll-strip geometry for {@code count} cards inside a slot inner rectangle. */
    public static StripMetrics stripMetrics(int innerX, int innerW, int innerH, int count,
                                            int rawCardW, @Nullable Integer rawCardH, int rawGap,
                                            boolean showArrows) {
        int cardW = Math.max(28, Math.min(160, rawCardW <= 0 ? 56 : rawCardW));
        int cardH = rawCardH == null || rawCardH <= 0
                ? Math.max(20, innerH)
                : Math.max(20, Math.min(Math.max(20, innerH), rawCardH));
        int gap = Math.max(0, Math.min(32, rawGap < 0 ? 6 : rawGap));
        int arrowW = showArrows && innerW >= 48 ? 14 : 0;
        int trackX = innerX + arrowW;
        int trackW = Math.max(1, innerW - arrowW * 2);
        int totalW = count <= 0 ? 0 : count * cardW + (count - 1) * gap;
        int maxScroll = Math.max(0, totalW - trackW);
        return new StripMetrics(cardW, cardH, gap, arrowW, trackX, trackW, totalW, maxScroll);
    }

    @Nullable
    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static int intOr(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        double d = e.getAsDouble();
        return Double.isFinite(d) ? (int) Math.round(d) : fallback;
    }
}
