package com.kuronami.guide.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.McBootstrap;
import com.kuronami.guide.client.compat.CrateViewerData;
import com.kuronami.guide.client.viewer.QuestViewerData;
import com.kuronami.guide.giver.GiverOpen;
import com.kuronami.guide.giver.GiverTarget;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code features.*} switches at their client decision points. Lives here because {@link ItemTooltips},
 * {@link QuestBand} and the viewer data read Minecraft classes the common test runtime does not load
 * (same reason as {@link HudFlagChainTest}).
 */
class FeaturesSwitchesTest {

    @BeforeAll
    static void bootstrap() {
        McBootstrap.ensure();
    }

    private static final String NODE_KEY = "test:p1/a";

    private static ClientModel.BookFeatures featuresOff(String key) {
        var json = JsonParser.parseString("{\"" + key + "\": false}").getAsJsonObject();
        return ClientModel.BookFeatures.DEFAULT.overlay(json);
    }

    private static ClientModel.BookMeta metaWith(ClientModel.BookFeatures features) {
        return new ClientModel.BookMeta("test:main", "Main", null, null, "column", "tree",
                null, null, null, null, null, null, Map.of(), null, null, null,
                BookShell.EMPTY, true, null, true, features);
    }

    // book_item -----------------------------------------------------------------

    @Test
    void bookItemSwitchBlocksItemOpeningOnly() {
        assertTrue(BookIndexLogic.allowsBookItem(metaWith(ClientModel.BookFeatures.DEFAULT)));
        assertFalse(BookIndexLogic.allowsBookItem(metaWith(featuresOff("book_item"))));
        assertTrue(BookIndexLogic.allowsBookItem((ClientModel.BookMeta) null),
                "a book with no known form keeps the old behaviour");

        var on = new BookIndexLogic.VisibleBook("test:on", "On", List.of());
        var off = new BookIndexLogic.VisibleBook("test:off", "Off", List.of());
        Map<String, ClientModel.BookMeta> metas = Map.of(
                "test:on", metaWith(ClientModel.BookFeatures.DEFAULT),
                "test:off", metaWith(featuresOff("book_item")));
        assertEquals(List.of(on), BookIndexLogic.itemOpenableBooks(List.of(on, off), metas::get));
    }

    // lookup_key / item_tooltips decision helpers --------------------------------

    @Test
    void lookupAndTooltipHelpersFollowTheSwitches() {
        assertFalse(ItemTooltips.lookupAllowed(featuresOff("lookup_key")));
        assertTrue(ItemTooltips.lookupAllowed(null));
        assertTrue(ItemTooltips.lookupAllowed(ClientModel.BookFeatures.DEFAULT));
        assertFalse(ItemTooltips.itemTooltipsAllowed(featuresOff("item_tooltips")));
        assertTrue(ItemTooltips.itemTooltipsAllowed(null));
        assertTrue(ItemTooltips.itemTooltipsAllowed(ClientModel.BookFeatures.DEFAULT));
    }

    // quest_with_text / rewards (client rows) -----------------------------------

    @Test
    void questBandHelpersFollowTheSwitches() {
        assertFalse(QuestBand.questWithTextAllowed(featuresOff("quest_with_text")));
        assertTrue(QuestBand.questWithTextAllowed(null));
        assertTrue(QuestBand.questWithTextAllowed(ClientModel.BookFeatures.DEFAULT));
        assertFalse(QuestBand.rewardsAllowed(featuresOff("rewards")));
        assertTrue(QuestBand.rewardsAllowed(null));
        assertTrue(QuestBand.rewardsAllowed(ClientModel.BookFeatures.DEFAULT));
    }

    // points (client header) -----------------------------------------------------

    @Test
    void pointsSwitchHidesTheSkillHeader() {
        assertFalse(BookIndexLogic.pointsHeaderShown(featuresOff("points")));
        assertTrue(BookIndexLogic.pointsHeaderShown(null));
        assertTrue(BookIndexLogic.pointsHeaderShown(ClientModel.BookFeatures.DEFAULT));
    }

