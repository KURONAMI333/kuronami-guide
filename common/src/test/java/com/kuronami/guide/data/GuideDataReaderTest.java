package com.kuronami.guide.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuideDataReaderTest {

    private static final String SPEC_ITEM = """
            {
              "x": 2, "y": 0, "icon": {"id": "kuronami_fi:press"},
              "visible": {"type": "item_stage", "item": "kuronami_fi:p1/melter", "min": 1},
              "stages": [
                {
                  "opens": {"all": [{"type": "item_stage", "item": "kuronami_fi:p1/melter", "min": 1}]},
                  "tasks": [{"type": "item", "item": {"id": "kuronami_fi:press"}, "count": 1}],
                  "cost": [{"type": "value", "value": "insight", "amount": 2}],
                  "rewards": [{"type": "value", "value": "insight", "amount": {"min": 1, "max": 3}}],
                  "page": "press_basics",
                  "lifetime": null
                },
                {
                  "opens": {"type": "value", "value": "insight", "min": 5},
                  "tasks": [{"type": "item", "item": {"id": "kuronami_fi:tungsten_plate"}, "count": 1}],
                  "page": "press_tungsten",
                  "summary": "press_summary"
                }
              ]
            }
            """;

    private static final String BOOK = """
            {"icon": {"id": "minecraft:book"}, "chapters": ["p1"],
             "values": {"insight": {"owner": "team", "start": 0, "max": null}}}
            """;

    private static GuideData read(String book, String items) {
        return readChapter(book, """
                {"book": "kuronami_fi:main", "items": {"press": %s}}
                """.formatted(items));
    }

    private static GuideData readChapter(String book, String chapter) {
        return GuideDataReader.read("kuronami_fi",
                Map.of("books/main.json", book), Map.of("chapters/p1.json", chapter));
    }

    @Test
    void readsTheTwoStageItemFromTheSpec() {
        GuideData data = read(BOOK, SPEC_ITEM);
        Item item = data.item("kuronami_fi:p1/press");
        assertNotNull(item);
        assertEquals("press", item.id());
        assertEquals(2, item.stages().size());

        assertEquals(Condition.Op.LEAF, item.visible().op());
        assertEquals("item_stage", item.visible().leaf().type());
        assertEquals("kuronami_fi:p1/melter", item.visible().leaf().item());
        assertEquals(1.0, item.visible().leaf().min());

        Stage first = item.stages().get(0);
        assertEquals(0, first.index());
        assertEquals(Condition.Op.ALL, first.opens().op());
        assertEquals("kuronami_fi:p1/melter", first.opens().children().get(0).leaf().item());
        assertEquals(1, first.tasks().size());
        assertEquals(1, first.cost().size());
        assertEquals(1, first.rewards().size());
        assertEquals("press_basics", first.page());
        assertEquals(null, first.lifetime());
        assertEquals(2, GuideDataReader.amount(first.cost().get(0).get("amount")).min());
        assertFalse(GuideDataReader.amount(first.cost().get(0).get("amount")).ranged());
        Amount rewardAmount = GuideDataReader.amount(first.rewards().get(0).get("amount"));
        assertTrue(rewardAmount.ranged());
        assertEquals(1, rewardAmount.min());
        assertEquals(3, rewardAmount.max());

        Stage second = item.stages().get(1);
        assertEquals(1, second.index());
        assertEquals(Condition.Op.LEAF, second.opens().op());
        assertEquals("value", second.opens().leaf().type());
        assertEquals("insight", second.opens().leaf().value());
        assertEquals(5.0, second.opens().leaf().min());
        assertEquals("press_tungsten", second.page());
        assertEquals("press_summary", second.summary());
    }

    @Test
    void fieldsWrittenDirectlyOnTheItemBecomeStageZero() {
        GuideData data = read(BOOK, """
                {"tasks": [{"type": "checkmark"}],
                 "rewards": [{"type": "value", "value": "insight", "amount": 1}],
                 "page": "intro"}
                """);
        Item item = data.item("kuronami_fi:p1/press");
        assertEquals(1, item.stages().size());
        Stage stage = item.stages().get(0);
        assertEquals(0, stage.index());
        assertEquals(1, stage.tasks().size());
        assertEquals(1, stage.rewards().size());
        assertEquals("intro", stage.page());
    }

    @Test
    void v1RequiresBecomesStageZeroOpens() {
        GuideData all = read(BOOK, """
                {"requires": {"nodes": ["a", "machines/b"], "mode": "all"}}
                """);
        Condition opens = all.item("kuronami_fi:p1/press").stages().get(0).opens();
        assertEquals(Condition.Op.ALL, opens.op());
        assertEquals(2, opens.children().size());
        assertEquals("kuronami_fi:p1/a", opens.children().get(0).leaf().item());
        assertEquals("kuronami_fi:machines/b", opens.children().get(1).leaf().item());
        assertEquals(1.0, opens.children().get(0).leaf().min());

        GuideData any = read(BOOK, """
                {"requires": {"nodes": ["a", "b"], "mode": "any", "min": 1}}
                """);
        Condition anyOpens = any.item("kuronami_fi:p1/press").stages().get(0).opens();
        assertEquals(Condition.Op.ANY, anyOpens.op());
        assertEquals(1, anyOpens.threshold());
    }

    @Test
    void allWithMinZeroStillNeedsEveryChild() {
        GuideData all = read(BOOK, """
                {"requires": {"nodes": ["a", "b"], "mode": "all", "min": 0}}
                """);
        Condition opens = all.item("kuronami_fi:p1/press").stages().get(0).opens();
        assertEquals(Condition.Op.ALL, opens.op());
        assertEquals(0, opens.threshold(), "all does not turn min 0 into one child");

        com.kuronami.guide.state.GuideRules rules =
                new com.kuronami.guide.state.GuideRules(all, java.util.Set.of());
        com.kuronami.guide.state.GuideState state = new com.kuronami.guide.state.GuideState();
        com.kuronami.guide.state.GuideState.Actor actor =
                new com.kuronami.guide.state.GuideState.Actor("a", "t", "w");
        com.kuronami.guide.state.GuideState.Time now = new com.kuronami.guide.state.GuideState.Time(0, 0);
        assertFalse(rules.evaluate(opens, state, actor, now));
    }

    @Test
    void v1RequiresKeepsPointsAndModsSoTheGateIsNotLooser() {
        GuideData data = readChapter(BOOK, """
                {"book": "kuronami_fi:main", "points": {"pool": "skill"},
                 "items": {"press": {"requires": {"nodes": ["a"], "points": 3, "mods": ["create"]}}}}
                """);
        Condition opens = data.item("kuronami_fi:p1/press").stages().get(0).opens();
        assertEquals(Condition.Op.ALL, opens.op());
        assertEquals(3, opens.children().size());
        assertEquals("kuronami_fi:p1/a", opens.children().get(0).children().get(0).leaf().item());
        Condition.Leaf points = opens.children().get(1).leaf();
        assertEquals("value", points.type());
        assertEquals("kuronami_fi:skill", points.value());
        assertEquals(3, points.min());
        assertEquals("create", opens.children().get(2).leaf().mod());

        GuideData onlyMods = read(BOOK, """
                {"requires": {"mods": ["create"]}}
                """);
        Condition modGate = onlyMods.item("kuronami_fi:p1/press").stages().get(0).opens();
        assertEquals("mod_loaded", modGate.leaf().type());
    }

    @Test
    void v1RepeatBecomesStageZeroLifetimeAndV2LifetimeWins() {
        GuideData repeated = read(BOOK, """
                {"repeat": {"cooldown": 30, "max": 3}}
                """);
        Lifetime lifetime = repeated.item("kuronami_fi:p1/press").stages().get(0).lifetime();
        assertEquals(30, lifetime.resetAfterSeconds());
        assertEquals(3, lifetime.max());

        GuideData booleanRepeat = read(BOOK, """
                {"repeat": true}
                """);
        assertEquals(0, booleanRepeat.item("kuronami_fi:p1/press").stages().get(0).lifetime().resetAfterSeconds());
        assertEquals(null, booleanRepeat.item("kuronami_fi:p1/press").stages().get(0).lifetime().max());

        GuideData both = read(BOOK, """
                {"repeat": {"cooldown": 30}, "lifetime": {"reset_after": 60, "max": 2}}
                """);
        Lifetime bothLifetime = both.item("kuronami_fi:p1/press").stages().get(0).lifetime();
        assertEquals(60, bothLifetime.resetAfterSeconds());
        assertEquals(2, bothLifetime.max());
    }

    @Test
    void chaptersWithoutABookGoToTheImplicitDefaultBook() {
        GuideData data = GuideDataReader.read("kuronami_fi", Map.of(),
                Map.of("chapters/p1.json", "{\"items\": {\"press\": {}}}"));
        Book book = data.books().get("kuronami_fi:default");
        assertNotNull(book);
        assertTrue(book.implicit());
        assertEquals("kuronami_fi:default", data.chapters().get("kuronami_fi:p1").bookId());
        assertTrue(book.chapters().contains("p1"));
        assertEquals(Features.DEFAULT, book.features());
        assertEquals("free", book.order());
    }

    @Test
    void featuresDefaultsAndOverridesFollowBookChapterItem() {
        GuideData data = readChapter("""
                {"features": {"open_without_book": false, "hud": true}}
                """, """
                {"book": "kuronami_fi:main", "features": {"hud": false},
                 "items": {"press": {"features": {"reveal": "all"}, "stages": [{}]}}}
                """);
        Features book = data.books().get("kuronami_fi:main").features();
        assertFalse(book.openWithoutBook());
        assertTrue(book.bookItem());
        assertTrue(book.lookupKey());
        assertTrue(book.sign());
        assertTrue(book.hud());
        assertTrue(book.questWithText());
        assertEquals("same_tier", book.reveal());
        assertTrue(book.autoClaim());

        Features chapter = data.chapters().get("kuronami_fi:p1").features();
        assertFalse(chapter.hud());
        assertFalse(chapter.openWithoutBook());
        assertEquals("same_tier", chapter.reveal());

        Features item = data.item("kuronami_fi:p1/press").features();
        assertEquals("all", item.reveal());
        assertFalse(item.hud());
        assertTrue(item.autoClaim());
    }

    @Test
    void amountAndCountAcceptNumbersAndRanges() {
        JsonElement fixed = JsonParser.parseString("{\"amount\": 4}");
        Amount amount = GuideDataReader.amount(fixed.getAsJsonObject().get("amount"));
        assertEquals(4, amount.min());
        assertEquals(4, amount.max());
        assertFalse(amount.ranged());

        JsonElement range = JsonParser.parseString("{\"count\": {\"min\": 1, \"max\": 3}}");
        Amount count = GuideDataReader.amount(range.getAsJsonObject().get("count"));
        assertTrue(count.ranged());
        assertEquals(1, count.min());
        assertEquals(3, count.max());
    }

    @Test
    void layoutAndOrderUseTheirDefaults() {
        GuideData data = readChapter("""
                {"order": "sequential"}
                """, """
                {"book": "kuronami_fi:main", "items": {}}
                """);
        assertEquals("sequential", data.books().get("kuronami_fi:main").order());
        assertEquals("tree", data.chapters().get("kuronami_fi:p1").layout());
        assertEquals("research", GuideDataReader.read("kuronami_fi",
                Map.of("books/main.json", BOOK),
                Map.of("chapters/p1.json", "{\"layout\": \"research\", \"items\": {}}"))
                .chapters().get("kuronami_fi:p1").layout());
    }

    @Test
    void chapterPointsDeclareAnImplicitTeamValue() {
        GuideData data = readChapter(BOOK, """
                {"book": "kuronami_fi:main", "points": {"start": 0}, "items": {}}
                """);
        ValueDecl value = data.books().get("kuronami_fi:main").values().get("kuronami_fi:p1");
        assertNotNull(value);
        assertEquals(ValueDecl.Owner.TEAM, value.owner());
    }

    @Test
    void extendFoldsIntoTheTargetBookInTheSameNamespace() {
        GuideData data = GuideDataReader.read("kuronami_fi",
                Map.of("books/main.json", """
                        {"icon": {"id": "minecraft:book"}, "chapters": ["p1"],
                         "values": {"insight": {"owner": "team", "start": 0, "max": null}},
                         "settings": {"landing": "main"}, "macros": {"a": "1"},
                         "features": {"hud": false}}
                        """, "books/extra.json", """
                        {"chapters": ["p2"], "extend": "main",
                         "values": {"insight": {"owner": "team", "start": 3, "max": null},
                                    "luck": {"owner": "team", "start": 0, "max": null}},
                         "settings": {"open_sound": "ding"}, "macros": {"b": "2"},
                         "features": {"book_item": false}}
                        """),
                Map.of("chapters/p1.json", "{\"book\": \"kuronami_fi:main\", \"items\": {}}",
                        "chapters/p2.json", "{\"book\": \"kuronami_fi:extra\", \"items\": {}}"));
        assertEquals(1, data.books().size(), "the extending book never stands on its own");
        Book main = data.books().get("kuronami_fi:main");
        assertNotNull(main);
        assertTrue(main.chapters().contains("p1"));
        assertTrue(main.chapters().contains("p2"));
        assertEquals("kuronami_fi:main", data.chapters().get("kuronami_fi:p2").bookId());
        assertEquals("1", main.macros().get("a"));
        assertEquals("2", main.macros().get("b"));
        assertEquals(3.0, main.values().get("kuronami_fi:insight").start());
        assertNotNull(main.values().get("kuronami_fi:luck"));
        assertEquals("main", main.settings().get("landing").getAsString());
        assertEquals("ding", main.settings().get("open_sound").getAsString());
        assertFalse(main.features().hud(), "the target's explicit hud stays off");
        assertFalse(main.features().bookItem(), "the extending book's explicit book_item folds in");
    }

    @Test
    void extendWithAMissingTargetKeepsTheBookAndWarns() {
        GuideDataReader.ReadResult result = GuideDataReader.readWithPages("kuronami_fi",
                Map.of("books/extra.json", "{\"chapters\": [\"p2\"], \"extend\": \"ghost\"}"),
                Map.of("chapters/p2.json", "{\"book\": \"kuronami_fi:extra\", \"items\": {}}"),
                Map.of());
        assertNotNull(result.data().books().get("kuronami_fi:extra"));
        assertTrue(result.problems().stream().anyMatch(p ->
                p.severity() == GuideDataValidator.Severity.WARNING
                        && p.message().contains("extend target 'kuronami_fi:ghost' was not found")));
    }

    @Test
    void threeDeepExtendChainFoldsIntoTheFinalBookInAnyReadOrder() {
        // b is read first, then a (extends b), then c (the book both ultimately extend): a one-hop-at-a-time
        // fold lost a when b disappeared into c before a was seen
        Map<String, String> books = new java.util.LinkedHashMap<>();
        books.put("books/b.json", """
                {"chapters": ["pb"], "extend": "c", "macros": {"bonly": "B", "shared": "from-b"}}
                """);
        books.put("books/a.json", """
                {"chapters": ["pa"], "extend": "b", "macros": {"aonly": "A"}}
                """);
        // the final target carries its macros only in settings: the extending books' top-level macros must not hide them
        books.put("books/c.json", """
                {"chapters": ["pc"], "settings": {"macros": {"tonly": "T", "shared": "from-c-settings"}}}
                """);
        Map<String, String> chapters = new java.util.LinkedHashMap<>();
        chapters.put("chapters/pa.json", "{\"book\": \"kuronami_fi:a\", \"items\": {}}");
        chapters.put("chapters/pb.json", "{\"book\": \"kuronami_fi:b\", \"items\": {}}");
        chapters.put("chapters/pc.json", "{\"book\": \"kuronami_fi:c\", \"items\": {}}");

        GuideData data = GuideDataReader.read("kuronami_fi", books, chapters);

        assertEquals(1, data.books().size(), "both extending books fold into the final target");
        Book c = data.books().get("kuronami_fi:c");
        assertNotNull(c);
        assertEquals("kuronami_fi:c", data.chapters().get("kuronami_fi:pa").bookId());
        assertEquals("kuronami_fi:c", data.chapters().get("kuronami_fi:pb").bookId());
        assertTrue(c.chapters().containsAll(java.util.List.of("pc", "pb", "pa")), c.chapters().toString());
        assertEquals("T", c.macros().get("tonly"), "the target's settings macros survive the fold");
        assertEquals("B", c.macros().get("bonly"));
        assertEquals("A", c.macros().get("aonly"));
        assertEquals("from-b", c.macros().get("shared"), "the nearer extending book wins per key");
    }

    @Test
    void cyclicExtendKeepsBothBooksAndWarns() {
        Map<String, String> books = new java.util.LinkedHashMap<>();
        books.put("books/a.json", "{\"chapters\": [\"pa\"], \"extend\": \"b\"}");
        books.put("books/b.json", "{\"chapters\": [\"pb\"], \"extend\": \"a\"}");

        GuideDataReader.ReadResult result = GuideDataReader.readWithPages("kuronami_fi", books,
                Map.of(), Map.of());

        assertEquals(2, result.data().books().size(), "a cycle folds nothing instead of looping");
        assertTrue(result.problems().stream().anyMatch(p ->
                p.severity() == GuideDataValidator.Severity.WARNING && p.message().contains("cycle")),
                result.problems().toString());
    }
}
