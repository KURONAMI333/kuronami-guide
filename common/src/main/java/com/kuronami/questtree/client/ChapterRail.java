package com.kuronami.questtree.client;

import com.kuronami.questtree.progress.PlayerProgress;
import com.kuronami.questtree.team.TeamView;
import com.kuronami.questtree.progress.ProgressRules;
import com.kuronami.questtree.progress.ProgressRules.State;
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
    /** The divider above the footer rows. */
    private static final int RAIL_FOOT_SEP = Ui.S1;
    /** Width of the cross that empties a field, and of the room it is given at the field's right edge. */
    private static final int FIELD_CLEAR = 12;
    private static final float RAIL_MS = 180;
    private static final float OVERLAY_Z = Tiles.OVERLAY_Z;
    /** Fold key of the pinned block (group ids come from the pack and never start with '#'). */
    private static final String PINNED_FOLD = "#pinned";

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
    /** The rail's rows: a header before the first chapter of each titled group, then the chapter rows. */
    private final List<RailRow> railRows = new ArrayList<>();
    private final Map<String, Integer> badges = new LinkedHashMap<>();
    /** done, visible, hidden node counts per chapter. */
    private final Map<String, int[]> chapterCounts = new LinkedHashMap<>();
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
    /** Whether the rows were built while searching: a search opens every folded group so its matches show. */
    private boolean builtSearching;
    /** The filter text the rows were last built for, part of the rebuild key. */
    private String builtFilter = "";
    private PlayerProgress builtFor;
    private ClientModel builtModel;

    ChapterRail(Host host) {
        this.host = host;
    }

    /**
     * A rail entry: a group's header (title while open, a divider while closed) or a chapter row. {@code chapter} is
     * null on a header, and {@code fold} is the key a click on the header folds the group under, as FTB Quests' chapter
     * list does (2026-10-20, the player). Mixed heights (chapter rows RAIL_ROW, headers HEADER_H) keep groups readable.
     */
    private record RailRow(ClientModel.Chapter chapter, Component header, String fold) {
        boolean isHeader() {
            return chapter == null;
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
                Component.translatable("screen.kuronami_quest_tree.find_chapter"));
        // drawn by renderRailField, not vanilla's black box with a grey border
        railBox.setBordered(false);
        railBox.setHint(Component.translatable("screen.kuronami_quest_tree.find_chapter").withStyle(net.minecraft.ChatFormatting.GRAY));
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

    /** The hover slide: timed, not stepped per frame, so it is the same smooth 180ms at any frame rate. */
    void tick(int mouseX, int mouseY, float dt) {
        boolean overRail = mouseX < (railT > 0.5f ? railOpenW : CLOSED_WIDTH) + 8;
        // a giver that opens at a locked chapter keeps the list open, so the pack's hint can be read there
        railT = railOnly || host.tourRailOpen() || ClientConfig.keepRailOpen() ? 1
                : Mth.clamp(railT + (overRail || (railBox != null && railBox.isFocused()) ? dt : -dt) / RAIL_MS, 0, 1);
    }

    /** Whether the rows already reflect this progress, model, pin version, search and filter. */
    boolean isCurrent(PlayerProgress p, ClientModel m, boolean searching) {
        return p == builtFor && m == builtModel && builtPins == ClientConfig.railPinVersion()
                && builtSearching == searching && builtFilter.equals(filter);
    }


    // ------------------------------------------------------------------ derived rows

    /** Rebuilds the badges, counts and rows from the progress (the screen decides when, via {@link #isCurrent}). */
    void rebuild(ClientModel m, Font font, boolean searching) {
        builtFor = ClientProgress.progress();
        builtModel = m;
        builtPins = ClientConfig.railPinVersion();
        builtSearching = searching;
        builtFilter = filter;

        badges.clear();
        chapterCounts.clear();
        claimable.clear();
        doneTotal = 0;
        questTotal = 0;
        railChapters.clear();
        railRows.clear();
        railWidest = 0;
        for (ClientModel.Chapter c : m.chapters) {
            boolean locked = ClientProgress.chapterLocked(c.id);
            if (!ClientProgress.chapterAlwaysHidden(c.id)) {
                // a locked chapter stays in the list, greyed with the pack's hint, instead of vanishing
                railChapters.add(c);
            }
            int done = 0;
            int badge = 0;
            int shown = 0;
            int hidden = 0;
            for (ClientModel.Node n : c.nodes.values()) {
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
            if (!ClientProgress.chapterAlwaysHidden(c.id)) {
                // the name and what sits right of it in its row (a count like "12/127", or a badge): the open list is
                // as wide as the widest of these, so a name is cut only when the list hits its limit
                int right = badge > 0 ? Math.max(Ui.BADGE_H, Ui.textWidth(font, String.valueOf(badge)) + 4) + 4
                        : Ui.textWidth(font, done + "/" + shown) + 6;
                railWidest = Math.max(railWidest, Ui.textWidth(font, c.title) + right);
            }
        }
        // the footer rows under the list carry names too while the rail is open (collect-all with its waiting
        // count beside it, the party, the emergency button, settings): the open rail is as wide as the widest
        // of those as well, or "collect all" is cut to an ellipsis at exactly the width its badge leaves it
        int waiting = ClientProgress.claimableCount();
        int footBadge = waiting > 0 ? Math.max(Ui.BADGE_H, Ui.textWidth(font, String.valueOf(waiting)) + 4) + 4 : 0;
        railWidest = Math.max(railWidest, Ui.textWidth(font,
                Component.translatable("screen.kuronami_quest_tree.collect_all").getString()) + footBadge);
        if (partyRow()) {
            railWidest = Math.max(railWidest, Ui.textWidth(font, ClientTeam.title().getString()));
        }
        if (emergencyRow()) {
            railWidest = Math.max(railWidest, Ui.textWidth(font,
                    Component.translatable("screen.kuronami_quest_tree.emergency").getString()));
        }
        railWidest = Math.max(railWidest, Ui.textWidth(font,
                Component.translatable("screen.kuronami_quest_tree.settings").getString()));

        // the rail's filter: a chapter stays when its own name or its group's name contains the text; a group with no
        // chapter left simply never gets its header, and while filtering no group is folded shut (the player)
        railShown.clear();
        String text = filter.toLowerCase(java.util.Locale.ROOT).trim();
        for (ClientModel.Chapter c : railChapters) {
            if (text.isEmpty() || chapterMatchesFilter(m, c, text)) {
                railShown.add(c);
            }
        }
        // pinned chapters form their own block at the top, in pin order: quick access to the few a player works in
        List<ClientModel.Chapter> pinnedRail = new ArrayList<>();
        for (String id : ClientConfig.railPinned()) {
            for (ClientModel.Chapter c : railShown) {
                if (c.id.equals(id)) {
                    pinnedRail.add(c);
                    break;
                }
            }
        }
        if (!pinnedRail.isEmpty()) {
            railRows.add(new RailRow(null, Component.translatable("screen.kuronami_quest_tree.pin"), PINNED_FOLD));
            if (!folded(PINNED_FOLD, searching)) {
                for (ClientModel.Chapter c : pinnedRail) {
                    railRows.add(new RailRow(c, null, null));
                }
            }
        }
        // chapters are sorted by group order, so a group's chapters are contiguous: drop its header before the first.
        // A group without a title (or chapters with no group) simply gets no header, keeping the old rail.
        String lastGroup = null;
        boolean shut = false;
        for (ClientModel.Chapter c : railShown) {
            if (ClientConfig.railPinned(c.id)) {
                continue;
            }
            if (c.group != null && !c.group.equals(lastGroup)) {
                Component header = m.groupTitle(c);
                shut = header != null && folded(c.group, searching);
                if (header != null) {
                    railRows.add(new RailRow(null, header, c.group));
                }
            } else if (c.group == null) {
                shut = false;
            }
            lastGroup = c.group;
            if (!shut) {
                railRows.add(new RailRow(c, null, null));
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
                return;
            }
        }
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
     * screen is cut and shown whole beside the row on hover.
     */
    private int railRowHeight(RailRow row) {
        return row.isHeader() ? HEADER_H : RAIL_ROW;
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
                if (row.isHeader()) {
                    boolean hover = !host.searching() && !railFiltering() && mouseX >= 4 && mouseX < 4 + w && my >= ry && my < ry + HEADER_H;
                    drawRailHeader(g, ry, row.header(), w, hover, folded(row.fold(), host.searching()));
                } else {
                    ClientModel.Chapter c = row.chapter();
                    boolean locked = ClientProgress.chapterLocked(c.id);
                    int[] cnt = chapterCounts.getOrDefault(c.id, new int[]{0, 0, 0});
                    String right = c.skills ? Component.translatable("screen.kuronami_quest_tree.level_short",
                            ClientProgress.progress().level.getOrDefault(ProgressRules.key(c.id, c.pool), 0)).getString() : cnt[0] + "/" + cnt[1];
                    boolean hover = mouseX >= 4 && mouseX < 4 + w && my >= ry && my < ry + hgt;
                    if (hover && locked) {
                        // the pack's own words for why it is closed; the row itself stays a row
                        Component hint = c.lockHint != null ? c.lockHint
                                : Component.translatable("screen.kuronami_quest_tree.chapter_locked");
                        // beside the rail, level with the row: at the pointer it covered the chapter's own name
                        railTip = List.of(c.title, hint);
                        railTipX = 4 + w + 4;
                        railTipY = Math.round(top - shown + ry);
                    }
                    boolean cut;
                    if (host.searching()) {
                        // while searching, the rail shows where the matches are instead
                        int hits = host.matchHits(c.id);
                        cut = rowRail(g, ry, hgt, m.chapters.indexOf(c), c.displayIcon(), c.iconTexture, c.title, w, hover, 0, String.valueOf(hits), locked);
                    } else {
                        cut = rowRail(g, ry, hgt, m.chapters.indexOf(c), c.displayIcon(), c.iconTexture, c.title, w, hover, badges.getOrDefault(c.id, 0),
                                !c.skills && cnt[1] > 0 && cnt[0] == cnt[1] && cnt[2] == 0 ? "" : right, locked);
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
        if (max > 0) {
            g.pose().pushPose();
            g.pose().translate(0, 0, OVERLAY_Z + 1);
            // soft edges where rows run under, so rows leaving the list fade instead of being cut; no scrollbar: it
            // could not be grabbed, and a bar that does not move under the pointer promises a drag it cannot do
            // (2026-11-02). The wheel still scrolls the list.
            if (railScroll > 1) {
                g.fillGradient(4, top, 4 + w, top + 8, 0xCC000000 | (Ui.PANEL & 0xFFFFFF), Ui.PANEL & 0xFFFFFF);
            }
            if (railScroll < max - 1) {
                g.fillGradient(4, bottom - 10, 4 + w, bottom, Ui.PANEL & 0xFFFFFF, 0xCC000000 | (Ui.PANEL & 0xFFFFFF));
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
        feet.add(new RailFoot("gift", List.of(Component.translatable("screen.kuronami_quest_tree.collect_all")),
                waiting > 0 ? Tiles.GOLD : Ui.DIM, waiting, waiting > 0, waiting > 0, () -> {
                    ClientProgress.send("claim_all", "", -1);
                    ProgressFeedback.click();
                }));
        if (partyRow()) {
            feet.add(new RailFoot("team", List.of(ClientTeam.title()), invites > 0 ? Tiles.GOLD : Ui.DIM, invites, false,
                    true, () -> {
                        if (Minecraft.getInstance() != null) {
                            Minecraft.getInstance().setScreen(new PartyScreen(host.screen()));
                        }
                    }));
        }
        long until = ClientProgress.progress().emergencyReadyAt();
        long leftMs = Math.max(0, until - System.currentTimeMillis());
        boolean ready = leftMs <= 0;
        if (emergencyRow()) {
            java.util.List<Component> tip = new java.util.ArrayList<>();
            tip.add(Component.translatable("screen.kuronami_quest_tree.emergency"));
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
        feet.add(new RailFoot("gear", List.of(Component.translatable("screen.kuronami_quest_tree.settings")),
                Ui.DIM, 0, false, true, () -> {
                    if (Minecraft.getInstance() != null) {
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
                            String right, boolean locked) {
        boolean cut = false;
        boolean on = index == host.chapterIndex();
        if ((on || hover) && !locked) {
            Ui.surface(g, 4 + Ui.S1, y, w - 2 * Ui.S1, hgt, Ui.CORNER, on ? Ui.OVERLAY_2 : Ui.OVERLAY_1);
        } else if (hover) {
            Ui.surface(g, 4 + Ui.S1, y, w - 2 * Ui.S1, hgt, Ui.CORNER, Ui.OVERLAY_1);
        }
        g.pose().pushPose();
        g.pose().translate(RAIL_ICON_X, y + (hgt - RAIL_ICON) / 2f, 0);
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
            Tiles.icon(g, "lock", RAIL_ICON_X + RAIL_ICON - 7, y + hgt - 8, 7, Ui.DIM);
        } else if (railT <= 0.6f && badge > 0) {
            // closed rail: a dot on the icon's corner
            Tiles.icon(g, "dot", RAIL_ICON_X + RAIL_ICON - 4, y, 6, Tiles.GOLD);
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
            int labelW = w - RAIL_TEXT_X - Ui.S1 - rightW;
            cut = Ui.textWidth(host.font(), label.getString()) > labelW;
            Ui.text(g, host.font(), host.trim(label.getString(), labelW), RAIL_TEXT_X, ty, (color & 0xFFFFFF) | alpha);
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
    private void drawRailHeader(GuiGraphics g, int y, Component title, int w, boolean hover, boolean shut) {
        if (railT > 0.6f) {
            int alpha = (int) (255 * Mth.clamp((railT - 0.6f) / 0.4f, 0, 1)) << 24;
            if (hover) {
                Ui.surface(g, 4 + Ui.S1, y, w - 2 * Ui.S1, HEADER_H, Ui.CORNER, Ui.OVERLAY_1);
            }
            int color = ((hover ? Ui.TEXT : Ui.DIM) & 0xFFFFFF) | alpha;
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
            } else {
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
                if (!row.isHeader()) {
                    ClientModel m = host.model();
                    if (m != null) {
                        host.selectChapter(m.chapters.indexOf(row.chapter()));
                    }
                } else if (!host.searching() && !railFiltering()) {
                    // FTB Quests folds a group shut on its name; while searching every group stays open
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
            if (!row.isHeader() && row.chapter().id.equals(chapterId)) {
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
