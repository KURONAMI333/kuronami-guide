package com.kuronami.guide.data;

import com.google.gson.JsonObject;

/** What a book, chapter or item offers. A pure reading book turns tasks, rewards and points off. */
public record Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                       boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                       boolean tasks, boolean rewards, boolean points, String pageLayout, String indexLayout) {

    public static final Features DEFAULT = new Features(true, true, true, true, false, true, "same_tier", true,
            true, true, true, "column", "tree");

    /** The form before page and index layouts existed: a plain column page and a tree index. */
    public Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                    boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                    boolean tasks, boolean rewards, boolean points) {
        this(openWithoutBook, bookItem, lookupKey, sign, hud, questWithText, reveal, autoClaim,
                tasks, rewards, points, "column", "tree");
    }

    public Features {
        // "single" is the old name for a one-page column: keep the value the screens know
        if ("single".equals(pageLayout)) {
            pageLayout = "column";
        }
    }

    public static Features defaults() {
        return DEFAULT;
    }

    public Features overlay(JsonObject json) {
        if (json == null) {
            return this;
        }
        return new Features(
                JsonHelp.boolOr(json, "open_without_book", openWithoutBook),
                JsonHelp.boolOr(json, "book_item", bookItem),
                JsonHelp.boolOr(json, "lookup_key", lookupKey),
                JsonHelp.boolOr(json, "sign", sign),
                JsonHelp.boolOr(json, "hud", hud),
                JsonHelp.boolOr(json, "quest_with_text", questWithText),
                JsonHelp.strOr(json, "reveal", reveal),
                JsonHelp.boolOr(json, "auto_claim", autoClaim),
                JsonHelp.boolOr(json, "tasks", tasks),
                JsonHelp.boolOr(json, "rewards", rewards),
                JsonHelp.boolOr(json, "points", points),
                layoutOr(json, "page_layout", pageLayout, "column", "spread", "split", "single", "canvas"),
                layoutOr(json, "index_layout", indexLayout, "tree", "spread", "index"));
    }

    /** A layout name the screen knows, or the value already in force: an unknown name never moves the book. */
    private static String layoutOr(JsonObject json, String key, String current, String... known) {
        String value = JsonHelp.str(json, key);
        if (value != null) {
            String named = value.trim();
            for (String candidate : known) {
                if (candidate.equals(named)) {
                    return named;
                }
            }
        }
        return current;
    }

    public static Features of(JsonObject json) {
        return DEFAULT.overlay(json);
    }
}
