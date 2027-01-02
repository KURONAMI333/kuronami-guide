package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The panel behind an embedded recipe (2026-12-14): JEI, EMI and REI draw their recipe on a background of their own,
 * and this decides which one the guide uses. The look comes from the book on screen, in this order:
 * <ul>
 *   <li>{@code recipe_panel} and {@code recipe_panel_edge}: {@code "native"}/{@code "viewer"} keeps the viewer's own
 *       panel, {@code "transparent"}/{@code "none"} draws nothing, and {@code "#RRGGBB"}/{@code "#AARRGGBB"} is a
 *       colour. Without a book setting the palette's {@code recipe_panel}/{@code recipe_panel_edge} apply.</li>
 *   <li>{@code recipe_panel_texture}: the book's own picture, else the theme's
 *       {@code textures/gui/recipe_panel.png}, else the mod's; the first one that exists is drawn as a 9-slice.</li>
 * </ul>
 * The current book lives on a per-thread stack pushed around each embedded recipe's render, because the viewer's
 * layouts are cached across books and must not bake one book's look in. High contrast keeps the palette's panel
 * rather than a book's colours, the same rule the theme overrides follow.
 * <p>
 * The string rules are plain functions with no Minecraft types, so they can be tested without a client.
 */
public final class RecipePanelStyle {

    /** The compiled defaults; {@link Ui#RECIPE_PANEL} starts here and a palette may change it. */
    public static final int DEFAULT_PANEL = 0xFF252A34;
    public static final int DEFAULT_EDGE = 0x38FFFFFF;

    private static final int NO_COLOR = 0x00000000;
    private static final int CORNER = 4;

    /** Resolved panel textures by candidate id, cleared on a resource reload: the pack lookup runs once, not per frame. */
    private static final Map<String, Optional<Identifier>> TEXTURES = new HashMap<>();

    /** Explicit per-widget style override pushed by {@link com.kuronami.guide.api.client.GuideRecipeWidget}. */
    public record PanelOverride(@Nullable String themeId, @Nullable Integer bg, @Nullable Integer edge) {
    }

    private static final ThreadLocal<List<ClientModel.BookMeta>> BOOKS =
            ThreadLocal.withInitial(ArrayList::new);
    private static final ThreadLocal<List<PanelOverride>> OVERRIDES =
            ThreadLocal.withInitial(ArrayList::new);

    private RecipePanelStyle() {
    }

    /** Pushes an explicit theme and/or panel/edge colour override; pair every call with {@link #popOverride()}. */
    public static void pushOverride(@Nullable String themeId, @Nullable Integer bg, @Nullable Integer edge) {
        OVERRIDES.get().add(new PanelOverride(themeId, bg, edge));
    }

    /** Pops the override pushed by {@link #pushOverride}; an unmatched call is ignored. */
    public static void popOverride() {
        List<PanelOverride> stack = OVERRIDES.get();
        if (!stack.isEmpty()) {
            stack.remove(stack.size() - 1);
        }
        if (stack.isEmpty()) {
            OVERRIDES.remove();
        }
    }

    /** The active widget override, or null outside a push/pop. */
    static @Nullable PanelOverride currentOverride() {
        List<PanelOverride> stack = OVERRIDES.get();
        return stack.isEmpty() ? null : stack.get(stack.size() - 1);
    }

    /** Built-in panel fill and edge defaults for known themes so custom screens inherit paper/dark palettes cleanly. */
    static int[] themeDefaultColors(@Nullable String themeId) {
        if (themeId == null || themeId.isBlank()) {
            return new int[]{DEFAULT_PANEL, DEFAULT_EDGE};
        }
        return switch (themeId.trim().toLowerCase(Locale.ROOT)) {
            case "paper" -> new int[]{0xFFEDE3CD, 0x403A2E22};
            case "forge" -> new int[]{0xFF2E2723, 0x38EC9649};
            case "arcane" -> new int[]{0xFF272B40, 0x38B088F0};
            case "verdant" -> new int[]{0xFF233129, 0x3878C290};
            case "dark" -> new int[]{0xFF272C34, 0x38FFFFFF};
            default -> new int[]{DEFAULT_PANEL, DEFAULT_EDGE};
        };
    }

