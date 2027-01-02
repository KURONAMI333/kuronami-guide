package com.kuronami.guide.client;

import com.kuronami.guide.api.client.BookScreenFactory;
import com.kuronami.guide.api.client.GuideClientApi;
import com.kuronami.guide.api.client.GuideRecipeWidget;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** MC-classpath tests for v3.0.0 Pillar 1-6 public API & bug fixes. */
final class V3ApiRegressionTest {

    @Test
    void bookScreenFactoryDefaultsToHandlingOwnOpenSoundAndHonorsOverride() {
        BookScreenFactory defaultFactory = ctx -> null;
        assertTrue(defaultFactory.handlesOpenSound(),
                "custom BookScreenFactory defaults to playing its own open_sound to prevent double playback");

        ResourceLocation idDefault = ResourceLocation.fromNamespaceAndPath("test_v3", "default_sound");
        ResourceLocation idDelegated = ResourceLocation.fromNamespaceAndPath("test_v3", "delegated_sound");
        GuideClientApi.registerBookScreen(idDefault, defaultFactory);
        GuideClientApi.registerBookScreen(idDelegated, new BookScreenFactory() {
            @Override
            public net.minecraft.client.gui.screens.Screen create(Context context) {
                return null;
            }

            @Override
            public boolean handlesOpenSound() {
                return false;
            }
        });
        try {
            assertTrue(GuideClientApi.bookScreenHandlesOpenSound(idDefault.toString()));
            assertFalse(GuideClientApi.bookScreenHandlesOpenSound(idDelegated.toString()));
        } finally {
            GuideClientApi.unregisterBookScreen(idDefault);
            GuideClientApi.unregisterBookScreen(idDelegated);
        }
    }

    @Test
    void guideRecipeWidgetFluentStyleSettersAndInventoryTitleHelperWork() {
        GuideRecipeWidget w = GuideRecipeWidget.forSpec("minecraft:crafting_table")
                .forBook("test:manual")
                .setTheme("paper")
                .setPanelColors(0xFFEDE3CD, 0x403A2E22);
        assertNotNull(w);

        assertEquals("Live Title", InventoryQuestButton.resolvedBookTitle("Live Title", "Old", "test:b"));
        assertEquals("Old", InventoryQuestButton.resolvedBookTitle("", "Old", "test:b"));
        assertEquals("test:b", InventoryQuestButton.resolvedBookTitle(null, null, "test:b"));
    }
}
