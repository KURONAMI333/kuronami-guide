package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Full-text search over the pages, kept apart from the screen so it can be checked without Minecraft. The tree's own
 * search reads body text too, but only for the chapter in front of the player; this asks the same question across every
 * page the player may read at all. Which pages those are is the caller's business: the search only reads the list it is
 * given, so a hidden chapter or a locked page is neither found nor promised here.
 */
final class GuideSearchModal {

    /** More results than a person reads in one list; the query narrows rather than the list grows. */
    static final int LIMIT = 40;

    /** How much body text a row shows around the match. */
    private static final int SNIPPET = 84;

    private GuideSearchModal() {
    }

    /**
     * One searchable page: {@code haystack} is already folded (lower case, width, markup removed); {@code body} keeps
     * the readable text for the row; {@code itemText} carries folded display names of associated items (always empty
     * for unknown entries so spoilers never leak).
     */
    record Entry(String key, String title, String chapter, String haystack, String body, String itemText) {
        Entry(String key, String title, String chapter, String haystack, String body) {
            this(key, title, chapter, haystack, body, "");
        }
    }

    /** A page to show: the title and chapter, plus the body line that carries the query. */
    record Hit(String key, String title, String chapter, String snippet) {
    }

    /** Search output capped at {@code limit}, plus how many further matches did not fit. */
    record Result(List<Hit> hits, int totalMatches) {
        int overflow() {
            return Math.max(0, totalMatches - hits.size());
        }
    }

    static List<Hit> search(List<Entry> entries, String rawQuery) {
        return searchResult(entries, rawQuery, LIMIT).hits();
    }

    /**
     * The query language of {@link GuideSearch#parseQuery} matches against {@code haystack}, plus CJK 2-gram partial
     * matching for multi-character CJK queries. Scoring priority:
     * title exact &gt; title prefix &gt; title substring &gt; title multi-term &gt; item name &gt; chapter &gt; body &gt; N-gram partial.
     * A query with nothing to look for (blank, or exclusions only) finds nothing here.
     */
    static Result searchResult(List<Entry> entries, String rawQuery, int limit) {
        GuideSearch.Query query = GuideSearch.parseQuery(rawQuery);
        if (query.isEmpty() || !query.hasPositive() || entries == null || limit <= 0) {
            return new Result(List.of(), 0);
        }
        record Scored(Entry entry, int rank, int order) {
        }
        List<Scored> matched = new ArrayList<>();
        String normRaw = query.normalised();
        boolean allowNgram = query.groups().size() == 1
                && query.groups().get(0).negative().isEmpty()
                && query.groups().get(0).positive().size() == 1
                && !query.groups().get(0).positive().get(0).phrase();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            String haystack = entry.haystack() == null ? "" : entry.haystack();
            boolean direct = query.matches(haystack);
            boolean ngram = !direct && allowNgram && GuideSearch.matchesNgram(haystack, normRaw);
            if (!direct && !ngram) {
                continue;
            }
            matched.add(new Scored(entry, rank(entry, query, direct), i));
        }
        matched.sort(Comparator.comparingInt(Scored::rank).reversed().thenComparingInt(Scored::order));
        int cap = Math.min(limit, matched.size());
        List<Hit> hits = new ArrayList<>(cap);
        for (int i = 0; i < cap; i++) {
            Entry entry = matched.get(i).entry();
            hits.add(new Hit(entry.key(), entry.title(), entry.chapter(), snippet(entry.body(), query.positiveTexts())));
        }
        return new Result(hits, matched.size());
    }

    private static int rank(Entry entry, GuideSearch.Query query, boolean direct) {
        String title = GuideSearch.normalizeQuery(entry.title());
        String items = GuideSearch.normalizeQuery(entry.itemText());
        String chapter = GuideSearch.normalizeQuery(entry.chapter());
        String raw = query.normalised();
        if (title.equals(raw)) {
            return 400;
        }
        if (!raw.isEmpty() && title.startsWith(raw)) {
            return 300;
        }
        if (!raw.isEmpty() && title.contains(raw)) {
            return 220;
        }
        if (query.positiveMatches(title)) {
            return 180;
        }
        if (!items.isEmpty() && ((!raw.isEmpty() && items.contains(raw)) || query.positiveMatches(items))) {
            return 140;
        }
        if (!chapter.isEmpty() && ((!raw.isEmpty() && chapter.contains(raw)) || query.positiveMatches(chapter))) {
            return 100;
        }
        if (direct) {
            return 65;
        }
        // N-gram partial match: boost title/item bigram overlap above body bigram overlap
        double titleCov = GuideSearch.bigramCoverage(raw, title);
        double itemCov = GuideSearch.bigramCoverage(raw, items);
        if (titleCov >= 0.5) {
            return 58;
        }
        if (itemCov >= 0.5) {
            return 50;
        }
        return 40;
    }

    /** The body around the first match, collapsed to one line; the start when the query is only in the title. */
    static String snippet(String body, String normalizedQuery) {
        return snippet(body, GuideSearch.parseQuery(normalizedQuery).positiveTexts());
    }

    private static String snippet(String body, List<String> tokens) {
        if (body == null) {
            return "";
        }
        String text = body.replaceAll("\\s+", " ").strip();
        if (text.isEmpty()) {
            return "";
        }
        String folded = text.toLowerCase(Locale.ROOT);
        int at = -1;
        int matchLen = 0;
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            int idx = folded.indexOf(token);
            if (idx >= 0 && (at < 0 || idx < at)) {
                at = idx;
                matchLen = token.length();
            }
        }
        // The match sits in the middle of the window, so both sides of it keep room when the body is long enough.
        int lead = Math.max(0, (SNIPPET - matchLen) / 2);
        int start = at < 0 ? 0 : Math.max(0, at - lead);
        int end = Math.min(text.length(), start + SNIPPET);
        String cut = text.substring(start, end).strip();
        return (start > 0 ? "…" : "") + cut + (end < text.length() ? "…" : "");
    }
}
