package com.kuronami.guide.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.data.Book;
import com.kuronami.guide.data.Features;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The canvas frame model: coordinates, slots, their limits, external frame files and the book's screen id. */
class CanvasSpecTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    // ------------------------------------------------------------------ coordinates

    @Test
    void aCoordinateIsARatioUpToOneAndPixelsAbove() {
        assertEquals(new BookShell.Coord(0.5f, true), BookShell.Coord.parse(JsonParser.parseString("0.5")));
        assertEquals(new BookShell.Coord(0.5f, true), BookShell.Coord.parse(JsonParser.parseString("\"50%\"")));
        assertEquals(new BookShell.Coord(16f, false), BookShell.Coord.parse(JsonParser.parseString("16")));
        assertEquals(new BookShell.Coord(16f, false), BookShell.Coord.parse(JsonParser.parseString("\"16px\"")));
        assertEquals(new BookShell.Coord(1f, true), BookShell.Coord.parse(JsonParser.parseString("1")));
        assertEquals(new BookShell.Coord(1.5f, false), BookShell.Coord.parse(JsonParser.parseString("1.5")));
        assertEquals(BookShell.Coord.ZERO, BookShell.Coord.parse(JsonParser.parseString("0")));
        assertEquals(BookShell.Coord.ZERO, BookShell.Coord.parse(JsonParser.parseString("\"0%\"")));
        // over 100% is held to the whole parent, not read as pixels
        assertEquals(new BookShell.Coord(1f, true), BookShell.Coord.parse(JsonParser.parseString("\"150%\"")));
    }

    @Test
    void aBadCoordinateReadsAsNull() {
        for (String bad : List.of("\"-1\"", "\"abc\"", "\"12em\"", "true", "{}", "[]", "null", "\"#\"")) {
            assertNull(BookShell.Coord.parse(JsonParser.parseString(bad)), bad);
        }
    }

    @Test
    void aCoordinateResolvesAgainstItsParent() {
        assertEquals(8f, new BookShell.Coord(0.04f, true).resolve(200), 0.001f);
        assertEquals(16f, new BookShell.Coord(16f, false).resolve(200), 0.001f);
        assertEquals(0f, BookShell.Coord.ZERO.resolve(200), 0.001f);
    }

    // ------------------------------------------------------------------ slots

    @Test
    void everySlotFieldParses() {
        BookShell shell = BookShell.fromJson(json("""
                {"frame": {"layout": "canvas", "slots": [
                  {"id": "hero", "kind": "scene", "x": 0.04, "y": "10%", "w": 200, "h": "50%",
                   "anchor": "screen",
                   "surface": {"kind": "brackets", "corner": 12, "fill": "#11223344", "edge": "#AABBCC"},
                   "padding": {"top": 2, "bottom": 3, "left": 4, "right": 5},
                   "exclude": ["scene", "embed"], "mode": "grid", "index": 2, "target": "mymod:gear",
                   "buttons": ["back", "search"], "props": {"scale": "1.5", "show_icon": "true"}}
                ]}}
                """));
        assertEquals("canvas", shell.frame().layout());
        assertEquals(1, shell.frame().slots().size());
        BookShell.SlotSpec slot = shell.frame().slots().get(0);
        assertEquals("hero", slot.id());
        assertEquals("scene", slot.kind());
        assertEquals(new BookShell.Coord(0.04f, true), slot.x());
        assertEquals(new BookShell.Coord(0.1f, true), slot.y());
        assertEquals(new BookShell.Coord(200f, false), slot.w());
        assertEquals(new BookShell.Coord(0.5f, true), slot.h());
        assertEquals("screen", slot.anchor());
        assertEquals("brackets", slot.surface().kind());
        assertEquals(12, slot.surface().corner());
        assertEquals("#11223344", slot.surface().fill());
        assertEquals("#AABBCC", slot.surface().edge());
        assertEquals(2, slot.padding().top());
        assertEquals(5, slot.padding().right());
        assertEquals(List.of("scene", "embed"), slot.exclude());
        assertEquals("grid", slot.mode());
        assertEquals(2, slot.index());
        assertEquals("mymod:gear", slot.target());
        assertEquals(List.of("back", "search"), slot.buttons());
        assertEquals("1.5", slot.props().get("scale"));
        assertEquals("true", slot.props().get("show_icon"));
    }

    @Test
    void aSlotDefaultsToAFullFrameBodyAtTheOrigin() {
        BookShell.SlotSpec slot = BookShell.fromJson(json("{\"frame\": {\"slots\": [{}]}}")).frame()
                .slots().get(0);
        assertEquals("body", slot.kind());
        assertEquals("frame", slot.anchor());
        assertEquals(BookShell.Coord.ZERO, slot.x());
        assertEquals(0, slot.index());
        assertNull(slot.id());
        assertNull(slot.mode());
        assertNull(slot.target());
        assertTrue(slot.exclude().isEmpty());
        assertTrue(slot.buttons().isEmpty());
        assertTrue(slot.props().isEmpty());
    }

    @Test
    void anUnknownKindDropsTheSlotInsteadOfGuessing() {
        BookShell shell = BookShell.fromJson(json("""
                {"frame": {"slots": [{"kind": "hologram"}, {"kind": "text"}]}}
                """));
        assertEquals(1, shell.frame().slots().size());
        assertEquals("text", shell.frame().slots().get(0).kind());
    }

    @Test
    void slotsAreCappedAtThirtyTwo() {
        StringBuilder slots = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            if (i > 0) {
                slots.append(',');
            }
            slots.append("{\"kind\": \"text\", \"id\": \"s").append(i).append("\"}");
        }
        BookShell shell = BookShell.fromJson(json("{\"frame\": {\"slots\": [" + slots + "]}}"));
        assertEquals(BookShell.MAX_SLOTS, shell.frame().slots().size());
        assertEquals("s31", shell.frame().slots().get(31).id());
    }

    @Test
    void slotListsAreCleanedAndCapped() {
        JsonArray buttons = new JsonArray();
        buttons.add("back");
        buttons.add("teleport");
        buttons.add(7);
        JsonArray exclude = new JsonArray();
        for (int i = 0; i < 20; i++) {
            exclude.add("k" + i);
        }
        JsonObject props = new JsonObject();
        props.addProperty("ok", "yes");
        props.addProperty("number", 4);
        JsonObject slot = new JsonObject();
        slot.addProperty("kind", "controls");
        slot.add("buttons", buttons);
        slot.add("exclude", exclude);
        slot.add("props", props);
        JsonObject frame = new JsonObject();
        JsonArray slots = new JsonArray();
        slots.add(slot);
        frame.add("slots", slots);
        BookShell.SlotSpec parsed = BookShell.fromJson(wrap(frame)).frame().slots().get(0);
        assertEquals(List.of("back"), parsed.buttons());
        assertEquals(16, parsed.exclude().size());
        assertEquals("yes", parsed.props().get("ok"));
        assertEquals("4", parsed.props().get("number"));
    }

    private static JsonObject wrap(JsonObject frame) {
        JsonObject root = new JsonObject();
        root.add("frame", frame);
        return root;
    }

    @Test
    void aSlotRectangleResolvesItsCoordinates() {
        BookShell.SlotSpec slot = new BookShell.SlotSpec("a", "body",
                new BookShell.Coord(0.1f, true), new BookShell.Coord(4f, false),
                new BookShell.Coord(0.5f, true), new BookShell.Coord(20f, false),
                "frame", BookShell.SurfaceSpec.EMPTY, BookShell.PaddingSpec.EMPTY,
                List.of(), null, 0, null, List.of(), Map.of());
        int[] rect = slot.rect(100, 50, 200, 100);
        assertEquals(120, rect[0]);
        assertEquals(54, rect[1]);
        assertEquals(100, rect[2]);
        assertEquals(20, rect[3]);
    }

    @Test
    void bracketsAreASurfaceKind() {
        BookShell.SurfaceSpec surface = BookShell.fromJson(json("""
                {"frame": {"surface": {"kind": "brackets", "corner": 10, "fill": "#80101010", "edge": "#FFFFFF"}}}
                """)).frame().surface();
        assertEquals("brackets", surface.kind());
        assertEquals(10, surface.corner());
        assertEquals("#80101010", surface.fill());
        assertEquals("#FFFFFF", surface.edge());
    }

    // ------------------------------------------------------------------ external frame files

    @Test
    void anExternalFrameFileBringsItsSlotsAndInlineSlotsReplaceThem() {
        BookShell.JsonReader files = id -> "mymod:guide/frame.json".equals(id) ? json("""
                {"layout": "canvas", "slots": [{"kind": "scene", "target": "mymod:from_file"}]}
                """) : null;
        BookShell shell = BookShell.fromJson(json("{\"frame\": {\"resource\": \"mymod:guide/frame.json\"}}"));
        BookShell.FrameSpec resolved = shell.frame().resolvedFrom(files);
        assertEquals("canvas", resolved.layout());
        assertEquals(1, resolved.slots().size());
        assertEquals("mymod:from_file", resolved.slots().get(0).target());
        BookShell inline = BookShell.fromJson(json("""
                {"frame": {"resource": "mymod:guide/frame.json",
                           "slots": [{"kind": "recipe", "target": "minecraft:torch"}]}}
                """));
        assertEquals("minecraft:torch", inline.frame().resolvedFrom(files).slots().get(0).target());
    }

    // ------------------------------------------------------------------ the screen id

    @Test
    void aBookNamesItsOwnScreen() {
        assertEquals("mymod:holo_screen",
                BookShell.fromJson(json("{\"screen\": \"mymod:holo_screen\"}")).screen());
        assertEquals("mymod:holo_screen",
                BookShell.fromJson(json("{\"settings\": {\"screen\": \"mymod:holo_screen\"}}")).screen());
        assertNull(BookShell.fromJson(json("{\"screen\": \"not a screen\"}")).screen());
        assertNull(BookShell.fromJson(json("{}")).screen());
    }

    @Test
    void theScreenTravelsThroughTheBundleAndAnExtendedBook() {
        GuideData data = GuideDataReader.read("test",
                Map.of("books/main.json", """
                        {"settings": {"screen": "mymod:holo_screen"}}
                        """),
                Map.of());
        assertEquals("mymod:holo_screen",
                GuideBundleMapper.map(data, new JsonObject()).bundle()
                        .getAsJsonObject("book_settings").getAsJsonObject("test:main")
                        .get("screen").getAsString());
        // an extending book keeps the folded-in book's screen when it wrote none of its own
        JsonObject own = json("{\"id\": \"a\"}");
        JsonObject extra = json("{\"screen\": \"mymod:extra_screen\"}");
        Book base = new Book("a", "test", "A", new JsonObject(), "0", Map.of(), Features.DEFAULT,
                new JsonObject(), List.of(), false, own, Map.of(), null);
        Book folded = new Book("b", "test", "B", new JsonObject(), "0", Map.of(), Features.DEFAULT,
                new JsonObject(), List.of(), false, extra, Map.of(), null);
        assertEquals("mymod:extra_screen", base.mergedWith(folded).raw().get("screen").getAsString());
    }

    @Test
    void aCanvasPageLayoutIsKnown() {
        assertEquals("canvas", Features.of(json("{\"page_layout\": \"canvas\"}")).pageLayout());
        assertEquals("column", Features.of(json("{\"page_layout\": \"diagonal\"}")).pageLayout());
    }

    @Test
    public void aFrameWithNoSlotsKeepsTheOldConstructor() {
        BookShell.FrameSpec frame = new BookShell.FrameSpec(null, "canvas", BookShell.SizeSpec.EMPTY,
                BookShell.SizeSpec.EMPTY, null, null, null, BookShell.PaddingSpec.EMPTY,
                BookShell.SurfaceSpec.EMPTY, List.of(), BookShell.ChromeSpec.EMPTY, null);
        assertNotNull(frame);
        assertTrue(frame.slots().isEmpty());
        assertFalse(frame.signature().isEmpty());
    }
}
