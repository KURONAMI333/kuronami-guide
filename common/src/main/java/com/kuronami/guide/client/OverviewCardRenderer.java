package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules.State;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Shared card renderer for the v3.0.0 two-tier {@code gallery} and {@code catalog} overview patterns. Supports all
 * four card presets ({@code parchment}, {@code framed}, {@code seal}, {@code blueprint}), all three unknown states
 * ({@code silhouette}, {@code seal}, {@code muted}), corner stamps/progress marks, and 1-line summaries across both
 * {@link BookSpreadIndexScreen} and {@link ScrollBookScreen}.
 */
final class OverviewCardRenderer {

    static final ResourceLocation TEX_SEAL_UNKNOWN =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_seal_unknown.png");
    static final ResourceLocation TEX_STAMP_DEFAULT =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_stamp_default.png");

    private OverviewCardRenderer() {
    }

    /** Draws one specimen card in {@code gallery} mode. */
    static void drawGalleryCard(GuiGraphics g, Font font, ClientModel.Node node,
                                int x, int y, int w, int h,
                                OverviewConfig.GallerySpec spec,
                                boolean light, boolean softProgress,
                                boolean isCurrent, boolean isReached,
                                boolean hovered) {
        OverviewConfig.GallerySpec safe = spec == null ? OverviewConfig.GallerySpec.DEFAULT : spec;
        boolean unknown = ClientProgress.isUnknownActive(node);
        boolean locked = !softProgress && ProgressScreen.refusesDetails(node);
        drawCardShell(g, x, y, w, h, safe.cardStyle(), light, isCurrent, hovered, unknown && "muted".equals(safe.unknownStyle()));

        boolean showcase = "showcase".equals(safe.density()) && w >= 120;
        boolean compact = "compact".equals(safe.density()) || h <= 46;
        int iconSz = showcase ? 22 : (compact ? 16 : 18);

        if (showcase) {
            // Horizontal showcase layout: framed icon left + title & 1-line summary right
            int ix = x + 8;
            int iy = y + (h - iconSz) / 2;
            drawCardIcon(g, node, ix, iy, iconSz, unknown, safe.unknownStyle(), light);
            int tx = ix + iconSz + 7;
            int tw = Math.max(20, x + w - tx - 18);
            String title = ClientProgress.displayTitle(node).getString();
            String shownTitle = Ui.trimStyled(font, title, tw, hovered || isCurrent, 1f);
            int titleInk = locked ? Ui.DIM : (hovered || isCurrent ? Ui.BRIGHT : Ui.TEXT);
            String sub = OverviewGalleryLayout.oneLineSummary(
                    node.subtitle == null ? null : node.subtitle.getString(),
                    GuideSearch.plain(node.descriptionText), unknown);
            if (!sub.isEmpty() && h >= 44) {
                Ui.text(g, font, shownTitle, tx, y + 12, titleInk);
                Ui.text(g, font, Ui.trimStyled(font, sub, tw + 6, false, 1f), tx, y + 25, Ui.MUTED);
            } else {
                Ui.text(g, font, shownTitle, tx, y + (h - 9) / 2, titleInk);
            }
        } else {
            // Centered specimen layout: icon upper-middle + crisp 1-line label below
            int ix = x + (w - iconSz) / 2;
            int iy = y + Math.max(5, (h - iconSz - 13) / 2);
            drawCardIcon(g, node, ix, iy, iconSz, unknown, safe.unknownStyle(), light);
            String title = ClientProgress.displayTitle(node).getString();
            int tw = Math.max(16, w - 8);
            String shown = Ui.trimStyled(font, title, tw, hovered || isCurrent, 1f);
            int labelY = y + h - 13;
            int labelInk = locked ? Ui.DIM : (unknown ? Ui.MUTED : (hovered || isCurrent ? Ui.BRIGHT : Ui.TEXT));
            Ui.textCenter(g, font, shown, x + w / 2, labelY, labelInk);
        }

        drawCornerMark(g, node, x, y, w, h, light, softProgress, isCurrent, isReached, unknown);
    }