    // viewer_tabs -----------------------------------------------------------------

    @Test
    void viewerTabsSwitchExcludesQuestsAndSolelyOwnedCrates() {
        assertFalse(QuestViewerData.viewerTabsAllowed(featuresOff("viewer_tabs")));
        assertTrue(QuestViewerData.viewerTabsAllowed(null));
        assertTrue(QuestViewerData.viewerTabsAllowed(ClientModel.BookFeatures.DEFAULT));
        assertFalse(CrateViewerData.viewerTabsAllowed(featuresOff("viewer_tabs")));

        assertFalse(CrateViewerData.tableVisible(true, false),
                "a table rolled only by tabs-off books leaves the viewers");
        assertTrue(CrateViewerData.tableVisible(true, true),
                "a table also rolled by a tabs-on book stays");
        assertTrue(CrateViewerData.tableVisible(false, false),
                "an unreferenced table keeps its tab");
        assertTrue(CrateViewerData.tableVisible(false, true));
    }

    // sign ------------------------------------------------------------------------

    @Test
    void signSwitchClosesGiversForThatBook() {
        var node = GiverTarget.node("pack:basics/start");
        var chapter = GiverTarget.chapter("pack:basics");
        assertEquals(GiverOpen.Mode.NODE, GiverOpen.mode(node, false, true, true, true));
        assertEquals(GiverOpen.Mode.NONE, GiverOpen.mode(node, false, true, true, false));
        assertEquals(GiverOpen.Mode.CHAPTER, GiverOpen.mode(chapter, false, true, false, true));
        assertEquals(GiverOpen.Mode.NONE, GiverOpen.mode(chapter, false, true, false, false));
        assertEquals(GiverOpen.Mode.NODE, GiverOpen.mode(node, false, true, true),
                "the old three-argument decision is unchanged (sign allowed)");
    }

    // through a real (allocated) model ---------------------------------------------

    @Test
    void modelResolvesSwitchesPerNodeAndUnassignedNodesStayOn() throws Exception {
        ClientModel model = modelWithFeatures("""
                {"lookup_key": false, "book_item": false, "quest_with_text": false,
                 "viewer_tabs": false, "item_tooltips": false, "points": false, "rewards": false}
                """);
        ClientModel.BookFeatures f = model.featuresForNode(NODE_KEY);
        assertFalse(f.lookupKey());
        assertFalse(f.bookItem());
        assertFalse(f.questWithText());
        assertFalse(f.viewerTabs());
        assertFalse(f.itemTooltips());
        assertFalse(f.points());
        assertFalse(f.rewards());

        ClientModel.BookFeatures unassigned = model.featuresForNode("test:p1/unknown");
        assertEquals(ClientModel.BookFeatures.DEFAULT, unassigned);
        assertTrue(unassigned.lookupKey());
    }

    @Test
    void guideKeyGateThroughTheModelSkipsTheBlockedBook() throws Exception {
        ClientModel model = modelWithFeatures("{\"lookup_key\": false}");
        Predicate<String> allowed = key -> ItemTooltips.lookupAllowed(model.featuresForNode(key));
        Map<String, List<GuideIndex.Ref>> byItem = Map.of("minecraft:raw_iron",
                List.of(new GuideIndex.Ref(NODE_KEY, "test:p1"),
                        new GuideIndex.Ref("other/page", "other")));
        assertEquals("other/page", GuideIndex.pickFor("minecraft:raw_iron",
                List.of(NODE_KEY), List.of(NODE_KEY), byItem, ref -> true, true, allowed),
                "the guide key skips the blocked node's want, tag and page refs");
        assertNull(GuideIndex.pickFor("minecraft:raw_iron",
                List.of(NODE_KEY), List.of(), Map.of(), ref -> true, true, allowed),
                "nothing allowed remains to open");
        assertEquals(NODE_KEY, GuideIndex.pickFor("minecraft:raw_iron",
                List.of(NODE_KEY), List.of(), byItem, ref -> true, false, allowed),
                "the open key is not gated by lookup_key");
    }

