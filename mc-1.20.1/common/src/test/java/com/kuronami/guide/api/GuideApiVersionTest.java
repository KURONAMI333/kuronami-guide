package com.kuronami.guide.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The version answers of section 0: {@code apiVersion()} is a method (a constant would be inlined into callers
 * and a new Guide would look old), and {@code supports} names the capabilities this build actually carries.
 */
class GuideApiVersionTest {

    @Test
    void apiVersionIsFive() {
        assertEquals(5, GuideApi.apiVersion());
    }

    @Test
    void everyNamedFeatureIsSupported() {
        assertTrue(GuideApi.supports(GuideApi.Feature.EVENTS));
        assertTrue(GuideApi.supports(GuideApi.Feature.STATE_READERS));
        assertTrue(GuideApi.supports(GuideApi.Feature.PROGRESS_READ));
        assertTrue(GuideApi.supports(GuideApi.Feature.PARTS));
        assertTrue(GuideApi.supports(GuideApi.Feature.CUSTOM_PAGES));
        assertTrue(GuideApi.supports(GuideApi.Feature.CODEX_HOOKS));
        assertTrue(GuideApi.supports(GuideApi.Feature.MODEL_STAGE));
        assertFalse(GuideApi.supports(null));
    }
}