    /** Draws one visual 2-column entry card in {@code catalog} mode (icon + title + 1-line summary + mark). */
    static void drawCatalogCard(GuiGraphics g, Font font, ClientModel.Node node,
                                int x, int y, int w, int h,
                                boolean light, boolean softProgress,
                                boolean isCurrent, boolean isReached,
                                boolean hovered) {
        boolean unknown = ClientProgress.isUnknownActive(node);
        boolean locked = !softProgress && ProgressScreen.refusesDetails(node);
        int bg = isCurrent
                ? Tiles.withAlpha(Ui.ACCENT, light ? 0.13f : 0.16f)
                : (hovered ? Ui.OVERLAY_1 : (light ? 0x104A3820 : 0x14FFFFFF));
        int border = isCurrent
                ? Tiles.withAlpha(Ui.ACCENT, 0.72f)
                : (hovered ? Tiles.withAlpha(Ui.ACCENT, 0.55f) : Tiles.withAlpha(Ui.HAIRLINE, 0.8f));
        Ui.surface(g, x, y, w, h, Ui.R2, bg);
        Ui.outline(g, x, y, w, h, Ui.R2, border);

        int iconSz = 16;
        int ix = x + 6;
        int iy = y + (h - iconSz) / 2;
        drawCardIcon(g, node, ix, iy, iconSz, unknown, "silhouette", light);

        int tx = ix + iconSz + 5;
        int tw = Math.max(16, x + w - tx - 14);
        String title = ClientProgress.displayTitle(node).getString();
        String sub = OverviewGalleryLayout.oneLineSummary(
                node.subtitle == null ? null : node.subtitle.getString(),
                GuideSearch.plain(node.descriptionText), unknown);
        int titleInk = locked ? Ui.DIM : (hovered || isCurrent ? Ui.BRIGHT : Ui.TEXT);
        if (!sub.isEmpty() && h >= 32) {
            Ui.text(g, font, Ui.trimStyled(font, title, tw, hovered || isCurrent, 1f), tx, y + 6, titleInk);
            Ui.text(g, font, Ui.trimStyled(font, sub, tw + 4, false, 1f), tx, y + 19, Ui.MUTED);
        } else {
            Ui.text(g, font, Ui.trimStyled(font, title, tw, hovered || isCurrent, 1f), tx, y + (h - 9) / 2, titleInk);
        }
        drawCornerMark(g, node, x, y, w, h, light, softProgress, isCurrent, isReached, unknown);
    }