    /** Resolves effective theme id from an explicit override first, then the active book, else null. */
    static @Nullable String resolveEffectiveTheme(@Nullable ClientModel.BookMeta book, @Nullable PanelOverride ov) {
        if (ov != null && ov.themeId() != null && !ov.themeId().isBlank()) {
            return ov.themeId().trim().toLowerCase(Locale.ROOT);
        }
        if (book != null && Themes.isKnown(book.theme())) {
            return book.theme().trim().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    /** Resolves final {@code {fill, edge}} colours with override > book > theme default > active UI palette priority. */
    static int[] resolveColors(@Nullable ClientModel.BookMeta book, @Nullable PanelOverride ov,
                               int uiPanel, int uiEdge) {
        String effectiveTheme = resolveEffectiveTheme(book, ov);
        int[] base = effectiveTheme != null ? themeDefaultColors(effectiveTheme) : new int[]{uiPanel, uiEdge};
        String panel = book == null ? null : book.recipePanel();
        int fill = panelColor(panel, base[0]);
        int edge = edgeColor(panel, book == null ? null : book.recipePanelEdge(), base[1]);
        if (ov != null) {
            if (ov.bg() != null) {
                fill = ov.bg();
            }
            if (ov.edge() != null) {
                edge = ov.edge();
            }
        }
        return new int[]{fill, edge};
    }

    /** Pushes the book whose recipe embeds are about to be drawn; pair every call with {@link #popBook()}. */
    public static void pushBook(ClientModel.BookMeta book) {
        BOOKS.get().add(book);
    }

    /** Pops the book {@link #pushBook} pushed; an unmatched call is ignored. */
    public static void popBook() {
        List<ClientModel.BookMeta> stack = BOOKS.get();
        if (!stack.isEmpty()) {
            stack.remove(stack.size() - 1);
        }
        if (stack.isEmpty()) {
            BOOKS.remove();
        }
    }

    /** The book whose embeds are being drawn, or null outside a push/pop. */
    public static ClientModel.BookMeta currentBook() {
        List<ClientModel.BookMeta> stack = BOOKS.get();
        return stack.isEmpty() ? null : stack.get(stack.size() - 1);
    }

    /** Whether the viewer's own panel is kept: the book asks for {@code "native"}/{@code "viewer"}, and not in high contrast. */
    public static boolean isNative() {
        if (ClientConfig.highContrast()) {
            return false;
        }
        ClientModel.BookMeta book = currentBook();
        return isNative(book == null ? null : book.recipePanel());
    }

    static boolean isNative(String panel) {
        return panel != null && (equalsIgnoreCase(panel, "native") || equalsIgnoreCase(panel, "viewer"));
    }

    static boolean isClear(String value) {
        return value != null && (equalsIgnoreCase(value, "transparent") || equalsIgnoreCase(value, "none"));
    }

    private static boolean equalsIgnoreCase(String value, String expected) {
        return expected.equalsIgnoreCase(value.trim());
    }

    /** {@code "#RRGGBB"} or {@code "#AARRGGBB"} (the {@code #} may be left out), or null when it is not a colour. */
    static Integer parseColor(String value) {
        if (value == null) {
            return null;
        }
        String s = value.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() != 6 && s.length() != 8) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return null;
            }
        }
        long v = Long.parseLong(s, 16);
        return (int) (s.length() == 6 ? 0xFF000000L | v : v);
    }

    /** The panel's ARGB: native keeps the fallback, clear is fully transparent, a colour is itself, else the fallback. */
    static int panelColor(String panel, int fallback) {
        if (isNative(panel)) {
            return fallback;
        }
        if (isClear(panel)) {
            return NO_COLOR;
        }
        Integer parsed = parseColor(panel);
        return parsed != null ? parsed : fallback;
    }

    /**
     * The hairline's ARGB: clear is transparent, a colour is itself, and anything else is the fallback. A panel that
     * asks for no fill and leaves the edge unset gets no border either, so the page shows straight through; naming an
     * edge draws it.
     */
    static int edgeColor(String panel, String edge, int fallback) {
        if (isClear(edge)) {
            return NO_COLOR;
        }
        Integer parsed = parseColor(edge);
        if (parsed != null) {
            return parsed;
        }
        if ((edge == null || edge.isBlank()) && isClear(panel)) {
            return NO_COLOR;
        }
        return fallback;
    }

    /**
     * A book's texture as a full resource id ({@code namespace:path}, {@code .png} added and {@code textures/}
     * prefixed when it is a bare path), or null when it names nothing.
     */
    static String texturePath(String bookTexture) {
        if (bookTexture == null || bookTexture.isBlank()) {
            return null;
        }
        String s = bookTexture.trim();
        String namespace = Constants.MOD_ID;
        String path = s;
        int colon = s.indexOf(':');
        if (colon >= 0) {
            namespace = s.substring(0, colon);
            path = s.substring(colon + 1);
        }
        if (namespace.isEmpty() || path.isEmpty()) {
            return null;
        }
        if (!path.endsWith(".png")) {
            path = "textures/" + path + ".png";
        }
        return namespace + ":" + path;
    }

    /** The pictures to try for the panel, best first: the book's, the theme's, then the mod's. */
    static List<String> textureCandidates(String bookTexture, String themeId) {
        List<String> out = new ArrayList<>(3);
        String book = texturePath(bookTexture);
        if (book != null) {
            out.add(book);
        }
        String theme = Themes.texture(themeId, "recipe_panel");
        if (theme != null) {
            out.add(Constants.MOD_ID + ":" + theme);
        }
        out.add(Constants.MOD_ID + ":textures/gui/recipe_panel.png");
        return out;
    }

    /**
     * Draws the recipe panel in the current book's style at the given place. A texture that exists wins and is
     * nine-sliced (4px corners); otherwise the resolved fill and edge are drawn, and both transparent draws nothing.
     */
    public static void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0 || isNative()) {
            return;
        }
        ClientModel.BookMeta book = currentBook();
        PanelOverride ov = currentOverride();
        if (ClientConfig.highContrast()) {
            drawFlat(g, x, y, w, h, Ui.RECIPE_PANEL, Ui.RECIPE_PANEL_EDGE);
            return;
        }
        int[] colors = resolveColors(book, ov, Ui.RECIPE_PANEL, Ui.RECIPE_PANEL_EDGE);
        boolean explicitColor = ov != null && (ov.bg() != null || ov.edge() != null);
        if (!explicitColor) {
            String effectiveTheme = resolveEffectiveTheme(book, ov);
            Identifier texture = resolveTexture(book == null ? null : book.recipePanelTexture(),
                    effectiveTheme != null ? effectiveTheme : Ui.activeTheme());
            if (texture != null && nineSlice(g, texture, x, y, w, h)) {
                return;
            }
        }
        drawFlat(g, x, y, w, h, colors[0], colors[1]);
    }

    private static void drawFlat(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int edge) {
        if (fill != NO_COLOR) {
            Ui.surface(g, x, y, w, h, Ui.R4, fill);
        }
        if (edge != NO_COLOR) {
            Ui.outline(g, x, y, w, h, Ui.R4, edge);
        }
    }

    /** A resource reload replaced the packs: every resolved texture is looked up again on the next draw. */
    public static void onResourceReload() {
        TEXTURES.clear();
    }

    private static Identifier resolveTexture(String bookTexture, String themeId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) {
            return null;
        }
        for (String candidate : textureCandidates(bookTexture, themeId)) {
            Optional<Identifier> resolved = TEXTURES.computeIfAbsent(candidate, RecipePanelStyle::lookupTexture);
            if (resolved.isPresent()) {
                return resolved.get();
            }
        }
        return null;
    }

    /** A candidate's id when the packs have it and it reads at a usable size; a broken picture falls through to the next. */
    private static Optional<Identifier> lookupTexture(String candidate) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) {
            return Optional.empty();
        }
        Identifier id = Identifier.tryParse(candidate);
        if (id == null || mc.getResourceManager().getResource(id).isEmpty()) {
            return Optional.empty();
        }
        int[] size = Tiles.textureSize(id);
        if (size == null || size.length < 2 || size[0] <= 0 || size[1] <= 0) {
            return Optional.empty();
        }
        return Optional.of(id);
    }

    /** The texture as a nine-slice with 4px corners; false when it is too small to slice (the flat panel is drawn then). */
    private static boolean nineSlice(GuiGraphicsExtractor g, Identifier texture, int x, int y, int w, int h) {
        int[] size = Tiles.textureSize(texture);
        int tw = size[0];
        int th = size[1];
        if (tw < 2 * CORNER + 1 || th < 2 * CORNER + 1 || w < 2 * CORNER + 1 || h < 2 * CORNER + 1) {
            return false;
        }
        int c = CORNER;
        int mw = w - 2 * c;
        int mh = h - 2 * c;
        int mtw = tw - 2 * c;
        int mth = th - 2 * c;
        GuiCompat.blit(g, texture, x, y, 0, 0, c, c, c, c, tw, th);
        GuiCompat.blit(g, texture, x + c, y, c, 0, mw, c, mtw, c, tw, th);
        GuiCompat.blit(g, texture, x + w - c, y, tw - c, 0, c, c, c, c, tw, th);
        GuiCompat.blit(g, texture, x, y + c, 0, c, c, mh, c, mth, tw, th);
        GuiCompat.blit(g, texture, x + c, y + c, c, c, mw, mh, mtw, mth, tw, th);
        GuiCompat.blit(g, texture, x + w - c, y + c, tw - c, c, c, mh, c, mth, tw, th);
        GuiCompat.blit(g, texture, x, y + h - c, 0, th - c, c, c, c, c, tw, th);
        GuiCompat.blit(g, texture, x + c, y + h - c, c, th - c, mw, c, mtw, c, tw, th);
        GuiCompat.blit(g, texture, x + w - c, y + h - c, tw - c, th - c, c, c, c, c, tw, th);
        return true;
    }
}
