package com.kuronami.guide.data;

import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Book(String id, String namespace, String name, JsonObject icon, String order,
                   Map<String, ValueDecl> values, Features features, JsonObject settings,
                   List<String> chapters, boolean implicit, JsonObject raw,
                   Map<String, String> macros) {

    /** The most page macros one book may carry. */
    public static final int MAX_MACROS = 128;
    /** The longest one macro value may be. */
    public static final int MAX_MACRO_VALUE = 1024;

    public Book {
        macros = sanitizeMacros(macros);
    }

    /** A book written before page macros existed: no macros. */
    public Book(String id, String namespace, String name, JsonObject icon, String order,
                Map<String, ValueDecl> values, Features features, JsonObject settings,
                List<String> chapters, boolean implicit, JsonObject raw) {
        this(id, namespace, name, icon, order, values, features, settings, chapters, implicit, raw, Map.of());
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
