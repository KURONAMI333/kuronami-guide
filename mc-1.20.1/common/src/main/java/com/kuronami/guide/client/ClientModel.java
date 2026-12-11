package com.kuronami.guide.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Wave 1 (1.20.1) placeholder for the client model seam. The real {@code ClientModel} carries Minecraft types
 * ({@code ItemStack} icons, {@code ResourceLocation} textures, {@code Component} titles) and lands with the loader
 * port in Wave 2; until then this pure shape carries only what {@code BookIndexLogic} reads: each chapter's id, the
 * book it belongs to and its group, and each book's form.
 */
public final class ClientModel {

    /** One book's form, as the index reads it. */
    public record BookMeta(String id, String title, String theme, String indexLayout) {
    }

    /** One chapter's identity for the index: its id, its book (or null), and its group (or null). */
    public static final class Chapter {
        public final String id;
        /** The book this chapter belongs to (the bundle's {@code book}), or null when the bundle names none. */
        public final String bookId;
        /** The chapter's group id (as written by the pack, lower-cased), or null when it has none. */
        public final String group;

        public Chapter(String id, String bookId, String group) {
            this.id = id;
            this.bookId = bookId;
            this.group = group;
        }
    }

    public final List<Chapter> chapters;
    private final Map<String, BookMeta> metas = new HashMap<>();

    public ClientModel(List<Chapter> chapters) {
        this.chapters = chapters == null ? List.of() : List.copyOf(chapters);
    }

    public ClientModel() {
        this(List.of());
    }

    /** Records one book's form; Wave 2 reads these from the bundle instead. */
    public void putMeta(BookMeta meta) {
        if (meta != null && meta.id() != null) {
            metas.put(meta.id(), meta);
        }
    }

    /** The form of one book, or null when this model knows none. */
    public BookMeta bookMeta(String bookId) {
        return bookId == null ? null : metas.get(bookId);
    }
}
