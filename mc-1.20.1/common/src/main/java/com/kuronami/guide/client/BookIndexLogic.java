package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules.State;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * The spread index's pure half: which book a chapter belongs to, which chapters a book holds, how its pages
 * divide and filter, and the one mark each row carries. Kept off the screen so it can be tested without a
 * client; {@link BookSpreadIndexScreen} draws what these helpers decide.
 */
final class BookIndexLogic {

    private BookIndexLogic() {
    }

    /** The book a chapter belongs to: its own book, else its group (imported books name the group). */
    static String effectiveBookId(@Nullable ClientModel.Chapter chapter) {
        if (chapter == null) {
            return null;
        }
        return chapter.bookId != null ? chapter.bookId : chapter.group;
    }

    /** The form of one book, or null without a model. */
    static ClientModel.BookMeta metaOf(@Nullable ClientModel m, @Nullable String bookId) {
        return m == null ? null : m.bookMeta(bookId);
    }

    /** The index layout that opens here ({@code spread}, {@code index} or {@code book_tree}), or null for the tree. */
    static String indexLayoutOf(@Nullable ClientModel m, @Nullable String bookId) {
        ClientModel.BookMeta book = metaOf(m, bookId);
        if (book == null) {
            return null;
        }
        String layout = indexLayoutOf(book.indexLayout());
        if (layout != null) {
            return layout;
        }
        if (book.overview() != null) {
            return book.overview();
        }
        if (m != null) {
            for (ClientModel.Chapter ch : chaptersOf(m, bookId, null)) {
                if (ch.overview != null) {
                    return ch.overview;
                }
            }
        }
        return null;
    }

    /** The same from one layout name, so the routing is checked without a client model. */
    static String indexLayoutOf(@Nullable String layout) {
        return routesToIndex(layout) ? layout : null;
    }

    /** Whether an index layout opens on the spread index instead of the tree. */
    static boolean routesToIndex(@Nullable String indexLayout) {
        return "spread".equals(indexLayout) || "index".equals(indexLayout) || isBookTree(indexLayout)
                || "gallery".equals(indexLayout) || "catalog".equals(indexLayout) || "list".equals(indexLayout);
    }

    /** Canonical screen route for opening one book from any client entry point. */
    enum BookRoute {
        CUSTOM_SCREEN,
        CANVAS,
        SCROLL,
        SIDEBAR,
        SPLIT,
        SPREAD_INDEX,
        TREE
    }

    /**
     * Resolves which screen opens for a book in canonical priority order:
     * custom screen → canvas → scroll → sidebar → split → spread/overview index → tree.
     * Pure Java so all entry points share one routing policy and unit tests cover every case.
     */
    static BookRoute resolveBookRoute(@Nullable String customScreen, boolean isCanvas,
                                      @Nullable String shellStyle, boolean splitLayout,
                                      @Nullable String indexLayout) {
        if (customScreen != null && !customScreen.isBlank()) {
            return BookRoute.CUSTOM_SCREEN;
        }
        if (isCanvas) {
            return BookRoute.CANVAS;
        }
        if ("scroll".equals(shellStyle)) {
            return BookRoute.SCROLL;
        }
        if ("sidebar".equals(shellStyle)) {
            return BookRoute.SIDEBAR;
        }
        if (splitLayout) {
            return BookRoute.SPLIT;
        }
        if (indexLayout != null && !indexLayout.isBlank()) {
            return BookRoute.SPREAD_INDEX;
        }
        return BookRoute.TREE;
    }

    /** Whether the spread index draws the book's chapters as one 2D tree map instead of rows. */
    static boolean isBookTree(@Nullable String indexLayout) {
        return "book_tree".equals(indexLayout);
    }

    /** The theme a book's sheet is drawn in: the book's own when it names one, else the player's, never over contrast. */
    static String effectiveTheme(@Nullable ClientModel.BookMeta book) {
        String theme = book != null && Themes.isKnown(book.theme()) ? book.theme() : ClientConfig.theme();
        return Themes.effective(theme, ClientConfig.highContrast());
    }

    /** The chapters of one book, in book order; a missing book id falls back to the first chapter's book. */
    static List<ClientModel.Chapter> chaptersOf(ClientModel m, @Nullable String bookId, @Nullable String chapterId) {
        return chaptersOf(m, bookId, chapterId, ClientProgress::chapterAlwaysHidden);
    }

