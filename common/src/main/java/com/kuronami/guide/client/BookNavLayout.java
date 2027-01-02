package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

/**
 * Pure-Java chapter navigation layout for board-capable books ({@code BookSpreadIndexScreen}), written to Java 17
 * compatibility so all three version bands share byte-identical arithmetic and can be audited headlessly.
 * <p>
 * Two adaptive modes replace the legacy outer-left icon-only ribbons without shaving a single pixel from the inner
 * spread canvas or the leather frame's corner ornaments:
 * <ol>
 *   <li>{@link Mode#TOP_TABS}: for 1–4 short-named chapters on a sliceable book when all tabs fit along the outer top
 *       leather edge ({@code bookY >= 16} and total tab width {@code <= bookW - 48}).</li>
 *   <li>{@link Mode#DRAWER_SWITCHER}: default workhorse for 5+ chapters, long names, and compact viewports such as
 *       {@code 427x240} — an inline chapter switcher chip {@code [list Title (1/N) ▾]} + {@code ‹ ›} steppers in the
 *       board header, paired with a collapsible full-name chapter drawer ({@code clamp(boardInnerW * 0.44, 152, 204)}px)
 *       and right-aligned utility controls whose width is explicitly reserved so header overlap is structurally zero.</li>
 *   <li>{@link Mode#RIBBON}: legacy outer-edge ribbons, kept only when explicitly requested via
 *       {@code shell.chapter_nav: "ribbon"}.</li>
 * </ol>
 */
final class BookNavLayout {

    static final int TOP_TAB_H = 15;
    static final int TOP_TAB_PROTRUDE = 13;
    static final int TOP_TAB_MIN_BOOK_Y = 14;
    static final int TOP_TAB_GAP = 3;
    static final int TOP_TAB_MARGIN_X = 24;
    static final int TOP_TAB_MIN_W = 40;
    static final int HEADER_BTN = 18;
    static final int HEADER_STEPPER_W = 14;
    static final int HEADER_GAP = 3;
    static final int DRAWER_MIN_W = 152;
    static final int DRAWER_MAX_W = 204;
    static final int DRAWER_HEADER_H = 20;
    static final int DRAWER_ROW_H = 18;
    static final int DRAWER_ROW_GAP = 2;
    static final int DRAWER_SECTION_H = 15;
    static final int DRAWER_PAD = 6;
    static final int INDEX_LABEL_MIN_INNER_W = 340;
    static final int PIN_MIN_BOOK_W = 600;
    static final int PIN_MIN_CHAPTERS = 7;

    private BookNavLayout() {
    }

    enum Mode {
        TOP_TABS,
        DRAWER_SWITCHER,
        RIBBON
    }

    /** Normalized {@code shell.chapter_nav} value ({@code auto}, {@code top_tabs}, {@code drawer}, or {@code ribbon}). */
    static String normalizeChapterNav(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "auto";
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if ("top_tabs".equals(norm) || "drawer".equals(norm) || "ribbon".equals(norm) || "auto".equals(norm)) {
            return norm;
        }
        return "auto";
    }

    /** Minimal chapter descriptor for pure navigation layout and headless auditing. */
    record ChapterItem(String id, String title, @Nullable String section, boolean groupDivider,
                       boolean locked, int softState, @Nullable String progressLabel) {
        ChapterItem(String id, String title, @Nullable String section, boolean groupDivider) {
            this(id, title, section, groupDivider, false, 0, null);
        }
    }

    /** One outer-top paper tab protruding above the leather binding ({@code bookY - 14 .. bookY + 2}). */
    record TopTab(int index, String chapterId, int x, int y, int w, int h, boolean selected, boolean locked) {
    }

    /** Computed board header and outer-top tab geometry. All rects live in logical book coordinates. */
    record HeaderPlan(Mode mode, List<TopTab> topTabs,
                      @Nullable GuidePageLayout.Rect back,
                      @Nullable GuidePageLayout.Rect library,
                      @Nullable GuidePageLayout.Rect switcher,
                      @Nullable GuidePageLayout.Rect prevChapter,
                      @Nullable GuidePageLayout.Rect nextChapter,
                      @Nullable GuidePageLayout.Rect indexToggle,
                      boolean indexToggleLabel,
                      @Nullable GuidePageLayout.Rect search,
                      @Nullable GuidePageLayout.Rect settings,
                      GuidePageLayout.Rect titleArea) {
    }

    /** One row inside the full-chapter drawer: either a chapter entry ({@code chapterId != null}) or a section/divider. */
    record DrawerRow(int chapterIndex, @Nullable String chapterId, @Nullable String sectionLabel,
                     int x, int y, int w, int h) {
    }

