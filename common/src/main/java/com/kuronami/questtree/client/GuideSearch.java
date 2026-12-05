package com.kuronami.questtree.client;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Text search for guidebook descriptions. The book's own search used to read only titles, task names and reward names;
 * this adds the flat body text without a full-text index. Japanese has no case, so a substring of the raw text is also
 * a substring of the lower-cased text; markup and colour codes are removed so a query never matches a token's syntax.
 */
final class GuideSearch {

    private GuideSearch() {
    }

    /** The description as one lower-cased string with markup removed and whitespace normalised. */
    static String flatten(String raw) {
        return normalizeQuery(stripMarkup(raw));
    }

    /** The description's visible text with markup and Markdown markers removed and whitespace collapsed, in its own case. */
    static String plain(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        // strip line-level Markdown markers (# headings, > callouts, - / * bullets) before flattening lines
        StringBuilder lines = new StringBuilder(raw.length());
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.stripLeading();
            if (trimmed.startsWith("#")) {
                int i = 0;
                while (i < trimmed.length() && trimmed.charAt(i) == '#') {
                    i++;
                }
                if (i < trimmed.length() && trimmed.charAt(i) == ' ') {
                    trimmed = trimmed.substring(i + 1).stripLeading();
                }
            } else if (trimmed.startsWith("> ")) {
                trimmed = trimmed.substring(2).stripLeading();
            } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                trimmed = trimmed.substring(2).stripLeading();
            }
            if (!trimmed.isEmpty()) {
                if (!lines.isEmpty()) {
                    lines.append(' ');
                }
                lines.append(trimmed);
            }
        }
        String stripped = stripMarkup(lines.toString())
                .replace("**", "")
                .replace("__", "")
                .replace("`", "");
        return stripped.replaceAll("\\s+", " ").strip();
    }

    /** Markup and colour codes removed and line breaks turned into spaces; the text keeps its own case. */
    static String stripMarkup(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '{') {
                int end = raw.indexOf('}', i + 1);
                if (end > i) {
                    String body = raw.substring(i + 1, end);
                    String label = label(body);
                    if (label != null && !label.isEmpty()) {
                        out.append(label).append(' ');
                    }
                    i = end;
                    continue;
                }
            }
            if ((c == '&' || c == '\u00a7') && i + 1 < raw.length()
                    && "0123456789abcdefklmnor".indexOf(Character.toLowerCase(raw.charAt(i + 1))) >= 0) {
                i++;
                continue;
            }
            if (c == '\\' && i + 1 < raw.length() && (raw.charAt(i + 1) == 'n' || raw.charAt(i + 1) == '&')) {
                out.append(raw.charAt(i + 1) == 'n' ? ' ' : '&');
                i++;
                continue;
            }
            out.append(Character.isWhitespace(c) ? ' ' : c);
        }
        return out.toString();
    }

    /** NFKC folds full-width letters and spaces before the lower-casing both sides of a search use. */
    static String normalizeQuery(String raw) {
        return Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    /** Link tokens search by their visible label; every other token is markup, not text. */
    private static String label(String body) {
        for (String prefix : new String[]{"open_url:", "quest:", "recipe:"}) {
            if (body.startsWith(prefix)) {
                String rest = body.substring(prefix.length()).strip();
                int split = rest.indexOf(' ');
                return split < 0 ? "" : rest.substring(split + 1).strip();
            }
        }
        return null;
    }

    /** Whether the query is a substring of the description's visible text, folding width and case on both sides. */
    static boolean descriptionMatches(String raw, String query) {
        return matches(flatten(raw), query);
    }

    /** The one normalised haystack a node keeps from construction: title, tasks, rewards, choice and body. */
    static String nodeSearchText(String title, List<String> tasks, List<String> rewards,
                                 List<String> choice, String descriptionText) {
        StringBuilder out = new StringBuilder();
        append(out, title);
        for (String part : tasks) {
            append(out, part);
        }
        for (String part : rewards) {
            append(out, part);
        }
        for (String part : choice) {
            append(out, part);
        }
        out.append(flatten(descriptionText));
        return out.toString();
    }

    private static void append(StringBuilder out, String raw) {
        String part = normalizeQuery(raw);
        if (!part.isEmpty()) {
            out.append(part).append(' ');
        }
    }

    /** Matches a raw query against a haystack that was already normalised. */
    static boolean matches(String normalisedText, String query) {
        return matchesNormalized(normalisedText, normalizeQuery(query));
    }

    /** Both sides already normalised: the search loop normalises the query once, not once per node. */
    static boolean matchesNormalized(String normalisedText, String normalisedQuery) {
        return normalisedQuery.isEmpty() || normalisedText.contains(normalisedQuery);
    }
}