    /**
     * The same list with the pack's {@code always_hidden} chapters left out, as the rail leaves them out: a hidden
     * chapter never reaches the spread index (its rows, its entries, the flat flow and the book's progress alike).
     */
    static List<ClientModel.Chapter> chaptersOf(ClientModel m, @Nullable String bookId, @Nullable String chapterId,
                                                Predicate<String> alwaysHidden) {
        String wanted = bookId;
        if (wanted == null && chapterId != null) {
            ClientModel.Chapter named = m.chapters.stream().filter(c -> c.id.equals(chapterId)).findFirst().orElse(null);
            wanted = effectiveBookId(named);
        }
        if (wanted == null && !m.chapters.isEmpty()) {
            wanted = effectiveBookId(m.chapters.get(0));
        }
        List<ClientModel.Chapter> out = new ArrayList<>();
        for (ClientModel.Chapter chapter : m.chapters) {
            if (java.util.Objects.equals(effectiveBookId(chapter), wanted)
                    || java.util.Objects.equals(chapter.bookId, wanted)
                    || java.util.Objects.equals(chapter.group, wanted)) {
                out.add(chapter);
            }
        }
        return withoutAlwaysHidden(out, chapter -> chapter.id, alwaysHidden);
    }

    /** One book the library card shows: its id, its title, and the chapters a player can open in it. */
    record VisibleBook(String bookId, String title, List<ClientModel.Chapter> chapters) {
    }

    /**
     * Every book holding at least one chapter that is not {@code always_hidden}, in first-chapter order: a book
     * the player cannot open anywhere gets no card. The library is the chooser among exactly these.
     */
    static List<VisibleBook> visibleBooks(@Nullable ClientModel m) {
        return visibleBooks(m, ClientProgress::chapterAlwaysHidden);
    }

    static List<VisibleBook> visibleBooks(@Nullable ClientModel m, Predicate<String> alwaysHidden) {
        Map<String, List<ClientModel.Chapter>> byBook = new LinkedHashMap<>();
        if (m != null) {
            for (ClientModel.Chapter chapter : m.chapters) {
                String bookId = effectiveBookId(chapter);
                if (bookId == null || alwaysHidden.test(chapter.id)) {
                    continue;
                }
                byBook.computeIfAbsent(bookId, k -> new ArrayList<>()).add(chapter);
            }
        }
        List<VisibleBook> out = new ArrayList<>(byBook.size());
        for (Map.Entry<String, List<ClientModel.Chapter>> entry : byBook.entrySet()) {
            ClientModel.BookMeta meta = m.bookMeta(entry.getKey());
            String title = meta != null && meta.title() != null && !meta.title().isEmpty()
                    ? meta.title() : entry.getKey();
            out.add(new VisibleBook(entry.getKey(), title, List.copyOf(entry.getValue())));
        }
        return out;
    }

    /**
     * The visible books that want a button on the inventory shelf ({@code features.inventory_button}, on unless the
     * author turned it off). A book with no known form keeps the old behaviour and gets its button.
     */
    static List<VisibleBook> shelfBooks(@Nullable ClientModel m) {
        return shelfBooks(m, ClientProgress::chapterAlwaysHidden);
    }

    static List<VisibleBook> shelfBooks(@Nullable ClientModel m, Predicate<String> alwaysHidden) {
        return shelfBooks(visibleBooks(m, alwaysHidden),
                bookId -> m == null ? null : m.bookMeta(bookId));
    }

    /** The same over an already-built book list and form lookup, so the filter is checked without a client. */
    static List<VisibleBook> shelfBooks(List<VisibleBook> books, Function<String, ClientModel.BookMeta> metaOf) {
        List<VisibleBook> out = new ArrayList<>(books.size());
        for (VisibleBook book : books) {
            ClientModel.BookMeta meta = metaOf.apply(book.bookId());
            if (meta == null || meta.inventoryButton()) {
                out.add(book);
            }
        }
        return List.copyOf(out);
    }

    /**
     * The visible books that may open without their item ({@code features.open_without_book}, true unless the
     * author turned it off): the key and the inventory button open exactly these.
     */
    static List<VisibleBook> openableBooks(@Nullable ClientModel m) {
        return openableBooks(visibleBooks(m), bookId -> m == null ? null : m.bookMeta(bookId));
    }

    /** The same over an already-built book list and form lookup, so the filter is checked without a client. */
    static List<VisibleBook> openableBooks(List<VisibleBook> books, Function<String, ClientModel.BookMeta> metaOf) {
        List<VisibleBook> openable = new ArrayList<>();
        for (VisibleBook book : books) {
            ClientModel.BookMeta meta = metaOf.apply(book.bookId());
            if (meta == null || meta.openWithoutBook()) {
                openable.add(book);
            }
        }
        return openable;
    }

