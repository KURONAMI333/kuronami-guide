package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;

/**
 * The blocks a guide page's description is made of (2026-12-05). The description reaches us as {@link FtbText.Line}s,
 * the same lines the details sheet already draws; this turns them into the page's one column: headings, paragraphs,
 * bullets, callouts, rules and the standalone scene, image and recipe rows.
 * <p>
 * Plain Java on purpose: the page's layout can be worked out and tested without the game, and the parser never decides
 * where anything is drawn. Inline {@code **bold**} becomes {@code §l ... §r} in the TEXT tokens (an unclosed marker is
 * left as written), so the drawing code keeps its existing markup path.
 */
final class PageDoc {

    /** One block of the page, in source order. */
    sealed interface Block permits Heading, Bullet, Callout, Rule, Scene, Image, RecipeRow, PartRow, Paragraph, Flavor,
            Table, Toc, SubPages, Spotlight, EntityView, ItemGrid, Row, QuestCard, ActionButton, Conditional, PageType,
            Stamp, Card, PageBreak, SpreadSplit, ModelView, Drops {
    }

    /** An explicit page break ({@code {page_break}}): starts a fresh page in spread mode. */
    record PageBreak() implements Block {
    }

    /**
     * An explicit two-page spread ({@code :::spread} with {@code :::left}/{@code :::right} or {@code ---column---}):
     * places {@code leftBlocks} on a fresh left page and {@code rightBlocks} on its facing right page in spread mode.
     */
    record SpreadSplit(List<Block> leftBlocks, List<Block> rightBlocks) implements Block {
        SpreadSplit {
            leftBlocks = leftBlocks == null ? List.of() : List.copyOf(leftBlocks);
            rightBlocks = rightBlocks == null ? List.of() : List.copyOf(rightBlocks);
        }
    }

    /** {@code # }, {@code ## } or {@code ### } at the head of a line, with the marker removed. */
    record Heading(int level, List<FtbText.Token> tokens) implements Block {
    }

    /** {@code - }, {@code * } or {@code ・} at the head of a line, with the marker removed. */
    record Bullet(List<FtbText.Token> tokens) implements Block {
    }

    /** Consecutive {@code > } lines; {@code > ! } is a warning. Each entry is one stripped source line. */
    record Callout(boolean warning, List<List<FtbText.Token>> lines) implements Block {
    }

    /** A line of {@code ---} or {@code ***}. */
    record Rule() implements Block {
    }

    /**
     * Card flavour: consecutive {@code > ~ } (or {@code >~ }) lines. When the last line opens with {@code -- } or
     * {@code — }, that line is the attribution with its marker removed, and {@code null} when the block signs nothing.
     */
    record Flavor(List<List<FtbText.Token>> lines, List<FtbText.Token> attribution) implements Block {
    }

    /** A standalone {@code {scene:...}} token; surrounding text stays a paragraph. */
    record Scene(String target) implements Block {
    }

    /**
     * A standalone {@code {image:...}} / {@code {gallery:...}} token: one or more texture paths (an album shows one
     * at a time), the size the description declared (0 when it declared none), an optional caption drawn under the
     * picture, whether a frame is drawn around it and whether it opens the enlarged lightbox.
     */
    record Image(List<String> targets, int width, int height, String caption, boolean border, boolean zoomable)
            implements Block {
        Image {
            targets = targets == null ? List.of() : List.copyOf(targets);
            caption = caption == null ? "" : caption;
        }

        /** The single-picture form every description before albums wrote. */
        Image(String target, int width, int height) {
            this(target == null ? List.of() : List.of(target), width, height, "", false, true);
        }

        /** The first (or only) picture: the one a single-image description always showed. */
        String target() {
            return targets.isEmpty() ? "" : targets.get(0);
        }
    }

    /**
     * A standalone {@code {spotlight:...}} token: one centred frame holding an enlarged item (several items, or a
     * {@code #tag}, turn over once a second), a title above it (blank: the shown item's name) and a caption below.
     * Clicking the item opens its recipes when {@code linkRecipe} holds. {@code scale} sizes the item (32px at 1x).
     */
    record Spotlight(List<String> items, String title, String caption, boolean linkRecipe, float scale)
            implements Block {
        Spotlight {
            items = items == null ? List.of() : List.copyOf(items);
            title = title == null ? "" : title;
            caption = caption == null ? "" : caption;
            if (Float.isNaN(scale) || scale <= 0f) {
                scale = 1.0f;
            }
            scale = Math.max(0.5f, Math.min(3.0f, scale));
        }

        Spotlight(List<String> items, String title, String caption, boolean linkRecipe) {
            this(items, title, caption, linkRecipe, 1.0f);
        }
    }

    /**
     * A standalone {@code {entity_view:...}} token: a 3D entity turning in a framed box. {@code scale} and
     * {@code height} are clamped here so every construction (parsed or written by hand) lands in the same range.
     * {@code style} is {@code "normal"}, {@code "silhouette"} or {@code "ink"}; {@code tint} is an optional ARGB
     * override parsed from {@code #RGB}/{@code #RRGGBB}/{@code #AARRGGBB}.
     */
    record EntityView(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                      String name, int height, String nbt, String style,
                      @org.jetbrains.annotations.Nullable Integer tint) implements Block {
        EntityView {
            entityId = entityId == null ? "" : entityId;
            if (Float.isNaN(scale) || scale <= 0f) {
                scale = 1.0f;
            }
            scale = Math.max(0.1f, Math.min(4.0f, scale));
            if (Float.isNaN(offset)) {
                offset = 0.0f;
            }
            if (Float.isNaN(defaultRotation)) {
                defaultRotation = -45.0f;
            }
            if (height <= 0) {
                height = 100;
            }
            height = Math.max(40, Math.min(220, height));
            name = name == null ? "" : name;
            nbt = nbt == null ? "" : nbt;
            style = normalizeEntityStyle(style, false);
        }

        /** An entity view without NBT dressing: the plain entity of its id. */
        EntityView(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                   String name, int height) {
            this(entityId, scale, offset, rotate, defaultRotation, name, height, null, "normal", null);
        }

        /** An entity view before {@code style}/{@code tint} existed: normal rendering. */
        EntityView(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                   String name, int height, String nbt) {
            this(entityId, scale, offset, rotate, defaultRotation, name, height, nbt, "normal", null);
        }
    }

    /**
     * Universal 3D exhibition stage ({@code {model_view:...}}) supporting {@code item}, {@code armor_set},
     * {@code block}, and {@code entity} modes with automatic bounding fit, drag rotation, and optional tint/style.
     */
    record ModelView(String target, String mode, boolean autoScale, float scale, boolean rotate,
                     float yaw, float pitch, int height, String name, String style,
                     @org.jetbrains.annotations.Nullable Integer tint,
                     String head, String chest, String legs, String feet, String mainhand, String offhand,
                     String blockState, String nbt) implements Block {
        ModelView {
            target = target == null ? "" : target.strip();
            head = head == null ? "" : head.strip();
            chest = chest == null ? "" : chest.strip();
            legs = legs == null ? "" : legs.strip();
            feet = feet == null ? "" : feet.strip();
            mainhand = mainhand == null ? "" : mainhand.strip();
            offhand = offhand == null ? "" : offhand.strip();
            blockState = blockState == null ? "" : blockState.strip();
            nbt = nbt == null ? "" : nbt;
            boolean hasArmor = !head.isEmpty() || !chest.isEmpty() || !legs.isEmpty() || !feet.isEmpty()
                    || !mainhand.isEmpty() || !offhand.isEmpty();
            mode = ModelStageMath.normalizeMode(mode, hasArmor, !blockState.isEmpty());
            if (Float.isNaN(scale) || scale <= 0f) {
                scale = 1.0f;
            }
            scale = Math.max(0.1f, Math.min(4.0f, scale));
            if (Float.isNaN(yaw)) {
                yaw = -35.0f;
            }
            if (Float.isNaN(pitch)) {
                pitch = "block".equals(mode) ? 22.0f : ("item".equals(mode) ? 18.0f : 12.0f);
            }
            pitch = Math.max(-85.0f, Math.min(85.0f, pitch));
            if (height <= 0) {
                height = 104;
            }
            height = Math.max(44, Math.min(240, height));
            name = name == null ? "" : name;
            style = normalizeEntityStyle(style, false);
        }
    }

    /** One entry inside a {@code {drops:...}} loot table block. */
    record DropEntry(String target, int count, String chance) {
        DropEntry {
            target = target == null ? "" : target.strip();
            count = Math.max(1, Math.min(9999, count));
            chance = chance == null ? "" : chance.strip();
        }
    }

    /** Data-driven drops/loot block ({@code {drops:item1[@25%][*2],... [title="..."]}}). */
    record Drops(List<DropEntry> entries, String title) implements Block {
        Drops {
            entries = entries == null ? List.of() : List.copyOf(entries);
            title = title == null ? "" : title.strip();
        }
    }

    /**
     * A standalone {@code {stamp:<tex> [size=28] [align=left|center|right]}} block: an inline seal or mark image
     * placed in the page flow (including inside {@code :::if} blocks).
     */
    record Stamp(String texture, int size, Align align) implements Block {
        Stamp {
            texture = texture == null ? "" : texture.strip();
            if (size <= 0) {
                size = 28;
            }
            size = Math.max(12, Math.min(96, size));
            align = align == null ? Align.RIGHT : align;
        }
    }

