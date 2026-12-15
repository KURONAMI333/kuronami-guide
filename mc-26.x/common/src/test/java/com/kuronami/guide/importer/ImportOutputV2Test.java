package com.kuronami.guide.importer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** v2 keeps the pack's chapter groups and settings as their own files; nothing else writes them back. */
class ImportOutputV2Test {

    private static Map<String, String> files(ImportOutput out, Path tmp) throws Exception {
        out.writeV2To(tmp);
        return ImportOutput.readFiles(tmp.resolve("data").resolve(out.namespace).resolve("kuronami_guide"));
    }

    @Test
    void groupsAndSettingsAreWrittenWhenTheImportCarriesThem(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("kuronami_test");
        out.groups.add(JsonParser.parseString("""
                {"id": "", "title": "Main", "order": 0}
                """));
        out.settings = JsonParser.parseString("""
                {"title": "Pack", "default_autoclaim_rewards": "enabled"}
                """).getAsJsonObject();

        Map<String, String> written = files(out, tmp);

        assertTrue(written.containsKey("groups.json"));
        assertEquals("Main", JsonParser.parseString(written.get("groups.json")).getAsJsonArray()
                .get(0).getAsJsonObject().get("title").getAsString());
        assertTrue(written.containsKey("settings.json"));
        assertEquals("Pack", JsonParser.parseString(written.get("settings.json")).getAsJsonObject()
                .get("title").getAsString());
    }

    @Test
    void emptyGroupsAndNoSettingsWriteNoFiles(@TempDir Path tmp) throws Exception {
        ImportOutput out = new ImportOutput("kuronami_test");
        Map<String, String> written = files(out, tmp);
        assertFalse(written.containsKey("groups.json"));
        assertFalse(written.containsKey("settings.json"));
    }

    @Test
    void readingFeaturesTurnTasksRewardsAndPointsOff() {
        JsonObject features = ImportOutput.readingFeatures();
        assertFalse(features.get("hud").getAsBoolean());
        assertFalse(features.get("tasks").getAsBoolean());
        assertFalse(features.get("rewards").getAsBoolean());
        assertFalse(features.get("points").getAsBoolean());
        assertFalse(features.get("auto_claim").getAsBoolean());
    }

    @Test
    void defaultFeaturesKeepTasksRewardsAndPointsOn() {
        JsonObject features = ImportOutput.defaultFeatures();
        assertTrue(features.get("hud").getAsBoolean());
        assertTrue(features.get("tasks").getAsBoolean());
        assertTrue(features.get("rewards").getAsBoolean());
        assertTrue(features.get("points").getAsBoolean());
    }
}