    /**
     * Whether this book may be opened from its item ({@code features.book_item}, on unless the author turned it
     * off). A book with no known form keeps the old behaviour and may open.
     */
    static boolean allowsBookItem(@Nullable ClientModel.BookMeta meta) {
        return meta == null || meta.bookItem();
    }

    /** Whether the book with this id may be opened from its item; without a model the item still opens. */
    static boolean allowsBookItem(@Nullable ClientModel m, @Nullable String bookId) {
        return m == null || allowsBookItem(m.bookMeta(bookId));
    }

    /** The books that may open from an item ({@code features.book_item}): the item-library filter. */
    static List<VisibleBook> itemOpenableBooks(List<VisibleBook> books, Function<String, ClientModel.BookMeta> metaOf) {
        List<VisibleBook> openable = new ArrayList<>();
        for (VisibleBook book : books) {
            if (allowsBookItem(metaOf.apply(book.bookId()))) {
                openable.add(book);
            }
        }
        return openable;
    }

    /**
     * Whether a chapter's skill header (level, experience bar, points, respec/exchange) may draw at all
     * ({@code features.points}): a book with points off shows no XP bar and no points for its chapters.
     */
    static boolean pointsHeaderShown(@Nullable ClientModel.BookFeatures features) {
        return features == null || features.points();
    }

    /**
     * Whether a book shows its entries' task progress (the claim, done and n/m marks): on unless the author
     * turned both tasks and the progress bar off, as the guidebook and minimal presets do.
     */
    static boolean chapterProgressShown(@Nullable ClientModel.BookFeatures features) {
        return features == null || chapterProgressShown(features.tasks(), features.progressBar());
    }

    /** The same from the two switches, so the rule is checked without a client model. */
    static boolean chapterProgressShown(boolean tasks, boolean progressBar) {
        return tasks || progressBar;
    }

    /** Whether a book's settings are only the reader's: no tasks and no HUD, so quest-only rows are left out. */
    static boolean isReadingOnlySettings(@Nullable ClientModel.BookFeatures f) {
        return f != null && !f.tasks() && !f.hud();
    }