    private static void drawCardShell(GuiGraphics g, int x, int y, int w, int h,
                                      String style, boolean light, boolean isCurrent, boolean hovered, boolean muted) {
        int bg;
        int border;
        switch (OverviewConfig.GallerySpec.normalizeCardStyle(style)) {
            case "framed" -> {
                bg = light ? (hovered ? 0xFFF7EEDB : 0xFFEEE3CC) : (hovered ? 0xFF342C27 : 0xFF28221E);
                border = isCurrent ? Ui.ACCENT : (light ? 0xFF8C7458 : 0xFF705E4E);
                if (muted) {
                    bg = Tiles.withAlpha(bg, 0.55f);
                    border = Tiles.withAlpha(border, 0.55f);
                }
                Ui.surface(g, x, y, w, h, Ui.R2, bg);
                Ui.outline(g, x, y, w, h, Ui.R2, border);
                int inner = Tiles.withAlpha(border, 0.42f);
                Ui.outline(g, x + 2, y + 2, Math.max(2, w - 4), Math.max(2, h - 4), 0, inner);
                // quiet museum corner ticks
                int tick = isCurrent ? Ui.ACCENT : border;
                g.fill(x + 1, y + 1, x + 5, y + 2, tick);
                g.fill(x + 1, y + 1, x + 2, y + 5, tick);
                g.fill(x + w - 5, y + 1, x + w - 1, y + 2, tick);
                g.fill(x + w - 2, y + 1, x + w - 1, y + 5, tick);
            }
            case "seal" -> {
                bg = light ? (hovered ? 0xFFF9F1DF : 0xFFF2E8D2) : (hovered ? 0xFF362A26 : 0xFF2A211F);
                int vermilion = light ? 0x908C251C : 0xA8C85A4A;
                border = isCurrent ? Ui.ACCENT : (hovered ? vermilion : Tiles.withAlpha(vermilion, 0.65f));
                if (muted) {
                    bg = Tiles.withAlpha(bg, 0.55f);
                    border = Tiles.withAlpha(Ui.HAIRLINE, 0.7f);
                }
                Ui.surface(g, x, y, w, h, Ui.R2, bg);
                Ui.outline(g, x, y, w, h, Ui.R2, border);
                // subtle top & bottom seal hairlines
                int trim = Tiles.withAlpha(vermilion, 0.35f);
                g.fill(x + 4, y + 2, x + w - 4, y + 3, trim);
                g.fill(x + 4, y + h - 3, x + w - 4, y + h - 2, trim);
            }
            case "blueprint" -> {
                bg = light ? (hovered ? 0xFFE6EDF3 : 0xFFDCE5EE) : (hovered ? 0xFF1F2B38 : 0xFF18222D);
                int line = light ? 0xFF4A6E94 : 0xFF5A8BB8;
                border = isCurrent ? Ui.ACCENT : (hovered ? line : Tiles.withAlpha(line, 0.65f));
                if (muted) {
                    bg = Tiles.withAlpha(bg, 0.55f);
                }
                Ui.surface(g, x, y, w, h, 0, bg);
                Ui.outline(g, x, y, w, h, 0, border);
                // subtle drafting registration ticks
                int mark = Tiles.withAlpha(line, 0.55f);
                g.fill(x + 2, y + 2, x + 6, y + 3, mark);
                g.fill(x + 2, y + 2, x + 3, y + 6, mark);
                g.fill(x + w - 6, y + h - 3, x + w - 2, y + h - 2, mark);
                g.fill(x + w - 3, y + h - 6, x + w - 2, y + h - 2, mark);
            }
            default -> { // parchment
                bg = isCurrent
                        ? Tiles.withAlpha(Ui.ACCENT, light ? 0.14f : 0.18f)
                        : (light ? (hovered ? 0xFFF8F0DE : 0x44FFF9EC) : (hovered ? 0x26FFFFFF : 0x14FFFFFF));
                border = isCurrent
                        ? Tiles.withAlpha(Ui.ACCENT, 0.8f)
                        : (hovered ? Tiles.withAlpha(Ui.ACCENT, 0.55f) : Tiles.withAlpha(Ui.HAIRLINE, 0.85f));
                if (muted) {
                    bg = Tiles.withAlpha(bg, 0.5f);
                    border = Tiles.withAlpha(border, 0.5f);
                }
                Ui.surface(g, x, y, w, h, Ui.R2, bg);
                Ui.outline(g, x, y, w, h, Ui.R2, border);
            }
        }
    }

