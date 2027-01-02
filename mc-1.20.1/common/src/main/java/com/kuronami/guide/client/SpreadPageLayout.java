package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Where a guide page goes when the book is a spread: the fixed sheet from {@link BookAppearance.Metrics}, a header
 * that lives only on the first page, a quest strip under it on that page and a one-line mini band on the left page
 * of every spread after, then the blocks flowing from the left page to the right and on to the next spread. Text
 * blocks split between lines; pictures, scenes, embeds, parts and flavour never split, and a heading never sits
 * alone at a page foot.
 * <p>
 * Pure Java over {@link GuidePageLayout.Measurer}: the same things only the game knows are handed in, and every
 * rectangle is worked out here, so a press and a drawn pixel read the same numbers and the whole division can be
 * tested without a client. The flow of tokens into lines is the one-column page's, kept here so that page stays as
 * it was worked out.
 */
final class SpreadPageLayout {

    private static final int UTIL_H = 18;
    /** Quiet running header height on Page 3+ left pages (14px utility row + 1px divider + 8px breathing room). */
    static final int RUNNING_HEADER_H = 14;
    private static final int RUNNING_HEADER_GAP = 8;
    /** A header button's width; on an 18px pitch with its neighbour, so the breadcrumb keeps as much room as it can. */
    private static final int BTN = 16;
    private static final int BTN_GAP = 2;

    /** The scissor rect for a page drawn blown up {@code scale}x around the screen centre: the rect pushed out
     *  through the same centre transform, rounded outward so no content pixel escapes the clip. */
    public static int[] scaledScissor(int screenW, int screenH, float scale, int x1, int y1, int x2, int y2) {
        if (scale == 1f) {
            return new int[] {x1, y1, x2, y2};
        }
        float cx = screenW / 2f;
        float cy = screenH / 2f;
        int loX = (int) Math.floor(cx + (x1 - cx) * scale);
        int loY = (int) Math.floor(cy + (y1 - cy) * scale);
        int hiX = (int) Math.ceil(cx + (x2 - cx) * scale);
        int hiY = (int) Math.ceil(cy + (y2 - cy) * scale);
        return new int[] {loX, loY, hiX, hiY};
    }
    private static final int COMPACT_UTIL_H = 15;
    private static final int HERO_ICON = 24;
    private static final int COMPACT_HERO_ICON = 16;
    private static final int HERO_GAP = 8;
    private static final int COMPACT_HERO_GAP = 5;
    /** Breathing room above and below the hero band so it sits midway between the utility icons and the ornamental rule. */
    private static final int HERO_TOP_GAP = 4;
    private static final int COMPACT_HERO_TOP_GAP = 1;
    private static final int HERO_BOTTOM_GAP = 3;
    private static final int COMPACT_HERO_BOTTOM_GAP = 1;
    private static final int DIVIDER_GAP = 6;
    private static final int COMPACT_DIVIDER_GAP = 1;
    private static final int SCENE_GAP = 6;
    /** Horizontal padding relaxed on each side for a solo hero 3D diorama on Page 1 (clamped inside pageRect). */
    private static final int HERO_SCENE_PAD_RELEASE = 4;
    /** The footer band at every page's foot: turn arrows and the page number live here, and body never enters. */
    private static final int FOOTER_H = 16;
    private static final int PILL_H = 22;
    private static final int PILL_ICON = 12;
    private static final int PILL_STATUS = 8;
    private static final int PILL_CHEVRON = 7;
    private static final int PILL_PAD = 4;

    private SpreadPageLayout() {
    }

    /** The first page's fixed head: back at the left, breadcrumb in the middle, and up to 3 quiet actions at the right. */
    record Header(GuidePageLayout.Rect breadcrumb, GuidePageLayout.Rect recipe, GuidePageLayout.Rect uses,
                  GuidePageLayout.Rect ponder, GuidePageLayout.Rect tree, GuidePageLayout.Rect index,
                  GuidePageLayout.Rect back, GuidePageLayout.Rect heroIcon,
                  int titleX, int titleY, int titleW, int titleH, float titleScale,
                  int subtitleX, int subtitleY, int subtitleW, int subtitleH, int dividerY,
                  GuidePageLayout.Rect settings, GuidePageLayout.Rect library,
                  GuidePageLayout.Rect search) {
        Header(GuidePageLayout.Rect breadcrumb, GuidePageLayout.Rect recipe, GuidePageLayout.Rect uses,
               GuidePageLayout.Rect ponder, GuidePageLayout.Rect tree, GuidePageLayout.Rect index,
               GuidePageLayout.Rect back, GuidePageLayout.Rect heroIcon,
               int titleX, int titleY, int titleW, int titleH, float titleScale,
               int subtitleX, int subtitleY, int subtitleW, int subtitleH, int dividerY,
               GuidePageLayout.Rect settings, GuidePageLayout.Rect library) {
            this(breadcrumb, recipe, uses, ponder, tree, index, back, heroIcon, titleX, titleY, titleW, titleH,
                    titleScale, subtitleX, subtitleY, subtitleW, subtitleH, dividerY, settings, library, null);
        }

        Header(GuidePageLayout.Rect breadcrumb, GuidePageLayout.Rect recipe, GuidePageLayout.Rect uses,
               GuidePageLayout.Rect ponder, GuidePageLayout.Rect tree, GuidePageLayout.Rect index,
               GuidePageLayout.Rect back, GuidePageLayout.Rect heroIcon,
               int titleX, int titleY, int titleW, int titleH, float titleScale,
               int subtitleX, int subtitleY, int subtitleW, int subtitleH, int dividerY,
               GuidePageLayout.Rect settings) {
            this(breadcrumb, recipe, uses, ponder, tree, index, back, heroIcon, titleX, titleY, titleW, titleH,
                    titleScale, subtitleX, subtitleY, subtitleW, subtitleH, dividerY, settings, null, null);
        }

        Header(GuidePageLayout.Rect breadcrumb, GuidePageLayout.Rect recipe, GuidePageLayout.Rect uses,
               GuidePageLayout.Rect ponder, GuidePageLayout.Rect tree, GuidePageLayout.Rect index,
               GuidePageLayout.Rect back, GuidePageLayout.Rect heroIcon,
               int titleX, int titleY, int titleW, int titleH, float titleScale,
               int subtitleX, int subtitleY, int subtitleW, int subtitleH, int dividerY) {
            this(breadcrumb, recipe, uses, ponder, tree, index, back, heroIcon, titleX, titleY, titleW, titleH,
                    titleScale, subtitleX, subtitleY, subtitleW, subtitleH, dividerY, null, null, null);
        }
    }

    /**
     * Persistent quiet running header on Page 3+ left pages so multi-spread readers always have one-click
     * orientation and navigation ({@code [< Index]} + {@code Chapter / Entry} + {@code Search} / {@code Settings}).
     */
    record RunningHeader(GuidePageLayout.Rect back, GuidePageLayout.Rect crumb, GuidePageLayout.Rect search,
                         GuidePageLayout.Rect settings, int dividerY) {
    }

    /** The one-line band at the top of a later spread's left page: the item's title (and its state beside it). */
    record MiniBand(GuidePageLayout.Rect rect, String title) {
    }

    /** The related items at the foot of the last page: {@code next} then {@code requires}, as pills. */
    record RelatedBlock(GuidePageLayout.Rect rect, List<GuidePageLayout.Pill> next,
                        List<GuidePageLayout.Pill> requires) {
    }

    /** Everything a spread needs that the sheet does not decide: the page's words and the bands it carries. */
    record Input(String chapterTitle, String title, String subtitle, boolean hasIcon, boolean hasRecipeViewer,
                 boolean hasPonder, boolean hasTree, boolean hasIndex, boolean hasQuest,
                 int stripH, int miniStripH, List<PageDoc.Block> blocks, String flavorText, String flavorBy,
                 List<GuidePageLayout.Related> next, List<GuidePageLayout.Related> requires, float textScale,
                 BookShell.ChromeSpec chrome, boolean hasLibrary, int goalH) {
        Input(String chapterTitle, String title, String subtitle, boolean hasIcon, boolean hasRecipeViewer,
              boolean hasPonder, boolean hasTree, boolean hasIndex, boolean hasQuest,
              int stripH, int miniStripH, List<PageDoc.Block> blocks, String flavorText, String flavorBy,
              List<GuidePageLayout.Related> next, List<GuidePageLayout.Related> requires, float textScale,
              BookShell.ChromeSpec chrome) {
            this(chapterTitle, title, subtitle, hasIcon, hasRecipeViewer, hasPonder, hasTree, hasIndex, hasQuest,
                    stripH, miniStripH, blocks, flavorText, flavorBy, next, requires, textScale, chrome, false, 0);
        }

        Input(String chapterTitle, String title, String subtitle, boolean hasIcon, boolean hasRecipeViewer,
              boolean hasPonder, boolean hasTree, boolean hasIndex, boolean hasQuest,
              int stripH, int miniStripH, List<PageDoc.Block> blocks, String flavorText, String flavorBy,
              List<GuidePageLayout.Related> next, List<GuidePageLayout.Related> requires, float textScale) {
            this(chapterTitle, title, subtitle, hasIcon, hasRecipeViewer, hasPonder, hasTree, hasIndex, hasQuest,
                    stripH, miniStripH, blocks, flavorText, flavorBy, next, requires, textScale,
                    BookShell.ChromeSpec.EMPTY, false, 0);
        }

        public Input {
            chrome = chrome == null ? BookShell.ChromeSpec.EMPTY : chrome;
        }
    }

    /** One side of one spread, with everything on it already placed. */
    record PageSide(int pageNumber, GuidePageLayout.Rect pageRect, GuidePageLayout.Rect contentRect,
                    GuidePageLayout.Rect footerRect, Header header, MiniBand miniBand,
                    GuidePageLayout.Rect stripRect, List<GuidePageLayout.Placed> blocks, RelatedBlock related,
                    GuidePageLayout.Rect goalRect, RunningHeader runningHeader) {
        PageSide(int pageNumber, GuidePageLayout.Rect pageRect, GuidePageLayout.Rect contentRect,
                 GuidePageLayout.Rect footerRect, Header header, MiniBand miniBand,
                 GuidePageLayout.Rect stripRect, List<GuidePageLayout.Placed> blocks, RelatedBlock related,
                 GuidePageLayout.Rect goalRect) {
            this(pageNumber, pageRect, contentRect, footerRect, header, miniBand, stripRect, blocks, related,
                    goalRect, null);
        }

        PageSide(int pageNumber, GuidePageLayout.Rect pageRect, GuidePageLayout.Rect contentRect,
                 GuidePageLayout.Rect footerRect, Header header, MiniBand miniBand,
                 GuidePageLayout.Rect stripRect, List<GuidePageLayout.Placed> blocks, RelatedBlock related) {
            this(pageNumber, pageRect, contentRect, footerRect, header, miniBand, stripRect, blocks, related,
                    null, null);
        }
    }

    /** Two facing pages; {@code spreadIndex} counts from 0. */
    record Spread(PageSide left, PageSide right, int spreadIndex) {
    }

    /** The whole book at this screen size: where the sheet sits, its spreads and how many pages they make. */
    record Document(int bookX, int bookY, int bookW, int bookH, List<Spread> spreads, int totalPages) {
    }

    /** One page being filled: its fixed geometry and the blocks placed so far. */
    private static final class PageB {
        final boolean left;
        final int spreadIndex;
        final GuidePageLayout.Rect pageRect;
        final GuidePageLayout.Rect contentRect;
        final GuidePageLayout.Rect footerRect;
        final Header header;
        final RunningHeader runningHeader;
        final MiniBand miniBand;
        final GuidePageLayout.Rect goalRect;
        final GuidePageLayout.Rect stripRect;
        final int contentX;
        final int contentW;
        final int bodyTop;
        final int contentBottom;
        final boolean soloHeroScene;
        final List<GuidePageLayout.Placed> blocks = new ArrayList<>();
        RelatedBlock related;
        int cursor;
        boolean hasContent;
        /** True once a hero visual (scene / entity_view / model_view / image) claims >= 55% of this page's body height. */
        boolean hasHeroVisual;

