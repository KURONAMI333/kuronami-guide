package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wave 3 page parts: quest cards, action buttons, and conditional fences. */
class GuideWave3Test {

    /** The usual fake measurer plus the three wave-3 answers, each steered by a field the test sets. */
    private static final class Fake implements GuidePageLayout.Measurer {
        int questHeight = 30;
        boolean buttonDoneValue;
        final Set<String> trueConditions = new HashSet<>();

        @Override
        public int lineHeight(float scale) {
            return Math.round(10 * scale);
        }

        @Override
        public int width(String text, float scale) {
            return Math.round(text.length() * 6f * scale);
        }

        @Override
        public List<String> wrap(String text, int firstWidth, int width, float scale) {
            List<String> out = new ArrayList<>();
            if (text.isEmpty()) {
                return out;
            }
            int perChar = Math.max(1, Math.round(6 * scale));
            int room = Math.max(perChar, firstWidth);
            StringBuilder line = new StringBuilder();
            int used = 0;
            for (String word : text.split(" ")) {
                if (word.isEmpty()) {
                    continue;
                }
                int wordW = word.length() * perChar;
                if (used > 0 && used + perChar + wordW > room) {
                    out.add(line.toString());
                    line.setLength(0);
                    used = 0;
                    room = Math.max(perChar, width);
                }
                if (wordW > room) {
                    for (char c : word.toCharArray()) {
                        if (used + perChar > room && used > 0) {
                            out.add(line.toString());
                            line.setLength(0);
                            used = 0;
                            room = Math.max(perChar, width);
                        }
                        line.append(c);
                        used += perChar;
                    }
                } else {
                    if (used > 0) {
                        line.append(' ');
                        used += perChar;
                    }
                    line.append(word);
                    used += wordW;
                }
            }
            if (line.length() > 0) {
                out.add(line.toString());
            }
            return out;
        }

        @Override
        public String display(FtbText.Token token) {
            return token.text().isBlank() ? token.target() : token.text();
        }

        @Override
        public int sceneHeight(String target, int width) {
            return 120;
        }

        @Override
        public GuidePageLayout.Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth) {
            if (declaredWidth > 0 && declaredHeight > 0 && declaredWidth <= maxWidth) {
                return new GuidePageLayout.Size(declaredWidth, declaredHeight);
            }
            return new GuidePageLayout.Size(Math.min(maxWidth, 200), 100);
        }

        @Override
        public GuidePageLayout.Size recipeSize(String target) {
            return new GuidePageLayout.Size(120, 60);
        }

        @Override
        public int partHeight(String target, Map<String, String> args, int maxWidth) {
            return 0;
        }

        @Override
        public int questCardHeight(String target, String title, int width) {
            return questHeight;
        }

        @Override
        public boolean buttonDone(String eventId, String when) {
            return buttonDoneValue;
        }

