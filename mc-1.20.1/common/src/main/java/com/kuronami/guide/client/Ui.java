package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * The screen's surfaces, tones and spacing, in one place (added 2026-10-17). Before this, every panel, row and button
 * picked its own numbers, which is what made the screen read as assembled rather than designed.
 * <p>
 * Every fill and border is a white mask under {@code textures/gui/shape}, tinted and nine-sliced at draw time, so a
 * resource pack restyles the whole interface without the code knowing (CRAFT_GUI_RULES). Text is never drawn with the
 * vanilla drop shadow: the tones below carry the hierarchy instead, which is what the drop shadow was faking.
 */
final class Ui {

    /**
     * Text in three steps: what it says, what supports it, what is only locational. The Codex default (2026-12-05) is a
     * quiet ink-slate with a cyan accent, warm gold for rewards and a muted green for what is done: a reference book
     * read at night, not a chat app.
     */
    static int TEXT = 0xFFE6EAF0;
    static int MUTED = 0xFFB0B8C4;
    static int DIM = 0xFF9098A6;
    /** Text on a selected row, one step brighter than {@link #TEXT}. */
    static int BRIGHT = 0xFFF7F9FC;

    /** The map's ground: neutral dark charcoal. */
    static int GROUND = 0xFF1A1D22;
    /**
     * The map's ground as it is drawn: the same tone, but see-through, so the world shows behind the book (2026-11-02,
     * the player: the map area read as its own app, not as something laid over where they were standing). 0xA6 is 65%
     * ground, 35% world. Read from {@code ground_scrim}, and left out of the compiled defaults below because it is
     * worked out from {@link #GROUND} when the palette is read, so a theme or pack that only recolours the ground keeps
     * its own hue.
     */
    static int GROUND_SCRIM = 0xA615181C;
    /** Sidebars and the detail sheet sit on neutral charcoal. */
    static int PANEL = 0xF522262C;
    /** Nearly opaque: the world behind only tints the panel, it must not show through as texture. */
    static int PANEL_TRANSLUCENT = 0xEB22262C;
    /** The closed icon rail: the darkest layer. */
    static int RAIL_CLOSED = 0xF51D2026;
    /** Floating surfaces (tooltips) go darkest, so they read over anything they land on. */
    static int FLOATING = 0xF71A1D22;
    /** Restrained interactive link colour. */
    static int ACCENT = 0xFF7EB4CF;
    /**
     * Notification badges: a solid round chip, as on a phone's app icon. The digits are dark, not white: white on this
     * yellow reads at about 1.6:1 (2026-10-18, the player found it hard to read); the dark grey gives about 10:1.
     */
    static int BADGE = 0xFFE0B038;
    static int BADGE_TEXT = 0xFF1A1A1A;

    /** Overlays laid on whatever is behind them: rows, hover and selection. */
    static int OVERLAY_0 = 0x14FFFFFF;
    static int OVERLAY_1 = 0x22FFFFFF;
    static int OVERLAY_2 = 0x38FFFFFF;
    static int OVERLAY_3 = 0x4FFFFFFF;
    static int HAIRLINE = 0x24FFFFFF;
    static int DIVIDER = 0x18FFFFFF;

    /**
     * Pack-skinnable fills for the page's three bands: the fixed header, the full-width task/reward strip and the
     * footer under the body. Flat colour only, with a 1px divider between a band and the body.
     */
    static int PAGE_HEADER = 0xFF262629;
    static int PAGE_STRIP = 0xFF17181B;
    static int PAGE_FOOTER = 0xFF131315;
    static int GLASS_PAGE_HEADER = 0x1AFFFFFF;
    static int GLASS_PAGE_STRIP = 0x38000000;
    static int GLASS_PAGE_FOOTER = 0x4D000000;
    static int PAGE_HEADING = 0xFF7CC4FF;
    static int PAGE_BOLD = 0xFFFFE6A3;
    static int PAGE_CALLOUT = 0xFF192632;
    static int PAGE_CALLOUT_WARN = 0xFF301F18;
    static int GLASS_PAGE_CALLOUT = 0x3D2E78B5;
    static int GLASS_PAGE_CALLOUT_WARN = 0x4DA84222;
    static int CALLOUT_WARN = 0xFFFFA042;
    static int PAGE_STAGE = 0x00000000;
    /**
     * The panel behind an embedded recipe's viewer drawing, and its hairline (see {@link RecipePanelStyle}): read from
     * {@code recipe_panel} and {@code recipe_panel_edge}, so a theme, a pack or a book can restyle it like the rest.
     */
    static int RECIPE_PANEL = RecipePanelStyle.DEFAULT_PANEL;
    static int RECIPE_PANEL_EDGE = RecipePanelStyle.DEFAULT_EDGE;
    /** Task lines read in the accessible blue, reward lines in the reward gold (Wave 9A role colours). */
    static int TASK_ACCENT = 0xFF5CAEFF;
    static int REWARD_ACCENT = 0xFFF0B941;
    /** The strip's state bands: a finished page's strip goes quiet green, one awaiting a claim warms to gold. */
    static int PAGE_STRIP_DONE = 0xFF16271C;
    static int PAGE_STRIP_CLAIM = 0xFF2C2314;
    static int GLASS_PAGE_STRIP_DONE = 0x3A287A42;
    static int GLASS_PAGE_STRIP_CLAIM = 0x40A67618;
    /** Card-game flavour text: a step under the body, so it reads as the book's voice, not as instruction. */
    static int FLAVOR_TEXT = 0xFFB8ADA0;
    /** The focused field: white, not the accent, so the accent stays on two things (selection and the spend action). */
    static int FOCUS = 0x66FFFFFF;
    /** Whatever is switched off (a disabled button), and the fade where a list runs under its edge: the panel's own hue. */
    static int DISABLED = 0x4D1E1F22;

    /** A search that matched nothing. */
    static int TEXT_ERROR = 0xFFFF8A8A;
    /** Scrollbar thumb, and while the pointer is over its list. */
    static int SCROLLBAR = 0x5FFFFFFF;
    static int SCROLLBAR_HOVER = 0x99FFFFFF;
    /** Small white marks on tiles (quest link arrow, the Now list dot). */
    static int MARK = 0xFFFFFFFF;
    /** The selected tile ring, the path to it, the picked reward. */
    static int SELECTION = 0xCCFFFFFF;
    /** Dashed outline of optional quests. */
    static int OPTIONAL_OUTLINE = 0x66FFFFFF;
    /** The flash when a tile changes state. */
    static int FLASH = 0xFFFFFFFF;
    /** Minimap: the frame of the visible area, and a startable quest. */
    static int MINIMAP_VIEW = 0xAAFFFFFF;
    static int MINIMAP_OPEN = 0xFF9A9A9A;
    /** Clear glass (the minimap): a cool tint multiplied into the sharp picture behind it. */
    static int GLASS_TINT = 0xFFD6E0F5;
    /** Clear glass: the dimming layer, alpha = how much (Apple suggests 35% over bright content). */
    static int GLASS_CLEAR = 0x5912141A;
    /** Regular glass (panels with text): the tone the blurred picture is pulled towards, alpha = how far. */
    static int GLASS_REGULAR = 0xE01E2025;
    /** An open line under the pointer. */
    static int LINE_OPEN_HOVER = 0xFFEDEDEF;
    /** Behind the pinned-quest overlay and its notices (over the world). */
    static int HUD_BACK = 0x66111214;
    static int HUD_TEXT = 0xFFE0E0E0;
    static int HUD_MUTED = 0xFFB0B0B0;
    /** The task line's own text, its have/need count when unfinished, the dot and the quest name. */
    static int HUD_TASK = 0xFFFFFFFF;
    static int HUD_COUNT_DOT = 0xFF888888;
    static int HUD_QUEST = 0xFFC8C8C8;
    /**
     * The J tracker's frame (2026-10-22, after Jade's tooltip): Jade's dark theme is #131313 at 70% opacity, with a
     * 1px border that runs from #383838 at the top to #242424 at the bottom. The tones are ours, the structure is
     * Jade's (see {@link #frame}). Read from {@code gui/palette.json}, so a pack can restyle it.
     */
    /**
     * The tracker card's Jade-matching frame (2026-10-22, the player: still too dark). Jade's dark theme is #131313
     * with the tooltip alpha of 0.7, and Jade applies it as 0.7 * 255 / 256, so the drawn alpha is 0.697 = 0xB1:
     * #B1131313 inside, #B1383838 at the top and sides, #B1242424 at the bottom.
     */
    static int HUD_TRACKER = 0xB1131313;
    static int HUD_TRACKER_EDGE = 0xB1383838;
    static int HUD_TRACKER_EDGE_BOTTOM = 0xB1242424;
    /** A toast's level line (yellow), and its title (white). */
    static int TOAST_LEVEL = 0xFFFFFF55;
    static int TOAST_TITLE = 0xFFFFFFFF;
    /** The empty part of the experience toast bar, and the toast's own frame (vanilla's #212121 on #555555). */
    static int TOAST_TRACK = 0xFF2A2A2A;
    static int TOAST_FILL = 0xFF212121;
    static int TOAST_EDGE = 0xFF555555;

    /**
     * The pixel look (2026-12-03, the player: "the same look as before, only the lines in pixels"). Set by
     * {@code pixel_style} in the palette. Colours, text and layout stay the theme's; rounded fills and borders are cut
     * in whole-pixel steps, and the marks and tile shapes come from the theme's pixel-art pictures with no smoothing.
     */
    static boolean PIXEL = false;

    /** Screen text scale, separate from Minecraft's GUI scale (2026-10-22). */
    static float textScale = 1f;

    /** Spacing on a 4/8 grid. */
    static final int S1 = 4;
    static final int S2 = 8;
    static final int S3 = 12;
    static final int S4 = 16;

    /**
     * The corner radius of every piece of chrome, in GUI pixels, from {@code corner_radius} in the palette
     * (2026-10-22, the player: the screen was too round to read as Minecraft; 0 is square). The four names keep the
     * old call sites readable, but all of them are the one value now: chips, rows, cards, fields and panels share it.
     * Quest tile shapes and the belt's chevrons are content, not chrome, and do not use it.
     */
    static int CORNER = 2;
    static int R1 = CORNER;
    static int R2 = CORNER;
    static int R3 = CORNER;
    static int R4 = CORNER;

