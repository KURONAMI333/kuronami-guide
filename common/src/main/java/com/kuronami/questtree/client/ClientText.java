package com.kuronami.questtree.client;

import java.util.function.Function;

/**
 * Resolves the translation keys that imported reading books (Modonomicon, Patchouli, GuideME) leave in their text.
 * Game independent so the rules can be checked in JUnit; the caller supplies the key lookup.
 */
final class ClientText {

    private ClientText() {
    }

    /**
     * A string that is a translation key is resolved, and anything else is kept as written. Modonomicon and Patchouli
     * export entry names as keys ({@code patchouli.book.<ns>.<book>.entry.<id>.name}); without this the guide showed
     * the key itself whenever the pack's lang file was not in the bundle.
     */
    static String resolveKeyOrLiteral(String text, Function<String, String> lang) {
        if (text == null) {
            return null;
        }
        String key = text.trim();
        if (!looksLikeLangKey(key)) {
            return text;
        }
        String found = lang.apply(key);
        return found != null ? found : text;
    }

    /**
     * Resolves {@code $(key)} tokens written inside markdown text, the same form Modonomicon and Patchouli use for an
     * inline translation. Commands such as {@code $(l:entry)} and {@code $(br)} are not keys and stay as written; a
     * line that is a JSON component or an {@code {item:...}} / {@code {scene:...}} block is left untouched.
     */
    static String resolveMarkdownLangKeys(String text, Function<String, String> lang) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("{item:") || trimmed.startsWith("{scene:")
                    || trimmed.startsWith("{embed:") || trimmed.startsWith("{image:")
                    || (trimmed.startsWith("{") && trimmed.endsWith("}"))) {
                out.append(line);
            } else {
                String bare = resolveBareMarkdownLine(line, lang);
                if (bare != null) {
                    out.append(bare);
                } else {
                    resolveTokens(line, lang, out);
                }
            }
        }
        return out.toString();
    }

    /**
     * Resolves a whole markdown line (plain paragraph, heading {@code ## key}, or blockquote {@code > key}) when its
     * content is a single translation key, as Modonomicon and Patchouli write for page titles and text blocks.
     */
    private static String resolveBareMarkdownLine(String line, Function<String, String> lang) {
        int len = line.length();
        int p = 0;
        while (p < len && line.charAt(p) == ' ') {
            p++;
        }
        if (p < len && line.charAt(p) == '#') {
            int h = p;
            while (h < len && line.charAt(h) == '#') {
                h++;
            }
            if (h < len && line.charAt(h) == ' ') {
                p = h + 1;
            }
        } else if (p < len && line.charAt(p) == '>') {
            int q = p + 1;
            if (q < len && line.charAt(q) == ' ') {
                p = q + 1;
            }
        }
        String core = line.substring(p).trim();
        if (!looksLikeLangKey(core)) {
            return null;
        }
        String found = lang.apply(core);
        return found == null ? null : line.substring(0, p) + found;
    }

    private static void resolveTokens(String line, Function<String, String> lang, StringBuilder out) {
        int i = 0;
        while (i < line.length()) {
            int open = line.indexOf("$(", i);
            if (open < 0) {
                out.append(line, i, line.length());
                return;
            }
            int close = line.indexOf(')', open + 2);
            if (close < 0) {
                out.append(line, i, line.length());
                return;
            }
            out.append(line, i, open);
            String key = line.substring(open + 2, close).trim();
            String found = looksLikeLangKey(key) ? lang.apply(key) : null;
            if (found != null) {
                out.append(found);
            } else {
                out.append(line, open, close + 1);
            }
            i = close + 1;
        }
    }

    /** A dotted, space-free name is a translation key; a sentence, a number or a path is not. */
    private static boolean looksLikeLangKey(String s) {
        if (s == null || s.length() < 3 || s.indexOf('.') < 0 || !Character.isLetter(s.charAt(0))) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-')) {
                return false;
            }
        }
        return true;
    }
}
