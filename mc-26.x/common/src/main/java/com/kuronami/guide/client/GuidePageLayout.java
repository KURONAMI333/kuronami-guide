package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Where everything on a guide page goes (2026-12-05). The page is worked out from the screen size, the header and the
 * parsed {@link PageDoc.Block}s alone: no frame that came before, no scissor and no font. The screen hands in a
 * {@link Measurer} for the few things only the game knows (text widths, item names, a scene's height) and draws the
 * result.
 * <p>
 * The layout is deliberately one column: a fixed sheet with a header that never moves out of its guards, one scrolled
 * body of blocks, and a footer of related items. Every rectangle is precomputed, so a press, a tooltip and a drawn
 * pixel all read the same numbers.
 */
final class GuidePageLayout {

    /** The sheet is 420 wide at most: a text column that reads without tracking the eye across the screen. */
    private static final int MAX_PAGE_W = 420;
    private static final int MAX_UTIL_W = 260;
    /** A page never falls below these, so the header and one line of body are always there. */
    private static final int MIN_PAGE_W = 160;
    private static final int MIN_PAGE_H = 140;
    /** A wide screen gives the sheet at most this share of its width, so the outside stays clickable. */
    private static final float PAGE_W_SHARE = 0.72f;
    /** Room kept at each side of the sheet, so a click beside it reaches the page's way out. */
    private static final int SCREEN_MARGIN = 36;

    static final int UTIL_H = 18;
    static final int BTN = 18;
    /** The page title's size over body text: a heading, not a poster. */
    private static final float TITLE_SCALE = 1.15f;
    static final int HERO_ICON = 20;
    static final int HERO_GAP = 10;
    static final int DIVIDER_GAP = 7;
    static final int PILL_H = 22;
    static final int PILL_ICON = 12;
    static final int PILL_STATUS = 8;
    static final int PILL_CHEVRON = 7;
    static final int PILL_PAD = 4;
    static final int SCENE_GAP = 8;
    /** An action button's height; its width follows its label. */
    static final int BUTTON_H = 20;
    /** An item grid cell is 18px on a 20px pitch. */
    static final int ITEM_CELL = 18;
    static final int ITEM_PITCH = 20;
    /** The text scale of the item name drawn under a labelled grid cell: 1x keeps CJK glyphs crisp. */
    static final float ITEM_GRID_LABEL_SCALE = 1.0f;
    /** The gap between the columns of a fenced row, and between stacked columns. */
    static final int ROW_GAP = 8;
    /** A row column narrower than this stacks the row instead of squeezing the text. */
    static final int ROW_MIN_COL_W = 60;
    static final int STRIP_GAP = 25;
    /** The gap between an inline tooltip's texture icon and its label. */
    static final int TIP_ICON_GAP = 2;

    private GuidePageLayout() {
    }

    /** What only the game can answer. All widths and heights are in GUI pixels, already scaled by the text setting. */
    interface Measurer {
        /** How far one line of text advances at {@code scale}. */
        int lineHeight(float scale);

        /** The drawn width of markup text. */
        int width(String text, float scale);

        /**
         * Splits text into lines at {@code width}, with {@code firstWidth} as the room left on the line already open.
         * A word wider than a line is broken between characters rather than run past it.
         */
        List<String> wrap(String text, int firstWidth, int width, float scale);

        /** The label a link or item token shows: an item's name rather than its raw id. */
        String display(FtbText.Token token);

        /** The full height of a scene at this width, controls included when it has playback. */
        int sceneHeight(String target, int width);

        /**
         * Height of the unified control bar under the scene ({@code GuideScene.CONTROLS} when shown, else {@code 0}).
         * Allows {@link SpreadPageLayout} to compute the exact stretched {@code frameH} in a single pass without
         * mutating {@code GuideScene.shownHeight}.
         */
        default int sceneControlsHeight(String target) {
            return 0;
        }

        /** The drawn size of an image inside {@code maxWidth}; the declared size is honoured when it fits. */
        Size imageSize(String target, int declaredWidth, int declaredHeight, int maxWidth);

        /**
         * The natural size of the recipe viewer's drawing of {@code target}, or 0x0 when there is nothing to draw
         * (no viewer installed, or the viewer has no such recipe). The layout scales it into the column.
         */
        default Size recipeSize(String target) {
            return new Size(0, 0);
        }

        /**
         * The drawn size and candidate count of an {@code {embed:...}} row: {@code w} by {@code h} is the room the
         * row takes (the largest candidate, when the layout must reserve for a carousel), {@code count} how many
         * recipes the token resolves to. The default keeps the single-recipe {@link #recipeSize} behaviour.
         */
        default EmbedLayout embedLayout(String target) {
            Size size = recipeSize(target);
            return new EmbedLayout(size.w(), size.h(), size.w() > 0 && size.h() > 0 ? 1 : 0);
        }

        /**
         * The height of a page piece ({@code {part:<id> ...}}) at {@code maxWidth} (the column width), or 0 when
         * there is nothing to draw — no piece registered under {@code target}, or the piece measured no height.
         * A 0 takes no row, gap included.
         */
        default int partHeight(String target, Map<String, String> args, int maxWidth) {
            return 0;
        }

        /**
         * How a {@code {key:<name>}} token shows: the keycap text, brackets included. The screen resolves the real
         * keybind name; a measurer that cannot keeps the name as written.
         */
        default String keybindText(String target) {
            return target == null ? "" : target;
        }

        /**
         * The pages a {@code {subpages}} token lists for {@code chapterId} (empty: the chapter this page is in):
         * the chapter's visible pages as key/title rows. Empty when the chapter cannot be listed.
         */
        default List<Related> subPages(String chapterId) {
            return List.of();
        }

        /**
         * The height of a quest card ({@code {quest_card:<target>}}) at {@code width}, or 0 when the quest
         * cannot be shown here (unknown, hidden, or nothing to draw): a 0 takes no row, gap included.
         */
        default int questCardHeight(String target, String title, int width) {
            return 0;
        }

        /**
         * Whether an action button ({@code {button:...}}) shows its done words now: its {@code when}
         * condition holds. The screen judges it against the player's progress.
         */
        default boolean buttonDone(String eventId, String when) {
            return false;
        }

        /** Whether a {@code :::if} condition holds right now; the screen judges it against the player's progress. */
        default boolean conditionTrue(String condition) {
            return false;
        }
    }

    /**
     * The blocks with every {@code :::if} fence resolved against the measurer: the chosen branch in its place,
     * recursively (rows carry their columns' conditionals too). What a layout flows never sees a fence.
     */
    static List<PageDoc.Block> expandConditionals(List<PageDoc.Block> blocks, Measurer measurer) {
        if (blocks == null || blocks.isEmpty()) {
            return List.of();
        }
        List<PageDoc.Block> out = new ArrayList<>();
        for (PageDoc.Block block : blocks) {
            if (block instanceof PageDoc.Conditional conditional) {
                List<PageDoc.Block> branch = measurer != null && measurer.conditionTrue(conditional.condition())
                        ? conditional.thenBlocks() : conditional.elseBlocks();
                out.addAll(expandConditionals(branch, measurer));
            } else if (block instanceof PageDoc.Row row) {
                boolean changed = false;
                List<List<PageDoc.Block>> columns = new ArrayList<>(row.columns().size());
                for (List<PageDoc.Block> column : row.columns()) {
                    List<PageDoc.Block> expanded = expandConditionals(column, measurer);
                    changed |= expanded != column;
                    columns.add(expanded);
                }
                out.add(changed ? new PageDoc.Row(columns, row.weights()) : row);
            } else if (block instanceof PageDoc.Card card) {
                List<PageDoc.Block> expanded = expandConditionals(card.blocks(), measurer);
                out.add(expanded != card.blocks()
                        ? new PageDoc.Card(card.icon(), card.title(), card.tag(), card.tone(), card.style(), expanded)
                        : card);
            } else if (block instanceof PageDoc.SpreadSplit spread) {
                List<PageDoc.Block> leftExp = expandConditionals(spread.leftBlocks(), measurer);
                List<PageDoc.Block> rightExp = expandConditionals(spread.rightBlocks(), measurer);
                out.add(leftExp != spread.leftBlocks() || rightExp != spread.rightBlocks()
                        ? new PageDoc.SpreadSplit(leftExp, rightExp) : spread);
            } else {
                out.add(block);
            }
        }
        return List.copyOf(out);
    }

    /** The width an action button takes for {@code label} inside {@code availW}: its words plus padding. */
    static int buttonWidth(String label, int availW, Measurer measurer) {
        int words = measurer == null ? 0 : measurer.width(label == null ? "" : label, 1f);
        return Math.max(40, Math.min(Math.max(40, availW), words + 16));
    }

    record Size(int w, int h) {
    }

    /** An embed row's natural size and how many recipes it offers (0: nothing to draw). */
    record EmbedLayout(int w, int h, int count) {
    }

    /** Height a carousel adds under its recipe: the 14px button row plus its 2px top padding. */
    static final int EMBED_PAGER_H = 15;

    record Rect(int x, int y, int w, int h) {
        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }

        int right() {
            return x + w;
        }

        int bottom() {
            return y + h;
        }
    }

    /** The fixed header: breadcrumb, the viewer and back buttons, the hero icon and the title. */
    record Header(Rect breadcrumb, Rect recipe, Rect uses, Rect back, Rect heroIcon,
                  int titleX, int titleY, int titleW, int titleH, float titleScale,
                  int subtitleX, int subtitleY, int subtitleW, int subtitleH,
                  int dividerY, Rect ponder, Rect tree, Rect settings, Rect library) {
        /** A header before the library button existed. */
        Header(Rect breadcrumb, Rect recipe, Rect uses, Rect back, Rect heroIcon,
               int titleX, int titleY, int titleW, int titleH, float titleScale,
               int subtitleX, int subtitleY, int subtitleW, int subtitleH,
               int dividerY, Rect ponder, Rect tree, Rect settings) {
            this(breadcrumb, recipe, uses, back, heroIcon, titleX, titleY, titleW, titleH, titleScale,
                    subtitleX, subtitleY, subtitleW, subtitleH, dividerY, ponder, tree, settings, null);
        }

        /** A header with no external Ponder button, as every header before that button existed. */
        Header(Rect breadcrumb, Rect recipe, Rect uses, Rect back, Rect heroIcon,
               int titleX, int titleY, int titleW, int titleH, float titleScale,
               int subtitleX, int subtitleY, int subtitleW, int subtitleH,
               int dividerY) {
            this(breadcrumb, recipe, uses, back, heroIcon, titleX, titleY, titleW, titleH, titleScale,
                    subtitleX, subtitleY, subtitleW, subtitleH, dividerY, null, null, null, null);
        }
    }

    /**
     * One run of one drawn line. A TEXT piece draws {@code text}; an inline item is an {@code icon} piece (its
     * {@code text} empty) followed by the item's name as a plain piece carrying the same token.
     */
    record Piece(FtbText.Token token, String text, int x, int y, int w, int h, boolean icon, boolean tipIcon) {
        Piece(FtbText.Token token, String text, int x, int y, int w, int h, boolean icon) {
            this(token, text, x, y, w, h, icon, false);
        }
    }

    record Line(int y, int h, List<Piece> pieces) {
    }

    /** A block with its place on the page. {@code y} is where the block starts with the body at its top. */
    sealed interface Placed permits PlacedHeading, PlacedParagraph, PlacedBullet, PlacedCallout, PlacedRule,
            PlacedScene, PlacedImage, PlacedRecipeEmbed, PlacedPart, PlacedFlavor, PlacedTable, PlacedToc,
            PlacedSubPages, PlacedSpotlight, PlacedEntityView, PlacedItemGrid, PlacedRow, PlacedQuestCard,
            PlacedActionButton, PlacedStamp, PlacedCard, PlacedModelView, PlacedDrops {
        int x();

        int y();

        int w();

        int h();
    }

    record PlacedHeading(int level, int x, int y, int w, int h, List<Line> lines) implements Placed {
    }

    record PlacedParagraph(int x, int y, int w, int h, List<Line> lines) implements Placed {
    }

    /** A bullet: the text lines start at {@code x}, the 3x3 dot sits at {@code dotX}/{@code dotY}. */
    record PlacedBullet(int x, int y, int w, int h, int dotX, int dotY, List<Line> lines) implements Placed {
    }

    /** A callout: the bar runs down {@code x}, the text starts at {@code textX} inside the block. */
    record PlacedCallout(boolean warning, int x, int y, int w, int h, int textX, int barX, List<Line> lines)
            implements Placed {
    }

    record PlacedRule(int x, int y, int w, int h) implements Placed {
    }

    /**
     * A 3D scene placed on the page: {@code h} is the total occupied height (3D frame + control bar when shown),
     * while {@code frameH} is the exact 3D rendering height decided during layout so downstream draw/hit/pin code
     * never mutates {@code GuideScene.shownHeight}.
     */
    record PlacedScene(String target, int x, int y, int w, int h, int frameH, boolean showControls) implements Placed {
        PlacedScene(String target, int x, int y, int w, int h) {
            this(target, x, y, w, h, h, false);
        }
    }

    /**
     * An image (or one picture of an album) in the column: the picture centred inside the block, an album row with
     * its {@code prevButton}/{@code nextButton} under it when more than one path was written, and the caption lines
     * under that. {@code target()} is the first path, as every single-image block before albums showed it.
     */
    record PlacedImage(List<String> targets, int x, int y, int w, int h,
                       int imageX, int imageY, int imageW, int imageH,
                       String caption, boolean border, boolean zoomable, List<Line> captionLines,
                       Rect prevButton, Rect nextButton) implements Placed {
        PlacedImage {
            targets = targets == null ? List.of() : List.copyOf(targets);
            caption = caption == null ? "" : caption;
            captionLines = captionLines == null ? List.of() : List.copyOf(captionLines);
        }

        /** The single-picture form: one path, no caption, no frame, zoomable. */
        PlacedImage(String target, int x, int y, int w, int h,
                    int imageX, int imageY, int imageW, int imageH) {
            this(target == null ? List.of() : List.of(target), x, y, w, h, imageX, imageY, imageW, imageH,
                    "", false, true, List.of(), null, null);
        }

        /** The first (or only) picture path. */
        String target() {
            return targets.isEmpty() ? "" : targets.get(0);
        }
    }

    /**
     * A spotlight in the column: the centred title lines (already resolved — the shown item's name when the token
     * named none), the item frame at {@code boxX}/{@code boxY} holding the enlarged item, and the caption lines
     * under it. The block spans the room it was laid out in.
     */
    record PlacedSpotlight(List<String> items, String title, String caption, boolean linkRecipe,
                           int x, int y, int w, int h, int boxX, int boxY, int boxW, int boxH,
                           List<Line> titleLines, List<Line> captionLines, boolean titleRotates)
            implements Placed {
        PlacedSpotlight {
            items = items == null ? List.of() : List.copyOf(items);
            title = title == null ? "" : title;
            caption = caption == null ? "" : caption;
            titleLines = titleLines == null ? List.of() : List.copyOf(titleLines);
            captionLines = captionLines == null ? List.of() : List.copyOf(captionLines);
        }

        PlacedSpotlight(List<String> items, String title, String caption, boolean linkRecipe,
                        int x, int y, int w, int h, int boxX, int boxY, int boxW, int boxH) {
            this(items, title, caption, linkRecipe, x, y, w, h, boxX, boxY, boxW, boxH, List.of(), List.of(),
                    false);
        }
    }

    /**
     * An entity view in the column: the framed box at {@code boxX}/{@code boxY} (its height is the token's clamped
     * height) and the name label lines under it — empty when the token named none, in which case the screen shows
     * the entity's own name in that row.
     */
    record PlacedEntityView(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                            String name, int declaredHeight, int x, int y, int w, int h,
                            int boxX, int boxY, int boxW, int boxH, List<Line> nameLines, String nbt,
                            String style, @org.jetbrains.annotations.Nullable Integer tint) implements Placed {
        PlacedEntityView {
            entityId = entityId == null ? "" : entityId;
            name = name == null ? "" : name;
            nameLines = nameLines == null ? List.of() : List.copyOf(nameLines);
            nbt = nbt == null ? "" : nbt;
            style = PageDoc.normalizeEntityStyle(style, false);
        }

        /** A placed entity view without NBT dressing: the plain entity of its id. */
        PlacedEntityView(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                         String name, int declaredHeight, int x, int y, int w, int h,
                         int boxX, int boxY, int boxW, int boxH, List<Line> nameLines) {
            this(entityId, scale, offset, rotate, defaultRotation, name, declaredHeight, x, y, w, h,
                    boxX, boxY, boxW, boxH, nameLines, null, "normal", null);
        }

        /** A placed entity view before {@code style}/{@code tint} existed: normal rendering. */
        PlacedEntityView(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                         String name, int declaredHeight, int x, int y, int w, int h,
                         int boxX, int boxY, int boxW, int boxH, List<Line> nameLines, String nbt) {
            this(entityId, scale, offset, rotate, defaultRotation, name, declaredHeight, x, y, w, h,
                    boxX, boxY, boxW, boxH, nameLines, nbt, "normal", null);
        }
    }

    /** A universal 3D model stage ({@code {model_view:...}}) placed in the page column. */
    record PlacedModelView(PageDoc.ModelView spec, int x, int y, int w, int h,
                           int boxX, int boxY, int boxW, int boxH, List<Line> nameLines) implements Placed {
        PlacedModelView {
            nameLines = nameLines == null ? List.of() : List.copyOf(nameLines);
        }
    }

    /** A placed loot/drops block ({@code {drops:...}}): optional title + compact wrapped item/chance chips. */
    record PlacedDrops(List<PageDoc.DropEntry> entries, String title, int x, int y, int w, int h,
                       int titleH, int cols, int chipW, int chipH, int gap) implements Placed {
        PlacedDrops {
            entries = entries == null ? List.of() : List.copyOf(entries);
            title = title == null ? "" : title;
            cols = Math.max(1, cols);
        }
    }

    /** An inline {@code {stamp:...}} block aligned within the content column. */
    record PlacedStamp(String texture, int x, int y, int w, int h, int drawX, int drawY, int size)
            implements Placed {
        PlacedStamp {
            texture = texture == null ? "" : texture;
        }
    }

    /** How long a hand-turned entity view rests before its own turning resumes. */
    static final long ENTITY_RESUME_DELAY_MS = 3000L;
    /** The entity view's turning speed, in degrees a second. */
    static final float ENTITY_SPIN_DEG_PER_SEC = 30f;

    /**
     * One entity view's yaw over time: a drag turns it by hand, and after the hand lets go the angle it was left
     * at rests for {@link #ENTITY_RESUME_DELAY_MS}, then the automatic turn resumes from exactly that angle
     * (no jump back to the periodic start). A view written without {@code rotate} never turns on its own.
     */
    static final class EntitySpin {
        float angle;
        boolean dragging;
        long releasedAtMs;

        EntitySpin(float angle, boolean dragging, long releasedAtMs) {
            this.angle = angle;
            this.dragging = dragging;
            this.releasedAtMs = releasedAtMs;
        }

        float yawAt(long nowMs, boolean autoRotate) {
            if (dragging || !autoRotate) {
                return angle;
            }
            long idle = nowMs - releasedAtMs;
            if (idle <= ENTITY_RESUME_DELAY_MS) {
                return angle;
            }
            return angle + (idle - ENTITY_RESUME_DELAY_MS) / 1000f * ENTITY_SPIN_DEG_PER_SEC;
        }
    }

    /**
     * An item grid in the column: {@code cols} is the columns actually used, cells on a {@code pitch} from
     * {@code x}/{@code y}. With labels the cell's name is drawn under it, so a slot is {@code slotW} wide on a
     * {@code colPitch} and a row {@code rowH} tall on a {@code rowPitch}.
     */
    record PlacedItemGrid(List<PageDoc.ItemSlot> items, int cols, int x, int y, int w, int h, int cell, int pitch,
                          int slotW, int colPitch, int rowH, int rowPitch, boolean labels) implements Placed {
        PlacedItemGrid {
            items = items == null ? List.of() : List.copyOf(items);
            cols = Math.max(1, cols);
            cell = Math.max(1, cell);
            pitch = Math.max(cell, pitch);
            slotW = Math.max(cell, slotW);
            colPitch = Math.max(slotW, colPitch);
            rowH = Math.max(cell, rowH);
            rowPitch = Math.max(rowH, rowPitch);
        }

        PlacedItemGrid(List<PageDoc.ItemSlot> items, int cols, int x, int y, int w, int h) {
            this(items, cols, x, y, w, h, ITEM_CELL, ITEM_PITCH, ITEM_CELL, ITEM_PITCH, ITEM_CELL, ITEM_PITCH,
                    false);
        }

        PlacedItemGrid(List<PageDoc.ItemSlot> items, int cols, int x, int y, int w, int h, int cell, int pitch) {
            this(items, cols, x, y, w, h, cell, pitch, cell, pitch, cell, pitch, false);
        }
    }

    /** One column of a placed row: its rectangle and the blocks flowed into it (absolute coordinates). */
    record RowColumn(int x, int y, int w, int h, List<Placed> blocks) {
        RowColumn {
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
        }
    }

    /**
     * A fenced row laid out: side-by-side columns split by weight, or {@code stacked} when a column would have come
     * out under the minimum width and the columns were piled at full width instead.
     */
    record PlacedRow(List<RowColumn> columns, boolean stacked, int x, int y, int w, int h) implements Placed {
        PlacedRow {
            columns = columns == null ? List.of() : List.copyOf(columns);
        }
    }

    /**
     * A fenced item card ({@code :::card}) laid out as one atomic block: optional 12px icon, resolved title,
     * right-aligned tag mini-badge, optional header divider ({@code headerRuleY < 0} when omitted) and nested blocks.
     */
    record PlacedCard(String icon, String title, String tag, String tone, String style,
                      int x, int y, int w, int h,
                      Rect iconRect, List<Line> titleLines, Rect tagRect, int headerRuleY,
                      List<Placed> blocks) implements Placed {
        PlacedCard {
            icon = icon == null ? "" : icon;
            title = title == null ? "" : title;
            tag = tag == null ? "" : tag;
            tone = PageDoc.normalizeCardTone(tone);
            style = PageDoc.normalizeCardStyle(style);
            titleLines = titleLines == null ? List.of() : List.copyOf(titleLines);
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
        }
    }

    /**
     * A recipe drawn by the installed recipe viewer. {@code embedX} is where its top-left lands on the page and
     * {@code scale} shrinks its natural size into the column; the block itself covers the whole column width.
     */
    record PlacedRecipeEmbed(String target, int x, int y, int w, int h, int embedX, float scale,
                             int count, Rect prevButton, Rect nextButton) implements Placed {
        /** A single-candidate embed: no pager row. */
        PlacedRecipeEmbed(String target, int x, int y, int w, int h, int embedX, float scale) {
            this(target, x, y, w, h, embedX, scale, 1, null, null);
        }
    }

    /**
     * A piece another mod draws itself: {@code target} is its id and {@code args} the arguments its page line
     * wrote. The block covers the whole column width; {@code h} is the height the piece measured at that width.
     */
    record PlacedPart(String target, Map<String, String> args, int x, int y, int w, int h) implements Placed {
        PlacedPart {
            args = args == null ? Map.of() : Map.copyOf(args);
        }
    }

    /**
     * Flavour text: its lines, then the signature's lines (empty when the block signs nothing), with a short
     * centred rule above the text ({@code topRuleY}) and below it ({@code bottomRuleY}). The old six-argument form
     * keeps the rules the equal-width formula gives a block at {@code x}/{@code w}.
     */
    record PlacedFlavor(int x, int y, int w, int h, List<Line> lines, List<Line> attributionLines,
                        int ruleX, int ruleW, int topRuleY, int bottomRuleY) implements Placed {
        PlacedFlavor(int x, int y, int w, int h, List<Line> lines, List<Line> attributionLines) {
            this(x, y, w, h, lines, attributionLines,
                    x + (w - Math.min(48, Math.max(20, w / 3))) / 2,
                    Math.min(48, Math.max(20, w / 3)), y, y + h - 1);
        }
    }

    /** One laid-out table row: the header row first when {@code header}, then data rows in source order. */
    record TableRow(boolean header, int y, int h, List<TableCell> cells) {
        /** The row with every coordinate moved by {@code (dx, dy)}. */
        TableRow shifted(int dx, int dy) {
            List<TableCell> moved = new ArrayList<>(cells.size());
            for (TableCell cell : cells) {
                List<Line> lines = new ArrayList<>(cell.lines().size());
                for (Line line : cell.lines()) {
                    List<Piece> pieces = new ArrayList<>(line.pieces().size());
                    for (Piece piece : line.pieces()) {
                        pieces.add(new Piece(piece.token(), piece.text(), piece.x() + dx, piece.y() + dy,
                                piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
                    }
                    lines.add(new Line(line.y() + dy, line.h(), List.copyOf(pieces)));
                }
                moved.add(new TableCell(cell.x() + dx, cell.w(), List.copyOf(lines)));
            }
            return new TableRow(header, y + dy, h, List.copyOf(moved));
        }
    }

    /** One laid-out table cell: its page rectangle and the lines flowed into it (alignment already applied). */
    record TableCell(int x, int w, List<Line> lines) {
    }

    /**
     * A markdown table: column widths fitted to {@code w}, the header row, and the data rows that follow it (in
     * spread mode a chunk holds the header again plus the next data rows).
     */
    record PlacedTable(int x, int y, int w, int h, List<Integer> colWidths, List<TableRow> rows,
                       List<PageDoc.Align> aligns) implements Placed {
        /** The table with every coordinate moved by {@code (dx, dy)} — how a spread page carries its chunk. */
        PlacedTable shifted(int dx, int dy) {
            List<TableRow> moved = new ArrayList<>(rows.size());
            for (TableRow row : rows) {
                List<TableCell> cells = new ArrayList<>(row.cells().size());
                for (TableCell cell : row.cells()) {
                    List<Line> lines = new ArrayList<>(cell.lines().size());
                    for (Line line : cell.lines()) {
                        List<Piece> pieces = new ArrayList<>(line.pieces().size());
                        for (Piece piece : line.pieces()) {
                            pieces.add(new Piece(piece.token(), piece.text(), piece.x() + dx, piece.y() + dy,
                                    piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
                        }
                        lines.add(new Line(line.y() + dy, line.h(), List.copyOf(pieces)));
                    }
                    cells.add(new TableCell(cell.x() + dx, cell.w(), List.copyOf(lines)));
                }
                moved.add(new TableRow(row.header(), row.y() + dy, row.h(), List.copyOf(cells)));
            }
            return new PlacedTable(x + dx, y + dy, w, h, colWidths, List.copyOf(moved), aligns);
        }
    }

    /** One contents row: the heading it jumps to (its ordinal among the page's listed headings), level and lines. */
    record TocRow(int headingOrdinal, int level, int y, int h, List<Line> lines) {
        /** The row with every coordinate moved by {@code (dx, dy)}. */
        TocRow shifted(int dx, int dy) {
            List<Line> moved = new ArrayList<>(lines.size());
            for (Line line : lines) {
                List<Piece> pieces = new ArrayList<>(line.pieces().size());
                for (Piece piece : line.pieces()) {
                    pieces.add(new Piece(piece.token(), piece.text(), piece.x() + dx, piece.y() + dy,
                            piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
                }
                moved.add(new Line(line.y() + dy, line.h(), List.copyOf(pieces)));
            }
            return new TocRow(headingOrdinal, level, y + dy, h, List.copyOf(moved));
        }
    }

    /** A {@code {toc}} block: one clickable row per listed heading. */
    record PlacedToc(int x, int y, int w, int h, List<TocRow> rows) implements Placed {
        PlacedToc shifted(int dx, int dy) {
            List<TocRow> moved = new ArrayList<>(rows.size());
            for (TocRow row : rows) {
                List<Line> lines = new ArrayList<>(row.lines().size());
                for (Line line : row.lines()) {
                    List<Piece> pieces = new ArrayList<>(line.pieces().size());
                    for (Piece piece : line.pieces()) {
                        pieces.add(new Piece(piece.token(), piece.text(), piece.x() + dx, piece.y() + dy,
                                piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
                    }
                    lines.add(new Line(line.y() + dy, line.h(), List.copyOf(pieces)));
                }
                moved.add(new TocRow(row.headingOrdinal(), row.level(), row.y() + dy, row.h(),
                        List.copyOf(lines)));
            }
            return new PlacedToc(x + dx, y + dy, w, h, List.copyOf(moved));
        }
    }

    /** One subpage row: the node it opens and the title it shows. */
    record SubRow(String key, String title, int y, int h) {
    }

    /** A {@code {quest_card:...}} block: another quest's band, {@code title} blank for the quest's own words. */
    record PlacedQuestCard(String target, String title, int x, int y, int w, int h) implements Placed {
    }

    /** A {@code {button:...}} block: a pressable button; {@code done} shows {@code doneLabel} in the done style. */
    record PlacedActionButton(String eventId, String label, String doneLabel, String when, boolean done,
                              int x, int y, int w, int h) implements Placed {
        /** The words the button shows now: the done words when done and written, else the label. */
        String shownLabel() {
            return done && doneLabel != null && !doneLabel.isEmpty() ? doneLabel : label;
        }
    }

    /** A {@code {subpages}} block: one clickable row per page of the chapter. */
    record PlacedSubPages(int x, int y, int w, int h, List<SubRow> rows) implements Placed {
        PlacedSubPages shifted(int dx, int dy) {
            List<SubRow> moved = new ArrayList<>(rows.size());
            for (SubRow row : rows) {
                moved.add(new SubRow(row.key(), row.title(), row.y() + dy, row.h()));
            }
            return new PlacedSubPages(x + dx, y + dy, w, h, List.copyOf(moved));
        }
    }

    /**
     * The node's own flavour ({@code flavor} / {@code flavor_by}) under the body and over the footer: a short
     * centred rule, the wrapped lines (centred while they run to two lines, left-aligned past that) and the
     * wrapped signature lines starting at {@code attrY} under them (empty and {@code attrY} 0 when unsigned).
     */
    record FlavorSection(int ruleX, int ruleY, int ruleW, List<String> lines, int textX, int textY, int textW,
                         boolean centered, List<String> attributionLines, int attrY) {
    }

    /** A related node at the footer: its key, the title it shows and whether a status icon sits beside the chevron. */
    record Related(String key, String title, boolean badged) {
        Related(String key, String title) {
            this(key, title, false);
        }
    }

    record Pill(String key, String title, int x, int y, int w, int h) {
    }

    /**
     * The end of the page: the divider after the body, then the two related sections. {@code bottom} is under the
     * last drawn row, so the screen can keep the whole footer inside the body's clip while it scrolls in.
     */
    record Footer(int dividerY, int nextLabelY, List<Pill> next, int requiresLabelY, List<Pill> requires,
                  int bottom) {
    }

    /** One line of a page's data problems: the cause itself, or the file/path it was found at. */
    record ProblemLine(String text, boolean error, boolean source, int x, int y, int w, int h) {
    }

    /** The data problems that belong to this page, drawn above the body; null when there are none. */
    record ProblemCard(int x, int y, int w, int h, List<ProblemLine> lines) {
    }

    record Page(Rect sheet, int padX, int padTop, int contentX, int contentW, int contentTop, int contentBottom,
                int scrollbarX, Rect questStrip, Header header, List<Placed> blocks, FlavorSection flavor,
                Footer footer, int totalHeight, int maxScroll, ProblemCard problemCard, Rect goalRect) {
        Page(Rect sheet, int padX, int padTop, int contentX, int contentW, int contentTop, int contentBottom,
             int scrollbarX, Rect questStrip, Header header, List<Placed> blocks, FlavorSection flavor,
             Footer footer, int totalHeight, int maxScroll, ProblemCard problemCard) {
            this(sheet, padX, padTop, contentX, contentW, contentTop, contentBottom, scrollbarX, questStrip,
                    header, blocks, flavor, footer, totalHeight, maxScroll, problemCard, null);
        }
    }

    /** How far an embedded recipe shrinks to fit a column: never upscale, and never wider than the column. */
    static float embedScale(int naturalW, int contentW) {
        if (naturalW <= 0 || contentW <= 0) {
            return 1f;
        }
        return Math.min(1f, contentW / (float) naturalW);
    }

    /**
     * The carousel buttons under an embed's recipe at {@code (x, recipeBottom)}: prev, the counter, next, centred
     * in the column at {@code x} with width {@code w}, like an image album's row. Nulls when {@code count} is under 2.
     */
    static Rect[] embedPagerButtons(int x, int recipeBottom, int w, int count, Measurer measurer, float scale) {
        if (count < 2) {
            return new Rect[] {null, null};
        }
        int btnW = 16;
        int btnH = 14;
        int counterW = measurer == null ? 24 : measurer.width(count + "/" + count, scale);
        int totalW = btnW + 4 + counterW + 4 + btnW;
        int px = x + Math.max(0, (w - totalW) / 2);
        int py = recipeBottom + 2;
        return new Rect[] {new Rect(px, py, btnW, btnH),
                new Rect(px + btnW + 4 + counterW + 4, py, btnW, btnH)};
    }

    /** A screen-space pointer turned back into an embedded recipe's own coordinates at {@code origin} and {@code scale}. */
    static int embedLocal(int mouse, int origin, float scale) {
        if (scale <= 0f) {
            return mouse - origin;
        }
        return Math.round((mouse - origin) / scale);
    }

    /** Content width inside the sheet for a given screen width, used before laying out the page. */
    static int contentWidth(int screenW) {
        int pageW = pageWidth(screenW);
        int padX = 14;
        return Math.max(100, pageW - 2 * padX);
    }

    /**
     * The sheet's width at a screen size: a readable cap, a share of the screen on the widest ones, and always room
     * at both sides. A screen too narrow for that keeps {@link #MIN_PAGE_W} so the header still has its line.
     */
    static int pageWidth(int screenW) {
        int floor = Math.min(MIN_PAGE_W, Math.max(1, screenW));
        int room = Math.max(floor, screenW - SCREEN_MARGIN);
        int cap = Math.max(floor, Math.min(MAX_PAGE_W, Math.round(screenW * PAGE_W_SHARE)));
        return clamp(Math.min(room, cap), floor, MAX_PAGE_W);
    }

    /**
     * Works out a page. {@code questStripHeight} is 0 when the node has no band. {@code next} and {@code requires} are
     * the related nodes in the order the footer shows them; each is measured from its title.
     */
    static Page layout(int screenW, int screenH, boolean hasIcon, boolean hasViewer,
                       String chapterTitle, String title, String subtitle, String backLabel,
                       List<PageDoc.Block> blocks, int questStripHeight,
                       List<Related> next, List<Related> requires, Measurer measurer) {
        return layout(screenW, screenH, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, false, List.of());
    }

    /**
     * Works out a page with room for the external Ponder button when {@code hasPonder}; without it the page is
     * the one {@link #layout(int, int, boolean, boolean, String, String, String, String, List, int, List, List,
     * Measurer)} works out, pixel for pixel.
     */
    static Page layout(int screenW, int screenH, boolean hasIcon, boolean hasViewer,
                       String chapterTitle, String title, String subtitle, String backLabel,
                       List<PageDoc.Block> blocks, int questStripHeight,
                       List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder) {
        return layout(screenW, screenH, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, hasPonder, List.of());
    }

    /**
     * Works out a page with room above the body for the problems that belong to this node. Without problems the page
     * is the one the shorter overload works out, pixel for pixel.
     */
    static Page layout(int screenW, int screenH, boolean hasIcon, boolean hasViewer,
                       String chapterTitle, String title, String subtitle, String backLabel,
                       List<PageDoc.Block> blocks, int questStripHeight,
                       List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                       List<GuideClientView.Problem> problems) {
        return layout(screenW, screenH, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, hasPonder, problems, null, null);
    }

    /**
     * Works out a page with the node's own flavour under the body: {@code flavor} is the frontmatter text and
     * {@code flavorBy} who it is attributed to, either null when the node carries none. Without a flavour the page
     * is the one the shorter overload works out, pixel for pixel.
     */
    static Page layout(int screenW, int screenH, boolean hasIcon, boolean hasViewer,
                       String chapterTitle, String title, String subtitle, String backLabel,
                       List<PageDoc.Block> blocks, int questStripHeight,
                       List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                       List<GuideClientView.Problem> problems, String flavor, String flavorBy) {
        return layout(screenW, screenH, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, hasPonder, problems, flavor, flavorBy,
                BookShell.ChromeSpec.EMPTY);
    }

    static Page layout(int screenW, int screenH, boolean hasIcon, boolean hasViewer,
                       String chapterTitle, String title, String subtitle, String backLabel,
                       List<PageDoc.Block> blocks, int questStripHeight,
                       List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                       List<GuideClientView.Problem> problems, String flavor, String flavorBy,
                       BookShell.ChromeSpec chrome) {
        return layout(screenW, screenH, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, hasPonder, problems, flavor, flavorBy, chrome, false, 0);
    }

    static Page layout(int screenW, int screenH, boolean hasIcon, boolean hasViewer,
                       String chapterTitle, String title, String subtitle, String backLabel,
                       List<PageDoc.Block> blocks, int questStripHeight,
                       List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                       List<GuideClientView.Problem> problems, String flavor, String flavorBy,
                       BookShell.ChromeSpec chrome, boolean hasLibrary, int goalHeight) {
        int pageW = pageWidth(screenW);
        int pageH = clamp(screenH - 36, Math.min(180, Math.max(MIN_PAGE_H, screenH - 12)), screenH - 28);
        int pageX = (screenW - pageW) / 2;
        int pageY = (screenH - pageH) / 2;
        return layoutIn(new Rect(pageX, pageY, pageW, pageH), BookShell.PaddingSpec.EMPTY,
                hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks, questStripHeight,
                next, requires, measurer, hasPonder, problems, flavor, flavorBy, true, chrome, hasLibrary, goalHeight);
    }

    /**
     * A sheet at least this tall keeps the roomier 14px top and bottom margins. The old rule read the screen height
     * ({@code screenH >= 300}); the default sheet is {@code screenH - 36} tall, so 264 is the same cutoff there, and
     * an arbitrary sheet (a split view's right pane, say) gets margins that match its own size.
     */
    static final int TALL_SHEET_H = 264;

    /**
     * Works out a page inside a given sheet rectangle and optional inner margins: exactly the page
     * {@link #layout(int, int, boolean, boolean, String, String, String, String, List, int, List, List, Measurer,
     * boolean, List, String, String)} works out, but on the rectangle the caller hands it. A margin left unset keeps
     * the standard 14px sides and the 14px (tall sheet) or 10px top and bottom.
     */
    static Page layoutIn(Rect sheet, BookShell.PaddingSpec padding, boolean hasIcon, boolean hasViewer,
                         String chapterTitle, String title, String subtitle, String backLabel,
                         List<PageDoc.Block> blocks, int questStripHeight,
                         List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                         List<GuideClientView.Problem> problems, String flavor, String flavorBy,
                         boolean showHeader) {
        return layoutIn(sheet, padding, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, hasPonder, problems, flavor, flavorBy, showHeader,
                BookShell.ChromeSpec.EMPTY);
    }

    static Page layoutIn(Rect sheet, BookShell.PaddingSpec padding, boolean hasIcon, boolean hasViewer,
                         String chapterTitle, String title, String subtitle, String backLabel,
                         List<PageDoc.Block> blocks, int questStripHeight,
                         List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                         List<GuideClientView.Problem> problems, String flavor, String flavorBy,
                         boolean showHeader, BookShell.ChromeSpec chrome) {
        return layoutIn(sheet, padding, hasIcon, hasViewer, chapterTitle, title, subtitle, backLabel, blocks,
                questStripHeight, next, requires, measurer, hasPonder, problems, flavor, flavorBy, showHeader,
                chrome, false, 0);
    }

    static Page layoutIn(Rect sheet, BookShell.PaddingSpec padding, boolean hasIcon, boolean hasViewer,
                         String chapterTitle, String title, String subtitle, String backLabel,
                         List<PageDoc.Block> blocks, int questStripHeight,
                         List<Related> next, List<Related> requires, Measurer measurer, boolean hasPonder,
                         List<GuideClientView.Problem> problems, String flavor, String flavorBy,
                         boolean showHeader, BookShell.ChromeSpec chrome, boolean hasLibrary, int goalHeight) {
        BookShell.ChromeSpec chromeSpec = chrome == null ? BookShell.ChromeSpec.EMPTY : chrome;
        BookShell.PaddingSpec pad = padding == null ? BookShell.PaddingSpec.EMPTY : padding;
        int pageX = sheet.x();
        int pageY = sheet.y();
        int pageW = Math.max(1, sheet.w());
        int pageH = Math.max(1, sheet.h());
        boolean tall = pageH >= TALL_SHEET_H;
        int padX = pad.left() != null ? pad.left() : 14;
        int padRight = pad.right() != null ? pad.right() : 14;
        int padTop = pad.top() != null ? pad.top() : (tall ? 14 : 10);
        int contentX = pageX + padX;
        int contentW = Math.max(1, Math.min(pageW - padX - padRight, pageW));
        int scrollbarX = pageX + pageW - 6;

        int contentBottom = pageY + pageH - (pad.bottom() != null ? pad.bottom() : (tall ? 14 : 10));

        int utilY = pageY + padTop;
        int right = contentX + contentW;
        int backW = Math.min(Math.max(24, measurer.width(backLabel, 1f) + 16), contentW);
        Rect back = new Rect(right - backW, utilY, backW, UTIL_H);
        // The right-hand buttons chain leftwards from back. On a narrow sheet the chain would cross the
        // column's left edge, so the lowest-priority buttons drop first (settings, then tree, ponder, uses,
        // recipe); back never drops, and at any width that fits the chain nothing moves.
        boolean viewerOn = chromeSpec.viewerButtons() == null || chromeSpec.viewerButtons();
        boolean showUses = viewerOn && hasViewer && hasIcon;
        boolean showRecipe = viewerOn && hasViewer && hasIcon;
        boolean showPonder = viewerOn && hasPonder;
        boolean showSettings = chromeSpec.settingsButton() == null || chromeSpec.settingsButton();
        boolean showTree = chromeSpec.treeButton() == null || chromeSpec.treeButton();
        boolean showLibrary = hasLibrary && (chromeSpec.libraryButton() == null || chromeSpec.libraryButton());
        Rect uses = null;
        Rect recipe = null;
        Rect ponder = null;
        Rect settings = null;
        Rect tree = null;
        Rect library = null;
        int leftmost = back.x;
        while (true) {
            uses = null;
            recipe = null;
            ponder = null;
            settings = null;
            tree = null;
            library = null;
            int cursor = back.x;
            if (showUses) {
                cursor -= 4 + BTN;
                uses = new Rect(cursor, utilY, BTN, UTIL_H);
            }
            if (showRecipe) {
                cursor -= 4 + BTN;
                recipe = new Rect(cursor, utilY, BTN, UTIL_H);
            }
            if (showPonder) {
                cursor -= 4 + BTN;
                ponder = new Rect(cursor, utilY, BTN, UTIL_H);
            }
            if (showSettings) {
                cursor -= 4 + BTN;
                settings = new Rect(cursor, utilY, BTN, UTIL_H);
            }
            if (showTree) {
                cursor -= 4 + BTN;
                tree = new Rect(cursor, utilY, BTN, UTIL_H);
            }
            if (showLibrary) {
                cursor -= 4 + BTN;
                library = new Rect(cursor, utilY, BTN, UTIL_H);
            }
            leftmost = cursor;
            if (leftmost >= contentX) {
                break;
            }
            if (showSettings) {
                showSettings = false;
            } else if (showTree) {
                showTree = false;
            } else if (showPonder) {
                showPonder = false;
            } else if (showUses) {
                showUses = false;
            } else if (showRecipe) {
                showRecipe = false;
            } else if (showLibrary) {
                showLibrary = false;
            } else {
                break;
            }
        }
        int leftOfButtons = leftmost - 8;
        int crumbRoom = Math.max(0, leftOfButtons - contentX - 8);
        boolean breadcrumbOn = chromeSpec.breadcrumb() == null || chromeSpec.breadcrumb();
        int crumbW = !breadcrumbOn || chapterTitle == null || chapterTitle.isBlank() ? 0
                : Math.min(crumbRoom, measurer.width(chapterTitle, 1f));
        Rect breadcrumb = new Rect(contentX, utilY, crumbW, UTIL_H);

        int heroY = utilY + 18;
        int titleX = contentX + (hasIcon ? HERO_ICON + HERO_GAP : 0);
        int titleW = Math.max(60, contentX + contentW - titleX);
        String head = title == null ? "" : title;
        String sub = subtitle == null ? "" : subtitle;
        List<String> wrappedTitle = measurer.wrap("§l" + head, titleW, titleW, TITLE_SCALE);
        int titleLines = Math.max(1, Math.min(2, wrappedTitle.size()));
        boolean showSubtitle = !sub.isBlank();
        int contentTop = 0;
        int dividerY = 0;
        int titleH = 0;
        int subtitleH = 0;
        int subtitleY = 0;
        int heroBottom;
        int titleY = heroY;
        for (int attempt = 0; attempt < 4; attempt++) {
            // two title lines are the widest the header may grow; a short screen drops to one and then the
            // subtitle before the body would be squeezed to nothing
            float ts = TITLE_SCALE;
            int lineH = measurer.lineHeight(ts);
            int advance = lineH + 2;
            titleH = (titleLines - 1) * advance + lineH;
            subtitleH = 0;
            if (showSubtitle) {
                int sh = measurer.lineHeight(1f);
                List<String> sl = measurer.wrap(sub, titleW, titleW, 1f);
                int sn = Math.max(1, Math.min(2, sl.size()));
                subtitleH = (sn - 1) * (sh + 2) + sh;
            }
            int textStackH = titleH + (showSubtitle ? 3 + subtitleH : 0);
            int heroH = Math.max(hasIcon ? HERO_ICON : 0, textStackH);
            titleY = heroY + (heroH - textStackH) / 2;
            subtitleY = titleY + titleH + 3;
            heroBottom = heroY + heroH;
            dividerY = heroBottom + DIVIDER_GAP;
            contentTop = dividerY;
            if (contentBottom > contentTop + 40 || (!showSubtitle && titleLines == 1)) {
                break;
            }
            if (titleLines > 1) {
                titleLines--;
            } else {
                showSubtitle = false;
            }
        }
        if (contentBottom <= contentTop + 40) {
            // last resort for a screen no bigger than the header: keep the body one line tall
            contentTop = Math.max(pageY + padTop, contentBottom - 41);
            dividerY = Math.min(dividerY, contentTop);
        }

        int heroH = Math.max(hasIcon ? HERO_ICON : 0, titleH + (showSubtitle ? 3 + subtitleH : 0));
        Rect heroIcon = hasIcon ? new Rect(contentX, heroY + (heroH - HERO_ICON) / 2, HERO_ICON, HERO_ICON) : null;
        if (!showHeader) {
            // no header band: the body starts where the header would have, so a book can open straight on its text
            contentTop = pageY + padTop;
            dividerY = contentTop;
            titleY = contentTop;
            heroY = contentTop;
        }
        Header header = new Header(breadcrumb, recipe, uses, back, heroIcon,
                titleX, titleY, titleW, showHeader ? titleH : 0, TITLE_SCALE,
                titleX, showHeader && showSubtitle ? subtitleY : 0, titleW, showHeader && showSubtitle ? subtitleH : 0,
                dividerY, ponder, tree, settings, library);

        int y = contentTop;
        ProblemCard problemCard = null;
        if (problems != null && !problems.isEmpty()) {
            y += 8;
            problemCard = layoutProblemCard(problems, contentX, y, contentW, measurer);
            y = problemCard.y() + problemCard.h() + 10;
        }
        Rect goalRect = null;
        if (goalHeight > 0) {
            if (problemCard == null) {
                y += DIVIDER_GAP;
            }
            goalRect = new Rect(contentX, y, contentW, goalHeight);
            y += goalHeight + DIVIDER_GAP;
        }
        Rect strip = null;
        if (questStripHeight > 0) {
            strip = new Rect(contentX, y, contentW, questStripHeight);
            y += questStripHeight + STRIP_GAP;
        } else if (problemCard == null && goalRect == null) {
            // pure reading pages keep breathing room between the header band and the first paragraph
            y += DIVIDER_GAP;
        }
        blocks = expandConditionals(blocks, measurer);
        List<Placed> placed = new ArrayList<>(blocks.size());
        List<PageDoc.TocEntry> tocEntries = PageDoc.tocEntries(blocks);
        boolean first = true;
        for (PageDoc.Block block : blocks) {
            switch (block) {
                case PageDoc.Heading h -> {
                    y += first ? 0 : (h.level() <= 2 ? 14 : 12);
                    float scale = h.level() >= 3 ? 1f : 1.25f;
                    List<Line> lines = flow(h.tokens(), contentX, contentW, scale, y, 2, measurer);
                    int blockH = heightOf(lines, y);
                    placed.add(new PlacedHeading(h.level(), contentX, y, contentW, blockH, lines));
                    y += blockH + (h.level() <= 2 ? 5 : 4);
                }
                case PageDoc.Paragraph p -> {
                    y += first ? 0 : (p.paragraphBreak() ? 10 : 4);
                    List<Line> lines = flow(p.tokens(), contentX, contentW, 1f, y, 4, measurer);
                    int blockH = heightOf(lines, y);
                    placed.add(new PlacedParagraph(contentX, y, contentW, blockH, lines));
                    y += blockH;
                }
                case PageDoc.Bullet b -> {
                    y += first ? 0 : 4;
                    int textX = contentX + 10;
                    List<Line> lines = flow(b.tokens(), textX, Math.max(40, contentW - 10), 1f, y, 4, measurer);
                    int blockH = heightOf(lines, y);
                    int lineH = measurer.lineHeight(1f);
                    int dotY = y + Math.max(0, lineH / 2 - 1);
                    placed.add(new PlacedBullet(textX, y, contentW - 10, blockH, contentX + 3, dotY, lines));
                    y += blockH;
                }
                case PageDoc.Callout c -> {
                    y += first ? 0 : 12;
                    int leftInset = c.warning() ? 22 : 8;
                    int rightPad = 8;
                    int textX = contentX + leftInset;
                    int textW = Math.max(40, contentW - leftInset - rightPad);
                    int lineH = measurer.lineHeight(1f);
                    int advance = lineH + 4;
                    int cursor = y + 8;
                    List<List<FtbText.Token>> source = c.lines();
                    List<Line> lines = new ArrayList<>();
                    for (int i = 0; i < source.size(); i++) {
                        List<Line> one = flow(source.get(i), textX, textW, 1f, cursor, 4, measurer);
                        lines.addAll(one);
                        cursor = i + 1 < source.size()
                                ? (one.isEmpty() ? cursor + advance : one.get(one.size() - 1).y() + advance)
                                : cursor;
                    }
                    int textH = heightOf(lines, y + 8);
                    int blockH = Math.max(lineH, textH) + 16;
                    placed.add(new PlacedCallout(c.warning(), contentX, y, contentW, blockH, textX, contentX, lines));
                    y += blockH + 2;
                }
                case PageDoc.Rule ignored -> {
                    y += first ? 0 : 10;
                    placed.add(new PlacedRule(contentX, y, contentW, 1));
                    y += 1 + 10;
                }
                case PageDoc.Scene s -> {
                    int h = measurer.sceneHeight(s.target(), contentW);
                    if (h <= 0) {
                        continue;
                    }
                    int ctrlH = Math.max(0, measurer.sceneControlsHeight(s.target()));
                    int frameH = ctrlH > 0 ? Math.max(1, h - ctrlH) : h;
                    y += first ? 0 : SCENE_GAP;
                    placed.add(new PlacedScene(s.target(), contentX, y, contentW, h, frameH, ctrlH > 0));
                    y += h + SCENE_GAP;
                }
                case PageDoc.Image img -> {
                    y += first ? 0 : SCENE_GAP;
                    PlacedImage image = layoutImageAt(img, contentX, y, contentW, measurer, 1f);
                    if (image.h() <= 0) {
                        continue;
                    }
                    placed.add(image);
                    y += image.h() + SCENE_GAP;
                }
                case PageDoc.Spotlight s -> {
                    y += first ? 0 : SCENE_GAP;
                    PlacedSpotlight spot = layoutSpotlightAt(s, contentX, y, contentW, measurer, 1f);
                    placed.add(spot);
                    y += spot.h() + SCENE_GAP;
                }
                case PageDoc.EntityView e -> {
                    y += first ? 0 : SCENE_GAP;
                    PlacedEntityView view = layoutEntityViewAt(e, contentX, y, contentW, measurer, 1f);
                    placed.add(view);
                    y += view.h() + SCENE_GAP;
                }
                case PageDoc.ModelView mv -> {
                    y += first ? 0 : SCENE_GAP;
                    PlacedModelView view = layoutModelViewAt(mv, contentX, y, contentW, measurer, 1f);
                    placed.add(view);
                    y += view.h() + SCENE_GAP;
                }
                case PageDoc.Drops dr -> {
                    if (dr.entries().isEmpty()) {
                        continue;
                    }
                    y += first ? 0 : SCENE_GAP;
                    PlacedDrops drops = layoutDropsAt(dr, contentX, y, contentW, measurer, 1f);
                    placed.add(drops);
                    y += drops.h() + SCENE_GAP;
                }
                case PageDoc.Stamp st -> {
                    if (st.texture().isBlank()) {
                        continue;
                    }
                    y += first ? 0 : 4;
                    PlacedStamp stamp = layoutStampAt(st, contentX, y, contentW);
                    placed.add(stamp);
                    y += stamp.h() + 4;
                }
                case PageDoc.ItemGrid g -> {
                    if (g.items().isEmpty()) {
                        continue;
                    }
                    y += first ? 0 : SCENE_GAP;
                    PlacedItemGrid grid = layoutItemGridAt(g, contentX, y, contentW, measurer, 1f);
                    placed.add(grid);
                    y += grid.h() + SCENE_GAP;
                }
                case PageDoc.Row r -> {
                    y += first ? 0 : 8;
                    PlacedRow row = layoutRow(r, contentX, y, contentW, measurer, 1f, tocEntries);
                    placed.add(row);
                    y += row.h() + 8;
                }
                case PageDoc.Card c -> {
                    PlacedCard card = layoutCard(c, contentX, y + (first ? 0 : 6), contentW, measurer, 1f,
                            tocEntries);
                    if (card.h() <= 0) {
                        continue;
                    }
                    placed.add(card);
                    y = card.y() + card.h() + 2;
                }
                case PageDoc.RecipeRow r -> {
                    EmbedLayout natural = measurer.embedLayout(r.target());
                    if (natural.w() <= 0 || natural.h() <= 0 || natural.count() <= 0) {
                        continue;
                    }
                    float scale = embedScale(natural.w(), contentW);
                    int drawnW = Math.max(1, Math.round(natural.w() * scale));
                    int drawnH = Math.max(1, Math.round(natural.h() * scale));
                    y += first ? 0 : SCENE_GAP;
                    Rect[] pager = embedPagerButtons(contentX, y + drawnH, contentW, natural.count(),
                            measurer, 1f);
                    int blockH = drawnH + (natural.count() >= 2 ? EMBED_PAGER_H : 0);
                    placed.add(new PlacedRecipeEmbed(r.target(), contentX, y, contentW, blockH,
                            contentX + (contentW - drawnW) / 2, scale, natural.count(), pager[0], pager[1]));
                    y += blockH + SCENE_GAP;
                }
                case PageDoc.PartRow p -> {
                    int h = measurer.partHeight(p.target(), p.args(), contentW);
                    if (h <= 0) {
                        continue;
                    }
                    y += first ? 0 : SCENE_GAP;
                    placed.add(new PlacedPart(p.target(), p.args(), contentX, y, contentW, h));
                    y += h + SCENE_GAP;
                }
                case PageDoc.Flavor f -> {
                    y += first ? 0 : 12;
                    int lineH = measurer.lineHeight(1f);
                    int advance = lineH + 4;
                    int ruleW = Math.min(48, Math.max(20, contentW / 3));
                    int ruleX = contentX + (contentW - ruleW) / 2;
                    int topRuleY = y;
                    int inset = Math.min(10, contentW / 12);
                    int textX = contentX + inset;
                    int textW = Math.max(40, contentW - 2 * inset);
                    int cursor = y + 10;
                    List<Line> flavorLines = new ArrayList<>();
                    for (int i = 0; i < f.lines().size(); i++) {
                        List<Line> one = flow(f.lines().get(i), textX, textW, 1f, cursor, 4, measurer);
                        flavorLines.addAll(one);
                        if (i + 1 < f.lines().size()) {
                            cursor = one.isEmpty() ? cursor + advance : one.get(one.size() - 1).y() + advance;
                        }
                    }
                    if (flavorLines.size() <= 2) {
                        flavorLines = centeredLines(flavorLines, textX, textW);
                    }
                    int textBottom = y + 10 + heightOf(flavorLines, y + 10);
                    List<Line> attributionLines = List.of();
                    int bottomRuleY;
                    int blockBottom;
                    if (f.attribution() != null) {
                        int attrY = (flavorLines.isEmpty() ? cursor : textBottom) + 5;
                        attributionLines = rightAlignedLines(
                                flow(signedAttribution(f.attribution()), textX, textW, 1f, attrY, 4, measurer),
                                textX, textW);
                        int attrBottom = attributionLines.isEmpty() ? attrY : attrY + heightOf(attributionLines, attrY);
                        bottomRuleY = attrBottom + 8;
                        blockBottom = bottomRuleY + 1;
                    } else {
                        bottomRuleY = textBottom + 8;
                        blockBottom = bottomRuleY + 1;
                    }
                    int blockH = blockBottom - y;
                    placed.add(new PlacedFlavor(contentX, y, contentW, blockH,
                            List.copyOf(flavorLines), List.copyOf(attributionLines), ruleX, ruleW, topRuleY,
                            bottomRuleY));
                    y += blockH + 2;
                }
                case PageDoc.Table t -> {
                    y += first ? 0 : 8;
                    PlacedTable table = layoutTable(t, contentX, y, contentW, measurer, 1f);
                    placed.add(table);
                    y += table.h();
                }
                case PageDoc.Toc ignored -> {
                    y += first ? 0 : 8;
                    PlacedToc toc = layoutToc(tocEntries, contentX, y, contentW, measurer, 1f);
                    placed.add(toc);
                    y += toc.h();
                }
                case PageDoc.SubPages s -> {
                    y += first ? 0 : 8;
                    PlacedSubPages subpages = layoutSubPages(measurer.subPages(s.chapterId()),
                            contentX, y, contentW, measurer, 1f);
                    placed.add(subpages);
                    y += subpages.h();
                }
                case PageDoc.QuestCard q -> {
                    int h = measurer.questCardHeight(q.target(), q.title(), contentW);
                    if (h <= 0) {
                        continue;
                    }
                    y += first ? 0 : SCENE_GAP;
                    placed.add(new PlacedQuestCard(q.target(), q.title(), contentX, y, contentW, h));
                    y += h + SCENE_GAP;
                }
                case PageDoc.ActionButton b -> {
                    boolean done = measurer.buttonDone(b.eventId(), b.when());
                    String shown = done && !b.doneLabel().isEmpty() ? b.doneLabel() : b.label();
                    int bw = buttonWidth(shown, contentW, measurer);
                    y += first ? 0 : 6;
                    placed.add(new PlacedActionButton(b.eventId(), b.label(), b.doneLabel(), b.when(), done,
                            contentX, y, bw, BUTTON_H));
                    y += BUTTON_H + 6;
                }
                case PageDoc.Conditional ignored -> {
                    // resolved at the entry by expandConditionals; nothing lands here
                }
                case PageDoc.PageType ignored -> {
                    // the whole-page declaration: it takes no row in the body
                }
                case PageDoc.PageBreak ignored -> {
                    if (!first) {
                        y += 8;
                    }
                }
                case PageDoc.SpreadSplit spread -> {
                    List<List<PageDoc.Block>> cols = new ArrayList<>(2);
                    if (!spread.leftBlocks().isEmpty()) {
                        cols.add(spread.leftBlocks());
                    }
                    if (!spread.rightBlocks().isEmpty()) {
                        cols.add(spread.rightBlocks());
                    }
                    if (!cols.isEmpty()) {
                        y += first ? 0 : 8;
                        PlacedRow row = layoutRow(new PageDoc.Row(cols, List.of(1, 1)), contentX, y, contentW,
                                measurer, 1f, tocEntries);
                        placed.add(row);
                        y += row.h() + 8;
                    }
                }
            }
            first = false;
        }

        FlavorSection flavorSection = null;
        if (flavor != null && !flavor.isBlank()) {
            y += blocks.isEmpty() ? 8 : 16;
            int ruleW = Math.min(56, Math.max(24, contentW / 3));
            int ruleX = contentX + (contentW - ruleW) / 2;
            int ruleY = y;
            y += 10;
            int inset = Math.min(10, contentW / 12);
            int textX = contentX + inset;
            int textW = Math.max(40, contentW - 2 * inset);
            List<String> flavorLines = new ArrayList<>();
            for (String paragraph : flavor.strip().split("\\r?\\n")) {
                if (paragraph.isBlank()) {
                    flavorLines.add("");
                } else {
                    flavorLines.addAll(measurer.wrap(paragraph.strip(), textW, textW, 1f));
                }
            }
            boolean centered = flavorLines.size() <= 2;
            int textY = y;
            int lineH = measurer.lineHeight(1f);
            int advance = lineH + 4;
            int textH = flavorLines.isEmpty() ? 0 : (flavorLines.size() - 1) * advance + lineH;
            y = textY + textH;
            List<String> attributionLines = List.of();
            int attrY = 0;
            if (flavorBy != null && !flavorBy.isBlank()) {
                attributionLines = measurer.wrap("— " + flavorBy.strip(), textW, textW, 1f);
                attrY = y + 5;
                int attrH = attributionLines.isEmpty() ? 0 : (attributionLines.size() - 1) * advance + lineH;
                y = attrY + attrH;
            }
            flavorSection = new FlavorSection(ruleX, ruleY, ruleW, List.copyOf(flavorLines), textX, textY, textW,
                    centered, List.copyOf(attributionLines), attrY);
        }

        Footer footer = null;
        if (!next.isEmpty() || !requires.isEmpty()) {
            y += 18;
            int divider = y;
            y += 1;
            int nextLabel = 0;
            List<Pill> nextPills = List.of();
            if (!next.isEmpty()) {
                y += 8;
                nextLabel = y;
                y += 12;
                PillResult result = pills(next, contentX, contentW, y, measurer);
                nextPills = result.pills();
                y = result.bottom();
            }
            int requiresLabel = 0;
            List<Pill> requiresPills = List.of();
            if (!requires.isEmpty()) {
                y += 10;
                requiresLabel = y;
                y += 12;
                PillResult result = pills(requires, contentX, contentW, y, measurer);
                requiresPills = result.pills();
                y = result.bottom();
            }
            footer = new Footer(divider, nextLabel, nextPills, requiresLabel, requiresPills, y);
        }

        int totalHeight = Math.max(0, y - contentTop);
        int maxScroll = Math.max(0, totalHeight - (contentBottom - contentTop));
        return new Page(sheet, padX, padTop, contentX, contentW, contentTop, contentBottom, scrollbarX,
                strip, header, List.copyOf(placed), flavorSection, footer, totalHeight, maxScroll, problemCard, goalRect);
    }

    /**
     * A page's problems sit at the top of the body: a warn mark, the cause in the severity's colour, and the file and
     * path it came from under it. The block is as tall as those wrapped lines plus the same 9px the callouts use.
     */
    private static ProblemCard layoutProblemCard(List<GuideClientView.Problem> problems, int x, int y, int w,
                                                 Measurer measurer) {
        int textX = x + 16;
        int textW = Math.max(40, w - 16);
        int lineH = measurer.lineHeight(1f);
        int advance = lineH + 2;
        List<ProblemLine> lines = new ArrayList<>();
        int cursor = y + 9;
        boolean first = true;
        for (GuideClientView.Problem problem : problems) {
            if (problem == null) {
                continue;
            }
            if (!first) {
                cursor += 6;
            }
            first = false;
            String message = problem.message() == null ? "" : problem.message();
            for (String text : measurer.wrap(message, textW, textW, 1f)) {
                lines.add(new ProblemLine(text, problem.isError(), false, textX, cursor,
                        measurer.width(text, 1f), lineH));
                cursor += advance;
            }
            String source = source(problem);
            if (!source.isBlank()) {
                for (String text : measurer.wrap(source, textW, textW, 1f)) {
                    lines.add(new ProblemLine(text, problem.isError(), true, textX, cursor,
                            measurer.width(text, 1f), lineH));
                    cursor += advance;
                }
            }
        }
        int textBottom = lines.isEmpty() ? y + 9 : lines.get(lines.size() - 1).y() + lineH;
        int h = Math.max(lineH, textBottom - (y + 9)) + 18;
        return new ProblemCard(x, y, w, h, List.copyOf(lines));
    }

    private static String source(GuideClientView.Problem problem) {
        String file = problem.file() == null ? "" : problem.file();
        String path = problem.path() == null ? "" : problem.path();
        if (file.isBlank()) {
            return path;
        }
        return path.isBlank() ? file : file + "  " + path;
    }

    private record PillResult(List<Pill> pills, int bottom) {
    }

    /** Lays the related pills out in rows, wrapping at the content edge; returns the y under the last row. */
    private static PillResult pills(List<Related> items, int x, int width, int y, Measurer measurer) {
        List<Pill> out = new ArrayList<>(items.size());
        int cx = x;
        int cy = y;
        int lastBottom = y;
        for (Related item : items) {
            int titleW = Math.max(10, measurer.width(item.title(), 1f));
            int statusW = item.badged() ? 4 + PILL_STATUS : 0;
            int w = PILL_PAD + PILL_ICON + 4 + titleW + statusW + 4 + PILL_CHEVRON + PILL_PAD;
            w = Math.min(width, w);
            if (cx > x && cx + w > x + width) {
                cx = x;
                cy += PILL_H + 4;
            }
            out.add(new Pill(item.key(), item.title(), cx, cy, w, PILL_H));
            cx += w + 4;
            lastBottom = cy + PILL_H;
        }
        return new PillResult(List.copyOf(out), lastBottom);
    }

    /** The signature tokens with their dash: the parser strips the author's marker, the layout puts it back. */
    private static List<FtbText.Token> signedAttribution(List<FtbText.Token> attribution) {
        if (attribution.isEmpty()) {
            return attribution;
        }
        FtbText.Token first = attribution.get(0);
        List<FtbText.Token> out = new ArrayList<>(attribution.size() + 1);
        if (first.kind() == FtbText.Token.Kind.TEXT) {
            String text = first.text().startsWith("—") ? first.text() : "— " + first.text();
            out.add(new FtbText.Token(first.kind(), text, first.target(), first.width(), first.height(),
                    first.count(), first.args()));
            out.addAll(attribution.subList(1, attribution.size()));
        } else {
            out.add(FtbText.Token.text("— "));
            out.addAll(attribution);
        }
        return out;
    }

    /** Each line shifted so its drawn pieces sit in the middle of {@code [textX, textX + textW]}. */
    private static List<Line> centeredLines(List<Line> lines, int textX, int textW) {
        return shiftedLines(lines, textX, textW, true);
    }

    /** Each line shifted so its drawn pieces end at the right edge of {@code [textX, textX + textW]}. */
    private static List<Line> rightAlignedLines(List<Line> lines, int textX, int textW) {
        return shiftedLines(lines, textX, textW, false);
    }

    private static List<Line> shiftedLines(List<Line> lines, int textX, int textW, boolean centered) {
        List<Line> out = new ArrayList<>(lines.size());
        for (Line line : lines) {
            if (line.pieces().isEmpty()) {
                out.add(line);
                continue;
            }
            int start = Integer.MAX_VALUE;
            int end = Integer.MIN_VALUE;
            for (Piece piece : line.pieces()) {
                start = Math.min(start, piece.x());
                end = Math.max(end, piece.x() + piece.w());
            }
            int shift = centered
                    ? textX + (textW - (end - start)) / 2 - start
                    : textX + textW - end;
            if (shift == 0) {
                out.add(line);
                continue;
            }
            List<Piece> pieces = new ArrayList<>(line.pieces().size());
            for (Piece piece : line.pieces()) {
                pieces.add(new Piece(piece.token(), piece.text(), piece.x() + shift, piece.y(), piece.w(),
                        piece.h(), piece.icon(), piece.tipIcon()));
            }
            out.add(new Line(line.y(), line.h(), List.copyOf(pieces)));
        }
        return out;
    }

    /** The narrowest a table column ever gets, padding included. */
    static final int TABLE_MIN_COL_W = 24;
    /** Clean horizontal breathing gap between lightweight borderless table columns (zero vertical dividers). */
    static final int TABLE_COL_GAP = 6;
    private static final int TABLE_PAD_X = 4;
    private static final int TABLE_PAD_Y = 2;
    private static final int TABLE_ROW_GAP = 2;

    /**
     * Lays a table out at ({@code originX}, {@code originY}) within {@code availW}: column widths fitted to the
     * room (never below {@link #TABLE_MIN_COL_W} unless the room itself is narrower), every cell wrapped in its
     * column and lined up by the separator row, rows stacked with a small gap. All coordinates are absolute.
     */
    static PlacedTable layoutTable(PageDoc.Table table, int originX, int originY, int availW,
                                   Measurer measurer, float scale) {
        int cols = table.headers().size();
        if (cols == 0) {
            return new PlacedTable(originX, originY, 0, 0, List.of(), List.of(), table.aligns());
        }
        int colGapTotal = Math.max(0, cols - 1) * TABLE_COL_GAP;
        int colBudget = Math.max(cols, availW - colGapTotal);
        List<Integer> colWidths = tableColumnWidths(table, colBudget, measurer, scale);
        int totalW = 0;
        for (int w : colWidths) {
            totalW += w;
        }
        totalW += colGapTotal;
        int lineH = measurer.lineHeight(scale);
        List<TableRow> placed = new ArrayList<>();
        int cursor = originY;
        for (int r = -1; r < table.rows().size(); r++) {
            boolean header = r < 0;
            List<List<FtbText.Token>> cells = header ? table.headers() : table.rows().get(r);
            int rowY = cursor;
            int textY = rowY + TABLE_PAD_Y;
            List<TableCell> laid = new ArrayList<>(cols);
            int cellH = 0;
            int cellX = originX;
            for (int c = 0; c < cols; c++) {
                int colW = colWidths.get(c);
                int textW = Math.max(8, colW - 2 * TABLE_PAD_X);
                List<FtbText.Token> tokens = c < cells.size() ? cells.get(c) : List.of();
                List<Line> lines = flow(tokens, cellX + TABLE_PAD_X, textW, scale, textY, 2, measurer);
                PageDoc.Align align = c < table.aligns().size() ? table.aligns().get(c) : PageDoc.Align.LEFT;
                if (align == PageDoc.Align.CENTER) {
                    lines = centeredLines(lines, cellX + TABLE_PAD_X, textW);
                } else if (align == PageDoc.Align.RIGHT) {
                    lines = rightAlignedLines(lines, cellX + TABLE_PAD_X, textW);
                }
                cellH = Math.max(cellH, heightOf(lines, textY));
                laid.add(new TableCell(cellX, colW, List.copyOf(lines)));
                cellX += colW + TABLE_COL_GAP;
            }
            int rowH = Math.max(lineH, cellH) + 2 * TABLE_PAD_Y;
            placed.add(new TableRow(header, rowY, rowH, List.copyOf(laid)));
            cursor = rowY + rowH + TABLE_ROW_GAP;
        }
        int h = placed.isEmpty() ? 0 : cursor - TABLE_ROW_GAP - originY;
        return new PlacedTable(originX, originY, totalW, h, colWidths, List.copyOf(placed), table.aligns());
    }

    /** Column widths for a table: each column's widest cell, scaled to fill the room, floored at the minimum. */
    static List<Integer> tableColumnWidths(PageDoc.Table table, int availW, Measurer measurer, float scale) {
        int cols = table.headers().size();
        int[] natural = new int[cols];
        for (int c = 0; c < cols; c++) {
            int best = TABLE_MIN_COL_W;
            best = Math.max(best, naturalCellWidth(table.headers().get(c), measurer, scale));
            for (List<List<FtbText.Token>> row : table.rows()) {
                if (c < row.size()) {
                    best = Math.max(best, naturalCellWidth(row.get(c), measurer, scale));
                }
            }
            natural[c] = best;
        }
        int[] widths = new int[cols];
        if (availW < cols * TABLE_MIN_COL_W) {
            int each = Math.max(1, availW / cols);
            java.util.Arrays.fill(widths, each);
            widths[cols - 1] += availW - each * cols;
        } else {
            int sum = 0;
            for (int n : natural) {
                sum += n;
            }
            if (sum <= availW) {
                int total = 0;
                int widest = 0;
                for (int c = 0; c < cols; c++) {
                    widths[c] = natural[c] + (int) ((long) (availW - sum) * natural[c] / sum);
                    total += widths[c];
                    if (widths[c] > widths[widest]) {
                        widest = c;
                    }
                }
                widths[widest] += availW - total;
            } else {
                int fairShare = availW / cols;
                boolean[] shortCol = new boolean[cols];
                int fixedSum = 0;
                int unlocked = 0;
                int weight = 0;
                for (int c = 0; c < cols; c++) {
                    shortCol[c] = natural[c] <= fairShare;
                    if (shortCol[c]) {
                        fixedSum += natural[c];
                    } else {
                        unlocked++;
                        weight += Math.min(natural[c], availW);
                    }
                }
                int remaining = availW - fixedSum;
                if (unlocked == 0 || remaining < unlocked * TABLE_MIN_COL_W) {
                    java.util.Arrays.fill(shortCol, false);
                    fixedSum = 0;
                    unlocked = cols;
                    weight = 0;
                    for (int c = 0; c < cols; c++) {
                        weight += Math.min(natural[c], availW);
                    }
                    remaining = availW;
                }
                int total = 0;
                int widest = 0;
                for (int c = 0; c < cols; c++) {
                    if (shortCol[c]) {
                        widths[c] = natural[c];
                    } else {
                        widths[c] = Math.max(TABLE_MIN_COL_W,
                                (int) ((long) remaining * Math.min(natural[c], availW) / Math.max(1, weight)));
                    }
                    total += widths[c];
                    if (widths[c] > widths[widest]) {
                        widest = c;
                    }
                }
                int diff = availW - total;
                if (diff > 0) {
                    widths[widest] += diff;
                }
                while (diff < 0) {
                    int pick = -1;
                    for (int c = 0; c < cols; c++) {
                        if (widths[c] > TABLE_MIN_COL_W && (pick < 0 || widths[c] > widths[pick])) {
                            pick = c;
                        }
                    }
                    if (pick < 0) {
                        break;
                    }
                    widths[pick]--;
                    diff++;
                }
            }
        }
        List<Integer> out = new ArrayList<>(cols);
        for (int w : widths) {
            out.add(w);
        }
        return List.copyOf(out);
    }

    /** How wide a cell wants to be on one line, padding included. */
    private static int naturalCellWidth(List<FtbText.Token> cell, Measurer measurer, float scale) {
        int w = 2 * TABLE_PAD_X;
        for (FtbText.Token token : cell) {
            switch (token.kind()) {
                case TEXT, MARK, UNDERLINE -> w += measurer.width(token.text(), scale);
                case BADGE -> {
                    boolean bold = "accent".equals(token.badgeTone());
                    String text = bold ? "§l" + token.text() : token.text();
                    w += measurer.width(text, scale) + 10;
                }
                case ITEM -> {
                    if (token.hasItemBadge()) {
                        boolean bold = "accent".equals(token.itemBadgeTone());
                        String label = itemLabel(token, measurer);
                        w += 21 + measurer.width(bold ? "§l" + label : label, scale) + 2;
                    } else {
                        w += token.hasItemLabel()
                                ? 14 + measurer.width(itemLabel(token, measurer), scale) : 14;
                    }
                }
                case ITEM_NAME -> w += measurer.width(itemLabel(token, measurer), scale);
                case ENTITY -> w += 14;
                case KEYBIND -> w += measurer.width(measurer.keybindText(token.target()), scale) + 8;
                case TOOLTIP -> w += measurer.width(token.text(), scale)
                        + (token.tooltipIcon().isEmpty() ? 0 : tipIconSize(scale) + TIP_ICON_GAP);
                case COMMAND -> w += measurer.width(token.text(), scale);
                case QUEST, RECIPE, OPEN_URL -> {
                    String label = token.text() == null || token.text().isBlank()
                            ? measurer.display(token) : token.text();
                    w += measurer.width(label == null ? "" : label, scale);
                }
                default -> {
                }
            }
        }
        return w;
    }

    /** The rows of a {@code {toc}} block: one per listed heading, indented by level. */
    static PlacedToc layoutToc(List<PageDoc.TocEntry> entries, int originX, int originY, int availW,
                               Measurer measurer, float scale) {
        List<TocRow> rows = new ArrayList<>(entries.size());
        int lineH = measurer.lineHeight(scale);
        int cursor = originY;
        for (int i = 0; i < entries.size(); i++) {
            PageDoc.TocEntry entry = entries.get(i);
            int indent = Math.max(0, (entry.level() - 1) * 8);
            int textW = Math.max(40, availW - indent);
            List<Line> lines = flow(entry.tokens(), originX + indent, textW, scale, cursor, 2, measurer);
            int h = Math.max(lineH, heightOf(lines, cursor));
            rows.add(new TocRow(i, entry.level(), cursor, h, List.copyOf(lines)));
            cursor += h + 2;
        }
        int h = rows.isEmpty() ? 0 : cursor - 2 - originY;
        return new PlacedToc(originX, originY, availW, h, List.copyOf(rows));
    }

    /** The rows of a {@code {subpages}} block: one fixed-height row per page. */
    static PlacedSubPages layoutSubPages(List<Related> pages, int originX, int originY, int availW,
                                         Measurer measurer, float scale) {
        int rowH = Math.max(14, measurer.lineHeight(scale) + 6);
        List<SubRow> rows = new ArrayList<>(pages.size());
        int cursor = originY;
        for (Related page : pages) {
            rows.add(new SubRow(page.key(), page.title(), cursor, rowH));
            cursor += rowH + 2;
        }
        int h = rows.isEmpty() ? 0 : cursor - 2 - originY;
        return new PlacedSubPages(originX, originY, availW, h, List.copyOf(rows));
    }

    /** Whether a laid-out heading carries any words (the same test a {@code {toc}} lists by). */
    static boolean headingHasWords(PlacedHeading heading) {
        List<FtbText.Token> tokens = new ArrayList<>();
        for (Line line : heading.lines()) {
            for (Piece piece : line.pieces()) {
                if (piece.token() != null) {
                    tokens.add(piece.token());
                } else if (!PageDoc.plainText(List.of(FtbText.Token.text(
                        piece.text() == null ? "" : piece.text()))).isBlank()) {
                    return true;
                }
            }
        }
        return PageDoc.headingListed(tokens);
    }

    /**
     * An image block at {@code x}/{@code y} in {@code availW} of room: the first picture's drawn size (shrunk with
     * its width into the room), the album row under it when several paths were written, then the caption lines.
     */
    static PlacedImage layoutImageAt(PageDoc.Image image, int x, int y, int availW, Measurer measurer, float scale) {
        Size size = measurer.imageSize(image.target(), image.width(), image.height(), availW);
        if (size.w() <= 0 || size.h() <= 0) {
            return new PlacedImage(image.targets(), x, y, availW, 0, x, y, 0, 0,
                    image.caption(), image.border(), image.zoomable(), List.of(), null, null);
        }
        int w = Math.max(1, Math.min(availW, size.w()));
        int h = size.w() > availW ? Math.max(1, Math.round(size.h() * (availW / (float) size.w()))) : size.h();
        int ix = x + Math.max(0, (availW - w) / 2);
        int cursor = y + h;
        Rect prev = null;
        Rect next = null;
        if (image.targets().size() > 1) {
            int btnW = 16;
            int btnH = 14;
            int counterW = measurer.width("1/" + image.targets().size(), scale);
            int totalW = btnW + 4 + counterW + 4 + btnW;
            int px = Math.max(x, ix + Math.max(0, (w - totalW) / 2));
            prev = new Rect(px, cursor, btnW, btnH);
            next = new Rect(px + btnW + 4 + counterW + 4, cursor, btnW, btnH);
            cursor += btnH + 3;
        }
        List<Line> captionLines = List.of();
        if (!image.caption().isBlank()) {
            captionLines = centeredLines(
                    flow(List.of(FtbText.Token.text(image.caption())), x, availW, scale, cursor, 2, measurer),
                    x, availW);
            cursor += heightOf(captionLines, cursor);
        }
        return new PlacedImage(image.targets(), x, y, availW, cursor - y, ix, y, w, h,
                image.caption(), image.border(), image.zoomable(), captionLines, prev, next);
    }

    /**
     * A spotlight at {@code x}/{@code y}: centred title lines (the shown item's name when the token named none),
     * the item frame centred under them (36px at the default scale), then the centred caption lines.
     */
    static PlacedSpotlight layoutSpotlightAt(PageDoc.Spotlight spot, int x, int y, int availW,
                                             Measurer measurer, float scale) {
        int cursor = y;
        String title = spot.title();
        if (title.isBlank() && !spot.items().isEmpty()) {
            String shown = measurer.display(FtbText.Token.item(spot.items().get(0), 1));
            title = shown == null ? "" : shown;
        }
        List<Line> titleLines = List.of();
        if (!title.isBlank()) {
            titleLines = centeredLines(
                    flow(List.of(FtbText.Token.text(title)), x, availW, scale, cursor, 2, measurer), x, availW);
            cursor += heightOf(titleLines, cursor) + 3;
        }
        int itemSize = Math.max(16, Math.min(96, Math.round(32 * spot.scale())));
        int box = Math.max(18, Math.min(availW, itemSize + 4));
        int boxX = x + Math.max(0, (availW - box) / 2);
        int boxY = cursor;
        cursor += box;
        List<Line> captionLines = List.of();
        if (!spot.caption().isBlank()) {
            captionLines = centeredLines(
                    flow(List.of(FtbText.Token.text(spot.caption())), x, availW, scale, cursor + 3, 2, measurer),
                    x, availW);
            cursor = cursor + 3 + heightOf(captionLines, cursor + 3);
        }
        boolean titleRotates = spot.title().isBlank()
                && (spot.items().size() > 1 || spot.items().stream().anyMatch(item -> item.startsWith("#")));
        return new PlacedSpotlight(spot.items(), title, spot.caption(), spot.linkRecipe(),
                x, y, availW, cursor - y, boxX, boxY, box, box, titleLines, captionLines,
                titleRotates);
    }

    /**
     * An entity view at {@code x}/{@code y}: the frame centred in the room (its height the token's clamped height,
     * its width growing with the entity scale but never past the room), the name label row under it always reserved
     * so a name resolved at draw time still has its line.
     */
    static PlacedEntityView layoutEntityViewAt(PageDoc.EntityView view, int x, int y, int availW,
                                               Measurer measurer, float scale) {
        int boxH = Math.max(40, Math.min(220, view.height()));
        int boxW = Math.max(1, Math.min(availW, Math.max(90, Math.round(150 * view.scale()))));
        int boxX = x + Math.max(0, (availW - boxW) / 2);
        int labelY = y + boxH + 3;
        List<Line> nameLines = List.of();
        if (!view.name().isBlank()) {
            nameLines = centeredLines(
                    flow(List.of(FtbText.Token.text(view.name())), boxX, boxW, scale, labelY, 2, measurer),
                    boxX, boxW);
        }
        int h = boxH + 3 + measurer.lineHeight(scale);
        return new PlacedEntityView(view.entityId(), view.scale(), view.offset(), view.rotate(),
                view.defaultRotation(), view.name(), boxH, x, y, availW, h, boxX, y, boxW, boxH, nameLines,
                view.nbt(), view.style(), view.tint());
    }

    /** Layouts a {@code {model_view:...}} 3D stage centred in {@code availW} with optional caption line. */
    static PlacedModelView layoutModelViewAt(PageDoc.ModelView view, int x, int y, int availW,
                                             Measurer measurer, float scale) {
        int boxH = Math.max(44, Math.min(240, view.height()));
        int boxW = Math.max(1, Math.min(availW, Math.max(96, Math.round(148 * Math.min(1.5f, Math.max(0.75f, view.scale()))))));
        int boxX = x + Math.max(0, (availW - boxW) / 2);
        List<Line> nameLines = List.of();
        int h = boxH;
        if (!view.name().isBlank()) {
            int labelY = y + boxH + 3;
            nameLines = centeredLines(
                    flow(List.of(FtbText.Token.text(view.name())), boxX, boxW, scale, labelY, 2, measurer),
                    boxX, boxW);
            if (!nameLines.isEmpty()) {
                Line last = nameLines.get(nameLines.size() - 1);
                h = Math.max(boxH, (last.y() + last.h()) - y);
            }
        }
        return new PlacedModelView(view, x, y, availW, h, boxX, y, boxW, boxH, nameLines);
    }

    /** Layouts a {@code {drops:...}} block as a compact wrapped grid of framed item+chance chips. */
    static PlacedDrops layoutDropsAt(PageDoc.Drops drops, int x, int y, int availW,
                                     Measurer measurer, float scale) {
        boolean hasChance = drops.entries().stream().anyMatch(e -> !e.chance().isEmpty());
        int chipW = hasChance ? 42 : 24;
        int chipH = hasChance ? 35 : 22;
        int gap = 4;
        int cols = Math.max(1, Math.min(drops.entries().size(), (Math.max(chipW, availW) + gap) / (chipW + gap)));
        int rows = (drops.entries().size() + cols - 1) / cols;
        int titleH = drops.title().isEmpty() ? 0 : measurer.lineHeight(scale) + 4;
        int h = titleH + rows * chipH + Math.max(0, rows - 1) * gap;
        return new PlacedDrops(drops.entries(), drops.title(), x, y, availW, h, titleH, cols, chipW, chipH, gap);
    }

    static PlacedStamp layoutStampAt(PageDoc.Stamp stamp, int x, int y, int availW) {
        int size = Math.max(12, Math.min(Math.max(12, availW), stamp.size()));
        int drawX = switch (stamp.align()) {
            case LEFT -> x;
            case CENTER -> x + Math.max(0, (availW - size) / 2);
            case RIGHT -> x + Math.max(0, availW - size);
        };
        return new PlacedStamp(stamp.texture(), x, y, availW, size, drawX, y, size);
    }

    /** The drawn item inside a grid cell at {@code scale}: 16px at 1x, 12 to 48px across the supported range. */
    static int itemGridItemSize(float scale) {
        float clamped = Float.isNaN(scale) || scale <= 0f ? 1.0f : Math.max(0.75f, Math.min(3.0f, scale));
        return Math.max(12, Math.min(48, Math.round(16 * clamped)));
    }

    /** A grid cell at {@code scale}: the item plus its 1px frame, 18px at 1x. */
    static int itemGridCell(float scale) {
        return itemGridItemSize(scale) + 2;
    }

    /** The distance between cell origins at {@code scale}: 20px at 1x. */
    static int itemGridPitch(float scale) {
        float clamped = Float.isNaN(scale) || scale <= 0f ? 1.0f : Math.max(0.75f, Math.min(3.0f, scale));
        return itemGridCell(scale) + Math.max(2, Math.round(2 * clamped));
    }

    /** The columns an item grid actually uses in {@code availW}: the written count, wrapped by the room and the items. */
    static int itemGridCols(PageDoc.ItemGrid grid, int availW) {
        int fit = Math.max(1, availW / itemGridPitch(grid.scale()));
        int cols = grid.cols() > 0 ? grid.cols() : fit;
        cols = Math.min(cols, fit);
        if (!grid.items().isEmpty()) {
            cols = Math.min(cols, grid.items().size());
        }
        return Math.max(1, cols);
    }

    static int itemGridWidth(int cols, int cell, int pitch) {
        return cols * pitch - (pitch - cell);
    }

    static int itemGridWidth(int cols) {
        return itemGridWidth(cols, ITEM_CELL, ITEM_PITCH);
    }

    static int itemGridHeight(int items, int cols, int cell, int pitch) {
        if (items <= 0 || cols <= 0) {
            return 0;
        }
        int rows = (items + cols - 1) / cols;
        return rows * pitch - (pitch - cell);
    }

    static int itemGridHeight(int items, int cols) {
        return itemGridHeight(items, cols, ITEM_CELL, ITEM_PITCH);
    }

    /**
     * The lines drawn under a labelled grid cell: the name at {@link #ITEM_GRID_LABEL_SCALE}, wrapped to
     * {@code width}, at most two lines, balanced so the second line does not strand a single katakana/kanji orphan,
     * and ended with {@code …} when the name ran longer.
     */
    static List<String> itemGridLabelLines(String label, int width, ToIntFunction<String> measure) {
        if (label == null || label.isEmpty() || width <= 0) {
            return List.of();
        }
        List<String> wrapped = wrapLines(label, width, width, measure);
        if (wrapped.size() <= 1) {
            return wrapped;
        }
        if (wrapped.size() == 2) {
            String first = wrapped.get(0);
            String second = wrapped.get(1);
            int firstCount = first.codePointCount(0, first.length());
            int secondCount = second.codePointCount(0, second.length());
            if (secondCount == 1 && firstCount >= 3) {
                int cut = first.offsetByCodePoints(first.length(), -1);
                String candFirst = first.substring(0, cut).stripTrailing();
                String candSecond = first.substring(cut) + second;
                if (!candFirst.isEmpty() && measure.applyAsInt(candSecond) <= width) {
                    return List.of(candFirst, candSecond);
                }
            }
            return wrapped;
        }
        String second = wrapped.get(1);
        while (!second.isEmpty() && measure.applyAsInt(second + "…") > width) {
            second = second.substring(0, second.offsetByCodePoints(second.length(), -1));
        }
        return List.of(wrapped.get(0), second + "…");
    }

    /** An item grid centred in {@code availW} at {@code x}/{@code y}. */
    static PlacedItemGrid layoutItemGridAt(PageDoc.ItemGrid grid, int x, int y, int availW) {
        return layoutItemGridAt(grid, x, y, availW, null, 1f);
    }

    /**
     * An item grid centred in {@code availW} at {@code x}/{@code y}. A labelled grid trades columns for room
     * under each cell (two text lines at {@link #ITEM_GRID_LABEL_SCALE}), so its slot and row measures differ
     * from a plain grid's; without labels (or when {@code labels=auto} detects a cramped column) every measure is
     * the compact icon-only cell and pitch.
     */
    static PlacedItemGrid layoutItemGridAt(PageDoc.ItemGrid grid, int x, int y, int availW, Measurer measurer,
                                           float scale) {
        int cell = itemGridCell(grid.scale());
        int pitch = itemGridPitch(grid.scale());
        boolean showLabels = grid.labels();
        if (grid.isAutoLabels()) {
            showLabels = availW >= 110 && (grid.items().size() <= 6 || (grid.cols() > 0 && grid.cols() <= 3));
        }
        if (!showLabels) {
            int cols = itemGridCols(grid, availW);
            int w = Math.min(availW, itemGridWidth(cols, cell, pitch));
            int h = itemGridHeight(grid.items().size(), cols, cell, pitch);
            int gx = x + Math.max(0, (availW - w) / 2);
            return new PlacedItemGrid(grid.items(), cols, gx, y, w, h, cell, pitch);
        }
        int labelLineH = Math.max(9, measurer == null ? 9 : measurer.lineHeight(ITEM_GRID_LABEL_SCALE));
        int labelH = labelLineH * 2 + 1;
        int rowH = cell + 3 + labelH;
        int rowPitch = rowH + 5;
        int colGap = 4;
        int minSlotW = Math.min(availW, Math.max(cell + 12, 54));
        int minColPitch = minSlotW + colGap;
        int fit = Math.max(1, (availW + colGap) / minColPitch);
        int cols = grid.cols() > 0 ? Math.min(grid.cols(), fit) : fit;
        if (!grid.items().isEmpty()) {
            cols = Math.min(cols, grid.items().size());
        }
        cols = Math.max(1, cols);
        int maxSlotW = Math.max(minSlotW, 76);
        int slotW = Math.min(maxSlotW, Math.max(minSlotW, (availW - colGap * (cols - 1)) / cols));
        slotW = Math.min(availW, slotW);
        int colPitch = slotW + colGap;
        int w = Math.min(availW, cols * colPitch - (colPitch - slotW));
        int rows = (grid.items().size() + cols - 1) / cols;
        int h = grid.items().isEmpty() ? 0 : rows * rowPitch - (rowPitch - rowH);
        int gx = x + Math.max(0, (availW - w) / 2);
        return new PlacedItemGrid(grid.items(), cols, gx, y, w, h, cell, pitch, slotW, colPitch, rowH, rowPitch,
                true);
    }

    /**
     * A fenced row at {@code x}/{@code y}: columns split by weight across the room less the 8px gaps; when any
     * column would come out under {@link #ROW_MIN_COL_W} the columns stack at full width instead. Each column's
     * blocks flow by {@link #flowBlocks}; the row's height is the tallest column, or the pile when stacked.
     */
    static PlacedRow layoutRow(PageDoc.Row row, int x, int y, int availW, Measurer measurer, float scale) {
        return layoutRow(row, x, y, availW, measurer, scale, PageDoc.tocEntries(List.of(row)));
    }

    static PlacedRow layoutRow(PageDoc.Row row, int x, int y, int availW, Measurer measurer, float scale,
                               List<PageDoc.TocEntry> tocEntries) {
        List<List<PageDoc.Block>> columns = row.columns();
        int n = columns.size();
        if (n == 0) {
            return new PlacedRow(List.of(), false, x, y, availW, 0);
        }
        int usable = Math.max(0, availW - ROW_GAP * (n - 1));
        int totalWeight = 0;
        for (int weight : row.weights()) {
            totalWeight += Math.max(1, weight);
        }
        int[] widths = new int[n];
        int used = 0;
        for (int i = 0; i < n - 1; i++) {
            widths[i] = totalWeight > 0 ? (int) Math.floor(usable * (double) row.weights().get(i) / totalWeight) : usable / n;
            used += widths[i];
        }
        widths[n - 1] = Math.max(0, usable - used);
        boolean stacked = false;
        for (int width : widths) {
            if (width < ROW_MIN_COL_W) {
                stacked = true;
                break;
            }
        }
        List<RowColumn> placed = new ArrayList<>(n);
        if (stacked) {
            int cursor = y;
            for (List<PageDoc.Block> column : columns) {
                List<Placed> blocks = flowBlocks(column, x, cursor, availW, measurer, scale, tocEntries);
                int h = blocksBottom(blocks, cursor) - cursor;
                placed.add(new RowColumn(x, cursor, availW, h, blocks));
                cursor += h + ROW_GAP;
            }
            int h = placed.isEmpty() ? 0 : cursor - ROW_GAP - y;
            return new PlacedRow(placed, true, x, y, availW, Math.max(0, h));
        }
        int cx = x;
        int tallest = 0;
        for (int i = 0; i < n; i++) {
            List<Placed> blocks = flowBlocks(columns.get(i), cx, y, widths[i], measurer, scale, tocEntries);
            int h = blocksBottom(blocks, y) - y;
            placed.add(new RowColumn(cx, y, widths[i], h, blocks));
            tallest = Math.max(tallest, h);
            cx += widths[i] + ROW_GAP;
        }
        return new PlacedRow(placed, false, x, y, availW, tallest);
    }

    /** Lays a {@code :::card} block out at ({@code x}, {@code y}) within {@code availW}. */
    static PlacedCard layoutCard(PageDoc.Card card, int x, int y, int availW, Measurer measurer, float scale) {
        return layoutCard(card, x, y, availW, measurer, scale, PageDoc.tocEntries(card.blocks()));
    }

    static PlacedCard layoutCard(PageDoc.Card card, int x, int y, int availW, Measurer measurer, float scale,
                                 List<PageDoc.TocEntry> tocEntries) {
        boolean framed = PageDoc.isCardFramed(card.style());
        boolean leftStripe = PageDoc.hasCardLeftStripe(card.style(), card.tone());
        int padLeft = framed ? (leftStripe ? 10 : 8) : (leftStripe ? 8 : 2);
        int padRight = framed ? 8 : 2;
        int padTop = framed ? 6 : 3;
        int padBottom = framed ? 6 : 3;
        int innerX = x + padLeft;
        int innerW = Math.max(40, availW - padLeft - padRight);
        int lineH = measurer.lineHeight(scale);

        String resolvedTitle = card.title();
        if (resolvedTitle.isBlank() && !card.icon().isBlank()) {
            String shown = measurer.display(FtbText.Token.item(card.icon(), 1));
            resolvedTitle = (shown == null || shown.isBlank()) ? card.icon() : shown;
        }
        boolean hasIcon = !card.icon().isBlank();
        boolean hasTitle = !resolvedTitle.isBlank();
        boolean hasTag = !card.tag().isBlank();
        boolean hasHeader = hasIcon || hasTitle || hasTag;

        int cursor = y + padTop;
        Rect iconRect = null;
        Rect tagRect = null;
        List<Line> titleLines = List.of();
        int headerRuleY = -1;

        if (hasHeader) {
            int iconSize = 12;
            int headerTextY = hasIcon && lineH < iconSize ? cursor + (iconSize - lineH) / 2 : cursor;
            if (hasIcon) {
                iconRect = new Rect(innerX, cursor, iconSize, iconSize);
            }
            int titleX = hasIcon ? innerX + iconSize + 4 : innerX;
            int fullTitleW = Math.max(24, innerX + innerW - titleX);
            int rightEdge = innerX + innerW;
            boolean tagBelow = false;
            int tagW = 0;
            int tagH = lineH;
            if (hasTag) {
                int rawTagW = measurer.width(card.tag(), scale);
                if (hasTitle) {
                    String boldTitle = resolvedTitle.startsWith("§l") ? resolvedTitle : "§l" + resolvedTitle;
                    int singleTitleW = measurer.width(boldTitle, scale);
                    if (singleTitleW + 8 + rawTagW <= fullTitleW) {
                        tagW = rawTagW;
                        tagRect = new Rect(rightEdge - tagW, headerTextY, tagW, tagH);
                        rightEdge = tagRect.x() - 6;
                    } else {
                        // Narrow column or long title (e.g. English/German): give the title the full row and place
                        // the tag cleanly underneath as a quiet attribute line so the title never shatters vertically.
                        tagBelow = true;
                        tagW = Math.min(fullTitleW, rawTagW);
                    }
                } else {
                    tagW = Math.min(innerW, rawTagW);
                    tagRect = new Rect(rightEdge - tagW, headerTextY, tagW, tagH);
                    rightEdge = tagRect.x() - 6;
                }
            }
            int titleH = 0;
            if (hasTitle) {
                int titleW = Math.max(24, rightEdge - titleX);
                String boldTitle = resolvedTitle.startsWith("§l") ? resolvedTitle : "§l" + resolvedTitle;
                titleLines = flow(List.of(FtbText.Token.text(boldTitle)), titleX, titleW, scale, headerTextY, 2,
                        measurer);
                titleH = heightOf(titleLines, headerTextY);
            }
            if (tagBelow) {
                int tagY = Math.max(headerTextY + titleH + 2, iconRect != null ? iconRect.bottom() + 2 : headerTextY + 2);
                tagRect = new Rect(titleX, tagY, tagW, tagH);
            }
            int headerBottom = cursor;
            if (iconRect != null) {
                headerBottom = Math.max(headerBottom, iconRect.bottom());
            }
            if (tagRect != null) {
                headerBottom = Math.max(headerBottom, tagRect.bottom());
            }
            if (titleH > 0) {
                headerBottom = Math.max(headerBottom, headerTextY + titleH);
            }
            cursor = headerBottom;
        }

        List<PageDoc.Block> expandedChildren = expandConditionals(card.blocks(), measurer);
        List<Placed> childBlocks = List.of();
        if (!expandedChildren.isEmpty()) {
            if (hasHeader) {
                headerRuleY = cursor + 3;
                cursor = headerRuleY + 4;
            }
            childBlocks = flowBlocks(expandedChildren, innerX, cursor, innerW, measurer, scale, tocEntries);
            cursor = blocksBottom(childBlocks, cursor);
        }
        if (!hasHeader && childBlocks.isEmpty()) {
            return new PlacedCard(card.icon(), resolvedTitle, card.tag(), card.tone(), card.style(),
                    x, y, availW, 0, null, List.of(), null, -1, List.of());
        }
        int h = Math.max(0, (cursor + padBottom) - y);
        return new PlacedCard(card.icon(), resolvedTitle, card.tag(), card.tone(), card.style(),
                x, y, availW, h, iconRect, titleLines, tagRect, headerRuleY, childBlocks);
    }

    /** The lowest bottom among placed blocks (or {@code y} itself when there are none). */
    private static int blocksBottom(List<Placed> blocks, int y) {
        int bottom = y;
        for (Placed block : blocks) {
            bottom = Math.max(bottom, block.y() + block.h());
        }
        return bottom;
    }

    /**
     * Flows blocks into one column at {@code x}/{@code y} — the column form of the page's own flow, used for the
     * columns of a fenced row (and, through it, nested rows). Gaps open before each block but the first, by the
     * same amounts the page uses.
     */
    static List<Placed> flowBlocks(List<PageDoc.Block> blocks, int x, int y, int availW,
                                   Measurer measurer, float scale) {
        return flowBlocks(blocks, x, y, availW, measurer, scale, PageDoc.tocEntries(blocks));
    }

    static List<Placed> flowBlocks(List<PageDoc.Block> blocks, int x, int y, int availW,
                                   Measurer measurer, float scale, List<PageDoc.TocEntry> tocEntries) {
        blocks = expandConditionals(blocks, measurer);
        if (tocEntries == null) {
            tocEntries = PageDoc.tocEntries(blocks);
        }
        List<Placed> out = new ArrayList<>();
        int cursor = y;
        boolean first = true;
        for (PageDoc.Block block : blocks) {
            switch (block) {
                case PageDoc.Heading h -> {
                    cursor += first ? 0 : (h.level() <= 2 ? 14 : 12);
                    float hs = (h.level() >= 3 ? 1f : 1.25f) * scale;
                    List<Line> lines = flow(h.tokens(), x, availW, hs, cursor, 2, measurer);
                    int blockH = heightOf(lines, cursor);
                    out.add(new PlacedHeading(h.level(), x, cursor, availW, blockH, lines));
                    cursor += blockH + (h.level() <= 2 ? 5 : 4);
                }
                case PageDoc.Paragraph p -> {
                    cursor += first ? 0 : (p.paragraphBreak() ? 10 : 4);
                    List<Line> lines = flow(p.tokens(), x, availW, scale, cursor, 4, measurer);
                    int blockH = heightOf(lines, cursor);
                    out.add(new PlacedParagraph(x, cursor, availW, blockH, lines));
                    cursor += blockH;
                }
                case PageDoc.Bullet b -> {
                    cursor += first ? 0 : 4;
                    int textX = x + 10;
                    List<Line> lines = flow(b.tokens(), textX, Math.max(40, availW - 10), scale, cursor, 4, measurer);
                    int blockH = heightOf(lines, cursor);
                    int lineH = measurer.lineHeight(scale);
                    int dotY = cursor + Math.max(0, lineH / 2 - 1);
                    out.add(new PlacedBullet(textX, cursor, Math.max(0, availW - 10), blockH, x + 3, dotY, lines));
                    cursor += blockH;
                }
                case PageDoc.Callout c -> {
                    cursor += first ? 0 : 12;
                    int leftInset = c.warning() ? 22 : 8;
                    int textX = x + leftInset;
                    int textW = Math.max(40, availW - leftInset - 8);
                    int lineH = measurer.lineHeight(scale);
                    int advance = lineH + 4;
                    int inner = cursor + 8;
                    List<Line> lines = new ArrayList<>();
                    for (int i = 0; i < c.lines().size(); i++) {
                        List<Line> one = flow(c.lines().get(i), textX, textW, scale, inner, 4, measurer);
                        lines.addAll(one);
                        if (i + 1 < c.lines().size()) {
                            inner = one.isEmpty() ? inner + advance : one.get(one.size() - 1).y() + advance;
                        }
                    }
                    int blockH = Math.max(lineH, heightOf(lines, cursor + 8)) + 16;
                    out.add(new PlacedCallout(c.warning(), x, cursor, availW, blockH, textX, x, lines));
                    cursor += blockH + 2;
                }
                case PageDoc.Rule ignored -> {
                    cursor += first ? 0 : 10;
                    out.add(new PlacedRule(x, cursor, availW, 1));
                    cursor += 1 + 10;
                }
                case PageDoc.Scene s -> {
                    int h = measurer.sceneHeight(s.target(), availW);
                    if (h > 0) {
                        int ctrlH = Math.max(0, measurer.sceneControlsHeight(s.target()));
                        int frameH = ctrlH > 0 ? Math.max(1, h - ctrlH) : h;
                        cursor += first ? 0 : SCENE_GAP;
                        out.add(new PlacedScene(s.target(), x, cursor, availW, h, frameH, ctrlH > 0));
                        cursor += h + SCENE_GAP;
                    }
                }
                case PageDoc.Image img -> {
                    PlacedImage image = layoutImageAt(img, x, cursor + (first ? 0 : SCENE_GAP), availW, measurer, scale);
                    if (image.h() > 0) {
                        out.add(image);
                        cursor = image.y() + image.h() + SCENE_GAP;
                    }
                }
                case PageDoc.RecipeRow r -> {
                    EmbedLayout natural = measurer.embedLayout(r.target());
                    if (natural.w() > 0 && natural.h() > 0 && natural.count() > 0) {
                        float embed = embedScale(natural.w(), availW);
                        int drawnW = Math.max(1, Math.round(natural.w() * embed));
                        int drawnH = Math.max(1, Math.round(natural.h() * embed));
                        cursor += first ? 0 : SCENE_GAP;
                        Rect[] pager = embedPagerButtons(x, cursor + drawnH, availW, natural.count(),
                                measurer, scale);
                        int blockH = drawnH + (natural.count() >= 2 ? EMBED_PAGER_H : 0);
                        out.add(new PlacedRecipeEmbed(r.target(), x, cursor, availW, blockH,
                                x + Math.max(0, (availW - drawnW) / 2), embed, natural.count(),
                                pager[0], pager[1]));
                        cursor += blockH + SCENE_GAP;
                    }
                }
                case PageDoc.PartRow p -> {
                    int h = measurer.partHeight(p.target(), p.args(), availW);
                    if (h > 0) {
                        cursor += first ? 0 : SCENE_GAP;
                        out.add(new PlacedPart(p.target(), p.args(), x, cursor, availW, h));
                        cursor += h + SCENE_GAP;
                    }
                }
                case PageDoc.Flavor f -> {
                    cursor += first ? 0 : 12;
                    int lineH = measurer.lineHeight(scale);
                    int advance = lineH + 4;
                    int ruleW = Math.min(48, Math.max(20, availW / 3));
                    int ruleX = x + (availW - ruleW) / 2;
                    int inset = Math.min(10, availW / 12);
                    int textX = x + inset;
                    int textW = Math.max(40, availW - 2 * inset);
                    int inner = cursor + 10;
                    List<Line> flavorLines = new ArrayList<>();
                    for (int i = 0; i < f.lines().size(); i++) {
                        List<Line> one = flow(f.lines().get(i), textX, textW, scale, inner, 4, measurer);
                        flavorLines.addAll(one);
                        if (i + 1 < f.lines().size()) {
                            inner = one.isEmpty() ? inner + advance : one.get(one.size() - 1).y() + advance;
                        }
                    }
                    if (flavorLines.size() <= 2) {
                        flavorLines = centeredLines(flavorLines, textX, textW);
                    }
                    int textBottom = cursor + 10 + heightOf(flavorLines, cursor + 10);
                    List<Line> attributionLines = List.of();
                    int bottomRuleY;
                    int blockBottom;
                    if (f.attribution() != null) {
                        int attrY = (flavorLines.isEmpty() ? inner : textBottom) + 5;
                        attributionLines = rightAlignedLines(
                                flow(signedAttribution(f.attribution()), textX, textW, scale, attrY, 4, measurer),
                                textX, textW);
                        int attrBottom = attributionLines.isEmpty() ? attrY : attrY + heightOf(attributionLines, attrY);
                        bottomRuleY = attrBottom + 8;
                        blockBottom = bottomRuleY + 1;
                    } else {
                        bottomRuleY = textBottom + 8;
                        blockBottom = bottomRuleY + 1;
                    }
                    int blockH = blockBottom - cursor;
                    out.add(new PlacedFlavor(x, cursor, availW, blockH, List.copyOf(flavorLines),
                            List.copyOf(attributionLines), ruleX, ruleW, cursor, bottomRuleY));
                    cursor += blockH + 2;
                }
                case PageDoc.Table t -> {
                    cursor += first ? 0 : 8;
                    PlacedTable table = layoutTable(t, x, cursor, availW, measurer, scale);
                    out.add(table);
                    cursor += table.h();
                }
                case PageDoc.Toc ignored -> {
                    cursor += first ? 0 : 8;
                    PlacedToc toc = layoutToc(tocEntries, x, cursor, availW, measurer, scale);
                    out.add(toc);
                    cursor += toc.h();
                }
                case PageDoc.SubPages s -> {
                    cursor += first ? 0 : 8;
                    PlacedSubPages subpages = layoutSubPages(measurer.subPages(s.chapterId()),
                            x, cursor, availW, measurer, scale);
                    out.add(subpages);
                    cursor += subpages.h();
                }
                case PageDoc.Spotlight s -> {
                    cursor += first ? 0 : SCENE_GAP;
                    PlacedSpotlight spot = layoutSpotlightAt(s, x, cursor, availW, measurer, scale);
                    out.add(spot);
                    cursor += spot.h() + SCENE_GAP;
                }
                case PageDoc.EntityView e -> {
                    cursor += first ? 0 : SCENE_GAP;
                    PlacedEntityView view = layoutEntityViewAt(e, x, cursor, availW, measurer, scale);
                    out.add(view);
                    cursor += view.h() + SCENE_GAP;
                }
                case PageDoc.ModelView mv -> {
                    cursor += first ? 0 : SCENE_GAP;
                    PlacedModelView view = layoutModelViewAt(mv, x, cursor, availW, measurer, scale);
                    out.add(view);
                    cursor += view.h() + SCENE_GAP;
                }
                case PageDoc.Drops dr -> {
                    if (!dr.entries().isEmpty()) {
                        cursor += first ? 0 : SCENE_GAP;
                        PlacedDrops drops = layoutDropsAt(dr, x, cursor, availW, measurer, scale);
                        out.add(drops);
                        cursor += drops.h() + SCENE_GAP;
                    }
                }
                case PageDoc.Stamp st -> {
                    if (!st.texture().isBlank()) {
                        cursor += first ? 0 : 4;
                        PlacedStamp stamp = layoutStampAt(st, x, cursor, availW);
                        out.add(stamp);
                        cursor += stamp.h() + 4;
                    }
                }
                case PageDoc.ItemGrid g -> {
                    if (!g.items().isEmpty()) {
                        cursor += first ? 0 : SCENE_GAP;
                        PlacedItemGrid grid = layoutItemGridAt(g, x, cursor, availW, measurer, scale);
                        out.add(grid);
                        cursor += grid.h() + SCENE_GAP;
                    }
                }
                case PageDoc.Row r -> {
                    cursor += first ? 0 : 8;
                    PlacedRow row = layoutRow(r, x, cursor, availW, measurer, scale, tocEntries);
                    out.add(row);
                    cursor += row.h() + 8;
                }
                case PageDoc.Card c -> {
                    PlacedCard card = layoutCard(c, x, cursor + (first ? 0 : 6), availW, measurer, scale, tocEntries);
                    if (card.h() > 0) {
                        out.add(card);
                        cursor = card.y() + card.h() + 2;
                    }
                }
                case PageDoc.QuestCard q -> {
                    int h = measurer.questCardHeight(q.target(), q.title(), availW);
                    if (h > 0) {
                        cursor += first ? 0 : SCENE_GAP;
                        out.add(new PlacedQuestCard(q.target(), q.title(), x, cursor, availW, h));
                        cursor += h + SCENE_GAP;
                    }
                }
                case PageDoc.ActionButton b -> {
                    boolean done = measurer.buttonDone(b.eventId(), b.when());
                    String shown = done && !b.doneLabel().isEmpty() ? b.doneLabel() : b.label();
                    int bw = buttonWidth(shown, availW, measurer);
                    cursor += first ? 0 : 6;
                    out.add(new PlacedActionButton(b.eventId(), b.label(), b.doneLabel(), b.when(), done,
                            x, cursor, bw, BUTTON_H));
                    cursor += BUTTON_H + 6;
                }
                case PageDoc.Conditional ignored -> {
                    // resolved at the entry by expandConditionals; nothing lands here
                }
                case PageDoc.PageType ignored -> {
                    // the whole-page declaration: it takes no row in the body
                }
                case PageDoc.PageBreak ignored -> {
                    if (!first) {
                        cursor += 8;
                    }
                }
                case PageDoc.SpreadSplit spread -> {
                    List<List<PageDoc.Block>> cols = new ArrayList<>(2);
                    if (!spread.leftBlocks().isEmpty()) {
                        cols.add(spread.leftBlocks());
                    }
                    if (!spread.rightBlocks().isEmpty()) {
                        cols.add(spread.rightBlocks());
                    }
                    if (!cols.isEmpty()) {
                        cursor += first ? 0 : 8;
                        PlacedRow row = layoutRow(new PageDoc.Row(cols, List.of(1, 1)), x, cursor, availW,
                                measurer, scale, tocEntries);
                        out.add(row);
                        cursor += row.h() + 8;
                    }
                }
            }
            first = false;
        }
        return out;
    }

    /** Every line with its pieces moved by {@code (dx, dy)} — how a spread page carries a laid-out block. */
    static List<Line> shiftLines(List<Line> lines, int dx, int dy) {
        List<Line> out = new ArrayList<>(lines.size());
        for (Line line : lines) {
            List<Piece> pieces = new ArrayList<>(line.pieces().size());
            for (Piece piece : line.pieces()) {
                pieces.add(new Piece(piece.token(), piece.text(), piece.x() + dx, piece.y() + dy,
                        piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
            }
            out.add(new Line(line.y() + dy, line.h(), List.copyOf(pieces)));
        }
        return List.copyOf(out);
    }

    private static Rect shiftRect(Rect rect, int dx, int dy) {
        return rect == null ? null : new Rect(rect.x() + dx, rect.y() + dy, rect.w(), rect.h());
    }

    /** The placed block with every coordinate moved by {@code (dx, dy)} — how a spread page carries a whole block. */
    static Placed shiftPlaced(Placed placed, int dx, int dy) {
        if (dx == 0 && dy == 0) {
            return placed;
        }
        return switch (placed) {
            case PlacedHeading p -> new PlacedHeading(p.level(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    shiftLines(p.lines(), dx, dy));
            case PlacedParagraph p -> new PlacedParagraph(p.x() + dx, p.y() + dy, p.w(), p.h(),
                    shiftLines(p.lines(), dx, dy));
            case PlacedBullet p -> new PlacedBullet(p.x() + dx, p.y() + dy, p.w(), p.h(), p.dotX() + dx,
                    p.dotY() + dy, shiftLines(p.lines(), dx, dy));
            case PlacedCallout p -> new PlacedCallout(p.warning(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.textX() + dx, p.barX() + dx, shiftLines(p.lines(), dx, dy));
            case PlacedRule p -> new PlacedRule(p.x() + dx, p.y() + dy, p.w(), p.h());
            case PlacedScene p -> new PlacedScene(p.target(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.frameH(), p.showControls());
            case PlacedImage p -> new PlacedImage(p.targets(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.imageX() + dx, p.imageY() + dy, p.imageW(), p.imageH(), p.caption(), p.border(),
                    p.zoomable(), shiftLines(p.captionLines(), dx, dy),
                    shiftRect(p.prevButton(), dx, dy), shiftRect(p.nextButton(), dx, dy));
            case PlacedRecipeEmbed p -> new PlacedRecipeEmbed(p.target(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.embedX() + dx, p.scale(), p.count(), shiftRect(p.prevButton(), dx, dy),
                    shiftRect(p.nextButton(), dx, dy));
            case PlacedPart p -> new PlacedPart(p.target(), p.args(), p.x() + dx, p.y() + dy, p.w(), p.h());
            case PlacedFlavor p -> new PlacedFlavor(p.x() + dx, p.y() + dy, p.w(), p.h(),
                    shiftLines(p.lines(), dx, dy), shiftLines(p.attributionLines(), dx, dy),
                    p.ruleX() + dx, p.ruleW(), p.topRuleY() + dy, p.bottomRuleY() + dy);
            case PlacedTable p -> p.shifted(dx, dy);
            case PlacedToc p -> p.shifted(dx, dy);
            case PlacedSubPages p -> p.shifted(dx, dy);
            case PlacedSpotlight p -> new PlacedSpotlight(p.items(), p.title(), p.caption(), p.linkRecipe(),
                    p.x() + dx, p.y() + dy, p.w(), p.h(), p.boxX() + dx, p.boxY() + dy, p.boxW(), p.boxH(),
                    shiftLines(p.titleLines(), dx, dy), shiftLines(p.captionLines(), dx, dy), p.titleRotates());
            case PlacedEntityView p -> new PlacedEntityView(p.entityId(), p.scale(), p.offset(), p.rotate(),
                    p.defaultRotation(), p.name(), p.declaredHeight(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.boxX() + dx, p.boxY() + dy, p.boxW(), p.boxH(), shiftLines(p.nameLines(), dx, dy), p.nbt(),
                    p.style(), p.tint());
            case PlacedModelView p -> new PlacedModelView(p.spec(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.boxX() + dx, p.boxY() + dy, p.boxW(), p.boxH(), shiftLines(p.nameLines(), dx, dy));
            case PlacedDrops p -> new PlacedDrops(p.entries(), p.title(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.titleH(), p.cols(), p.chipW(), p.chipH(), p.gap());
            case PlacedStamp p -> new PlacedStamp(p.texture(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.drawX() + dx, p.drawY() + dy, p.size());
            case PlacedItemGrid p -> new PlacedItemGrid(p.items(), p.cols(), p.x() + dx, p.y() + dy, p.w(), p.h(),
                    p.cell(), p.pitch(), p.slotW(), p.colPitch(), p.rowH(), p.rowPitch(), p.labels());
            case PlacedQuestCard p -> new PlacedQuestCard(p.target(), p.title(), p.x() + dx, p.y() + dy, p.w(), p.h());
            case PlacedActionButton p -> new PlacedActionButton(p.eventId(), p.label(), p.doneLabel(), p.when(),
                    p.done(), p.x() + dx, p.y() + dy, p.w(), p.h());
            case PlacedRow p -> shiftedRow(p, dx, dy);
            case PlacedCard p -> shiftedCard(p, dx, dy);
        };
    }

    private static PlacedCard shiftedCard(PlacedCard card, int dx, int dy) {
        List<Placed> moved = new ArrayList<>(card.blocks().size());
        for (Placed block : card.blocks()) {
            moved.add(shiftPlaced(block, dx, dy));
        }
        return new PlacedCard(card.icon(), card.title(), card.tag(), card.tone(), card.style(),
                card.x() + dx, card.y() + dy, card.w(), card.h(),
                shiftRect(card.iconRect(), dx, dy), shiftLines(card.titleLines(), dx, dy),
                shiftRect(card.tagRect(), dx, dy),
                card.headerRuleY() >= 0 ? card.headerRuleY() + dy : -1,
                List.copyOf(moved));
    }

    private static PlacedRow shiftedRow(PlacedRow row, int dx, int dy) {
        List<RowColumn> columns = new ArrayList<>(row.columns().size());
        for (RowColumn column : row.columns()) {
            List<Placed> blocks = new ArrayList<>(column.blocks().size());
            for (Placed block : column.blocks()) {
                blocks.add(shiftPlaced(block, dx, dy));
            }
            columns.add(new RowColumn(column.x() + dx, column.y() + dy, column.w(), column.h(), blocks));
        }
        return new PlacedRow(columns, row.stacked(), row.x() + dx, row.y() + dy, row.w(), row.h());
    }

    /** The block's height: its last line's bottom less where it started. */
    private static int heightOf(List<Line> lines, int start) {
        if (lines.isEmpty()) {
            return 0;
        }
        Line last = lines.get(lines.size() - 1);
        return last.y() + last.h() - start;
    }

    private record MutableLine(int y, int h, List<Piece> pieces) {
    }

    /**
     * Flows tokens into lines at {@code x}/{@code width}. Text wraps through the measurer; an inline item is a 12px
     * icon followed by its name; a link keeps its label on one piece and moves down whole when it does not fit. The
     * lines carry absolute coordinates, so the screen draws them exactly where they were measured.
     */
    static List<Line> flow(List<FtbText.Token> tokens, int x, int width, float scale, int startY,
                           int leading, Measurer measurer) {
        List<Line> out = new ArrayList<>();
        if (tokens.isEmpty()) {
            return out;
        }
        int lineH = measurer.lineHeight(scale);
        int advance = lineH + leading;
        int right = x + Math.max(1, width);
        int y = startY;
        int cx = x;
        List<Piece> pieces = new ArrayList<>();
        int lineBottom = y + lineH;
        for (int ti = 0; ti < tokens.size(); ti++) {
            FtbText.Token token = tokens.get(ti);
            switch (token.kind()) {
                case TEXT, MARK, UNDERLINE -> {
                    String text = token.text();
                    if (text == null || text.isEmpty()) {
                        continue;
                    }
                    if (cx > x && shouldBreakBeforeRun(text, cx, right, Math.max(1, width), measurer, scale)) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y = Math.max(y + advance, lineBottom + 2);
                        lineBottom = y + Math.max(lineH, 0);
                        cx = x;
                        text = stripLeadingSpaces(text);
                    }
                    List<String> parts = measurer.wrap(text, Math.max(1, right - cx), Math.max(1, width), scale);
                    for (int i = 0; i < parts.size(); i++) {
                        if (i > 0) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + Math.max(lineH, 0);
                            cx = x;
                        }
                        String part = parts.get(i);
                        int w = measurer.width(part, scale);
                        pieces.add(new Piece(token, part, cx, y, w, lineH, false));
                        cx += w;
                    }
                }
                case BADGE -> {
                    String label = token.text();
                    if (label == null || label.isEmpty()) {
                        continue;
                    }
                    boolean bold = "accent".equals(token.badgeTone());
                    String styled = bold ? "§l" + label : label;
                    int textW = measurer.width(styled, scale);
                    int glue = trailingGlueWidth(tokens, ti, measurer, scale);
                    if (textW + 8 <= Math.max(16, width)) {
                        int w = textW + 8;
                        if (cx > x && cx + w + glue > right) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + lineH;
                            cx = x;
                        }
                        pieces.add(new Piece(token, label, cx, y, w, lineH, false));
                        cx += w + 2;
                    } else {
                        // Long badge wider than the line: wrap cleanly across multiple pieces instead of clipping.
                        if (cx > x) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + lineH;
                            cx = x;
                        }
                        int innerMax = Math.max(12, width - 8);
                        List<String> wrappedBadge = measurer.wrap(label, innerMax, innerMax, scale);
                        for (int wi = 0; wi < wrappedBadge.size(); wi++) {
                            if (wi > 0) {
                                out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                                pieces.clear();
                                y = Math.max(y + advance, lineBottom + 2);
                                lineBottom = y + lineH;
                                cx = x;
                            }
                            String part = wrappedBadge.get(wi);
                            int pw = Math.min(Math.max(16, width),
                                    measurer.width(bold ? "§l" + part : part, scale) + 8);
                            pieces.add(new Piece(token, part, cx, y, pw, lineH, false));
                            cx += pw + 2;
                        }
                    }
                }
                case ITEM, ENTITY -> {
                    // Inline {item:} / {entity:} renders the 12px icon alone so authors' prose next to it never duplicates names.
                    int icon = 12;
                    int glue = trailingGlueWidth(tokens, ti, measurer, scale);
                    if (token.kind() == FtbText.Token.Kind.ITEM && token.hasItemBadge()) {
                        // {item:... badge [tone=neutral|accent]}: 12px icon + live name in one rounded chip
                        String label = itemLabel(token, measurer);
                        boolean bold = "accent".equals(token.itemBadgeTone());
                        int textW = measurer.width(bold ? "§l" + label : label, scale);
                        int chipW = Math.min(Math.max(24, width), 3 + icon + 2 + textW + 4);
                        int chipH = Math.max(lineH, icon);
                        if (cx > x && cx + chipW + glue > right) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + lineH;
                            cx = x;
                        }
                        pieces.add(new Piece(token, label, cx, y, chipW, chipH, false));
                        cx += chipW + 2;
                        lineBottom = Math.max(lineBottom, y + chipH);
                        continue;
                    }
                    if (token.kind() == FtbText.Token.Kind.ITEM && token.hasItemLabel()) {
                        // {item:... label}: the icon keeps its live name on the same line
                        String label = itemLabel(token, measurer);
                        int minHeadW = icon + 2 + firstChunkWidth(label, measurer, scale, Math.max(1, width));
                        if (cx > x && minHeadW > right - cx) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + lineH;
                            cx = x;
                        }
                        int iy = y + (lineH - icon) / 2;
                        pieces.add(new Piece(token, "", cx, iy, icon, icon, true));
                        cx += icon + 2;
                        lineBottom = Math.max(lineBottom, iy + icon);
                        List<String> parts = measurer.wrap(label, Math.max(1, right - cx), Math.max(1, width),
                                scale);
                        for (int i = 0; i < parts.size(); i++) {
                            if (i > 0) {
                                out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                                pieces.clear();
                                y = Math.max(y + advance, lineBottom + 2);
                                lineBottom = y + lineH;
                                cx = x;
                            }
                            String part = parts.get(i);
                            int pw = measurer.width(part, scale);
                            pieces.add(new Piece(token, part, cx, y, pw, lineH, false));
                            cx += pw;
                        }
                        continue;
                    }
                    int keepWithIcon = 0;
                    if (ti + 1 < tokens.size()) {
                        FtbText.Token next = tokens.get(ti + 1);
                        switch (next.kind()) {
                            case TEXT, MARK, UNDERLINE, QUEST, RECIPE, OPEN_URL, COMMAND -> {
                                String nextText = linkLabel(next, measurer);
                                if (nextText != null) {
                                    keepWithIcon = keepWithIconWidth(nextText, measurer, scale, Math.max(1, width));
                                }
                            }
                            default -> {
                            }
                        }
                    }
                    if (cx > x && (cx + icon > right
                            || (keepWithIcon > 0 && cx + icon + 2 + keepWithIcon > right))) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y = Math.max(y + advance, lineBottom + 2);
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    int iy = y + (lineH - icon) / 2;
                    pieces.add(new Piece(token, "", cx, iy, icon, icon, true));
                    cx += icon + 2;
                    lineBottom = Math.max(lineBottom, iy + icon);
                }
                case ITEM_NAME -> {
                    String label = measurer.display(token);
                    if (label == null || label.isBlank()) {
                        label = token.target();
                    }
                    if (label == null || label.isEmpty()) {
                        continue;
                    }
                    List<String> parts = measurer.wrap(label, Math.max(1, right - cx), Math.max(1, width), scale);
                    for (int i = 0; i < parts.size(); i++) {
                        if (i > 0) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + lineH;
                            cx = x;
                        }
                        String part = parts.get(i);
                        int pw = measurer.width(part, scale);
                        pieces.add(new Piece(token, part, cx, y, pw, lineH, false));
                        cx += pw;
                    }
                }
                case QUEST, RECIPE, OPEN_URL -> {
                    boolean isRecipe = token.kind() == FtbText.Token.Kind.RECIPE;
                    String label = linkLabel(token, measurer);
                    if (label == null || label.isBlank()) {
                        continue;
                    }
                    int iconW = isRecipe ? 12 : 0;
                    int iconGap = isRecipe ? 2 : 0;
                    int w = measurer.width(label, scale);
                    int totalW = iconW + iconGap + w;
                    int minHeadW = iconW + iconGap
                            + firstChunkWidth(label, measurer, scale, Math.max(1, width));
                    if (cx > x && minHeadW > right - cx) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y = Math.max(y + advance, lineBottom + 2);
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    if (isRecipe) {
                        int iy = y + (lineH - iconW) / 2;
                        pieces.add(new Piece(token, "", cx, iy, iconW, iconW, true));
                        cx += iconW + iconGap;
                        lineBottom = Math.max(lineBottom, iy + iconW);
                    }
                    if (cx + w > right) {
                        List<String> parts = measurer.wrap(label, Math.max(1, right - cx), Math.max(1, width), scale);
                        for (int i = 0; i < parts.size(); i++) {
                            if (i > 0) {
                                out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                                pieces.clear();
                                y = Math.max(y + advance, lineBottom + 2);
                                lineBottom = y + lineH;
                                cx = x;
                            }
                            String part = parts.get(i);
                            int pw = measurer.width(part, scale);
                            pieces.add(new Piece(token, part, cx, y, pw, lineH, false));
                            cx += pw;
                        }
                    } else {
                        pieces.add(new Piece(token, label, cx, y, w, lineH, false));
                        cx += w;
                    }
                }
                case KEYBIND -> {
                    String label = measurer.keybindText(token.target());
                    if (label == null || label.isEmpty()) {
                        continue;
                    }
                    int w = measurer.width(label, scale) + 8;
                    if (cx > x && cx + w > right) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y = Math.max(y + advance, lineBottom + 2);
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    pieces.add(new Piece(token, label, cx, y, w, lineH, false));
                    cx += w + 2;
                }
                case TOOLTIP -> {
                    String text = token.text();
                    if (text.isEmpty()) {
                        continue;
                    }
                    boolean hasIcon = !token.tooltipIcon().isEmpty();
                    int lead = hasIcon ? tipIconSize(scale) + TIP_ICON_GAP : 0;
                    if (cx > x && shouldBreakBeforeRun(text, cx + lead, right, Math.max(1, width), measurer, scale)) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y = Math.max(y + advance, lineBottom + 2);
                        lineBottom = y + Math.max(lineH, 0);
                        cx = x;
                        text = stripLeadingSpaces(text);
                    }
                    List<String> parts = measurer.wrap(text, Math.max(1, right - cx - lead), Math.max(1, width),
                            scale);
                    for (int i = 0; i < parts.size(); i++) {
                        if (i > 0) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y = Math.max(y + advance, lineBottom + 2);
                            lineBottom = y + Math.max(lineH, 0);
                            cx = x;
                        }
                        String part = parts.get(i);
                        int w = measurer.width(part, scale);
                        boolean tipIcon = i == 0 && hasIcon;
                        pieces.add(new Piece(token, part, cx, y, tipIcon ? w + lead : w, lineH, false, tipIcon));
                        cx += tipIcon ? w + lead : w;
                    }
                }
                case COMMAND -> {
                    String label = token.text();
                    if (label == null || label.isBlank()) {
                        continue;
                    }
                    int w = measurer.width(label, scale);
                    int minHeadW = firstChunkWidth(label, measurer, scale, Math.max(1, width));
                    if (cx > x && minHeadW > right - cx) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y = Math.max(y + advance, lineBottom + 2);
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    if (cx + w > right) {
                        List<String> parts = measurer.wrap(label, Math.max(1, right - cx), Math.max(1, width), scale);
                        for (int i = 0; i < parts.size(); i++) {
                            if (i > 0) {
                                out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                                pieces.clear();
                                y = Math.max(y + advance, lineBottom + 2);
                                lineBottom = y + lineH;
                                cx = x;
                            }
                            String part = parts.get(i);
                            int pw = measurer.width(part, scale);
                            pieces.add(new Piece(token, part, cx, y, pw, lineH, false));
                            cx += pw;
                        }
                    } else {
                        pieces.add(new Piece(token, label, cx, y, w, lineH, false));
                        cx += w;
                    }
                }
                default -> {
                    // scenes, images and embeds are standalone blocks; a stray one draws nothing
                }
            }
        }
        if (!pieces.isEmpty()) {
            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
        }
        return out;
    }

    /** The label a link token shows: a recipe whose text is its own id shows its display name instead. */
    private static String linkLabel(FtbText.Token token, Measurer measurer) {
        return token.kind() == FtbText.Token.Kind.RECIPE && token.text() != null
                && token.text().equals(token.target()) ? measurer.display(token) : token.text();
    }

    /** The live words of an item token: its resolved name, with {@code x<count>} when it asked for several. */
    private static String itemLabel(FtbText.Token token, Measurer measurer) {
        String resolved = measurer.display(token);
        if (resolved == null || resolved.isBlank()) {
            resolved = token.target();
        }
        return token.count() > 1 ? resolved + " x" + token.count() : resolved;
    }

    /** The index just past the {@code count}-th visible character (formatting codes skipped), for substrings. */
    private static int visibleEnd(String text, int[] vis, int count) {
        int last = vis[count - 1];
        return last + Character.charCount(text.codePointAt(last));
    }

    /**
     * Width of the smallest head of {@code text} that must stay with what precedes it: a leading space (when
     * {@code leadingSpace}) plus the first two visible characters, or the whole leading ASCII word when the head
     * starts with one (capped at half the line when {@code capHalfWidth}). {@code §} codes are not visible
     * characters. When {@code capHalfWidth} is off the result never exceeds {@code width} (bar one character).
     */
    private static int keepPrefixWidth(String text, Measurer measurer, float scale, int width,
                                       boolean leadingSpace, boolean capHalfWidth) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int[] vis = visibleStarts(text);
        if (vis.length == 0) {
            return 0;
        }
        int start = leadingSpace && text.codePointAt(vis[0]) == ' ' ? 1 : 0;
        if (start >= vis.length) {
            return measurer.width(text.substring(0, visibleEnd(text, vis, 1)), scale);
        }
        int end;
        if (isAsciiWord(text.codePointAt(vis[start]))) {
            end = start;
            while (end < vis.length && isAsciiWord(text.codePointAt(vis[end]))) {
                end++;
            }
            if (capHalfWidth && measurer.width(text.substring(vis[start], visibleEnd(text, vis, end)), scale)
                    > width / 2) {
                end = Math.min(vis.length, start + 2);
            }
        } else {
            end = Math.min(vis.length, start + 2);
        }
        int w = measurer.width(text.substring(0, visibleEnd(text, vis, end)), scale);
        if (!capHalfWidth) {
            while (end > start + 1 && w > width) {
                end--;
                w = measurer.width(text.substring(0, visibleEnd(text, vis, end)), scale);
            }
        }
        return w;
    }

    /** The head an inline icon must keep on its line: up to one leading space plus the next run's opening. */
    private static int keepWithIconWidth(String text, Measurer measurer, float scale, int width) {
        return keepPrefixWidth(text, measurer, scale, width, true, true);
    }

    /** The pixel size of an inline tooltip icon at {@code scale}: never smaller than 8px. */
    static int tipIconSize(float scale) {
        return Math.max(8, Math.round(9.0F * scale));
    }

    /** The head of a link label that must fit on the current line before the label may start there. */
    private static int firstChunkWidth(String text, Measurer measurer, float scale, int width) {
        return keepPrefixWidth(text, measurer, scale, width, false, false);
    }

    /** Width of a leading space plus the first visible non-space character after it (the space alone if none). */
    private static int spacePlusFirstVisibleWidth(String text, Measurer measurer, float scale) {
        int[] vis = visibleStarts(text);
        if (vis.length == 0) {
            return 0;
        }
        for (int k = 1; k < vis.length; k++) {
            if (text.codePointAt(vis[k]) != ' ') {
                return measurer.width(text.substring(0, visibleEnd(text, vis, k + 1)), scale);
            }
        }
        return measurer.width(text.substring(0, visibleEnd(text, vis, 1)), scale);
    }

    /**
     * Whether a text run starting at {@code cx} must break to the next line first, because the room left cannot
     * hold its smallest head: a leading space with the character after it, the first ASCII word, or one visible
     * character. A run opening with line-start-forbidden punctuation never breaks early (kinsoku wins).
     */
    private static boolean shouldBreakBeforeRun(String text, int cx, int right, int width,
                                                Measurer measurer, float scale) {
        int[] vis = visibleStarts(text);
        if (vis.length == 0) {
            return false;
        }
        int first = text.codePointAt(vis[0]);
        if (first == ' ') {
            return spacePlusFirstVisibleWidth(text, measurer, scale) > right - cx;
        }
        if (isNoLineStart(first)) {
            return false;
        }
        int keep;
        if (isAsciiWord(first)) {
            int end = 0;
            while (end < vis.length && isAsciiWord(text.codePointAt(vis[end]))) {
                end++;
            }
            keep = measurer.width(text.substring(0, visibleEnd(text, vis, end)), scale);
            if (keep > width) {
                return false;
            }
        } else {
            keep = measurer.width(text.substring(0, visibleEnd(text, vis, 1)), scale);
        }
        return keep > right - cx;
    }

    /**
     * Full CJK line-start kinsoku set (JIS X 4051 gyoto kinsoku): closing brackets, punctuation,
     * iteration marks and small kana never start a wrapped line.
     */
    private static final String NO_LINE_START =
            "、。，．！？）」』】〉》〕］｝・：；ー〜―…"
            + "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ々〆ヽヾゝゞ"
            + ",.!?)]}:;";
    /** Opening brackets and currency prefixes never end a wrapped line. */
    private static final String NO_LINE_END = "（「『【〈《〔［｛([{￥$";
    /** Short Japanese particles that stay glued to a preceding inline item/badge instead of starting the next line. */
    private static final String TRAILING_PARTICLES = "のをにでがはとへやも";
    /** Single-character binary symbols that should not strand alone at line start or line end. */
    private static final String ISOLATED_SYMBOLS = "+/×=→⇒";

    /**
     * Width of a leading punctuation/particle character in the immediately following TEXT token that must stay on the
     * same line as an inline item or badge so particles/commas never orphan at the start of the next line.
     */
    private static int trailingGlueWidth(List<FtbText.Token> tokens, int index, Measurer measurer, float scale) {
        if (index + 1 >= tokens.size()) {
            return 0;
        }
        FtbText.Token next = tokens.get(index + 1);
        if (next.kind() != FtbText.Token.Kind.TEXT || next.text() == null || next.text().isEmpty()) {
            return 0;
        }
        int[] vis = visibleStarts(next.text());
        if (vis.length == 0) {
            return 0;
        }
        int cp = next.text().codePointAt(vis[0]);
        if (isNoLineStart(cp) || (cp <= 0xFFFF && TRAILING_PARTICLES.indexOf((char) cp) >= 0)) {
            return measurer.width(next.text().substring(0, visibleEnd(next.text(), vis, 1)), scale);
        }
        return 0;
    }

    /**
     * Wraps {@code text} (which may carry {@code §} formatting codes) into lines that stay within {@code firstWidth}
     * on the first line and {@code width} on the lines after. Breaks Latin words on spaces rather than mid-word, keeps
     * Japanese punctuation off the start of a line and opening brackets off the end, and carries active formatting
     * codes across line breaks.
     */
    static List<String> wrapLines(String text, int firstWidth, int width, ToIntFunction<String> measure) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        int limit = Math.max(1, width);
        String rest = text;
        boolean firstLine = true;
        while (!rest.isEmpty()) {
            int room = firstLine ? Math.max(1, Math.min(Math.max(1, firstWidth), limit)) : limit;
            int[] vis = visibleStarts(rest);
            if (vis.length == 0) {
                break;
            }
            int count = 0;
            for (int k = 0; k < vis.length; k++) {
                int end = vis[k] + Character.charCount(rest.codePointAt(vis[k]));
                if (measure.applyAsInt(rest.substring(0, end)) > room) {
                    break;
                }
                count = k + 1;
            }
            if (count == 0) {
                count = 1;
            }
            if (count < vis.length) {
                count = adjustBreak(rest, vis, count);
            }
            int take;
            if (count >= vis.length) {
                take = rest.length();
            } else {
                take = vis[count];
                // Keep non-reset §x codes that immediately precede vis[count] on the next line.
                while (take >= 2 && rest.charAt(take - 2) == '\u00a7'
                        && Character.toLowerCase(rest.charAt(take - 1)) != 'r') {
                    take -= 2;
                }
                // Keep any §r reset right at the cut with the styled run it closes.
                while (take + 1 < rest.length() && rest.charAt(take) == '\u00a7'
                        && Character.toLowerCase(rest.charAt(take + 1)) == 'r') {
                    take += 2;
                }
            }
            String line = rest.substring(0, take);
            String carry = activeFormatting(line);
            out.add(line);
            rest = stripLeadingSpaces(rest.substring(take));
            if (!rest.isEmpty() && !carry.isEmpty()) {
                rest = carry + rest;
            }
            firstLine = false;
        }
        return out;
    }

    private static int[] visibleStarts(String s) {
        int[] buf = new int[s.length()];
        int n = 0;
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) == '\u00a7' && i + 1 < s.length()) {
                i += 2;
                continue;
            }
            buf[n++] = i;
            i += Character.charCount(s.codePointAt(i));
        }
        int[] out = new int[n];
        System.arraycopy(buf, 0, out, 0, n);
        return out;
    }

    private static int adjustBreak(String s, int[] vis, int count) {
        int c = count;
        if (c > 0 && c < vis.length
                && isAsciiWord(s.codePointAt(vis[c - 1])) && isAsciiWord(s.codePointAt(vis[c]))) {
            int wordStart = c - 1;
            while (wordStart > 0 && isAsciiWord(s.codePointAt(vis[wordStart - 1]))) {
                wordStart--;
            }
            if (wordStart > 0) {
                c = wordStart;
            }
        }
        for (int step = 0; step < 3 && c > 1; step++) {
            int nextCp = s.codePointAt(vis[c]);
            int prevCp = s.codePointAt(vis[c - 1]);
            if (isNoLineStart(nextCp) || isIsolatedSymbol(nextCp)) {
                c--;
                if (c > 1 && isAsciiWord(s.codePointAt(vis[c])) && isAsciiWord(s.codePointAt(vis[c - 1]))) {
                    int wordStart = c;
                    while (wordStart > 0 && isAsciiWord(s.codePointAt(vis[wordStart - 1]))) {
                        wordStart--;
                    }
                    if (wordStart > 0) {
                        c = wordStart;
                    }
                }
            } else if (isNoLineEnd(prevCp) || isIsolatedSymbol(prevCp)) {
                c--;
            } else {
                break;
            }
        }
        while (c > 1 && s.codePointAt(vis[c - 1]) == ' ') {
            c--;
        }
        return c;
    }

    private static boolean isIsolatedSymbol(int cp) {
        return cp <= 0xFFFF && ISOLATED_SYMBOLS.indexOf((char) cp) >= 0;
    }

    private static boolean isAsciiWord(int cp) {
        return (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z') || (cp >= '0' && cp <= '9')
                || cp == '_' || cp == '-';
    }

    private static boolean isNoLineStart(int cp) {
        return cp <= 0xFFFF && NO_LINE_START.indexOf((char) cp) >= 0;
    }

    private static boolean isNoLineEnd(int cp) {
        return cp <= 0xFFFF && NO_LINE_END.indexOf((char) cp) >= 0;
    }

    private static String stripLeadingSpaces(String s) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == ' ') {
            i++;
        }
        return i == 0 ? s : s.substring(i);
    }

    private static String activeFormatting(String s) {
        StringBuilder active = new StringBuilder();
        for (int i = 0; i + 1 < s.length(); i++) {
            if (s.charAt(i) == '\u00a7') {
                char code = Character.toLowerCase(s.charAt(i + 1));
                if (code == 'r') {
                    active.setLength(0);
                } else if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')) {
                    active.setLength(0);
                    active.append('\u00a7').append(code);
                } else if (code >= 'k' && code <= 'o') {
                    String pair = "\u00a7" + code;
                    if (active.indexOf(pair) < 0) {
                        active.append(pair);
                    }
                }
                i++;
            }
        }
        return active.toString();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
