package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Page templates: a reusable block of page text a pack keeps in {@code assets/<ns>/kuronami_guide/templates/} and
 * calls from a description with a line of its own, {@code {template:<ns:path> key=value other="two words"}}. Inside
 * the template {@code {{key}}} writes the call's value (or the {@code {{key|fallback}}} default when the call gave
 * none). Templates may call templates to a fixed depth; a ring stops, a missing template leaves an empty line, and
 * the whole page's expansion is capped the same way macros are. Reading the template files themselves (a resource
 * lookup, cached until the next reload) lives in {@link TemplateFiles}; this class is plain Java.
 */
final class PageTemplates {

    /** The most characters one page's expansion may reach. */
    static final int MAX_OUTPUT = 65_536;
    /** How deep a template may call another template. */
    static final int MAX_DEPTH = 4;

    private PageTemplates() {
    }

    /** Expands every {@code {template:...}} line of {@code raw}; {@code loader} reads templates by id. */
    static String expand(String raw, Function<String, String> loader) {
        if (raw == null || raw.isEmpty() || loader == null) {
            return raw == null ? "" : raw;
        }
        return expandLines(raw, loader, 0, new HashSet<>());
    }

    private static String expandLines(String raw, Function<String, String> loader, int depth, Set<String> active) {
        String[] lines = raw.split("\n", -1);
        List<String> out = new ArrayList<>(lines.length);
        int total = 0;
        for (String line : lines) {
            String expanded = expandLine(line, loader, depth, active);
            out.add(expanded);
            total += expanded.length() + 1;
            if (total > MAX_OUTPUT) {
                break;
            }
        }
        String joined = String.join("\n", out);
        return joined.length() > MAX_OUTPUT ? joined.substring(0, MAX_OUTPUT) : joined;
    }

    private static String expandLine(String line, Function<String, String> loader, int depth, Set<String> active) {
        TemplateCall call = TemplateCall.parse(line);
        if (call == null) {
            return line;
        }
        if (depth >= MAX_DEPTH || active.contains(call.id)) {
            return "";
        }
        String body;
        try {
            body = loader.apply(call.id);
        } catch (RuntimeException unreadable) {
            return "";
        }
        if (body == null || body.isEmpty()) {
            return "";
        }
        String filled = substitute(body, call.args);
        active.add(call.id);
        String expanded = expandLines(filled, loader, depth + 1, active);
        active.remove(call.id);
        return expanded;
    }

    /** Writes {@code {{key}}} / {@code {{key|fallback}}} in a template body from the call's arguments. */
    private static String substitute(String body, Map<String, String> args) {
        StringBuilder out = new StringBuilder(body.length());
        int i = 0;
        while (i < body.length()) {
            int open = body.indexOf("{{", i);
            if (open < 0) {
                out.append(body, i, body.length());
                break;
            }
            int close = body.indexOf("}}", open + 2);
            if (close < 0) {
                out.append(body, i, body.length());
                break;
            }
            out.append(body, i, open);
            String inner = body.substring(open + 2, close);
            int bar = inner.indexOf('|');
            String key = (bar < 0 ? inner : inner.substring(0, bar)).strip();
            String fallback = bar < 0 ? "" : inner.substring(bar + 1);
            String value = args.get(key);
            out.append(value != null ? value : fallback);
            i = close + 2;
        }
        return out.toString();
    }

    /** One parsed {@code {template:<id> k=v ...}} call line. */
    private record TemplateCall(String id, Map<String, String> args) {

        static TemplateCall parse(String line) {
            String trimmed = line.strip();
            if (!trimmed.startsWith("{template:") || !trimmed.endsWith("}")) {
                return null;
            }
            String inner = trimmed.substring("{template:".length(), trimmed.length() - 1);
            List<String> parts = splitArgs(inner);
            if (parts == null || parts.isEmpty() || parts.get(0).isEmpty()) {
                return null;
            }
            Map<String, String> args = new LinkedHashMap<>();
            for (int i = 1; i < parts.size(); i++) {
                String part = parts.get(i);
                int eq = part.indexOf('=');
                if (eq <= 0) {
                    return null;
                }
                args.put(part.substring(0, eq), part.substring(eq + 1));
            }
            return new TemplateCall(parts.get(0), Map.copyOf(args));
        }

        /** Splits on spaces outside double quotes; quotes are removed and {@code \"} writes a quote. */
        private static List<String> splitArgs(String inner) {
            List<String> out = new ArrayList<>();
            StringBuilder token = new StringBuilder();
            boolean quoted = false;
            boolean started = false;
            for (int i = 0; i < inner.length(); i++) {
                char c = inner.charAt(i);
                if (quoted) {
                    if (c == '\\' && i + 1 < inner.length() && inner.charAt(i + 1) == '"') {
                        token.append('"');
                        i++;
                    } else if (c == '"') {
                        quoted = false;
                    } else {
                        token.append(c);
                    }
                    continue;
                }
                if (c == '"') {
                    quoted = true;
                    started = true;
                } else if (Character.isWhitespace(c)) {
                    if (started || token.length() > 0) {
                        out.add(token.toString());
                        token.setLength(0);
                        started = false;
                    }
                } else {
                    token.append(c);
                    started = true;
                }
            }
            if (quoted) {
                return null;
            }
            if (started || token.length() > 0) {
                out.add(token.toString());
            }
            return out;
        }
    }
}
