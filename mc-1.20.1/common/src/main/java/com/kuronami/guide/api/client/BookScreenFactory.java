package com.kuronami.guide.api.client;

import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/**
 * Builds the screen a book asks for with {@code "screen": "mymod:holo_screen"} in its settings. Register one with
 * {@link GuideClientApi#registerBookScreen}, and every way into that book (the item, the guide key, the library and
 * the index) opens the screen this returns instead of the standard page.
 * <h2>What it is handed</h2>
 * {@link Context} carries the screen that was open before (null when there was none), the book, and the chapter and
 * entry the standard screen would have shown (either may be null when the route names none). Returning null keeps
 * the standard screen.
 * <h2>When it goes wrong</h2>
 * An exception from {@code create}, or a null screen, falls back to the standard screen. The first failure of an id
 * is logged once, and that id is not asked again for the rest of the session; registering it again lets it retry.
 * <h2>Loading</h2>
 * Client only, like the rest of {@link GuideClientApi}: nothing on a dedicated server refers to this interface.
 */
@FunctionalInterface
public interface BookScreenFactory {

    /** One route into a book: where it came from and what it wanted to show. */
    record Context(@Nullable Screen parent, @Nullable String bookId, @Nullable String chapterId,
                   @Nullable String nodeKey) {

        public static Context of(@Nullable Screen parent, @Nullable String bookId) {
            return new Context(parent, bookId, null, null);
        }
    }

    /** The screen to open, or null to keep the standard one. */
    @Nullable
    Screen create(Context context);

    /**
     * Whether the returned screen plays its own book-opening sound. Defaults to {@code true} so Kuronami's Guide
     * does not play a duplicate {@code open_sound} when handing off to a custom book screen; override to return
     * {@code false} if the custom screen wants Kuronami's Guide to play the book's {@code open_sound} for it.
     */
    default boolean handlesOpenSound() {
        return true;
    }
}