        PageB(boolean left, int spreadIndex, GuidePageLayout.Rect pageRect, GuidePageLayout.Rect contentRect,
              GuidePageLayout.Rect footerRect, Header header, RunningHeader runningHeader, MiniBand miniBand,
              GuidePageLayout.Rect goalRect, GuidePageLayout.Rect stripRect, int contentX, int contentW,
              int bodyTop, boolean soloHeroScene) {
            this.left = left;
            this.spreadIndex = spreadIndex;
            this.pageRect = pageRect;
            this.contentRect = contentRect;
            this.footerRect = footerRect;
            this.header = header;
            this.runningHeader = runningHeader;
            this.miniBand = miniBand;
            this.goalRect = goalRect;
            this.stripRect = stripRect;
            this.contentX = contentX;
            this.contentW = Math.max(1, contentW);
            this.bodyTop = bodyTop;
            this.contentBottom = contentRect.y() + contentRect.h();
            this.soloHeroScene = soloHeroScene;
            this.cursor = bodyTop;
        }

        int emptyBodyH() {
            return Math.max(0, contentBottom - bodyTop);
        }

        PageSide build(int pageNumber) {
            return new PageSide(pageNumber, pageRect, contentRect, footerRect, header, miniBand, stripRect,
                    List.copyOf(blocks), related, goalRect, runningHeader);
        }
    }

    /**
     * Divides {@code input}'s blocks over the spreads of one book centred on the screen. The flow runs left page,
     * right page, then the next spread; the book always ends filled out to a whole spread, right page a blank for
     * the filler when nothing reached it.
     */
    static Document layout(BookAppearance.Metrics metrics, GuidePageLayout.Measurer measurer,
                           int screenW, int screenH, Input input) {
        BookAppearance.Metrics m = metrics != null ? metrics : BookAppearance.Metrics.DEFAULT;
        float scale = input.textScale() > 0 ? input.textScale() : 1f;
        int bookX = (screenW - m.bookW()) / 2;
        int bookY = (screenH - m.bookH()) / 2;
        List<PageDoc.Block> blocks = GuidePageLayout.expandConditionals(
                input.blocks() != null ? input.blocks() : List.of(), measurer);
        List<PageDoc.TocEntry> tocEntries = PageDoc.tocEntries(blocks);
        List<GuidePageLayout.Related> next = input.next() != null ? input.next() : List.of();
        List<GuidePageLayout.Related> requires = input.requires() != null ? input.requires() : List.of();

        List<PageB> pages = new ArrayList<>();
        boolean soloHeroScene = isSoloHeroScenePage(blocks);
        PageB cur = newPage(pages, m, measurer, input, scale, bookX, bookY, soloHeroScene);

        cur = placeBlocks(blocks, cur, pages, m, measurer, input, scale, bookX, bookY, tocEntries);
        if (input.flavorText() != null && !input.flavorText().isBlank()) {
            List<List<FtbText.Token>> lines = new ArrayList<>();
            for (String line : input.flavorText().strip().split("\\r?\\n")) {
                if (!line.isBlank()) {
                    lines.add(List.of(FtbText.Token.text(line.strip())));
                }
            }
            List<FtbText.Token> by = input.flavorBy() != null && !input.flavorBy().isBlank()
                    ? List.of(FtbText.Token.text(input.flavorBy().strip())) : null;
            if (!lines.isEmpty()) {
                cur = placeFlavor(cur, pages, m, measurer, input, scale, bookX, bookY, lines, by, 16, 8);
            }
        }
        if (!next.isEmpty() || !requires.isEmpty()) {
            cur = placeRelated(cur, pages, m, measurer, input, scale, bookX, bookY, next, requires);
        }
        if (pages.size() % 2 == 1) {
            newPage(pages, m, measurer, input, scale, bookX, bookY);
        }
        List<Spread> spreads = new ArrayList<>();
        for (int i = 0; i < pages.size(); i += 2) {
            PageB left = pages.get(i);
            PageB right = pages.get(i + 1);
            spreads.add(new Spread(left.build(i + 1), right.build(i + 2), left.spreadIndex));
        }
        return new Document(bookX, bookY, m.bookW(), m.bookH(), List.copyOf(spreads), pages.size());
    }