    @Test
    void pageBandThroughTheModelFollowsQuestWithText() throws Exception {
        ClientModel.Node node = nodeWithTask();
        ClientModel.Chapter chapter = chapterOf(node);

        ClientModel off = modelWithFeatures("{\"quest_with_text\": false}", node, chapter);
        assertFalse(QuestBand.has(off, node, chapter),
                "quest_with_text=false removes the band from the node's pages");

        ClientModel on = modelWithFeatures("{}", node, chapter);
        assertTrue(QuestBand.has(on, node, chapter));
    }

    // -- allocated model (same approach as HudFlagChainTest) --

    private static ClientModel modelWithFeatures(String featuresJson) throws Exception {
        ClientModel.Node node = nodeWithTask();
        return modelWithFeatures(featuresJson, node, chapterOf(node));
    }

    private static ClientModel modelWithFeatures(String featuresJson, ClientModel.Node node,
                                                 ClientModel.Chapter chapter) throws Exception {
        Unsafe unsafe = unsafe();
        ClientModel model = (ClientModel) unsafe.allocateInstance(ClientModel.class);
        Map<String, ClientModel.Chapter> chapterOf = new LinkedHashMap<>();
        chapterOf.put(node.key, chapter);
        set(unsafe, model, ClientModel.class, "chapterOf", chapterOf);
        Map<String, ClientModel.Node> nodesByKey = new LinkedHashMap<>();
        nodesByKey.put(node.key, node);
        set(unsafe, model, ClientModel.class, "nodesByKey", nodesByKey);
        JsonObject bookSettings = new JsonObject();
        JsonObject perBook = new JsonObject();
        perBook.add("features", JsonParser.parseString(featuresJson).getAsJsonObject());
        bookSettings.add("test:main", perBook);
        set(unsafe, model, ClientModel.class, "bookSettings", bookSettings);
        Map<String, Component> groupTitles = new LinkedHashMap<>();
        groupTitles.put("test:main", Component.literal("Main"));
        set(unsafe, model, ClientModel.class, "groupTitles", groupTitles);
        set(unsafe, model, ClientModel.class, "text", new LinkedHashMap<String, String>());
        set(unsafe, model, ClientModel.class, "fallback", new LinkedHashMap<String, String>());
        return model;
    }

    private static ClientModel.Node nodeWithTask() throws Exception {
        Unsafe unsafe = unsafe();
        ClientModel.Task task = (ClientModel.Task) unsafe.allocateInstance(ClientModel.Task.class);
        setBool(unsafe, task, ClientModel.Task.class, "skipped", false);
        ClientModel.Node node = (ClientModel.Node) unsafe.allocateInstance(ClientModel.Node.class);
        set(unsafe, node, ClientModel.Node.class, "key", NODE_KEY);
        set(unsafe, node, ClientModel.Node.class, "tasks", List.of(task));
        set(unsafe, node, ClientModel.Node.class, "rewards", List.of());
        set(unsafe, node, ClientModel.Node.class, "rewardLines", List.of());
        set(unsafe, node, ClientModel.Node.class, "choice", List.of());
        return node;
    }

    private static ClientModel.Chapter chapterOf(ClientModel.Node node) throws Exception {
        Unsafe unsafe = unsafe();
        ClientModel.Chapter chapter = (ClientModel.Chapter) unsafe.allocateInstance(ClientModel.Chapter.class);
        set(unsafe, chapter, ClientModel.Chapter.class, "bookId", "test:main");
        set(unsafe, chapter, ClientModel.Chapter.class, "id", "test:p1");
        return chapter;
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void set(Unsafe unsafe, Object target, Class<?> owner, String name, Object value)
            throws Exception {
        Field field = owner.getDeclaredField(name);
        unsafe.putObject(target, unsafe.objectFieldOffset(field), value);
    }

    private static void setBool(Unsafe unsafe, Object target, Class<?> owner, String name, boolean value)
            throws Exception {
        Field field = owner.getDeclaredField(name);
        unsafe.putBoolean(target, unsafe.objectFieldOffset(field), value);
    }
}
