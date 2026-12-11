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

    /** The sheet is 316 wide at most: a text column that reads without tracking the eye across the screen. */
    private static final int MAX_PAGE_W = 316;
    private static final int MAX_UTIL_W = 260;
    /** A page never falls below these, so the header and one line of body are always there. */
    private static final int MIN_PAGE_W = 160;
    private static final int MIN_PAGE_H = 140;
    /** A wide screen gives the sheet at most this share of its width, so the outside stays clickable. */
    private static final float PAGE_W_SHARE = 0.60f;
    /** Room kept at each side of the sheet, so a click beside it reaches the page's way out. */
    private static final int SCREEN_MARGIN = 48;

    static final int UTIL_H = 18;
    static final int BTN = 18;
    static final int HERO_ICON = 24;
    static final int HERO_GAP = 10;
    static final int DIVIDER_GAP = 10;
    static final int PILL_H = 22;
    static final int PILL_ICON = 12;
    static final int PILL_STATUS = 8;
    static final int PILL_CHEVRON = 7;
    static final int PILL_PAD = 4;
    static final int SCENE_GAP = 10;
    static final int STRIP_GAP = 25;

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
    }

    record Size(int w, int h) {
    }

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
                  int dividerY, Rect ponder) {
        /** A header with no external Ponder button, as every header before that button existed. */
        Header(Rect breadcrumb, Rect recipe, Rect uses, Rect back, Rect heroIcon,
               int titleX, int titleY, int titleW, int titleH, float titleScale,
               int subtitleX, int subtitleY, int subtitleW, int subtitleH,
               int dividerY) {
            this(breadcrumb, recipe, uses, back, heroIcon, titleX, titleY, titleW, titleH, titleScale,
                    subtitleX, subtitleY, subtitleW, subtitleH, dividerY, null);
        }
    }

    /**
     * One run of one drawn line. A TEXT piece draws {@code text}; an inline item is an {@code icon} piece (its
     * {@code text} empty) followed by the item's name as a plain piece carrying the same token.
     */
    record Piece(FtbText.Token token, String text, int x, int y, int w, int h, boolean icon) {
    }

    record Line(int y, int h, List<Piece> pieces) {
    }

    /** A block with its place on the page. {@code y} is where the block starts with the body at its top. */
    sealed interface Placed permits PlacedHeading, PlacedParagraph, PlacedBullet, PlacedCallout, PlacedRule,
            PlacedScene, PlacedImage, PlacedRecipeEmbed, PlacedPart, PlacedFlavor, PlacedTable, PlacedToc,
            PlacedSubPages {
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

    record PlacedScene(String target, int x, int y, int w, int h) implements Placed {
    }

    record PlacedImage(String target, int x, int y, int w, int h,
                       int imageX, int imageY, int imageW, int imageH) implements Placed {
    }

    /**
     * A recipe drawn by the installed recipe viewer. {@code embedX} is where its top-left lands on the page and
     * {@code scale} shrinks its natural size into the column; the block itself covers the whole column width.
     */
    record PlacedRecipeEmbed(String target, int x, int y, int w, int h, int embedX, float scale) implements Placed {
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
                                piece.w(), piece.h(), piece.icon()));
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
                                    piece.w(), piece.h(), piece.icon()));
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
                            piece.w(), piece.h(), piece.icon()));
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
                                piece.w(), piece.h(), piece.icon()));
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

    /** The end of the page: the divider after the body, then the two related sections. */
    record Footer(int dividerY, int nextLabelY, List<Pill> next, int requiresLabelY, List<Pill> requires) {
    }

    /** One line of a page's data problems: the cause itself, or the file/path it was found at. */
    record ProblemLine(String text, boolean error, boolean source, int x, int y, int w, int h) {
    }

    /** The data problems that belong to this page, drawn above the body; null when there are none. */
    record ProblemCard(int x, int y, int w, int h, List<ProblemLine> lines) {
    }

    record Page(Rect sheet, int padX, int padTop, int contentX, int contentW, int contentTop, int contentBottom,
                int scrollbarX, Rect questStrip, Header header, List<Placed> blocks, FlavorSection flavor,
                Footer footer, int totalHeight, int maxScroll, ProblemCard problemCard) {
    }

    /** How far an embedded recipe shrinks to fit a column: never upscale, and never wider than the column. */
    static float embedScale(int naturalW, int contentW) {
        if (naturalW <= 0 || contentW <= 0) {
            return 1f;
        }
        return Math.min(1f, contentW / (float) naturalW);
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
        int pageW = pageWidth(screenW);
        int pageH = clamp(screenH - 36, Math.min(180, Math.max(MIN_PAGE_H, screenH - 12)), screenH - 28);
        int pageX = (screenW - pageW) / 2;
        int pageY = (screenH - pageH) / 2;
        int padX = 14;
        int padTop = screenH >= 300 ? 14 : 10;
        int contentX = pageX + padX;
        int contentW = Math.max(100, pageW - 2 * padX);
        int scrollbarX = pageX + pageW - 6;

        Rect sheet = new Rect(pageX, pageY, pageW, pageH);
        int contentBottom = pageY + pageH - (screenH >= 300 ? 14 : 10);

        int utilY = pageY + padTop;
        int right = contentX + contentW;
        int backW = Math.max(24, measurer.width(backLabel, 1f) + 16);
        Rect back = new Rect(right - backW, utilY, backW, UTIL_H);
        Rect uses = null;
        Rect recipe = null;
        if (hasViewer && hasIcon) {
            uses = new Rect(back.x - 4 - BTN, utilY, BTN, UTIL_H);
            recipe = new Rect(uses.x - 4 - BTN, utilY, BTN, UTIL_H);
        }
        Rect ponder = null;
        if (hasPonder) {
            int buttonsLeft = recipe != null ? recipe.x : back.x;
            ponder = new Rect(buttonsLeft - 4 - BTN, utilY, BTN, UTIL_H);
        }
        int leftOfButtons = (ponder != null ? ponder.x : (recipe != null ? recipe.x : back.x)) - 8;
        int crumbRoom = Math.max(0, leftOfButtons - contentX - 8);
        int crumbW = chapterTitle == null || chapterTitle.isBlank() ? 0
                : Math.min(crumbRoom, measurer.width(chapterTitle, 1f));
        Rect breadcrumb = new Rect(contentX, utilY, crumbW, UTIL_H);

        int heroY = utilY + 18;
        int titleX = contentX + (hasIcon ? HERO_ICON + HERO_GAP : 0);
        int titleW = Math.max(60, contentX + contentW - titleX);
        String head = title == null ? "" : title;
        String sub = subtitle == null ? "" : subtitle;
        List<String> wrappedTitle = measurer.wrap(head, titleW, titleW, 1.5f);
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
            // two title lines at 1.5x are the widest the header may grow; a short screen drops to one and then the
            // subtitle before the body would be squeezed to nothing
            float ts = 1.5f;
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
        Header header = new Header(breadcrumb, recipe, uses, back, heroIcon,
                titleX, titleY, titleW, titleH, 1.5f,
                titleX, showSubtitle ? subtitleY : 0, titleW, showSubtitle ? subtitleH : 0,
                dividerY, ponder);

        int y = contentTop;
        ProblemCard problemCard = null;
        if (problems != null && !problems.isEmpty()) {
            y += 8;
            problemCard = layoutProblemCard(problems, contentX, y, contentW, measurer);
            y = problemCard.y() + problemCard.h() + 10;
        }
        Rect strip = null;
        if (questStripHeight > 0) {
            strip = new Rect(contentX, y, contentW, questStripHeight);
            y += questStripHeight + STRIP_GAP;
        } else if (problemCard == null) {
            // pure reading pages keep breathing room between the header band and the first paragraph
            y += DIVIDER_GAP;
        }
        List<Placed> placed = new ArrayList<>(blocks.size());
        List<PageDoc.TocEntry> tocEntries = PageDoc.tocEntries(blocks);
        boolean first = true;
        for (PageDoc.Block block : blocks) {
            switch (block) {
                case PageDoc.Heading h -> {
                    y += first ? 0 : 14;
                    float scale = h.level() >= 3 ? 1f : 1.25f;
                    List<Line> lines = flow(h.tokens(), contentX, contentW, scale, y, 2, measurer);
                    int blockH = heightOf(lines, y);
                    placed.add(new PlacedHeading(h.level(), contentX, y, contentW, blockH, lines));
                    y += blockH + (h.level() <= 2 ? 9 : 6);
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
                    y += first ? 0 : SCENE_GAP;
                    placed.add(new PlacedScene(s.target(), contentX, y, contentW, h));
                    y += h + SCENE_GAP;
                }
                case PageDoc.Image img -> {
                    y += first ? 0 : SCENE_GAP;
                    Size size = measurer.imageSize(img.target(), img.width(), img.height(), contentW);
                    int w = Math.max(1, Math.min(contentW, size.w()));
                    int h = Math.max(1, size.h());
                    int ix = contentX + (contentW - w) / 2;
                    placed.add(new PlacedImage(img.target(), contentX, y, contentW, h, ix, y, w, h));
                    y += h + SCENE_GAP;
                }
                case PageDoc.RecipeRow r -> {
                    Size natural = measurer.recipeSize(r.target());
                    if (natural.w() <= 0 || natural.h() <= 0) {
                        continue;
                    }
                    float scale = embedScale(natural.w(), contentW);
                    int drawnW = Math.max(1, Math.round(natural.w() * scale));
                    int drawnH = Math.max(1, Math.round(natural.h() * scale));
                    y += first ? 0 : SCENE_GAP;
                    placed.add(new PlacedRecipeEmbed(r.target(), contentX, y, contentW, drawnH,
                            contentX + (contentW - drawnW) / 2, scale));
                    y += drawnH + SCENE_GAP;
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
            footer = new Footer(divider, nextLabel, nextPills, requiresLabel, requiresPills);
        }

        int totalHeight = Math.max(0, y - contentTop);
        int maxScroll = Math.max(0, totalHeight - (contentBottom - contentTop));
        return new Page(sheet, padX, padTop, contentX, contentW, contentTop, contentBottom, scrollbarX,
                strip, header, List.copyOf(placed), flavorSection, footer, totalHeight, maxScroll, problemCard);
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
                        piece.h(), piece.icon()));
            }
            out.add(new Line(line.y(), line.h(), List.copyOf(pieces)));
        }
        return out;
    }

    /** The narrowest a table column ever gets, padding included. */
    static final int TABLE_MIN_COL_W = 24;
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
        // the columns share what is left once the 1px borders between them are paid for
        int colBudget = Math.max(cols, availW - Math.max(0, cols - 1));
        List<Integer> colWidths = tableColumnWidths(table, colBudget, measurer, scale);
        int totalW = 0;
        for (int w : colWidths) {
            totalW += w;
        }
        totalW += Math.max(0, cols - 1);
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
                cellX += colW + 1;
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
            int total = 0;
            for (int c = 0; c < cols; c++) {
                widths[c] = Math.max(TABLE_MIN_COL_W, Math.round(natural[c] * (float) availW / Math.max(1, sum)));
                total += widths[c];
            }
            int diff = availW - total;
            while (diff != 0) {
                int pick = 0;
                for (int c = 1; c < cols; c++) {
                    if (widths[c] > widths[pick]) {
                        pick = c;
                    }
                }
                if (diff < 0 && widths[pick] <= TABLE_MIN_COL_W) {
                    break;
                }
                widths[pick] += Integer.signum(diff);
                diff -= Integer.signum(diff);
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
                case TEXT -> w += measurer.width(token.text(), scale);
                case ITEM, ENTITY -> w += 14;
                case KEYBIND -> w += measurer.width(measurer.keybindText(token.target()), scale) + 8;
                case TOOLTIP, COMMAND -> w += measurer.width(token.text(), scale);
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
        StringBuilder out = new StringBuilder();
        for (Line line : heading.lines()) {
            for (Piece piece : line.pieces()) {
                out.append(piece.text());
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
        return !clean.toString().isBlank();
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
        for (FtbText.Token token : tokens) {
            switch (token.kind()) {
                case TEXT -> {
                    String text = token.text();
                    if (text.isEmpty()) {
                        continue;
                    }
                    List<String> parts = measurer.wrap(text, Math.max(1, right - cx), Math.max(1, width), scale);
                    for (int i = 0; i < parts.size(); i++) {
                        if (i > 0) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y += advance;
                            lineBottom = y + Math.max(lineH, 0);
                            cx = x;
                        }
                        String part = parts.get(i);
                        int w = measurer.width(part, scale);
                        pieces.add(new Piece(token, part, cx, y, w, lineH, false));
                        cx += w;
                    }
                }
                case ITEM, ENTITY -> {
                    // Inline {item:} / {entity:} renders the 12px icon alone so authors' prose next to it never duplicates names.
                    int icon = 12;
                    if (cx > x && cx + icon > right) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y += advance;
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    int iy = y + (lineH - icon) / 2;
                    pieces.add(new Piece(token, "", cx, iy, icon, icon, true));
                    cx += icon + 2;
                    lineBottom = Math.max(lineBottom, iy + icon);
                }
                case QUEST, RECIPE, OPEN_URL -> {
                    boolean isRecipe = token.kind() == FtbText.Token.Kind.RECIPE;
                    String label = isRecipe && token.text().equals(token.target())
                            ? measurer.display(token) : token.text();
                    if (label == null || label.isBlank()) {
                        continue;
                    }
                    int iconW = isRecipe ? 12 : 0;
                    int iconGap = isRecipe ? 2 : 0;
                    int w = measurer.width(label, scale);
                    int totalW = iconW + iconGap + w;
                    if (cx > x && cx + totalW > right) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y += advance;
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    if (isRecipe) {
                        int iy = y + (lineH - iconW) / 2;
                        pieces.add(new Piece(token, "", cx, iy, iconW, iconW, true));
                        cx += iconW + iconGap;
                        lineBottom = Math.max(lineBottom, iy + iconW);
                    }
                    if (w > width) {
                        List<String> parts = measurer.wrap(label, Math.max(1, right - cx), Math.max(1, width), scale);
                        for (int i = 0; i < parts.size(); i++) {
                            if (i > 0) {
                                out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                                pieces.clear();
                                y += advance;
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
                        y += advance;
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
                    List<String> parts = measurer.wrap(text, Math.max(1, right - cx), Math.max(1, width), scale);
                    for (int i = 0; i < parts.size(); i++) {
                        if (i > 0) {
                            out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                            pieces.clear();
                            y += advance;
                            lineBottom = y + Math.max(lineH, 0);
                            cx = x;
                        }
                        String part = parts.get(i);
                        int w = measurer.width(part, scale);
                        pieces.add(new Piece(token, part, cx, y, w, lineH, false));
                        cx += w;
                    }
                }
                case COMMAND -> {
                    String label = token.text();
                    if (label == null || label.isBlank()) {
                        continue;
                    }
                    int w = measurer.width(label, scale);
                    if (cx > x && cx + w > right) {
                        out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                        pieces.clear();
                        y += advance;
                        lineBottom = y + lineH;
                        cx = x;
                    }
                    if (w > width) {
                        List<String> parts = measurer.wrap(label, Math.max(1, right - cx), Math.max(1, width), scale);
                        for (int i = 0; i < parts.size(); i++) {
                            if (i > 0) {
                                out.add(new Line(y, lineBottom - y, List.copyOf(pieces)));
                                pieces.clear();
                                y += advance;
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

    private static final String NO_LINE_START = "、。，．！？）」』】〉》〕］｝・：；ー〜,.!?)]}";
    private static final String NO_LINE_END = "（「『【〈《〔［｛([{";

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
            if (isNoLineStart(nextCp)) {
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
            } else if (isNoLineEnd(prevCp)) {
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
