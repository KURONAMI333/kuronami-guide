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
        assertFalse(f.sceneMaterials(), "materials is off by default in every preset");
        assertTrue(f.sceneExpand());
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
        assertFalse(f.sceneMaterials(), "materials is off by default in every preset");
        assertTrue(f.sceneLayers());
        assertTrue(f.sceneReset());
        assertTrue(f.sceneTooltip());
        assertTrue(f.sceneRotate());
        assertTrue(f.sceneExpand());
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
        assertFalse(f.sceneExpand());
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
    void sceneExpandAndMaterialsIndividualKeysWin() {
        Features f = Features.of(json("""
                {"preset": "minimal", "scene_expand": true, "scene_materials": true}
                """));
        assertTrue(f.sceneExpand());
        assertTrue(f.sceneMaterials());
        Features g = Features.of(json("{\"scene_expand\": false, \"scene_materials\": false}"));
        assertFalse(g.sceneExpand());
        assertFalse(g.sceneMaterials());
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
    void bookTreeIndexLayoutParses() {
        assertEquals("book_tree", Features.of(json("{\"index_layout\": \"book_tree\"}")).indexLayout());
        assertEquals("book_tree",
                Features.ofBookJson(json("{\"features\": {\"index_layout\": \"book_tree\"}}")).indexLayout());
        // the layouts that came before are unchanged
        assertEquals("tree", Features.of(json("{\"index_layout\": \"tree\"}")).indexLayout());
        assertEquals("spread", Features.of(json("{\"index_layout\": \"spread\"}")).indexLayout());
        assertEquals("index", Features.of(json("{\"index_layout\": \"index\"}")).indexLayout());
        // an unknown layout keeps the value already in force
        assertEquals("tree", Features.of(json("{\"index_layout\": \"book\"}")).indexLayout());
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
                "scene_rotate", "scene_expand", "unread_marks"}) {
            assertTrue(features.has(key), "bundle features must carry " + key);
        }
        assertFalse(features.get("viewer_tabs").getAsBoolean());
        assertFalse(features.get("rewards").getAsBoolean());
        assertTrue(features.get("scene_controls").getAsBoolean());
        assertFalse(features.get("scene_materials").getAsBoolean());
        assertTrue(features.get("scene_expand").getAsBoolean());
        assertTrue(features.get("unread_marks").getAsBoolean());
        assertEquals("spread", features.get("page_layout").getAsString());

        // the client reads the same object into BookFeatures (ClientModel.bookMeta's factory path)
        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(features);
        assertEquals(ClientModel.BookFeatures.fromFeatures(book), client);
        assertFalse(client.viewerTabs());
        assertFalse(client.itemTooltips());
        assertTrue(client.sceneRotate());
        assertFalse(client.sceneMaterials());
        assertTrue(client.sceneExpand());

        // and the v1/server model resolves the book's switches for its nodes
        ProgressModel model = ProgressModel.of(mapped.bundle());
        assertFalse(model.bookFeatures("test:main").rewards());
        assertFalse(model.featuresForNode("test:p1/press").rewards());
        assertTrue(model.featuresForNode("test:p1/press").sceneControls());
        assertEquals(Features.DEFAULT, model.featuresForNode("test:p1/unknown"),
                "an unassigned node keeps the default switches (materials off, the rest on)");
    }

    @Test
    void relatedLinksFollowTheIndexLayoutUnlessWritten() {
        assertTrue(Features.DEFAULT.showRelatedLinks());
        assertEquals(null, Features.DEFAULT.relatedLinks());
        assertFalse(Features.of(json("{\"index_layout\": \"book_tree\"}")).showRelatedLinks(),
                "the book-tree map already shows the neighbours");
        assertTrue(Features.of(json("{\"index_layout\": \"spread\"}")).showRelatedLinks());
        assertTrue(Features.of(json("{\"index_layout\": \"book_tree\", \"related_links\": true}")).showRelatedLinks(),
                "a written true wins over the book-tree default");
        assertFalse(Features.of(json("{\"related_links\": false}")).showRelatedLinks(),
                "a written false wins over the ordinary tree");
        // an overlay that does not name it keeps the value in force
        Features tree = Features.of(json("{\"index_layout\": \"book_tree\"}"));
        assertFalse(tree.overlay(json("{\"hud\": true}")).showRelatedLinks());
        // the client mirrors the same rule
        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(json("{\"index_layout\": \"book_tree\"}"));
        assertFalse(client.showRelatedLinks());
        assertEquals(Boolean.TRUE,
                ClientModel.BookFeatures.of(json("{\"related_links\": true}")).relatedLinks());
    }

    @Test
    void relatedLinksTravelThroughTheBundle() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"icon": {"id": "minecraft:book"}, "chapters": ["p1"],
                         "features": {"index_layout": "book_tree", "related_links": true}}
                        """),
                Map.of("chapters/p1.json", """
                        {"book": "test:main", "items": {"press": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}}
                        """));
        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        JsonObject features = mapped.bundle().getAsJsonObject("book_settings")
                .getAsJsonObject("test:main").getAsJsonObject("features");

        assertTrue(features.has("related_links"));
        assertTrue(features.get("related_links").getAsBoolean());
        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(features);
        assertTrue(client.showRelatedLinks());
        assertEquals(ClientModel.BookFeatures.fromFeatures(data.books().get("test:main").features()), client);
    }

    @Test
    void inventoryButtonFollowsThePresetsAndIndividualKeys() {
        assertTrue(Features.DEFAULT.inventoryButton());
        assertTrue(Features.GUIDEBOOK.inventoryButton());
        assertFalse(Features.MINIMAL.inventoryButton(), "the minimal preset keeps no shelf icon");
        assertFalse(Features.of(json("{\"inventory_button\": false}")).inventoryButton());
        assertTrue(Features.of(json("{\"preset\": \"minimal\", \"inventory_button\": true}")).inventoryButton());
        // the client mirrors the same values
        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(json("{\"inventory_button\": false}"));
        assertFalse(client.inventoryButton());
        assertFalse(ClientModel.BookFeatures.fromFeatures(Features.MINIMAL).inventoryButton());
        assertTrue(ClientModel.BookFeatures.fromFeatures(Features.GUIDEBOOK).inventoryButton());
        assertEquals(ClientModel.BookFeatures.fromFeatures(Features.MINIMAL),
                ClientModel.BookFeatures.of(json("{\"preset\": \"minimal\"}")));
    }

    @Test
    void inventoryButtonTravelsThroughTheBundle() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"icon": {"id": "minecraft:book"}, "chapters": ["p1"],
                         "features": {"inventory_button": false}}
                        """),
                Map.of("chapters/p1.json", """
                        {"book": "test:main", "items": {"press": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}}
                        """));
        assertFalse(data.books().get("test:main").features().inventoryButton());

        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        JsonObject features = mapped.bundle().getAsJsonObject("book_settings")
                .getAsJsonObject("test:main").getAsJsonObject("features");
        assertTrue(features.has("inventory_button"));
        assertFalse(features.get("inventory_button").getAsBoolean());

        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(features);
        assertFalse(client.inventoryButton());
        assertEquals(ClientModel.BookFeatures.fromFeatures(data.books().get("test:main").features()), client);
        assertFalse(client.toFeatures().inventoryButton());
    }

    @Test
    void unreadMarksFollowThePresetsAndIndividualKeys() {
        assertTrue(Features.DEFAULT.unreadMarks());
        assertTrue(Features.GUIDEBOOK.unreadMarks());
        assertFalse(Features.MINIMAL.unreadMarks());
        assertFalse(Features.of(json("{\"unread_marks\": false}")).unreadMarks());
        assertTrue(Features.of(json("{\"preset\": \"minimal\", \"unread_marks\": true}")).unreadMarks());
        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(json("{\"unread_marks\": false}"));
        assertFalse(client.unreadMarks());
        assertFalse(ClientModel.BookFeatures.fromFeatures(Features.MINIMAL).unreadMarks());
        assertTrue(ClientModel.BookFeatures.fromFeatures(Features.GUIDEBOOK).unreadMarks());
    }

    @Test
    void chapterFeaturesOverlayMatchesTheServerResolution() {
        JsonObject chapterJson = json("{\"scene_materials\": true, \"unread_marks\": false, \"hud\": true}");
        Features server = Features.GUIDEBOOK.overlay(chapterJson);
        ClientModel.BookFeatures client = ClientModel.BookFeatures.fromFeatures(Features.GUIDEBOOK)
                .overlay(chapterJson);
        assertEquals(ClientModel.BookFeatures.fromFeatures(server), client);
        assertTrue(client.sceneMaterials());
        assertFalse(client.unreadMarks());
        assertTrue(client.hud());
        assertEquals(server, client.toFeatures());
    }

    @Test
    void softProgressDefaultsOffAndTravelsThroughBundle() {
        assertFalse(Features.DEFAULT.softProgress());
        assertFalse(Features.GUIDEBOOK.softProgress());
        assertFalse(Features.MINIMAL.softProgress());
        assertFalse(ClientModel.BookFeatures.DEFAULT.softProgress());

        Features on = Features.of(json("{\"preset\": \"guidebook\", \"soft_progress\": true}"));
        assertTrue(on.softProgress());
        assertFalse(on.tasks());

        Features older = new Features(true, true, true, true, true, true, "same_tier", true,
                true, true, true, true, true, true, true, true, false, true, true, true, true,
                true, true, "column", "tree", null, true);
        assertFalse(older.softProgress());

        ClientModel.BookFeatures olderClient = new ClientModel.BookFeatures(true, true, true, true, true, true,
                "same_tier", true, true, true, true, true, true, true, true, true, false, true, true,
                true, true, true, true, "column", "tree", null, true);
        assertFalse(olderClient.softProgress());

        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"icon": {"id": "minecraft:book"}, "chapters": ["p1"],
                         "preset": "guidebook", "features": {"soft_progress": true}}
                        """),
                Map.of("chapters/p1.json", """
                        {"book": "test:main", "items": {"press": {"stages": [{"tasks": [{"type": "checkmark"}]}]}}}
                        """));
        assertTrue(data.books().get("test:main").features().softProgress());

        GuideBundleMapper.Result mapped = GuideBundleMapper.map(data, new JsonObject());
        JsonObject features = mapped.bundle().getAsJsonObject("book_settings")
                .getAsJsonObject("test:main").getAsJsonObject("features");
        assertTrue(features.has("soft_progress"));
        assertTrue(features.get("soft_progress").getAsBoolean());

        ClientModel.BookFeatures client = ClientModel.BookFeatures.of(features);
        assertTrue(client.softProgress());
        assertEquals(ClientModel.BookFeatures.fromFeatures(data.books().get("test:main").features()), client);
        assertTrue(client.toFeatures().softProgress());

        ClientModel.BookMeta meta = new ClientModel.BookMeta("test:main", "Main", null, null,
                client.pageLayout(), client.indexLayout(), null, null, null, null, null, null,
                Map.of(), null, null, null, null, false, null, false, client);
        assertTrue(meta.softProgress());
    }
}
