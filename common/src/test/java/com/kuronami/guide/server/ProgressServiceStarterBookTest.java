package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Features;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether a player still needs the starter book: only a book that opens without the item can be given once. */
class ProgressServiceStarterBookTest {

    private static Features features(boolean openWithoutBook, boolean bookItem) {
        return new Features(openWithoutBook, bookItem, true, true, true, true, "same_tier", true,
                true, true, true);
    }

    private static Book book(Features features) {
        return new Book("test:book", "test", "Book", new JsonObject(), "0", Map.of(), features,
                new JsonObject(), List.of(), false, new JsonObject());
    }

    @Test
    void noBooksAtAllGivesTheStarterBookOnlyWhenTheModelHasChapters() {
        assertTrue(StarterBookRule.shouldGive(List.of(), true));
        assertFalse(StarterBookRule.shouldGive(List.of(), false));
    }

    @Test
    void aBookThatOpensWithoutTheItemAndHasTheItemKeepsTheStarterGift() {
        assertTrue(StarterBookRule.shouldGive(
                List.of(book(features(true, true))), true));
    }

    @Test
    void aBookThatCannotBeGivenAsAnItemStopsTheStarterGift() {
        assertFalse(StarterBookRule.shouldGive(
                List.of(book(features(false, true))), true));
        assertFalse(StarterBookRule.shouldGive(
                List.of(book(features(true, false))), true));
        assertFalse(StarterBookRule.shouldGive(
                List.of(book(features(false, false))), true));
    }

    @Test
    void oneGiftableBookAmongOthersIsEnough() {
        assertTrue(StarterBookRule.shouldGive(List.of(
                book(features(false, true)),
                book(features(true, true))), true));
    }
}
