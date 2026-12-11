package com.kuronami.guide.data;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Without a shape in the node or its chapter, a node is drawn in the shape of its role. */
class RoleShapeTest {

    private static String shape(String json) {
        return ProgressModel.roleShape(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void rolesPickTheirShape() {
        assertEquals("square", shape("{}"));
        assertEquals("pentagon", shape("{\"milestone\": true}"));
        assertEquals("diamond", shape("{\"exclusive\": {\"group\": \"g\"}}"));
        assertEquals("diamond", shape("{\"exclusive_with\": [\"other\"]}"));
        assertEquals("circle", shape("{\"repeat\": {\"cooldown\": 60}}"));
        assertEquals("circle", shape("{\"repeat\": true}"));
        assertEquals("square", shape("{\"repeat\": false}"));
        assertEquals("square", shape("{\"exclusive_with\": []}"));
    }

    @Test
    void milestoneWinsOverOtherRoles() {
        assertEquals("pentagon", shape("{\"milestone\": true, \"repeat\": true, \"exclusive\": {\"group\": \"g\"}}"));
        assertEquals("diamond", shape("{\"repeat\": true, \"exclusive\": {\"group\": \"g\"}}"));
    }

    @Test
    void puffishFramesBecomeShapes() {
        assertEquals("square", ProgressModel.frameShape(JsonParser.parseString("\"square\"")));
        assertEquals("diamond", ProgressModel.frameShape(JsonParser.parseString("\"diamond\"")));
        assertEquals("circle", ProgressModel.frameShape(JsonParser.parseString("\"circle\"")));
        assertEquals("octagon", ProgressModel.frameShape(JsonParser.parseString("\"octagon\"")));
        assertEquals("hexagon", ProgressModel.frameShape(JsonParser.parseString("\"hex\"")));
        assertEquals("gear", ProgressModel.frameShape(JsonParser.parseString("\"gear\"")));
        assertEquals("rsquare", ProgressModel.frameShape(JsonParser.parseString("\"rounded\"")));
        assertEquals("circle", ProgressModel.frameShape(JsonParser.parseString("\"goal\"")));
        assertEquals("diamond", ProgressModel.frameShape(JsonParser.parseString("\"challenge\"")));
        assertEquals("square", ProgressModel.frameShape(JsonParser.parseString("\"task\"")));
        assertEquals("circle", ProgressModel.frameShape(
                JsonParser.parseString("{\"type\":\"advancement\",\"data\":{\"frame\":\"goal\"}}")));
        assertEquals(null, ProgressModel.frameShape(JsonParser.parseString("\"spiral\"")));
        assertEquals(null, ProgressModel.frameShape(null));
    }
}
