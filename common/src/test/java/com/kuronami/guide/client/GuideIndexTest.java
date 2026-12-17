package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The explanation index follows the model and recipes, never progress. Whether a page can be opened is asked at lookup
 * time, so a chapter that unlocks later is found without rebuilding the index.
 */
class GuideIndexTest {

    private static final Predicate<GuideIndex.Ref> ALL = ref -> true;

    private static GuideIndex.Page page(String key, String body, boolean reading) {
        return new GuideIndex.Page(key, key.substring(0, key.indexOf('/')), FtbText.descriptionLines(body), reading);
    }

    private static String first(Map<String, List<GuideIndex.Ref>> byItem, String id) {
        return GuideIndex.firstOpenable(id, byItem, ALL);
    }

    @Test
    void hiddenPagesAreSkippedAtLookupAndFoundOnceTheyOpen() {
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(List.of(
                page("secret/page", "{item:minecraft:raw_iron}", true),
                page("open/page", "{item:minecraft:raw_iron}", true)), id -> List.of());
        Set<String> hiddenChapters = new HashSet<>(Set.of("secret"));
        Predicate<GuideIndex.Ref> openable = ref -> !hiddenChapters.contains(ref.chapter());
        assertEquals("open/page", GuideIndex.firstOpenable("minecraft:raw_iron", byItem, openable));
        hiddenChapters.clear();
        assertEquals("secret/page", GuideIndex.firstOpenable("minecraft:raw_iron", byItem, openable));
        assertNull(GuideIndex.firstOpenable("minecraft:raw_iron", byItem, ref -> false));
    }

    @Test
    void readingPageWinsOverAQuestThatMentionsTheItem() {
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(List.of(
                page("quest/first", "{item:minecraft:raw_iron}", false),
                page("guide/smelting", "{item:minecraft:raw_iron}", true)), id -> List.of());
        assertEquals("guide/smelting", first(byItem, "minecraft:raw_iron"));
        assertEquals("quest/first", GuideIndex.firstOpenable("minecraft:raw_iron", byItem,
                ref -> !ref.chapter().equals("guide")));
    }

    @Test
    void embeddedRecipeItemsAreIndexedFromTheAlreadyParsedLines() {
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(
                List.of(page("guide/smelting", "{embed:minecraft:iron_ingot}", true)),
                id -> id.equals("minecraft:iron_ingot")
                        ? List.of("minecraft:raw_iron", "minecraft:iron_ingot") : List.of());
        assertEquals("guide/smelting", first(byItem, "minecraft:raw_iron"));
        assertEquals("guide/smelting", first(byItem, "minecraft:iron_ingot"));
    }

    @Test
    void aPagesOwnSubjectOutranksAChapterSummaryThatMentionsTheItem() {
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(List.of(
                page("molta/summary", "{item:molta:crusher} {item_grid:molta:boiler,molta:crusher}", true),
                new GuideIndex.Page("molta/crusher", "molta", FtbText.descriptionLines(""), true,
                        List.of("molta:crusher"))), id -> List.of());
        assertEquals("molta/crusher", first(byItem, "molta:crusher"),
                "the page whose icon is the item explains it better than the summary");
        assertEquals("molta/summary", first(byItem, "molta:boiler"),
                "the summary still answers for an item only it names");
    }

    @Test
    void aLockedSubjectPageFallsBackToTheSummary() {
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(List.of(
                page("molta/summary", "{item:molta:crusher}", true),
                page("molta/crusher", "{spotlight:molta:crusher}", true)), id -> List.of());
        Predicate<GuideIndex.Ref> unlocked = ref -> !ref.key().equals("molta/crusher");
        assertEquals("molta/summary", GuideIndex.firstOpenable("molta:crusher", byItem, unlocked));
        assertEquals("molta/crusher", first(byItem, "molta:crusher"));
    }

    @Test
    void featuredBlocksOutrankBodyMentions() {
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(List.of(
                page("guide/mentioned", "See {item:minecraft:raw_iron}.", true),
                page("guide/grid", "{item_grid:minecraft:raw_iron}", true),
                page("guide/embed", "{embed:minecraft:iron_block}", true)), id ->
                id.equals("minecraft:iron_block") ? List.of("minecraft:raw_iron") : List.of());
        assertEquals(List.of("guide/grid", "guide/embed", "guide/mentioned"),
                byItem.get("minecraft:raw_iron").stream().map(GuideIndex.Ref::key).toList());
    }

    @Test
    void aNewModelOrRecipeGenerationRebuildsButAnUnloadedOneDoesNotFixTheIndex() {
        Object model = new Object();
        Object recipes = new Object();
        assertTrue(GuideIndex.fresh(model, recipes, model, recipes));
        assertFalse(GuideIndex.fresh(model, recipes, model, new Object()));
        assertFalse(GuideIndex.fresh(model, recipes, new Object(), recipes));
        assertFalse(GuideIndex.fresh(model, recipes, model, null));
    }

    @Test
    void guideKeyReadsThePageFirstWhileOpenKeyKeepsWantsFirst() {
        Map<String, List<GuideIndex.Ref>> byItem = Map.of("minecraft:raw_iron",
                List.of(new GuideIndex.Ref("guide/smelting", "guide")));
        assertEquals("quest/want", GuideIndex.pickFor("minecraft:raw_iron",
                List.of("quest/want"), List.of("quest/tag"), byItem, ALL, false));
        assertEquals("guide/smelting", GuideIndex.pickFor("minecraft:raw_iron",
                List.of("quest/want"), List.of("quest/tag"), byItem, ALL, true));
        assertEquals("quest/want", GuideIndex.pickFor("minecraft:raw_iron",
                List.of("quest/want"), List.of("quest/tag"), byItem, ref -> false, true));
        assertEquals("quest/tag", GuideIndex.pickFor("minecraft:raw_iron",
                List.of(), List.of("quest/tag"), byItem, ALL, false));
        assertNull(GuideIndex.pickFor("minecraft:coal", List.of(), List.of(), byItem, ALL, true));
    }

    @Test
    void nodeSubjectItemsStayReachableAfterQuestCompletion() {
        GuideIndex.Page completed = new GuideIndex.Page("fieldcraft/smelting", "fieldcraft",
                FtbText.descriptionLines("Plain text without item tokens."), false,
                List.of("minecraft:raw_iron", "minecraft:iron_ingot"));
        Map<String, List<GuideIndex.Ref>> byItem = GuideIndex.byItem(List.of(completed), id -> List.of());
        // wants is empty once the quest is completed, yet the guide key still opens its page
        assertEquals("fieldcraft/smelting",
                GuideIndex.pickFor("minecraft:raw_iron", List.of(), List.of(), byItem, ALL, true));
        assertEquals("fieldcraft/smelting",
                GuideIndex.pickFor("minecraft:iron_ingot", List.of(), List.of(), byItem, ALL, true));
    }
}
