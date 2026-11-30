package com.kuronami.questtree.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import com.kuronami.guide.state.GuideRules;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The v2 records follow every bundle rebuild, so the server never judges an item the client does not have. */
class GuideRebuildTest {

    private static JsonObject bundle() {
        JsonObject good = new JsonObject();
        good.add("tasks", tasks("checkmark"));
        JsonObject bad = new JsonObject();
        bad.add("tasks", tasks("no_such_task_type"));
        JsonObject nodes = new JsonObject();
        nodes.add("good", good);
        nodes.add("bad", bad);
        JsonObject chapter = new JsonObject();
        chapter.addProperty("title", "Basics");
        chapter.add("nodes", nodes);
        JsonObject chapters = new JsonObject();
        chapters.add("t:p1", chapter);
        return ProgressData.packOf(chapters, new JsonObject(), new JsonArray(), new JsonObject(), new JsonArray());
    }

    private static JsonArray tasks(String type) {
        JsonObject task = new JsonObject();
        task.addProperty("type", type);
        JsonArray array = new JsonArray();
        array.add(task);
        return array;
    }

    @Test
    void anEditorWriteToAV2ChapterOrItemIsNamedAsRefused() {
        GuideData data = GuideDataReader.read("t",
                Map.of("books/main.json", "{}"),
                Map.of("chapters/p1.json", """
                        {"book":"t:main","items":{"good":{"stages":[{"tasks":[]}]}}}
                        """));
        ProgressData.installGuide(data, Set.of());
        ProgressData.installPack(bundle(), Map.of(), Set.of(), List.of(), Map.of());

        assertTrue(ProgressData.guide().items().containsKey("t:p1/good"));
        assertEquals("chapter t:p1", EditorService.guideOwned("t:p1", new JsonObject()));
        assertNull(EditorService.guideOwned("v1:chapter", new JsonObject()));
        JsonObject args = new JsonObject();
        args.addProperty("id", "t:p1/good");
        assertEquals("item t:p1/good", EditorService.guideOwned("v1:chapter", args));
    }

    @Test
    void editorAndPackRebuildsReplaceTheGuideRecordsWithThePublishedSet() {
        GuideData data = GuideDataReader.read("t",
                Map.of("books/main.json", "{\"chapters\":[\"p1\"],\"values\":{}}"),
                Map.of("chapters/p1.json", """
                        {"book":"t:main","items":{
                          "good":{"stages":[{"tasks":[{"type":"checkmark"}]}]},
                          "bad":{"stages":[{"tasks":[{"type":"checkmark"}]}]}}}
                        """));
        ProgressData.installGuide(data, Set.of("create"));
        ProgressData.installPack(bundle(), Map.of(), Set.of(), List.of(), Map.of());

        assertTrue(ProgressData.droppedNodes().stream().anyMatch(k -> k.contains("bad")),
                "the v1 validator drops the unknown node type");
        assertFalse(ProgressData.guide().items().containsKey("t:p1/bad"),
                "the dropped node is gone from the v2 records too");
        assertTrue(ProgressData.guide().items().containsKey("t:p1/good"));
        assertEquals(ProgressData.guide(), ProgressData.guideRules().data());

        GuideRules before = ProgressData.guideRules();
        ProgressData.rebuildOverlay();
        assertNotSame(before, ProgressData.guideRules(), "an editor save publishes a new rules object");
        assertEquals(ProgressData.guide(), ProgressData.guideRules().data());
    }
}
