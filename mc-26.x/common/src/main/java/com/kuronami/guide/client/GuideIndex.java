package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The item-to-page index used by the guide key. It depends on the model and the recipe manager, never on progress, so
 * it is built once per generation instead of on every sync. Whether the player may open a page does depend on progress
 * (a hidden chapter unlocks, a node becomes visible), so the index keeps every candidate and the caller checks that when
 * the key is pressed. The parsing is injected and needs no Minecraft classes.
 */
final class GuideIndex {

    private GuideIndex() {
    }

    /**
     * A node's already parsed description (built with the model), its task subject items, its primary subjects
     * (the icon, a page's own subject) and its chapter.
     */
    record Page(String key, String chapter, List<FtbText.Line> description, boolean reading, List<String> subjects,
                List<String> primarySubjects) {
        Page(String key, String chapter, List<FtbText.Line> description, boolean reading) {
            this(key, chapter, description, reading, List.of(), List.of());
        }

        /**
         * The old one-subject-list shape: for a reading page those subjects were the strongest claim it had, so
         * they become primary; for a quest they were its tasks, which stay the weakest.
         */
        Page(String key, String chapter, List<FtbText.Line> description, boolean reading, List<String> subjects) {
            this(key, chapter, description, reading,
                    reading ? List.of() : subjects,
                    reading ? subjects : List.of());
        }
    }

    /** A page that names an item, kept with its chapter so visibility can be checked at lookup time. */
    record Ref(String key, String chapter) {
    }

    /**
     * Items named in a description (or owned by a node's icon / item tasks) to every page that covers them, in the
     * order they should be tried. Six buckets, strongest first:
     * <ol>
     *   <li>reading pages whose icon or spotlight names the item;</li>
     *   <li>reading pages that show it in an item grid or embed, or whose tasks want it;</li>
     *   <li>reading pages that only mention it in the body;</li>
     *   <li>quests whose icon or spotlight names it;</li>
     *   <li>quests that show or mention it;</li>
     *   <li>quests whose tasks want it (regardless of completion state, so the guide key keeps working after a
     *       quest is finished).</li>
     * </ol>
     * Within a bucket the page definition order wins, and every lower candidate stays behind the higher ones, so a
     * page that is locked or hidden falls through to the next candidate at lookup time.
     */
    static Map<String, List<Ref>> byItem(List<Page> pages, Function<String, Collection<String>> recipeItems) {
        List<Map<String, List<Ref>>> buckets = new ArrayList<>(6);
        for (int i = 0; i < 6; i++) {
            buckets.add(new LinkedHashMap<>());
        }
        for (Page page : pages) {
            Ref ref = new Ref(page.key(), page.chapter());
            GuideItems.Categorized tokens = page.description() == null || page.description().isEmpty()
                    ? new GuideItems.Categorized(List.of(), List.of(), List.of())
                    : GuideItems.categorize(page.description(), recipeItems);
            List<String> primary = new ArrayList<>();
            if (page.primarySubjects() != null) {
                primary.addAll(page.primarySubjects());
            }
            primary.addAll(tokens.primary());
            List<String> subjects = page.subjects() == null ? List.of() : page.subjects();
            if (page.reading()) {
                addAll(buckets.get(0), primary, ref);
                addAll(buckets.get(1), tokens.featured(), ref);
                addAll(buckets.get(1), subjects, ref);
                addAll(buckets.get(2), tokens.mentioned(), ref);
            } else {
                addAll(buckets.get(3), primary, ref);
                addAll(buckets.get(4), tokens.featured(), ref);
                addAll(buckets.get(4), tokens.mentioned(), ref);
                addAll(buckets.get(5), subjects, ref);
            }
        }
        Map<String, List<Ref>> byItem = new LinkedHashMap<>();
        for (Map<String, List<Ref>> bucket : buckets) {
            for (var entry : bucket.entrySet()) {
                for (Ref ref : entry.getValue()) {
                    addUnique(byItem, entry.getKey(), ref);
                }
            }
        }
        return byItem;
    }

    private static void addAll(Map<String, List<Ref>> map, List<String> specs, Ref ref) {
        for (String spec : specs) {
            if (spec != null && !spec.isBlank()) {
                addUnique(map, spec, ref);
            }
        }
    }

    private static void addUnique(Map<String, List<Ref>> map, String key, Ref ref) {
        List<Ref> refs = map.computeIfAbsent(key, k -> new ArrayList<>());
        if (!refs.contains(ref)) {
            refs.add(ref);
        }
    }

    /** The first page for this item the player can open now, or null. */
    static String firstOpenable(String id, Map<String, List<Ref>> byItem, Predicate<Ref> openable) {
        for (Ref ref : byItem.getOrDefault(id, List.of())) {
            if (openable.test(ref)) {
                return ref.key();
            }
        }
        return null;
    }

    /**
     * Whether the cached index still answers for this generation. A null recipe generation means recipes were not
     * loaded when asked, so the result is never fixed to that state and can be built again once they arrive.
     */
    static boolean fresh(Object builtModel, Object builtRecipes, Object model, Object recipes) {
        return builtRecipes != null && builtModel == model && builtRecipes == recipes;
    }

    /** The guide key reads the explanation first; the open key keeps the old wants-first order. */
    static String pickFor(String id, List<String> wants, List<String> tags, Map<String, List<Ref>> byItem,
            Predicate<Ref> openable, boolean preferGuide) {
        return pickFor(id, wants, tags, byItem, openable, preferGuide, key -> true);
    }

    /**
     * The same pick with a per-node gate for the guide path ({@code features.lookup_key}): on the guide key a node
     * whose book turned lookup off is never picked — not from the wants, the tags, or the explanation index. The
     * open key ({@code preferGuide} false) keeps its old wants-first behaviour.
     */
    static String pickFor(String id, List<String> wants, List<String> tags, Map<String, List<Ref>> byItem,
            Predicate<Ref> openable, boolean preferGuide, Predicate<String> lookupAllowed) {
        Predicate<Ref> gate = preferGuide && lookupAllowed != null
                ? ref -> openable.test(ref) && lookupAllowed.test(ref.key())
                : openable;
        if (preferGuide) {
            String page = firstOpenable(id, byItem, gate);
            if (page != null) {
                return page;
            }
        }
        List<String> keptWants = preferGuide && lookupAllowed != null
                ? wants.stream().filter(lookupAllowed).toList() : wants;
        if (!keptWants.isEmpty()) {
            return keptWants.get(0);
        }
        List<String> keptTags = preferGuide && lookupAllowed != null
                ? tags.stream().filter(lookupAllowed).toList() : tags;
        if (!keptTags.isEmpty()) {
            return keptTags.get(0);
        }
        return firstOpenable(id, byItem, gate);
    }
}
