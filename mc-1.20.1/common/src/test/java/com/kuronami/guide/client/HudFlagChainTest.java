package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.kuronami.guide.McBootstrap;
import com.kuronami.guide.bridge.GuideBundleMapper;
import com.kuronami.guide.data.GuideData;
import com.kuronami.guide.data.GuideDataReader;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hud flag end to end: a book that writes no {@code features.hud} keeps the HUD on through the reader, the
 * bundle mapper and the client model, an explicit {@code true} stays on, and an explicit {@code false} stays off.
 * Lives here because {@link ClientModel} needs the Minecraft classes the common test runtime does not load.
 */
class HudFlagChainTest {

    @BeforeAll
    static void bootstrap() {
        McBootstrap.ensure();
    }

    private static JsonObject perBook(String featuresJson) {
        String book = "{\"title\":\"Main\",\"features\":" + featuresJson + "}";
        Map<String, String> books = Map.of("books/main.json", book);
        Map<String, String> chapters = Map.of("chapters/start.json",
                "{\"title\":\"Start\",\"book\":\"main\",\"items\":{\"a\":{\"title\":\"A\"}}}");
        GuideData data = GuideDataReader.read("hud-pack", books, chapters);
        JsonObject bundle = GuideBundleMapper.map(data, new JsonObject()).bundle();
        return bundle.getAsJsonObject("book_settings").getAsJsonObject("hud-pack:main");
    }

    @Test
    void aMissingHudFlagStaysOnThroughTheWholeChain() throws Exception {
        JsonObject perBook = perBook("{}");
        assertTrue(perBook.getAsJsonObject("features").get("hud").getAsBoolean(),
                "the mapper writes the reader's default, which is on");
        assertTrue(ClientModel.bookMeta("hud-pack:main", perBook, "Main").hud());
        assertTrue(ProgressHud.hudEnabledForNode(modelFor(perBook), nodeFor()));
    }

    @Test
    void anExplicitTrueStaysOn() throws Exception {
        JsonObject perBook = perBook("{\"hud\":true}");
        assertTrue(perBook.getAsJsonObject("features").get("hud").getAsBoolean());
        assertTrue(ClientModel.bookMeta("hud-pack:main", perBook, "Main").hud());
        assertTrue(ProgressHud.hudEnabledForNode(modelFor(perBook), nodeFor()));
    }

    @Test
    void anExplicitFalseStaysOff() throws Exception {
        JsonObject perBook = perBook("{\"hud\":false}");
        assertEquals(false, perBook.getAsJsonObject("features").get("hud").getAsBoolean());
        assertEquals(false, ClientModel.bookMeta("hud-pack:main", perBook, "Main").hud());
        assertEquals(false, ProgressHud.hudEnabledForNode(modelFor(perBook), nodeFor()));
    }

    private static ClientModel.Node nodeFor() throws Exception {
        Unsafe unsafe = unsafe();
        ClientModel.Node node = (ClientModel.Node) unsafe.allocateInstance(ClientModel.Node.class);
        set(unsafe, node, ClientModel.Node.class, "key", "hud-pack:start/a");
        return node;
    }

    /** A model with just what the hud check reads: the chapter map, this book's settings, and a literal title. */
    private static ClientModel modelFor(JsonObject perBook) throws Exception {
        Unsafe unsafe = unsafe();
        ClientModel model = (ClientModel) unsafe.allocateInstance(ClientModel.class);
        ClientModel.Chapter chapter = (ClientModel.Chapter) unsafe.allocateInstance(ClientModel.Chapter.class);
        set(unsafe, chapter, ClientModel.Chapter.class, "bookId", "hud-pack:main");
        Map<String, ClientModel.Chapter> chapterOf = new LinkedHashMap<>();
        chapterOf.put("hud-pack:start/a", chapter);
        set(unsafe, model, ClientModel.class, "chapterOf", chapterOf);
        JsonObject bookSettings = new JsonObject();
        bookSettings.add("hud-pack:main", perBook);
        set(unsafe, model, ClientModel.class, "bookSettings", bookSettings);
        Map<String, Component> groupTitles = new LinkedHashMap<>();
        groupTitles.put("hud-pack:main", Component.literal("Main"));
        set(unsafe, model, ClientModel.class, "groupTitles", groupTitles);
        set(unsafe, model, ClientModel.class, "text", new LinkedHashMap<String, String>());
        set(unsafe, model, ClientModel.class, "fallback", new LinkedHashMap<String, String>());
        return model;
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void set(Unsafe unsafe, Object target, Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        unsafe.putObject(target, unsafe.objectFieldOffset(field), value);
    }
}