    private static PageB placeBlocks(List<PageDoc.Block> blocks, PageB cur, List<PageB> pages,
                                     BookAppearance.Metrics m, GuidePageLayout.Measurer measurer, Input input,
                                     float scale, int bookX, int bookY, List<PageDoc.TocEntry> tocEntries) {
        for (int i = 0; i < blocks.size(); i++) {
            PageDoc.Block block = blocks.get(i);
            PageDoc.Block following = i + 1 < blocks.size()
                    ? nextRenderable(blocks, i + 1, measurer, scale, cur.contentW) : null;
            if (block instanceof PageDoc.Heading h) {
                cur = placeHeading(cur, pages, m, measurer, input, scale, bookX, bookY, h, following);
            } else if (block instanceof PageDoc.Paragraph p) {
                cur = placeParagraph(cur, pages, m, measurer, input, scale, bookX, bookY, p);
            } else if (block instanceof PageDoc.Bullet b) {
                cur = placeBullet(cur, pages, m, measurer, input, scale, bookX, bookY, b);
            } else if (block instanceof PageDoc.Callout c) {
                cur = placeCallout(cur, pages, m, measurer, input, scale, bookX, bookY, c);
            } else if (block instanceof PageDoc.Rule ignored) {
                cur = placeRule(cur, pages, m, measurer, input, scale, bookX, bookY);
            } else if (block instanceof PageDoc.Scene s) {
                cur = placeScene(cur, pages, m, measurer, input, scale, bookX, bookY, s);
            } else if (block instanceof PageDoc.Image img) {
                cur = placeImage(cur, pages, m, measurer, input, scale, bookX, bookY, img);
            } else if (block instanceof PageDoc.RecipeRow r) {
                cur = placeRecipe(cur, pages, m, measurer, input, scale, bookX, bookY, r);
            } else if (block instanceof PageDoc.PartRow p) {
                cur = placePart(cur, pages, m, measurer, input, scale, bookX, bookY, p);
            } else if (block instanceof PageDoc.Flavor f) {
                cur = placeFlavor(cur, pages, m, measurer, input, scale, bookX, bookY,
                        f.lines(), f.attribution(), 12, 0);
            } else if (block instanceof PageDoc.Table t) {
                cur = placeTable(cur, pages, m, measurer, input, scale, bookX, bookY, t);
            } else if (block instanceof PageDoc.Toc ignored) {
                cur = placeToc(cur, pages, m, measurer, input, scale, bookX, bookY,
                        tocEntries);
            } else if (block instanceof PageDoc.SubPages s) {
                cur = placeSubPages(cur, pages, m, measurer, input, scale, bookX, bookY,
                        measurer.subPages(s.chapterId()));
            } else if (block instanceof PageDoc.Spotlight s) {
                cur = placeSpotlight(cur, pages, m, measurer, input, scale, bookX, bookY, s);
            } else if (block instanceof PageDoc.EntityView e) {
                cur = placeEntityView(cur, pages, m, measurer, input, scale, bookX, bookY, e);
            } else if (block instanceof PageDoc.ModelView mv) {
                cur = placeModelView(cur, pages, m, measurer, input, scale, bookX, bookY, mv);
            } else if (block instanceof PageDoc.Drops dr) {
                cur = placeDrops(cur, pages, m, measurer, input, scale, bookX, bookY, dr);
            } else if (block instanceof PageDoc.Stamp st) {
                cur = placeStamp(cur, pages, m, measurer, input, scale, bookX, bookY, st);
            } else if (block instanceof PageDoc.ItemGrid g) {
                cur = placeItemGrid(cur, pages, m, measurer, input, scale, bookX, bookY, g, following);
            } else if (block instanceof PageDoc.Row r) {
                cur = placeRow(cur, pages, m, measurer, input, scale, bookX, bookY, r, tocEntries);
            } else if (block instanceof PageDoc.Card c) {
                cur = placeCard(cur, pages, m, measurer, input, scale, bookX, bookY, c, tocEntries);
            } else if (block instanceof PageDoc.QuestCard q) {
                cur = placeQuestCard(cur, pages, m, measurer, input, scale, bookX, bookY, q);
            } else if (block instanceof PageDoc.ActionButton b) {
                cur = placeActionButton(cur, pages, m, measurer, input, scale, bookX, bookY, b);
            } else if (block instanceof PageDoc.PageBreak ignored) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                }
            } else if (block instanceof PageDoc.SpreadSplit spread) {
                cur = placeSpreadSplit(cur, pages, m, measurer, input, scale,
                        bookX, bookY, spread, tocEntries);
            } else if (block instanceof PageDoc.Conditional ignored) {
                // resolved at the entry by expandConditionals; nothing lands here
            } else if (block instanceof PageDoc.PageType ignored) {
                // the whole-page declaration: it takes no row in the body
            }
        }
        return cur;
    }

    /** Places {@code :::spread} so left blocks occupy a fresh left page and right blocks occupy its facing right page. */
    private static PageB placeSpreadSplit(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                          GuidePageLayout.Measurer measurer, Input input, float scale,
                                          int bookX, int bookY, PageDoc.SpreadSplit spread,
                                          List<PageDoc.TocEntry> tocEntries) {
        if (!cur.left) {
            cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
        } else if (cur.hasContent) {
            // Skip past the facing right page to begin on the next spread's left page.
            cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
        }
        int startSpread = cur.spreadIndex;
        if (!spread.leftBlocks().isEmpty()) {
            cur = placeBlocks(spread.leftBlocks(), cur, pages, m, measurer, input, scale, bookX, bookY, tocEntries);
        }
        if (!spread.rightBlocks().isEmpty()) {
            if (cur.left && cur.spreadIndex == startSpread) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            } else if (!cur.left && cur.hasContent) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
            cur = placeBlocks(spread.rightBlocks(), cur, pages, m, measurer, input, scale, bookX, bookY, tocEntries);
        }
        return cur;
    }

    // ------------------------------------------------------------------------------------------------ page geometry

    /**
     * Whether Page 1 opens with a solo hero {@code {scene}} block (so Page 1 compresses its header to a compact
     * single row and stretches the 3D diorama vertically in one non-mutating pass to claim ~69–74% of the left page).
     * Pages with multiple visuals explicitly packed into Page 1 (e.g. two scenes or a multi-visual spread-split left
     * column) keep standard layout so nothing crowds.
     */
    static boolean isSoloHeroScenePage(List<PageDoc.Block> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return false;
        }
        PageDoc.Block first = null;
        int firstIdx = -1;
        for (int i = 0; i < blocks.size(); i++) {
            PageDoc.Block b = blocks.get(i);
            if (b instanceof PageDoc.PageType || b instanceof PageDoc.Conditional || b instanceof PageDoc.PageBreak) {
                continue;
            }
            first = b;
            firstIdx = i;
            break;
        }
        if (first instanceof PageDoc.Scene) {
            // Do not stretch when another forced visual immediately follows on the same sequence (e.g. multi-scene gallery)
            for (int i = firstIdx + 1; i < blocks.size(); i++) {
                PageDoc.Block next = blocks.get(i);
                if (next instanceof PageDoc.PageType || next instanceof PageDoc.Conditional) {
                    continue;
                }
                if (next instanceof PageDoc.Scene) {
                    return false;
                }
                break;
            }
            return true;
        }
        if (first instanceof PageDoc.SpreadSplit split) {
            int scenes = 0;
            int otherVisuals = 0;
            for (PageDoc.Block lb : split.leftBlocks()) {
                if (lb instanceof PageDoc.Scene) {
                    scenes++;
                } else if (lb instanceof PageDoc.Image || lb instanceof PageDoc.EntityView
                        || lb instanceof PageDoc.ModelView || lb instanceof PageDoc.Spotlight) {
                    otherVisuals++;
                }
            }
            return scenes == 1 && otherVisuals == 0 && split.leftBlocks().size() <= 2;
        }
        return false;
    }

    /** The next page in reading order: the facing page, or the left page of the next spread. */
    private static PageB newPage(List<PageB> pages, BookAppearance.Metrics m, GuidePageLayout.Measurer measurer,
                                 Input input, float scale, int bookX, int bookY) {
        return newPage(pages, m, measurer, input, scale, bookX, bookY, false);
    }

    private static PageB newPage(List<PageB> pages, BookAppearance.Metrics m, GuidePageLayout.Measurer measurer,
                                 Input input, float scale, int bookX, int bookY, boolean soloHeroScene) {
        PageB previous = pages.isEmpty() ? null : pages.get(pages.size() - 1);
        boolean left = previous == null || !previous.left;
        int spreadIndex = previous == null ? 0 : previous.left ? previous.spreadIndex : previous.spreadIndex + 1;
        boolean first = previous == null;
        GuidePageLayout.Rect page = left ? m.leftPage() : m.rightPage();
        int pageX = bookX + page.x();
        int pageY = bookY + page.y();
        int contentX = pageX + (left ? m.padOuter() : m.padInner());
        int contentW = Math.max(1, page.w() - m.padOuter() - m.padInner());
        int contentTop = pageY + m.padTop();
        int footerY = pageY + page.h() - m.padBottom() - FOOTER_H;
        GuidePageLayout.Rect contentRect = new GuidePageLayout.Rect(contentX, contentTop, contentW,
                Math.max(0, footerY - contentTop));
        GuidePageLayout.Rect footerRect = new GuidePageLayout.Rect(contentX, footerY, contentW, FOOTER_H);

        Header header = null;
        RunningHeader runningHeader = null;
        MiniBand miniBand = null;
        GuidePageLayout.Rect goalRect = null;
        GuidePageLayout.Rect stripRect = null;
        int bodyTop = contentTop;
        boolean compactHero = first && soloHeroScene;
        if (first) {
            header = makeHeader(measurer, input, scale, contentX, contentW, contentTop, compactHero);
            int dividerH = (m.separator() != null && m.separator().h() > 0) ? m.separator().h() : 1;
            int cursorY = header.dividerY() + dividerH + (compactHero ? COMPACT_DIVIDER_GAP : DIVIDER_GAP);
            if (input.goalH() > 0) {
                goalRect = new GuidePageLayout.Rect(contentX, cursorY, contentW, input.goalH());
                cursorY += input.goalH() + (compactHero ? COMPACT_DIVIDER_GAP : DIVIDER_GAP);
            }
            if (input.stripH() > 0) {
                stripRect = new GuidePageLayout.Rect(contentX, cursorY, contentW, input.stripH());
                cursorY += input.stripH() + (compactHero ? COMPACT_DIVIDER_GAP : DIVIDER_GAP);
            }
            bodyTop = cursorY;
        } else if (left && spreadIndex >= 1) {
            runningHeader = makeRunningHeader(input, contentX, contentW, contentTop);
            int cursorY = runningHeader.dividerY() + 1 + RUNNING_HEADER_GAP;
            if (input.hasQuest()) {
                int bandH = Math.max(0, input.miniStripH());
                miniBand = new MiniBand(new GuidePageLayout.Rect(contentX, cursorY, contentW, bandH), input.title());
                cursorY += bandH + (bandH > 0 ? 6 : 0);
            }
            bodyTop = cursorY;
        }
        PageB created = new PageB(left, spreadIndex, new GuidePageLayout.Rect(pageX, pageY, page.w(), page.h()),
                contentRect, footerRect, header, runningHeader, miniBand, goalRect, stripRect, contentX, contentW,
                bodyTop, compactHero);
        pages.add(created);
        return created;
    }

    private static RunningHeader makeRunningHeader(Input input, int contentX, int contentW, int contentTop) {
        BookShell.ChromeSpec chrome = input.chrome();
        int h = RUNNING_HEADER_H;
        int right = contentX + contentW;
        int btnW = 14;
        int gap = 2;
        boolean settingsOn = chrome.settingsButton() == null || chrome.settingsButton();
        GuidePageLayout.Rect back = new GuidePageLayout.Rect(contentX, contentTop, btnW, h);
        GuidePageLayout.Rect settings = null;
        GuidePageLayout.Rect search = null;
        int cursorRight = right;
        if (settingsOn && cursorRight - btnW > back.right() + 20) {
            settings = new GuidePageLayout.Rect(cursorRight - btnW, contentTop, btnW, h);
            cursorRight = settings.x() - gap;
        }
        if (cursorRight - btnW > back.right() + 18) {
            search = new GuidePageLayout.Rect(cursorRight - btnW, contentTop, btnW, h);
            cursorRight = search.x() - gap;
        }
        int crumbX = back.right() + 4;
        int crumbW = Math.max(0, cursorRight - 4 - crumbX);
        GuidePageLayout.Rect crumb = new GuidePageLayout.Rect(crumbX, contentTop, crumbW, h);
        return new RunningHeader(back, crumb, search, settings, contentTop + h + 1);
    }

    private static Header makeHeader(GuidePageLayout.Measurer measurer, Input input, float scale,
                                     int contentX, int contentW, int contentTop, boolean compactHero) {
        int right = contentX + contentW;
        BookShell.ChromeSpec chrome = input.chrome();
        boolean treeOn = chrome.treeButton() == null || chrome.treeButton();
        boolean settingsOn = chrome.settingsButton() == null || chrome.settingsButton();
        boolean libraryOn = (chrome.libraryButton() == null || chrome.libraryButton()) && input.hasLibrary();
        // Unified navigation convention:
        // Left: [<] back button + chapter breadcrumb.
        // Right: at most 3 quiet actions: search, view toggle (library / tree / index — collapsed to 1), settings.
        int utilH = compactHero ? COMPACT_UTIL_H : UTIL_H;
        GuidePageLayout.Rect back = new GuidePageLayout.Rect(contentX, contentTop, BTN, utilH);
        boolean showTree = treeOn && input.hasTree() && !libraryOn;
        boolean showIndex = input.hasIndex() && !libraryOn && !showTree;
        boolean showSearch = true;
        // Right-side slots in visual left-to-right order: [search, viewToggle(library|tree|index), settings]
        boolean[] present = {showSearch, libraryOn, showTree, showIndex, settingsOn};
        GuidePageLayout.Rect[] rects = new GuidePageLayout.Rect[present.length];
        // Drop lowest priority first if narrow: settings, index, tree, library, search.
        int[] dropOrder = {4, 3, 2, 1, 0};
        int minButtonsLeft = back.right() + 4;
        int count = 0;
        for (boolean p : present) {
            count += p ? 1 : 0;
        }
        int buttonsW = count * BTN + Math.max(0, count - 1) * BTN_GAP;
        int buttonsStart = right - buttonsW;
        for (int slot : dropOrder) {
            if (buttonsStart >= minButtonsLeft) {
                break;
            }
            if (present[slot]) {
                present[slot] = false;
                count--;
                buttonsW = count * BTN + Math.max(0, count - 1) * BTN_GAP;
                buttonsStart = right - buttonsW;
            }
        }
        int bx = buttonsStart;
        for (int i = 0; i < present.length; i++) {
            if (present[i]) {
                rects[i] = new GuidePageLayout.Rect(bx, contentTop, BTN, utilH);
                bx += BTN + BTN_GAP;
            }
        }
        int crumbX = back.right() + 4;
        int crumbRoom = Math.max(0, (count > 0 ? buttonsStart - 4 : right) - crumbX);
        boolean breadcrumbOn = chrome.breadcrumb() == null || chrome.breadcrumb();
        int crumbW = !breadcrumbOn || input.chapterTitle() == null || input.chapterTitle().isBlank() ? 0
                : Math.min(crumbRoom, measurer.width(input.chapterTitle(), scale));
        GuidePageLayout.Rect breadcrumb = new GuidePageLayout.Rect(crumbX, contentTop, crumbW, utilH);

        int heroIconSz = compactHero ? COMPACT_HERO_ICON : HERO_ICON;
        int heroGap = compactHero ? COMPACT_HERO_GAP : HERO_GAP;
        int heroTopGap = compactHero ? COMPACT_HERO_TOP_GAP : HERO_TOP_GAP;
        int heroBottomGap = compactHero ? COMPACT_HERO_BOTTOM_GAP : HERO_BOTTOM_GAP;
        int heroY = contentTop + utilH + heroTopGap;
        int titleX = contentX + (input.hasIcon() ? heroIconSz + heroGap : 0);
        int titleW = Math.max(60, right - titleX);
        float titleScale = (compactHero || contentW < 120 ? 1.1f : 1.25f) * scale;
        int titleLineH = measurer.lineHeight(titleScale);
        int maxTitleLines = compactHero ? 1 : 2;
        int titleLines = Math.max(1, Math.min(maxTitleLines,
                measurer.wrap(input.title() == null ? "" : "§l" + input.title(), titleW, titleW, titleScale).size()));
        int titleH = (titleLines - 1) * (titleLineH + 2) + titleLineH;
        boolean showSubtitle = !compactHero && input.subtitle() != null && !input.subtitle().isBlank();
        int subtitleH = 0;
        if (showSubtitle) {
            int subLineH = measurer.lineHeight(scale);
            int subLines = Math.max(1, Math.min(2,
                    measurer.wrap(input.subtitle(), titleW, titleW, scale).size()));
            subtitleH = (subLines - 1) * (subLineH + 2) + subLineH;
        }
        int textStackH = titleH + (showSubtitle ? 3 + subtitleH : 0);
        int heroH = Math.max(input.hasIcon() ? heroIconSz : 0, textStackH);
        int titleY = heroY + (heroH - textStackH + 1) / 2;
        int subtitleY = titleY + titleH + 3;
        int dividerY = heroY + heroH + heroBottomGap;
        GuidePageLayout.Rect heroIcon = input.hasIcon()
                ? new GuidePageLayout.Rect(contentX, heroY + (heroH - heroIconSz) / 2, heroIconSz, heroIconSz) : null;
        return new Header(breadcrumb, null, null, null, rects[2], rects[3], back, heroIcon,
                titleX, titleY, titleW, titleH, titleScale,
                titleX, showSubtitle ? subtitleY : 0, titleW, showSubtitle ? subtitleH : 0, dividerY,
                rects[4], rects[1], rects[0]);
    }

    // ------------------------------------------------------------------------------------------------ block placement

    private static int gapBefore(PageB page, int gap) {
        return page.hasContent ? gap : 0;
    }

    /** How many of {@code lines[from..]} end at or above {@code bottom} when the first starts at {@code startY}. */
    private static int fitLines(List<GuidePageLayout.Line> lines, int from, int startY, int bottom) {
        int fit = 0;
        int firstY = lines.get(from).y();
        for (int i = from; i < lines.size(); i++) {
            GuidePageLayout.Line line = lines.get(i);
            if (startY + (line.y() - firstY) + line.h() > bottom) {
                break;
            }
            fit++;
        }
        return fit;
    }

    private static List<GuidePageLayout.Line> shifted(List<GuidePageLayout.Line> lines, int dx, int dy) {
        List<GuidePageLayout.Line> out = new ArrayList<>(lines.size());
        for (GuidePageLayout.Line line : lines) {
            List<GuidePageLayout.Piece> pieces = new ArrayList<>(line.pieces().size());
            for (GuidePageLayout.Piece piece : line.pieces()) {
                pieces.add(new GuidePageLayout.Piece(piece.token(), piece.text(), piece.x() + dx,
                        piece.y() + dy, piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
            }
            out.add(new GuidePageLayout.Line(line.y() + dy, line.h(), List.copyOf(pieces)));
        }
        return out;
    }

    private static PageB placeParagraph(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                        GuidePageLayout.Measurer measurer, Input input, float scale,
                                        int bookX, int bookY, PageDoc.Paragraph paragraph) {
        List<GuidePageLayout.Line> lines = flow(paragraph.tokens(), 0, cur.contentW, scale, 0, 4, measurer);
        if (lines.isEmpty()) {
            return cur;
        }
        if (cur.hasContent && lines.size() <= 4) {
            // A short paragraph (<= 4 lines) is one thought: if it does not fit what is left of this page but fits a
            // fresh page whole, move it unsplit instead of stranding a broken tail at the foot.
            int wholeGap = gapBefore(cur, paragraph.paragraphBreak() ? 6 : 4);
            int wholeH = heightOf(lines, lines.get(0).y());
            if (cur.cursor + wholeGap + wholeH > cur.contentBottom) {
                PageB peek = newPage(pages, m, measurer, input, scale, bookX, bookY);
                if (wholeH <= peek.emptyBodyH()) {
                    cur = peek;
                } else {
                    pages.remove(pages.size() - 1);
                }
            }
        }
        if (cur.hasContent && cur.hasHeroVisual && lines.size() > 2) {
            // After a hero visual claiming >= 55% of the page, never strand a 1–2 line fragment at the page foot.
            int gap = gapBefore(cur, paragraph.paragraphBreak() ? 6 : 4);
            int fit = fitLines(lines, 0, cur.cursor + gap, cur.contentBottom);
            if (fit <= 2) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        int from = 0;
        boolean firstChunk = true;
        while (from < lines.size()) {
            int gap = firstChunk ? gapBefore(cur, paragraph.paragraphBreak() ? 6 : 4) : 0;
            int startY = cur.cursor + gap;
            int fit = fitLines(lines, from, startY, cur.contentBottom);
            if (fit == 0) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                fit = 1;
            }
            List<GuidePageLayout.Line> chunk = lines.subList(from, from + fit);
            int h = heightOf(chunk, chunk.get(0).y());
            int dy = startY - chunk.get(0).y();
            cur.blocks.add(new GuidePageLayout.PlacedParagraph(cur.contentX, startY, cur.contentW, h,
                    shifted(chunk, cur.contentX, dy)));
            cur.hasContent = true;
            from += fit;
            boolean last = from >= lines.size();
            cur.cursor = startY + h;
            firstChunk = false;
            if (!last) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    private static PageB placeBullet(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                     GuidePageLayout.Measurer measurer, Input input, float scale,
                                     int bookX, int bookY, PageDoc.Bullet bullet) {
        int textW = Math.max(40, cur.contentW - 10);
        List<GuidePageLayout.Line> lines = flow(bullet.tokens(), 10, textW, scale, 0, 4, measurer);
        if (lines.isEmpty()) {
            return cur;
        }
        int lineH = measurer.lineHeight(scale);
        if (cur.hasContent && lines.size() <= 4) {
            // A short bullet is one thought: if it does not fit what is left of this page but fits a fresh page
            // whole, it moves there unsplit instead of leaving one stray line at the foot.
            int wholeH = heightOf(lines, lines.get(0).y());
            if (cur.cursor + 4 + wholeH > cur.contentBottom) {
                PageB peek = newPage(pages, m, measurer, input, scale, bookX, bookY);
                if (wholeH <= peek.emptyBodyH()) {
                    cur = peek;
                } else {
                    pages.remove(pages.size() - 1);
                }
            }
        }
        if (cur.hasContent && cur.hasHeroVisual && lines.size() > 2) {
            // After a hero visual claiming >= 55% of the page, avoid stranding a 1–2 line bullet fragment at the foot.
            int fit = fitLines(lines, 0, cur.cursor + 4, cur.contentBottom);
            if (fit <= 2) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        int from = 0;
        boolean firstChunk = true;
        while (from < lines.size()) {
            int gap = firstChunk && cur.hasContent ? 4 : 0;
            int startY = cur.cursor + gap;
            int fit = fitLines(lines, from, startY, cur.contentBottom);
            if (fit == 0) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                fit = 1;
            }
            List<GuidePageLayout.Line> chunk = lines.subList(from, from + fit);
            int h = heightOf(chunk, chunk.get(0).y());
            int dy = startY - chunk.get(0).y();
            int dotY = startY + Math.max(0, lineH / 2 - 1);
            if (firstChunk) {
                cur.blocks.add(new GuidePageLayout.PlacedBullet(cur.contentX + 10, startY, cur.contentW - 10, h,
                        cur.contentX + 3, dotY, shifted(chunk, cur.contentX, dy)));
            } else {
                cur.blocks.add(new GuidePageLayout.PlacedParagraph(cur.contentX + 10, startY, cur.contentW - 10, h,
                        shifted(chunk, cur.contentX, dy)));
            }
            cur.hasContent = true;
            from += fit;
            boolean last = from >= lines.size();
            cur.cursor = startY + h;
            firstChunk = false;
            if (!last) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    private static PageB placeCallout(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                      GuidePageLayout.Measurer measurer, Input input, float scale,
                                      int bookX, int bookY, PageDoc.Callout callout) {
        int leftInset = callout.warning() ? 22 : 8;
        int textW = Math.max(40, cur.contentW - leftInset - 8);
        int lineH = measurer.lineHeight(scale);
        int advance = lineH + 4;
        List<GuidePageLayout.Line> lines = new ArrayList<>();
        int cursor = 8;
        for (int i = 0; i < callout.lines().size(); i++) {
            List<GuidePageLayout.Line> one = flow(callout.lines().get(i), leftInset, textW, scale, cursor, 4, measurer);
            lines.addAll(one);
            if (i + 1 < callout.lines().size()) {
                cursor = one.isEmpty() ? cursor + advance : one.get(one.size() - 1).y() + advance;
            }
        }
        if (lines.isEmpty()) {
            return cur;
        }
        // A warning box is one box: when it does not fit what is left of this page but fits a fresh page whole,
        // it moves there unsplit instead of leaving a torn half-box at the foot. Only a box taller than a fresh
        // page (peeked, then put back) is split across pages as before.
        int wholeH = Math.max(lineH, heightOf(lines, lines.get(0).y())) + 16;
        int wholeGap = cur.hasContent ? 12 : 0;
        if (cur.cursor + wholeGap + wholeH > cur.contentBottom) {
            PageB peek = newPage(pages, m, measurer, input, scale, bookX, bookY);
            if (wholeH <= peek.emptyBodyH()) {
                cur = peek;
            } else {
                pages.remove(pages.size() - 1);
            }
        }
        int from = 0;
        boolean firstChunk = true;
        while (from < lines.size()) {
            int gap = firstChunk && cur.hasContent ? 12 : 0;
            int startY = cur.cursor + gap;
            int firstY = lines.get(from).y();
            int fit = 0;
            for (int i = from; i < lines.size(); i++) {
                GuidePageLayout.Line line = lines.get(i);
                if (startY + (line.y() - firstY) + line.h() + 16 > cur.contentBottom) {
                    break;
                }
                fit++;
            }
            if (fit == 0) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                fit = 1;
            }
            List<GuidePageLayout.Line> chunk = lines.subList(from, from + fit);
            int textH = heightOf(chunk, chunk.get(0).y());
            int blockH = Math.max(lineH, textH) + 16;
            cur.blocks.add(new GuidePageLayout.PlacedCallout(callout.warning(), cur.contentX, startY,
                    cur.contentW, blockH, cur.contentX + leftInset, cur.contentX,
                    shifted(chunk, cur.contentX, startY + 8 - firstY)));
            cur.hasContent = true;
            from += fit;
            boolean last = from >= lines.size();
            cur.cursor = startY + blockH + (last ? 2 : 0);
            firstChunk = false;
            if (!last) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    private static PageB placeHeading(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                      GuidePageLayout.Measurer measurer, Input input, float scale,
                                      int bookX, int bookY, PageDoc.Heading heading, PageDoc.Block following) {
        float headingScale = 1.0f * scale;
        int headingW = Math.max(1, cur.contentW - (heading.level() <= 2 ? 5 : 0));
        List<GuidePageLayout.Line> lines = flow(boldTokens(heading.tokens()), 0, headingW, headingScale, 0, 2, measurer);
        if (lines.isEmpty()) {
            return cur;
        }
        int h = heightOf(lines, 0);
        while (true) {
            int afterGap = 5;
            int gap = cur.hasContent ? (heading.level() <= 2 ? 15 : 12) : 0;
            int startY = cur.cursor + gap;
            boolean fits = startY + h <= cur.contentBottom;
            if (fits) {
                if (cur.hasContent && cur.hasHeroVisual) {
                    // After a hero visual claiming >= 55% of the page, send a new section heading cleanly to the next page.
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                int need = following == null ? 0
                        : firstLineNeed(following, measurer, scale, cur.contentW);
                int remaining = cur.contentBottom - (startY + h + afterGap);
                if (need == 0 || remaining >= need || !cur.hasContent) {
                    placeHeadingAt(cur, heading, lines, startY, h, afterGap);
                    return cur;
                }
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                continue;
            }
            if (cur.hasContent) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                continue;
            }
            placeHeadingAt(cur, heading, lines, startY, h, afterGap);
            return cur;
        }
    }

    /** Heading words bolded before measuring, so the wrap is taken at the width they will be drawn at. */
    private static List<FtbText.Token> boldTokens(List<FtbText.Token> tokens) {
        List<FtbText.Token> out = new ArrayList<>(tokens.size());
        for (FtbText.Token token : tokens) {
            if (token.kind() == FtbText.Token.Kind.TEXT && !token.text().isEmpty()
                    && !token.text().startsWith("§l")) {
                out.add(new FtbText.Token(token.kind(), "§l" + token.text(), token.target(),
                        token.width(), token.height(), token.count(), token.args()));
            } else {
                out.add(token);
            }
        }
        return out;
    }

    private static void placeHeadingAt(PageB cur, PageDoc.Heading heading, List<GuidePageLayout.Line> lines,
                                       int startY, int h, int afterGap) {
        cur.blocks.add(new GuidePageLayout.PlacedHeading(heading.level(), cur.contentX, startY, cur.contentW, h,
                shifted(lines, cur.contentX, startY)));
        cur.hasContent = true;
        cur.cursor = startY + h + afterGap;
    }

    /** What the first line (or the whole of a dwelling block) costs below a heading, gap included. */
    private static int firstLineNeed(PageDoc.Block block, GuidePageLayout.Measurer measurer, float scale, int contentW) {
        if (block instanceof PageDoc.Paragraph p) {
            List<GuidePageLayout.Line> pLines = flow(p.tokens(), 0, contentW, scale, 0, 4, measurer);
            int gap = p.paragraphBreak() ? 6 : 4;
            if (!pLines.isEmpty() && pLines.size() <= 4) {
                return gap + heightOf(pLines, pLines.get(0).y());
            }
            return (p.paragraphBreak() ? 10 : 4) + measurer.lineHeight(scale);
        } else if (block instanceof PageDoc.Bullet b) {
            List<GuidePageLayout.Line> bLines = flow(b.tokens(), 10, Math.max(40, contentW - 10), scale, 0, 4, measurer);
            if (!bLines.isEmpty() && bLines.size() <= 4) {
                return 4 + heightOf(bLines, bLines.get(0).y());
            }
            return 4 + measurer.lineHeight(scale);
        } else if (block instanceof PageDoc.Callout ignored) {
            return 12 + 8 + measurer.lineHeight(scale);
        } else if (block instanceof PageDoc.Heading h) {
            return 14 + measurer.lineHeight(1.0f * scale);
        } else if (block instanceof PageDoc.Rule ignored) {
            return 10 + 1;
        } else if (block instanceof PageDoc.Scene s) {
            int h = measurer.sceneHeight(s.target(), contentW);
            return h <= 0 ? 0 : SCENE_GAP + h;
        } else if (block instanceof PageDoc.Image img) {
            GuidePageLayout.Size size = measurer.imageSize(img.target(), img.width(), img.height(), contentW);
            if (size.w() <= 0 || size.h() <= 0) {
                return 0;
            }
            if (img.targets().size() > 1 || !img.caption().isBlank()) {
                return SCENE_GAP + GuidePageLayout.layoutImageAt(img, 0, 0, contentW, measurer, scale).h();
            }
            return SCENE_GAP + imageH(size, contentW);
        } else if (block instanceof PageDoc.RecipeRow r) {
            GuidePageLayout.EmbedLayout natural = measurer.embedLayout(r.target());
            return natural.w() <= 0 || natural.h() <= 0 || natural.count() <= 0 ? 0
                    : SCENE_GAP + Math.max(1, Math.round(natural.h() * GuidePageLayout.embedScale(natural.w(), contentW)))
                            + (natural.count() >= 2 ? GuidePageLayout.EMBED_PAGER_H : 0);
        } else if (block instanceof PageDoc.PartRow p) {
            int h = measurer.partHeight(p.target(), p.args(), contentW);
            return h <= 0 ? 0 : SCENE_GAP + h;
        } else if (block instanceof PageDoc.Flavor ignored) {
            return 12 + measurer.lineHeight(scale);
        } else if (block instanceof PageDoc.Table ignored) {
            return 8 + measurer.lineHeight(scale) + 4;
        } else if (block instanceof PageDoc.Toc ignored) {
            return 8 + measurer.lineHeight(scale);
        } else if (block instanceof PageDoc.SubPages ignored) {
            return 8 + Math.max(14, measurer.lineHeight(scale) + 6);
        } else if (block instanceof PageDoc.Spotlight s) {
            return SCENE_GAP
                    + GuidePageLayout.layoutSpotlightAt(s, 0, 0, contentW, measurer, scale).h();
        } else if (block instanceof PageDoc.EntityView e) {
            return SCENE_GAP
                    + GuidePageLayout.layoutEntityViewAt(e, 0, 0, contentW, measurer, scale).h();
        } else if (block instanceof PageDoc.ModelView mv) {
            return SCENE_GAP
                    + GuidePageLayout.layoutModelViewAt(mv, 0, 0, contentW, measurer, scale).h();
        } else if (block instanceof PageDoc.Drops dr) {
            return dr.entries().isEmpty() ? 0
                    : SCENE_GAP + GuidePageLayout.layoutDropsAt(dr, 0, 0, contentW, measurer, scale).h();
        } else if (block instanceof PageDoc.Stamp st) {
            return st.texture().isBlank() ? 0 : 4 + st.size();
        } else if (block instanceof PageDoc.ItemGrid g) {
            if (g.items().isEmpty()) {
                return 0;
            }
            GuidePageLayout.PlacedItemGrid grid = GuidePageLayout.layoutItemGridAt(g, 0, 0, contentW, measurer, scale);
            // Keep a compact figure grid whole with its heading; for multi-row grids keep at least the first row.
            int gridNeed = grid.h() <= grid.rowH() * 2 + 8 ? grid.h() : grid.rowH();
            return SCENE_GAP + gridNeed;
        } else if (block instanceof PageDoc.QuestCard q) {
            int h = measurer.questCardHeight(q.target(), q.title(), contentW);
            return h <= 0 ? 0 : SCENE_GAP + h;
        } else if (block instanceof PageDoc.ActionButton ignored) {
            return SCENE_GAP + GuidePageLayout.BUTTON_H;
        } else if (block instanceof PageDoc.Conditional ignored) {
            return 0;
        } else if (block instanceof PageDoc.PageType ignored) {
            return 0;
        } else if (block instanceof PageDoc.PageBreak ignored) {
            return 0;
        } else if (block instanceof PageDoc.SpreadSplit ignored) {
            return 0;
        } else if (block instanceof PageDoc.Row r) {
            return 8 + GuidePageLayout.layoutRow(r, 0, 0, contentW, measurer, scale).h();
        } else if (block instanceof PageDoc.Card c) {
            int cardH = GuidePageLayout.layoutCard(c, 0, 0, contentW, measurer, scale).h();
            return cardH <= 0 ? 0 : 6 + cardH;
        } else {
            throw new IllegalStateException("unexpected block " + block);
        }
    }

    private static PageDoc.Block nextRenderable(List<PageDoc.Block> blocks, int from,
                                                GuidePageLayout.Measurer measurer, float scale, int contentW) {
        for (int i = from; i < blocks.size(); i++) {
            if (renders(blocks.get(i), measurer, scale, contentW)) {
                return blocks.get(i);
            }
        }
        return null;
    }

    private static boolean renders(PageDoc.Block block, GuidePageLayout.Measurer measurer, float scale, int contentW) {
        if (block instanceof PageDoc.Heading h) {
            return !h.tokens().isEmpty();
        } else if (block instanceof PageDoc.Paragraph p) {
            return !p.tokens().isEmpty();
        } else if (block instanceof PageDoc.Bullet b) {
            return !b.tokens().isEmpty();
        } else if (block instanceof PageDoc.Callout c) {
            return !c.lines().isEmpty();
        } else if (block instanceof PageDoc.Rule ignored) {
            return true;
        } else if (block instanceof PageDoc.Scene s) {
            return measurer.sceneHeight(s.target(), contentW) > 0;
        } else if (block instanceof PageDoc.Image ignored) {
            return true;
        } else if (block instanceof PageDoc.RecipeRow r) {
            return measurer.embedLayout(r.target()).count() > 0;
        } else if (block instanceof PageDoc.PartRow p) {
            return measurer.partHeight(p.target(), p.args(), contentW) > 0;
        } else if (block instanceof PageDoc.Flavor f) {
            return !f.lines().isEmpty();
        } else if (block instanceof PageDoc.Table t) {
            return !t.headers().isEmpty();
        } else if (block instanceof PageDoc.Toc ignored) {
            return true;
        } else if (block instanceof PageDoc.SubPages s) {
            return !measurer.subPages(s.chapterId()).isEmpty();
        } else if (block instanceof PageDoc.Spotlight s) {
            return !s.items().isEmpty();
        } else if (block instanceof PageDoc.EntityView e) {
            return !e.entityId().isBlank();
        } else if (block instanceof PageDoc.ModelView mv) {
            return true;
        } else if (block instanceof PageDoc.Drops dr) {
            return !dr.entries().isEmpty();
        } else if (block instanceof PageDoc.Stamp st) {
            return !st.texture().isBlank();
        } else if (block instanceof PageDoc.ItemGrid g) {
            return !g.items().isEmpty();
        } else if (block instanceof PageDoc.QuestCard q) {
            return measurer.questCardHeight(q.target(), q.title(), contentW) > 0;
        } else if (block instanceof PageDoc.ActionButton ignored) {
            return true;
        } else if (block instanceof PageDoc.Conditional ignored) {
            return false;
        } else if (block instanceof PageDoc.PageType ignored) {
            return false;
        } else if (block instanceof PageDoc.PageBreak ignored) {
            return false;
        } else if (block instanceof PageDoc.SpreadSplit spread) {
            return !spread.leftBlocks().isEmpty() || !spread.rightBlocks().isEmpty();
        } else if (block instanceof PageDoc.Row r) {
            return r.columns().stream().anyMatch(column -> !column.isEmpty());
        } else if (block instanceof PageDoc.Card c) {
            return !c.icon().isEmpty() || !c.title().isEmpty() || !c.tag().isEmpty()
                    || c.blocks().stream().anyMatch(b -> renders(b, measurer, scale, contentW));
        } else {
            throw new IllegalStateException("unexpected block " + block);
        }
    }

    /**
     * A table across pages: the header row repeats on every page the data rows reach, and data rows move whole —
     * a row that does not fit what is left stays for the next page rather than splitting.
     */
    private static PageB placeTable(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                    GuidePageLayout.Measurer measurer, Input input, float scale,
                                    int bookX, int bookY, PageDoc.Table table) {
        GuidePageLayout.PlacedTable rel = GuidePageLayout.layoutTable(table, 0, 0, cur.contentW, measurer, scale);
        if (rel.rows().isEmpty()) {
            return cur;
        }
        GuidePageLayout.TableRow header = rel.rows().get(0);
        int from = 1;
        boolean firstChunk = true;
        while (true) {
            int gap = firstChunk ? gapBefore(cur, 8) : 0;
            int startY = cur.cursor + gap;
            if (startY + header.h() > cur.contentBottom && cur.hasContent) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                continue;
            }
            int y = startY + header.h() + 2;
            int take = 0;
            while (from + take < rel.rows().size()
                    && y + rel.rows().get(from + take).h() <= cur.contentBottom) {
                y += rel.rows().get(from + take).h() + 2;
                take++;
            }
            if (take == 0 && from < rel.rows().size()) {
                if (startY > cur.bodyTop) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                take = 1;
                y += rel.rows().get(from).h() + 2;
            }
            List<GuidePageLayout.TableRow> chunk = new ArrayList<>(take + 1);
            chunk.add(header.shifted(cur.contentX, startY - header.y()));
            int ry = startY + header.h() + 2;
            for (int r = 0; r < take; r++) {
                GuidePageLayout.TableRow row = rel.rows().get(from + r);
                chunk.add(row.shifted(cur.contentX, ry - row.y()));
                ry += row.h() + 2;
            }
            int bottom = ry - 2;
            cur.blocks.add(new GuidePageLayout.PlacedTable(cur.contentX, startY, rel.w(), bottom - startY,
                    rel.colWidths(), List.copyOf(chunk), rel.aligns()));
            cur.hasContent = true;
            cur.cursor = bottom;
            from += take;
            firstChunk = false;
            if (from >= rel.rows().size()) {
                return cur;
            }
            cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
        }
    }

    /** A contents list across pages: rows move whole, like paragraph lines. */
    private static PageB placeToc(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                  GuidePageLayout.Measurer measurer, Input input, float scale,
                                  int bookX, int bookY, List<PageDoc.TocEntry> entries) {
        GuidePageLayout.PlacedToc rel = GuidePageLayout.layoutToc(entries, 0, 0, cur.contentW, measurer, scale);
        if (rel.rows().isEmpty()) {
            return cur;
        }
        int from = 0;
        boolean firstChunk = true;
        while (from < rel.rows().size()) {
            int gap = firstChunk ? gapBefore(cur, 8) : 0;
            int startY = cur.cursor + gap;
            int fit = 0;
            int y = startY;
            while (from + fit < rel.rows().size()) {
                int rowH = rel.rows().get(from + fit).h();
                if (y + rowH > cur.contentBottom) {
                    break;
                }
                y += rowH + 2;
                fit++;
            }
            if (fit == 0) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                fit = 1;
                y = startY + rel.rows().get(from).h();
            }
            int dy = startY - rel.rows().get(from).y();
            List<GuidePageLayout.TocRow> chunk = new ArrayList<>(fit);
            for (int r = 0; r < fit; r++) {
                chunk.add(rel.rows().get(from + r).shifted(cur.contentX, dy));
            }
            int bottom = y - 2;
            cur.blocks.add(new GuidePageLayout.PlacedToc(cur.contentX, startY, cur.contentW, bottom - startY,
                    List.copyOf(chunk)));
            cur.hasContent = true;
            cur.cursor = bottom;
            from += fit;
            firstChunk = false;
            if (from < rel.rows().size()) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    /** A subpage list across pages: rows move whole, like paragraph lines. */
    private static PageB placeSubPages(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                       GuidePageLayout.Measurer measurer, Input input, float scale,
                                       int bookX, int bookY, List<GuidePageLayout.Related> related) {
        GuidePageLayout.PlacedSubPages rel = GuidePageLayout.layoutSubPages(related, 0, 0, cur.contentW,
                measurer, scale);
        if (rel.rows().isEmpty()) {
            return cur;
        }
        int from = 0;
        boolean firstChunk = true;
        while (from < rel.rows().size()) {
            int gap = firstChunk ? gapBefore(cur, 8) : 0;
            int startY = cur.cursor + gap;
            int fit = 0;
            int y = startY;
            while (from + fit < rel.rows().size()) {
                int rowH = rel.rows().get(from + fit).h();
                if (y + rowH > cur.contentBottom) {
                    break;
                }
                y += rowH + 2;
                fit++;
            }
            if (fit == 0) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                fit = 1;
                y = startY + rel.rows().get(from).h();
            }
            int dy = startY - rel.rows().get(from).y();
            List<GuidePageLayout.SubRow> chunk = new ArrayList<>(fit);
            for (int r = 0; r < fit; r++) {
                GuidePageLayout.SubRow row = rel.rows().get(from + r);
                chunk.add(new GuidePageLayout.SubRow(row.key(), row.title(), row.y() + dy, row.h()));
            }
            int bottom = y - 2;
            cur.blocks.add(new GuidePageLayout.PlacedSubPages(cur.contentX, startY, cur.contentW,
                    bottom - startY, List.copyOf(chunk)));
            cur.hasContent = true;
            cur.cursor = bottom;
            from += fit;
            firstChunk = false;
            if (from < rel.rows().size()) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    /**
     * The spread a {@code {toc}} row jumps to: the spread holding the {@code ordinal}-th listed heading (headings
     * with no words are not listed), or -1 when the page has no such heading.
     */
    static int spreadIndexOfHeading(Document doc, int ordinal) {
        if (doc == null || ordinal < 0) {
            return -1;
        }
        int[] seen = {-1};
        for (Spread spread : doc.spreads()) {
            for (PageSide side : List.of(spread.left(), spread.right())) {
                if (headingSpreadIn(side.blocks(), ordinal, seen)) {
                    return spread.spreadIndex();
                }
            }
        }
        return -1;
    }

    /** Whether the {@code ordinal}-th listed heading stands in these blocks (rows searched in their columns). */
    private static boolean headingSpreadIn(List<GuidePageLayout.Placed> blocks, int ordinal, int[] seen) {
        for (GuidePageLayout.Placed placed : blocks) {
            if (placed instanceof GuidePageLayout.PlacedHeading heading
                    && GuidePageLayout.headingHasWords(heading)) {
                seen[0]++;
                if (seen[0] == ordinal) {
                    return true;
                }
            } else if (placed instanceof GuidePageLayout.PlacedRow row) {
                for (GuidePageLayout.RowColumn column : row.columns()) {
                    if (headingSpreadIn(column.blocks(), ordinal, seen)) {
                        return true;
                    }
                }
            } else if (placed instanceof GuidePageLayout.PlacedCard card) {
                if (headingSpreadIn(card.blocks(), ordinal, seen)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Where a dwelling block lands: its page and top, or the empty page it must shrink into. */
    private record Landing(PageB page, int y, int height) {
    }

    /**
     * The landing of a block that never splits: on this page when it fits, on the next spread's page when it does
     * not, and on an empty page shrunk to that page's height when even there it is too tall.
     */
    private static Landing land(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                GuidePageLayout.Measurer measurer, Input input, float scale,
                                int bookX, int bookY, int height, int gap) {
        int startY = cur.cursor + gapBefore(cur, gap);
        if (startY + height <= cur.contentBottom) {
            return new Landing(cur, startY, height);
        }
        if (cur.hasContent) {
            cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            startY = cur.bodyTop;
            if (height <= cur.emptyBodyH()) {
                return new Landing(cur, startY, height);
            }
            return new Landing(cur, startY, Math.max(1, cur.emptyBodyH()));
        }
        return new Landing(cur, startY, Math.max(1, Math.min(height, cur.emptyBodyH())));
    }

    /**
     * The landing of a block that neither splits nor shrinks (a spotlight, an entity view, a whole row, an album):
     * this page when it fits, the next page when it does not, and the top of an empty page at its full height when
     * it is taller than any page (the page's scissor clips what runs past the foot).
     */
    private static Landing landWhole(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                     GuidePageLayout.Measurer measurer, Input input, float scale,
                                     int bookX, int bookY, int height, int gap) {
        int startY = cur.cursor + gapBefore(cur, gap);
        if (startY + height <= cur.contentBottom) {
            return new Landing(cur, startY, height);
        }
        if (cur.hasContent) {
            cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            return new Landing(cur, cur.bodyTop, height);
        }
        return new Landing(cur, startY, height);
    }

    /** Places a block already laid out at the origin whole on the page {@link #landWhole} chooses, shifted there. */
    private static PageB placeWhole(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                    GuidePageLayout.Measurer measurer, Input input, float scale,
                                    int bookX, int bookY, GuidePageLayout.Placed placed, int gap, int afterGap) {
        Landing at = landWhole(cur, pages, m, measurer, input, scale, bookX, bookY, placed.h(), gap);
        at.page().blocks.add(GuidePageLayout.shiftPlaced(placed, at.page().contentX, at.y()));
        at.page().hasContent = true;
        at.page().cursor = at.y() + placed.h() + afterGap;
        return at.page();
    }

    private static PageB placeRule(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                   GuidePageLayout.Measurer measurer, Input input, float scale,
                                   int bookX, int bookY) {
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, 1, 6);
        at.page().blocks.add(new GuidePageLayout.PlacedRule(at.page().contentX, at.y(), at.page().contentW, 1));
        at.page().hasContent = true;
        at.page().cursor = at.y() + 1 + 6;
        return at.page();
    }

    private static PageB placeScene(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                    GuidePageLayout.Measurer measurer, Input input, float scale,
                                    int bookX, int bookY, PageDoc.Scene scene) {
        int h = measurer.sceneHeight(scene.target(), cur.contentW);
        if (h <= 0) {
            return cur;
        }
        int ctrlH = Math.max(0, measurer.sceneControlsHeight(scene.target()));
        if (cur.soloHeroScene && !cur.hasContent && cur.left && cur.spreadIndex == 0
                && (cur.contentBottom - cur.cursor) >= com.kuronami.guide.scene.GuideScene.MIN_FRAME + ctrlH) {
            // Solo hero diorama on Page 1: relax horizontal padding 4px each side (clamped inside pageRect)
            // and fill remaining vertical page height in one deterministic pass without mutating GuideScene.
            int sceneX = Math.max(cur.pageRect.x() + 2, cur.contentX - HERO_SCENE_PAD_RELEASE);
            int sceneRight = Math.min(cur.pageRect.right() - 2, cur.contentX + cur.contentW + HERO_SCENE_PAD_RELEASE);
            int sceneW = Math.max(cur.contentW, sceneRight - sceneX);
            int totalH = Math.max(com.kuronami.guide.scene.GuideScene.MIN_FRAME + ctrlH, cur.contentBottom - cur.cursor);
            int frameH = ctrlH > 0 ? Math.max(com.kuronami.guide.scene.GuideScene.MIN_FRAME, totalH - ctrlH) : totalH;
            cur.blocks.add(new GuidePageLayout.PlacedScene(scene.target(), sceneX, cur.cursor, sceneW, totalH,
                    frameH, ctrlH > 0));
            cur.hasContent = true;
            markHeroVisual(cur, totalH);
            cur.cursor = cur.cursor + totalH + SCENE_GAP;
            return cur;
        }
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, h, SCENE_GAP);
        int frameH = ctrlH > 0 ? Math.max(1, at.height() - ctrlH) : at.height();
        at.page().blocks.add(new GuidePageLayout.PlacedScene(scene.target(), at.page().contentX, at.y(),
                at.page().contentW, at.height(), frameH, ctrlH > 0));
        at.page().hasContent = true;
        markHeroVisual(at.page(), at.height());
        at.page().cursor = at.y() + at.height() + SCENE_GAP;
        return at.page();
    }

    private static void markHeroVisual(PageB page, int visualH) {
        int bodyH = page.emptyBodyH();
        if (bodyH > 0 && visualH * 100 >= bodyH * 55) {
            page.hasHeroVisual = true;
        }
    }

    /** A drawn image's height inside the column: shrunk with its width when the picture is wider than the page. */
    private static int imageH(GuidePageLayout.Size size, int contentW) {
        if (size.w() > contentW && size.w() > 0) {
            return Math.max(1, Math.round(size.h() * (contentW / (float) size.w())));
        }
        return Math.max(1, size.h());
    }

    private static PageB placeImage(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                    GuidePageLayout.Measurer measurer, Input input, float scale,
                                    int bookX, int bookY, PageDoc.Image image) {
        if (image.targets().size() > 1 || !image.caption().isBlank() || image.border()) {
            // an album or a captioned picture travels whole: its caption and controls are part of its height
            GuidePageLayout.PlacedImage rel = GuidePageLayout.layoutImageAt(image, 0, 0, cur.contentW, measurer, scale);
            if (rel.h() <= 0) {
                return cur;
            }
            PageB landed = placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, SCENE_GAP, SCENE_GAP);
            markHeroVisual(landed, rel.h());
            return landed;
        }
        GuidePageLayout.Size size = measurer.imageSize(image.target(), image.width(), image.height(), cur.contentW);
        if (size.w() <= 0 || size.h() <= 0) {
            return cur;
        }
        int drawW = Math.min(cur.contentW, size.w());
        int drawH = imageH(size, cur.contentW);
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, drawH, SCENE_GAP);
        if (at.height() < drawH && drawH > 0) {
            float shrink = at.height() / (float) drawH;
            drawW = Math.max(1, Math.round(drawW * shrink));
            drawH = at.height();
        }
        int ix = at.page().contentX + (at.page().contentW - drawW) / 2;
        at.page().blocks.add(new GuidePageLayout.PlacedImage(image.target(), at.page().contentX, at.y(),
                at.page().contentW, drawH, ix, at.y(), drawW, drawH));
        at.page().hasContent = true;
        markHeroVisual(at.page(), drawH);
        at.page().cursor = at.y() + drawH + SCENE_GAP;
        return at.page();
    }

    private static PageB placeRecipe(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                     GuidePageLayout.Measurer measurer, Input input, float scale,
                                     int bookX, int bookY, PageDoc.RecipeRow recipe) {
        GuidePageLayout.EmbedLayout natural = measurer.embedLayout(recipe.target());
        if (natural.w() <= 0 || natural.h() <= 0 || natural.count() <= 0) {
            return cur;
        }
        float embed = GuidePageLayout.embedScale(natural.w(), cur.contentW);
        int drawnW = Math.max(1, Math.round(natural.w() * embed));
        int drawnH = Math.max(1, Math.round(natural.h() * embed));
        int pagerH = natural.count() >= 2 ? GuidePageLayout.EMBED_PAGER_H : 0;
        int blockH = drawnH + pagerH;
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, blockH, SCENE_GAP);
        if (at.height() < blockH) {
            int availH = Math.max(1, at.height() - pagerH);
            embed = Math.min(embed, availH / (float) natural.h());
            drawnW = Math.max(1, Math.round(natural.w() * embed));
            drawnH = Math.max(1, Math.round(natural.h() * embed));
            blockH = drawnH + pagerH;
        }
        int embedX = at.page().contentX + (at.page().contentW - drawnW) / 2;
        GuidePageLayout.Rect[] pager = GuidePageLayout.embedPagerButtons(at.page().contentX,
                at.y() + drawnH, at.page().contentW, natural.count(), measurer, scale);
        at.page().blocks.add(new GuidePageLayout.PlacedRecipeEmbed(recipe.target(), at.page().contentX, at.y(),
                at.page().contentW, blockH, embedX, embed, natural.count(), pager[0], pager[1]));
        at.page().hasContent = true;
        at.page().cursor = at.y() + blockH + SCENE_GAP;
        return at.page();
    }

    private static PageB placePart(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                   GuidePageLayout.Measurer measurer, Input input, float scale,
                                   int bookX, int bookY, PageDoc.PartRow part) {
        int h = measurer.partHeight(part.target(), part.args(), cur.contentW);
        if (h <= 0) {
            return cur;
        }
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, h, SCENE_GAP);
        at.page().blocks.add(new GuidePageLayout.PlacedPart(part.target(), part.args(), at.page().contentX,
                at.y(), at.page().contentW, at.height()));
        at.page().hasContent = true;
        at.page().cursor = at.y() + at.height() + SCENE_GAP;
        return at.page();
    }

    private static PageB placeQuestCard(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                        GuidePageLayout.Measurer measurer, Input input, float scale,
                                        int bookX, int bookY, PageDoc.QuestCard card) {
        int h = measurer.questCardHeight(card.target(), card.title(), cur.contentW);
        if (h <= 0) {
            return cur;
        }
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, h, SCENE_GAP);
        at.page().blocks.add(new GuidePageLayout.PlacedQuestCard(card.target(), card.title(),
                at.page().contentX, at.y(), at.page().contentW, at.height()));
        at.page().hasContent = true;
        at.page().cursor = at.y() + at.height() + SCENE_GAP;
        return at.page();
    }

    private static PageB placeActionButton(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                           GuidePageLayout.Measurer measurer, Input input, float scale,
                                           int bookX, int bookY, PageDoc.ActionButton button) {
        boolean done = measurer.buttonDone(button.eventId(), button.when());
        String shown = done && !button.doneLabel().isEmpty() ? button.doneLabel() : button.label();
        int bw = GuidePageLayout.buttonWidth(shown, cur.contentW, measurer);
        Landing at = land(cur, pages, m, measurer, input, scale, bookX, bookY, GuidePageLayout.BUTTON_H, SCENE_GAP);
        at.page().blocks.add(new GuidePageLayout.PlacedActionButton(button.eventId(), button.label(),
                button.doneLabel(), button.when(), done, at.page().contentX, at.y(), bw,
                GuidePageLayout.BUTTON_H));
        at.page().hasContent = true;
        at.page().cursor = at.y() + GuidePageLayout.BUTTON_H + 6;
        return at.page();
    }

    private static PageB placeSpotlight(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                        GuidePageLayout.Measurer measurer, Input input, float scale,
                                        int bookX, int bookY, PageDoc.Spotlight spot) {
        GuidePageLayout.PlacedSpotlight rel =
                GuidePageLayout.layoutSpotlightAt(spot, 0, 0, cur.contentW, measurer, scale);
        return placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, SCENE_GAP, SCENE_GAP);
    }

    private static PageB placeEntityView(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                         GuidePageLayout.Measurer measurer, Input input, float scale,
                                         int bookX, int bookY, PageDoc.EntityView view) {
        GuidePageLayout.PlacedEntityView rel =
                GuidePageLayout.layoutEntityViewAt(view, 0, 0, cur.contentW, measurer, scale);
        PageB landed = placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, SCENE_GAP, SCENE_GAP);
        markHeroVisual(landed, rel.h());
        return landed;
    }

    private static PageB placeModelView(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                        GuidePageLayout.Measurer measurer, Input input, float scale,
                                        int bookX, int bookY, PageDoc.ModelView view) {
        GuidePageLayout.PlacedModelView rel =
                GuidePageLayout.layoutModelViewAt(view, 0, 0, cur.contentW, measurer, scale);
        PageB landed = placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, SCENE_GAP, SCENE_GAP);
        markHeroVisual(landed, rel.h());
        return landed;
    }

    private static PageB placeDrops(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                    GuidePageLayout.Measurer measurer, Input input, float scale,
                                    int bookX, int bookY, PageDoc.Drops drops) {
        if (drops.entries().isEmpty()) {
            return cur;
        }
        GuidePageLayout.PlacedDrops rel =
                GuidePageLayout.layoutDropsAt(drops, 0, 0, cur.contentW, measurer, scale);
        return placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, SCENE_GAP, SCENE_GAP);
    }

    private static PageB placeStamp(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                    GuidePageLayout.Measurer measurer, Input input, float scale,
                                    int bookX, int bookY, PageDoc.Stamp stamp) {
        if (stamp.texture().isBlank()) {
            return cur;
        }
        GuidePageLayout.PlacedStamp rel = GuidePageLayout.layoutStampAt(stamp, 0, 0, cur.contentW);
        return placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, 4, 4);
    }

    /**
     * An item grid across pages: keeps compact grids whole (and together with an immediately following explanation
     * block when that keeps the figure from being stranded at a page foot), and splits large grids only between rows.
     */
    private static PageB placeItemGrid(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                       GuidePageLayout.Measurer measurer, Input input, float scale,
                                       int bookX, int bookY, PageDoc.ItemGrid grid, PageDoc.Block following) {
        if (grid.items().isEmpty()) {
            return cur;
        }
        GuidePageLayout.PlacedItemGrid rel =
                GuidePageLayout.layoutItemGridAt(grid, 0, 0, cur.contentW, measurer, scale);
        // Keep-together: if this grid fits whole on a fresh page alongside the opening of its following explanation
        // block, move it whole rather than leaving the figure stranded at the page foot.
        if (cur.hasContent && following != null
                && (following instanceof PageDoc.Paragraph || following instanceof PageDoc.Bullet
                        || following instanceof PageDoc.Card)) {
            int gap = gapBefore(cur, SCENE_GAP);
            int followNeed = Math.min(48, firstLineNeed(following, measurer, scale, cur.contentW));
            if (cur.cursor + gap + rel.h() + 6 + followNeed > cur.contentBottom) {
                PageB peek = newPage(pages, m, measurer, input, scale, bookX, bookY);
                if (rel.h() + 6 + followNeed <= peek.emptyBodyH()) {
                    cur = peek;
                } else {
                    pages.remove(pages.size() - 1);
                }
            }
        }
        int cols = rel.cols();
        int w = rel.w();
        int cell = rel.cell();
        int pitch = rel.pitch();
        int slotW = rel.slotW();
        int colPitch = rel.colPitch();
        int rowH = rel.rowH();
        int rowPitch = rel.rowPitch();
        boolean labels = rel.labels();
        int from = 0;
        boolean firstChunk = true;
        while (from < grid.items().size()) {
            int gap = firstChunk ? gapBefore(cur, SCENE_GAP) : 6;
            int startY = cur.cursor + gap;
            int rowsFit = (cur.contentBottom - startY + (rowPitch - rowH)) / rowPitch;
            if (rowsFit <= 0) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                rowsFit = 1;
            }
            int remaining = grid.items().size() - from;
            int rowsLeft = (remaining + cols - 1) / cols;
            int take = Math.min(remaining, Math.min(rowsFit, rowsLeft) * cols);
            int chunkH = GuidePageLayout.itemGridHeight(take, cols, rowH, rowPitch);
            int gx = cur.contentX + Math.max(0, (cur.contentW - w) / 2);
            cur.blocks.add(new GuidePageLayout.PlacedItemGrid(
                    List.copyOf(grid.items().subList(from, from + take)), cols, gx, startY, w, chunkH, cell, pitch,
                    slotW, colPitch, rowH, rowPitch, labels));
            cur.hasContent = true;
            cur.cursor = startY + chunkH + 6;
            from += take;
            firstChunk = false;
            if (from < grid.items().size()) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    /** A fenced row on a spread: whole, on this page when it fits and on the next when it does not. */
    private static PageB placeRow(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                  GuidePageLayout.Measurer measurer, Input input, float scale,
                                  int bookX, int bookY, PageDoc.Row row, List<PageDoc.TocEntry> tocEntries) {
        GuidePageLayout.PlacedRow rel = GuidePageLayout.layoutRow(row, 0, 0, cur.contentW, measurer, scale,
                tocEntries);
        return placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, 8, 8);
    }

    /**
     * An item card ({@code :::card}) on a spread: measured whole first so it never tears mid-card across a page
     * boundary; moves whole to the top of the next page when the current page lacks room, and only falls back to
     * chunked splitting when a single card is taller than an entire fresh page.
     */
    private static PageB placeCard(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                   GuidePageLayout.Measurer measurer, Input input, float scale,
                                   int bookX, int bookY, PageDoc.Card card, List<PageDoc.TocEntry> tocEntries) {
        GuidePageLayout.PlacedCard rel = GuidePageLayout.layoutCard(card, 0, 0, cur.contentW, measurer, scale,
                tocEntries);
        if (rel.h() <= 0) {
            return cur;
        }
        int gap = gapBefore(cur, 6);
        if (cur.cursor + gap + rel.h() <= cur.contentBottom) {
            int startY = cur.cursor + gap;
            cur.blocks.add(GuidePageLayout.shiftPlaced(rel, cur.contentX, startY));
            cur.hasContent = true;
            cur.cursor = startY + rel.h() + 2;
            return cur;
        }
        if (cur.hasContent) {
            PageB peek = newPage(pages, m, measurer, input, scale, bookX, bookY);
            if (rel.h() <= peek.emptyBodyH()) {
                peek.blocks.add(GuidePageLayout.shiftPlaced(rel, peek.contentX, peek.bodyTop));
                peek.hasContent = true;
                peek.cursor = peek.bodyTop + rel.h() + 2;
                return peek;
            }
            // Oversized card: drop peek and fall back to safe splitting starting from cur (or fresh page if needed).
            pages.remove(pages.size() - 1);
        } else if (rel.h() <= cur.emptyBodyH()) {
            cur.blocks.add(GuidePageLayout.shiftPlaced(rel, cur.contentX, cur.bodyTop));
            cur.hasContent = true;
            cur.cursor = cur.bodyTop + rel.h() + 2;
            return cur;
        } else {
            // Page 1 (narrowed by title/strip/goal bar) may be shorter than Page 2: send whole to Page 2 when it fits.
            PageB peek = newPage(pages, m, measurer, input, scale, bookX, bookY);
            if (peek.emptyBodyH() > cur.emptyBodyH() && rel.h() <= peek.emptyBodyH()) {
                peek.blocks.add(GuidePageLayout.shiftPlaced(rel, peek.contentX, peek.bodyTop));
                peek.hasContent = true;
                peek.cursor = peek.bodyTop + rel.h() + 2;
                return peek;
            }
            pages.remove(pages.size() - 1);
        }
        return placeOversizedCard(cur, pages, m, measurer, input, scale, bookX, bookY, card, tocEntries);
    }

    /** Safe fallback split for an abnormal card taller than an entire page: chunks child blocks across pages. */
    private static PageB placeOversizedCard(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                            GuidePageLayout.Measurer measurer, Input input, float scale,
                                            int bookX, int bookY, PageDoc.Card card,
                                            List<PageDoc.TocEntry> tocEntries) {
        List<PageDoc.Block> children = GuidePageLayout.expandConditionals(card.blocks(), measurer);
        if (children.isEmpty()) {
            GuidePageLayout.PlacedCard rel = GuidePageLayout.layoutCard(card, 0, 0, cur.contentW, measurer, scale,
                    tocEntries);
            return placeWhole(cur, pages, m, measurer, input, scale, bookX, bookY, rel, 6, 2);
        }
        // Flatten any single paragraph child taller than an empty page into smaller line chunks so even a
        // single giant paragraph inside a card splits cleanly without overflowing the footer.
        List<PageDoc.Block> units = splitGiantCardParagraphs(children, card, cur.contentW,
                Math.max(40, cur.contentRect.h()), measurer, scale);
        int idx = 0;
        boolean firstChunk = true;
        while (idx < units.size()) {
            int gap = firstChunk ? gapBefore(cur, 6) : 0;
            int availH = cur.contentBottom - (cur.cursor + gap);
            String chunkIcon = firstChunk ? card.icon() : "";
            String chunkTitle = firstChunk ? card.title() : "";
            String chunkTag = firstChunk ? card.tag() : "";

            List<PageDoc.Block> taken = new ArrayList<>();
            GuidePageLayout.PlacedCard best = null;
            int end = idx;
            while (end < units.size()) {
                taken.add(units.get(end));
                PageDoc.Card candidate = new PageDoc.Card(chunkIcon, chunkTitle, chunkTag, card.tone(), card.style(),
                        taken);
                GuidePageLayout.PlacedCard measured = GuidePageLayout.layoutCard(candidate, 0, 0, cur.contentW,
                        measurer, scale, tocEntries);
                if (measured.h() <= availH) {
                    best = measured;
                    end++;
                } else {
                    taken.remove(taken.size() - 1);
                    break;
                }
            }
            if (best == null) {
                if (cur.hasContent) {
                    cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    continue;
                }
                // Force at least one unit on an empty page so progress is always guaranteed.
                PageDoc.Card single = new PageDoc.Card(chunkIcon, chunkTitle, chunkTag, card.tone(), card.style(),
                        List.of(units.get(idx)));
                best = GuidePageLayout.layoutCard(single, 0, 0, cur.contentW, measurer, scale, tocEntries);
                end = idx + 1;
            }
            int startY = cur.cursor + gap;
            cur.blocks.add(GuidePageLayout.shiftPlaced(best, cur.contentX, startY));
            cur.hasContent = true;
            cur.cursor = startY + best.h() + 2;
            idx = end;
            firstChunk = false;
            if (idx < units.size()) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
            }
        }
        return cur;
    }

    /** Breaks any single huge paragraph inside an oversized card into line-sized paragraphs so page splits succeed. */
    private static List<PageDoc.Block> splitGiantCardParagraphs(List<PageDoc.Block> children, PageDoc.Card card,
                                                                int contentW, int pageH,
                                                                GuidePageLayout.Measurer measurer, float scale) {
        boolean box = "box".equals(card.style());
        int innerW = Math.max(40, contentW - (box ? 18 : 8));
        int lineH = Math.max(1, measurer.lineHeight(scale));
        int maxLinesPerChunk = Math.max(2, (pageH - 36) / (lineH + 4));
        List<PageDoc.Block> out = new ArrayList<>(children.size());
        for (PageDoc.Block child : children) {
            if (child instanceof PageDoc.Paragraph p) {
                List<GuidePageLayout.Line> flowed = flow(p.tokens(), 0, innerW, scale, 0, 4, measurer);
                if (flowed.size() > maxLinesPerChunk) {
                    boolean first = true;
                    java.util.Set<FtbText.Token> emittedComposite = java.util.Collections.newSetFromMap(
                            new java.util.IdentityHashMap<>());
                    for (GuidePageLayout.Line line : flowed) {
                        List<FtbText.Token> lineTokens = new ArrayList<>();
                        for (GuidePageLayout.Piece piece : line.pieces()) {
                            FtbText.Token tok = piece.token();
                            boolean compositeIconText = (tok.kind() == FtbText.Token.Kind.ITEM && tok.hasItemLabel())
                                    || tok.kind() == FtbText.Token.Kind.RECIPE;
                            if (piece.icon()) {
                                if (compositeIconText) {
                                    emittedComposite.add(tok);
                                }
                                lineTokens.add(tok);
                            } else if (compositeIconText) {
                                // Icon piece already emitted the full composite token (flow will emit icon + label once).
                                if (!emittedComposite.contains(tok) && piece.text() != null && !piece.text().isEmpty()) {
                                    lineTokens.add(FtbText.Token.text(piece.text()));
                                }
                            } else if (tok.kind() == FtbText.Token.Kind.BADGE
                                    || tok.kind() == FtbText.Token.Kind.KEYBIND
                                    || (tok.kind() == FtbText.Token.Kind.ITEM && tok.hasItemBadge())) {
                                lineTokens.add(tok);
                            } else if (tok.kind() == FtbText.Token.Kind.TOOLTIP) {
                                lineTokens.add(new FtbText.Token(tok.kind(), piece.text(), tok.target(),
                                        tok.width(), tok.height(), tok.count(),
                                        piece.tipIcon() ? tok.args() : java.util.Map.of()));
                            } else {
                                lineTokens.add(new FtbText.Token(tok.kind(), piece.text(), tok.target(),
                                        tok.width(), tok.height(), tok.count(), tok.args()));
                            }
                        }
                        if (!lineTokens.isEmpty()) {
                            out.add(new PageDoc.Paragraph(List.copyOf(lineTokens), first && p.paragraphBreak()));
                            first = false;
                        }
                    }
                    continue;
                }
            }
            out.add(child);
        }
        return out;
    }

    /** A flavour block at the column's origin (x and y 0), its rules and lines already where they belong. */
    private static GuidePageLayout.PlacedFlavor flavorAt(List<List<FtbText.Token>> source,
                                                         List<FtbText.Token> attribution, int contentW,
                                                         int lineH, GuidePageLayout.Measurer measurer, float scale) {
        int advance = lineH + 4;
        int ruleW = Math.min(48, Math.max(20, contentW / 3));
        int ruleX = (contentW - ruleW) / 2;
        int inset = Math.min(10, contentW / 12);
        int textX = inset;
        int textW = Math.max(40, contentW - 2 * inset);
        int cursor = 10;
        List<GuidePageLayout.Line> lines = new ArrayList<>();
        for (int i = 0; i < source.size(); i++) {
            List<GuidePageLayout.Line> one = flow(source.get(i), textX, textW, scale, cursor, 4, measurer);
            lines.addAll(one);
            if (i + 1 < source.size()) {
                cursor = one.isEmpty() ? cursor + advance : one.get(one.size() - 1).y() + advance;
            }
        }
        if (lines.size() <= 2) {
            lines = centeredLines(lines, textX, textW);
        }
        int textBottom = 10 + heightOf(lines, 10);
        List<GuidePageLayout.Line> attributionLines = List.of();
        int bottomRuleY;
        int blockBottom;
        if (attribution != null) {
            int attrY = (lines.isEmpty() ? cursor : textBottom) + 5;
            attributionLines = rightAlignedLines(
                    flow(signedAttribution(attribution), textX, textW, scale, attrY, 4, measurer), textX, textW);
            int attrBottom = attributionLines.isEmpty() ? attrY : attrY + heightOf(attributionLines, attrY);
            bottomRuleY = attrBottom + 8;
            blockBottom = bottomRuleY + 1;
        } else {
            bottomRuleY = textBottom + 8;
            blockBottom = bottomRuleY + 1;
        }
        return new GuidePageLayout.PlacedFlavor(0, 0, contentW, blockBottom, List.copyOf(lines),
                List.copyOf(attributionLines), ruleX, ruleW, 0, bottomRuleY);
    }

    private static PageB placeFlavor(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                     GuidePageLayout.Measurer measurer, Input input, float scale,
                                     int bookX, int bookY, List<List<FtbText.Token>> source,
                                     List<FtbText.Token> attribution, int gapWhenContent, int gapWhenEmpty) {
        List<List<FtbText.Token>> lines = new ArrayList<>(source);
        List<FtbText.Token> signed = attribution;
        while (true) {
            GuidePageLayout.PlacedFlavor flavor = flavorAt(lines, signed, cur.contentW,
                    measurer.lineHeight(scale), measurer, scale);
            int gap = cur.hasContent ? gapWhenContent : gapWhenEmpty;
            int startY = cur.cursor + gap;
            if (startY + flavor.h() <= cur.contentBottom) {
                addFlavor(cur, flavor, startY);
                return cur;
            }
            if (cur.hasContent) {
                cur = newPage(pages, m, measurer, input, scale, bookX, bookY);
                continue;
            }
            // taller than an empty page: shed the signature, then lines from the foot, until it fits
            if (signed != null) {
                signed = null;
                continue;
            }
            if (lines.size() > 1) {
                lines.remove(lines.size() - 1);
                continue;
            }
            addFlavor(cur, flavor, startY);
            return cur;
        }
    }

    private static void addFlavor(PageB cur, GuidePageLayout.PlacedFlavor flavor, int startY) {
        cur.blocks.add(new GuidePageLayout.PlacedFlavor(cur.contentX, startY, flavor.w(), flavor.h(),
                shifted(flavor.lines(), cur.contentX, startY),
                shifted(flavor.attributionLines(), cur.contentX, startY),
                flavor.ruleX() + cur.contentX, flavor.ruleW(), startY, flavor.bottomRuleY() + startY));
        cur.hasContent = true;
        cur.cursor = startY + flavor.h() + 2;
    }

    // ------------------------------------------------------------------------------------------------ related items

    /**
     * The related items at the foot of the text, flowing on: pills fill the page they start on row by row, and a
     * section that does not fit there continues at the top of the next page (divider, label and rows included), so
     * no pill is ever cut off or left unreachable, however many there are.
     */
    private static PageB placeRelated(PageB cur, List<PageB> pages, BookAppearance.Metrics m,
                                      GuidePageLayout.Measurer measurer, Input input, float scale,
                                      int bookX, int bookY, List<GuidePageLayout.Related> next,
                                      List<GuidePageLayout.Related> requires) {
        List<List<GuidePageLayout.Related>> sections = List.of(next, requires);
        PageB page = cur;
        int segStart = page.cursor;
        int segY = segStart;
        int lastBottom = segStart;
        boolean segStarted = false;
        List<GuidePageLayout.Pill> nextPills = new ArrayList<>();
        List<GuidePageLayout.Pill> requiresPills = new ArrayList<>();
        for (int s = 0; s < sections.size(); s++) {
            List<GuidePageLayout.Related> items = sections.get(s);
            int i = 0;
            while (i < items.size()) {
                if (!segStarted) {
                    int pillY = segStart + 20;
                    if (pillY + PILL_H > page.contentBottom && page.hasContent) {
                        page = newPage(pages, m, measurer, input, scale, bookX, bookY);
                        segStart = page.cursor;
                        segY = segStart;
                        lastBottom = segStart;
                        continue;
                    }
                    segY = pillY;
                } else if (segY + PILL_H > page.contentBottom) {
                    finishRelated(page, segStart, lastBottom, nextPills, requiresPills);
                    nextPills.clear();
                    requiresPills.clear();
                    page = newPage(pages, m, measurer, input, scale, bookX, bookY);
                    segStart = page.cursor;
                    segY = segStart;
                    lastBottom = segStart;
                    segStarted = false;
                    continue;
                }
                int cx = page.contentX;
                boolean placed = false;
                while (i < items.size()) {
                    GuidePageLayout.Related item = items.get(i);
                    int w = pillWidth(item, measurer, scale, page.contentW);
                    if (cx > page.contentX && cx + w > page.contentX + page.contentW) {
                        break;
                    }
                    GuidePageLayout.Pill pill = new GuidePageLayout.Pill(item.key(), item.title(), cx, segY, w, PILL_H);
                    (s == 0 ? nextPills : requiresPills).add(pill);
                    cx += w + 4;
                    i++;
                    placed = true;
                }
                if (!placed) {
                    break;
                }
                lastBottom = segY + PILL_H;
                segStarted = true;
                segY = lastBottom + 3;
            }
            if (s == 0 && !requires.isEmpty() && segStarted) {
                segY = lastBottom + 16;
            }
        }
        if (segStarted) {
            finishRelated(page, segStart, lastBottom, nextPills, requiresPills);
        }
        return page;
    }

    /** Seals one page's share of the related items: its rect runs from the divider to its last pill row. */
    private static void finishRelated(PageB page, int segStart, int lastBottom,
                                      List<GuidePageLayout.Pill> nextPills,
                                      List<GuidePageLayout.Pill> requiresPills) {
        int h = Math.max(0, Math.min(lastBottom, page.contentBottom) - segStart);
        page.related = new RelatedBlock(new GuidePageLayout.Rect(page.contentX, segStart, page.contentW, h),
                List.copyOf(nextPills), List.copyOf(requiresPills));
        page.cursor = lastBottom;
        page.hasContent = true;
    }

    private static int pillWidth(GuidePageLayout.Related item, GuidePageLayout.Measurer measurer, float scale, int width) {
        int titleW = Math.max(10, measurer.width(item.title(), scale));
        int statusW = item.badged() ? 4 + PILL_STATUS : 0;
        int w = PILL_PAD + PILL_ICON + 4 + titleW + statusW + 4 + PILL_CHEVRON + PILL_PAD;
        return Math.min(width, w);
    }

    private static int relatedHeight(List<GuidePageLayout.Related> items, GuidePageLayout.Measurer measurer,
                                     float scale, int width) {
        if (items.isEmpty()) {
            return 0;
        }
        int rows = 1;
        int cx = 0;
        for (GuidePageLayout.Related item : items) {
            int w = pillWidth(item, measurer, scale, width);
            if (cx > 0 && cx + w > width) {
                rows++;
                cx = 0;
            }
            cx += w + 4;
        }
        return rows * PILL_H + (rows - 1) * 4;
    }

    private record PillResult(List<GuidePageLayout.Pill> pills, int bottom) {
    }

    private static PillResult pills(List<GuidePageLayout.Related> items, int x, int width, int y,
                                    GuidePageLayout.Measurer measurer, float scale) {
        List<GuidePageLayout.Pill> out = new ArrayList<>(items.size());
        int cx = x;
        int cy = y;
        int lastBottom = y;
        for (GuidePageLayout.Related item : items) {
            int w = pillWidth(item, measurer, scale, width);
            if (cx > x && cx + w > x + width) {
                cx = x;
                cy += PILL_H + 4;
            }
            out.add(new GuidePageLayout.Pill(item.key(), item.title(), cx, cy, w, PILL_H));
            cx += w + 4;
            lastBottom = cy + PILL_H;
        }
        return new PillResult(List.copyOf(out), lastBottom);
    }

    // ------------------------------------------------------------------------------------------------ flow (the one-column page's, kept here)

    private static int heightOf(List<GuidePageLayout.Line> lines, int start) {
        if (lines.isEmpty()) {
            return 0;
        }
        GuidePageLayout.Line last = lines.get(lines.size() - 1);
        return last.y() + last.h() - start;
    }

    private static List<GuidePageLayout.Line> centeredLines(List<GuidePageLayout.Line> lines, int textX, int textW) {
        return shiftedLines(lines, textX, textW, true);
    }

    private static List<GuidePageLayout.Line> rightAlignedLines(List<GuidePageLayout.Line> lines, int textX, int textW) {
        return shiftedLines(lines, textX, textW, false);
    }

    private static List<GuidePageLayout.Line> shiftedLines(List<GuidePageLayout.Line> lines, int textX, int textW,
                                                           boolean centered) {
        List<GuidePageLayout.Line> out = new ArrayList<>(lines.size());
        for (GuidePageLayout.Line line : lines) {
            if (line.pieces().isEmpty()) {
                out.add(line);
                continue;
            }
            int start = Integer.MAX_VALUE;
            int end = Integer.MIN_VALUE;
            for (GuidePageLayout.Piece piece : line.pieces()) {
                start = Math.min(start, piece.x());
                end = Math.max(end, piece.x() + piece.w());
            }
            int shift = centered ? textX + (textW - (end - start)) / 2 - start : textX + textW - end;
            if (shift == 0) {
                out.add(line);
                continue;
            }
            List<GuidePageLayout.Piece> pieces = new ArrayList<>(line.pieces().size());
            for (GuidePageLayout.Piece piece : line.pieces()) {
                pieces.add(new GuidePageLayout.Piece(piece.token(), piece.text(), piece.x() + shift, piece.y(),
                        piece.w(), piece.h(), piece.icon(), piece.tipIcon()));
            }
            out.add(new GuidePageLayout.Line(line.y(), line.h(), List.copyOf(pieces)));
        }
        return out;
    }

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

    /**
     * Flows tokens into lines at {@code x}/{@code width}, exactly as the one-column page does.
     */
    private static List<GuidePageLayout.Line> flow(List<FtbText.Token> tokens, int x, int width, float scale,
                                                   int startY, int leading, GuidePageLayout.Measurer measurer) {
        return GuidePageLayout.flow(tokens, x, width, scale, startY, leading, measurer);
    }
}