    /** Geometry for the collapsible (or wide-screen pinnable) full-chapter drawer inside the board canvas. */
    record DrawerPlan(int x, int y, int w, int h,
                      @Nullable GuidePageLayout.Rect pinButton,
                      int contentTop, int contentBottom, int contentHeight, int maxScroll,
                      List<DrawerRow> rows, boolean canPin) {
    }

    /** Width of one outer-top paper tab: 12px icon + gap + full chapter name + horizontal padding. */
    static int topTabWidth(String title, ToIntFunction<String> measure) {
        String safe = title == null ? "" : title;
        int tw = Math.max(0, measure.applyAsInt(safe));
        return Math.max(TOP_TAB_MIN_W, 12 + 4 + tw + 12);
    }

    /** Sum of all outer-top tab widths plus inter-tab gaps. */
    static int totalTopTabsWidth(List<ChapterItem> chapters, ToIntFunction<String> measure) {
        if (chapters == null || chapters.isEmpty()) {
            return 0;
        }
        int sum = 0;
        for (int i = 0; i < chapters.size(); i++) {
            if (i > 0) {
                sum += TOP_TAB_GAP;
            }
            sum += topTabWidth(chapters.get(i).title(), measure);
        }
        return sum;
    }

    /**
     * Chooses the active navigation mode for a board screen. Outer top tabs activate only when the chapter count is
     * 1–4, every tab's full title fits within {@code bookW - 48}, {@code bookY >= 16}, and the book uses the sliceable
     * standard sheet.
     */
    static Mode resolveMode(@Nullable String requestedNav, List<ChapterItem> chapters, int bookW, int bookY,
                            boolean sliceable, ToIntFunction<String> measure) {
        String nav = normalizeChapterNav(requestedNav);
        if ("ribbon".equals(nav)) {
            return Mode.RIBBON;
        }
        if ("drawer".equals(nav)) {
            return Mode.DRAWER_SWITCHER;
        }
        int count = chapters == null ? 0 : chapters.size();
        if (count >= 1 && count <= 4 && sliceable && bookY >= TOP_TAB_MIN_BOOK_Y && bookW > 48) {
            int totalW = totalTopTabsWidth(chapters, measure);
            if (totalW <= bookW - 48) {
                return Mode.TOP_TABS;
            }
        }
        return Mode.DRAWER_SWITCHER;
    }

