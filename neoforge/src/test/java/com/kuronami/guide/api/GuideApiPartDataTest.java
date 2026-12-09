package com.kuronami.guide.api;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Part data providers: registration, evaluation, failure handling. */
class GuideApiPartDataTest {

    @AfterEach
    void cleanUp() {
        GuideApi.unregisterPartData("test:count");
        GuideApi.unregisterPartData("test:boom");
        GuideApi.PART_DATA_LOGGED.clear();
    }

    @Test
    void evaluatesTheProvider() {
        GuideApi.registerPartData(ResourceLocation.parse("test:count"), ctx -> {
            CompoundTag tag = new CompoundTag();
            tag.putInt("count", 7);
            tag.putString("label", ctx.arg("label"));
            return tag;
        });
        CompoundTag tag = GuideApi.evaluatePartData(
            ResourceLocation.parse("test:count"), new PartDataContext(null, Map.of("label", "rings")));
        assertNotNull(tag);
        assertEquals(7, tag.getInt("count"));
        assertEquals("rings", tag.getString("label"));
    }

    @Test
    void noProviderGivesEmptyTag() {
        assertNull(GuideApi.partDataProvider("test:none"));
        CompoundTag tag = GuideApi.evaluatePartData(
            ResourceLocation.parse("test:none"), new PartDataContext(null, Map.of()));
        assertTrue(tag.isEmpty());
    }

    @Test
    void throwingProviderAnswersEmptyAndIsNotDisabled() {
        AtomicInteger calls = new AtomicInteger();
        GuideApi.registerPartData(ResourceLocation.parse("test:boom"), ctx -> {
            calls.incrementAndGet();
            throw new IllegalStateException("boom");
        });
        assertTrue(GuideApi.evaluatePartData(
            ResourceLocation.parse("test:boom"), new PartDataContext(null, Map.of())).isEmpty());
        assertTrue(GuideApi.evaluatePartData(
            ResourceLocation.parse("test:boom"), new PartDataContext(null, Map.of())).isEmpty());
        assertEquals(2, calls.get(), "the provider is asked again after a failure");
        assertEquals(1, GuideApi.PART_DATA_LOGGED.size(), "logged once per piece");
    }

    @Test
    void linkageErrorProviderAnswersEmptyAndIsNotDisabled() {
        AtomicInteger calls = new AtomicInteger();
        GuideApi.registerPartData(ResourceLocation.parse("test:boom"), ctx -> {
            calls.incrementAndGet();
            throw new NoClassDefFoundError("missing data library");
        });
        assertTrue(GuideApi.evaluatePartData(
            ResourceLocation.parse("test:boom"), new PartDataContext(null, Map.of())).isEmpty(),
            "a linkage failure answers empty like any other provider failure");
        assertTrue(GuideApi.evaluatePartData(
            ResourceLocation.parse("test:boom"), new PartDataContext(null, Map.of())).isEmpty());
        assertEquals(2, calls.get(), "the provider is asked again after a linkage failure");
        assertEquals(1, GuideApi.PART_DATA_LOGGED.size(), "logged once per piece");
    }

    @Test
    void partsFeatureIsSupported() {
        assertTrue(GuideApi.supports(GuideApi.Feature.PARTS));
    }
}
