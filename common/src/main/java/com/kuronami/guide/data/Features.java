package com.kuronami.guide.data;

import com.google.gson.JsonObject;

/** What a book, chapter or item offers. A pure reading book turns tasks, rewards and points off. */
public record Features(boolean openWithoutBook, boolean bookItem, boolean lookupKey, boolean sign,
                       boolean hud, boolean questWithText, String reveal, boolean autoClaim,
                       boolean tasks, boolean rewards, boolean points) {

    public static final Features DEFAULT = new Features(true, true, true, true, false, true, "same_tier", true,
            true, true, true);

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
                JsonHelp.boolOr(json, "points", points));
    }

    public static Features of(JsonObject json) {
        return DEFAULT.overlay(json);
    }
}
