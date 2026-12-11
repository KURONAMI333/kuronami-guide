package com.kuronami.guide.client;

import java.text.Normalizer;
import java.util.ArrayList;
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
        return parseQuery(query).matches(normalisedText);
    }

    /** Both sides already normalised: the search loop normalises the query once, not once per node. */
    static boolean matchesNormalized(String normalisedText, String normalisedQuery) {
        return parseQuery(normalisedQuery).matches(normalisedText);
    }

    /**
     * One search term. A bare word matches as a substring (plus its {@link #stem} for ASCII words); a quoted
     * phrase matches only as the whole substring, so {@code "iron sword"} needs that exact run of text.
     */
    record Term(String text, boolean phrase) {
        boolean matches(String normalisedText) {
            if (normalisedText.contains(text)) {
                return true;
            }
            if (phrase) {
                return false;
            }
            String stem = stem(text);
            return stem != null && normalisedText.contains(stem);
        }
    }

    /** One OR alternative: every positive term must hit and no excluded term may. */
    record Group(List<Term> positive, List<Term> negative) {
        boolean matches(String normalisedText) {
            return positive.stream().allMatch(term -> term.matches(normalisedText))
                    && negative.stream().noneMatch(term -> term.matches(normalisedText));
        }

        /** The positive terms alone, ignoring exclusions; used to rank a title hit above a body hit. */
        boolean matchesPositive(String normalisedText) {
            return !positive.isEmpty() && positive.stream().allMatch(term -> term.matches(normalisedText));
        }
    }

    /**
     * A parsed query: OR over its groups, AND inside each group. The empty query matches everything, and a group
     * of only exclusions matches everything it does not exclude.
     */
    record Query(List<Group> groups, String normalised) {
        boolean isEmpty() {
            return groups.isEmpty();
        }

        boolean hasPositive() {
            return groups.stream().anyMatch(group -> !group.positive().isEmpty());
        }

        boolean matches(String normalisedText) {
            return groups.isEmpty() || groups.stream().anyMatch(group -> group.matches(normalisedText));
        }

        /** Whether some group's positive terms all hit, ignoring exclusions; for title ranking. */
        boolean positiveMatches(String normalisedText) {
            return groups.stream().anyMatch(group -> group.matchesPositive(normalisedText));
        }

        /** The positive term texts of every group, for snippets and ranking. */
        List<String> positiveTexts() {
            List<String> out = new ArrayList<>();
            for (Group group : groups) {
                for (Term term : group.positive()) {
                    out.add(term.text());
                }
            }
            return out;
        }
    }

    /**
     * Parses the query language on the folded query: space-separated terms are ANDed inside a group, {@code |} or
     * a bare {@code OR} starts a new group, {@code "double quotes"} keep one phrase, and a leading {@code -}
     * excludes the next term. A hyphen inside a word stays part of the word.
     */
    static Query parseQuery(String raw) {
        String q = normalizeQuery(raw);
        List<Group> groups = new ArrayList<>();
        List<Term> positive = new ArrayList<>();
        List<Term> negative = new ArrayList<>();
        int i = 0;
        int n = q.length();
        while (i < n) {
            char c = q.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '|') {
                flushGroup(groups, positive, negative);
                i++;
                continue;
            }
            boolean negated = false;
            if (c == '-' && i + 1 < n && !Character.isWhitespace(q.charAt(i + 1)) && q.charAt(i + 1) != '|') {
                negated = true;
                i++;
                c = q.charAt(i);
            }
            Term term;
            if (c == '"') {
                int end = q.indexOf('"', i + 1);
                String text = (end < 0 ? q.substring(i + 1) : q.substring(i + 1, end)).strip();
                i = end < 0 ? n : end + 1;
                term = text.isEmpty() ? null : new Term(text, true);
            } else {
                int end = i;
                while (end < n && !Character.isWhitespace(q.charAt(end)) && q.charAt(end) != '|' && q.charAt(end) != '"') {
                    end++;
                }
                String text = q.substring(i, end);
                i = end;
                if (!negated && text.equals("or")) {
                    flushGroup(groups, positive, negative);
                    continue;
                }
                term = text.isEmpty() ? null : new Term(text, false);
            }
            if (term != null) {
                (negated ? negative : positive).add(term);
            }
        }
        flushGroup(groups, positive, negative);
        return new Query(List.copyOf(groups), q);
    }

    private static void flushGroup(List<Group> groups, List<Term> positive, List<Term> negative) {
        if (!positive.isEmpty() || !negative.isEmpty()) {
            groups.add(new Group(List.copyOf(positive), List.copyOf(negative)));
            positive.clear();
            negative.clear();
        }
    }

    /**
     * The light stem of an ASCII word: plurals and common verb endings fold to one form, so {@code furnaces} finds
     * {@code furnace} and {@code smelting} finds {@code smelt}. Only plain lowercase ASCII words of length four or
     * more get one; anything else keeps plain substring matching.
     */
    static String stem(String word) {
        int len = word.length();
        if (len < 4) {
            return null;
        }
        for (int i = 0; i < len; i++) {
            char c = word.charAt(i);
            if (c < 'a' || c > 'z') {
                return null;
            }
        }
        if (word.endsWith("ies") && len >= 5) {
            return word.substring(0, len - 3) + "y";
        }
        if (word.endsWith("ing") && len >= 6) {
            return dedup(word.substring(0, len - 3));
        }
        if (word.endsWith("ed") && len >= 5) {
            return dedup(word.substring(0, len - 2));
        }
        if (word.endsWith("ches") || word.endsWith("shes") || word.endsWith("ses")
                || word.endsWith("xes") || word.endsWith("zes")) {
            return word.substring(0, len - 2);
        }
        if (word.endsWith("s") && !word.endsWith("ss")) {
            return word.substring(0, len - 1);
        }
        return null;
    }

    /** Drops one of a doubled final consonant left by suffix stripping: {@code runn} to {@code run}. */
    private static String dedup(String word) {
        int len = word.length();
        if (len >= 2 && word.charAt(len - 1) == word.charAt(len - 2)) {
            char c = word.charAt(len - 1);
            if (c != 'a' && c != 'e' && c != 'i' && c != 'o' && c != 'u') {
                return word.substring(0, len - 1);
            }
        }
        return word;
    }
}