        @Override
        public boolean conditionTrue(String condition) {
            return trueConditions.contains(condition);
        }
    }

    private static List<PageDoc.Block> parse(String raw) {
        return PageDoc.parse(FtbText.descriptionLines(raw));
    }

    private static String blockText(PageDoc.Block block) {
        if (block instanceof PageDoc.Paragraph p) {
            StringBuilder b = new StringBuilder();
            for (FtbText.Token token : p.tokens()) {
                b.append(token.text());
            }
            return b.toString();
        }
        return block.getClass().getSimpleName();
    }

    private static String placedText(GuidePageLayout.Placed placed) {
        if (placed instanceof GuidePageLayout.PlacedParagraph p) {
            StringBuilder b = new StringBuilder();
            for (GuidePageLayout.Line line : p.lines()) {
                for (GuidePageLayout.Piece piece : line.pieces()) {
                    b.append(piece.text());
                }
            }
            return b.toString();
        }
        return placed.getClass().getSimpleName();
    }

    private static List<GuidePageLayout.Placed> placedOf(GuidePageLayout.Page page) {
        return page.blocks();
    }

    private static List<GuidePageLayout.Placed> spreadPlaced(SpreadPageLayout.Document doc) {
        List<GuidePageLayout.Placed> out = new ArrayList<>();
        for (SpreadPageLayout.Spread spread : doc.spreads()) {
            out.addAll(spread.left().blocks());
            out.addAll(spread.right().blocks());
        }
        return out;
    }

    // ------------------------------------------------------------------ parsing

    @Test
    void questCardTokensParse() {
        List<PageDoc.Block> blocks = parse("{quest_card:basics/start title=\"Start here\"}");
        assertEquals(1, blocks.size(), blocks.toString());
        PageDoc.QuestCard card = assertInstanceOf(PageDoc.QuestCard.class, blocks.get(0));
        assertEquals("basics/start", card.target());
        assertEquals("Start here", card.title());

        PageDoc.QuestCard bare = assertInstanceOf(PageDoc.QuestCard.class,
                parse("{quest_card:start}").get(0));
        assertEquals("start", bare.target());
        assertEquals("", bare.title());
    }

    @Test
    void buttonTokensParse() {
        List<PageDoc.Block> blocks = parse("{button:event=example:ritual label=\"Begin the ritual\" "
                + "done_label=\"Ritual done\" when=\"done:basics/start\"}");
        assertEquals(1, blocks.size(), blocks.toString());
        PageDoc.ActionButton button = assertInstanceOf(PageDoc.ActionButton.class, blocks.get(0));
        assertEquals("example:ritual", button.eventId());
        assertEquals("Begin the ritual", button.label());
        assertEquals("Ritual done", button.doneLabel());
        assertEquals("done:basics/start", button.when());
    }

    @Test
    void pageTypeTokensParse() {
        List<PageDoc.Block> blocks = parse("{page_type:example:machine mode=fast label=\"A B\"}");
        assertEquals(1, blocks.size(), blocks.toString());
        PageDoc.PageType head = assertInstanceOf(PageDoc.PageType.class, blocks.get(0));
        assertEquals("example:machine", head.target());
        assertEquals("fast", head.args().get("mode"));
        assertEquals("A B", head.args().get("label"));
    }

    @Test
    void sectionJumpCountsOnlyTheVisibleHeadings() {
        // the anchor index must come from the blocks the layout actually shows: a heading in the untaken
        // :::if branch is not laid out, so counting it (as the unexpanded list does) shifts every later jump
        List<PageDoc.Block> blocks = parse("# Alpha\n:::if done:a/x\n# Secret\n:::\n# Beta\n");
        Fake fake = new Fake();

        List<PageDoc.Block> expanded = GuidePageLayout.expandConditionals(blocks, fake);

        assertEquals(1, PageDoc.matchHeadingIndex(expanded, "Beta"),
                "Beta is the second visible heading once the untaken branch is folded away");
        assertEquals(2, PageDoc.matchHeadingIndex(blocks, "Beta"),
                "the unexpanded list still counts the hidden heading (the old jump target)");
        assertEquals(-1, PageDoc.matchHeadingIndex(expanded, "Secret"),
                "a heading in the untaken branch has no jump target");
        assertEquals(2, PageDoc.tocEntries(expanded).size(), "only Alpha and Beta are laid out");
    }

    @Test
    void conditionalFencesParseWithElseAndNesting() {
        List<PageDoc.Block> blocks = parse(":::if done:a/x\nAlpha\n:::else\nBeta\n:::\n");
        assertEquals(1, blocks.size(), blocks.toString());
        PageDoc.Conditional fence = assertInstanceOf(PageDoc.Conditional.class, blocks.get(0));
        assertEquals("done:a/x", fence.condition());
        assertEquals("Alpha", blockText(fence.thenBlocks().get(0)));
        assertEquals("Beta", blockText(fence.elseBlocks().get(0)));

        List<PageDoc.Block> nested = parse(":::if done:a/x\n:::if read:a/y\nDeep\n:::\n:::\n");
        PageDoc.Conditional outer = assertInstanceOf(PageDoc.Conditional.class, nested.get(0));
        assertEquals(1, outer.thenBlocks().size(), nested.toString());
        PageDoc.Conditional inner = assertInstanceOf(PageDoc.Conditional.class, outer.thenBlocks().get(0));
        assertEquals("read:a/y", inner.condition());
        assertEquals("Deep", blockText(inner.thenBlocks().get(0)));
    }

    @Test
    void ifInsideASecondIfInsideARowKeepsEveryFenceMatched() {
        // :::if > :::row > :::if: each ::: closes only the innermost fence; the outer else stays the outer if's.
        List<PageDoc.Block> blocks = parse(":::if done:a/x\n:::row\n:::if read:a/y\nDeep\n:::else\nOther\n:::\n:::\n:::\nAfter\n");
        assertEquals(2, blocks.size(), blocks::toString);
        PageDoc.Conditional outer = assertInstanceOf(PageDoc.Conditional.class, blocks.get(0));
        assertEquals(1, outer.thenBlocks().size(), outer.thenBlocks()::toString);
        PageDoc.Row row = assertInstanceOf(PageDoc.Row.class, outer.thenBlocks().get(0));
        assertEquals(1, row.columns().size());
        PageDoc.Conditional inner = assertInstanceOf(PageDoc.Conditional.class, row.columns().get(0).get(0));
        assertEquals("read:a/y", inner.condition());
        assertEquals("Deep", blockText(inner.thenBlocks().get(0)));
        assertEquals("Other", blockText(inner.elseBlocks().get(0)));
        assertEquals("After", blockText(blocks.get(1)));
    }

    @Test
    void ifInsideARowKeepsItsOwnClosingFence() {
        // the conditional's ::: must not close the row early, and :::col still splits the row after it.
        List<PageDoc.Block> blocks = parse(":::row\n:::if done:a/x\nDeep\n:::\n:::col\nside\n:::\n");
        assertEquals(1, blocks.size(), blocks::toString);
        PageDoc.Row row = assertInstanceOf(PageDoc.Row.class, blocks.get(0));
        assertEquals(2, row.columns().size(), row.columns()::toString);
        PageDoc.Conditional fence = assertInstanceOf(PageDoc.Conditional.class, row.columns().get(0).get(0));
        assertEquals("Deep", blockText(fence.thenBlocks().get(0)));
        assertEquals("side", blockText(row.columns().get(1).get(0)));
    }

    @Test
    void rowInsideAnIfKeepsItsOwnClosingFence() {
        List<PageDoc.Block> blocks = parse(":::if done:a/x\n:::row\nleft\n:::col\nright\n:::\ninside\n:::\n");
        assertEquals(1, blocks.size(), blocks::toString);
        PageDoc.Conditional outer = assertInstanceOf(PageDoc.Conditional.class, blocks.get(0));
        assertEquals(2, outer.thenBlocks().size(), outer.thenBlocks()::toString);
        PageDoc.Row row = assertInstanceOf(PageDoc.Row.class, outer.thenBlocks().get(0));
        assertEquals(2, row.columns().size());
        assertEquals("left", blockText(row.columns().get(0).get(0)));
        assertEquals("right", blockText(row.columns().get(1).get(0)));
        assertEquals("inside", blockText(outer.thenBlocks().get(1)));
    }

    @Test
    void anUnclosedFenceRunsToTheEndOfThePage() {
        List<PageDoc.Block> blocks = parse(":::if done:a/x\nAlpha\n");
        PageDoc.Conditional fence = assertInstanceOf(PageDoc.Conditional.class, blocks.get(0));
        assertEquals("Alpha", blockText(fence.thenBlocks().get(0)));
        assertTrue(fence.elseBlocks().isEmpty());
    }

    @Test
    void fencesDeeperThanThreeFlattenInsteadOfBreaking() {
        List<PageDoc.Block> blocks = parse(":::if done:a/1\n:::if done:a/2\n:::if done:a/3\n"
                + ":::if done:a/4\nDeep\n:::\n:::\n:::\n:::\n");
        assertEquals(1, blocks.size(), blocks.toString());
        PageDoc.Conditional level1 = assertInstanceOf(PageDoc.Conditional.class, blocks.get(0));
        PageDoc.Conditional level2 = assertInstanceOf(PageDoc.Conditional.class, level1.thenBlocks().get(0));
        PageDoc.Conditional level3 = assertInstanceOf(PageDoc.Conditional.class, level2.thenBlocks().get(0));
        assertEquals("Deep", blockText(level3.thenBlocks().get(0)),
                "the fourth fence is flattened and its lines stay readable");
    }

    // ------------------------------------------------------------------ conditions

    private static final class FakeState implements PageConditions.State {
        final Set<String> doneKeys = Set.of("ch/a");
        final Set<String> claimedKeys = Set.of("ch/b");
        final Set<String> readKeys = Set.of("ch/c");
        final Set<String> lockedKeys = Set.of("ch/z");
        final Map<String, Integer> stages = Map.of("ch/d", 2);

        @Override
        public boolean done(String key) {
            return doneKeys.contains(key);
        }

        @Override
        public boolean claimed(String key) {
            return claimedKeys.contains(key);
        }

        @Override
        public boolean unlocked(String key) {
            return !lockedKeys.contains(key);
        }

        @Override
        public boolean read(String key) {
            return readKeys.contains(key);
        }

        @Override
        public int stage(String key) {
            return stages.getOrDefault(key, 0);
        }
    }

    @Test
    void everyConditionPredicateJudges() {
        PageConditions.State state = new FakeState();
        assertTrue(PageConditions.eval("done:a", "ch", "ch/a", state), "a bare name belongs to the current chapter");
        assertTrue(PageConditions.eval("done:ch/a", "ch", "ch/x", state));
        assertFalse(PageConditions.eval("done:b", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("claimed:b", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("unlocked:a", "ch", "ch/a", state));
        assertFalse(PageConditions.eval("unlocked:z", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("read:c", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("stage:d>=2", "ch", "ch/a", state));
        assertFalse(PageConditions.eval("stage:d>=3", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("stage:ch/d>=1", "other", "ch/a", state));
        assertTrue(PageConditions.eval("self", "ch", "ch/a", state), "self is this page's node");
        assertFalse(PageConditions.eval("self", "ch", "ch/b", state));
        assertTrue(PageConditions.eval("done:self", "ch", "ch/a", state));
    }

    @Test
    void conditionsCombineAndFailSafe() {
        PageConditions.State state = new FakeState();
        assertFalse(PageConditions.eval("not:done:a", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("not:done:b", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("done:a&&read:c", "ch", "ch/a", state));
        assertFalse(PageConditions.eval("done:a&&read:a", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("done:x||read:c", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("not:done:b&&read:c", "ch", "ch/a", state), "not binds its atom first");
        assertFalse(PageConditions.eval("bogus:a", "ch", "ch/a", state), "an unknown predicate is false");
        assertFalse(PageConditions.eval("done:", "ch", "ch/a", state));
        assertFalse(PageConditions.eval("", "ch", "ch/a", state));
        assertFalse(PageConditions.eval("done:a", "ch", "ch/a", null), "no state judges nothing true");
    }

    @Test
    void emptyOperandsJudgeFalseOverall() {
        PageConditions.State state = new FakeState();
        assertFalse(PageConditions.eval("not:", "ch", "ch/a", state),
                "not: with nothing after it must not invert into true");
        assertFalse(PageConditions.eval("|| done:a", "ch", "ch/a", state),
                "a leading empty term poisons the whole expression");
        assertFalse(PageConditions.eval("done:a &&", "ch", "ch/a", state),
                "a trailing empty term poisons the whole expression");
        assertFalse(PageConditions.eval("done:a ||", "ch", "ch/a", state));
        assertFalse(PageConditions.eval("not:|| done:a", "ch", "ch/a", state));
        assertTrue(PageConditions.eval("done:a", "ch", "ch/a", state), "a well-formed expression still reads");
    }

    // ------------------------------------------------------------------ layouts

    private static GuidePageLayout.Page column(Fake measurer, List<PageDoc.Block> blocks) {
        return GuidePageLayout.layout(960, 540, true, true, "Machines", "Title", "Sub", "Back",
                blocks, 0, List.of(), List.of(), measurer);
    }

    @Test
    void theColumnPlacesQuestCardsAndButtons() {
        Fake fake = new Fake();
        List<PageDoc.Block> blocks = parse("{quest_card:basics/start}\n\n"
                + "{button:event=example:go label=\"Go\"}");
        GuidePageLayout.Page page = column(fake, blocks);
        GuidePageLayout.PlacedQuestCard card = placedOf(page).stream()
                .filter(GuidePageLayout.PlacedQuestCard.class::isInstance)
                .map(GuidePageLayout.PlacedQuestCard.class::cast).findFirst().orElseThrow();
        assertEquals("basics/start", card.target());
        assertEquals(30, card.h(), "the card takes the height the measurer answered");
        GuidePageLayout.PlacedActionButton button = placedOf(page).stream()
                .filter(GuidePageLayout.PlacedActionButton.class::isInstance)
                .map(GuidePageLayout.PlacedActionButton.class::cast).findFirst().orElseThrow();
        assertEquals("example:go", button.eventId());
        assertFalse(button.done());
        assertEquals(GuidePageLayout.BUTTON_H, button.h());

        fake.questHeight = 0;
        fake.buttonDoneValue = true;
        GuidePageLayout.Page hidden = column(fake, blocks);
        assertTrue(placedOf(hidden).stream().noneMatch(GuidePageLayout.PlacedQuestCard.class::isInstance),
                "a quest the measurer cannot show takes no row at all");
        GuidePageLayout.PlacedActionButton done = placedOf(hidden).stream()
                .filter(GuidePageLayout.PlacedActionButton.class::isInstance)
                .map(GuidePageLayout.PlacedActionButton.class::cast).findFirst().orElseThrow();
        assertTrue(done.done());
        assertEquals("Go", done.shownLabel(), "no done words written keeps the label");
    }

    @Test
    void theColumnExpandsConditionals() {
        List<PageDoc.Block> blocks = parse(":::if done:a/x\nAlpha\n:::else\nBeta\n:::\n");
        Fake fake = new Fake();
        fake.trueConditions.add("done:a/x");
        String shown = column(fake, blocks).blocks().stream().map(GuideWave3Test::placedText)
                .collect(java.util.stream.Collectors.joining(" "));
        assertTrue(shown.contains("Alpha"), shown);
        assertFalse(shown.contains("Beta"), shown);

        fake.trueConditions.clear();
        String other = column(fake, blocks).blocks().stream().map(GuideWave3Test::placedText)
                .collect(java.util.stream.Collectors.joining(" "));
        assertTrue(other.contains("Beta"), other);
        assertFalse(other.contains("Alpha"), other);
    }

    @Test
    void theSpreadPlacesCardsButtonsAndConditionals() {
        Fake fake = new Fake();
        fake.buttonDoneValue = true;
        List<PageDoc.Block> blocks = parse("{quest_card:basics/start}\n\n"
                + "{button:event=example:go label=\"Go\" done_label=\"Went\" when=\"done:basics/start\"}\n\n"
                + ":::if done:a/x\nAlpha\n:::else\nBeta\n:::\n");
        SpreadPageLayout.Input input = new SpreadPageLayout.Input("Chapter", "Title", null, false, false,
                false, false, false, false, 0, 0, blocks, null, null, List.of(), List.of(), 1f);
        SpreadPageLayout.Document doc = SpreadPageLayout.layout(BookAppearance.Metrics.DEFAULT, fake,
                800, 600, input);
        List<GuidePageLayout.Placed> placed = spreadPlaced(doc);
        GuidePageLayout.PlacedQuestCard card = placed.stream()
                .filter(GuidePageLayout.PlacedQuestCard.class::isInstance)
                .map(GuidePageLayout.PlacedQuestCard.class::cast).findFirst().orElseThrow();
        assertEquals("basics/start", card.target());
        GuidePageLayout.PlacedActionButton button = placed.stream()
                .filter(GuidePageLayout.PlacedActionButton.class::isInstance)
                .map(GuidePageLayout.PlacedActionButton.class::cast).findFirst().orElseThrow();
        assertTrue(button.done());
        assertEquals("Went", button.shownLabel());
        String shown = placed.stream().map(GuideWave3Test::placedText)
                .collect(java.util.stream.Collectors.joining(" "));
        assertTrue(shown.contains("Beta"), "the false branch is the one the spread shows: " + shown);
        assertFalse(shown.contains("Alpha"), shown);
    }
}
