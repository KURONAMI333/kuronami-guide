package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * A book's page macros: short names a pack defines once in its book JSON ({@code "macros": {"key": "value"}}) and
 * then writes anywhere in a page description as {@code %key%} or {@code {macro:key}}. Expansion is plain Java so the
 * client and JUnit share it. Keys replace longest-first, so {@code %iron_ingot%} wins over {@code %iron%}; the
 * result is re-scanned so a value may itself name macros, but only for a few passes and never past a size cap —
 * a macro that names itself (or a ring of macros) stops instead of growing the page without bound.
 */
final class PageMacros {

    /** The most characters one page's expansion may reach. */
    static final int MAX_OUTPUT = 65_536;
    /** How many times the text is re-scanned for macros that name macros. */
    static final int MAX_PASSES = 8;

    private PageMacros() {
    }

    static String expand(String raw, Map<String, String> macros) {
        if (raw == null || raw.isEmpty()) {
            return raw == null ? "" : raw;
        }
        if (macros == null || macros.isEmpty()) {
            return raw;
        }
        List<String> keys = new ArrayList<>(macros.keySet());
        keys.removeIf(k -> k == null || k.isEmpty());
        if (keys.isEmpty()) {
            return raw;
        }
        keys.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        String current = raw;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            String next = current;
            for (String key : keys) {
                String value = macros.get(key);
                if (value == null) {
                    continue;
                }
                next = next.replace("%" + key + "%", value);
                if (next.length() > MAX_OUTPUT) {
                    return next.substring(0, MAX_OUTPUT);
                }
                next = next.replace("{macro:" + key + "}", value);
                if (next.length() > MAX_OUTPUT) {
                    return next.substring(0, MAX_OUTPUT);
                }
                if (isDelimitedMacroKey(key)) {
                    next = next.replace(key, value);
                    if (next.length() > MAX_OUTPUT) {
                        return next.substring(0, MAX_OUTPUT);
                    }
                }
            }
            if (next.equals(current)) {
                return current;
            }
            current = next;
        }
        return current.length() > MAX_OUTPUT ? current.substring(0, MAX_OUTPUT) : current;
    }

    /** Delimited keys such as Patchouli's {@code $(brand)} replace verbatim; bare words stay gated by {@code %key%}. */
    private static boolean isDelimitedMacroKey(String key) {
        if (key.length() < 2) {
            return false;
        }
        char first = key.charAt(0);
        return !Character.isLetterOrDigit(first) && first != '_' && first != '-';
    }
}
