package com.kuronami.guide.api.client;

import com.kuronami.guide.client.BookBookmarks;
import com.kuronami.guide.client.BookReadState;
import com.kuronami.guide.client.ClientModel;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.GuidePageScreen;
import com.kuronami.guide.client.ProgressScreen;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A read-only snapshot of the guide as the client currently holds it, plus the few actions a screen outside this
 * mod may take on it. Everything is answered from the synced book and progress data; with nothing synced yet every
 * list is empty and every optional is empty, so a caller never has to null-check the model.
 * <h2>What it is for</h2>
 * A mod that draws its own guide screen (a canvas book, an overlay, a HUD) reads books, chapters, entries and
 * search hits here instead of reaching into the guide's own screens. The views are plain records copied out of the
 * live model, so holding one never keeps the guide's data alive or changes when the model reloads.
 * <h2>Actions</h2>
 * {@link #openBook}, {@link #openEntry} and {@link #openLibrary} open the guide's screens; {@link #markRead},
 * {@link #toggleBookmark} and {@link #claimRewards} change the player's own client-side marks or ask the server to
 * pay what a finished entry owes. They do nothing when the client is not in a world with the guide.
 * <h2>Loading</h2>
 * Client only, like the rest of {@link GuideClientApi}: nothing on a dedicated server refers to this class.
 */
public final class GuideDataView {

    /** One book, with its chapters in the order the pack wrote them. */
    public record BookView(String id, String title, ItemStack icon, String layout, boolean openWithoutBook,
                           List<ChapterView> chapters) {

        public BookView {
            id = id == null ? "" : id;
            title = title == null ? "" : title;
            icon = icon == null ? ItemStack.EMPTY : icon;
            layout = layout == null ? "column" : layout;
            chapters = chapters == null ? List.of() : List.copyOf(chapters);
        }
    }

    /** One chapter of a book, with its entries in pack order. {@code hidden} follows the pack's visibility. */
    public record ChapterView(String id, String bookId, String title, ItemStack icon, boolean hidden,
                              List<EntryView> entries) {

        public ChapterView {
            id = id == null ? "" : id;
            bookId = bookId == null ? "" : bookId;
            title = title == null ? "" : title;
            icon = icon == null ? ItemStack.EMPTY : icon;
            entries = entries == null ? List.of() : List.copyOf(entries);
        }
    }

    /**
     * One entry: its identity, how it reads, and where the player stands with it. {@code state} is the guide's own
     * tile state in lower case ({@code "locked"}, {@code "progress"}, {@code "claim"}, {@code "done"}, ...).
     */
    public record EntryView(String key, String chapterId, String bookId, String title, String subtitle,
                            ItemStack icon, String state, boolean visible, boolean read, boolean bookmarked,
                            String description) {

        public EntryView {
            key = key == null ? "" : key;
            chapterId = chapterId == null ? "" : chapterId;
            bookId = bookId == null ? "" : bookId;
            title = title == null ? "" : title;
            subtitle = subtitle == null ? "" : subtitle;
            icon = icon == null ? ItemStack.EMPTY : icon;
            state = state == null ? "" : state;
            description = description == null ? "" : description;
        }
    }

    /** One search hit: the entry it names and the title or the line of its text the query matched. */
    public record SearchHitView(String nodeKey, String bookId, String chapterId, String title, String snippet) {

        public SearchHitView {
            nodeKey = nodeKey == null ? "" : nodeKey;
            bookId = bookId == null ? "" : bookId;
            chapterId = chapterId == null ? "" : chapterId;
            title = title == null ? "" : title;
            snippet = snippet == null ? "" : snippet;
        }
    }

    /** The most search hits one call returns. */
    public static final int MAX_SEARCH_HITS = 200;
    private static final int SNIPPET_RADIUS = 36;

    private GuideDataView() {
    }

    /** Every book with at least one chapter, in the model's order; empty before the guide data is synced. */
    public static List<BookView> books() {
        ClientModel model = ClientProgress.model();
        if (model == null || model.chapters.isEmpty()) {
            return List.of();
        }
        Map<String, List<ClientModel.Chapter>> byBook = new LinkedHashMap<>();
        for (ClientModel.Chapter chapter : model.chapters) {
            if (chapter == null || chapter.bookId == null || !chapterShown(chapter)) {
                continue;
            }
            byBook.computeIfAbsent(chapter.bookId, id -> new ArrayList<>()).add(chapter);
        }
        List<BookView> out = new ArrayList<>(byBook.size());
        for (Map.Entry<String, List<ClientModel.Chapter>> e : byBook.entrySet()) {
            out.add(bookView(model, e.getKey(), e.getValue()));
        }
        return List.copyOf(out);
    }

    /** One book by id, or empty when it has no chapters (or nothing is synced). */
    public static Optional<BookView> book(@Nullable String bookId) {
        if (bookId == null || bookId.isEmpty()) {
            return Optional.empty();
        }
        ClientModel model = ClientProgress.model();
        if (model == null) {
            return Optional.empty();
        }
        List<ClientModel.Chapter> chapters = new ArrayList<>();
        for (ClientModel.Chapter chapter : model.chapters) {
            if (chapter != null && bookId.equals(chapter.bookId) && chapterShown(chapter)) {
                chapters.add(chapter);
            }
        }
        return chapters.isEmpty() ? Optional.empty() : Optional.of(bookView(model, bookId, chapters));
    }

    /** One entry by its global key ({@code <chapter id>/<node id>}), or empty when no such node is synced. */
    public static Optional<EntryView> entry(@Nullable String nodeKey) {
        ClientModel model = ClientProgress.model();
        ClientModel.Node node = model == null || nodeKey == null ? null : model.nodesByKey.get(nodeKey);
        ClientModel.Chapter chapter = node == null ? null : model.chapterOf.get(nodeKey);
        if (node == null || (chapter != null && !chapterShown(chapter)) || !ClientProgress.visible(nodeKey)) {
            return Optional.empty();
        }
        return Optional.of(entryView(model, node));
    }

    /**
     * Entries whose title or text contains {@code query} (case-insensitive), in model order and capped at
     * {@link #MAX_SEARCH_HITS}: inside one book when {@code bookId} names one, across every book otherwise. A blank
     * query, or nothing synced, returns an empty list.
     */
    public static List<SearchHitView> search(@Nullable String bookId, @Nullable String query) {
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        ClientModel model = ClientProgress.model();
        if (needle.isEmpty() || model == null) {
            return List.of();
        }
        List<SearchHitView> out = new ArrayList<>();
        for (Map.Entry<String, ClientModel.Node> e : model.nodesByKey.entrySet()) {
            if (out.size() >= MAX_SEARCH_HITS) {
                break;
            }
            ClientModel.Node node = e.getValue();
            ClientModel.Chapter chapter = model.chapterOf.get(e.getKey());
            if ((chapter != null && !chapterShown(chapter)) || !ClientProgress.visible(e.getKey())) {
                continue;
            }
            String nodeBook = chapter == null ? null : chapter.bookId;
            if (bookId != null && !bookId.isEmpty() && !bookId.equals(nodeBook)) {
                continue;
            }
            String title = node.title == null ? "" : node.title.getString();
            String text = node.descriptionText == null ? "" : node.descriptionText;
            String snippet = snippet(text, needle);
            if (!title.toLowerCase(Locale.ROOT).contains(needle) && snippet == null) {
                continue;
            }
            out.add(new SearchHitView(e.getKey(), nodeBook, chapter == null ? null : chapter.id, title,
                    snippet == null ? firstLine(text) : snippet));
        }
        return List.copyOf(out);
    }

    /** Opens one book (null or blank: the library, or the only book when one is all there is). */
    public static void openBook(@Nullable String bookId) {
        ProgressScreen.openBook(bookId);
    }

    /** Opens one entry as a page; an unknown or hidden entry leaves the screen alone. */
    public static void openEntry(@Nullable String nodeKey) {
        if (nodeKey != null && !nodeKey.isEmpty()) {
            GuidePageScreen.open(null, nodeKey);
        }
    }

    /** Opens the book library (or the only book, when the pack has just one). */
    public static void openLibrary() {
        ProgressScreen.openLibrary();
    }

    /** Marks one entry as read, as opening it would. */
    public static void markRead(@Nullable String nodeKey) {
        BookReadState.get().markRead(nodeKey);
    }

    /** Pins or unpins one entry in one book's bookmarks; returns whether it is pinned afterwards. */
    public static boolean toggleBookmark(@Nullable String bookId, @Nullable String nodeKey) {
        return BookBookmarks.get().toggle(bookId, nodeKey);
    }

    /** Asks the server to pay what one finished entry owes (the page's own claim button does the same). */
    public static void claimRewards(@Nullable String nodeKey) {
        if (nodeKey != null && !nodeKey.isEmpty()) {
            ClientProgress.send("claim", nodeKey, -1);
        }
    }

    // ------------------------------------------------------------------ codex / soft-progress queries (API v4)

    /** Whether {@code nodeKey}'s {@code reached_when} soft-progress condition currently holds. */
    public static boolean isReached(@Nullable String nodeKey) {
        return nodeKey != null && !nodeKey.isEmpty() && ClientProgress.isGuideReached(nodeKey);
    }

    /** Whether the referenced Minecraft advancement ({@code ns:path}) is currently completed for this player. */
    public static boolean isAdvancementDone(@Nullable String advancementId) {
        return advancementId != null && !advancementId.isEmpty() && ClientProgress.isAdvancementDone(advancementId);
    }

    /** Evaluates a {@code PageConditions} expression ({@code advancement:}, {@code reached:}, {@code done:}, ...). */
    public static boolean evalCondition(@Nullable String expr, @Nullable String nodeKey) {
        if (expr == null || expr.isBlank()) {
            return false;
        }
        return com.kuronami.guide.client.PageTargets.conditionHolds(nodeKey, expr);
    }

    /** The current soft-progress entry key for {@code bookId}, or empty when none is active/unreached. */
    public static Optional<String> softGuideCurrent(@Nullable String bookId) {
        return Optional.ofNullable(ClientProgress.softGuideCurrent(bookId));
    }

    /** Whether {@code nodeKey}'s {@code unknown_icon} / {@code unknown_title} placeholder is active right now. */
    public static boolean isUnknownActive(@Nullable String nodeKey) {
        if (nodeKey == null || nodeKey.isEmpty()) {
            return false;
        }
        ClientModel model = ClientProgress.model();
        ClientModel.Node node = model == null ? null : model.nodesByKey.get(nodeKey);
        return node != null && ClientProgress.isUnknownActive(node);
    }

    /** The texture resource id of {@code nodeKey}'s active conditional {@code stamp}, or empty when none match. */
    public static Optional<String> activeStampTexture(@Nullable String nodeKey) {
        if (nodeKey == null || nodeKey.isEmpty()) {
            return Optional.empty();
        }
        ClientModel model = ClientProgress.model();
        ClientModel.Node node = model == null ? null : model.nodesByKey.get(nodeKey);
        com.kuronami.guide.client.EntryCodex.StampSpec stamp =
                node == null ? null : ClientProgress.activeStamp(node);
        return stamp == null || stamp.texture().isBlank() ? Optional.empty() : Optional.of(stamp.texture());
    }

    /** Optional one-line subtitle of {@code chapterId}, or {@code ""} when unset or unsynced. */
    public static String chapterSubtitle(@Nullable String chapterId) {
        if (chapterId == null || chapterId.isBlank()) {
            return "";
        }
        ClientModel model = ClientProgress.model();
        if (model == null) {
            return "";
        }
        for (ClientModel.Chapter chapter : model.chapters) {
            if (chapter.id.equals(chapterId)) {
                return chapter.subtitle == null ? "" : chapter.subtitle.getString();
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ building the views

    private static BookView bookView(ClientModel model, String bookId, List<ClientModel.Chapter> chapters) {
        ClientModel.BookMeta meta = model.bookMeta(bookId);
        List<ChapterView> chapterViews = new ArrayList<>(chapters.size());
        for (ClientModel.Chapter chapter : chapters) {
            List<EntryView> entries = new ArrayList<>(chapter.nodes.size());
            for (ClientModel.Node node : chapter.nodes.values()) {
                if (ClientProgress.visible(node.key)) {
                    entries.add(entryView(model, node));
                }
            }
            chapterViews.add(new ChapterView(chapter.id, chapter.bookId,
                    chapter.title == null ? chapter.id : chapter.title.getString(),
                    chapter.displayIcon(), ClientProgress.chapterHidden(chapter.id), entries));
        }
        return new BookView(bookId,
                meta == null ? bookId : meta.title(),
                model.bookIcon(bookId),
                meta == null ? "column" : meta.pageLayout(),
                meta == null || meta.openWithoutBook(),
                chapterViews);
    }

    private static EntryView entryView(ClientModel model, ClientModel.Node node) {
        ClientModel.Chapter chapter = model.chapterOf.get(node.key);
        String bookId = chapter == null ? null : chapter.bookId;
        boolean readByDefault = node.readByDefault;
        com.kuronami.guide.progress.ProgressRules.State state = ClientProgress.state(node.key);
        return new EntryView(
                node.key,
                chapter == null ? null : chapter.id,
                bookId,
                node.title == null ? node.id : node.title.getString(),
                node.subtitle == null ? null : node.subtitle.getString(),
                node.icon.copy(),
                state == null ? "" : state.name().toLowerCase(Locale.ROOT),
                ClientProgress.visible(node.key),
                BookReadState.get().isRead(node.key, readByDefault),
                bookId != null && BookBookmarks.get().contains(bookId, node.key),
                node.descriptionText);
    }

    private static boolean chapterShown(ClientModel.Chapter chapter) {
        return chapter != null && !ClientProgress.chapterAlwaysHidden(chapter.id);
    }

    /** A window of {@code text} around the first match of {@code needle} (already lower case), or null. */
    @Nullable
    private static String snippet(String text, String needle) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int at = text.toLowerCase(Locale.ROOT).indexOf(needle);
        if (at < 0) {
            return null;
        }
        int start = Math.max(0, at - SNIPPET_RADIUS);
        int end = Math.min(text.length(), at + needle.length() + SNIPPET_RADIUS);
        String window = text.substring(start, end).replace('\n', ' ').trim();
        return (start > 0 ? "…" : "") + window + (end < text.length() ? "…" : "");
    }

    private static String firstLine(String text) {
        if (text == null) {
            return "";
        }
        int newline = text.indexOf('\n');
        String line = (newline < 0 ? text : text.substring(0, newline)).trim();
        return line.length() > 80 ? line.substring(0, 80) + "…" : line;
    }
}