    /** shape/rsquare is a 128px mask whose corners take 23px; shape/rsquare_edge is 32px with 12px corners. */
    private static final int FILL_TEX = 128;
    private static final int FILL_CORNER = 23;
    private static final int EDGE_TEX = 32;
    private static final int EDGE_CORNER = 12;

    private Ui() {
    }

    private static final ResourceLocation PALETTE = new ResourceLocation(Constants.MOD_ID, "gui/palette.json");
    private static final ResourceLocation THEME = new ResourceLocation(Constants.MOD_ID, "gui/theme.json");

    /** Per-chapter and per-quest colour overrides, empty unless a pack supplies {@code gui/theme.json}. */
    private static ThemeOverrides theme = ThemeOverrides.EMPTY;

    /** The theme whose palette and masks are loaded; a change re-reads every shape (2026-10-31). */
    private static String paletteTheme = Themes.DEFAULT;

    /**
     * The last {@link #applyBookLook} result: its effective theme, accent, and high-contrast state. A repeat call with
     * the same three values is a no-op, so a screen may ask on every open without re-reading the palette each time.
     * {@link #loadPalette} resets it to the player's own look, which is what an unthemed book asks for.
     */
    private static String appliedTheme;
    private static String appliedAccent;
    /** The book vessel's palette signature, so two books on the same theme never share one memo hit. */
    private static String appliedShell;
    private static boolean appliedHighContrast;
    private static boolean appliedSet;

    /**
     * Reads {@code assets/kuronami_guide/gui/palette.json} so a resource pack can recolour the whole screen
     * (CRAFT_GUI_RULES: the look is replaceable, no colour lives only in code). Missing keys keep their current value;
     * colours are "#RRGGBB" or "#AARRGGBB". Called when the book arrives and whenever the screen opens, so a pack
     * change applies the next time it is opened.
     */
    static void loadPalette(net.minecraft.server.packs.resources.ResourceManager rm) {
        String themeId = Themes.effective(ClientConfig.theme(), ClientConfig.highContrast());
        loadPaletteFor(rm, themeId);
        appliedTheme = themeId;
        appliedAccent = null;
        appliedShell = null;
        appliedHighContrast = ClientConfig.highContrast();
        appliedSet = true;
    }

    /** Reads the palette layers for one already-effective {@code themeId}; the player's flags are not re-decided. */
    private static void loadPaletteFor(net.minecraft.server.packs.resources.ResourceManager rm, String themeId) {
        boolean pixelBefore = PIXEL;
        restoreDefaults();
        // the optional ground and tile-face pictures follow the palette, but only a changed pack list or theme needs
        // the masks read again (a screen open or a resize must not re-read every shape)
        if (!themeId.equals(paletteTheme)) {
            paletteTheme = themeId;
            Tiles.reload();
        } else {
            Tiles.reloadIfPacksChanged();
        }
        theme = ThemeOverrides.EMPTY;
        try {
            var res = rm.getResource(THEME);
            if (res.isPresent()) {
                try (var reader = res.get().openAsReader()) {
                    theme = ThemeOverrides.parse(com.google.gson.JsonParser.parseReader(reader).getAsJsonObject());
                }
            }
        } catch (Exception ex) {
            Constants.LOG.warn("Could not read {}: {}", THEME, ex.toString());
        }
        com.google.gson.JsonObject o = layeredPalette(rm, themeId);
        applyPaletteColors(o);
        applyCornerRadius(cornerOverride != null ? cornerOverride : integer(o, "corner_radius", CORNER));
        PIXEL = o.has("pixel_style") && o.get("pixel_style").isJsonPrimitive() && o.get("pixel_style").getAsBoolean();
        if (PIXEL != pixelBefore) {
            // Tiles remembers which pictures it already filtered, keyed by texture alone: a changed pixel switch
            // would otherwise keep the previous book's filtering for every picture already drawn
            Tiles.reload();
        }
        if (ClientConfig.highContrast()) {
            applyHighContrast();
        }
        finishPalette();
    }

    /**
     * Every palette colour key onto the field it names; a key the object does not carry keeps the current value.
     * Shared by the base layers ({@code gui/palette.json}, the theme, the pack) and by a book's own palette, so a
     * book restyles exactly the same set of things a pack can.
     */
    private static void applyPaletteColors(com.google.gson.JsonObject o) {
        TEXT = color(o, "text", TEXT);
        MUTED = color(o, "text_muted", MUTED);
        DIM = color(o, "text_dim", DIM);
        BRIGHT = color(o, "text_bright", BRIGHT);
        GROUND = color(o, "ground", GROUND);
        GROUND_SCRIM = color(o, "ground_scrim", (GROUND & 0xFFFFFF) | (GROUND_SCRIM_A << 24));
        PANEL = color(o, "panel", PANEL);
        PANEL_TRANSLUCENT = color(o, "panel_translucent", PANEL_TRANSLUCENT);
        RAIL_CLOSED = color(o, "rail_closed", RAIL_CLOSED);
        FLOATING = color(o, "floating", FLOATING);
        ACCENT = color(o, "accent", ACCENT);
        BADGE = color(o, "badge", BADGE);
        BADGE_TEXT = color(o, "badge_text", BADGE_TEXT);
        OVERLAY_0 = color(o, "overlay", OVERLAY_0);
        OVERLAY_1 = color(o, "overlay_hover", OVERLAY_1);
        OVERLAY_2 = color(o, "overlay_selected", OVERLAY_2);
        OVERLAY_3 = color(o, "overlay_pressed", OVERLAY_3);
        HAIRLINE = color(o, "hairline", HAIRLINE);
        DIVIDER = color(o, "divider", DIVIDER);
        PAGE_HEADER = color(o, "page_header", PAGE_HEADER);
        PAGE_STRIP = color(o, "page_strip", PAGE_STRIP);
        PAGE_FOOTER = color(o, "page_footer", PAGE_FOOTER);
        GLASS_PAGE_HEADER = color(o, "glass_page_header", GLASS_PAGE_HEADER);
        GLASS_PAGE_STRIP = color(o, "glass_page_strip", GLASS_PAGE_STRIP);
        GLASS_PAGE_FOOTER = color(o, "glass_page_footer", GLASS_PAGE_FOOTER);
        PAGE_HEADING = color(o, "page_heading", PAGE_HEADING);
        PAGE_BOLD = color(o, "page_bold", PAGE_BOLD);
        PAGE_CALLOUT = color(o, "page_callout", PAGE_CALLOUT);
        PAGE_CALLOUT_WARN = color(o, "page_callout_warn", PAGE_CALLOUT_WARN);
        GLASS_PAGE_CALLOUT = color(o, "glass_page_callout", GLASS_PAGE_CALLOUT);
        GLASS_PAGE_CALLOUT_WARN = color(o, "glass_page_callout_warn", GLASS_PAGE_CALLOUT_WARN);
        CALLOUT_WARN = color(o, "callout_warn", CALLOUT_WARN);
        PAGE_STAGE = color(o, "page_stage", PAGE_STAGE);
        RECIPE_PANEL = color(o, "recipe_panel", RECIPE_PANEL);
        RECIPE_PANEL_EDGE = color(o, "recipe_panel_edge", RECIPE_PANEL_EDGE);
        TASK_ACCENT = color(o, "task_accent", TASK_ACCENT);
        REWARD_ACCENT = color(o, "reward_accent", REWARD_ACCENT);
        PAGE_STRIP_DONE = color(o, "page_strip_done", PAGE_STRIP_DONE);
        PAGE_STRIP_CLAIM = color(o, "page_strip_claim", PAGE_STRIP_CLAIM);
        GLASS_PAGE_STRIP_DONE = color(o, "glass_page_strip_done", GLASS_PAGE_STRIP_DONE);
        GLASS_PAGE_STRIP_CLAIM = color(o, "glass_page_strip_claim", GLASS_PAGE_STRIP_CLAIM);
        FLAVOR_TEXT = color(o, "flavor_text", FLAVOR_TEXT);
        FOCUS = color(o, "focus", FOCUS);
        DISABLED = color(o, "disabled", DISABLED);
        Tiles.GREEN = color(o, "done", Tiles.GREEN);
        Tiles.GREEN_DARK = color(o, "done_dark", Tiles.GREEN_DARK);
        Tiles.GREEN_TEXT = color(o, "done_text", Tiles.GREEN_TEXT);
        Tiles.TILE_LOCKED = color(o, "tile_locked", Tiles.TILE_LOCKED);
        Tiles.INK = color(o, "ink", Tiles.INK);
        Tiles.WHITE = color(o, "tile_white", Tiles.WHITE);
        Tiles.GREEN_BRIGHT = color(o, "done_bright", Tiles.GREEN_BRIGHT);
        Tiles.GREEN_SETTLED = color(o, "done_settled", Tiles.GREEN_SETTLED);
        Tiles.GREY = color(o, "tile_open", Tiles.GREY);
        Tiles.BLUE = color(o, "progress", Tiles.BLUE);
        Tiles.BLUE_DARK = color(o, "progress_dark", Tiles.BLUE_DARK);
        // the waterline follows "progress" unless a pack sets its own
        Tiles.SURFACE = o.has("progress_surface") ? color(o, "progress_surface", Tiles.SURFACE) : Tiles.surfaceOf(Tiles.BLUE);
        Tiles.GOLD = color(o, "reward", Tiles.GOLD);
        Tiles.RED = color(o, "excluded", Tiles.RED);
        ProgressScreen.LINE_OPEN = color(o, "line_open", ProgressScreen.LINE_OPEN);
        ProgressScreen.LINE_CLOSED = color(o, "line_closed", ProgressScreen.LINE_CLOSED);
        ProgressScreen.LINE_CLOSED_ON = color(o, "line_closed_hover", ProgressScreen.LINE_CLOSED_ON);
        TEXT_ERROR = color(o, "text_error", TEXT_ERROR);
        SCROLLBAR = color(o, "scrollbar", SCROLLBAR);
        SCROLLBAR_HOVER = color(o, "scrollbar_hover", SCROLLBAR_HOVER);
        MARK = color(o, "mark", MARK);
        SELECTION = color(o, "selection", SELECTION);
        OPTIONAL_OUTLINE = color(o, "optional_outline", OPTIONAL_OUTLINE);
        FLASH = color(o, "flash", FLASH);
        MINIMAP_VIEW = color(o, "minimap_view", MINIMAP_VIEW);
        MINIMAP_OPEN = color(o, "minimap_open", MINIMAP_OPEN);
        GLASS_TINT = color(o, "glass_tint", GLASS_TINT);
        GLASS_CLEAR = color(o, "glass_clear", GLASS_CLEAR);
        GLASS_REGULAR = color(o, "glass_regular", GLASS_REGULAR);
        ProgressScreen.LINE_REQUIRES = color(o, "line_requires", ProgressScreen.LINE_REQUIRES);
        ProgressScreen.LINE_UNLOCKS = color(o, "line_unlocks", ProgressScreen.LINE_UNLOCKS);
        LINE_OPEN_HOVER = color(o, "line_open_hover", LINE_OPEN_HOVER);
        HUD_BACK = color(o, "hud_back", HUD_BACK);
        HUD_TEXT = color(o, "hud_text", HUD_TEXT);
        HUD_MUTED = color(o, "hud_muted", HUD_MUTED);
        HUD_TRACKER = color(o, "hud_tracker", HUD_TRACKER);
        HUD_TRACKER_EDGE = color(o, "hud_tracker_edge", HUD_TRACKER_EDGE);
        HUD_TRACKER_EDGE_BOTTOM = color(o, "hud_tracker_edge_bottom", HUD_TRACKER_EDGE_BOTTOM);
        TOAST_TRACK = color(o, "toast_track", TOAST_TRACK);
        TOAST_FILL = color(o, "toast_fill", TOAST_FILL);
        TOAST_EDGE = color(o, "toast_edge", TOAST_EDGE);
    }

