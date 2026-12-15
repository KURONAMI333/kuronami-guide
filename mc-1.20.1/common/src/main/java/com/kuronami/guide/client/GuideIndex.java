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

    /** A node's already parsed description (built with the model), its subject items (icon/tasks) and its chapter. */
    record Page(String key, String chapter, List<FtbText.Line> description, boolean reading, List<String> subjects) {
        Page(String key, String chapter, List<FtbText.Line> description, boolean reading) {
            this(key, chapter, description, reading, List.of());
        }
    }

    /** A page that names an item, kept with its chapter so visibility can be checked at lookup time. */
    record Ref(String key, String chapter) {
    }

    /**
     * Items named in a description (or owned by a node's icon / item tasks) to every page that covers them, in the
     * order they should be tried: reading pages first, then quests that mention the item in text, then quests whose
     * icon or task targets the item (regardless of completion state, so the guide key keeps working after a quest is
     * finished).
     */
    static Map<String, List<Ref>> byItem(List<Page> pages, Function<String, Collection<String>> recipeItems) {
        Map<String, List<Ref>> readings = new LinkedHashMap<>();
        Map<String, List<Ref>> mentions = new LinkedHashMap<>();
        Map<String, List<Ref>> subjects = new LinkedHashMap<>();
        for (Page page : pages) {
            Ref ref = new Ref(page.key(), page.chapter());
            if (!page.description().isEmpty()) {
                Map<String, List<Ref>> target = page.reading() ? readings : mentions;
                for (String spec : GuideItems.itemsFromLines(page.description(), recipeItems)) {
                    addUnique(target, spec, ref);
                }
            }
            if (page.subjects() != null && !page.subjects().isEmpty()) {
                Map<String, List<Ref>> target = page.reading() ? readings : subjects;
                for (String spec : page.subjects()) {
                    if (spec != null && !spec.isBlank()) {
                        addUnique(target, spec, ref);
                    }
                }
            }
        }
        for (var mention : mentions.entrySet()) {
            for (Ref ref : mention.getValue()) {
                addUnique(readings, mention.getKey(), ref);
            }
        }
        for (var subject : subjects.entrySet()) {
            for (Ref ref : subject.getValue()) {
                addUnique(readings, subject.getKey(), ref);
            }
        }
        return readings;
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