    /**
     * Lays out outer-top tabs (when in {@link Mode#TOP_TABS}) and the single-row board header with strict right-side
     * utility width reservation so switcher/title elements never overlap utility buttons at any viewport width.
     */
    static HeaderPlan layoutHeader(@Nullable String requestedNav, List<ChapterItem> chapters, int selectedIndex,
                                   int bookX, int bookY, int bookW, int headerLeftX, int headerRightX, int headerY,
                                   boolean sliceable, boolean showBack, boolean showLibrary,
                                   boolean showIndexToggle, boolean showSearch, boolean showSettings,
                                   @Nullable String indexLabel, ToIntFunction<String> measure) {
        List<ChapterItem> safeChapters = chapters == null ? List.of() : chapters;
        Mode mode = resolveMode(requestedNav, safeChapters, bookW, bookY, sliceable, measure);
        int boardInnerW = Math.max(0, headerRightX - headerLeftX);

        List<TopTab> topTabs = List.of();
        if (mode == Mode.TOP_TABS && !safeChapters.isEmpty()) {
            List<TopTab> built = new ArrayList<>(safeChapters.size());
            int tx = bookX + TOP_TAB_MARGIN_X;
            int ty = bookY - TOP_TAB_PROTRUDE;
            for (int i = 0; i < safeChapters.size(); i++) {
                ChapterItem ch = safeChapters.get(i);
                int tw = topTabWidth(ch.title(), measure);
                built.add(new TopTab(i, ch.id(), tx, ty, tw, TOP_TAB_H, i == selectedIndex, ch.locked()));
                tx += tw + TOP_TAB_GAP;
            }
            topTabs = List.copyOf(built);
        }

        int leftCursor = headerLeftX;
        GuidePageLayout.Rect back = null;
        if (showBack) {
            back = new GuidePageLayout.Rect(leftCursor, headerY, HEADER_BTN, HEADER_BTN);
            leftCursor += HEADER_BTN + HEADER_GAP;
        }
        GuidePageLayout.Rect library = null;
        if (showLibrary && leftCursor + HEADER_BTN < headerRightX - 24) {
            library = new GuidePageLayout.Rect(leftCursor, headerY, HEADER_BTN, HEADER_BTN);
            leftCursor += HEADER_BTN + HEADER_GAP;
        }

        // Right-aligned utilities reserved first (unless ribbon mode places them on the outer right edge).
        int rightCursor = headerRightX;
        GuidePageLayout.Rect settings = null;
        GuidePageLayout.Rect search = null;
        GuidePageLayout.Rect indexToggle = null;
        boolean indexToggleLabel = false;
        if (mode != Mode.RIBBON) {
            if (showSettings && rightCursor - HEADER_BTN > leftCursor + 40) {
                rightCursor -= HEADER_BTN;
                settings = new GuidePageLayout.Rect(rightCursor, headerY, HEADER_BTN, HEADER_BTN);
                rightCursor -= HEADER_GAP;
            }
            if (showSearch && rightCursor - HEADER_BTN > leftCursor + 40) {
                rightCursor -= HEADER_BTN;
                search = new GuidePageLayout.Rect(rightCursor, headerY, HEADER_BTN, HEADER_BTN);
                rightCursor -= HEADER_GAP;
            }
            if (showIndexToggle) {
                String lbl = indexLabel == null ? "" : indexLabel.trim();
                boolean wantLabel = boardInnerW >= INDEX_LABEL_MIN_INNER_W && !lbl.isEmpty();
                int toggleW = wantLabel ? (12 + 4 + measure.applyAsInt(lbl) + 10) : HEADER_BTN;
                if (wantLabel && rightCursor - toggleW <= leftCursor + 88) {
                    wantLabel = false;
                    toggleW = HEADER_BTN;
                }
                if (rightCursor - toggleW > leftCursor + 28) {
                    rightCursor -= toggleW;
                    indexToggle = new GuidePageLayout.Rect(rightCursor, headerY, toggleW, HEADER_BTN);
                    indexToggleLabel = wantLabel;
                    rightCursor -= HEADER_GAP;
                }
            }
        }

        int middleRoom = Math.max(0, rightCursor - leftCursor);
        GuidePageLayout.Rect switcher = null;
        GuidePageLayout.Rect prevChapter = null;
        GuidePageLayout.Rect nextChapter = null;
        GuidePageLayout.Rect titleArea;

        if (mode == Mode.DRAWER_SWITCHER && safeChapters.size() >= 2 && middleRoom >= 56) {
            int sel = Math.max(0, Math.min(selectedIndex, safeChapters.size() - 1));
            String selTitle = safeChapters.get(sel).title();
            String counter = " (" + (sel + 1) + "/" + safeChapters.size() + ")";
            int steppersW = HEADER_STEPPER_W * 2 + 2 + HEADER_GAP;
            boolean showSteppers = middleRoom >= 96;
            int maxSwitcherW = showSteppers ? Math.max(48, middleRoom - steppersW) : middleRoom;
            // [pad 5] [icon 8] [gap 4] [bold title + counter] [gap 4] [caret 7] [pad 4]
            String safeTitle = selTitle == null ? "" : selTitle;
            int boldTitleW = Math.max(measure.applyAsInt(safeTitle) + Math.max(4, safeTitle.length()),
                    measure.applyAsInt("§l" + safeTitle));
            int prefW = 5 + 8 + 4 + boldTitleW + measure.applyAsInt(counter) + 4 + 7 + 6;
            int switcherW = Math.max(48, Math.min(prefW, maxSwitcherW));
            switcher = new GuidePageLayout.Rect(leftCursor, headerY, switcherW, HEADER_BTN);
            int afterSwitcher = switcher.right() + HEADER_GAP;
            if (showSteppers && afterSwitcher + HEADER_STEPPER_W * 2 + 2 <= rightCursor) {
                prevChapter = new GuidePageLayout.Rect(afterSwitcher, headerY, HEADER_STEPPER_W, HEADER_BTN);
                nextChapter = new GuidePageLayout.Rect(prevChapter.right() + 2, headerY, HEADER_STEPPER_W, HEADER_BTN);
            }
            titleArea = switcher;
        } else {
            titleArea = new GuidePageLayout.Rect(leftCursor, headerY, middleRoom, HEADER_BTN);
        }

        return new HeaderPlan(mode, topTabs, back, library, switcher, prevChapter, nextChapter,
                indexToggle, indexToggleLabel, search, settings, titleArea);
    }

    /** Whether a book on this screen qualifies for optional drawer pinning (wide viewport + 7+ chapters). */
    static boolean canPinDrawer(int bookW, int chapterCount) {
        return bookW >= PIN_MIN_BOOK_W && chapterCount >= PIN_MIN_CHAPTERS;
    }

