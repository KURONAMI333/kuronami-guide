package com.kuronami.guide.data;

import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Book(String id, String namespace, String name, JsonObject icon, String order,
                   Map<String, ValueDecl> values, Features features, JsonObject settings,
                   List<String> chapters, boolean implicit, JsonObject raw,
                   Map<String, String> macros, String extend) {

    /** The most page macros one book may carry. */
    public static final int MAX_MACROS = 128;
    /** The longest one macro value may be. */
    public static final int MAX_MACRO_VALUE = 1024;

    /** Top-level keys that shape how a book looks; an extending book keeps them when the target wrote none. */
    private static final List<String> APPEARANCE_KEYS = List.of("theme", "accent", "palette", "backdrop",
            "sounds", "frame", "screen", "shell", "overview", "gallery", "book_texture", "filler_texture",
            "open_sound", "flip_sound", "recipe_panel", "recipe_panel_edge", "recipe_panel_texture");

    public Book {
        macros = sanitizeMacros(macros);
        extend = extend == null || extend.isBlank() ? null : extend.strip();
    }

    /** A book written before page macros existed: no macros. */
    public Book(String id, String namespace, String name, JsonObject icon, String order,
                Map<String, ValueDecl> values, Features features, JsonObject settings,
                List<String> chapters, boolean implicit, JsonObject raw) {
        this(id, namespace, name, icon, order, values, features, settings, chapters, implicit, raw, Map.of(), null);
    }

    /**
     * This book with another book's contents folded in (the {@code extend} merge): chapters dedup-append, values and
     * macros merge with the folded-in book winning per key (macros stay capped), settings merge per key, and features
     * take only the keys the folded-in book wrote explicitly. Identity (id, name, icon) stays this book's.
     */
    public Book mergedWith(Book extra) {
        java.util.List<String> mergedChapters = new java.util.ArrayList<>(chapters == null ? List.of() : chapters);
        if (extra.chapters != null) {
            for (String chapter : extra.chapters) {
                if (!mergedChapters.contains(chapter)) {
                    mergedChapters.add(chapter);
                }
            }
        }
        Map<String, ValueDecl> mergedValues = new LinkedHashMap<>(values == null ? Map.of() : values);
        if (extra.values != null) {
            mergedValues.putAll(extra.values);
        }
        Map<String, String> mergedMacros = new LinkedHashMap<>(macros == null ? Map.of() : macros);
        if (extra.macros != null) {
            mergedMacros.putAll(extra.macros);
        }
        JsonObject mergedSettings = settings == null ? new JsonObject() : settings.deepCopy();
        if (extra.settings != null) {
            for (Map.Entry<String, com.google.gson.JsonElement> e : extra.settings.entrySet()) {
                mergedSettings.add(e.getKey(), e.getValue().deepCopy());
            }
        }
        Features mergedFeatures = features == null ? Features.DEFAULT : features;
        JsonObject extraFeatures = JsonHelp.obj(extra.raw, "features");
        if (extraFeatures != null) {
            // an extending book's preset (top-level or inside its features object) never replaces the target
            // book's features: only the keys it wrote explicitly overlay them
            JsonObject explicit = extraFeatures.deepCopy();
            explicit.remove("preset");
            mergedFeatures = mergedFeatures.overlay(explicit);
        }
        JsonObject mergedRaw = raw == null ? new JsonObject() : raw.deepCopy();
        if (extra.settings != null && !extra.settings.isEmpty()) {
            mergedRaw.add("settings", mergedSettings.deepCopy());
        }
        // a folded-in book's own look (its palette, frame, sheet and sounds) must not vanish because the target
        // wrote none of it: the target's explicit value still wins, the extra's fills every key it left unset
        // (a key the target wrote inside its settings object counts as written, not only a top-level one)
        if (extra.raw != null) {
            for (String key : APPEARANCE_KEYS) {
                if (extra.raw.has(key) && !mergedRaw.has(key) && !mergedSettings.has(key)) {
                    mergedRaw.add(key, extra.raw.get(key).deepCopy());
                }
            }
            com.google.gson.JsonElement extraSync = extra.raw.get("sync_advancements");
            if (extraSync != null && extraSync.isJsonArray()) {
                com.google.gson.JsonArray combined = new com.google.gson.JsonArray();
                java.util.Set<String> seen = new java.util.LinkedHashSet<>();
                com.google.gson.JsonElement baseSync = mergedRaw.get("sync_advancements");
                if (baseSync != null && baseSync.isJsonArray()) {
                    for (com.google.gson.JsonElement e : baseSync.getAsJsonArray()) {
                        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                                && seen.add(e.getAsString())) {
                            combined.add(e.getAsString());
                        }
                    }
                }
                for (com.google.gson.JsonElement e : extraSync.getAsJsonArray()) {
                    if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                            && seen.add(e.getAsString())) {
                        combined.add(e.getAsString());
                    }
                }
                mergedRaw.add("sync_advancements", combined);
            }
        }
        return new Book(id, namespace, name, icon, order,
                java.util.Collections.unmodifiableMap(mergedValues), mergedFeatures, mergedSettings,
                List.copyOf(mergedChapters), implicit, mergedRaw, mergedMacros, extend);
    }

    /** The book's page macros ({@code "macros"} in its JSON), capped so a pack cannot bloat a page by accident. */
    public static Map<String, String> sanitizeMacros(Map<String, String> macros) {
        if (macros == null || macros.isEmpty()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : macros.entrySet()) {
            if (out.size() >= MAX_MACROS) {
                break;
            }
            String key = e.getKey() == null ? "" : e.getKey().strip();
            String value = e.getValue() == null ? "" : e.getValue();
            if (key.isEmpty()) {
                continue;
            }
            if (value.length() > MAX_MACRO_VALUE) {
                value = value.substring(0, MAX_MACRO_VALUE);
            }
            out.put(key, value);
        }
        return Map.copyOf(out);
    }
}