    private static void drawCardIcon(GuiGraphics g, ClientModel.Node node, int ix, int iy, int size,
                                     boolean unknown, String unknownStyle, boolean light) {
        if (unknown) {
            if ("seal".equals(unknownStyle)) {
                Tiles.textureIcon(g, TEX_SEAL_UNKNOWN, ix, iy, size);
                return;
            }
            if ("muted".equals(unknownStyle)) {
                Ui.surface(g, ix, iy, size, size, Ui.R2, light ? 0x22685844 : 0x22FFFFFF);
                Ui.outline(g, ix, iy, size, size, Ui.R2, Tiles.withAlpha(Ui.HAIRLINE, 0.65f));
                Tiles.icon(g, "lock", ix + size * 0.2f, iy + size * 0.2f, size * 0.6f, Ui.DIM);
                return;
            }
            // "silhouette": dark shadowy emblem using the real entity silhouette or real item pixel silhouette
            if (node.unknownIconTexture != null) {
                Tiles.textureIcon(g, node.unknownIconTexture, ix, iy, size);
                return;
            }
            if (!node.unknownIcon.isEmpty()) {
                drawScaledItem(g, node.unknownIcon, ix, iy, size);
                return;
            }
            java.util.List<PageTargets.EntitySpec> entities = PageTargets.entitySpecs(node.key);
            if (!entities.isEmpty()) {
                PageTargets.EntitySpec es = entities.get(0);
                int silTint = light ? 0xE026201A : 0xD8141210;
                float ratio = Ui.guideUiScaleRatio();
                int[] sc = ratio != 1f
                        ? GuideUiScale.toMcScissor(ix - 1, iy - 1, ix + size + 1, iy + size + 1, ratio)
                        : null;
                if (PageTargets.renderEntity(g, es.entityId(), es.nbt(), ix - 1, iy - 1, size + 2, size + 2,
                        1.0f, -35f, 0f, sc, "silhouette", silTint, null)) {
                    return;
                }
            }
            if (!node.icon.isEmpty() && GuideModelStage.renderItemSilhouette(g, node.icon, ix, iy, size, light)) {
                return;
            }
            if (node.iconTexture != null) {
                RenderSystem.setShaderColor(0.10f, 0.09f, 0.09f, 0.82f);
                Tiles.textureIcon(g, node.iconTexture, ix, iy, size);
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                return;
            }
            Ui.surface(g, ix - 1, iy - 1, size + 2, size + 2, Ui.R2, light ? 0x2628201A : 0x38080706);
            RenderSystem.setShaderColor(0.14f, 0.13f, 0.12f, 0.78f);
            Tiles.icon(g, "book", ix + size * 0.15f, iy + size * 0.15f, size * 0.7f, 0xFF1F1B18);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            return;
        }
        if (node.iconTexture != null) {
            Tiles.textureIcon(g, node.iconTexture, ix, iy, size);
        } else if (node.iconEntity != null) {
            Tiles.textureIcon(g, node.iconEntity, ix, iy, size);
        } else if (!node.icon.isEmpty()) {
            drawScaledItem(g, node.icon, ix, iy, size);
        } else {
            Tiles.icon(g, "book", ix + size * 0.15f, iy + size * 0.15f, size * 0.7f, Ui.MUTED);
        }
    }

    private static void drawScaledItem(GuiGraphics g, ItemStack stack, int x, int y, int size) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        float scale = size / 16f;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1f);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private static void drawCornerMark(GuiGraphics g, ClientModel.Node node, int x, int y, int w, int h,
                                       boolean light, boolean softProgress, boolean isCurrent, boolean isReached,
                                       boolean unknown) {
        if (unknown) {
            return;
        }
        EntryCodex.StampSpec stamp = ClientProgress.activeStamp(node);
        if (stamp != null) {
            ResourceLocation tex = ResourceLocation.tryParse(stamp.texture());
            if (tex != null) {
                int sz = Math.min(12, Math.max(8, h / 3));
                Tiles.textureIcon(g, tex, x + w - sz - 3, y + 3, sz);
                return;
            }
        }
        if (softProgress) {
            if (isCurrent) {
                for (int r = 0; r < 7; r++) {
                    int cw = r <= 3 ? r + 1 : 7 - r;
                    g.fill(x + w - 8, y + 4 + r, x + w - 8 + cw, y + 4 + r + 1, Ui.ACCENT);
                }
            } else if (isReached) {
                Tiles.icon(g, "tick", x + w - 11, y + 3, 8, Tiles.softReachedInk(light));
            }
        } else if (ClientProgress.state(node.key) == State.DONE) {
            Tiles.icon(g, "tick", x + w - 11, y + 3, 8, Tiles.softReachedInk(light));
        }
    }
}