    /**
     * Lays out the full-chapter list drawer anchored inside the left edge of the board canvas. Width stays within
     * {@code clamp(boardInnerW * 0.44, 152, 204)} (bounded inside {@code boardInnerW - 12} on extreme viewports).
     */
    static DrawerPlan layoutDrawer(List<ChapterItem> chapters, int canvasX, int canvasY, int canvasW, int canvasH,
                                   int bookW) {
        List<ChapterItem> safe = chapters == null ? List.of() : chapters;
        int desired = Math.max(DRAWER_MIN_W, Math.min(DRAWER_MAX_W, Math.round(canvasW * 0.44f)));
        int w = Math.max(96, Math.min(desired, Math.max(96, canvasW - 12)));
        int h = Math.max(40, canvasH);
        boolean canPin = canPinDrawer(bookW, safe.size());
        GuidePageLayout.Rect pinButton = canPin
                ? new GuidePageLayout.Rect(canvasX + w - 18, canvasY + 2, 16, 16)
                : null;

        int contentTop = canvasY + DRAWER_HEADER_H + 2;
        int contentBottom = canvasY + h - DRAWER_PAD;
        int rowX = canvasX + DRAWER_PAD;
        int rowW = Math.max(24, w - DRAWER_PAD * 2 - 4); // 4px reserved for quiet scrollbar when scrollable
        int y = contentTop;
        List<DrawerRow> rows = new ArrayList<>(safe.size() + 4);
        String prevSection = null;
        for (int i = 0; i < safe.size(); i++) {
            ChapterItem ch = safe.get(i);
            String sec = ch.section() == null ? null : ch.section().trim();
            if (sec != null && sec.isEmpty()) {
                sec = null;
            }
            if (sec != null && !sec.equals(prevSection)) {
                rows.add(new DrawerRow(-1, null, sec, rowX, y, rowW, DRAWER_SECTION_H));
                y += DRAWER_SECTION_H + 1;
                prevSection = sec;
            } else if (i > 0 && ch.groupDivider()) {
                rows.add(new DrawerRow(-1, null, null, rowX, y, rowW, 7));
                y += 8;
            }
            rows.add(new DrawerRow(i, ch.id(), null, rowX, y, rowW, DRAWER_ROW_H));
            y += DRAWER_ROW_H + DRAWER_ROW_GAP;
        }
        int contentH = Math.max(0, y - contentTop);
        int viewH = Math.max(1, contentBottom - contentTop);
        int maxScroll = Math.max(0, contentH - viewH);
        return new DrawerPlan(canvasX, canvasY, w, h, pinButton, contentTop, contentBottom, contentH,
                maxScroll, List.copyOf(rows), canPin);
    }

    /** True when any two non-null header rectangles or top tabs overlap horizontally, for automated audits. */
    static boolean hasOverlap(HeaderPlan plan) {
        if (plan == null) {
            return false;
        }
        List<GuidePageLayout.Rect> rects = new ArrayList<>();
        addIfNonNull(rects, plan.back());
        addIfNonNull(rects, plan.library());
        if (plan.switcher() != null) {
            rects.add(plan.switcher());
        } else if (plan.titleArea() != null && plan.titleArea().w() > 0) {
            rects.add(plan.titleArea());
        }
        addIfNonNull(rects, plan.prevChapter());
        addIfNonNull(rects, plan.nextChapter());
        addIfNonNull(rects, plan.indexToggle());
        addIfNonNull(rects, plan.search());
        addIfNonNull(rects, plan.settings());
        for (int i = 0; i < rects.size(); i++) {
            GuidePageLayout.Rect a = rects.get(i);
            for (int j = i + 1; j < rects.size(); j++) {
                GuidePageLayout.Rect b = rects.get(j);
                if (intersects(a, b)) {
                    return true;
                }
            }
        }
        List<TopTab> tabs = plan.topTabs();
        for (int i = 0; i < tabs.size(); i++) {
            TopTab a = tabs.get(i);
            for (int j = i + 1; j < tabs.size(); j++) {
                TopTab b = tabs.get(j);
                if (a.x() < b.x() + b.w() && a.x() + a.w() > b.x()
                        && a.y() < b.y() + b.h() && a.y() + a.h() > b.y()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addIfNonNull(List<GuidePageLayout.Rect> out, @Nullable GuidePageLayout.Rect r) {
        if (r != null && r.w() > 0 && r.h() > 0) {
            out.add(r);
        }
    }

    private static boolean intersects(GuidePageLayout.Rect a, GuidePageLayout.Rect b) {
        return a.x() < b.x() + b.w() && a.x() + a.w() > b.x()
                && a.y() < b.y() + b.h() && a.y() + a.h() > b.y();
    }
}
