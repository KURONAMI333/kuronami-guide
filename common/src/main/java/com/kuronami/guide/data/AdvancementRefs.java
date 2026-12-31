package com.kuronami.guide.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects every Minecraft advancement id referenced by guide pages, item metadata and book shells so the server can
 * evaluate only those ids and ship the satisfied subset in {@code guide_advancements}. Plain Java, no game imports.
 */
public final class AdvancementRefs {

    private static final Pattern RESOURCE_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    /** Matches {@code advancement:<ns:path>} inside condition expressions, even behind {@code not:}. */
    private static final Pattern ADV_TOKEN = Pattern.compile(
            "(?:^|[\\s&|!:\"'(=])advancement:([a-z0-9_.-]+:[a-z0-9_./-]+)");
    /** Matches {@code when="..."} or {@code when='...'} on inline tokens such as {@code {button:...}}. */
    private static final Pattern INLINE_WHEN = Pattern.compile("\\bwhen\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s}]+))");

    private AdvancementRefs() {
    }

    /** Extracts every {@code advancement:<ns:path>} id from one {@code PageConditions} expression. */
    public static Set<String> extractFromExpression(@Nullable String expression) {
        if (expression == null || expression.isBlank()) {
            return Set.of();
        }
        Set<String> out = new LinkedHashSet<>();
        extractExprInto(expression, out);
        return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
    }

    /** Extracts every {@code advancement:<ns:path>} id from page prose ({@code :::if} lines and {@code when=...}). */
    public static Set<String> extractFromText(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> out = new LinkedHashSet<>();
        extractTextInto(text, out);
        return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
    }

    /** Collects every advancement id referenced anywhere in {@code data}. */
    public static Set<String> collectAll(@Nullable GuideData data) {
        if (data == null) {
            return Set.of();
        }
        Set<String> out = new LinkedHashSet<>();
        if (data.items() != null) {
            for (Item item : data.items().values()) {
                if (item == null || item.raw() == null) {
                    continue;
                }
                collectFromItemRaw(item.raw(), out);
            }
        }
        if (data.books() != null) {
            for (Book book : data.books().values()) {
                if (book == null) {
                    continue;
                }
                collectFromBook(book, out);
            }
        }
        return out.isEmpty() ? Set.of() : Collections.unmodifiableSet(out);
    }

    private static void collectFromItemRaw(JsonObject raw, Set<String> out) {
        collectTextElement(raw.get("description"), out);
        collectTextElement(raw.get("subtitle"), out);
        extractExprInto(str(raw, "unknown_when"), out);
        collectStampElement(raw.get("stamp"), out);
        JsonElement stamps = raw.get("stamps");
        if (stamps != null && stamps.isJsonArray()) {
            for (JsonElement elem : stamps.getAsJsonArray()) {
                collectStampElement(elem, out);
            }
        }
        JsonElement stages = raw.get("stages");
        if (stages != null && stages.isJsonArray()) {
            for (JsonElement stage : stages.getAsJsonArray()) {
                if (stage != null && stage.isJsonObject()) {
                    collectTextElement(stage.getAsJsonObject().get("description"), out);
                }
            }
        }
    }

    private static void collectFromBook(Book book, Set<String> out) {
        collectSyncArray(book.raw(), out);
        collectSyncArray(book.settings(), out);
        collectFrameSlots(book.raw(), out);
        collectFrameSlots(book.settings(), out);
    }

    private static void collectSyncArray(@Nullable JsonObject obj, Set<String> out) {
        if (obj == null) {
            return;
        }
        JsonElement arr = obj.get("sync_advancements");
        if (arr == null || !arr.isJsonArray()) {
            return;
        }
        for (JsonElement elem : arr.getAsJsonArray()) {
            if (elem != null && elem.isJsonPrimitive() && elem.getAsJsonPrimitive().isString()) {
                String id = elem.getAsString().strip();
                if (RESOURCE_ID.matcher(id).matches()) {
                    out.add(id);
                }
            }
        }
    }

    private static void collectFrameSlots(@Nullable JsonObject obj, Set<String> out) {
        if (obj == null) {
            return;
        }
        JsonElement frame = obj.get("frame");
        if (frame == null || !frame.isJsonObject()) {
            return;
        }
        JsonElement slots = frame.getAsJsonObject().get("slots");
        if (slots == null || !slots.isJsonArray()) {
            return;
        }
        for (JsonElement slot : slots.getAsJsonArray()) {
            if (slot != null && slot.isJsonObject()) {
                extractExprInto(str(slot.getAsJsonObject(), "when"), out);
            }
        }
    }

    private static void collectStampElement(@Nullable JsonElement elem, Set<String> out) {
        if (elem != null && elem.isJsonObject()) {
            extractExprInto(str(elem.getAsJsonObject(), "when"), out);
        }
    }

    private static void collectTextElement(@Nullable JsonElement elem, Set<String> out) {
        if (elem == null || elem.isJsonNull()) {
            return;
        }
        if (elem.isJsonPrimitive() && elem.getAsJsonPrimitive().isString()) {
            extractTextInto(elem.getAsString(), out);
        } else if (elem.isJsonArray()) {
            for (JsonElement line : elem.getAsJsonArray()) {
                collectTextElement(line, out);
            }
        }
    }

    private static void extractTextInto(@Nullable String text, Set<String> out) {
        if (text == null || text.isBlank() || !text.contains("advancement:")) {
            return;
        }
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.strip();
            if (trimmed.startsWith(":::if ") || trimmed.startsWith(":::if\t")) {
                extractExprInto(trimmed.substring(":::if".length()), out);
            } else if (trimmed.contains("when=") && trimmed.contains("advancement:")) {
                Matcher m = INLINE_WHEN.matcher(trimmed);
                while (m.find()) {
                    String expr = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
                    extractExprInto(expr, out);
                }
            }
        }
    }

    private static void extractExprInto(@Nullable String expr, Set<String> out) {
        if (expr == null || expr.isBlank() || !expr.contains("advancement:")) {
            return;
        }
        Matcher m = ADV_TOKEN.matcher(expr);
        while (m.find()) {
            String id = m.group(1);
            if (id != null && !id.isEmpty()) {
                out.add(id);
            }
        }
    }

    @Nullable
    private static String str(@Nullable JsonObject o, String key) {
        if (o == null || !o.has(key)) {
            return null;
        }
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