    /** One cell of an item grid: an item id (a {@code #tag} keeps its {@code #}) and how many of it the cell shows. */
    record ItemSlot(String target, int count) {
    }

    /**
     * A standalone {@code {item_grid:...}} token: {@code cols} slots on a 20px pitch at 1x (18px cells). {@code cols}
     * 0 (or more than fit) wraps by the room the layout has; the layout resolves the columns actually used.
     * {@code scale} grows the cells; {@code labelsMode} is {@code "true"}, {@code "false"} or {@code "auto"}.
     */
    record ItemGrid(List<ItemSlot> items, int cols, float scale, boolean labels, String labelsMode) implements Block {
        ItemGrid {
            items = items == null ? List.of() : List.copyOf(items);
            cols = Math.max(0, cols);
            if (Float.isNaN(scale) || scale <= 0f) {
                scale = 1.0f;
            }
            scale = Math.max(0.75f, Math.min(3.0f, scale));
            labelsMode = normalizeItemGridLabelsMode(labelsMode, labels);
            labels = !"false".equals(labelsMode);
        }

        ItemGrid(List<ItemSlot> items, int cols, float scale, boolean labels) {
            this(items, cols, scale, labels, labels ? "true" : "false");
        }

        ItemGrid(List<ItemSlot> items, int cols) {
            this(items, cols, 1.0f);
        }

        ItemGrid(List<ItemSlot> items, int cols, float scale) {
            this(items, cols, scale, false, "false");
        }

        boolean isAutoLabels() {
            return "auto".equals(labelsMode);
        }
    }

    static String normalizeItemGridLabelsMode(@org.jetbrains.annotations.Nullable String raw, boolean fallback) {
        if (raw != null && !raw.isBlank()) {
            String s = raw.strip().toLowerCase(java.util.Locale.ROOT);
            if ("auto".equals(s)) {
                return "auto";
            }
            if ("true".equals(s) || "yes".equals(s) || "1".equals(s)) {
                return "true";
            }
            if ("false".equals(s) || "no".equals(s) || "0".equals(s)) {
                return "false";
            }
        }
        return fallback ? "true" : "false";
    }

    /**
     * A fenced row ({@code :::row} … {@code :::col} … {@code :::}): blocks laid side by side, split by their
     * {@code weights} (one per column, positive). When a column would come out narrower than the layout's minimum
     * the layout stacks the columns instead; the block itself does not decide that.
     */
    record Row(List<List<Block>> columns, List<Integer> weights) implements Block {
        Row {
            List<List<Block>> copied = new ArrayList<>();
            if (columns != null) {
                for (List<Block> column : columns) {
                    copied.add(column == null ? List.of() : List.copyOf(column));
                }
            }
            columns = List.copyOf(copied);
            List<Integer> sized = new ArrayList<>(columns.size());
            for (int i = 0; i < columns.size(); i++) {
                int weight = weights != null && i < weights.size() && weights.get(i) != null ? weights.get(i) : 1;
                sized.add(Math.max(1, weight));
            }
            weights = List.copyOf(sized);
        }
    }

    /** A standalone {@code {embed:...}} token, drawn by the installed recipe viewer's own layout when one is present. */
    record RecipeRow(String target) implements Block {
    }

    /**
     * A standalone {@code {part:<id> key=value}} token: a piece another mod draws in the page, with the arguments
     * the line wrote. An id with no registered piece draws no row.
     */
    record PartRow(String target, java.util.Map<String, String> args) implements Block {
        PartRow {
            args = args == null ? java.util.Map.of() : java.util.Map.copyOf(args);
        }
    }

    /**
     * A normal line of text. {@code paragraphBreak} is true when a blank line came before it: the layout opens 10px
     * there instead of the 4px a plain line break gets.
     */
    record Paragraph(List<FtbText.Token> tokens, boolean paragraphBreak) implements Block {
    }

    /** How a table column lines its cell text up; the separator row's colons say which. */
    enum Align {
        LEFT, CENTER, RIGHT
    }

    /**
     * A markdown table: the header row's cells, then one cell list per data row (padded or trimmed to the header's
     * column count). {@code aligns} holds one alignment per column.
     */
    record Table(List<List<FtbText.Token>> headers, List<List<List<FtbText.Token>>> rows, List<Align> aligns)
            implements Block {
        Table {
            headers = headers == null ? List.of() : List.copyOf(headers);
            rows = rows == null ? List.of() : List.copyOf(rows);
            aligns = aligns == null ? List.of() : List.copyOf(aligns);
        }
    }

    /** A {@code {toc}} token: the list of this page's own headings. */
    record Toc() implements Block {
    }

    /** A {@code {subpages}} / {@code {category_index}} token: the pages of one chapter ({@code ""} = this page's). */
    record SubPages(String chapterId) implements Block {
    }

    /**
     * A standalone {@code {quest_card:<chapter/node> [title="..."]}} token: another quest's own band (state,
     * tasks, rewards, claim) drawn in this page. {@code title} blank shows the quest's own title.
     */
    record QuestCard(String target, String title) implements Block {
        QuestCard {
            target = target == null ? "" : target;
            title = title == null ? "" : title;
        }
    }

    /**
     * A standalone {@code {button:event=<ns:event_id> label="..." done_label="..." when="..."}} token: pressing
     * it fires the named event. When {@code when} holds, {@code doneLabel} (or {@code label}) shows as done.
     */
    record ActionButton(String eventId, String label, String doneLabel, String when) implements Block {
        ActionButton {
            eventId = eventId == null ? "" : eventId;
            label = label == null ? "" : label;
            doneLabel = doneLabel == null ? "" : doneLabel;
            when = when == null ? "" : when;
        }
    }

    /**
     * A fenced conditional ({@code :::if <expr>} … {@code :::else} … {@code :::}): the layout keeps
     * {@code thenBlocks} when the condition holds and {@code elseBlocks} otherwise. An unclosed fence runs to
     * the end of the page with no else part.
     */
    record Conditional(String condition, List<Block> thenBlocks, List<Block> elseBlocks) implements Block {
        Conditional {
            condition = condition == null ? "" : condition;
            thenBlocks = thenBlocks == null ? List.of() : List.copyOf(thenBlocks);
            elseBlocks = elseBlocks == null ? List.of() : List.copyOf(elseBlocks);
        }
    }

    /**
     * A {@code {page_type:<ns:id> key=value ...}} token at the head of a page: the whole page belongs to the
     * renderer another mod registered under that id, with these arguments.
     */
    record PageType(String target, java.util.Map<String, String> args) implements Block {
        PageType {
            target = target == null ? "" : target;
            args = args == null ? java.util.Map.of() : java.util.Map.copyOf(args);
        }
    }

    /**
     * A fenced item card ({@code :::card [icon=<item_id>] [title="..."] [tag="..."] [tone=default|accent|warn]
     * [style=box|bar]} ... {@code :::}): groups an item/topic heading and nested blocks into one atomic container
     * that moves whole across spread page boundaries.
     */
    record Card(String icon, String title, String tag, String tone, String style, List<Block> blocks)
            implements Block {
        Card {
            icon = icon == null ? "" : icon.strip();
            title = title == null ? "" : title.strip();
            tag = tag == null ? "" : tag.strip();
            tone = normalizeCardTone(tone);
            style = normalizeCardStyle(style);
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
        }
    }

    /** Normalises a {@code :::card} tone to {@code default}, {@code accent} or {@code warn}. */
    static String normalizeCardTone(String raw) {
        if (raw == null || raw.isBlank()) {
            return "default";
        }
        String s = raw.strip().toLowerCase(java.util.Locale.ROOT);
        if ("accent".equals(s) || "warn".equals(s)) {
            return s;
        }
        return "default";
    }

    /** Normalises a {@code :::card} style to {@code section} (default), {@code frame}, {@code box}, {@code bar} or {@code callout}. */
    static String normalizeCardStyle(String raw) {
        if (raw == null || raw.isBlank()) {
            return "section";
        }
        return switch (raw.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "box" -> "box";
            case "bar" -> "bar";
            case "section" -> "section";
            case "frame" -> "frame";
            case "callout" -> "callout";
            default -> "section";
        };
    }

    /** Whether a card style draws a framed container (subtle surface + 1px hairline border). */
    static boolean isCardFramed(String style) {
        String s = normalizeCardStyle(style);
        return "box".equals(s) || "frame".equals(s) || "callout".equals(s);
    }

    /** Whether a card style renders as a clean book section (heading + hairline rule, no box). */
    static boolean isCardSection(String style) {
        String s = normalizeCardStyle(style);
        return "bar".equals(s) || "section".equals(s);
    }

    /** Whether a card draws a left accent stripe: reserved exclusively for {@code warn} tone or {@code callout} style. */
    static boolean hasCardLeftStripe(String style, String tone) {
        return "callout".equals(normalizeCardStyle(style)) || "warn".equals(normalizeCardTone(tone));
    }
    record TocEntry(int level, List<FtbText.Token> tokens, String title) {
    }

