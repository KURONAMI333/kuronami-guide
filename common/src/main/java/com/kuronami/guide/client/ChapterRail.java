package com.kuronami.guide.client;

import com.kuronami.guide.progress.PlayerProgress;
import com.kuronami.guide.team.TeamView;
import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.progress.ProgressRules.State;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The chapter rail (Guide Phase 2 Wave 2B): the hover-opening list on the left edge of {@link ProgressScreen}.
 * It owns the rail filter text and box, the rows built from the current progress, the open/closed slide, the
 * list scroll and the beside-the-rail tips. The screen owns the chapters themselves, the search that can open
 * every folded group, and what selecting a chapter does; this class reaches those through {@link Host}.
 * <p>
 * The selected chapter row wears the quiet overlay pill with bright text (never a filled accent band), the
 * closed rail is the 24px icon column of {@link TreeLayout#railClosedWidth()}, and the filter field is a 1px
 * hairline frame that only brightens to the focus colour while it has the keyboard.
 */
final class ChapterRail {

    /** What the tree screen gives the rail. */
    interface Host {
        ClientModel model();

        /** The chapters the rail may list; a screen scoped to one book narrows this, indexOf still maps to the model. */
        default List<ClientModel.Chapter> chapters() {
            ClientModel m = model();
            return m == null ? List.of() : m.chapters;
        }

        int chapterIndex();

        /** Whether the quest search has text (it opens every folded group and badges the rows with hit counts). */
        boolean searching();

        /** How many search matches a chapter holds, for its row while searching. */
        int matchHits(String chapterId);

        void selectChapter(int index);

        void addButton(int x, int y, int w, int h, Runnable run);

        String trim(String s, int w);

        Font font();

        ProgressScreen screen();

        int width();

        int height();

        /** Dev tour only: holds the list open without the pointer over it. */
        boolean tourRailOpen();

        /** Blurs the quest search field (the rail filter is taking the keyboard). */
        void blurSearchBox();

        /** Puts the keyboard in the rail filter field. */
        void focusFilterBox();
    }

    /** Closed width of the chapter list: one column of icons. */
    static final int CLOSED_WIDTH = TreeLayout.railClosedWidth();
    private static final int RAIL_OPEN_MIN = 120;
    private static final int RAIL_ROW = 14;
    /** Icon size in a row: 0.75 of an item, whole screen pixels per item pixel at GUI scale 4. */
    private static final int RAIL_ICON = 12;
    /** Left edge of a row's icon and of its label. */
    private static final int RAIL_ICON_X = 10;
    private static final int RAIL_TEXT_X = RAIL_ICON_X + RAIL_ICON + 6;
    /** Height of the filter field's EditBox; its box is drawn taller around it. */
    private static final int EDIT_H = 9;
    /** Top of the search row: inside the rail's panel (which starts at 4) by the same inset as the rows' sides. */
    private static final int RAIL_TOP = 8;
    /** The rail's first row is the search; the chapter list starts under it. */
    private static final int SEARCH_H = 18;
    private static final int RAIL_LIST_TOP = RAIL_TOP + SEARCH_H + Ui.S1;
    /** Height of a group header row in the rail; chapter rows are {@link #RAIL_ROW}. */
    private static final int HEADER_H = 14;
    /** Room above a group header that follows a row, then its 1px divider; the header itself keeps {@link #HEADER_H}. */
    private static final int GROUP_GAP = 8;
    private static final int GROUP_LINE = 1;
    /** A chapter inside a group steps right by this much while the list is open, with a guide line at its old icon. */
    private static final int GROUP_INDENT = 10;
    /** The divider under the pinned block: room above the line and below it. */
    private static final int PIN_SEP_ABOVE = 5;
    private static final int PIN_SEP_BELOW = 6;
    /** The shorter divider kept while the list is folded to the icon column. */
    private static final int PIN_SEP_FOLDED = 7;
    /** The divider above the footer rows. */
    private static final int RAIL_FOOT_SEP = Ui.S1;
    /** Width of the cross that empties a field, and of the room it is given at the field's right edge. */
    private static final int FIELD_CLEAR = 12;
    private static final float RAIL_MS = 180;
    private static final float OVERLAY_Z = Tiles.OVERLAY_Z;

    /**
     * The chapter list's own filter (2026-10-20, the player: the field at the top of the list looked like it searched
     * the list, so it now does). Kept apart from the quest search: it only narrows the rows shown there. Kept while
     * the game runs so reopening the screen keeps the filter.
     */
    static String filter = "";

    private final Host host;
    private net.minecraft.client.gui.components.EditBox railBox;
    /** The rail field's hit area (x, y, w, h), set every frame by {@link #renderRailField}. */
    private int[] railRect = new int[4];
    /** The rail field's clear cross, drawn only while it has text; width 0 means it is not there. */
    private int[] railClearRect = new int[4];
    /** The chapters the rail lists after its filter (all of them when the field is empty). */
    private final List<ClientModel.Chapter> railShown = new ArrayList<>();
    /** Chapters listed in the rail (chapters hidden as a whole are left out). */
    private final List<ClientModel.Chapter> railChapters = new ArrayList<>();
    /** The rail's rows: the pinned block (tiles while open, icons while folded), a header before the first chapter
     * of each titled group, then the chapter rows. */
    private final List<RailRow> railRows = new ArrayList<>();
    /** Pinned chapters in pin order, for the tile strip while the list is open. */
    private final List<ClientModel.Chapter> railPinned = new ArrayList<>();
    private final Map<String, Integer> badges = new LinkedHashMap<>();
    /** done, visible, hidden node counts per chapter. */
    private final Map<String, int[]> chapterCounts = new LinkedHashMap<>();
    /** Chapters whose nodes carry a task or a reward; a pure reading chapter shows no count and no tick. */
    private final Map<String, Boolean> chapterContent = new LinkedHashMap<>();
    /** Per chapter, quests "claim all" would take: rewards waiting, no choice to make, not excluded by the pack. */
    private final Map<String, Integer> claimable = new HashMap<>();
    private int doneTotal;
    private int questTotal;
    /** Open width of the chapter list: as wide as its longest name needs (ATM10's names were cut to "Chapter 2:..."). */
    private int railOpenW = RAIL_OPEN_MIN;
    private int railWidest;
    /** Chapter list scroll in GUI px: shown value easing to the target the wheel sets. */
    private float railScroll;
    private float railScrollTarget;
    private float railT;
    /** The locked-chapter hint: drawn beside the rail row, not at the pointer, so it never covers the name. */
    private List<Component> railTip;
    private int railTipX;
    private int railTipY;
    /** Open at the chapter list only, with no chapter entered (a locked chapter's hint is read in the rail). */
    private boolean railOnly;
    /** Pin version the rows were built from: pinning reorders them without any progress changing. */
    private int builtPins = -1;
    /** Whether the rows were built for the open list: the pinned block is a tile strip while open, icons while folded. */
    private boolean builtExpanded;
    /** Set by {@link #collapse}: the rail stays folded until the pointer comes back over it. */
    private boolean heldClosed;
    /** Temporary 24px yield while a QuickCard is open on screens below 720px; auto-restores when the card closes. */
    private boolean yieldedForCard;
    /** Preserves an intentional pre-yield collapse (e.g. search focus) across QuickCard open/close. */
    private boolean heldClosedBeforeYield;
    /** Last active chapter automatically scrolled into view so opening on a deep chapter keeps it visible in the rail. */
    private String lastFollowedChapterId;
    /** Whether the rows were built while searching: a search opens every folded group so its matches show. */
    private boolean builtSearching;
    /** The filter text the rows were last built for, part of the rebuild key. */
    private String builtFilter = "";
    private PlayerProgress builtFor;
    private ClientModel builtModel;

    ChapterRail(Host host) {
        this.host = host;
    }

    /** What kind of entry a rail row is. */
    private enum RowKind {
        /** The pinned chapters as a horizontal strip of icon tiles (only while the list is open). */
        PIN_TILES,
        /** The divider under the pinned block while the list is folded to the icon column. */
        PIN_SEP,
        /** A group's name, folding the group under it. */
        HEADER,
        /** A chapter. */
        CHAPTER
    }

    /**
     * A rail entry: the pinned tile strip, the divider under the pinned icons, a group's header (title while open, a
     * divider while closed) or a chapter row. {@code chapter} is null unless the row is a chapter, and {@code fold} is
     * the key a header click folds, as FTB Quests' chapter list does. {@code spaced} keeps 8px and a thin divider above
     * a header that follows another row; {@code grouped} marks a chapter inside a group, indented while open.
     */
    private record RailRow(RowKind kind, ClientModel.Chapter chapter, Component header, String fold,
                           boolean spaced, boolean grouped) {
        boolean isHeader() {
            return kind == RowKind.HEADER;
        }

        boolean isChapter() {
            return kind == RowKind.CHAPTER;
        }

        boolean isPinTiles() {
            return kind == RowKind.PIN_TILES;
        }

        boolean isPinSep() {
            return kind == RowKind.PIN_SEP;
        }
    }


    // ------------------------------------------------------------------ accessors for the screen's dispatch

    boolean only() {
        return railOnly;
    }

    void setOnly(boolean only) {
        railOnly = only;
    }

    EditBox filterBox() {
        return railBox;
    }

    int[] fieldRect() {
        return railRect;
    }

    int[] clearRect() {
        return railClearRect;
    }

    /** Focus in or out of the filter field, null-safe before {@link #initFilterBox}. */
    void setFilterFocused(boolean focused) {
        if (railBox != null) {
            railBox.setFocused(focused);
        }
    }

    /** Chapters listed in the rail (hidden-as-a-whole chapters left out), for chapter cycling. */
    List<ClientModel.Chapter> chapters() {
        return railChapters;
    }

    /** Quests "claim all" would take in a chapter, for the title row's claim button. */
    int claimableOf(String chapterId) {
        return claimable.getOrDefault(chapterId, 0);
    }

    List<Component> tip() {
        return railTip;
    }

    int tipX() {
        return railTipX;
    }

    int tipY() {
        return railTipY;
    }

    void clearTip() {
        railTip = null;
    }

    void resetScroll() {
        railScroll = 0;
        railScrollTarget = 0;
    }

    /** Right edge of the rail as currently drawn (it opens to {@code railOpenW} on hover). */
    int railRight() {
        return widthNow() + 4;
    }

    /** How far open the rail is: 0 folded to the icon column, 1 fully open. */
    float openProgress() {
        return railT;
    }

    /** The rail's width when fully open, for a caller deciding whether the card still fits beside it. */
    int expandedWidth() {
        return railOpenW;
    }

    /**
     * Folds the rail back to its icon column (2026-12-07, the player: opening the details card on a narrow screen
     * left three panels fighting for the same edge). It also lets go of the filter field's keyboard, and the rail stays
     * folded until the pointer comes back over it, so a click on the map that opened the card is not undone by the
     * pointer sitting where the rail used to be.
     */
    void collapse() {
        railOnly = false;
        heldClosed = true;
        if (railBox != null) {
            railBox.setFocused(false);
        }
    }

    /**
     * The rail's drawn width, following the hover slide. Drawing and hit tests share this, so the pin slot at a
     * row's right end is where it looks, also mid-slide.
     */
    int widthNow() {
        return (int) Mth.lerp(ease(railT), CLOSED_WIDTH, railOpenW);
    }

    private static float ease(float t) {
        float u = 1 - t;
        return 1 - u * u * u;
    }

    private static int lerpColor(int a, int b, float t) {
        int r = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 255;
            int cb = (b >>> shift) & 255;
            r |= ((int) (ca + (cb - ca) * t) & 255) << shift;
        }
        return r;
    }

    // ------------------------------------------------------------------ setup and per-frame state

    /** The filter field's box, created by the screen's {@code init()} (a resource reload calls it again). */
    EditBox initFilterBox(Font font) {
        railBox = new net.minecraft.client.gui.components.EditBox(font, 0, 8, 120 - 2 * Ui.S2, EDIT_H,
                Component.translatable("screen.kuronami_guide.find_chapter"));
        // drawn by renderRailField, not vanilla's black box with a grey border
        railBox.setBordered(false);
        railBox.setHint(Component.translatable("screen.kuronami_guide.find_chapter").withStyle(net.minecraft.ChatFormatting.GRAY));
        railBox.setMaxLength(64);
        railBox.setValue(filter);
        railBox.setResponder(v -> {
            filter = v;
            railScrollTarget = 0;
        });
        return railBox;
    }

    /** Icon, gaps and a count beside the longest name, within half the screen: names stay on one line. */
    void prepare(int screenW) {
        railOpenW = TreeLayout.railOpenWidth(screenW, railWidest, RAIL_TEXT_X, Ui.S1 + Ui.S2);
    }

    /** Temporarily yields a docked rail to its 24px icon column while a QuickCard is open below 720px. */
    void setYieldedForCard(boolean yield) {
        if (this.yieldedForCard == yield) {
            return;
        }
        this.yieldedForCard = yield;
        if (yield) {
            heldClosedBeforeYield = heldClosed;
            if (railBox != null) {
                railBox.setFocused(false);
            }
        } else {
            heldClosed = heldClosedBeforeYield;
        }
    }

    /** Whether the rail is actively docked open (reserving its width for the map & header). */
    boolean isDockedOpen() {
        return !yieldedForCard && !heldClosed && ClientConfig.keepRailOpenForWidth(host.width());
    }

    /** Scrolls the list once when the active chapter changes so the selected chapter row (and its progress bar) stays visible. */
    void ensureChapterVisible(@org.jetbrains.annotations.Nullable String chapterId) {
        if (chapterId == null || chapterId.equals(lastFollowedChapterId) || railRows.isEmpty()) {
            return;
        }
        int ry = 0;
        for (RailRow row : railRows) {
            int h = railRowHeight(row);
            if (row.isChapter() && row.chapter().id.equals(chapterId)) {
                lastFollowedChapterId = chapterId;
                int listH = Math.max(1, railListBottom() - RAIL_LIST_TOP);
                if (ry < railScrollTarget || ry + h > railScrollTarget + listH) {
                    float want = Mth.clamp(ry - Math.max(0, (listH - h) / 2f), 0, railMaxScroll());
                    railScroll = want;
                    railScrollTarget = want;
                }
                return;
            }
            ry += h;
        }
    }

    /** The hover slide: timed, not stepped per frame, so it is the same smooth 180ms at any frame rate. */
    void tick(int mouseX, int mouseY, float dt) {
        boolean overRail = mouseX < (!heldClosed && !yieldedForCard && railT > 0.5f ? railOpenW : CLOSED_WIDTH) + 8;
        if (overRail && !yieldedForCard) {
            // the pointer is back on the rail: a collapse asked for by the card no longer holds it shut
            heldClosed = false;
        }
        boolean hold = !heldClosed && !yieldedForCard
                && (railOnly || host.tourRailOpen() || ClientConfig.keepRailOpenForWidth(host.width()));
        boolean wantOpen = hold || (overRail && !yieldedForCard) || (railBox != null && railBox.isFocused());
        railT = hold ? 1
                : Mth.clamp(railT + (wantOpen ? dt : -dt) / RAIL_MS, 0, 1);
    }

    /** Whether the rows already reflect this progress, model, pin version, search and filter. */
    boolean isCurrent(PlayerProgress p, ClientModel m, boolean searching) {
        return p == builtFor && m == builtModel && builtPins == ClientConfig.railPinVersion()
                && builtExpanded == (railT > 0.6f)
                && builtSearching == searching && builtFilter.equals(filter);
    }


    // ------------------------------------------------------------------ derived rows

    private static boolean progressCountShown(@org.jetbrains.annotations.Nullable ClientModel m,
                                              ClientModel.Chapter c) {
        if (m == null || c == null) {
            return true;
        }
        ClientModel.BookFeatures features = m.featuresForChapter(c);
        return features == null || features.progressBar();
    }

    /** Rebuilds the badges, counts and rows from the progress (the screen decides when, via {@link #isCurrent}). */
    void rebuild(ClientModel m, Font font, boolean searching) {
        builtFor = ClientProgress.progress();
        builtModel = m;
        builtPins = ClientConfig.railPinVersion();
        builtExpanded = railT > 0.6f;
        builtSearching = searching;
        builtFilter = filter;

        badges.clear();
        chapterCounts.clear();
        chapterContent.clear();
        claimable.clear();
        doneTotal = 0;
        questTotal = 0;
        railChapters.clear();
        railRows.clear();
        railPinned.clear();
        railWidest = 0;
        for (ClientModel.Chapter c : host.chapters()) {
            boolean locked = ClientProgress.chapterLocked(c.id);
            if (!ClientProgress.chapterAlwaysHidden(c.id)) {
                // a locked chapter stays in the list, greyed with the pack's hint, instead of vanishing
                railChapters.add(c);
            }
            int done = 0;
            int badge = 0;
            int shown = 0;
            int hidden = 0;
            boolean content = false;
            for (ClientModel.Node n : c.nodes.values()) {
                if (QuestBand.has(n, c)) {
                    // a node a player can work on; a pure reading chapter has none, so its row shows no count or tick
                    content = true;
                }
                if (!ClientProgress.visible(n.key)) {
                    hidden++;
                    continue;
                }
                shown++;
                State s = ClientProgress.state(n.key);
                if (s == State.DONE || s == State.CLAIM) {
                    // completed, rewards waiting or not
                    done++;
                }
                if (c.skills) {
                    continue;
                }
                if (!locked && !n.optional) {
                    questTotal++;
                    if (s == State.DONE || s == State.CLAIM) {
                        doneTotal++;
                    }
                }
                if (!locked && s == State.CLAIM) {
                    badge++;
                    if (!n.needsChoice() && !n.excludeFromClaimAll) {
                        claimable.merge(c.id, 1, Integer::sum);
                    }
                }
            }
            if (c.skills) {
                badge = ClientProgress.points(c.id);
                if (badge <= 0 || !hasTakeable(c)) {
                    badge = 0;
                }
            }
            if (locked) {
                badge = 0;
            }
            badges.put(c.id, badge);
            chapterCounts.put(c.id, new int[]{done, shown, hidden});
            chapterContent.put(c.id, content);
            if (!ClientProgress.chapterAlwaysHidden(c.id)) {
                // the name and what sits right of it in its row (a count like "12/127", or a badge): the open list is
                // as wide as the widest of these, so a name is cut only when the list hits its limit. A chapter in a
                // group also carries the 10px indent it wears while the list is open.
                int right = badge > 0 ? Math.max(Ui.BADGE_H, Ui.textWidth(font, String.valueOf(badge)) + 4) + 4
                        : !c.skills && (!content || !progressCountShown(m, c)) ? 0
                        : Ui.textWidth(font, done + "/" + shown) + 6;
                int indent = c.group != null && m.groupTitle(c) != null ? GROUP_INDENT : 0;
                railWidest = Math.max(railWidest, Ui.textWidth(font, c.title) + right + indent);
            }
        }
        // the footer rows under the list carry names too while the rail is open (collect-all with its waiting
        // count beside it, the party, the emergency button, settings): the open rail is as wide as the widest
        // of those as well, or "collect all" is cut to an ellipsis at exactly the width its badge leaves it
        int waiting = ClientProgress.claimableCount();
        int footBadge = waiting > 0 ? Math.max(Ui.BADGE_H, Ui.textWidth(font, String.valueOf(waiting)) + 4) + 4 : 0;
        railWidest = Math.max(railWidest, Ui.textWidth(font,
                Component.translatable("screen.kuronami_guide.collect_all").getString()) + footBadge);
        if (partyRow()) {
            railWidest = Math.max(railWidest, Ui.textWidth(font, ClientTeam.title().getString()));
        }
        if (emergencyRow()) {
            railWidest = Math.max(railWidest, Ui.textWidth(font,
                    Component.translatable("screen.kuronami_guide.emergency").getString()));
        }
        railWidest = Math.max(railWidest, Ui.textWidth(font,
                Component.translatable("screen.kuronami_guide.settings").getString()));

        // the rail's filter: a chapter stays when its own name or its group's name contains the text; a group with no
        // chapter left simply never gets its header, and while filtering no group is folded shut (the player)
        railShown.clear();
        String text = filter.toLowerCase(java.util.Locale.ROOT).trim();
        for (ClientModel.Chapter c : railChapters) {
            if (text.isEmpty() || chapterMatchesFilter(m, c, text)) {
                railShown.add(c);
            }
        }
        // pinned chapters form their own block at the top, in pin order: quick access to the few a player works in.
        // Open, the block is the Arc-style strip of icon tiles; folded, the same chapters stay in the icon column and a
        // thin divider closes the block, so a pinned icon is not read as one of the groupless chapters below it.
        List<ClientModel.Chapter> pinnedRail = new ArrayList<>();
        for (String id : ClientConfig.railPinned()) {
            for (ClientModel.Chapter c : railShown) {
                if (c.id.equals(id)) {
                    pinnedRail.add(c);
                    break;
                }
            }
        }
        railPinned.addAll(pinnedRail);
        if (!pinnedRail.isEmpty()) {
            if (builtExpanded) {
                railRows.add(new RailRow(RowKind.PIN_TILES, null, null, null, false, false));
            } else {
                for (ClientModel.Chapter c : pinnedRail) {
                    railRows.add(new RailRow(RowKind.CHAPTER, c, null, null, false, false));
                }
                railRows.add(new RailRow(RowKind.PIN_SEP, null, null, null, false, false));
            }
        }
        // chapters are sorted by group order, so a group's chapters are contiguous: drop its header before the first.
        // A group without a title (or chapters with no group) simply gets no header, keeping the old rail. A header
        // that follows another row takes 8px and a thin divider first, so groups read as blocks rather than a flat list.
        String lastGroup = null;
        boolean shut = false;
        for (ClientModel.Chapter c : railShown) {
            if (c.group != null && !c.group.equals(lastGroup)) {
                Component header = m.groupTitle(c);
                shut = header != null && folded(c.group, searching);
                if (header != null) {
                    RailRow before = railRows.isEmpty() ? null : railRows.get(railRows.size() - 1);
                    // only open lists take the 8px gap + thin divider before the next group header; consecutive folded
                    // headers and the collapsed icon rail stay compact without stacking double horizontal lines
                    boolean spaced = builtExpanded && before != null && before.isChapter();
                    railRows.add(new RailRow(RowKind.HEADER, null, header, c.group, spaced, false));
                }
            } else if (c.group == null) {
                shut = false;
            }
            lastGroup = c.group;
            if (!shut) {
                boolean grouped = c.group != null && m.groupTitle(c) != null;
                railRows.add(new RailRow(RowKind.CHAPTER, c, null, null, false, grouped));
            }
        }
    }


    /** A group stays open while searching, so every match can be seen; a filter also shows its matching chapters. */
    private boolean folded(String fold, boolean searching) {
        return !searching && !railFiltering() && ClientConfig.railFolded(fold);
    }

    private boolean railFiltering() {
        return !filter.isBlank();
    }

    /** Whether a chapter stays listed for a lower-cased filter: its own title or its group's title contains it. */
    private boolean chapterMatchesFilter(ClientModel m, ClientModel.Chapter c, String filter) {
        if (c.title.getString().toLowerCase(java.util.Locale.ROOT).contains(filter)) {
            return true;
        }
        Component group = c.group == null ? null : m.groupTitle(c);
        return group != null && group.getString().toLowerCase(java.util.Locale.ROOT).contains(filter);
    }

    /** Enter in the rail field: open the first chapter the filter leaves listed. */
    void openFirstMatch() {
        ClientModel m = host.model();
        if (!railFiltering() || m == null || railShown.isEmpty()) {
            return;
        }
        for (ClientModel.Chapter c : railShown) {
            if (!ClientProgress.chapterLocked(c.id)) {
                host.selectChapter(m.chapters.indexOf(c));
                ProgressFeedback.click();
                return;
            }
        }
        ProgressFeedback.locked();
    }

    private static boolean hasTakeable(ClientModel.Chapter c) {
        for (ClientModel.Node n : c.nodes.values()) {
            if (ClientProgress.state(n.key) == State.CLAIM) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ fields and rows

    private void renderRailField(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int w = widthNow();
        int y = RAIL_TOP;
        boolean open = railT > 0.6f;
        if (!open) {
            boolean hover = mouseX >= 4 && mouseX < 4 + w && mouseY >= y && mouseY < y + SEARCH_H;
            Tiles.icon(g, "search", RAIL_ICON_X, y + (SEARCH_H - RAIL_ICON) / 2f, RAIL_ICON,
                    railFiltering() ? Ui.ACCENT : hover ? Ui.TEXT : Ui.DIM);
            // the box is hidden with the open rail, but stays where a click can reach it without jumping
            railBox.setX(RAIL_ICON_X);
            railBox.setY(y + (SEARCH_H - EDIT_H) / 2);
            railBox.setWidth(RAIL_ICON);
            railRect = new int[]{4, y, w, SEARCH_H};
            railClearRect[2] = 0;
            return;
        }
        int fx = 4 + Ui.S1;
        int fw = w - 2 * Ui.S1;
        Ui.outline(g, fx, y, fw, SEARCH_H, Ui.CORNER, railBox.isFocused() ? Ui.FOCUS : Ui.HAIRLINE);
        int ix = fx + Ui.S1;
        Tiles.icon(g, "search", ix, y + (SEARCH_H - RAIL_ICON) / 2f, RAIL_ICON,
                railBox.isFocused() ? Ui.TEXT : Ui.MUTED);
        int ex = ix + RAIL_ICON + Ui.S1;
        int room = fx + fw - Ui.S2;
        if (railFiltering()) {
            room = clearButton(g, room, y, SEARCH_H, mouseX, mouseY, railClearRect);
        } else {
            railClearRect[2] = 0;
        }
        railBox.setX(ex);
        railBox.setY(y + (SEARCH_H - EDIT_H) / 2);
        railBox.setWidth(Math.max(10, room - ex));
        railBox.render(g, mouseX, mouseY, partialTick);
        railRect = new int[]{fx, y, fw, SEARCH_H};
    }

    /**
     * The cross that empties a search field, at the field's right edge ({@code right} is the field's inner right edge),
     * only while there is text to empty. Returns where the text may run to.
     */
    int clearButton(GuiGraphics g, int right, int y, int h, int mouseX, int mouseY, int[] rect) {
        int bx = right - FIELD_CLEAR;
        boolean hover = mouseX >= bx && mouseX < right && mouseY >= y && mouseY < y + h;
        if (hover) {
            Ui.surface(g, bx, y + 1, FIELD_CLEAR, h - 2, Ui.CORNER, Ui.OVERLAY_1);
        }
        Tiles.icon(g, "cross", bx + (FIELD_CLEAR - 8) / 2f, y + (h - 8) / 2f, 8, hover ? Ui.TEXT : Ui.MUTED);
        rect[0] = bx;
        rect[1] = y;
        rect[2] = FIELD_CLEAR;
        rect[3] = h;
        return bx - Ui.S1;
    }

    // ------------------------------------------------------------------ list geometry

    private int railFootRows() {
        return (partyRow() ? 3 : 2) + (emergencyRow() ? 1 : 0);
    }

    /** The pack defined emergency items, so the book shows their button (2026-10-22). */
    private boolean emergencyRow() {
        ClientModel m = host.model();
        return m != null && !m.emergencyItems.isEmpty();
    }

    /** Built-in solo players can open the party screen to create their first party; FTB Teams solo needs no row. */
    private boolean partyRow() {
        TeamView team = ClientTeam.view();
        return team.active() || (!team.ftbManaged() && !team.id().isBlank());
    }

    private int railFootH() {
        // one stack of rows in both states, at the chapter rows' own height, so the buttons keep their places
        return RAIL_FOOT_SEP + railFootRows() * RAIL_ROW;
    }

    private int railListBottom() {
        return host.height() - 8 - railFootH();
    }

    private float railMaxScroll() {
        return Math.max(0, railContentHeight() - (railListBottom() - RAIL_LIST_TOP) + 4);
    }

    private int railContentHeight() {
        int content = 0;
        for (RailRow row : railRows) {
            content += railRowHeight(row);
        }
        return content;
    }

    /**
     * Height of a rail row. Every chapter name is one line, as FTB Quests shows it (2026-11-02, the player: from
     * 2026-10-22 a long name wrapped to two lines and the rows lost their even height); a name wider than half the
     * screen is cut and shown whole beside the row on hover. Headers carry their 8px lead-in, the pinned block carries
     * its tiles and the divider under them; drawing, scrolling and clicks all read this one number.
     */
    private int railRowHeight(RailRow row) {
        if (row.isHeader()) {
            return HEADER_H + (builtExpanded && row.spaced() ? GROUP_GAP + GROUP_LINE : 0);
        }
        if (row.isPinTiles()) {
            return pinnedTilesHeight() + PIN_SEP_ABOVE + 1 + PIN_SEP_BELOW;
        }
        if (row.isPinSep()) {
            return PIN_SEP_FOLDED;
        }
        return RAIL_ROW;
    }

    /** Inner width of the open rail, where the pinned tiles are laid out. */
    private int pinnedInnerWidth() {
        return Math.max(0, railOpenW - 2 * Ui.S1);
    }

    private int pinnedTilesHeight() {
        return PinnedTiles.height(pinnedInnerWidth(), railPinned.size());
    }

    /**
     * The pinned chapters as the strip of icon tiles at the top of the open list (Arc/Zen's favourites row): the open
     * chapter wears the selected pill with its hairline, hover a faint pill, a waiting reward a gold dot on the tile's
     * corner, and a locked chapter the lock. The hover tip carries the whole name and its progress beside the rail.
     */
    private void drawPinTiles(GuiGraphics g, ClientModel m, int y, int w, int mouseX, int my, float shown) {
        int count = railPinned.size();
        if (count == 0) {
            return;
        }
        int x0 = 4 + Ui.S1;
        int inner = pinnedInnerWidth();
        int hovered = mouseX >= 4 && mouseX < 4 + w ? PinnedTiles.indexAt(mouseX, my, x0, y, inner, count) : -1;
        for (int i = 0; i < count; i++) {
            ClientModel.Chapter c = railPinned.get(i);
            int tx = x0 + PinnedTiles.x(i, inner);
            int ty = y + PinnedTiles.y(i, inner);
            boolean on = m.chapters.indexOf(c) == host.chapterIndex();
            boolean hover = i == hovered;
            boolean locked = ClientProgress.chapterLocked(c.id);
            Ui.surface(g, tx, ty, PinnedTiles.TILE, PinnedTiles.TILE, Ui.CORNER,
                    (on || hover) ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
            if (on) {
                Ui.outline(g, tx, ty, PinnedTiles.TILE, PinnedTiles.TILE, Ui.CORNER, Ui.HAIRLINE);
            }
            drawChapterIcon(g, c, tx + 4, ty + 4, 16, locked);
            int badge = badges.getOrDefault(c.id, 0);
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z);
            if (locked) {
                Tiles.icon(g, "lock", tx + PinnedTiles.TILE - 9, ty + PinnedTiles.TILE - 10, 8, Ui.DIM);
            } else if (badge > 0) {
                Tiles.icon(g, "dot", tx + PinnedTiles.TILE - 8, ty + 2, 6, Tiles.GOLD);
            }
            g.pose().popPose();
            if (hover) {
                if (locked) {
                    Component hint = c.lockHint != null ? c.lockHint
                            : Component.translatable("screen.kuronami_guide.chapter_locked");
                    railTip = List.of(c.title, hint);
                } else {
                    int[] cnt = chapterCounts.getOrDefault(c.id, new int[]{0, 0, 0});
                    Component progress = c.skills
                            ? Component.translatable("screen.kuronami_guide.level_short",
                            ClientProgress.progress().level.getOrDefault(ProgressRules.key(c.id, c.pool), 0))
                            : chapterContent.getOrDefault(c.id, false) && progressCountShown(m, c)
                            ? Component.literal(cnt[0] + "/" + cnt[1]) : null;
                    railTip = progress == null ? List.of(c.title) : List.of(c.title, progress);
                }
                railTipX = 4 + w + 4;
                railTipY = Math.round(RAIL_LIST_TOP - shown + ty);
            }
        }
        // the 1px hairline that closes the pinned block, with 5px above it and 6px below
        int lineY = y + pinnedTilesHeight() + PIN_SEP_ABOVE;
        g.fill(x0, lineY, 4 + w - Ui.S1, lineY + 1, Ui.HAIRLINE);
    }

    /** The folded rail's close of the pinned block: a short hairline through the icon column. */
    private void drawPinSep(GuiGraphics g, int y) {
        int my = y + PIN_SEP_FOLDED / 2;
        g.fill(RAIL_ICON_X - 2, my, RAIL_ICON_X + RAIL_ICON + 2, my + 1, Ui.HAIRLINE);
    }

    /** A chapter's icon (an item or a pack texture) at {@code size}, dimmed while the chapter is locked. */
    private static void drawChapterIcon(GuiGraphics g, ClientModel.Chapter c, int x, int y, int size, boolean locked) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16f, size / 16f, 1);
        if (c.iconTexture != null) {
            g.setColor(1, 1, 1, locked ? 0.45f : 1f);
            Tiles.textureIcon(g, c.iconTexture, 0, 0, 16);
            g.setColor(1, 1, 1, 1);
        } else {
            if (locked) {
                g.setColor(1, 1, 1, 0.45f);
            }
            g.renderItem(c.displayIcon(), 0, 0);
            g.setColor(1, 1, 1, 1);
        }
        g.pose().popPose();
    }

    /**
     * The scroll as drawn: rounded to whole screen pixels. Every row sits at a whole GUI pixel inside the list and the
     * list moves as one, so rows never round on their own. Until 2026-10-20 each row rounded its own fractional
     * position (the pitch was stretched to cut the last row in half), so the gaps changed by a pixel while scrolling and
     * the names shook (the player).
     */
    private float railScrollShown() {
        double gs = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        return (float) (Math.round(railScroll * gs) / gs);
    }

    private void renderRail(GuiGraphics g, ClientModel m, int mouseX, int mouseY, float dt) {
        int w = widthNow();
        int bg = railT > 0.01f ? lerpColor(Ui.RAIL_CLOSED, Ui.PANEL_TRANSLUCENT, railT) : Ui.RAIL_CLOSED;
        if (GlassPanel.on()) {
            // the glass's lit rim is its edge; a hairline on top would draw it twice
            GlassPanel.render(g, GlassPanel.RAIL, GlassPanel.Kind.REGULAR, 4, 4, w, host.height() - 8, Ui.R4, mouseX, mouseY);
        } else {
            Ui.surface(g, 4, 4, w, host.height() - 8, Ui.R4, bg);
            Ui.outline(g, 4, 4, w, host.height() - 8, Ui.R4, Ui.HAIRLINE);
        }
        float max = railMaxScroll();
        railScrollTarget = Mth.clamp(railScrollTarget, 0, max);
        railScroll = Mth.clamp(railScroll + (railScrollTarget - railScroll) * Math.min(1, dt / 70f), 0, max);
        float shown = railScrollShown();
        int top = RAIL_LIST_TOP;
        int bottom = railListBottom();
        g.enableScissor(4, top, 4 + w, bottom);
        g.pose().pushPose();
        g.pose().translate(0, top - shown, 0);
        int my = mouseY >= top && mouseY < bottom ? (int) Math.floor(mouseY - top + shown) : Integer.MIN_VALUE;
        int ry = 0;
        for (RailRow row : railRows) {
            int hgt = railRowHeight(row);
            if (ry - shown >= bottom - top) {
                break;
            }
            if (ry + hgt - shown > 0) {
                if (row.isPinTiles()) {
                    drawPinTiles(g, m, ry, w, mouseX, my, shown);
                } else if (row.isPinSep()) {
                    drawPinSep(g, ry);
                } else if (row.isHeader()) {
                    int headTop = ry + (railT > 0.6f && row.spaced() ? GROUP_GAP + GROUP_LINE : 0);
                    boolean hover = !host.searching() && !railFiltering() && mouseX >= 4 && mouseX < 4 + w && my >= headTop && my < ry + hgt;
                    int idx = railRows.indexOf(row);
                    boolean afterPinSep = idx > 0 && railRows.get(idx - 1).isPinSep();
                    drawRailHeader(g, ry, row.header(), w, hover, folded(row.fold(), host.searching()), row.spaced(), afterPinSep);
                } else {
                    ClientModel.Chapter c = row.chapter();
                    boolean locked = ClientProgress.chapterLocked(c.id);
                    int[] cnt = chapterCounts.getOrDefault(c.id, new int[]{0, 0, 0});
                    boolean content = chapterContent.getOrDefault(c.id, false);
                    // a pure reading chapter has nothing to work on, so it shows neither "0/0" nor a completion tick
                    String right = c.skills ? Component.translatable("screen.kuronami_guide.level_short",
                            ClientProgress.progress().level.getOrDefault(ProgressRules.key(c.id, c.pool), 0)).getString()
                            : content && progressCountShown(m, c) ? cnt[0] + "/" + cnt[1] : null;
                    boolean hover = mouseX >= 4 && mouseX < 4 + w && my >= ry && my < ry + hgt;
                    if (hover && locked) {
                        // the pack's own words for why it is closed; the row itself stays a row
                        Component hint = c.lockHint != null ? c.lockHint
                                : Component.translatable("screen.kuronami_guide.chapter_locked");
                        // beside the rail, level with the row: at the pointer it covered the chapter's own name
                        railTip = List.of(c.title, hint);
                        railTipX = 4 + w + 4;
                        railTipY = Math.round(top - shown + ry);
                    }
                    int indent = row.grouped() ? GROUP_INDENT : 0;
                    float rowProg = (!locked && !c.skills && content && progressCountShown(m, c) && cnt[1] > 0)
                            ? Mth.clamp(cnt[0] / (float) cnt[1], 0f, 1f) : -1f;
                    boolean cut;
                    if (host.searching()) {
                        // while searching, the rail shows where the matches are instead
                        int hits = host.matchHits(c.id);
                        cut = rowRail(g, ry, hgt, m.chapters.indexOf(c), c.displayIcon(), c.iconTexture, c.title, w, hover, 0, String.valueOf(hits), locked, indent, rowProg);
                    } else {
                        cut = rowRail(g, ry, hgt, m.chapters.indexOf(c), c.displayIcon(), c.iconTexture, c.title, w, hover, badges.getOrDefault(c.id, 0),
                                !c.skills && content && progressCountShown(m, c) && cnt[1] > 0 && cnt[0] == cnt[1] && cnt[2] == 0 ? "" : right, locked, indent, rowProg);
                    }
                    if (hover && cut && !locked) {
                        // the name is cut in its row: the whole of it beside the rail, level with the row
                        railTip = List.of(c.title);
                        railTipX = 4 + w + 4;
                        railTipY = Math.round(top - shown + ry);
                    }
                }
            }
            ry += hgt;
        }
        g.pose().popPose();
        if (max > 0 && !GlassPanel.on()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 1);
            // soft edges where rows run under on flat panels; inset inside the 1px border (on Liquid Glass an opaque
            // fillGradient would clash with the frosted backdrop and cut notches out of the lit glass rim)
            if (railScroll > 1) {
                g.fillGradient(5, top, 4 + w - 1, top + 8, 0xCC000000 | (Ui.PANEL & 0xFFFFFF), Ui.PANEL & 0xFFFFFF);
            }
            if (railScroll < max - 1) {
                g.fillGradient(5, bottom - 10, 4 + w - 1, bottom, Ui.PANEL & 0xFFFFFF, 0xCC000000 | (Ui.PANEL & 0xFFFFFF));
            }
            g.pose().popPose();
        }
        g.disableScissor();
        renderRailFooter(g, mouseX, mouseY);
    }

    /** One footer button. The tip is a label (and, for the emergency, the items it hands out). */
    private record RailFoot(String icon, List<Component> tip, int color, int badge, boolean dot,
                            boolean clickable, Runnable action) {

        /** The row's own name: the first of its tip's lines, written beside the icon while the list is open. */
        Component label() {
            return tip.isEmpty() ? Component.empty() : tip.get(0);
        }
    }

    /**
     * The fixed buttons under the chapter list: collect every claimable reward, the party while it is relevant, the
     * pack's emergency items, and the client settings (2026-10-20/21). One stack of rows in both states, at the same x
     * and with the same row height as the chapter rows above, so the buttons never move sideways when the list opens
     * or closes: folded, the marks and their dots are all that shows; open, each row adds its name and the count sits at
     * the row's right edge, as the chapter rows do (2026-11-02, the player: open, the four icons spread across the
     * list's width and the two most used ones left their places). A folded row's tip opens beside the rail, so it never
     * covers the icon it explains; open rows carry their name, so they have none.
     */
    private void renderRailFooter(GuiGraphics g, int mouseX, int mouseY) {
        int w = widthNow();
        int left = 4 + Ui.S1;
        int rowW = w - 2 * Ui.S1;
        int top = host.height() - 8 - railFootH();
        boolean open = railT > 0.6f;
        int alpha = (int) (255 * Mth.clamp((railT - 0.6f) / 0.4f, 0, 1)) << 24;
        int waiting = ClientProgress.claimableCount();
        int invites = ClientTeam.view().activeInvites(System.currentTimeMillis()).size();

        List<RailFoot> feet = new ArrayList<>(4);
        feet.add(new RailFoot("gift", List.of(Component.translatable("screen.kuronami_guide.collect_all")),
                waiting > 0 ? Tiles.GOLD : Ui.DIM, waiting, waiting > 0, waiting > 0, () -> {
                    ClientProgress.send("claim_all", "", -1);
                    ProgressFeedback.click();
                }));
        if (partyRow()) {
            feet.add(new RailFoot("team", List.of(ClientTeam.title()), invites > 0 ? Tiles.GOLD : Ui.DIM, invites, false,
                    true, () -> {
                        if (Minecraft.getInstance() != null) {
                            ProgressFeedback.click();
                            Minecraft.getInstance().setScreen(new PartyScreen(host.screen()));
                        }
                    }));
        }
        long until = ClientProgress.progress().emergencyReadyAt();
        long leftMs = Math.max(0, until - System.currentTimeMillis());
        boolean ready = leftMs <= 0;
        if (emergencyRow()) {
            java.util.List<Component> tip = new java.util.ArrayList<>();
            tip.add(Component.translatable("screen.kuronami_guide.emergency"));
            if (!ready) {
                tip.add(Component.literal(Math.max(1, (leftMs + 59_999) / 60_000) + "m"));
            }
            ClientModel m = host.model();
            m.emergencyItems.forEach(it -> tip.add(it.getHoverName()));
            feet.add(new RailFoot("plus", tip, ready ? Tiles.GOLD : Ui.DIM, 0, false, ready, () -> {
                ClientProgress.send("emergency", "", -1);
                ProgressFeedback.click();
            }));
        }
        feet.add(new RailFoot("gear", List.of(Component.translatable("screen.kuronami_guide.settings")),
                Ui.DIM, 0, false, true, () -> {
                    if (Minecraft.getInstance() != null) {
                        ProgressFeedback.click();
                        Minecraft.getInstance().setScreen(new SettingsScreen(host.screen()));
                    }
                }));

        Ui.divider(g, left, top, rowW);
        int y = top + RAIL_FOOT_SEP;
        for (RailFoot foot : feet) {
            boolean hover = mouseX >= 4 && mouseX < 4 + w && mouseY >= y && mouseY < y + RAIL_ROW;
            if (hover && foot.clickable()) {
                Ui.surface(g, left, y, rowW, RAIL_ROW, Ui.CORNER, Ui.OVERLAY_1);
            }
            Tiles.icon(g, foot.icon(), RAIL_ICON_X, y + (RAIL_ROW - RAIL_ICON) / 2f, RAIL_ICON,
                    hover && foot.clickable() ? Ui.TEXT : foot.color());
            if (!open) {
                // folded, the 24px rail has no room for a count beside the mark: a dot, as the rows above use
                if (foot.badge() > 0 || foot.dot()) {
                    Tiles.icon(g, "dot", RAIL_ICON_X + RAIL_ICON, y + (RAIL_ROW - 6) / 2, 6, Tiles.GOLD);
                }
            } else {
                int edge = w - Ui.S2;
                int rightW = 0;
                if (foot.badge() > 0) {
                    rightW = Ui.badge(g, host.font(), String.valueOf(foot.badge()), edge + 2,
                            y + (RAIL_ROW - Ui.BADGE_H) / 2) + 4;
                }
                int color = hover && foot.clickable() ? Ui.TEXT : foot.clickable() ? Ui.MUTED : Ui.DIM;
                Ui.text(g, host.font(), host.trim(foot.label().getString(), w - RAIL_TEXT_X - Ui.S1 - rightW), RAIL_TEXT_X,
                        y + (RAIL_ROW - 8) / 2, (color & 0xFFFFFF) | alpha);
            }
            if (foot.clickable()) {
                host.addButton(left, y, rowW, RAIL_ROW, foot.action());
            }
            if (hover && !open) {
                // beside the rail, level with the row: at the pointer it covered the mark it belongs to
                railTip = foot.tip();
                railTipX = 4 + w + 4;
                railTipY = y;
            }
            y += RAIL_ROW;
        }
    }

    /**
     * One rail row at list position {@code y}. {@code badge} > 0 shows a yellow count (claimable quests, points to
     * spend); otherwise {@code right} is a grey count, and an empty string means the chapter is complete (a tick). The
     * open chapter is the stronger overlay pill with bright text, the one mark of selection (2026-10-20, the player: the pale
     * grey box together with a blue bar on the left read cheap and said the same thing twice); hover is a faint pill.
     */
    private boolean rowRail(GuiGraphics g, int y, int hgt, int index, ItemStack icon, ResourceLocation iconTexture, Component label, int w, boolean hover, int badge,
                            String right, boolean locked, int indent, float progressFraction) {
        boolean cut = false;
        boolean on = index == host.chapterIndex();
        if ((on || hover) && !locked) {
            Ui.surface(g, 4 + Ui.S1, y, w - 2 * Ui.S1, hgt, Ui.CORNER, on ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
        } else if (hover) {
            Ui.surface(g, 4 + Ui.S1, y, w - 2 * Ui.S1, hgt, Ui.CORNER, Ui.OVERLAY_1);
        }
        // a chapter inside a group steps right while the list is open, under a 1px guide line at its old icon slot
        int shift = railT > 0.6f ? indent : 0;
        int iconX = RAIL_ICON_X + shift;
        int textX = RAIL_TEXT_X + shift;
        if (shift > 0) {
            int gx = RAIL_ICON_X + RAIL_ICON / 2;
            g.fill(gx, y + 1, gx + 1, y + hgt - 1, Ui.DIVIDER);
        }
        g.pose().pushPose();
        g.pose().translate(iconX, y + (hgt - RAIL_ICON) / 2f, 0);
        g.pose().scale(RAIL_ICON / 16f, RAIL_ICON / 16f, 1);
        if (iconTexture != null) {
            g.setColor(1, 1, 1, locked ? 0.45f : 1f);
            Tiles.textureIcon(g, iconTexture, 0, 0, 16);
            g.setColor(1, 1, 1, 1);
        } else {
            if (locked) {
                g.setColor(1, 1, 1, 0.45f);
            }
            g.renderItem(icon, 0, 0);
            g.setColor(1, 1, 1, 1);
        }
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, OVERLAY_Z);
        if (railT <= 0.6f && locked) {
            // closed rail: only icons, so the lock sits on the icon's corner
            Tiles.icon(g, "lock", iconX + RAIL_ICON - 7, y + hgt - 8, 7, Ui.DIM);
        } else if (railT <= 0.6f && badge > 0) {
            // closed rail: a dot on the icon's corner
            Tiles.icon(g, "dot", iconX + RAIL_ICON - 4, y, 6, Tiles.GOLD);
        }
        if (railT > 0.6f) {
            int alpha = (int) (255 * Mth.clamp((railT - 0.6f) / 0.4f, 0, 1)) << 24;
            int edge = w - Ui.S2;
            int rightW = 0;
            int ty = y + (hgt - 8) / 2;
            if (locked) {
                rightW = 12;
                Tiles.icon(g, "lock", edge - 8, y + (hgt - 8) / 2f, 8, (Ui.DIM & 0xFFFFFF) | alpha);
            } else if (badge > 0) {
                rightW = Ui.badge(g, host.font(), String.valueOf(badge), edge + 2, y + (hgt - Ui.BADGE_H) / 2) + 4;
            } else if (right != null && right.isEmpty()) {
                rightW = 12;
                Tiles.icon(g, "tick", edge - 8, y + (hgt - 8) / 2f, 8, ((on ? Ui.BRIGHT : Tiles.GREEN_TEXT) & 0xFFFFFF) | alpha);
            } else if (right != null) {
                rightW = Ui.textWidth(host.font(), right) + 6;
                Ui.textRight(g, host.font(), right, edge, ty, ((on ? Ui.BRIGHT : Ui.DIM) & 0xFFFFFF) | alpha);
            }
            int color = locked ? Ui.DIM : on ? Ui.BRIGHT : Ui.MUTED;
            int labelW = w - textX - Ui.S1 - rightW;
            cut = Ui.textWidth(host.font(), label.getString()) > labelW;
            Ui.text(g, host.font(), host.trim(label.getString(), labelW), textX, ty, (color & 0xFFFFFF) | alpha);
            // Pillar 6B: ultra-thin 2px bottom progress bar along each quest chapter row while expanded
            if (progressFraction >= 0f && !locked) {
                int barX = 4 + Ui.S1 + 2;
                int barW = Math.max(8, w - 2 * Ui.S1 - 4);
                int barY = y + hgt - 2;
                int barAlpha = Math.round(Mth.clamp((railT - 0.6f) / 0.4f, 0f, 1f) * 0xB8);
                int trackColor = ((barAlpha / 3) << 24) | (Ui.HAIRLINE & 0xFFFFFF);
                g.fill(barX, barY, barX + barW, barY + 2, trackColor);
                int fillW = progressFraction <= 0f ? 0 : Math.max(2, Math.round(barW * progressFraction));
                if (fillW > 0) {
                    int fillBase = progressFraction >= 0.999f ? Tiles.GREEN_TEXT : Ui.ACCENT;
                    g.fill(barX, barY, barX + Math.min(barW, fillW), barY + 2, (barAlpha << 24) | (fillBase & 0xFFFFFF));
                }
            }
        }
        g.pose().popPose();
        return cut;
    }

    /**
     * A group header. Open rail: a fold mark (pointing down while open, right while folded) and the title in grey, at
     * the same fade the chapter labels use; hover is the chapter rows' faint pill, since a click folds the group.
     * Closed rail: a thin divider so the groups still read as separate blocks while only icons are shown, with the
     * fold mark on it while the group is folded, so a group whose chapters are hidden is not mistaken for an empty one.
     */
    private void drawRailHeader(GuiGraphics g, int y, Component title, int w, boolean hover, boolean shut,
                                boolean spaced, boolean afterPinSep) {
        // a header after an open chapter list takes 8px and a thin divider first while expanded
        if (spaced && railT > 0.6f) {
            int lineY = y + GROUP_GAP;
            g.fill(4 + Ui.S1, lineY, 4 + w - Ui.S1, lineY + 1, Ui.DIVIDER);
            y += GROUP_GAP + GROUP_LINE;
        }
        if (railT > 0.6f) {
            int alpha = (int) (255 * Mth.clamp((railT - 0.6f) / 0.4f, 0, 1)) << 24;
            if (hover) {
                Ui.surface(g, 4 + Ui.S1, y, w - 2 * Ui.S1, HEADER_H, Ui.CORNER, Ui.OVERLAY_1);
            }
            int color = ((hover ? Ui.TEXT : Ui.MUTED) & 0xFFFFFF) | alpha;
            foldMark(g, RAIL_ICON_X + (RAIL_ICON - FOLD) / 2f, y + (HEADER_H - FOLD) / 2f, shut, color);
            String s = host.trim(title.getString(), w - RAIL_TEXT_X - Ui.S2);
            // the same row centre as the fold mark and as a chapter row's label: both are at y + (row - 8) / 2
            Ui.text(g, host.font(), s, RAIL_TEXT_X, y + (HEADER_H - 8) / 2, color);
        } else {
            int my = y + HEADER_H / 2;
            if (shut) {
                g.fill(8, my, RAIL_ICON_X, my + 1, Ui.HAIRLINE);
                foldMark(g, RAIL_ICON_X + (RAIL_ICON - FOLD) / 2f, y + (HEADER_H - FOLD) / 2f, true, Ui.DIM);
                g.fill(RAIL_ICON_X + RAIL_ICON, my, 4 + w - 4, my + 1, Ui.HAIRLINE);
            } else if (!afterPinSep) {
                g.fill(8, my, 4 + w - 4, my + 1, Ui.HAIRLINE);
            }
        }
    }

    private static final int FOLD = 6;

    /** The fold mark ({@code icon/fold}, drawn pointing right), turned to point down while the group is open. */
    private static void foldMark(GuiGraphics g, float x, float y, boolean shut, int argb) {
        g.pose().pushPose();
        g.pose().translate(x + FOLD / 2f, y + FOLD / 2f, 0);
        if (!shut) {
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90));
        }
        Tiles.icon(g, "fold", -FOLD / 2f, -FOLD / 2f, FOLD, argb);
        g.pose().popPose();
    }

    // ------------------------------------------------------------------ input (the screen dispatches to these)

    /** Empties the chapter list's own filter, which puts every chapter back in the list at its top. */
    void clearFilter() {
        filter = "";
        railScroll = 0;
        railScrollTarget = 0;
        if (railBox != null) {
            railBox.setValue("");
            host.focusFilterBox();
        }
        host.blurSearchBox();
        ProgressFeedback.click();
    }

    /** A click on the list: select its chapter, or fold its group. True when the click landed on the rail. */
    boolean listClicked(double mx, double my) {
        if (mx >= widthNow() + 4) {
            return false;
        }
        if (my >= RAIL_LIST_TOP && my < railListBottom()) {
            double at = my - RAIL_LIST_TOP + railScrollShown();
            int[] heights = railRows.stream().mapToInt(this::railRowHeight).toArray();
            int hit = RailMetrics.rowAt(heights, (int) Math.floor(at));
            if (hit >= 0) {
                RailRow row = railRows.get(hit);
                if (row.isPinTiles()) {
                    int rowTop = 0;
                    for (int i = 0; i < hit; i++) {
                        rowTop += railRowHeight(railRows.get(i));
                    }
                    int inner = pinnedInnerWidth();
                    int index = PinnedTiles.indexAt((int) Math.floor(mx) - (4 + Ui.S1), (int) Math.floor(at) - rowTop,
                            0, 0, inner, railPinned.size());
                    if (index >= 0) {
                        ClientModel.Chapter c = railPinned.get(index);
                        ClientModel m = host.model();
                        if (ClientProgress.chapterLocked(c.id)) {
                            // a locked chapter is listed so its hint can be read, not to be entered
                            ProgressFeedback.locked();
                        } else if (m != null) {
                            ProgressFeedback.click();
                            host.selectChapter(m.chapters.indexOf(c));
                        }
                    }
                } else if (row.isChapter()) {
                    ClientModel m = host.model();
                    if (m != null) {
                        if (ClientProgress.chapterLocked(row.chapter().id)) {
                            // a locked chapter is listed so its hint can be read, not to be entered
                            ProgressFeedback.locked();
                        } else {
                            ProgressFeedback.click();
                            host.selectChapter(m.chapters.indexOf(row.chapter()));
                        }
                    }
                } else if (row.isHeader() && !host.searching() && !railFiltering()) {
                    // FTB Quests folds a group shut on its name; while searching every group stays open
                    ProgressFeedback.click();
                    ClientConfig.toggleRailFold(row.fold());
                }
            }
        }
        return true;
    }

    /** Wheel over the rail: three rows a notch, clamped to the list. */
    void scrollByWheel(float scrollY) {
        railScrollTarget = Mth.clamp(railScrollTarget - scrollY * RAIL_ROW * 3, 0, railMaxScroll());
    }

    // ------------------------------------------------------------------ dev tour

    /** Dev tour only: the centre of a chapter's row in the open list, scrolling the list so the row is visible. */
    int[] tourRailRow(String chapterId) {
        int ry = 0;
        for (RailRow row : railRows) {
            int h = railRowHeight(row);
            if (row.isPinTiles()) {
                int inner = pinnedInnerWidth();
                for (int i = 0; i < railPinned.size(); i++) {
                    if (railPinned.get(i).id.equals(chapterId)) {
                        int tx = 4 + Ui.S1 + PinnedTiles.x(i, inner) + PinnedTiles.TILE / 2;
                        int ty = ry + PinnedTiles.y(i, inner) + PinnedTiles.TILE / 2;
                        float want = Mth.clamp(ty - 20, 0, railMaxScroll());
                        railScroll = want;
                        railScrollTarget = want;
                        return new int[]{tx, RAIL_LIST_TOP + ty - Math.round(railScrollShown())};
                    }
                }
            } else if (row.isChapter() && row.chapter().id.equals(chapterId)) {
                float want = Mth.clamp(ry - 20, 0, railMaxScroll());
                railScroll = want;
                railScrollTarget = want;
                int y = RAIL_LIST_TOP + ry - Math.round(railScrollShown());
                return new int[]{4 + Ui.S1 + 24, y + h / 2};
            }
            ry += h;
        }
        return null;
    }

    /** Dev tour only: the centre of footer button {@code index} (0 is collect all), or null when it is not there. */
    int[] tourRailFoot(int index) {
        int count = 2 + (partyRow() ? 1 : 0) + (emergencyRow() ? 1 : 0);
        if (index < 0 || index >= count) {
            return null;
        }
        // the icons share one column in both states, so the centre is the same whether the rail is open or folded
        int cy = host.height() - 8 - railFootH() + RAIL_FOOT_SEP;
        return new int[]{RAIL_ICON_X + RAIL_ICON / 2, cy + index * RAIL_ROW + RAIL_ROW / 2};
    }

    /** Dev tour only: the centre of the emergency row, or null when the pack hands nothing out. */
    int[] tourEmergencyRow() {
        if (!emergencyRow()) {
            return null;
        }
        return tourRailFoot(1 + (partyRow() ? 1 : 0));
    }

    // ------------------------------------------------------------------ rendering entry

    void render(GuiGraphics g, ClientModel m, int mouseX, int mouseY, float partialTick, float dt) {
        renderRail(g, m, mouseX, mouseY, dt);
        renderRailField(g, mouseX, mouseY, partialTick);
    }

}
