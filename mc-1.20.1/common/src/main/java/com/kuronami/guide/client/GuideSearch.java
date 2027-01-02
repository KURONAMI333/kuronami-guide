package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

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
        return flatten(raw, null);
    }

    /** The description as one lower-cased string with markup removed and live item names expanded when resolved. */
    static String flatten(String raw, @Nullable Function<String, String> itemNameResolver) {
        return normalizeQuery(stripMarkup(raw, itemNameResolver));
    }

    /** The description's visible text with markup and Markdown markers removed and whitespace collapsed, in its own case. */
    static String plain(String raw) {
        return plain(raw, null);
    }

    /**
     * The description's visible text with markup and Markdown markers removed, expanding inline {@code {item_name:...}}
     * and labelled {@code {item:...}} / {@code {tag:...}} tokens via {@code itemNameResolver} when supplied.
     */
    static String plain(String raw, @Nullable Function<String, String> itemNameResolver) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        // strip line-level Markdown markers (# headings, > callouts, - / * bullets, ::: fences) before flattening lines
        StringBuilder lines = new StringBuilder(raw.length());
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.stripLeading();
            if (trimmed.startsWith(":::")) {
                trimmed = PageDoc.isCardStart(trimmed) ? PageDoc.extractCardHeaderText(trimmed, true) : "";
            } else if (trimmed.startsWith("#")) {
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
        String stripped = stripMarkup(lines.toString(), itemNameResolver);
        return stripped.replaceAll("\\s+", " ").strip();
    }

    /** Markup and colour codes removed and line breaks turned into spaces; the text keeps its own case. */
    static String stripMarkup(String raw) {
        return stripMarkup(raw, null);
    }

    /**
     * Markup and colour codes removed and line breaks turned into spaces, preserving natural CJK particle junctions
     * (no forced ASCII space inserted after inline token expansion) and expanding item/tag name tokens via
     * {@code itemNameResolver} when provided.
     */
    static String stripMarkup(String raw, @Nullable Function<String, String> itemNameResolver) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder normalized = new StringBuilder(raw.length());
        String[] split = raw.split("\\r?\\n");
        for (int li = 0; li < split.length; li++) {
            String line = split[li];
            String trimmed = line.stripLeading();
            if (trimmed.startsWith(":::")) {
                String cardHead = PageDoc.isCardStart(trimmed) ? PageDoc.extractCardHeaderText(trimmed, true) : "";
                if (!cardHead.isEmpty()) {
                    if (!normalized.isEmpty()) {
                        normalized.append(' ');
                    }
                    normalized.append(cardHead);
                }
                continue;
            }
            if (!normalized.isEmpty()) {
                normalized.append(' ');
            }
            normalized.append(line);
        }
        String src = normalized.toString();
        StringBuilder out = new StringBuilder(src.length());
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') {
                int end = FtbText.tokenEnd(src, i + 1);
                if (end > i) {
                    String body = src.substring(i + 1, end);
                    String label = label(body, itemNameResolver);
                    if (label != null && !label.isEmpty()) {
                        // Do not force a trailing space: Japanese particles (e.g. "{item_name:foo}で") must stay glued,
                        // while English prose already carries its own spaces around tokens.
                        out.append(label);
                    }
                    i = end;
                    continue;
                }
            }
            if ((c == '&' || c == '\u00a7') && i + 1 < src.length()
                    && "0123456789abcdefklmnor".indexOf(Character.toLowerCase(src.charAt(i + 1))) >= 0) {
                i++;
                continue;
            }
            if (c == '\\' && i + 1 < src.length() && (src.charAt(i + 1) == 'n' || src.charAt(i + 1) == '&')) {
                out.append(src.charAt(i + 1) == 'n' ? ' ' : '&');
                i++;
                continue;
            }
            out.append(Character.isWhitespace(c) ? ' ' : c);
        }
        return PageDoc.stripMarkdownInline(out.toString()).replaceAll("\\s+", " ").strip();
    }

    /** NFKC folds full-width letters and spaces before the lower-casing both sides of a search use. */
    static String normalizeQuery(String raw) {
        return Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    /** Link, tip, badge, mark, item_name, and labelled item/tag tokens expand to their visible inline text. */
    private static String label(String body, @Nullable Function<String, String> itemNameResolver) {
        for (String prefix : new String[]{"open_url:", "quest:", "link:", "recipe:"}) {
            if (body.startsWith(prefix)) {
                String rest = body.substring(prefix.length()).strip();
                int split = rest.indexOf(' ');
                return split < 0 ? "" : rest.substring(split + 1).strip();
            }
        }
        if (body.startsWith("tip:")) {
            String rest = body.substring("tip:".length());
            int bar = rest.indexOf('|');
            return bar > 0 ? rest.substring(0, bar).strip() : "";
        }
        if (body.startsWith("badge:")) {
            String[] parsed = FtbText.parseStyledTokenBody(body.substring("badge:".length()));
            return parsed == null ? "" : parsed[0];
        }
        if (body.startsWith("mark:")) {
            String[] parsed = FtbText.parseStyledTokenBody(body.substring("mark:".length()));
            return parsed == null ? "" : parsed[0];
        }
        if (body.startsWith("item_name:")) {
            String target = firstWord(body.substring("item_name:".length()).strip());
            return resolveItemSpec(target, false, itemNameResolver);
        }
        if (body.startsWith("item:") || body.startsWith("tag:")) {
            boolean isTag = body.startsWith("tag:");
            String rest = body.substring(isTag ? 4 : 5).strip();
            if (rest.isEmpty()) {
                return null;
            }
            String[] parts = rest.split("\\s+");
            if (parts.length < 2) {
                return null;
            }
            boolean hasInlineWord = false;
            for (int p = 1; p < parts.length; p++) {
                String arg = parts[p].toLowerCase(Locale.ROOT);
                if ("label".equals(arg) || "name".equals(arg) || "badge".equals(arg) || arg.startsWith("badge=")) {
                    hasInlineWord = true;
                    break;
                }
            }
            if (!hasInlineWord) {
                return null;
            }
            String target = parts[0];
            if (isTag && !target.startsWith("#")) {
                target = "#" + target;
            }
            return resolveItemSpec(target, isTag, itemNameResolver);
        }
        return null;
    }

    private static String firstWord(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        int sp = s.indexOf(' ');
        return sp < 0 ? s : s.substring(0, sp);
    }

    private static String resolveItemSpec(String target, boolean isTag,
                                          @Nullable Function<String, String> itemNameResolver) {
        if (target == null || target.isBlank()) {
            return "";
        }
        if (itemNameResolver != null) {
            String resolved = itemNameResolver.apply(target);
            if (resolved != null && !resolved.isBlank()) {
                return resolved.strip();
            }
        }
        // Without a client resolver (pure headless tests), avoid leaking raw namespace ids into prose
        return "";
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
        String stem = null;
        if (word.endsWith("ies") && len >= 5) {
            stem = word.substring(0, len - 3) + "y";
        } else if (word.endsWith("ing") && len >= 6) {
            stem = dedup(word.substring(0, len - 3));
        } else if (word.endsWith("ed") && len >= 5) {
            stem = dedup(word.substring(0, len - 2));
        } else if (word.endsWith("ches") || word.endsWith("shes") || word.endsWith("ses")
                || word.endsWith("xes") || word.endsWith("zes")) {
            stem = word.substring(0, len - 2);
        } else if (word.endsWith("s") && !word.endsWith("ss")) {
            stem = word.substring(0, len - 1);
        }
        // a stem under three letters is too weak to fold on: "uses" -> "us" would match unrelated text ("because")
        return stem != null && stem.length() >= 3 ? stem : null;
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

    /** True when the text contains any CJK ideograph, Hiragana, Katakana or Hangul character. */
    static boolean containsCjk(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(text.charAt(i));
            if (block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                    || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                    || block == Character.UnicodeBlock.HIRAGANA
                    || block == Character.UnicodeBlock.KATAKANA
                    || block == Character.UnicodeBlock.HANGUL_SYLLABLES) {
                return true;
            }
        }
        return false;
    }

    /** Extracts distinct whitespace-free character 2-grams from already-normalised text. */
    static List<String> bigrams(String normalised) {
        if (normalised == null || normalised.length() < 2) {
            return List.of();
        }
        String compact = normalised.replaceAll("\\s+", "");
        if (compact.length() < 2) {
            return List.of();
        }
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>(compact.length());
        for (int i = 0; i + 1 < compact.length(); i++) {
            set.add(compact.substring(i, i + 2));
        }
        return List.copyOf(set);
    }

    /** Share of {@code query}'s character 2-grams present in {@code target} ({@code 0.0..1.0}). */
    static double bigramCoverage(String query, String target) {
        if (query == null || target == null || query.length() < 2 || target.length() < 2) {
            return 0.0;
        }
        List<String> grams = bigrams(normalizeQuery(query));
        if (grams.isEmpty()) {
            return 0.0;
        }
        String normTarget = normalizeQuery(target).replaceAll("\\s+", "");
        int hit = 0;
        for (String gram : grams) {
            if (normTarget.contains(gram)) {
                hit++;
            }
        }
        return hit / (double) grams.size();
    }

    /**
     * CJK-aware 2-gram fallback match for compound / particle-omitted queries (e.g. {@code "高熱溶鉱炉構造"} matching
     * {@code "高熱溶鉱炉の構造"}). Requires at least 3 non-space characters containing CJK and &gt;= 60% bigram coverage
     * (minimum 2 matching bigrams) so short queries never produce noisy false positives.
     */
    static boolean matchesNgram(String normalisedHaystack, String normalisedQuery) {
        if (normalisedHaystack == null || normalisedQuery == null || normalisedHaystack.isEmpty() || normalisedQuery.isEmpty()) {
            return false;
        }
        String compactQ = normalisedQuery.replaceAll("\\s+", "");
        if (compactQ.length() < 3 || !containsCjk(compactQ)) {
            return false;
        }
        List<String> grams = bigrams(compactQ);
        if (grams.size() < 2) {
            return false;
        }
        String compactH = normalisedHaystack.replaceAll("\\s+", "");
        int hits = 0;
        for (String g : grams) {
            if (compactH.contains(g)) {
                hits++;
            }
        }
        return hits >= 2 && (hits / (double) grams.size()) >= 0.6;
    }
}