    /** Whether a breadcrumb trimmed to its room still says something: false when only ellipses are left. */
    static boolean crumbHasText(@Nullable String trimmed) {
        if (trimmed == null) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c != '.' && c != '…' && c != ' ') {
                return true;
            }
        }
        return false;
    }

    /** The items whose id the predicate does not hide, in order. */
    static <T> List<T> withoutAlwaysHidden(List<T> items, Function<? super T, String> idOf,
                                           @Nullable Predicate<String> alwaysHidden) {
        if (alwaysHidden == null) {
            return List.copyOf(items);
        }
        List<T> out = new ArrayList<>(items.size());
        for (T item : items) {
            if (!alwaysHidden.test(idOf.apply(item))) {
                out.add(item);
            }
        }
        return List.copyOf(out);
    }

    /**
     * How many rows of {@code rowH} at {@code rowGap} pitch fit from the first row's top {@code startY} down to the
     * footer's top {@code footerY}: the last row's bottom ends at or above the footer, never underneath it.
     */
    static int rowCapacity(int startY, int footerY, int rowH, int rowGap) {
        int step = Math.max(1, rowH + rowGap);
        return Math.max(1, (footerY - startY + rowGap) / step);
    }

    /**
     * Orders one chapter's visible entries deterministically for both {@code soft_progress} traversal and
     * {@code spread}/{@code index} listings:
     * <ul>
     *   <li>When at least one dependency edge connects two visible entries in the chapter (a 2D tree), runs Kahn's
     *       topological sort breaking zero-in-degree ties by {@code (x, y, key)} so an upper branch never overtakes
     *       its entry root. Any remaining cycle members are appended in {@code (x, y, key)} order so no entry is
     *       ever dropped.</li>
     *   <li>When no in-chapter dependency edges exist (a flat catalog grid), preserves classic {@code (y, x, key)}
     *       row-major order.</li>
     * </ul>
     */
    static <T> List<T> orderNodes(List<T> nodes,
                                  Function<? super T, String> keyOf,
                                  ToDoubleFunction<? super T> xOf,
                                  ToDoubleFunction<? super T> yOf,
                                  Function<? super T, ? extends Collection<String>> requireKeysOf) {
        if (nodes == null || nodes.size() <= 1) {
            return nodes == null ? List.of() : List.copyOf(nodes);
        }
        Map<String, T> byKey = new LinkedHashMap<>(nodes.size() * 2);
        List<T> unkeyed = new ArrayList<>();
        for (T node : nodes) {
            if (node == null) {
                continue;
            }
            String key = keyOf.apply(node);
            if (key == null) {
                unkeyed.add(node);
            } else {
                byKey.putIfAbsent(key, node);
            }
        }
        List<T> unique = new ArrayList<>(byKey.values());
        unique.addAll(unkeyed);
        if (unique.size() <= 1) {
            return List.copyOf(unique);
        }

        Map<String, List<String>> children = new HashMap<>(byKey.size() * 2);
        Map<String, Integer> inDegree = new HashMap<>(byKey.size() * 2);
        for (String key : byKey.keySet()) {
            inDegree.put(key, 0);
        }
        int edgeCount = 0;
        for (Map.Entry<String, T> entry : byKey.entrySet()) {
            String key = entry.getKey();
            Collection<String> reqs = requireKeysOf.apply(entry.getValue());
            if (reqs == null || reqs.isEmpty()) {
                continue;
            }
            Set<String> seenParents = new HashSet<>();
            for (String parent : reqs) {
                if (parent == null || parent.equals(key) || !byKey.containsKey(parent) || !seenParents.add(parent)) {
                    continue;
                }
                children.computeIfAbsent(parent, k -> new ArrayList<>()).add(key);
                inDegree.put(key, inDegree.get(key) + 1);
                edgeCount++;
            }
        }

        Comparator<T> byYX = Comparator.<T>comparingDouble(yOf)
                .thenComparingDouble(xOf)
                .thenComparing(n -> {
                    String k = keyOf.apply(n);
                    return k == null ? "" : k;
                });
        if (edgeCount == 0) {
            unique.sort(byYX);
            return List.copyOf(unique);
        }

        Comparator<String> byXYKey = (a, b) -> {
            T na = byKey.get(a);
            T nb = byKey.get(b);
            int cmp = Double.compare(xOf.applyAsDouble(na), xOf.applyAsDouble(nb));
            if (cmp != 0) {
                return cmp;
            }
            cmp = Double.compare(yOf.applyAsDouble(na), yOf.applyAsDouble(nb));
            return cmp != 0 ? cmp : a.compareTo(b);
        };
        PriorityQueue<String> ready = new PriorityQueue<>(byXYKey);
        for (Map.Entry<String, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(entry.getKey());
            }
        }
        List<T> ordered = new ArrayList<>(unique.size());
        Set<String> emitted = new HashSet<>(byKey.size() * 2);
        while (!ready.isEmpty()) {
            String key = ready.poll();
            if (!emitted.add(key)) {
                continue;
            }
            ordered.add(byKey.get(key));
            List<String> next = children.get(key);
            if (next != null) {
                for (String child : next) {
                    int deg = inDegree.get(child) - 1;
                    inDegree.put(child, deg);
                    if (deg == 0) {
                        ready.add(child);
                    }
                }
            }
        }
        if (emitted.size() < byKey.size()) {
            List<String> cycleLeft = new ArrayList<>(byKey.size() - emitted.size());
            for (String key : byKey.keySet()) {
                if (!emitted.contains(key)) {
                    cycleLeft.add(key);
                }
            }
            cycleLeft.sort(byXYKey);
            for (String key : cycleLeft) {
                ordered.add(byKey.get(key));
            }
        }
        if (!unkeyed.isEmpty()) {
            unkeyed.sort(Comparator.<T>comparingDouble(xOf).thenComparingDouble(yOf));
            ordered.addAll(unkeyed);
        }
        return List.copyOf(ordered);
    }

    /** Convenience overload ordering {@link ClientModel.Node} instances within a chapter. */
    static List<ClientModel.Node> orderChapterNodes(List<ClientModel.Node> nodes) {
        return orderNodes(nodes, n -> n.key, n -> n.x, n -> n.y, n -> n.requireKeys);
    }

    // ------------------------------------------------------------------ soft guide

    /** How a chapter stands in a soft-progress book: no guidance quests, holding the next stop, or all reached. */
    enum SoftChapterState { NONE, CURRENT, REACHED }

    /** One quest offered to the soft guide: its key, its chapter, and whether it carries a {@code reached_when}. */
    record SoftGuideEntry(String key, String chapterId, boolean hasReachedWhen) {
    }

    /** The next stop and each chapter's soft mark, computed from the entries and the server's reached keys. */
    record SoftGuideState(@Nullable String currentKey, @Nullable String currentChapterId,
                          Map<String, SoftChapterState> chapterStates) {
        public SoftChapterState chapterState(String chapterId) {
            SoftChapterState state = chapterStates.get(chapterId);
            return state == null ? SoftChapterState.NONE : state;
        }
    }

    /** The first guiding quest not yet reached is the next stop; chapters follow from that stop and their reached sets. */
    static SoftGuideState softGuideCurrent(List<SoftGuideEntry> entries, Predicate<String> isReached) {
        SoftGuideEntry current = null;
        if (entries != null) {
            for (SoftGuideEntry entry : entries) {
                if (entry != null && entry.hasReachedWhen() && !isReached.test(entry.key())) {
                    current = entry;
                    break;
                }
            }
        }
        Map<String, Integer> guided = new LinkedHashMap<>();
        Map<String, Integer> reachedCount = new LinkedHashMap<>();
        if (entries != null) {
            for (SoftGuideEntry entry : entries) {
                if (entry == null || !entry.hasReachedWhen()) {
                    continue;
                }
                guided.merge(entry.chapterId(), 1, Integer::sum);
                if (isReached.test(entry.key())) {
                    reachedCount.merge(entry.chapterId(), 1, Integer::sum);
                }
            }
        }
        Map<String, SoftChapterState> states = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : guided.entrySet()) {
            String chapterId = e.getKey();
            int total = e.getValue();
            int reached = reachedCount.getOrDefault(chapterId, 0);
            SoftChapterState state;
            if (total <= 0) {
                state = SoftChapterState.NONE;
            } else if (current != null && java.util.Objects.equals(current.chapterId(), chapterId)) {
                state = SoftChapterState.CURRENT;
            } else if (reached >= total) {
                state = SoftChapterState.REACHED;
            } else {
                state = SoftChapterState.NONE;
            }
            states.put(chapterId, state);
        }
        if (current != null && !states.containsKey(current.chapterId())) {
            states.put(current.chapterId(), SoftChapterState.CURRENT);
        }
        return new SoftGuideState(current == null ? null : current.key(),
                current == null ? null : current.chapterId(), Map.copyOf(states));
    }

    /** The same over a parsed model: each chapter's nodes in book order become the guide entries. */
    static SoftGuideState softGuideOf(List<ClientModel.Chapter> chapters,
                                      Function<ClientModel.Chapter, List<ClientModel.Node>> nodesOf,
                                      Predicate<String> isReached) {
        List<SoftGuideEntry> entries = new ArrayList<>();
        if (chapters != null) {
            for (ClientModel.Chapter chapter : chapters) {
                List<ClientModel.Node> nodes = nodesOf == null ? null : nodesOf.apply(chapter);
                if (nodes == null) {
                    continue;
                }
                for (ClientModel.Node node : nodes) {
                    if (node != null) {
                        entries.add(new SoftGuideEntry(node.key, chapter.id, node.hasReachedWhen));
                    }
                }
            }
        }
        return softGuideCurrent(entries, isReached);
    }

    /**
     * Which chapter the soft index opens first: an explicit chapter argument wins, then the chapter of the next
     * stop when it differs from the last shown soft chapter, then the remembered chapter, then the first chapter.
     */
    @Nullable
    static String pickSoftGuideChapter(@Nullable String chapterIdParam, @Nullable String lastSoftChapterId,
                                       @Nullable String currentSoftChapterId, @Nullable String rememberedChapterId,
                                       List<String> availableChapterIds) {
        if (availableChapterIds == null || availableChapterIds.isEmpty()) {
            return chapterIdParam;
        }
        if (chapterIdParam != null && availableChapterIds.contains(chapterIdParam)) {
            return chapterIdParam;
        }
        if (currentSoftChapterId != null && availableChapterIds.contains(currentSoftChapterId)
                && !currentSoftChapterId.equals(lastSoftChapterId)) {
            return currentSoftChapterId;
        }
        if (rememberedChapterId != null && availableChapterIds.contains(rememberedChapterId)) {
            return rememberedChapterId;
        }
        return availableChapterIds.get(0);
    }

    // ------------------------------------------------------------------ pure helpers

    /** One chapter's counts: how many entries it holds, finished, claimable and not yet opened. */
    record Stats(int total, int done, int claim, int unread) {
    }

    /** Which mark a chapter row carries, in the order they are shown. */
    enum ChapterBadge { CLAIM, UNREAD, DONE, PROGRESS }

    /** Which mark an entry row carries. */
    enum EntryBadge { LOCKED, CLAIM, DONE, UNREAD, NONE }

    /** Counts a chapter from its entry states and read flags, in step. */
    static Stats stats(List<State> states, List<Boolean> read) {
        int done = 0;
        int claim = 0;
        int unread = 0;
        int n = Math.min(states.size(), read.size());
        for (int i = 0; i < n; i++) {
            State state = states.get(i);
            if (state == State.DONE) {
                done++;
            } else if (state == State.CLAIM) {
                claim++;
            }
            if (!read.get(i)) {
                unread++;
            }
        }
        return new Stats(n, done, claim, unread);
    }

    /** The one mark a chapter row shows: claimable first, then unread, then finished, else its progress. */
    static ChapterBadge badgeFor(Stats stats) {
        if (stats.claim() > 0) {
            return ChapterBadge.CLAIM;
        }
        if (stats.unread() > 0) {
            return ChapterBadge.UNREAD;
        }
        if (stats.total() > 0 && stats.done() == stats.total()) {
            return ChapterBadge.DONE;
        }
        return ChapterBadge.PROGRESS;
    }

    /** The one mark an entry row shows, locked before everything else. */
    static EntryBadge entryBadge(State state, boolean read) {
        if (state == State.LOCKED || state == State.EXCLUDED) {
            return EntryBadge.LOCKED;
        }
        if (state == State.CLAIM) {
            return EntryBadge.CLAIM;
        }
        if (state == State.DONE) {
            return EntryBadge.DONE;
        }
        return read ? EntryBadge.NONE : EntryBadge.UNREAD;
    }

    /** How many pages {@code total} items make at {@code perPage} a page (never a page of nothing). */
    static int pageCount(int total, int perPage) {
        int per = Math.max(1, perPage);
        return total <= 0 ? 0 : (total + per - 1) / per;
    }

    /** A page brought back inside its pages. */
    static int clampPage(int page, int total, int perPage) {
        int pages = pageCount(total, perPage);
        return Math.max(0, Math.min(page, Math.max(0, pages - 1)));
    }

    /** The items on one page, in order. */
    static <T> List<T> pageSlice(List<T> items, int page, int perPage) {
        int per = Math.max(1, perPage);
        int clamped = clampPage(page, items.size(), per);
        int from = Math.min(items.size(), clamped * per);
        int to = Math.min(items.size(), from + per);
        return List.copyOf(items.subList(from, to));
    }

    /** The indexes of the titles a search keeps: case-insensitive contains, everything when the query is blank. */
    static List<Integer> matchingIndices(List<String> titles, @Nullable String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < titles.size(); i++) {
            if (q.isEmpty() || titles.get(i) != null
                    && titles.get(i).toLowerCase(Locale.ROOT).contains(q)) {
                out.add(i);
            }
        }
        return out;
    }

    /** Whether a key is among the unread of a set read by predicate (the read store's own counting, for tests). */
    static int unreadBy(List<String> keys, IntPredicate readAt) {
        int unseen = 0;
        for (int i = 0; i < keys.size(); i++) {
            if (!readAt.test(i)) {
                unseen++;
            }
        }
        return unseen;
    }

    /**
     * Whether a node participates in soft progression: true when the node itself declares {@code reached_when} or any
     * of its requirements declares {@code reached_when}. Pure catalog / free-browse entries return false so they stay
     * at full brightness rather than reading as unreached future milestones.
     */
    static boolean hasProgressCondition(boolean hasReachedWhen,
                                        @Nullable Collection<String> requireKeys,
                                        @Nullable Predicate<String> nodeHasReachedWhen) {
        if (hasReachedWhen) {
            return true;
        }
        if (requireKeys == null || requireKeys.isEmpty() || nodeHasReachedWhen == null) {
            return false;
        }
        for (String req : requireKeys) {
            if (req != null && nodeHasReachedWhen.test(req)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Soft-progress tile mark for {@link Tiles#bookTile}: {@code 2} for the current recommended stop, {@code 1} for a
     * reached stop, {@code -1} for an unreached stop that actually has a progress condition, and {@code 0} (full
     * brightness plain tile) for catalog / free-browse entries with no progress gate.
     */
    static int softNodeMark(boolean isCurrent, boolean isReached, boolean hasProgressCondition) {
        if (isCurrent) {
            return 2;
        }
        if (isReached) {
            return 1;
        }
        return hasProgressCondition ? -1 : 0;
    }
}