    /** The readability switch's own colours, applied on top of any theme, pack or book. */
    private static void applyHighContrast() {
        // readability over the pack's palette: white text on a near-black ground, and a warmer selection
        TEXT = 0xFFFFFFFF;
        MUTED = 0xFFEAEAEA;
        DIM = 0xFFCFCFCF;
        BRIGHT = 0xFFFFFFFF;
        GROUND = 0xFF0E0F12;
        // high contrast is about reading the screen, so the world does not show through there
        GROUND_SCRIM = 0xFA0E0F12;
        PANEL = 0xFF17181C;
        PANEL_TRANSLUCENT = 0xFA17181C;
        RAIL_CLOSED = 0xFA0B0C0E;
        FLOATING = 0xFF000000;
        HAIRLINE = 0x66FFFFFF;
        DIVIDER = 0x33FFFFFF;
        ACCENT = 0xFFFFC400;
        SELECTION = 0xFFFFFFFF;
        PAGE_HEADER = 0xFF22242B;
        PAGE_STRIP = 0xFF121318;
        PAGE_FOOTER = 0xFF0D0E12;
        GLASS_PAGE_HEADER = 0x24FFFFFF;
        GLASS_PAGE_STRIP = 0x48000000;
        GLASS_PAGE_FOOTER = 0x60000000;
        PAGE_HEADING = 0xFFFFE066;
        PAGE_BOLD = 0xFFFFFFFF;
        PAGE_CALLOUT = 0xFF142230;
        PAGE_CALLOUT_WARN = 0xFF331B12;
        GLASS_PAGE_CALLOUT = 0x4D2A6CA8;
        GLASS_PAGE_CALLOUT_WARN = 0x59BA441C;
        CALLOUT_WARN = 0xFFFFC400;
        PAGE_STAGE = 0x00000000;
        RECIPE_PANEL = 0xFF141414;
        RECIPE_PANEL_EDGE = 0xFFFFFFFF;
        TASK_ACCENT = 0xFF8ECFFF;
        REWARD_ACCENT = 0xFFFFC400;
        PAGE_STRIP_DONE = 0xFF12271A;
        PAGE_STRIP_CLAIM = 0xFF2A2110;
        GLASS_PAGE_STRIP_DONE = 0x402A7A42;
        GLASS_PAGE_STRIP_CLAIM = 0x4DA67618;
        FLAVOR_TEXT = 0xFFE8E8E8;
        HUD_TEXT = 0xFFFFFFFF;
        HUD_MUTED = 0xFFE0E0E0;
        HUD_TRACKER = 0xFA0B0C0E;
        HUD_TRACKER_EDGE = 0x66FFFFFF;
        HUD_TRACKER_EDGE_BOTTOM = 0x33FFFFFF;
    }

    /** Re-derives what depends on the final colours; run once after every layer is applied. */
    private static void finishPalette() {
        light = TextContrast.luminance(paletteBackground()) >= TextContrast.LIGHT_BACKGROUND;
        INK.clear();
        ProgressScreen.paletteChanged();
    }

    /** The theme whose palette and masks are currently loaded, including any per-book override. */
    static String activeTheme() {
        return paletteTheme;
    }