    /**
     * Whether a heading's tokens list it in a {@code {toc}}: the one test the contents list and every jump to a
     * heading share, so their numbering can never drift. A key name counts by its target (it draws its keycap
     * label), a recipe counts by its label (or its target when it wrote none); an item or entity token alone
     * counts as no words, since the token itself carries none.
     */
    static boolean headingListed(List<FtbText.Token> tokens) {
        if (tokens == null) {
            return false;
        }
        for (FtbText.Token token : tokens) {
            if (token == null) {
                continue;
            }
            switch (token.kind()) {
                case KEYBIND -> {
                    if (token.target() != null && !token.target().isBlank()) {
                        return true;
                    }
                }
                case ITEM -> {
                    // an icon alone is no words of its own; a labelled or badged item draws its live name
                    if (token.hasItemLabel() || token.hasItemBadge()) {
                        return true;
                    }
                }
                case ITEM_NAME -> {
                    if (token.target() != null && !token.target().isBlank()) {
                        return true;
                    }
                }
                case ENTITY -> {
                    // an icon alone is no words of its own
                }
                case RECIPE -> {
                    if (!plainText(List.of(token)).isBlank()
                            || (token.target() != null && !token.target().isBlank())) {
                        return true;
                    }
                }
                default -> {
                    if (!plainText(List.of(token)).isBlank()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The headings a {@code {toc}} would list, in page order, rows and conditionals included where they stand. */
    static List<TocEntry> tocEntries(List<Block> blocks) {
        List<TocEntry> out = new ArrayList<>();
        collectTocEntries(blocks, out);
        return List.copyOf(out);
    }

    private static void collectTocEntries(List<Block> blocks, List<TocEntry> out) {
        if (blocks == null) {
            return;
        }
        for (Block block : blocks) {
            if (block instanceof Heading heading && headingListed(heading.tokens())) {
                String title = plainText(heading.tokens());
                if (title.isBlank()) {
                    title = headingTitleFallback(heading.tokens());
                }
                out.add(new TocEntry(heading.level(), heading.tokens(), title));
            } else if (block instanceof Row row) {
                for (List<Block> column : row.columns()) {
                    collectTocEntries(column, out);
                }
            } else if (block instanceof Conditional conditional) {
                collectTocEntries(conditional.thenBlocks(), out);
                collectTocEntries(conditional.elseBlocks(), out);
            } else if (block instanceof Card card) {
                collectTocEntries(card.blocks(), out);
            } else if (block instanceof SpreadSplit spread) {
                collectTocEntries(spread.leftBlocks(), out);
                collectTocEntries(spread.rightBlocks(), out);
            }
        }
    }

    /**
     * The listed-heading ordinal a {@code #section} anchor names, by the same numbering {@link #tocEntries} uses:
     * exact match on the folded text or its slug first, then a heading the anchor prefixes, then any heading
     * containing it. -1 when the anchor is blank or no heading answers to it.
     */
    static int matchHeadingIndex(List<Block> blocks, String section) {
        if (blocks == null || section == null || section.isBlank()) {
            return -1;
        }
        List<TocEntry> entries = tocEntries(blocks);
        String wanted = GuideSearch.normalizeQuery(section);
        String wantedSlug = headingSlug(section);
        if (wanted.isEmpty() && wantedSlug.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < entries.size(); i++) {
            String title = entries.get(i).title();
            if (GuideSearch.normalizeQuery(title).equals(wanted)
                    || (!wantedSlug.isEmpty() && headingSlug(title).equals(wantedSlug))) {
                return i;
            }
        }
        for (int i = 0; i < entries.size(); i++) {
            String title = entries.get(i).title();
            if (!wanted.isEmpty() && GuideSearch.normalizeQuery(title).startsWith(wanted)) {
                return i;
            }
            if (!wantedSlug.isEmpty() && headingSlug(title).startsWith(wantedSlug)) {
                return i;
            }
        }
        for (int i = 0; i < entries.size(); i++) {
            if (!wanted.isEmpty() && GuideSearch.normalizeQuery(entries.get(i).title()).contains(wanted)) {
                return i;
            }
        }
        return -1;
    }

    /** A heading as an anchor slug: folded, with every run of non-letter/digit text becoming one dash. */
    static String headingSlug(String text) {
        String folded = GuideSearch.normalizeQuery(text == null ? "" : text);
        StringBuilder out = new StringBuilder(folded.length());
        boolean dash = true;
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                if (dash && !out.isEmpty()) {
                    out.append('-');
                }
                dash = false;
                out.append(c);
            } else {
                dash = true;
            }
        }
        return out.toString();
    }

    /** A listed heading whose words are a key name or a bare recipe id: that target is its readable title. */
    private static String headingTitleFallback(List<FtbText.Token> tokens) {
        StringBuilder out = new StringBuilder();
        for (FtbText.Token token : tokens) {
            if (token != null && token.target() != null && !token.target().isBlank()
                    && (token.kind() == FtbText.Token.Kind.KEYBIND || token.kind() == FtbText.Token.Kind.RECIPE
                            || token.kind() == FtbText.Token.Kind.ITEM_NAME)) {
                if (!out.isEmpty()) {
                    out.append(' ');
                }
                out.append(token.target().strip());
            }
        }
        return out.toString().strip();
    }

    /** The words tokens carry, with formatting codes dropped and the ends trimmed. */
    static String plainText(List<FtbText.Token> tokens) {
        StringBuilder out = new StringBuilder();
        for (FtbText.Token token : tokens) {
            if (token.kind() == FtbText.Token.Kind.TEXT) {
                out.append(token.text());
            } else if (!token.text().isEmpty()) {
                out.append(token.text());
            }
        }
        StringBuilder clean = new StringBuilder(out.length());
        for (int i = 0; i < out.length(); i++) {
            if (out.charAt(i) == '\u00a7' && i + 1 < out.length()) {
                i++;
                continue;
            }
            clean.append(out.charAt(i));
        }
        return clean.toString().strip();
    }

    private PageDoc() {
    }

    static List<Block> parse(List<FtbText.Line> lines) {
        return parseRange(lines, 0);
    }

    /** How deep {@code :::row} fences may nest; a fence opened deeper than this is flattened into its parent. */
    private static final int MAX_ROW_DEPTH = 3;

    /** How deep {@code :::if} fences may nest; a fence opened deeper than this is flattened into its parent. */
    private static final int MAX_IF_DEPTH = 3;

    /** How deep {@code :::card} fences may nest; a fence opened deeper than this is flattened into its parent. */
    private static final int MAX_CARD_DEPTH = 2;

    private static List<Block> parseRange(List<FtbText.Line> lines, int depth) {
        return parseRange(lines, depth, 0, 0);
    }

    private static List<Block> parseRange(List<FtbText.Line> lines, int depth, int ifDepth, int cardDepth) {
        List<Block> out = new ArrayList<>();
        boolean blankBefore = false;
        int i = 0;
        while (i < lines.size()) {
            FtbText.Line line = lines.get(i);
            if (line.blank()) {
                blankBefore = true;
                i++;
                continue;
            }
            String fence = plain(line);
            if (fence != null) {
                String trimmed = fence.strip();
                if (isIfStart(trimmed)) {
                    if (ifDepth >= MAX_IF_DEPTH) {
                        // flattened: the inner lines parse as this level's own content
                        i++;
                        continue;
                    }
                    IfScan scan = scanIf(lines, i);
                    out.add(new Conditional(conditionOf(trimmed),
                            parseRange(scan.thenLines(), depth, ifDepth + 1, cardDepth),
                            scan.elseLines() == null ? List.of()
                                    : parseRange(scan.elseLines(), depth, ifDepth + 1, cardDepth)));
                    i = scan.next();
                    blankBefore = false;
                    continue;
                }
                if (isCardStart(trimmed)) {
                    if (cardDepth >= MAX_CARD_DEPTH) {
                        i++;
                        continue;
                    }
                    CardScan scan = scanCard(lines, i);
                    Block card = buildCard(trimmed, scan, depth, ifDepth, cardDepth);
                    if (card != null) {
                        out.add(card);
                    }
                    i = scan.next();
                    blankBefore = false;
                    continue;
                }
                if (isSpreadStart(trimmed)) {
                    SpreadScan scan = scanSpread(lines, i);
                    List<Block> leftBlocks = parseRange(scan.leftLines(), depth, ifDepth, cardDepth);
                    List<Block> rightBlocks = parseRange(scan.rightLines(), depth, ifDepth, cardDepth);
                    if (!leftBlocks.isEmpty() || !rightBlocks.isEmpty()) {
                        out.add(new SpreadSplit(leftBlocks, rightBlocks));
                    }
                    i = scan.next();
                    blankBefore = false;
                    continue;
                }
                if (isSpreadMarker(trimmed)) {
                    i++;
                    continue;
                }
                if (isElse(trimmed)) {
                    // an else with no if open here: not content, skip it
                    i++;
                    continue;
                }
                if (isRowEnd(trimmed) || isRowCol(trimmed)) {
                    // a column or closing fence with no row open here: not content, skip it
                    i++;
                    continue;
                }
                if (isRowStart(trimmed)) {
                    if (depth >= MAX_ROW_DEPTH) {
                        i++;
                        continue;
                    }
                    RowScan scan = scanRow(lines, i);
                    Block row = buildRow(scan, depth, ifDepth, cardDepth);
                    if (row != null) {
                        out.add(row);
                    }
                    i = scan.next();
                    blankBefore = false;
                    continue;
                }
            }
            int flavorPrefix = flavorPrefix(line);
            if (flavorPrefix > 0) {
                List<List<FtbText.Token>> content = new ArrayList<>();
                content.add(decorate(strip(line, flavorPrefix)));
                i++;
                while (i < lines.size()) {
                    int nextPrefix = flavorPrefix(lines.get(i));
                    if (nextPrefix <= 0) {
                        break;
                    }
                    content.add(decorate(strip(lines.get(i), nextPrefix)));
                    i++;
                }
                List<FtbText.Token> attribution = null;
                if (!content.isEmpty()) {
                    int sign = attributionPrefix(content.get(content.size() - 1));
                    if (sign > 0) {
                        attribution = decorate(stripTokens(content.remove(content.size() - 1), sign));
                    }
                }
                out.add(new Flavor(List.copyOf(content), attribution));
                blankBefore = false;
                continue;
            }
            CalloutLine callout = callout(line);
            if (callout != null) {
                List<List<FtbText.Token>> content = new ArrayList<>();
                content.add(decorate(callout.tokens()));
                i++;
                while (i < lines.size()) {
                    CalloutLine next = callout(lines.get(i));
                    if (next == null || next.warning() != callout.warning()) {
                        break;
                    }
                    content.add(decorate(next.tokens()));
                    i++;
                }
                out.add(new Callout(callout.warning(), List.copyOf(content)));
                blankBefore = false;
                continue;
            }
            String plain = plain(line);
            if (plain != null && (plain.strip().equals("---") || plain.strip().equals("***"))) {
                out.add(new Rule());
                i++;
                blankBefore = false;
                continue;
            }
            int level = headingLevel(line);
            if (level > 0) {
                out.add(new Heading(level, decorate(strip(line, level + 1))));
                i++;
                blankBefore = false;
                continue;
            }
            BulletMark bullet = bulletMark(line);
            if (bullet != null) {
                out.add(new Bullet(decorate(stripBullet(line, bullet))));
                i++;
                blankBefore = false;
                continue;
            }
            TableStart table = tableStart(lines, i);
            if (table != null) {
                out.add(table.block());
                i = table.next();
                blankBefore = false;
                continue;
            }
            FtbText.Token toc = aloneToken(line, FtbText.Token.Kind.TOC);
            if (toc != null) {
                out.add(new Toc());
                i++;
                blankBefore = false;
                continue;
            }
            FtbText.Token subpages = aloneToken(line, FtbText.Token.Kind.SUBPAGES);
            if (subpages != null) {
                out.add(new SubPages(subpages.target()));
                i++;
                blankBefore = false;
                continue;
            }
            addLine(out, line, blankBefore);
            blankBefore = false;
            i++;
        }
        return List.copyOf(out);
    }

    /**
     * One normal line: a run of text, split around any standalone scene, image or recipe token. The text before the
     * first such token is a paragraph; each later run is its own paragraph on the same source line.
     */
    private static void addLine(List<Block> out, FtbText.Line line, boolean blankBefore) {
        List<FtbText.Token> run = new ArrayList<>();
        boolean first = true;
        for (FtbText.Token token : line.tokens()) {
            Block special = special(token);
            if (special == null) {
                run.add(token);
                continue;
            }
            addParagraph(out, run, first && blankBefore);
            first = false;
            out.add(special);
        }
        addParagraph(out, run, first && blankBefore);
    }

    private static Block special(FtbText.Token token) {
        return switch (token.kind()) {
            case SCENE -> new Scene(token.target());
            case IMAGE -> imageBlock(token);
            case RECIPE_EMBED -> new RecipeRow(token.target());
            case PART -> new PartRow(token.target(), token.args());
            case SPOTLIGHT -> spotlightBlock(token);
            case ENTITY_VIEW -> entityViewBlock(token);
            case MODEL_VIEW -> modelViewBlock(token);
            case DROPS -> dropsBlock(token);
            case ITEM_GRID -> itemGridBlock(token);
            case QUEST_CARD -> new QuestCard(token.target(), token.args().getOrDefault("title", ""));
            case ACTION_BUTTON -> new ActionButton(token.target(),
                    token.args().getOrDefault("label", ""), token.args().getOrDefault("done_label", ""),
                    token.args().getOrDefault("when", ""));
            case PAGE_TYPE -> new PageType(token.target(), token.args());
            case STAMP -> stampBlock(token);
            case PAGE_BREAK -> new PageBreak();
            default -> null;
        };
    }

    private static Image imageBlock(FtbText.Token token) {
        java.util.Map<String, String> args = token.args();
        String caption = args.get("caption");
        if (caption == null) {
            caption = args.getOrDefault("title", "");
        }
        List<String> targets = new ArrayList<>();
        for (String piece : token.target().split(",")) {
            String trimmed = piece.strip();
            if (!trimmed.isEmpty()) {
                targets.add(trimmed);
            }
        }
        return new Image(targets, token.width(), token.height(), caption,
                boolArg(args, "border", false), boolArg(args, "zoom", true));
    }

    private static Spotlight spotlightBlock(FtbText.Token token) {
        java.util.Map<String, String> args = token.args();
        String caption = args.get("text");
        if (caption == null) {
            caption = args.getOrDefault("caption", "");
        }
        List<String> items = new ArrayList<>();
        for (String piece : token.target().split(",")) {
            String trimmed = piece.strip();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return new Spotlight(items, args.getOrDefault("title", ""), caption,
                boolArg(args, "link_recipe", true), parseItemScale(args, 32, 0.5f, 3.0f));
    }

    private static EntityView entityViewBlock(FtbText.Token token) {
        java.util.Map<String, String> args = token.args();
        String style = normalizeEntityStyle(args.get("style"), boolArg(args, "silhouette", false));
        Integer tint = parseColorArg(args.get("tint"));
        String rawScale = args.get("scale");
        float scale = ModelStageMath.isAutoScale(rawScale) ? 1.0f : floatArg(args, "scale", 1.0f);
        return new EntityView(token.target(),
                scale, floatArg(args, "offset", 0.0f),
                boolArg(args, "rotate", true), floatArg(args, "rotation", -45.0f),
                args.getOrDefault("name", ""), intArg(args, "height", 100), args.get("nbt"),
                style, tint);
    }

    private static ModelView modelViewBlock(FtbText.Token token) {
        java.util.Map<String, String> args = token.args();
        String style = normalizeEntityStyle(args.get("style"), boolArg(args, "silhouette", false));
        Integer tint = parseColorArg(args.get("tint"));
        String rawScale = args.get("scale");
        boolean autoScale = ModelStageMath.isAutoScale(rawScale);
        float scale = autoScale ? 1.0f : floatArg(args, "scale", 1.0f);
        String head = args.getOrDefault("head", "");
        String chest = args.getOrDefault("chest", "");
        String legs = args.getOrDefault("legs", "");
        String feet = args.getOrDefault("feet", "");
        String mainhand = args.getOrDefault("mainhand", "");
        String offhand = args.getOrDefault("offhand", "");
        String blockState = args.getOrDefault("block_state", "");
        boolean hasArmor = !head.isBlank() || !chest.isBlank() || !legs.isBlank() || !feet.isBlank()
                || !mainhand.isBlank() || !offhand.isBlank();
        String mode = ModelStageMath.normalizeMode(args.get("mode"), hasArmor, !blockState.isBlank());
        float defaultYaw = "entity".equals(mode) ? -45.0f : -35.0f;
        float defaultPitch = "block".equals(mode) ? 22.0f : ("item".equals(mode) ? 18.0f : 12.0f);
        float yaw = args.containsKey("yaw") ? floatArg(args, "yaw", defaultYaw)
                : floatArg(args, "rotation", defaultYaw);
        float pitch = floatArg(args, "pitch", defaultPitch);
        return new ModelView(token.target(), mode, autoScale, scale, boolArg(args, "rotate", true),
                yaw, pitch, intArg(args, "height", 104), args.getOrDefault("name", ""), style, tint,
                head, chest, legs, feet, mainhand, offhand, blockState, args.get("nbt"));
    }

    /** Parses a {@code {model_view:...}} spec string into a {@link ModelView}, or null when invalid. */
    @org.jetbrains.annotations.Nullable
    static ModelView parseModelViewSpec(@org.jetbrains.annotations.Nullable String spec) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        FtbText.Token token = FtbText.modelViewToken(spec);
        return token == null ? null : modelViewBlock(token);
    }

    private static Drops dropsBlock(FtbText.Token token) {
        List<DropEntry> entries = new ArrayList<>();
        for (String piece : token.target().split(",")) {
            String spec = piece.strip();
            if (spec.isEmpty()) {
                continue;
            }
            String chance = "";
            int at = spec.indexOf('@');
            if (at > 0) {
                chance = spec.substring(at + 1).strip();
                spec = spec.substring(0, at).strip();
            }
            int count = 1;
            int star = spec.lastIndexOf('*');
            if (star > 0) {
                try {
                    count = Math.max(1, Math.min(9999, Integer.parseInt(spec.substring(star + 1).strip())));
                } catch (NumberFormatException ignored) {
                    count = 1;
                }
                spec = spec.substring(0, star).strip();
            }
            // Also support count after @chance (e.g. item*2@50% or item@50%*2)
            if (!chance.isEmpty()) {
                int cStar = chance.lastIndexOf('*');
                if (cStar > 0) {
                    try {
                        count = Math.max(1, Math.min(9999, Integer.parseInt(chance.substring(cStar + 1).strip())));
                        chance = chance.substring(0, cStar).strip();
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (!spec.isEmpty()) {
                entries.add(new DropEntry(spec, count, chance));
            }
            if (entries.size() >= 32) {
                break;
            }
        }
        return new Drops(entries, token.args().getOrDefault("title", ""));
    }

    /** Parses an entity spec ({@code id [key=value ...]}) into an {@link EntityView}, or null when blank/invalid. */
    @org.jetbrains.annotations.Nullable
    static EntityView parseEntitySpec(@org.jetbrains.annotations.Nullable String spec) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        FtbText.Token token = FtbText.entityViewToken(spec);
        return token == null ? null : entityViewBlock(token);
    }

    /** Normalises {@code style} ({@code normal}, {@code silhouette}, {@code ink}); {@code silhouette=true} aliases silhouette. */
    static String normalizeEntityStyle(@org.jetbrains.annotations.Nullable String raw, boolean silhouetteFlag) {
        if (raw != null && !raw.isBlank()) {
            String s = raw.strip().toLowerCase(java.util.Locale.ROOT);
            if ("silhouette".equals(s) || "ink".equals(s) || "normal".equals(s)) {
                return s;
            }
        }
        return silhouetteFlag ? "silhouette" : "normal";
    }

    /** Parses {@code #RGB}, {@code #RRGGBB} or {@code #AARRGGBB} into an ARGB int, or null when absent/invalid. */
    @org.jetbrains.annotations.Nullable
    static Integer parseColorArg(@org.jetbrains.annotations.Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.strip();
        if (s.startsWith("#")) {
            s = s.substring(1);
        } else if (s.startsWith("0x") || s.startsWith("0X")) {
            s = s.substring(2);
        }
        try {
            if (s.length() == 3) {
                int r = Integer.parseInt(s.substring(0, 1), 16) * 17;
                int g = Integer.parseInt(s.substring(1, 2), 16) * 17;
                int b = Integer.parseInt(s.substring(2, 3), 16) * 17;
                return 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            if (s.length() == 6) {
                return 0xFF000000 | Integer.parseInt(s, 16);
            }
            if (s.length() == 8) {
                return (int) Long.parseLong(s, 16);
            }
        } catch (NumberFormatException ignored) {
            return null;
        }
        return null;
    }

    private static Stamp stampBlock(FtbText.Token token) {
        java.util.Map<String, String> args = token.args();
        int size = intArg(args, "size", 28);
        String alignRaw = args.get("align");
        Align align = Align.RIGHT;
        if (alignRaw != null) {
            align = switch (alignRaw.strip().toLowerCase(java.util.Locale.ROOT)) {
                case "left" -> Align.LEFT;
                case "center", "centre" -> Align.CENTER;
                default -> Align.RIGHT;
            };
        }
        return new Stamp(token.target(), size, align);
    }

    private static ItemGrid itemGridBlock(FtbText.Token token) {
        List<ItemSlot> items = new ArrayList<>();
        for (String piece : token.target().split(",")) {
            String spec = piece.strip();
            if (spec.isEmpty()) {
                continue;
            }
            int star = spec.lastIndexOf('*');
            String id = star > 0 ? spec.substring(0, star) : spec;
            int count = 1;
            if (star > 0) {
                try {
                    count = Math.max(1, Math.min(9999, Integer.parseInt(spec.substring(star + 1).strip())));
                } catch (NumberFormatException notANumber) {
                    count = 1;
                }
            }
            items.add(new ItemSlot(id, count));
            if (items.size() >= 64) {
                break;
            }
        }
        int cols = intArg(token.args(), "cols", 0);
        String rawLabels = token.args().get("labels");
        if (rawLabels == null) {
            rawLabels = token.args().get("label");
        }
        String mode = normalizeItemGridLabelsMode(rawLabels, false);
        return new ItemGrid(items, Math.max(0, Math.min(64, cols)),
                parseItemScale(token.args(), 16, 0.75f, 3.0f),
                !"false".equals(mode), mode);
    }

    /**
     * The item picture's scale for {@code spotlight} and {@code item_grid}: {@code scale} when it is a positive
     * number, else {@code size} (a keyword or a pixel figure against {@code basePx}), clamped to the block's range.
     */
    private static float parseItemScale(java.util.Map<String, String> args, int basePx, float minScale,
                                        float maxScale) {
        float scale = Float.NaN;
        String scaleArg = args.get("scale");
        if (scaleArg != null) {
            try {
                scale = Float.parseFloat(scaleArg.strip());
            } catch (NumberFormatException notANumber) {
                scale = Float.NaN;
            }
        }
        if (Float.isNaN(scale) || scale <= 0f || Float.isInfinite(scale)) {
            scale = sizeToScale(args.get("size"), basePx);
        }
        if (Float.isNaN(scale) || scale <= 0f) {
            scale = 1.0f;
        }
        return Math.max(minScale, Math.min(maxScale, scale));
    }

    private static float sizeToScale(String size, int basePx) {
        if (size == null || size.isBlank()) {
            return Float.NaN;
        }
        String value = size.strip().toLowerCase(java.util.Locale.ROOT);
        switch (value) {
            case "small", "sm", "s":
                return 0.75f;
            case "medium", "md", "m", "normal", "default":
                return 1.0f;
            case "large", "lg", "l":
                return 1.5f;
            case "xlarge", "xl", "hero":
                return 2.0f;
            default:
                break;
        }
        if (value.endsWith("px")) {
            value = value.substring(0, value.length() - 2).strip();
        }
        try {
            float px = Float.parseFloat(value);
            return px > 0f ? px / basePx : Float.NaN;
        } catch (NumberFormatException notANumber) {
            return Float.NaN;
        }
    }

    /** A boolean page argument: {@code true/yes/1} and {@code false/no/0} speak plainly, anything else keeps the default. */
    private static boolean boolArg(java.util.Map<String, String> args, String key, boolean dflt) {
        String value = args.get(key);
        if (value == null) {
            return dflt;
        }
        return switch (value.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "true", "yes", "1" -> true;
            case "false", "no", "0" -> false;
            default -> dflt;
        };
    }

    private static int intArg(java.util.Map<String, String> args, String key, int dflt) {
        String value = args.get(key);
        if (value == null) {
            return dflt;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException notANumber) {
            return dflt;
        }
    }

    private static float floatArg(java.util.Map<String, String> args, String key, float dflt) {
        String value = args.get(key);
        if (value == null) {
            return dflt;
        }
        try {
            return Float.parseFloat(value.strip());
        } catch (NumberFormatException notANumber) {
            return dflt;
        }
    }

    private static void addParagraph(List<Block> out, List<FtbText.Token> run, boolean paragraphBreak) {
        if (run.isEmpty()) {
            return;
        }
        boolean visible = false;
        for (FtbText.Token token : run) {
            if (token.kind() != FtbText.Token.Kind.TEXT || !token.text().isBlank()) {
                visible = true;
                break;
            }
        }
        if (visible) {
            out.add(new Paragraph(decorate(run), paragraphBreak));
        }
        run.clear();
    }

    private record CalloutLine(boolean warning, List<FtbText.Token> tokens) {
    }

    /** The flavour marker's length at the head of a line ({@code > ~ } or {@code >~ }), or 0 when there is none. */
    private static int flavorPrefix(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return 0;
        }
        if (head.startsWith("> ~ ")) {
            return 4;
        }
        return head.startsWith(">~ ") ? 3 : 0;
    }

    /** The signature marker's length at the head of a flavour line ({@code -- } or {@code — }), or 0. */
    private static int attributionPrefix(List<FtbText.Token> tokens) {
        if (tokens.isEmpty() || tokens.get(0).kind() != FtbText.Token.Kind.TEXT) {
            return 0;
        }
        String head = tokens.get(0).text();
        if (head.startsWith("-- ")) {
            return 3;
        }
        return head.startsWith("— ") ? 2 : 0;
    }

    private static CalloutLine callout(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return null;
        }
        if (head.startsWith("> ! ")) {
            return new CalloutLine(true, strip(line, 4));
        }
        if (head.startsWith(">! ")) {
            return new CalloutLine(true, strip(line, 3));
        }
        if (head.startsWith("> ")) {
            return new CalloutLine(false, strip(line, 2));
        }
        return null;
    }

    private static int headingLevel(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return 0;
        }
        if (head.startsWith("### ")) {
            return 3;
        }
        if (head.startsWith("## ")) {
            return 2;
        }
        if (head.startsWith("# ")) {
            return 1;
        }
        return 0;
    }

    /** A bullet marker found in the line's head: where it starts and how many characters it takes. */
    private record BulletMark(int markerIndex, int markerLength) {
    }

    /**
     * The bullet marker at the line's head, read past leading spaces and {@code §x} colour codes: {@code - } or
     * {@code * } (with the space) or {@code ・}. A {@code *} without a space after it is italic, not a bullet.
     */
    private static BulletMark bulletMark(FtbText.Line line) {
        String head = headText(line);
        if (head == null) {
            return null;
        }
        int i = 0;
        while (i < head.length()) {
            char c = head.charAt(i);
            if (c == ' ') {
                i++;
            } else if (c == '§' && i + 1 < head.length()) {
                i += 2;
            } else {
                break;
            }
        }
        if (head.startsWith("- ", i) || head.startsWith("* ", i)) {
            return new BulletMark(i, 2);
        }
        return i < head.length() && head.charAt(i) == '・' ? new BulletMark(i, 1) : null;
    }

    /**
     * The line without its bullet's indentation and marker. Colour codes in front of the marker stay, so
     * {@code §7- text} keeps {@code §7} on its text.
     */
    private static List<FtbText.Token> stripBullet(FtbText.Line line, BulletMark mark) {
        List<FtbText.Token> tokens = line.tokens();
        FtbText.Token first = tokens.get(0);
        String text = first.text();
        StringBuilder kept = new StringBuilder();
        for (int i = 0; i < mark.markerIndex(); i++) {
            if (text.charAt(i) == '§' && i + 1 < text.length()) {
                kept.append(text.charAt(i)).append(text.charAt(i + 1));
                i++;
            }
        }
        kept.append(text.substring(mark.markerIndex() + mark.markerLength()));
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        if (!kept.isEmpty()) {
            out.add(withText(first, kept.toString()));
        }
        out.addAll(tokens.subList(1, tokens.size()));
        return out;
    }

    /** The text of the line's first token when it is TEXT; headings count only at the true head of a line. */
    private static String headText(FtbText.Line line) {
        if (line.tokens().isEmpty()) {
            return null;
        }
        FtbText.Token first = line.tokens().get(0);
        return first.kind() == FtbText.Token.Kind.TEXT ? first.text() : null;
    }

    /** The line's text with any non-text tokens removed, or null when the line holds a special token. */
    private static String plain(FtbText.Line line) {
        StringBuilder out = new StringBuilder();
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                return null;
            }
            out.append(token.text());
        }
        return out.toString();
    }

    /** Removes {@code count} characters of the line's head, which always live in its first TEXT token. */
    private static List<FtbText.Token> strip(FtbText.Line line, int count) {
        return stripTokens(line.tokens(), count);
    }

    /** Removes {@code count} characters of the tokens' head, which always live in the first TEXT token. */
    private static List<FtbText.Token> stripTokens(List<FtbText.Token> tokens, int count) {
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        int left = count;
        for (FtbText.Token token : tokens) {
            if (left > 0 && token.kind() == FtbText.Token.Kind.TEXT) {
                String text = token.text();
                if (text.length() <= left) {
                    left -= text.length();
                    continue;
                }
                out.add(withText(token, text.substring(left)));
                left = 0;
            } else {
                out.add(token);
            }
        }
        return out;
    }

    /**
     * Turns paired inline markers in every TEXT token into inline tokens and legacy markup:
     * {@code `<text>`} becomes a neutral {@link FtbText.Token.Kind#BADGE}, {@code ==<text>==} becomes an accent
     * {@link FtbText.Token.Kind#MARK}, {@code __<text>__} (strictly bounded against identifier words) becomes an
     * {@link FtbText.Token.Kind#UNDERLINE}, while {@code **bold**} ({@code §l}), {@code *italic*} / {@code _italic_}
     * ({@code §o}) and {@code ~~strike~~} ({@code §m}) stay legacy codes. Unclosed markers stay as written, and a
     * backslash before a marker character writes it literally.
     */
    private static List<FtbText.Token> decorate(List<FtbText.Token> tokens) {
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        for (FtbText.Token token : tokens) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                out.add(token);
                continue;
            }
            decorateTextInto(token.text(), out);
        }
        return List.copyOf(out);
    }

    private static void decorateTextInto(String text, List<FtbText.Token> out) {
        StringBuilder buf = new StringBuilder(text.length());
        int i = 0;
        int len = text.length();
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < len && "\\*_`~=".indexOf(text.charAt(i + 1)) >= 0) {
                buf.append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '`') {
                int close = text.indexOf('`', i + 1);
                if (close > i + 1) {
                    String inner = text.substring(i + 1, close);
                    if (!inner.isBlank()) {
                        flushText(buf, out);
                        out.add(FtbText.Token.badge(inner, "neutral"));
                        i = close + 1;
                        continue;
                    }
                }
                buf.append('`');
                i++;
                continue;
            }
            if (text.startsWith("==", i)) {
                int close = closeOfMark(text, i);
                if (close > i + 2) {
                    String inner = text.substring(i + 2, close);
                    flushText(buf, out);
                    out.add(FtbText.Token.mark(decorateLegacyOnly(inner), "accent"));
                    i = close + 2;
                    continue;
                }
                buf.append("==");
                i += 2;
                continue;
            }
            if (text.startsWith("__", i)) {
                int runEnd = i;
                while (runEnd < len && text.charAt(runEnd) == '_') {
                    runEnd++;
                }
                if (runEnd - i == 2) {
                    int close = closeOfUnderline(text, i);
                    if (close > i + 2) {
                        String inner = text.substring(i + 2, close);
                        flushText(buf, out);
                        out.add(FtbText.Token.underline(decorateLegacyOnly(inner)));
                        i = close + 2;
                        continue;
                    }
                }
                buf.append(text, i, runEnd);
                i = runEnd;
                continue;
            }
            String[] legacy = {"**", "~~", "*", "_"};
            boolean matched = false;
            for (String marker : legacy) {
                if (!text.startsWith(marker, i)) {
                    continue;
                }
                int close = closeOf(text, marker, i);
                if (close < 0) {
                    buf.append(marker);
                    i += marker.length();
                } else {
                    char code = switch (marker) {
                        case "**" -> 'l';
                        case "~~" -> 'm';
                        default -> 'o';
                    };
                    buf.append('\u00a7').append(code)
                            .append(text, i + marker.length(), close)
                            .append("\u00a7r");
                    i = close + marker.length();
                }
                matched = true;
                break;
            }
            if (!matched) {
                buf.append(c);
                i++;
            }
        }
        flushText(buf, out);
    }

    /** Applies only legacy markers ({@code **}, {@code ~~}, {@code *}, {@code _}) inside a mark or underline run. */
    private static String decorateLegacyOnly(String text) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        int len = text.length();
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < len && "\\*_`~=".indexOf(text.charAt(i + 1)) >= 0) {
                out.append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            String[] legacy = {"**", "~~", "*", "_"};
            boolean matched = false;
            for (String marker : legacy) {
                if (!text.startsWith(marker, i)) {
                    continue;
                }
                int close = closeOf(text, marker, i);
                if (close < 0) {
                    out.append(marker);
                    i += marker.length();
                } else {
                    char code = switch (marker) {
                        case "**" -> 'l';
                        case "~~" -> 'm';
                        default -> 'o';
                    };
                    out.append('\u00a7').append(code)
                            .append(text, i + marker.length(), close)
                            .append("\u00a7r");
                    i = close + marker.length();
                }
                matched = true;
                break;
            }
            if (!matched) {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static void flushText(StringBuilder buf, List<FtbText.Token> out) {
        if (!buf.isEmpty()) {
            out.add(FtbText.Token.text(buf.toString()));
            buf.setLength(0);
        }
    }

    /**
     * Strips paired inline Markdown markers ({@code `...`}, {@code ==...==}, {@code __...__}, {@code **...**},
     * {@code ~~...~~}, {@code *...*}, {@code _..._}) to clean plain text using the exact same boundary rules as
     * {@link #decorate}, so identifiers like {@code foo__bar} and {@code a_b_c} stay intact.
     */
    static String stripMarkdownInline(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        List<FtbText.Token> tokens = new ArrayList<>();
        decorateTextInto(text, tokens);
        return plainText(tokens);
    }

    /** Where an {@code ==...==} highlight opened at {@code open} closes, or -1 when unclosed or blank/all-'='. */
    private static int closeOfMark(String text, int open) {
        int close = text.indexOf("==", open + 2);
        if (close <= open + 2) {
            return -1;
        }
        String inner = text.substring(open + 2, close);
        if (inner.isBlank()) {
            return -1;
        }
        boolean allEquals = true;
        for (int k = 0; k < inner.length(); k++) {
            if (inner.charAt(k) != '=') {
                allEquals = false;
                break;
            }
        }
        return allEquals ? -1 : close;
    }

    /**
     * Where an {@code __...__} underline opened at {@code open} closes, or -1 when unclosed, blank or inside an
     * ASCII identifier ({@code foo__bar}, {@code a_b_c}). Non-ASCII prose (such as Japanese) is allowed outside the
     * delimiters while ASCII word characters are rejected.
     */
    private static int closeOfUnderline(String text, int open) {
        int len = text.length();
        if (open > 0 && isAsciiIdent(text.charAt(open - 1))) {
            return -1;
        }
        if (open + 2 >= len || text.charAt(open + 2) == '_' || Character.isWhitespace(text.charAt(open + 2))) {
            return -1;
        }
        int from = open + 2;
        while (from < len) {
            int close = text.indexOf("__", from);
            if (close < 0) {
                return -1;
            }
            if (close > open + 2
                    && !Character.isWhitespace(text.charAt(close - 1))
                    && text.charAt(close - 1) != '_'
                    && (close + 2 >= len || !isAsciiIdent(text.charAt(close + 2)))) {
                return close;
            }
            from = close + 1;
        }
        return -1;
    }

    private static boolean isAsciiIdent(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    /**
     * Where the marker opened at {@code open} closes, or -1 when it never does (the marker then stays literal).
     * A single {@code _} also needs a non-alphanumeric neighbour outside both ends.
     */
    private static int closeOf(String text, String marker, int open) {
        if ("_".equals(marker)) {
            if (open > 0 && Character.isLetterOrDigit(text.charAt(open - 1))) {
                return -1;
            }
            int from = open + 1;
            while (true) {
                int close = text.indexOf('_', from);
                if (close < 0) {
                    return -1;
                }
                int after = close + 1;
                if (after >= text.length() || !Character.isLetterOrDigit(text.charAt(after))) {
                    return close;
                }
                from = close + 1;
            }
        }
        return text.indexOf(marker, open + marker.length());
    }

    /**
     * The one token of {@code kind} when it stands alone on its line (every other token blank text), else null:
     * {@code {toc}} and {@code {subpages}} are blocks only alone, never mid-sentence.
     */
    private static FtbText.Token aloneToken(FtbText.Line line, FtbText.Token.Kind kind) {
        FtbText.Token found = null;
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() == kind) {
                if (found != null) {
                    return null;
                }
                found = token;
            } else if (token.kind() != FtbText.Token.Kind.TEXT || !token.text().isBlank()) {
                return null;
            }
        }
        return found;
    }

    private record TableStart(Table block, int next) {
    }

    /** Whether a trimmed plain line opens a conditional fence ({@code :::if <expr>}). */
    private static boolean isIfStart(String trimmed) {
        return trimmed.equals(":::if") || trimmed.startsWith(":::if ") || trimmed.startsWith(":::if\t");
    }

    /** The expression a conditional opening line carries, or empty when it wrote none. */
    private static String conditionOf(String trimmed) {
        return trimmed.length() > ":::if".length() ? trimmed.substring(":::if".length()).strip() : "";
    }

    /** Whether a trimmed plain line is a conditional's else fence ({@code :::else}). */
    private static boolean isElse(String trimmed) {
        return trimmed.equals(":::else");
    }

    /** The lines of one {@code :::if} fence: the then lines, the else lines (null when none), and where to resume. */
    private record IfScan(List<FtbText.Line> thenLines, List<FtbText.Line> elseLines, int next) {
    }

    /**
     * Finds the else and the closing fence of the {@code :::if} at {@code start}, counting nested ifs and
     * letting row fences inside keep their own closing {@code :::}. An unclosed fence runs to the end of the
     * lines, so the rest of the page still parses.
     */
    private static IfScan scanIf(List<FtbText.Line> lines, int start) {
        // one fence stack for both kinds: a closing ::: ends the innermost fence, whatever kind opened it, so a
        // row inside the if (or an if inside such a row) keeps its own ::: and cannot close this fence. An else
        // belongs to this if only when it is the sole fence open.
        List<Character> stack = new ArrayList<>();
        stack.add('I');
        int elseAt = -1;
        int end = lines.size();
        for (int j = start + 1; j < lines.size(); j++) {
            String fence = plain(lines.get(j));
            if (fence == null) {
                continue;
            }
            String trimmed = fence.strip();
            if (isIfStart(trimmed)) {
                stack.add('I');
            } else if (isRowStart(trimmed)) {
                stack.add('R');
            } else if (isCardStart(trimmed)) {
                stack.add('C');
            } else if (isSpreadStart(trimmed)) {
                stack.add('S');
            } else if (isElse(trimmed)) {
                if (stack.size() == 1 && elseAt < 0) {
                    elseAt = j;
                }
            } else if (isRowEnd(trimmed)) {
                stack.remove(stack.size() - 1);
                if (stack.isEmpty()) {
                    end = j;
                    break;
                }
            }
        }
        List<FtbText.Line> thenLines = List.copyOf(lines.subList(start + 1, elseAt >= 0 ? elseAt : end));
        List<FtbText.Line> elseLines = elseAt >= 0
                ? List.copyOf(lines.subList(elseAt + 1, end)) : null;
        return new IfScan(thenLines, elseLines, end < lines.size() ? end + 1 : lines.size());
    }

    /** Whether a trimmed plain line opens a card fence ({@code :::card [icon=...] [title=...] ...}). */
    static boolean isCardStart(String trimmed) {
        return trimmed.equals(":::card") || trimmed.startsWith(":::card ") || trimmed.startsWith(":::card\t");
    }

    /**
     * Extracts plain readable header words ({@code title} and {@code tag}) from a {@code :::card ...} opening line
     * for plain-text summaries and search indexing, never leaking syntax attributes.
     */
    static String extractCardHeaderText(String trimmedCardLine, boolean includeTag) {
        if (trimmedCardLine == null || !isCardStart(trimmedCardLine)) {
            return "";
        }
        String rest = trimmedCardLine.length() > ":::card".length()
                ? trimmedCardLine.substring(":::card".length()).strip() : "";
        if (rest.isEmpty()) {
            return "";
        }
        java.util.Map<String, String> attrs = FtbText.parseAttrs(FtbText.splitQuoted(rest), 0);
        String title = attrs.getOrDefault("title", "").strip();
        String tag = includeTag ? attrs.getOrDefault("tag", "").strip() : "";
        if (!title.isEmpty() && !tag.isEmpty()) {
            return title + " " + tag;
        }
        return !title.isEmpty() ? title : tag;
    }

    private record CardScan(List<FtbText.Line> bodyLines, int next) {
    }

    /** Collects the lines inside a {@code :::card} fence, keeping nested fences intact with their own {@code :::}. */
    private static CardScan scanCard(List<FtbText.Line> lines, int start) {
        List<Character> stack = new ArrayList<>();
        stack.add('C');
        int end = lines.size();
        for (int j = start + 1; j < lines.size(); j++) {
            String fence = plain(lines.get(j));
            if (fence == null) {
                continue;
            }
            String trimmed = fence.strip();
            if (isIfStart(trimmed)) {
                stack.add('I');
            } else if (isRowStart(trimmed)) {
                stack.add('R');
            } else if (isCardStart(trimmed)) {
                stack.add('C');
            } else if (isSpreadStart(trimmed)) {
                stack.add('S');
            } else if (isRowEnd(trimmed)) {
                stack.remove(stack.size() - 1);
                if (stack.isEmpty()) {
                    end = j;
                    break;
                }
            }
        }
        List<FtbText.Line> body = List.copyOf(lines.subList(start + 1, end));
        return new CardScan(body, end < lines.size() ? end + 1 : lines.size());
    }

    private static Block buildCard(String trimmedHead, CardScan scan, int depth, int ifDepth, int cardDepth) {
        String rest = trimmedHead.length() > ":::card".length()
                ? trimmedHead.substring(":::card".length()).strip() : "";
        java.util.Map<String, String> attrs = rest.isEmpty()
                ? java.util.Map.of() : FtbText.parseAttrs(FtbText.splitQuoted(rest), 0);
        String rawIcon = attrs.getOrDefault("icon", "").strip();
        String icon = !rawIcon.isEmpty() && FtbText.itemTargetOk(rawIcon) ? rawIcon : "";
        String title = attrs.getOrDefault("title", "").strip();
        String tag = attrs.getOrDefault("tag", "").strip();
        String tone = normalizeCardTone(attrs.get("tone"));
        String style = normalizeCardStyle(attrs.get("style"));
        List<Block> body = parseRange(scan.bodyLines(), depth, ifDepth, cardDepth + 1);
        if (icon.isEmpty() && title.isEmpty() && tag.isEmpty() && body.isEmpty()) {
            return null;
        }
        return new Card(icon, title, tag, tone, style, body);
    }

    private static boolean isSpreadStart(String trimmed) {
        return trimmed.equals(":::spread") || trimmed.startsWith(":::spread ") || trimmed.startsWith(":::spread\t");
    }

    private static boolean isSpreadLeft(String trimmed) {
        return trimmed.equals(":::left");
    }

    private static boolean isSpreadRight(String trimmed) {
        return trimmed.equals(":::right") || trimmed.equals("---column---");
    }

    private static boolean isSpreadMarker(String trimmed) {
        return isSpreadLeft(trimmed) || isSpreadRight(trimmed);
    }

    private record SpreadScan(List<FtbText.Line> leftLines, List<FtbText.Line> rightLines, int next) {
    }

    /** Collects a {@code :::spread} fence into left and right page line lists, keeping nested fences intact. */
    private static SpreadScan scanSpread(List<FtbText.Line> lines, int start) {
        List<FtbText.Line> left = new ArrayList<>();
        List<FtbText.Line> right = new ArrayList<>();
        boolean onRight = false;
        List<Character> stack = new ArrayList<>();
        stack.add('S');
        int j = start + 1;
        while (j < lines.size()) {
            String fence = plain(lines.get(j));
            String trimmed = fence == null ? null : fence.strip();
            if (trimmed != null && isSpreadStart(trimmed)) {
                stack.add('S');
            } else if (trimmed != null && isRowStart(trimmed)) {
                stack.add('R');
            } else if (trimmed != null && isIfStart(trimmed)) {
                stack.add('I');
            } else if (trimmed != null && isCardStart(trimmed)) {
                stack.add('C');
            } else if (trimmed != null && stack.size() == 1 && isSpreadLeft(trimmed)) {
                onRight = false;
                j++;
                continue;
            } else if (trimmed != null && stack.size() == 1 && isSpreadRight(trimmed)) {
                onRight = true;
                j++;
                continue;
            } else if (trimmed != null && isRowEnd(trimmed)) {
                stack.remove(stack.size() - 1);
                if (stack.isEmpty()) {
                    break;
                }
            }
            (onRight ? right : left).add(lines.get(j));
            j++;
        }
        int next = j < lines.size() ? j + 1 : j;
        return new SpreadScan(List.copyOf(left), List.copyOf(right), next);
    }

    /** Whether a trimmed plain line opens a row fence ({@code :::row} optionally followed by {@code 1:2} weights). */
    private static boolean isRowStart(String trimmed) {
        return trimmed.equals(":::row") || trimmed.startsWith(":::row ") || trimmed.startsWith(":::row\t");
    }

    /** Whether a trimmed plain line starts the next column of the row being scanned ({@code :::col}). */
    private static boolean isRowCol(String trimmed) {
        return trimmed.equals(":::col");
    }

    /** Whether a trimmed plain line closes a row fence ({@code :::}). */
    private static boolean isRowEnd(String trimmed) {
        return trimmed.equals(":::");
    }

    /** The weights a row opening line declares ({@code :::row 1:2}); every piece that is not a positive int counts 1. */
    private static List<Integer> rowWeights(String trimmed) {
        String rest = trimmed.substring(":::row".length()).strip();
        if (rest.isEmpty()) {
            return List.of();
        }
        List<Integer> out = new ArrayList<>();
        for (String piece : rest.split(":")) {
            int weight = 1;
            try {
                weight = Math.max(1, Integer.parseInt(piece.strip()));
            } catch (NumberFormatException notANumber) {
                weight = 1;
            }
            out.add(weight);
        }
        return out;
    }

    /** One scanned fence: its columns as raw source lines, its declared weights and where parsing resumes. */
    private record RowScan(List<List<FtbText.Line>> columns, List<Integer> weights, int next) {
    }

    /**
     * Collects the fence opening at {@code lines[start]}: lines split into columns on unnested {@code :::col}
     * markers, nested fences kept whole inside their column. An unclosed fence runs to the end of the lines.
     */
    private static RowScan scanRow(List<FtbText.Line> lines, int start) {
        List<Integer> weights = rowWeights(plain(lines.get(start)).strip());
        List<List<FtbText.Line>> columns = new ArrayList<>();
        columns.add(new ArrayList<>());
        // one fence stack for both kinds: a :::col starts a column only when this row is the sole fence open, and
        // a closing ::: ends the innermost fence, so a conditional inside a column keeps its own :::.
        List<Character> stack = new ArrayList<>();
        stack.add('R');
        int j = start + 1;
        while (j < lines.size()) {
            String fence = plain(lines.get(j));
            String trimmed = fence == null ? null : fence.strip();
            if (trimmed != null && isRowStart(trimmed)) {
                stack.add('R');
            } else if (trimmed != null && isIfStart(trimmed)) {
                stack.add('I');
            } else if (trimmed != null && isCardStart(trimmed)) {
                stack.add('C');
            } else if (trimmed != null && isSpreadStart(trimmed)) {
                stack.add('S');
            } else if (trimmed != null && isRowCol(trimmed) && stack.size() == 1) {
                columns.add(new ArrayList<>());
                j++;
                continue;
            } else if (trimmed != null && isRowEnd(trimmed)) {
                stack.remove(stack.size() - 1);
                if (stack.isEmpty()) {
                    break;
                }
            }
            columns.get(columns.size() - 1).add(lines.get(j));
            j++;
        }
        int next = j < lines.size() ? j + 1 : j;
        return new RowScan(columns, weights, next);
    }

    /** The row block a scanned fence makes: each column parsed on its own, empty columns dropped with their weight. */
    private static Block buildRow(RowScan scan, int depth, int ifDepth, int cardDepth) {
        List<List<Block>> columns = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        for (int c = 0; c < scan.columns().size(); c++) {
            List<Block> parsed = parseRange(scan.columns().get(c), depth + 1, ifDepth, cardDepth);
            if (parsed.isEmpty()) {
                continue;
            }
            columns.add(parsed);
            weights.add(c < scan.weights().size() ? scan.weights().get(c) : 1);
        }
        return columns.isEmpty() ? null : new Row(columns, weights);
    }

    /**
     * A markdown table opening at {@code lines[start]}: a header row of {@code |}-separated cells (special tokens
     * stay in their cell), a separator row whose cells are dashes with optional colons, then the {@code |} rows
     * that follow, padded or trimmed to the header's column count. Null when the two first lines are not that.
     */
    private static TableStart tableStart(List<FtbText.Line> lines, int start) {
        if (start + 1 >= lines.size() || !containsPipe(lines.get(start))) {
            return null;
        }
        List<List<FtbText.Token>> headers = splitCells(lines.get(start));
        if (headers.isEmpty()) {
            return null;
        }
        List<Align> aligns = separatorAligns(splitCells(lines.get(start + 1)), headers.size());
        if (aligns == null) {
            return null;
        }
        List<List<FtbText.Token>> headerCells = new ArrayList<>(headers.size());
        for (List<FtbText.Token> cell : headers) {
            headerCells.add(decorate(trimCell(cell)));
        }
        List<List<List<FtbText.Token>>> rows = new ArrayList<>();
        int cols = headers.size();
        int j = start + 2;
        while (j < lines.size() && !lines.get(j).blank() && containsPipe(lines.get(j))) {
            List<List<FtbText.Token>> cells = splitCells(lines.get(j));
            List<List<FtbText.Token>> row = new ArrayList<>(cols);
            for (int c = 0; c < cols; c++) {
                row.add(decorate(trimCell(c < cells.size() ? cells.get(c) : List.of())));
            }
            rows.add(List.copyOf(row));
            j++;
        }
        return new TableStart(new Table(List.copyOf(headerCells), List.copyOf(rows), aligns), j);
    }

    /** The alignments a separator row declares, or null when it is not one dash row of {@code cols} cells. */
    private static List<Align> separatorAligns(List<List<FtbText.Token>> cells, int cols) {
        if (cells.size() != cols) {
            return null;
        }
        List<Align> out = new ArrayList<>(cols);
        for (List<FtbText.Token> cell : cells) {
            StringBuilder text = new StringBuilder();
            for (FtbText.Token token : cell) {
                if (token.kind() != FtbText.Token.Kind.TEXT) {
                    return null;
                }
                text.append(token.text());
            }
            String cellText = text.toString().strip();
            boolean left = cellText.startsWith(":");
            boolean right = cellText.endsWith(":") && cellText.length() > 1;
            String dashes = cellText;
            if (left) {
                dashes = dashes.substring(1);
            }
            if (right) {
                dashes = dashes.substring(0, dashes.length() - 1);
            }
            if (dashes.length() < 2 || !dashes.chars().allMatch(c -> c == '-')) {
                return null;
            }
            out.add(left && right ? Align.CENTER : right ? Align.RIGHT : Align.LEFT);
        }
        return List.copyOf(out);
    }

    /** Splits a line's TEXT tokens on {@code |}; every other token stays in the cell it fell into. */
    private static List<List<FtbText.Token>> splitCells(FtbText.Line line) {
        List<List<FtbText.Token>> cells = new ArrayList<>();
        List<FtbText.Token> cell = new ArrayList<>();
        cells.add(cell);
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                cell.add(token);
                continue;
            }
            String text = token.text();
            int from = 0;
            while (true) {
                int bar = text.indexOf('|', from);
                if (bar < 0) {
                    if (from < text.length()) {
                        cell.add(withText(token, text.substring(from)));
                    }
                    break;
                }
                if (bar > from) {
                    cell.add(withText(token, text.substring(from, bar)));
                }
                cell = new ArrayList<>();
                cells.add(cell);
                from = bar + 1;
            }
        }
        // a leading or trailing pipe leaves one empty edge cell; it is the pipe, not a column
        if (cells.size() > 1 && blankCell(cells.get(0))) {
            cells.remove(0);
        }
        if (cells.size() > 1 && blankCell(cells.get(cells.size() - 1))) {
            cells.remove(cells.size() - 1);
        }
        return cells;
    }

    private static boolean blankCell(List<FtbText.Token> cell) {
        for (FtbText.Token token : cell) {
            if (token.kind() != FtbText.Token.Kind.TEXT || !token.text().isBlank()) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsPipe(FtbText.Line line) {
        for (FtbText.Token token : line.tokens()) {
            if (token.kind() == FtbText.Token.Kind.TEXT && token.text().indexOf('|') >= 0) {
                return true;
            }
        }
        return false;
    }

    /** The cell's words with the spaces at its two ends taken off (a special token at an end keeps them). */
    private static List<FtbText.Token> trimCell(List<FtbText.Token> cell) {
        List<FtbText.Token> out = new ArrayList<>(cell);
        for (int k = 0; k < out.size(); k++) {
            FtbText.Token token = out.get(k);
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                break;
            }
            String text = token.text().stripLeading();
            if (text.isEmpty()) {
                out.remove(k);
                k--;
                continue;
            }
            out.set(k, withText(token, text));
            break;
        }
        for (int k = out.size() - 1; k >= 0; k--) {
            FtbText.Token token = out.get(k);
            if (token.kind() != FtbText.Token.Kind.TEXT) {
                break;
            }
            String text = token.text().stripTrailing();
            if (text.isEmpty()) {
                out.remove(k);
                continue;
            }
            out.set(k, withText(token, text));
            break;
        }
        return out;
    }

    private static FtbText.Token withText(FtbText.Token token, String text) {
        return new FtbText.Token(token.kind(), text, token.target(), token.width(), token.height(), token.count(), token.args());
    }
}
