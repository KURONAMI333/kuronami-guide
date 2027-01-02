package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules.State;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared card renderer for the two-tier {@code gallery} and {@code catalog} overview patterns, upgraded in v4.0.0
 * Pillar 4 with chapter-level mode caching ({@link OverviewAdaptiveLayout.CardMode#SPECIMEN} vs
 * {@link OverviewAdaptiveLayout.CardMode#ROW}), dynamic specimen scaling (28–42px), spacious 2–3 line horizontal
 * menu cards on small chapters (1–6 entries), and live item-name expansion in summaries.
 */
final class OverviewCardRenderer {

    static final ResourceLocation TEX_SEAL_UNKNOWN =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_seal_unknown.png");
    static final ResourceLocation TEX_STAMP_DEFAULT =
            ResourceLocation.fromNamespaceAndPath("kuronami_guide", "textures/gui/scroll_stamp_default.png");

    private static long chapterModeCacheRevision = Long.MIN_VALUE;
    private static String chapterModeCacheLocale = "";
    private static final Map<String, OverviewAdaptiveLayout.CardMode> CHAPTER_MODE_CACHE = new ConcurrentHashMap<>();

    private static String currentLocaleCode() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc != null && mc.getLanguageManager() != null) {
                String sel = mc.getLanguageManager().getSelected();
                return sel == null ? "" : sel;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private OverviewCardRenderer() {
    }

    /**
     * Resolves and caches a gallery chapter's {@link OverviewAdaptiveLayout.CardMode} once per guide revision
     * (unifying {@code nodes} and {@code items} chapters with zero per-frame {@code PageDoc.parse}).
     */
    static OverviewAdaptiveLayout.CardMode resolveChapterMode(@Nullable String chapterId,
                                                              List<ClientModel.Node> nodes,
                                                              @Nullable OverviewConfig.GallerySpec spec) {
        OverviewConfig.GallerySpec safe = spec == null ? OverviewConfig.GallerySpec.DEFAULT : spec;
        String requested = safe.galleryMode();
        if ("specimen".equals(requested)) {
            return OverviewAdaptiveLayout.CardMode.SPECIMEN;
        }
        if ("row".equals(requested)) {
            return OverviewAdaptiveLayout.CardMode.ROW;
        }
        long rev = ClientProgress.revision();
        String loc = currentLocaleCode();
        if (rev != chapterModeCacheRevision || !loc.equals(chapterModeCacheLocale)) {
            CHAPTER_MODE_CACHE.clear();
            chapterModeCacheRevision = rev;
            chapterModeCacheLocale = loc;
        }
        String cacheKey = (chapterId == null ? "" : chapterId) + "#" + (nodes == null ? 0 : nodes.size());
        return CHAPTER_MODE_CACHE.computeIfAbsent(cacheKey, k -> {
            if (nodes == null || nodes.isEmpty()) {
                return OverviewAdaptiveLayout.CardMode.ROW;
            }
            List<OverviewAdaptiveLayout.EntrySignal> signals = new ArrayList<>(nodes.size());
            for (ClientModel.Node n : nodes) {
                boolean unkSil = (n.unknownWhen != null && !n.unknownWhen.isBlank())
                        && "silhouette".equals(safe.unknownStyle());
                boolean largeTex = false;
                if (n.iconTexture != null) {
                    int[] sz = Tiles.textureSize(n.iconTexture);
                    largeTex = sz != null && sz.length >= 2 && (sz[0] >= 32 || sz[1] >= 32);
                }
                signals.add(OverviewAdaptiveLayout.inspectEntry(n.key, n.descriptionText, unkSil, largeTex));
            }
            return OverviewAdaptiveLayout.resolveCardMode("auto", signals);
        });
    }

    /** Draws one adaptive gallery card using the layout plan from {@link OverviewAdaptiveLayout#layout}. */
    static void drawAdaptiveGalleryCard(GuiGraphics g, Font font, ClientModel.Node node,
                                        int x, int y, int w, int h,
                                        OverviewConfig.GallerySpec spec,
                                        OverviewAdaptiveLayout.AdaptivePlan plan,
                                        boolean light, boolean softProgress,
                                        boolean isCurrent, boolean isReached,
                                        boolean hovered) {
        OverviewConfig.GallerySpec safe = spec == null ? OverviewConfig.GallerySpec.DEFAULT : spec;
        boolean unknown = ClientProgress.isUnknownActive(node);
        boolean locked = !softProgress && ProgressScreen.refusesDetails(node);
        drawCardShell(g, x, y, w, h, safe.cardStyle(), light, isCurrent, hovered,
                unknown && "muted".equals(safe.unknownStyle()));

        if (plan.mode() == OverviewAdaptiveLayout.CardMode.SPECIMEN) {
            int iconSz = Math.max(16, Math.min(plan.iconSize(), Math.min(w - 14, h - 18)));
            int ix = x + (w - iconSz) / 2;
            int iy = y + Math.max(4, (h - iconSz - 14) / 2);
            // Calm subtle specimen frame behind enlarged silhouette/icon for crisp figure-ground contrast
            int framePad = 2;
            int fx = Math.max(x + 3, ix - framePad);
            int fy = Math.max(y + 3, iy - framePad);
            int fw = Math.min(w - 6, iconSz + framePad * 2);
            int fh = Math.min(h - 17, iconSz + framePad * 2);
            if (unknown && "silhouette".equals(safe.unknownStyle())) {
                Ui.surface(g, fx, fy, fw, fh, Ui.R2, light ? 0x164A3820 : 0x20FFFFFF);
                Ui.outline(g, fx, fy, fw, fh, Ui.R2, Tiles.withAlpha(Ui.HAIRLINE, 0.45f));
            }
            drawCardIcon(g, node, ix, iy, iconSz, unknown, safe.unknownStyle(), light);
            String title = ClientProgress.displayTitle(node).getString();
            int tw = Math.max(16, w - 8);
            String shown = Ui.trimStyled(font, title, tw, hovered || isCurrent, 1f);
            int labelY = y + h - 12;
            int labelInk = locked ? Ui.DIM : (unknown ? Ui.MUTED : (hovered || isCurrent ? Ui.BRIGHT : Ui.TEXT));
            Ui.textCenter(g, font, shown, x + w / 2, labelY, labelInk);
            drawCornerMark(g, node, x, y, w, h, light, softProgress, isCurrent, isReached, unknown);
            return;
        }

        // CardMode.ROW: horizontal card with quiet 1px icon pedestal left + bold title + 1-3 lines live summary right
        int padSz = plan.spaciousRow() ? OverviewAdaptiveLayout.ROW_FEW_ICON_PAD : OverviewAdaptiveLayout.ROW_MANY_ICON_PAD;
        int glyphSz = plan.spaciousRow() ? 20 : 16;
        int px = x + 7;
        int py = y + (h - padSz) / 2;
        int pedBg = light ? 0x185A4632 : 0x1AFFFFFF;
        int pedRim = Tiles.withAlpha(Ui.HAIRLINE, 0.5f);
        Ui.surface(g, px, py, padSz, padSz, Ui.R2, pedBg);
        Ui.outline(g, px, py, padSz, padSz, Ui.R2, pedRim);
        drawCardIcon(g, node, px + (padSz - glyphSz) / 2, py + (padSz - glyphSz) / 2,
                glyphSz, unknown, safe.unknownStyle(), light);

        int tx = px + padSz + 7;
        int titleRightReserve = 16;
        int titleW = Math.max(20, x + w - tx - titleRightReserve);
        int summaryW = Math.max(24, x + w - tx - 8);
        String title = ClientProgress.displayTitle(node).getString();
        String shownTitle = Ui.trimStyled(font, title, titleW, true, 1f);
        int titleInk = locked ? Ui.DIM : (unknown ? Ui.MUTED : (hovered || isCurrent ? Ui.BRIGHT : Ui.TEXT));
        String summary = liveSummaryForCard(node, unknown, plan.spaciousRow());

        if (plan.spaciousRow()) {
            int titleY = y + 7;
            Ui.text(g, font, shownTitle, tx, titleY, titleInk);
            if (!summary.isEmpty()) {
                List<String> lines = GuidePageLayout.wrapLines(summary, summaryW, summaryW,
                        s -> Ui.textWidth(font, s));
                int maxLines = Math.min(3, Math.max(1, (h - 22) / 11));
                int sy = titleY + 13;
                for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
                    String ln = lines.get(i);
                    if (i == maxLines - 1 && lines.size() > maxLines) {
                        ln = withGuaranteedEllipsis(font, ln, summaryW);
                    }
                    Ui.text(g, font, ln, tx, sy + i * 11, Ui.MUTED);
                }
            }
        } else {
            if (!summary.isEmpty() && h >= 38) {
                int titleY = y + 8;
                Ui.text(g, font, shownTitle, tx, titleY, titleInk);
                List<String> lines = GuidePageLayout.wrapLines(summary, summaryW, summaryW,
                        s -> Ui.textWidth(font, s));
                int maxLines = h >= 44 && lines.size() >= 2 ? 2 : 1;
                for (int i = 0; i < Math.min(maxLines, lines.size()); i++) {
                    String ln = lines.get(i);
                    if (i == maxLines - 1 && lines.size() > maxLines) {
                        ln = withGuaranteedEllipsis(font, ln, summaryW);
                    }
                    Ui.text(g, font, ln, tx, titleY + 12 + i * 10, Ui.MUTED);
                }
            } else {
                Ui.text(g, font, shownTitle, tx, y + (h - 9) / 2, titleInk);
            }
        }
        drawCornerMark(g, node, x, y, w, h, light, softProgress, isCurrent, isReached, unknown);
    }

    /** Ensures the final truncated line of a multi-line card summary always ends with an ellipsis within {@code maxW}. */
    private static String withGuaranteedEllipsis(Font font, String line, int maxW) {
        if (line == null || line.isEmpty()) {
            return "\u2026";
        }
        String trimmed = line.stripTrailing();
        if (trimmed.endsWith("\u2026")) {
            return Ui.trimStyled(font, trimmed, maxW, false, 1f);
        }
        int ellW = Ui.textWidth(font, "\u2026");
        if (Ui.textWidth(font, trimmed) + ellW <= maxW) {
            return trimmed + "\u2026";
        }
        String cut = trimmed;
        while (cut.length() > 1 && Ui.textWidth(font, cut) + ellW > maxW) {
            cut = cut.substring(0, cut.length() - 1).stripTrailing();
        }
        return cut + "\u2026";
    }

    /** Computes a clean summary string with live item-name expansion (empty when unknown). */
    static String liveSummaryForCard(ClientModel.Node node, boolean unknown, boolean allowLonger) {
        if (unknown || node == null) {
            return "";
        }
        String sub = node.subtitle == null ? "" : node.subtitle.getString().replace('\n', ' ').trim();
        String plain = GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName);
        if (allowLonger) {
            if (!sub.isEmpty() && !plain.isEmpty() && !plain.startsWith(sub)) {
                String combined = sub + " — " + plain;
                return combined.length() > 140 ? combined.substring(0, 140).trim() : combined;
            }
            if (!plain.isEmpty()) {
                return plain.length() > 140 ? plain.substring(0, 140).trim() : plain;
            }
            return sub;
        }
        return OverviewGalleryLayout.oneLineSummary(sub, plain, false);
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
                    GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName), unknown);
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
                GuideSearch.plain(node.descriptionText, PageTargets::resolveLiveItemName), unknown);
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
            java.util.List<PageTargets.EntitySpec> entities = PageTargets.cachedEntitySpecs(node.key);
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