    public static void reloadPalette() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null && mc.getResourceManager() != null) {
            loadPalette(mc.getResourceManager());
        }
    }

    /** Drops the remembered book look and re-reads the palette after a resource pack reload. */
    static void invalidatePalette() {
        appliedSet = false;
        reloadPalette();
    }

    /**
     * The book a screen is showing may carry its author's own look: its theme and an accent colour beside it. The
     * author wins over the player's theme, but never over high contrast, which is a readability switch the player
     * turned on for themselves. A call with the same effective theme, accent, vessel palette and contrast as the
     * last one does nothing, so opening a screen again costs no palette read. Passing {@code null}s asks for the
     * player's own look.
     */
    static void applyBookLook(String bookTheme, String bookAccentHex) {
        applyLook(bookTheme, bookAccentHex, BookShell.EMPTY, null, null);
    }

    /** Applies a theme/accent together with a standalone vessel palette (used by the pack library hub). */
    static void applyBookLook(String bookTheme, String bookAccentHex, BookShell shell) {
        applyLook(bookTheme, bookAccentHex, shell == null ? BookShell.EMPTY : shell, null, null);
    }

    /**
     * The same for one book's whole meta: its theme and accent plus its vessel palette (external palette file, inline
     * colours, radius, pixel style) and its recipe-panel colours. Every MOD's book is applied on its own, so the
     * previous book's colours never linger: the base layers are re-read before the book layer is put on top.
     */
    static void applyBookLook(ClientModel.BookMeta book) {
        if (book == null) {
            applyLook(null, null, BookShell.EMPTY, null, null);
            return;
        }
        applyLook(book.theme(), book.accent(), book.shell(), book.recipePanel(), book.recipePanelEdge());
    }

    private static void applyLook(String bookTheme, String bookAccentHex, BookShell shell,
                                  String bookRecipePanel, String bookRecipePanelEdge) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        boolean hasClient = mc != null && mc.getResourceManager() != null;
        // without a client (unit tests) the raw fields are read: asking through the methods would try to load the
        // player's config file from a game directory that does not exist there
        boolean highContrast = hasClient ? ClientConfig.highContrast() : ClientConfig.highContrast;
        String playerTheme = hasClient ? ClientConfig.theme() : ClientConfig.theme;
        String effectiveTheme = highContrast ? Themes.DEFAULT
                : Themes.isKnown(bookTheme) ? Themes.normalize(bookTheme) : playerTheme;
        Integer rgb = highContrast ? null : accentRgb(bookAccentHex);
        String accentKey = rgb == null ? null : Integer.toHexString(rgb);
        BookShell vessel = shell == null ? BookShell.EMPTY : shell;
        String shellKey = vessel.palette().signature() + "|" + bookRecipePanel + "|" + bookRecipePanelEdge;
        if (appliedSet && effectiveTheme.equals(appliedTheme) && highContrast == appliedHighContrast
                && java.util.Objects.equals(accentKey, appliedAccent)
                && java.util.Objects.equals(shellKey, appliedShell)) {
            return;
        }
        if (hasClient) {
            loadPaletteFor(mc.getResourceManager(), effectiveTheme);
            if (!highContrast) {
                applyBookPalette(vessel, mc.getResourceManager(), bookRecipePanel, bookRecipePanelEdge);
            }
        } else {
            // no client (unit tests): the compiled defaults stand in for the base layers, the book layer still applies
            restoreDefaults();
            if (!highContrast) {
                applyBookPalette(vessel, null, bookRecipePanel, bookRecipePanelEdge);
            }
        }
        finishPalette();
        if (rgb != null) {
            int accent = 0xFF000000 | rgb;
            ACCENT = accent;
            PAGE_HEADING = ink(PANEL, accent);
            PAGE_HEADER = blendRgb(PAGE_HEADER, accent, 0.12f);
            GLASS_PAGE_HEADER = blendRgb(GLASS_PAGE_HEADER, accent, 0.16f);
            OVERLAY_2 = blendRgb(OVERLAY_2, accent, 0.18f);
        }
        appliedTheme = effectiveTheme;
        appliedAccent = accentKey;
        appliedShell = shellKey;
        appliedHighContrast = highContrast;
        appliedSet = true;
    }

    /**
     * The book's own layer on top of the base palette: its external palette file (if any) under its inline colours,
     * then its corner radius and pixel switch, then its recipe-panel colours. High contrast never gets here.
     */
    private static void applyBookPalette(BookShell shell, net.minecraft.server.packs.resources.ResourceManager rm,
                                         String bookRecipePanel, String bookRecipePanelEdge) {
        BookShell.PaletteSpec spec = shell.palette().resolved(rm);
        com.google.gson.JsonObject colors = spec.colorsJson();
        if (colors.size() > 0) {
            applyPaletteColors(colors);
        }
        if (spec.cornerRadius() != null && cornerOverride == null) {
            applyCornerRadius(spec.cornerRadius());
        }
        if (spec.pixelStyle() != null && spec.pixelStyle() != PIXEL) {
            PIXEL = spec.pixelStyle();
            // the masks' filtering depends on the pixel switch; Tiles' prepared set must not outlive it
            Tiles.reload();
        }
        Integer panel = argb(bookRecipePanel);
        if (panel != null) {
            RECIPE_PANEL = panel;
        }
        Integer edge = argb(bookRecipePanelEdge);
        if (edge != null) {
            RECIPE_PANEL_EDGE = edge;
        }
    }

    /** A colour written as text, read as an opaque ARGB, or null when it is not a colour. */
    private static Integer argb(String hex) {
        if (hex == null || hex.isBlank()) {
            return null;
        }
        Integer parsed = ThemeOverrides.parseColor(new com.google.gson.JsonPrimitive(hex.trim()));
        if (parsed == null) {
            return null;
        }
        int value = parsed;
        return (value & 0xFF000000) == 0 ? 0xFF000000 | value : value;
    }

    /** The RGB of an author's accent written as a colour, or null when it is not one. */
    private static Integer accentRgb(String hex) {
        if (hex == null || hex.isBlank()) {
            return null;
        }
        Integer parsed = ThemeOverrides.parseColor(new com.google.gson.JsonPrimitive(hex));
        return parsed == null ? null : parsed & 0xFFFFFF;
    }

    /** Blends the RGB of {@code base} towards {@code tint}; the maths is {@link TextContrast}'s, so tests can reach it. */
    static int blendRgb(int base, int tint, float amount) {
        return TextContrast.blendRgb(base, tint, amount);
    }

    /** The colours as compiled, so switching from a pack to one that sets fewer keys does not keep the first pack's. */
    private static int[] defaults;

    private static int[] current() {
        return COLOR_SLOTS.stream().mapToInt(s -> s.get().getAsInt()).toArray();
    }

    /** One restorable colour: its name and how to read and write the field behind it. The table below is the
     *  single list both {@link #current()} and {@link #restoreDefaults()} read (2026-12-09 review), so the two
     *  cannot drift apart by position the way two hand-kept lists could. */
    record ColorSlot(String name, java.util.function.IntSupplier get, java.util.function.IntConsumer set) {
    }

    private static ColorSlot slot(String name, java.util.function.IntSupplier get,
                                  java.util.function.IntConsumer set) {
        return new ColorSlot(name, get, set);
    }

    static final java.util.List<ColorSlot> COLOR_SLOTS = java.util.List.of(
            slot("TEXT", () -> TEXT, v -> TEXT = v),
            slot("MUTED", () -> MUTED, v -> MUTED = v),
            slot("DIM", () -> DIM, v -> DIM = v),
            slot("BRIGHT", () -> BRIGHT, v -> BRIGHT = v),
            slot("GROUND", () -> GROUND, v -> GROUND = v),
            slot("PANEL", () -> PANEL, v -> PANEL = v),
            slot("PANEL_TRANSLUCENT", () -> PANEL_TRANSLUCENT, v -> PANEL_TRANSLUCENT = v),
            slot("RAIL_CLOSED", () -> RAIL_CLOSED, v -> RAIL_CLOSED = v),
            slot("FLOATING", () -> FLOATING, v -> FLOATING = v),
            slot("ACCENT", () -> ACCENT, v -> ACCENT = v),
            slot("BADGE", () -> BADGE, v -> BADGE = v),
            slot("BADGE_TEXT", () -> BADGE_TEXT, v -> BADGE_TEXT = v),
            slot("OVERLAY_0", () -> OVERLAY_0, v -> OVERLAY_0 = v),
            slot("OVERLAY_1", () -> OVERLAY_1, v -> OVERLAY_1 = v),
            slot("OVERLAY_2", () -> OVERLAY_2, v -> OVERLAY_2 = v),
            slot("OVERLAY_3", () -> OVERLAY_3, v -> OVERLAY_3 = v),
            slot("HAIRLINE", () -> HAIRLINE, v -> HAIRLINE = v),
            slot("DIVIDER", () -> DIVIDER, v -> DIVIDER = v),
            slot("FOCUS", () -> FOCUS, v -> FOCUS = v),
            slot("DISABLED", () -> DISABLED, v -> DISABLED = v),
            slot("Tiles.GREEN", () -> Tiles.GREEN, v -> Tiles.GREEN = v),
            slot("Tiles.GREEN_DARK", () -> Tiles.GREEN_DARK, v -> Tiles.GREEN_DARK = v),
            slot("Tiles.GREEN_TEXT", () -> Tiles.GREEN_TEXT, v -> Tiles.GREEN_TEXT = v),
            slot("Tiles.TILE_LOCKED", () -> Tiles.TILE_LOCKED, v -> Tiles.TILE_LOCKED = v),
            slot("Tiles.INK", () -> Tiles.INK, v -> Tiles.INK = v),
            slot("Tiles.WHITE", () -> Tiles.WHITE, v -> Tiles.WHITE = v),
            slot("Tiles.GREEN_BRIGHT", () -> Tiles.GREEN_BRIGHT, v -> Tiles.GREEN_BRIGHT = v),
            slot("Tiles.GREEN_SETTLED", () -> Tiles.GREEN_SETTLED, v -> Tiles.GREEN_SETTLED = v),
            slot("Tiles.GREY", () -> Tiles.GREY, v -> Tiles.GREY = v),
            slot("Tiles.BLUE", () -> Tiles.BLUE, v -> Tiles.BLUE = v),
            slot("Tiles.BLUE_DARK", () -> Tiles.BLUE_DARK, v -> Tiles.BLUE_DARK = v),
            slot("Tiles.GOLD", () -> Tiles.GOLD, v -> Tiles.GOLD = v),
            slot("Tiles.RED", () -> Tiles.RED, v -> Tiles.RED = v),
            slot("ProgressScreen.LINE_OPEN", () -> ProgressScreen.LINE_OPEN, v -> ProgressScreen.LINE_OPEN = v),
            slot("ProgressScreen.LINE_CLOSED", () -> ProgressScreen.LINE_CLOSED, v -> ProgressScreen.LINE_CLOSED = v),
            slot("ProgressScreen.LINE_CLOSED_ON", () -> ProgressScreen.LINE_CLOSED_ON, v -> ProgressScreen.LINE_CLOSED_ON = v),
            slot("TEXT_ERROR", () -> TEXT_ERROR, v -> TEXT_ERROR = v),
            slot("SCROLLBAR", () -> SCROLLBAR, v -> SCROLLBAR = v),
            slot("SCROLLBAR_HOVER", () -> SCROLLBAR_HOVER, v -> SCROLLBAR_HOVER = v),
            slot("MARK", () -> MARK, v -> MARK = v),
            slot("SELECTION", () -> SELECTION, v -> SELECTION = v),
            slot("OPTIONAL_OUTLINE", () -> OPTIONAL_OUTLINE, v -> OPTIONAL_OUTLINE = v),
            slot("FLASH", () -> FLASH, v -> FLASH = v),
            slot("MINIMAP_VIEW", () -> MINIMAP_VIEW, v -> MINIMAP_VIEW = v),
            slot("MINIMAP_OPEN", () -> MINIMAP_OPEN, v -> MINIMAP_OPEN = v),
            slot("LINE_OPEN_HOVER", () -> LINE_OPEN_HOVER, v -> LINE_OPEN_HOVER = v),
            slot("HUD_BACK", () -> HUD_BACK, v -> HUD_BACK = v),
            slot("HUD_TEXT", () -> HUD_TEXT, v -> HUD_TEXT = v),
            slot("HUD_MUTED", () -> HUD_MUTED, v -> HUD_MUTED = v),
            slot("HUD_TRACKER", () -> HUD_TRACKER, v -> HUD_TRACKER = v),
            slot("HUD_TRACKER_EDGE", () -> HUD_TRACKER_EDGE, v -> HUD_TRACKER_EDGE = v),
            slot("HUD_TRACKER_EDGE_BOTTOM", () -> HUD_TRACKER_EDGE_BOTTOM, v -> HUD_TRACKER_EDGE_BOTTOM = v),
            slot("TOAST_TRACK", () -> TOAST_TRACK, v -> TOAST_TRACK = v),
            slot("TOAST_FILL", () -> TOAST_FILL, v -> TOAST_FILL = v),
            slot("TOAST_EDGE", () -> TOAST_EDGE, v -> TOAST_EDGE = v),
            slot("GLASS_TINT", () -> GLASS_TINT, v -> GLASS_TINT = v),
            slot("GLASS_CLEAR", () -> GLASS_CLEAR, v -> GLASS_CLEAR = v),
            slot("GLASS_REGULAR", () -> GLASS_REGULAR, v -> GLASS_REGULAR = v),
            slot("ProgressScreen.LINE_REQUIRES", () -> ProgressScreen.LINE_REQUIRES, v -> ProgressScreen.LINE_REQUIRES = v),
            slot("ProgressScreen.LINE_UNLOCKS", () -> ProgressScreen.LINE_UNLOCKS, v -> ProgressScreen.LINE_UNLOCKS = v),
            slot("PAGE_HEADER", () -> PAGE_HEADER, v -> PAGE_HEADER = v),
            slot("PAGE_STRIP", () -> PAGE_STRIP, v -> PAGE_STRIP = v),
            slot("PAGE_FOOTER", () -> PAGE_FOOTER, v -> PAGE_FOOTER = v),
            slot("GLASS_PAGE_HEADER", () -> GLASS_PAGE_HEADER, v -> GLASS_PAGE_HEADER = v),
            slot("GLASS_PAGE_STRIP", () -> GLASS_PAGE_STRIP, v -> GLASS_PAGE_STRIP = v),
            slot("GLASS_PAGE_FOOTER", () -> GLASS_PAGE_FOOTER, v -> GLASS_PAGE_FOOTER = v),
            slot("PAGE_HEADING", () -> PAGE_HEADING, v -> PAGE_HEADING = v),
            slot("PAGE_BOLD", () -> PAGE_BOLD, v -> PAGE_BOLD = v),
            slot("PAGE_CALLOUT", () -> PAGE_CALLOUT, v -> PAGE_CALLOUT = v),
            slot("PAGE_CALLOUT_WARN", () -> PAGE_CALLOUT_WARN, v -> PAGE_CALLOUT_WARN = v),
            slot("GLASS_PAGE_CALLOUT", () -> GLASS_PAGE_CALLOUT, v -> GLASS_PAGE_CALLOUT = v),
            slot("GLASS_PAGE_CALLOUT_WARN", () -> GLASS_PAGE_CALLOUT_WARN, v -> GLASS_PAGE_CALLOUT_WARN = v),
            slot("CALLOUT_WARN", () -> CALLOUT_WARN, v -> CALLOUT_WARN = v),
            slot("PAGE_STAGE", () -> PAGE_STAGE, v -> PAGE_STAGE = v),
            slot("RECIPE_PANEL", () -> RECIPE_PANEL, v -> RECIPE_PANEL = v),
            slot("RECIPE_PANEL_EDGE", () -> RECIPE_PANEL_EDGE, v -> RECIPE_PANEL_EDGE = v),
            slot("TASK_ACCENT", () -> TASK_ACCENT, v -> TASK_ACCENT = v),
            slot("REWARD_ACCENT", () -> REWARD_ACCENT, v -> REWARD_ACCENT = v),
            slot("PAGE_STRIP_DONE", () -> PAGE_STRIP_DONE, v -> PAGE_STRIP_DONE = v),
            slot("PAGE_STRIP_CLAIM", () -> PAGE_STRIP_CLAIM, v -> PAGE_STRIP_CLAIM = v),
            slot("GLASS_PAGE_STRIP_DONE", () -> GLASS_PAGE_STRIP_DONE, v -> GLASS_PAGE_STRIP_DONE = v),
            slot("GLASS_PAGE_STRIP_CLAIM", () -> GLASS_PAGE_STRIP_CLAIM, v -> GLASS_PAGE_STRIP_CLAIM = v),
            slot("FLAVOR_TEXT", () -> FLAVOR_TEXT, v -> FLAVOR_TEXT = v));

    private static void restoreDefaults() {
        applyCornerRadius(2);
        PIXEL = false;
        if (defaults == null) {
            defaults = current();
            return;
        }
        for (int i = 0; i < COLOR_SLOTS.size(); i++) {
            COLOR_SLOTS.get(i).set().accept(defaults[i]);
        }
    }

    /**
     * A palette colour for one node: the palette's value, overridden by the node's chapter, then by the node itself
     * ({@code gui/theme.json}). High contrast is a readability switch, so it wins over any pack override.
     */
    static int themed(String key, int fallback, String nodeKey) {
        if (ClientConfig.highContrast()) {
            return fallback;
        }
        return theme.resolve(key, fallback, nodeKey);
    }

    /**
     * A fixed text colour made readable on the current palette's light background (2026-10-31: on paper the toast
     * yellows, whites and item names were fixed in code, so the palette could not reach them). A dark background
     * returns the colour untouched, so the default theme keeps every colour it had. The maths lives in
     * {@link TextContrast} because the tests run without the game; this is the one call the drawing code uses.
     */
    static int onLight(int argb) {
        return light ? ink(paletteBackground(), argb) : argb;
    }

    /** How much of the ground the default theme keeps over the world: 0xA6 = 65%, so 35% of the world shows. */
    private static final int GROUND_SCRIM_A = 0xA6;

    /** Whether the palette's background is light; set once per {@link #loadPalette}, false for the default theme. */
    private static boolean light;
    /** The surface text sits on while {@link #onSurface} runs, 0 when it is the palette's own. */
    private static int surfaceOverride;
    /** (background, colour) to the readable colour; the same few pairs repeat every frame. Cleared with the palette. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap INK =
            new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    /** The surface text is judged against: the map ground, or the panel when the ground is see-through. */
    private static int paletteBackground() {
        return (GROUND >>> 24) == 0 ? PANEL : GROUND;
    }

    private static int textBackground() {
        return surfaceOverride != 0 ? surfaceOverride : paletteBackground();
    }

    /** Whether the palette is a light one (a light theme); always false for the default theme and high contrast. */
    static boolean isLight() {
        return light;
    }

    private static int ink(int background, int argb) {
        if ((argb >>> 24) == 0) {
            return argb;
        }
        // keyed on RGB only, so a fading HUD's alpha steps share one entry
        long key = ((long) background << 32) | (argb & 0xFFFFFFL);
        int rgb;
        if (INK.containsKey(key)) {
            rgb = INK.get(key);
        } else {
            rgb = TextContrast.readableAgainst(background, 0xFF000000 | argb) & 0xFFFFFF;
            INK.put(key, rgb);
        }
        return (argb & 0xFF000000) | rgb;
    }

    /**
     * Draws {@code body} as if its text sat on {@code surfaceRgb} rather than on the palette's background: a light
     * theme's text and icon colours are pulled towards readable on it, darker or lighter as it needs. For text a light
     * theme puts over a chapter's own background picture, which can be as dark as stone (the player chose this over a
     * paper band, 2026-10-31). Does nothing for a dark palette, so the default theme is untouched.
     */
    static void onSurface(int surfaceRgb, Runnable body) {
        if (!light) {
            body.run();
            return;
        }
        int text = TEXT;
        int muted = MUTED;
        int dim = DIM;
        int bright = BRIGHT;
        saved = new int[]{text, muted, dim, bright};
        int surface = 0xFF000000 | surfaceRgb;
        surfaceOverride = surface;
        TEXT = ink(surface, text);
        MUTED = ink(surface, muted);
        DIM = ink(surface, dim);
        BRIGHT = ink(surface, bright);
        try {
            body.run();
        } finally {
            TEXT = text;
            MUTED = muted;
            DIM = dim;
            BRIGHT = bright;
            surfaceOverride = 0;
            saved = null;
        }
    }

    /** The palette colours {@link #onSurface} replaced, while it runs. */
    private static int[] saved;

    /**
     * Inside {@link #onSurface}, draws {@code body} with the palette's own colours and background again: for things in
     * the title row that bring their own surface (the gold claim button, the search field), which sit on that surface
     * and not on the chapter's picture (independent review, 2026-10-31). Outside it, just runs {@code body}.
     */
    static void offSurface(Runnable body) {
        if (saved == null) {
            body.run();
            return;
        }
        int[] own = saved;
        int surface = surfaceOverride;
        int text = TEXT;
        int muted = MUTED;
        int dim = DIM;
        int bright = BRIGHT;
        TEXT = own[0];
        MUTED = own[1];
        DIM = own[2];
        BRIGHT = own[3];
        surfaceOverride = 0;
        saved = null;
        try {
            body.run();
        } finally {
            TEXT = text;
            MUTED = muted;
            DIM = dim;
            BRIGHT = bright;
            surfaceOverride = surface;
            saved = own;
        }
    }

    /**
     * Text whose own colours ({@code §} codes and styled components: imported FTB Quests titles and descriptions,
     * item rarities) are made readable on a light background the way {@link #onLight} does for a fixed colour. The
     * colour passed to {@code drawString} only reaches characters without a colour of their own, so on paper the
     * imported yellows and aquas stayed unreadable without this (2026-10-31). A dark palette returns the text as it is.
     */
    static FormattedCharSequence readable(FormattedCharSequence s) {
        if (!light) {
            return s;
        }
        int background = textBackground();
        return new FormattedCharSequence() {
            @Override
            public boolean accept(net.minecraft.util.FormattedCharSink sink) {
                // a run of glyphs shares one Style, so one remembered pair saves the lookup for all but the first
                Style[] last = {null, null};
                return s.accept((index, style, codePoint) -> {
                    if (style != last[0]) {
                        last[0] = style;
                        last[1] = readable(style, background);
                    }
                    return sink.accept(index, last[1], codePoint);
                });
            }
        };
    }

    static FormattedCharSequence readable(Component c) {
        return readable(c.getVisualOrderText());
    }

    /** {@code §} codes are read and the text is bidi-ordered and shaped as {@code drawString(String)} would. */
    static FormattedCharSequence readable(String s) {
        return readable(net.minecraft.locale.Language.getInstance().getVisualOrder(FormattedText.of(s)));
    }

    private static Style readable(Style style, int background) {
        TextColor color = style.getColor();
        if (color == null) {
            return style;
        }
        int rgb = ink(background, 0xFF000000 | color.getValue()) & 0xFFFFFF;
        return rgb == color.getValue() ? style : style.withColor(rgb);
    }

    /** Every glyph of {@code s} set in italic, surviving inline {@code §l...§r} or colour codes that reset {@code §o}. */
    static FormattedCharSequence italic(String s) {
        FormattedCharSequence base = net.minecraft.locale.Language.getInstance().getVisualOrder(FormattedText.of(s));
        return sink -> {
            Style[] last = {null, null};
            return base.accept((index, style, codePoint) -> {
                if (style != last[0]) {
                    last[0] = style;
                    last[1] = style.withItalic(true);
                }
                return sink.accept(index, last[1], codePoint);
            });
        };
    }

    /** Bold glyphs without an explicit colour take {@code boldArgb}; an explicit colour code is never overridden. */
    static FormattedCharSequence emphasizeBold(String s, int boldArgb) {
        FormattedCharSequence base = net.minecraft.locale.Language.getInstance().getVisualOrder(FormattedText.of(s));
        return sink -> {
            Style[] last = {null, null};
            return base.accept((index, style, codePoint) -> {
                if (style != last[0]) {
                    last[0] = style;
                    last[1] = style.isBold() && style.getColor() == null
                            ? style.withColor(boldArgb & 0xFFFFFF) : style;
                }
                return sink.accept(index, last[1], codePoint);
            });
        };
    }

    /**
     * A toast's line: the plain string as before on a dark palette, the readable sequence on a light one. Toasts
     * draw at the vanilla scale, so this is {@code drawString} without {@link #text}'s scaling.
     */
    static void toastText(GuiGraphics g, Font font, String s, int x, int y, int argb) {
        if (light) {
            g.drawString(font, readable(s), x, y, argb, false);
        } else {
            g.drawString(font, s, x, y, argb, false);
        }
    }

    private static int color(com.google.gson.JsonObject o, String key, int fallback) {
        if (!o.has(key)) {
            return fallback;
        }
        try {
            String s = o.get(key).getAsString().trim();
            String hex = s.startsWith("#") ? s.substring(1) : s;
            long v = Long.parseLong(hex, 16);
            return (int) (hex.length() <= 6 ? 0xFF000000L | v : v);
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Bad colour for {} in {}: {}", key, PALETTE, o.get(key));
            return fallback;
        }
    }

    /** A whole number of GUI pixels; a missing or bad value keeps the fallback. */
    private static int integer(com.google.gson.JsonObject o, String key, int fallback) {
        if (!o.has(key)) {
            return fallback;
        }
        try {
            return o.get(key).getAsInt();
        } catch (RuntimeException ex) {
            Constants.LOG.warn("Bad number for {} in {}: {}", key, PALETTE, o.get(key));
            return fallback;
        }
    }

    /** The one corner radius every chrome surface uses; 0 is square, and the mask is nine-sliced for anything between. */
    static void applyCornerRadius(int guiPixels) {
        CORNER = Math.max(0, Math.min(64, guiPixels));
        R1 = R2 = R3 = R4 = CORNER;
    }

    /** Dev tour only: a radius that outlives palette reloads (the screen reloads the palette when it opens). */
    private static Integer cornerOverride;

    /** Dev tour only: hold the radius at {@code guiPixels} until {@link #clearCornerRadius()}. */
    static void setCornerRadius(int guiPixels) {
        cornerOverride = guiPixels;
        applyCornerRadius(guiPixels);
    }

    /** Dev tour only: go back to the palette's radius at the next load. */
    static void clearCornerRadius() {
        cornerOverride = null;
    }

    /**
     * The palette in three layers, lowest first: the mod's own file, the selected theme's (skipped for
     * {@code default}), then a resource pack's. The pack stays on top, as it always was, but only when the stack's top
     * layer really is a pack ({@link Themes#packResourceId}): with no pack installed the mod's own file is the only
     * entry, and it must not be layered over the theme as if a pack had supplied it (2026-10-31).
     */
    private static com.google.gson.JsonObject layeredPalette(
            net.minecraft.server.packs.resources.ResourceManager rm, String themeId) {
        var stack = rm.getResourceStack(PALETTE);
        com.google.gson.JsonObject mod = stack.isEmpty()
                ? new com.google.gson.JsonObject()
                : readJson(stack.get(0), PALETTE);
        com.google.gson.JsonObject themed = new com.google.gson.JsonObject();
        String themePath = Themes.palette(themeId);
        if (themePath != null) {
            ResourceLocation id = new ResourceLocation(Constants.MOD_ID, themePath);
            var res = rm.getResource(id);
            if (res.isPresent()) {
                themed = readJson(res.get(), id);
            }
        }
        com.google.gson.JsonObject pack = new com.google.gson.JsonObject();
        if (!stack.isEmpty()) {
            java.util.List<String> sourceIds = new java.util.ArrayList<>(stack.size());
            for (var res : stack) {
                sourceIds.add(res.sourcePackId());
            }
            if (Themes.packResourceId(sourceIds, stack.get(0).sourcePackId()).isPresent()) {
                pack = readJson(stack.get(stack.size() - 1), PALETTE);
            }
        }
        return Themes.resolve(mod, themeId, themed, pack);
    }

    private static com.google.gson.JsonObject readJson(
            net.minecraft.server.packs.resources.Resource res, ResourceLocation id) {
        try (var reader = res.openAsReader()) {
            return com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
        } catch (Exception ex) {
            Constants.LOG.warn("Could not read {}: {}", id, ex.toString());
            return new com.google.gson.JsonObject();
        }
    }

    /** A rounded fill. Corners are the top-left of {@code shape/rsquare}, so every rounded box matches. */
    static void surface(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        if (w <= 0 || h <= 0) {
            return;
        }
        if (PIXEL) {
            steppedFill(g, x, y, w, h, radius, argb);
            return;
        }
        int r = Math.min(Math.min(radius, Math.min(w, h) / 2), FILL_CORNER);
        if (r < 1) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        int m = FILL_TEX - 2 * FILL_CORNER;
        int e = FILL_TEX - FILL_CORNER;
        ResourceLocation fill = Tiles.guiTexture("shape/rsquare");
        tint(g, argb);
        { g.pose().pushPose(); g.pose().translate(x + r, y, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, FILL_CORNER, 0, m, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + r, y + h - r, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, FILL_CORNER, e, m, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x, y + r, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (h - 2 * r) / (float) (m), 1.0F); g.blit(fill, 0, 0, 0, FILL_CORNER, FILL_CORNER, m, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + w - r, y + r, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (h - 2 * r) / (float) (m), 1.0F); g.blit(fill, 0, 0, e, FILL_CORNER, FILL_CORNER, m, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + r, y + r, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (h - 2 * r) / (float) (m), 1.0F); g.blit(fill, 0, 0, FILL_CORNER, FILL_CORNER, m, m, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, 0, 0, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + w - r, y, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, e, 0, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x, y + h - r, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, 0, e, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + w - r, y + h - r, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, e, e, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
        g.setColor(1, 1, 1, 1);
    }

    /**
     * A band across a sheet that rounds only the corners on the sheet's own edge: the header keeps the sheet's top
     * corners and meets the body straight, the footer is the other way round. A band that rounded all four would leave
     * the body colour showing through a notch at the edge it meets, and a square one would paint over the sheet's
     * rounded corners.
     */
    static void band(GuiGraphics g, int x, int y, int w, int h, int radius, boolean roundTop, int argb) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.min(Math.min(radius, Math.min(w, h) / 2), FILL_CORNER);
        if (r < 1) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        if (PIXEL) {
            surface(g, x, y, w, h, r, argb);
            if (roundTop) {
                g.fill(x, y + h - r, x + w, y + h, argb);
            } else {
                g.fill(x, y, x + w, y + r, argb);
            }
            return;
        }
        // single non-overlapping pass: rounded caps on the outer edge and one flat fill for the rest, so translucent
        // Liquid Glass tints never double-blend a darker stripe across the flat edge
        int m = FILL_TEX - 2 * FILL_CORNER;
        int e = FILL_TEX - FILL_CORNER;
        ResourceLocation fill = Tiles.guiTexture("shape/rsquare");
        if (roundTop) {
            tint(g, argb);
            { g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, 0, 0, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
            { g.pose().pushPose(); g.pose().translate(x + r, y, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, FILL_CORNER, 0, m, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
            { g.pose().pushPose(); g.pose().translate(x + w - r, y, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, e, 0, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
            g.setColor(1, 1, 1, 1);
            g.fill(x, y + r, x + w, y + h, argb);
        } else {
            g.fill(x, y, x + w, y + h - r, argb);
            int by = y + h - r;
            tint(g, argb);
            { g.pose().pushPose(); g.pose().translate(x, by, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, 0, e, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
            { g.pose().pushPose(); g.pose().translate(x + r, by, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, FILL_CORNER, e, m, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
            { g.pose().pushPose(); g.pose().translate(x + w - r, by, 0); g.pose().scale((float) (r) / (float) (FILL_CORNER), (float) (r) / (float) (FILL_CORNER), 1.0F); g.blit(fill, 0, 0, e, e, FILL_CORNER, FILL_CORNER, FILL_TEX, FILL_TEX); g.pose().popPose(); };
            g.setColor(1, 1, 1, 1);
        }
    }

    /**
     * A 1px rounded border on the same bounds as {@link #surface}, drawn inside them. The radius is capped at the
     * asset's own, so the line never gets thicker than a hairline.
     */
    static void outline(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        if (w <= 2 || h <= 2) {
            return;
        }
        if (PIXEL) {
            steppedRing(g, x, y, w, h, radius, argb);
            return;
        }
        int r = Math.min(Math.min(radius, Math.min(w, h) / 2), EDGE_CORNER);
        if (r <= 1) {
            g.renderOutline(x, y, w, h, argb);
            return;
        }
        int m = EDGE_TEX - 2 * EDGE_CORNER;
        int e = EDGE_TEX - EDGE_CORNER;
        ResourceLocation edge = Tiles.guiTexture("shape/rsquare_edge");
        tint(g, argb);
        { g.pose().pushPose(); g.pose().translate(x + r, y, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (r) / (float) (EDGE_CORNER), 1.0F); g.blit(edge, 0, 0, EDGE_CORNER, 0, m, EDGE_CORNER, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + r, y + h - r, 0); g.pose().scale((float) (w - 2 * r) / (float) (m), (float) (r) / (float) (EDGE_CORNER), 1.0F); g.blit(edge, 0, 0, EDGE_CORNER, e, m, EDGE_CORNER, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x, y + r, 0); g.pose().scale((float) (r) / (float) (EDGE_CORNER), (float) (h - 2 * r) / (float) (m), 1.0F); g.blit(edge, 0, 0, 0, EDGE_CORNER, EDGE_CORNER, m, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + w - r, y + r, 0); g.pose().scale((float) (r) / (float) (EDGE_CORNER), (float) (h - 2 * r) / (float) (m), 1.0F); g.blit(edge, 0, 0, e, EDGE_CORNER, EDGE_CORNER, m, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale((float) (r) / (float) (EDGE_CORNER), (float) (r) / (float) (EDGE_CORNER), 1.0F); g.blit(edge, 0, 0, 0, 0, EDGE_CORNER, EDGE_CORNER, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + w - r, y, 0); g.pose().scale((float) (r) / (float) (EDGE_CORNER), (float) (r) / (float) (EDGE_CORNER), 1.0F); g.blit(edge, 0, 0, e, 0, EDGE_CORNER, EDGE_CORNER, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x, y + h - r, 0); g.pose().scale((float) (r) / (float) (EDGE_CORNER), (float) (r) / (float) (EDGE_CORNER), 1.0F); g.blit(edge, 0, 0, 0, e, EDGE_CORNER, EDGE_CORNER, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        { g.pose().pushPose(); g.pose().translate(x + w - r, y + h - r, 0); g.pose().scale((float) (r) / (float) (EDGE_CORNER), (float) (r) / (float) (EDGE_CORNER), 1.0F); g.blit(edge, 0, 0, e, e, EDGE_CORNER, EDGE_CORNER, EDGE_TEX, EDGE_TEX); g.pose().popPose(); };
        g.setColor(1, 1, 1, 1);
    }

    /**
     * A thin border around a fill (2026-10-22, the in-game tracker after Jade's tooltip). Jade's border is a vertical
     * gradient, #383838 at the top to #242424 at the bottom; the bottom row carries the darker tone and the sides keep
     * the lighter one. Every pixel is painted exactly once: the border and the fill never overlap, so a translucent
     * fill shows the world through it at its own alpha. (Until 2026-10-22 the fill sat on top of a full-size border
     * surface, which doubled the alpha inside the card to about 0.9 and read darker than Jade's 0.7.)
     * Corners are cut row by row from the radius, so 0 is square and 1-2 is the slight rounding the screens use.
     */
    static void frame(GuiGraphics g, int x, int y, int w, int h, int radius, int edge, int edgeBottom, int fill) {
        if (w <= 2 || h <= 2) {
            return;
        }
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        for (int i = 0; i < h; i++) {
            int in = cornerInset(r, i, h);
            int x0 = x + in;
            int x1 = x + w - in;
            if (i == 0 || i == h - 1) {
                g.fill(x0, y + i, x1, y + i + 1, i == h - 1 ? edgeBottom : edge);
                continue;
            }
            // the side border is wider where the row above or below is cut further in, so the outline stays closed
            int side = Math.max(1, Math.max(cornerInset(r, i - 1, h), cornerInset(r, i + 1, h)) - in);
            side = Math.min(side, (x1 - x0) / 2);
            g.fill(x0, y + i, x0 + side, y + i + 1, edge);
            g.fill(x1 - side, y + i, x1, y + i + 1, edge);
            if (x1 - side > x0 + side) {
                g.fill(x0 + side, y + i, x1 - side, y + i + 1, fill);
            }
        }
    }

    /** How far row {@code i} of an {@code h}-tall shape with corner radius {@code r} starts in from its sides. */
    static int cornerInset(int r, int i, int h) {
        if (r <= 0 || i < 0 || i >= h) {
            return 0;
        }
        int d = Math.min(i, h - 1 - i);
        if (d >= r) {
            return 0;
        }
        if (r == 1) {
            return 1; // the slightest rounding: the four corner pixels are left out, as Ui.surface does at radius 1
        }
        double dy = r - d - 0.5;
        return r - (int) Math.round(Math.sqrt(Math.max(0.0, (double) r * r - dy * dy)));
    }

    /** A panel: a rounded fill with a hairline, the treatment every container in the screen shares. */
    static void panel(GuiGraphics g, int x, int y, int w, int h, int argb) {
        surface(g, x, y, w, h, R4, argb);
        outline(g, x, y, w, h, R4, HAIRLINE);
    }

    static final int BADGE_H = 11;

    /**
     * A count badge whose right edge is {@code right}: round for one digit, a pill for more, dark digits on solid
     * {@link #BADGE}. Returns the width it took.
     */
    static int badge(GuiGraphics g, Font font, String count, int right, int y) {
        int textW = textWidth(font, count);
        int w = Math.max(BADGE_H, textW + 4);
        int x = right - w;
        surface(g, x, y, w, BADGE_H, CORNER, BADGE);
        text(g, font, count, x + (w - textW + 1) / 2, y + 2, BADGE_TEXT);
        return w;
    }

    static final int CORNER_BADGE_H = 9;

    /**
     * A small count badge at an icon's top-right corner that stays outside the icon: its left edge starts at
     * {@code iconRight}. Footer icons use it so the number never sits on top of the mark it belongs to (2026-10-22).
     */
    static void cornerBadge(GuiGraphics g, Font font, String count, int iconRight, int iconTop) {
        int textW = textWidth(font, count);
        int w = Math.max(CORNER_BADGE_H, textW + 3);
        int h = CORNER_BADGE_H;
        int x = iconRight + 1;
        int y = iconTop - 2;
        surface(g, x, y, w, h, CORNER, BADGE);
        text(g, font, count, x + (w - textW + 1) / 2, y + 1, BADGE_TEXT);
    }

    /** The advancement toast's frame, drawn here so its corner follows {@link #CORNER} (vanilla's sprite is fixed at 2). */
    static void toastFrame(GuiGraphics g, int w, int h) {
        surface(g, 0, 0, w, h, CORNER, TOAST_FILL);
        outline(g, 0, 0, w, h, CORNER, TOAST_EDGE);
    }

    /**
     * A surface that floats over the rest (sheet, minimap): fill and hairline only. It had a shadow as well until
     * 2026-10-18; border, shadow and fill on one element is one grouping device too many (negative_list §7), and the
     * shadow was pure black, which the same list rules out.
     */
    static void floating(GuiGraphics g, int x, int y, int w, int h, int argb) {
        panel(g, x, y, w, h, argb);
    }

    /** A 1px separator inside a panel. */
    static void divider(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, DIVIDER);
    }

    /**
     * The pixel look's fill (2026-12-03, the player: the same screen as before, only its lines in pixels): the rounded
     * box is cut row by row with {@link #cornerInset}, so a corner is whole-pixel steps instead of a smoothed curve.
     */
    private static void steppedFill(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        for (int i = 0; i < r; i++) {
            int in = cornerInset(r, i, h);
            g.fill(x + in, y + i, x + w - in, y + i + 1, argb);
            g.fill(x + in, y + h - 1 - i, x + w - in, y + h - i, argb);
        }
        g.fill(x, y + r, x + w, y + h - r, argb);
    }

    /** The pixel look's 1px border on {@link #steppedFill}'s outline: the sides widen where a corner steps in. */
    private static void steppedRing(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        for (int k = 0; k <= r && k < h; k++) {
            for (int i : new int[]{k, h - 1 - k}) {
                int in = cornerInset(r, i, h);
                if (i == 0 || i == h - 1) {
                    g.fill(x + in, y + i, x + w - in, y + i + 1, argb);
                    continue;
                }
                int side = Math.max(1, Math.max(cornerInset(r, i - 1, h), cornerInset(r, i + 1, h)) - in);
                g.fill(x + in, y + i, x + in + side, y + i + 1, argb);
                g.fill(x + w - in - side, y + i, x + w - in, y + i + 1, argb);
                if (i == h - 1 - k) {
                    break;
                }
            }
        }
        if (h - 2 * (r + 1) > 0) {
            g.fill(x, y + r + 1, x + 1, y + h - r - 1, argb);
            g.fill(x + w - 1, y + r + 1, x + w, y + h - r - 1, argb);
        }
    }

    /** A string's width on screen at the current text scale. */
    static int textWidth(Font font, String s) {
        return TextFit.width(font.width(s), ClientConfig.textScale());
    }

    static int textWidth(Font font, Component c) {
        return textWidth(font, c.getString());
    }

    static int textWidth(Font font, FormattedCharSequence s) {
        return TextFit.width(font.width(s), ClientConfig.textScale());
    }

    /** A string's width at the current text scale times {@code scale} (a page title at 1.5 reads at 1.5x). */
    static int textWidthScaled(Font font, String s, float scale) {
        return TextFit.width(font.width(s), scale * ClientConfig.textScale());
    }

    static int textWidthScaled(Font font, Component c, float scale) {
        return textWidthScaled(font, c.getString(), scale);
    }

    /** The room a fixed-width box has for text in the font's own units. */
    static int textRoom(int pixels) {
        return TextFit.room(pixels, ClientConfig.textScale());
    }

    /** Trims {@code text} (with optional {@code §l} bold prefix and render {@code scale}) to fit within {@code maxW}. */
    static String trimStyled(Font font, String text, int maxW, boolean bold, float scale) {
        float safeScale = Math.max(0.01f, scale);
        return GuideDecorStyle.trimToWidth(text, maxW, bold, s -> textWidthScaled(font, s, safeScale));
    }

    /** Text without the vanilla drop shadow; the colour does the work instead. */
    static void text(GuiGraphics g, Font font, Component c, int x, int y, int argb) {
        if (light) {
            drawLight(g, font, readable(c), x, y, argb);
            return;
        }
        scaled(g, x, y, () -> g.drawString(font, c, 0, 0, argb, false));
    }

    static void text(GuiGraphics g, Font font, String s, int x, int y, int argb) {
        if (light) {
            drawLight(g, font, readable(s), x, y, argb);
            return;
        }
        scaled(g, x, y, () -> g.drawString(font, s, 0, 0, argb, false));
    }

    static void text(GuiGraphics g, Font font, FormattedCharSequence s, int x, int y, int argb) {
        if (light) {
            drawLight(g, font, readable(s), x, y, argb);
            return;
        }
        scaled(g, x, y, () -> g.drawString(font, s, 0, 0, argb, false));
    }

    /**
     * Text at {@code scale} times the screen text scale: the page's 1.5x title and 1.25x headings. The readable pass
     * for a light palette runs first, so a paper theme still recolours it.
     */
    static void textScaled(GuiGraphics g, Font font, Component c, int x, int y, float scale, int argb) {
        textScaled(g, font, c.getVisualOrderText(), x, y, scale, argb);
    }

    static void textScaled(GuiGraphics g, Font font, String s, int x, int y, float scale, int argb) {
        if (light) {
            drawLightScaled(g, font, readable(s), x, y, scale, argb);
            return;
        }
        scaledAt(g, x, y, scale, () -> g.drawString(font, s, 0, 0, argb, false));
    }

    static void textScaled(GuiGraphics g, Font font, FormattedCharSequence s, int x, int y, float scale, int argb) {
        if (light) {
            drawLightScaled(g, font, readable(s), x, y, scale, argb);
            return;
        }
        scaledAt(g, x, y, scale, () -> g.drawString(font, s, 0, 0, argb, false));
    }

    /** Already made readable; over a chapter's own picture any fixed colour (the points gold) is judged against it. */
    private static void drawLight(GuiGraphics g, Font font, FormattedCharSequence shown, int x, int y, int argb) {
        int colour = surfaceOverride != 0 ? ink(surfaceOverride, argb) : argb;
        scaled(g, x, y, () -> g.drawString(font, shown, 0, 0, colour, false));
    }

    private static void drawLightScaled(GuiGraphics g, Font font, FormattedCharSequence shown, int x, int y,
                                        float extra, int argb) {
        int colour = surfaceOverride != 0 ? ink(surfaceOverride, argb) : argb;
        scaledAt(g, x, y, extra, () -> g.drawString(font, shown, 0, 0, colour, false));
    }

    private static void scaled(GuiGraphics g, int x, int y, Runnable draw) {
        scaledAt(g, x, y, 1f, draw);
    }

    private static void scaledAt(GuiGraphics g, int x, int y, float extra, Runnable draw) {
        float scale = extra * ClientConfig.textScale();
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        if (scale != 1f) {
            g.pose().scale(scale, scale, 1);
        }
        draw.run();
        g.pose().popPose();
    }

    static void textRight(GuiGraphics g, Font font, Component c, int right, int y, int argb) {
        text(g, font, c, (int) Math.round(right - font.width(c) * ClientConfig.textScale()), y, argb);
    }

    static void textRight(GuiGraphics g, Font font, String s, int right, int y, int argb) {
        text(g, font, s, (int) Math.round(right - font.width(s) * ClientConfig.textScale()), y, argb);
    }

    static void textRight(GuiGraphics g, Font font, FormattedCharSequence s, int right, int y, int argb) {
        text(g, font, s, (int) Math.round(right - font.width(s) * ClientConfig.textScale()), y, argb);
    }

    static void textCenter(GuiGraphics g, Font font, Component c, int cx, int y, int argb) {
        text(g, font, c, (int) Math.round(cx - font.width(c) * ClientConfig.textScale() / 2), y, argb);
    }

    static void textCenter(GuiGraphics g, Font font, String s, int cx, int y, int argb) {
        text(g, font, s, (int) Math.round(cx - font.width(s) * ClientConfig.textScale() / 2), y, argb);
    }

    static void textCenter(GuiGraphics g, Font font, FormattedCharSequence s, int cx, int y, int argb) {
        text(g, font, s, (int) Math.round(cx - font.width(s) * ClientConfig.textScale() / 2), y, argb);
    }

    private record TooltipLine(FormattedCharSequence visual, int width, boolean titleLine) {
    }

    /**
     * Maximum drawable pixel width for a single tooltip text line within {@code screenWidth}, keeping an outer gutter
     * and horizontal box padding so long descriptions wrap cleanly inside narrow viewports such as 427×240.
     */
    static int maxTooltipTextWidth(int screenWidth, float textScale) {
        int safeScreen = Math.max(24, screenWidth);
        int boxMax = Math.min(220, safeScreen - 16);
        boxMax = Math.max(Math.min(88, safeScreen - 8), boxMax);
        return Math.max(32, boxMax - 2 * S2);
    }

    /** Pure-Java plain-text tooltip wrapper mirroring runtime wrapping for headless unit tests. */
    static List<String> wrapTooltipPlainLines(List<String> rawLines, int screenWidth, float textScale,
                                              java.util.function.ToIntFunction<String> measure) {
        List<String> out = new java.util.ArrayList<>();
        if (rawLines == null || rawLines.isEmpty()) {
            return out;
        }
        int maxTextW = maxTooltipTextWidth(screenWidth, textScale);
        for (String raw : rawLines) {
            if (raw == null || raw.isEmpty()) {
                out.add("");
                continue;
            }
            String[] paragraphs = raw.split("\\r?\\n", -1);
            for (String para : paragraphs) {
                if (para.isEmpty()) {
                    out.add("");
                    continue;
                }
                List<String> wrapped = GuidePageLayout.wrapLines(para, maxTextW, maxTextW, measure);
                if (wrapped.isEmpty()) {
                    out.add("");
                } else {
                    out.addAll(wrapped);
                }
            }
        }
        return out;
    }

    /** Clamps a tooltip box inside {@code [4, screenW - w - 4]} × {@code [4, screenH - h - 4]}. */
    static int[] clampTooltipBox(int x, int y, int w, int h, int screenW, int screenH) {
        int cx = Math.max(4, Math.min(x, Math.max(4, screenW - w - 4)));
        int cy = Math.max(4, Math.min(y, Math.max(4, screenH - h - 4)));
        return new int[]{cx, cy};
    }

    /**
     * Our own tooltip: the first line is the title, the rest is what supports it. Replaces the vanilla tooltip, whose
     * purple frame and drop shadow were the loudest thing on the screen.
     */
    static void tooltip(GuiGraphics g, Font font, List<Component> lines, int mouseX, int mouseY) {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        int screenW = g.guiWidth();
        int screenH = g.guiHeight();
        List<TooltipLine> wrapped = wrapTooltipLines(font, lines, maxTooltipTextWidth(screenW, ClientConfig.textScale()));
        if (wrapped.isEmpty()) {
            return;
        }
        int w = tooltipWrappedWidth(wrapped);
        int lineH = tooltipLineH();
        int h = wrapped.size() * lineH + 2 * S1 - 2;
        // vanilla's DefaultTooltipPositioner (1.21.1): right of and above the pointer, flipped to the left and lifted
        // off the bottom edge when it would leave the screen
        int x = mouseX + 12;
        int y = mouseY - 12;
        if (x + w > screenW - 4) {
            x = mouseX - 12 - w;
        }
        if (y + h + 4 > screenH) {
            y = screenH - h - 4;
        }
        int[] pos = clampTooltipBox(x, y, w, h, screenW, screenH);
        drawTooltip(g, font, wrapped, pos[0], pos[1], w, h, lineH);
    }

    /**
     * A tooltip at an anchor rather than at the pointer, kept inside the screen: the chapter rail's locked hint sits to
     * the right of the row, so it never covers the chapter name it explains (2026-10-22).
     */
    static void tooltipAt(GuiGraphics g, Font font, List<Component> lines, int x, int y) {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        int screenW = g.guiWidth();
        int screenH = g.guiHeight();
        List<TooltipLine> wrapped = wrapTooltipLines(font, lines, maxTooltipTextWidth(screenW, ClientConfig.textScale()));
        if (wrapped.isEmpty()) {
            return;
        }
        int w = tooltipWrappedWidth(wrapped);
        int lineH = tooltipLineH();
        int h = wrapped.size() * lineH + 2 * S1 - 2;
        int[] pos = clampTooltipBox(x, y, w, h, screenW, screenH);
        drawTooltip(g, font, wrapped, pos[0], pos[1], w, h, lineH);
    }

    /**
     * A tooltip clear of the pointer rather than under it: the map's node tooltip opened over the quest it described,
     * hiding the icon the player was aiming at (2026-12-06, ATM10). It sits above and right, flips left at the right
     * edge and below at the top, then stays inside the screen.
     */
    static void tooltipAboveRight(GuiGraphics g, Font font, List<Component> lines, int mouseX, int mouseY) {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        int screenW = g.guiWidth();
        int screenH = g.guiHeight();
        List<TooltipLine> wrapped = wrapTooltipLines(font, lines, maxTooltipTextWidth(screenW, ClientConfig.textScale()));
        if (wrapped.isEmpty()) {
            return;
        }
        int w = tooltipWrappedWidth(wrapped);
        int lineH = tooltipLineH();
        int h = wrapped.size() * lineH + 2 * S1 - 2;
        int x = mouseX + 12;
        int y = mouseY - h - 8;
        if (x + w > screenW - 4) {
            x = mouseX - 12 - w;
        }
        if (y < 4) {
            y = mouseY + 20;
        }
        int[] pos = clampTooltipBox(x, y, w, h, screenW, screenH);
        drawTooltip(g, font, wrapped, pos[0], pos[1], w, h, lineH);
    }

    @org.jetbrains.annotations.Nullable
    private static Style uniformStyle(Component component) {
        Style[] found = new Style[1];
        boolean[] mixed = new boolean[1];
        component.getVisualOrderText().accept((index, style, codePoint) -> {
            if (found[0] == null) {
                found[0] = style;
            } else if (!found[0].equals(style)) {
                mixed[0] = true;
                return false;
            }
            return true;
        });
        if (mixed[0]) {
            return null;
        }
        return found[0] == null ? component.getStyle() : found[0];
    }

    private static List<TooltipLine> wrapTooltipLines(Font font, List<Component> lines, int maxTextW) {
        List<TooltipLine> out = new java.util.ArrayList<>(lines.size());
        float textScale = Math.max(0.5f, ClientConfig.textScale());
        int unscaledMax = Math.max(20, (int) Math.floor(maxTextW / textScale));
        for (int i = 0; i < lines.size(); i++) {
            Component c = lines.get(i);
            if (c == null) {
                continue;
            }
            boolean title = i == 0;
            String raw = c.getString();
            if (raw.isEmpty()) {
                out.add(new TooltipLine(FormattedCharSequence.EMPTY, 0, title));
                continue;
            }
            Style uniform = uniformStyle(c);
            if (uniform != null) {
                final Style st = uniform;
                String[] paragraphs = raw.split("\\r?\\n", -1);
                for (String para : paragraphs) {
                    if (para.isEmpty()) {
                        out.add(new TooltipLine(FormattedCharSequence.EMPTY, 0, title));
                        continue;
                    }
                    List<String> parts = GuidePageLayout.wrapLines(para, maxTextW, maxTextW,
                            s -> textWidth(font, Component.literal(s).setStyle(st).getVisualOrderText()));
                    if (parts.isEmpty()) {
                        out.add(new TooltipLine(FormattedCharSequence.EMPTY, 0, title));
                    } else {
                        for (String part : parts) {
                            FormattedCharSequence seq = Component.literal(part).setStyle(st).getVisualOrderText();
                            out.add(new TooltipLine(seq, textWidth(font, seq), title));
                        }
                    }
                }
            } else {
                List<FormattedCharSequence> split = font.split(c, unscaledMax);
                if (split.isEmpty()) {
                    out.add(new TooltipLine(FormattedCharSequence.EMPTY, 0, title));
                } else {
                    for (FormattedCharSequence seq : split) {
                        out.add(new TooltipLine(seq, textWidth(font, seq), title));
                    }
                }
            }
        }
        return out;
    }

    private static int tooltipWrappedWidth(List<TooltipLine> lines) {
        int textW = 0;
        for (TooltipLine line : lines) {
            textW = Math.max(textW, line.width());
        }
        return textW + 2 * S2;
    }

    private static int tooltipLineH() {
        return Math.max(10, (int) Math.ceil(10 * ClientConfig.textScale()));
    }

    /** Forces tooltip surface fills fully opaque while preserving the active theme's RGB tint. */
    static int opaqueTooltipColor(int floatingArgb) {
        return 0xFF000000 | (floatingArgb & 0x00FFFFFF);
    }

    private static void drawTooltip(GuiGraphics g, Font font, List<TooltipLine> lines, int x, int y, int w, int h, int lineH) {
        // flat, not glass: a tooltip is mostly text, and it often opens over the glass of the list or the minimap,
        // where glass on glass is what Apple's guidance rules out
        // the vanilla tooltip layer: above embedded 3D items and slot items, so a tooltip never sinks under them
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        try {
            surface(g, x, y, w, h, R3, opaqueTooltipColor(FLOATING));
            outline(g, x, y, w, h, R3, HAIRLINE);
            int ty = y + S1 - 1;
            for (TooltipLine line : lines) {
                text(g, font, line.visual(), x + S2, ty, line.titleLine() ? TEXT : MUTED);
                ty += lineH;
            }
        } finally {
            g.pose().popPose();
        }
    }

    /** Effective pose scale ratio for guide screens relative to Minecraft's current GUI scale (1.0 when unchanged). */
    static float guideUiScaleRatio() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return 1f;
        }
        int fbW = Math.max(1, mc.getWindow().getWidth());
        int fbH = Math.max(1, mc.getWindow().getHeight());
        int mcScale = Math.max(1, (int) Math.round(mc.getWindow().getGuiScale()));
        return GuideUiScale.ratio(ClientConfig.guideUiScale(), fbW, fbH, mcScale);
    }

    private static void tint(GuiGraphics g, int argb) {
        RenderSystem.enableBlend();
        g.setColor(((argb >> 16) & 255) / 255f, ((argb >> 8) & 255) / 255f, (argb & 255) / 255f, ((argb >>> 24) & 255) / 255f);
    }
}
