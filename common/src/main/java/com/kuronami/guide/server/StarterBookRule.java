package com.kuronami.guide.server;

import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Features;

import java.util.Collection;

/** Whether a player still needs the starter book gift; kept free of game types so it can be tested directly. */
public final class StarterBookRule {

    private StarterBookRule() {
    }

    public static boolean shouldGive(Collection<Book> books, boolean hasChapters) {
        if (books.isEmpty()) {
            return hasChapters;
        }
        for (Book b : books) {
            Features f = b.features();
            if (f == null || (f.openWithoutBook() && f.bookItem())) {
                return true;
            }
        }
        return false;
    }
}
