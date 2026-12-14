package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The {@code {embed:...}} token's own grammar: legacy single ids, carousels, tags, categories and limits. */
class EmbedSpecTest {

    @Test
    void aSingleLegacyIdStaysABareId() {
        EmbedSpec spec = EmbedSpec.parse("minecraft:iron_pickaxe");
        assertEquals(1, spec.entries.size());
        assertEquals(EmbedSpec.Kind.RECIPE, spec.entries.get(0).kind());
        assertEquals("minecraft:iron_pickaxe", spec.entries.get(0).id());
        assertEquals(EmbedSpec.DEFAULT_LIMIT, spec.limit);
        assertEquals("minecraft:iron_pickaxe", spec.canonical());
    }

    @Test
    void commaSeparatedIdsWithSpacesFormACarousel() {
        EmbedSpec spec = EmbedSpec.parse("minecraft:a, test:b ,minecraft:c");
        assertEquals(3, spec.entries.size());
        assertEquals("minecraft:a", spec.entries.get(0).id());
        assertEquals("test:b", spec.entries.get(1).id());
        assertEquals("minecraft:c", spec.entries.get(2).id());
        assertEquals("minecraft:a,test:b,minecraft:c", spec.canonical());
    }

    @Test
    void aHashNamesAnItemTag() {
        EmbedSpec spec = EmbedSpec.parse("#forge:ingots/iron");
        assertEquals(1, spec.entries.size());
        assertEquals(EmbedSpec.Kind.TAG, spec.entries.get(0).kind());
        assertEquals("forge:ingots/iron", spec.entries.get(0).id());
        assertEquals("#forge:ingots/iron", spec.canonical());
    }

    @Test
    void typeAndItsCategoryAliasNameACategory() {
        EmbedSpec byType = EmbedSpec.parse("type:minecraft:smelting");
        assertEquals(EmbedSpec.Kind.CATEGORY, byType.entries.get(0).kind());
        assertEquals("minecraft:smelting", byType.entries.get(0).id());
        EmbedSpec byAlias = EmbedSpec.parse("category:minecraft:smelting");
        assertEquals(EmbedSpec.Kind.CATEGORY, byAlias.entries.get(0).kind());
        assertEquals("type:minecraft:smelting", byAlias.canonical());
    }

    @Test
    void limitClampsToOneThroughSixteenAndBadValuesKeepTheDefault() {
        assertEquals(1, EmbedSpec.parse("minecraft:a limit=0").limit);
        assertEquals(16, EmbedSpec.parse("minecraft:a limit=99").limit);
        assertEquals(4, EmbedSpec.parse("limit=4 minecraft:a").limit);
        assertEquals(EmbedSpec.DEFAULT_LIMIT, EmbedSpec.parse("minecraft:a limit=many").limit);
        assertEquals("minecraft:a limit=4", EmbedSpec.parse("minecraft:a limit=4").canonical());
    }

    @Test
    void invalidEntriesDropAndAnAllInvalidSpecIsEmpty() {
        EmbedSpec mixed = EmbedSpec.parse("minecraft:a,Test:Thing,minecraft:");
        assertEquals(1, mixed.entries.size());
        assertEquals("minecraft:a", mixed.entries.get(0).id());
        assertTrue(EmbedSpec.parse("https://example.com/x").isEmpty());
        assertTrue(EmbedSpec.parse("").isEmpty());
        assertTrue(EmbedSpec.parse("limit=4").isEmpty());
        assertTrue(EmbedSpec.parse("#").isEmpty());
    }

    @Test
    void duplicateEntriesKeepOnePlace() {
        EmbedSpec spec = EmbedSpec.parse("minecraft:a,minecraft:a");
        assertEquals(1, spec.entries.size());
    }

    @Test
    void aSpaceInsideAnIdIsRefusedInsteadOfGlued() {
        // "minecraft:stick extra" is one id with a stray word, not two entries: refuse it rather than glue it
        assertTrue(EmbedSpec.parse("minecraft:stick extra").isEmpty());
        assertTrue(EmbedSpec.parse("type:minecraft:smelting extra").isEmpty());
        // spaces around a comma and before a limit= option are still the separators they always were
        assertEquals(2, EmbedSpec.parse("minecraft:a, test:b").entries.size());
        assertEquals(4, EmbedSpec.parse("#c:ingots/iron limit=4").limit);
        assertEquals(1, EmbedSpec.parse("minecraft:a limit=4").entries.size());
    }
}
