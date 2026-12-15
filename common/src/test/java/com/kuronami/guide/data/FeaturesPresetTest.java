package com.kuronami.guide.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.client.ClientModel;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The three book presets, individual-key priority, and the reader → bundle → client round trip. */
class FeaturesPresetTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void questTreePresetIsEverySwitchOn() {
        Features f = Features.of(json("{\"preset\": \"quest_tree\"}"));
        assertEquals(Features.DEFAULT, f);
        assertTrue(f.bookItem());
        assertTrue(f.viewerTabs());
        assertEquals("column", f.pageLayout());
        assertEquals("tree", f.indexLayout());
    }

    @Test
    void guidebookPresetTurnsQuestsOffAndKeepsScenes() {
        Features f = Features.of(json("{\"preset\": \"guidebook\"}"));
        assertEquals(Features.GUIDEBOOK, f);
        assertFalse(f.openWithoutBook());
        assertTrue(f.bookItem());
        assertTrue(f.lookupKey());
        assertTrue(f.sign());
        assertFalse(f.hud());
        assertFalse(f.questWithText());
        assertFalse(f.autoClaim());
        assertFalse(f.tasks());
        assertFalse(f.rewards());
        assertFalse(f.points());
        assertFalse(f.itemTooltips());
        assertFalse(f.viewerTabs());
        assertFalse(f.progressBar());
        assertTrue(f.recipeEmbeds());
        assertTrue(f.sceneControls());
        assertTrue(f.sceneMaterials());
        assertTrue(f.sceneLayers());
        assertTrue(f.sceneReset());
        assertTrue(f.sceneTooltip());
        assertTrue(f.sceneRotate());
        assertEquals("spread", f.pageLayout());
        assertEquals("spread", f.indexLayout());
    }

    @Test
    void minimalPresetDropsLookupSignAndSceneSwitches() {
        Features f = Features.of(json("{\"preset\": \"minimal\"}"));
        assertEquals(Features.MINIMAL, f);
        assertFalse(f.lookupKey());
        assertFalse(f.sign());
        assertFalse(f.sceneControls());
        assertFalse(f.sceneMaterials());
        assertFalse(f.sceneLayers());
        assertFalse(f.sceneReset());
        assertFalse(f.sceneTooltip());
        assertFalse(f.sceneRotate());
        assertTrue(f.recipeEmbeds());
        assertTrue(f.bookItem());
    }

    @Test
    void individualKeysAlwaysWinOverThePreset() {
        Features f = Features.of(json("{\"preset\": \"guidebook\", \"hud\": true, \"rewards\": true}"));
        assertTrue(f.hud());
        assertTrue(f.rewards());
        assertFalse(f.questWithText());
        assertFalse(f.points());
        assertEquals("spread", f.pageLayout());

        Features g = Features.of(json("{\"preset\": \"minimal\", \"scene_rotate\": true, \"lookup_key\": true}"));
        assertTrue(g.sceneRotate());
        assertTrue(g.lookupKey());
        assertFalse(g.sign());
        assertFalse(g.sceneControls());
    }

    @Test
    void topLevelPresetAppliesBeforeFeaturesObjectAndItsKeys() {
        // top-level preset alone
        Features top = Features.ofBookJson(json("{\"preset\": \"guidebook\"}"));
        assertEquals(Features.GUIDEBOOK, top);

        // features.preset beats the top-level preset; individual keys beat both
        Features both = Features.ofBookJson(json("""
                {"preset": "guidebook", "features": {"preset": "minimal", "hud": true}}
                """));
        assertTrue(both.hud(), "the individual key wins over the features preset");
        assertFalse(both.lookupKey(), "the features preset (minimal) wins over the top-level preset");
        assertFalse(both.sceneRotate());

        // individual keys in the features object win over its own preset
        Features keys = Features.ofBookJson(json("""
                {"preset": "minimal", "features": {"preset": "guidebook", "sign": false}}
                """));
        assertFalse(keys.sign());
        assertTrue(keys.lookupKey(), "guidebook base: lookup on");
        assertTrue(keys.sceneControls(), "guidebook base: scene controls on");
    }

    @Test
    void unknownPresetIsIgnored() {
        assertEquals(Features.DEFAULT, Features.of(json("{\"preset\": \"bogus\"}")));
        assertEquals(Features.DEFAULT, Features.ofBookJson(json("{\"preset\": \"bogus\"}")));
        assertEquals(Features.GUIDEBOOK, Features.ofBookJson(json("""
                {"preset": "bogus", "features": {"preset": "guidebook"}}
                """)));
    }

    @Test
    void readerPresetReachesBundleAndClientModel() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"icon": {"id": "minecraft:book"}, "chapters": ["p1"],
                         "preset": "guidebook", "features": {"hud": true},
                         "values": {"insight": {"owner": "team", "start": 0}}}
                        """),
                Map.of("chapters/p1.json", """
                        {"book": "test:main", "items": {"press": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}}
                        """));
        Features book = data.books().get("test:main").features();
        assertTrue(book.hud(), "the individual key wins over the top-level preset");
        assertFalse(book.rewards());
        assertFalse(book.viewerTabs());
        assertTrue(book.sceneControls());
        assertEquals("spread", book.pageLayout());

        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        JsonObject features = mapped.bundle().getAsJsonObject("book_settings")
                .getAsJsonObject("test:main").getAsJsonObject("features");
        for (String key : new String[] {"item_tooltips", "viewer_tabs", "progress_bar", "recipe_embeds",
                "scene_controls", "scene_materials", "scene_layers", "scene_reset", "scene_tooltip",
                "scene_rotate"}) {
            assertTrue(features.has(key), "bundle features must carry " + key);
        }
        assertFalse(features.get("viewer_tabs").getAsBoolean());
        assertFalse(features.get("rewards").getAsBoolean());
        assertTrue(features.get("scene_controls").getAsBoolean());
        assertEquals("spread", features.get("page_layout").getAsString());

        // the client reads the same object into BookFeatures (ClientModel.bookMeta's factory path)
        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(features);
        assertEquals(ClientModel.BookFeatures.fromFeatures(book), client);
        assertFalse(client.viewerTabs());
        assertFalse(client.itemTooltips());
        assertTrue(client.sceneRotate());

        // and the v1/server model resolves the book's switches for its nodes
        ProgressModel model = ProgressModel.of(mapped.bundle());
        assertFalse(model.bookFeatures("test:main").rewards());
        assertFalse(model.featuresForNode("test:p1/press").rewards());
        assertTrue(model.featuresForNode("test:p1/press").sceneControls());
        assertEquals(Features.DEFAULT, model.featuresForNode("test:p1/unknown"),
                "an unassigned node keeps every switch on");
    }
}
