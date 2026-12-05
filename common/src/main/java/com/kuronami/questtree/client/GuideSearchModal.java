package com.kuronami.questtree.client;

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
     * the readable text for the row.
     */
    record Entry(String key, String title, String chapter, String haystack, String body) {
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
     * Space-separated tokens match as AND against {@code haystack}; hits whose title matches come before body-only
     * hits while keeping chapter order inside each tier.
     */
    static Result searchResult(List<Entry> entries, String rawQuery, int limit) {
        String query = GuideSearch.normalizeQuery(rawQuery);
        if (query.isEmpty() || entries == null || limit <= 0) {
            return new Result(List.of(), 0);
        }
        String[] tokens = query.split("\\s+");
        record Scored(Entry entry, int rank, int order) {
        }
        List<Scored> matched = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            String haystack = entry.haystack() == null ? "" : entry.haystack();
            if (!matchesAll(haystack, tokens)) {
                continue;
            }
            matched.add(new Scored(entry, rank(entry.title(), query, tokens), i));
        }
        matched.sort(Comparator.comparingInt(Scored::rank).reversed().thenComparingInt(Scored::order));
        int cap = Math.min(limit, matched.size());
        List<Hit> hits = new ArrayList<>(cap);
        for (int i = 0; i < cap; i++) {
            Entry entry = matched.get(i).entry();
            hits.add(new Hit(entry.key(), entry.title(), entry.chapter(), snippet(entry.body(), tokens)));
        }
        return new Result(hits, matched.size());
    }

    private static boolean matchesAll(String haystack, String[] tokens) {
        for (String token : tokens) {
            if (!token.isEmpty() && !haystack.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private static int rank(String rawTitle, String query, String[] tokens) {
        String title = GuideSearch.normalizeQuery(rawTitle);
        if (title.equals(query)) {
            return 300;
        }
        if (title.startsWith(query)) {
            return 220;
        }
        if (title.contains(query)) {
            return 160;
        }
        if (matchesAll(title, tokens)) {
            return 140;
        }
        return 60;
    }

    /** The body around the first match, collapsed to one line; the start when the query is only in the title. */
    static String snippet(String body, String normalizedQuery) {
        String[] tokens = normalizedQuery == null || normalizedQuery.isEmpty()
                ? new String[0] : normalizedQuery.split("\\s+");
        return snippet(body, tokens);
    }

    private static String snippet(String body, String[] tokens) {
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
