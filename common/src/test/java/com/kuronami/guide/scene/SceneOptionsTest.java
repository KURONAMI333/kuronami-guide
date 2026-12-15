package com.kuronami.guide.scene;

import com.kuronami.guide.client.ClientModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The seven per-scene switches: scene JSON first, then the book's features, then the defaults. */
class SceneOptionsTest {

    private static SceneSpec specWithSwitches(String switches) {
        SceneSpec.Result r = SceneSpec.parse("""
                {"blocks": [{"pos": [0,0,0], "state": "minecraft:stone"}]%s}
                """.formatted(switches));
        assertTrue(r.ok(), r.errors().toString());
        return r.spec();
    }

    private static ClientModel.BookFeatures book(boolean materials, boolean expand) {
        return new ClientModel.BookFeatures(true, true, true, true, true, true, "same_tier", true,
                true, true, true, true, true, true, true, true, materials, true, true, true, true, expand,
                true, "column", "tree");
    }

    @Test
    void noSceneOrBookMeansMaterialsOffAndTheRestOn() {
        assertEquals(SceneOptions.DEFAULT, SceneOptions.resolve(null, null));
        assertFalse(SceneOptions.DEFAULT.materials());
        assertTrue(SceneOptions.DEFAULT.controls());
        assertTrue(SceneOptions.DEFAULT.expand());
        SceneOptions bare = SceneOptions.resolve(specWithSwitches(""), null);
        assertEquals(SceneOptions.DEFAULT, bare);
    }

    @Test
    void bookFeaturesFillWhatTheSceneLeavesOut() {
        SceneOptions on = SceneOptions.resolve(specWithSwitches(""), book(true, false));
        assertTrue(on.materials());
        assertFalse(on.expand());
        SceneOptions off = SceneOptions.resolve(specWithSwitches(""), book(false, true));
        assertFalse(off.materials());
        assertTrue(off.expand());
    }

    @Test
    void sceneJsonWinsOverTheBook() {
        SceneOptions o = SceneOptions.resolve(
                specWithSwitches(", \"materials\": false, \"expand\": true, \"controls\": false"),
                book(true, false));
        assertFalse(o.materials());
        assertTrue(o.expand());
        assertFalse(o.controls());
        // untouched switches still come from the book / defaults
        assertTrue(o.layers());
        assertTrue(o.rotate());
    }

    @Test
    void nonBooleanSceneSwitchesFallThrough() {
        SceneSpec.Result r = SceneSpec.parse("""
                {"blocks": [{"pos": [0,0,0], "state": "minecraft:stone"}], "materials": "yes", "controls": 1}
                """);
        assertTrue(r.ok(), r.errors().toString());
        assertEquals(null, r.spec().materials());
        assertEquals(null, r.spec().controls());
        SceneOptions o = SceneOptions.resolve(r.spec(), book(true, true));
        assertTrue(o.materials());
        assertTrue(o.controls());
    }

    @Test
    void theControlRowOnlyExistsWhenItCarriesSomething() {
        SceneOptions plain = new SceneOptions(true, false, true, true, true, true, true);
        assertFalse(plain.controlsRowShown(false), "a single layer with materials off needs no row");
        assertTrue(plain.controlsRowShown(true), "a layered scene shows its stepper");
        assertTrue(plain.resetEscapesToCorner(false), "a lone reset chip moves to the corner");
        assertFalse(plain.resetEscapesToCorner(true));

        SceneOptions withMaterials = new SceneOptions(true, true, true, true, true, true, true);
        assertTrue(withMaterials.controlsRowShown(false));
        assertFalse(withMaterials.resetEscapesToCorner(false));

        SceneOptions noLayers = new SceneOptions(true, false, false, true, true, true, true);
        assertFalse(noLayers.controlsRowShown(true));

        SceneOptions noControls = new SceneOptions(false, true, true, true, true, true, true);
        assertFalse(noControls.controlsRowShown(true));
        assertFalse(noControls.resetEscapesToCorner(false));

        SceneOptions noReset = new SceneOptions(true, false, true, false, true, true, true);
        assertFalse(noReset.resetEscapesToCorner(false));
    }
}
