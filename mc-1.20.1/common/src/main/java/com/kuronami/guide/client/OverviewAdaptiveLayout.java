package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java two-mode gallery classifier and responsive layout for v4.0.0 Pillar 4, written to Java 17 compatibility
 * so all three version bands share byte-identical arithmetic.
 * <p>
 * Eliminates empty half-page voids on small chapters and avoids unstable master-detail split panes by classifying
 * every {@code gallery} chapter into one of two clean, predictable visual templates:
 * <ol>
 *   <li>{@link CardMode#SPECIMEN}: for bestiaries and showcase chapters where a strict majority of visible entries carry
 *       {@code {entity_view}}, {@code {model_view}}, unknown silhouettes, or large custom textures — dynamically scaling
 *       specimen icons/silhouettes ({@code 42px} for 1–6 items, {@code 34px} for 7–12, {@code 28px} for 13+).</li>
 *   <li>{@link CardMode#ROW}: for general guidebook / menu / item-centric chapters — 2-column horizontal cards
 *       (1-column fallback below {@code 300px}), expanded to {@code 62px} height with 2–3 lines of always-visible summary
 *       on small chapters (1–6 items) and compact {@code 44px} height on larger chapters (7+ items).</li>
 * </ol>
 */
final class OverviewAdaptiveLayout {

    static final int ROW_TWO_COL_MIN_W = 300;
    static final int ROW_FEW_MAX_ITEMS = 6;
    static final int ROW_FEW_CARD_H = 62;
    static final int ROW_FEW_GAP_Y = 8;
    static final int ROW_MANY_CARD_H = 44;
    static final int ROW_MANY_GAP_Y = 6;
    static final int ROW_FEW_ICON_PAD = 28;
    static final int ROW_MANY_ICON_PAD = 22;

    private OverviewAdaptiveLayout() {
    }

    enum CardMode {
        SPECIMEN,
        ROW
    }

    /** Per-entry visual signal cached once per chapter/revision (zero per-frame PageDoc parsing). */
    record EntrySignal(String key, boolean hasEntityView, boolean hasModelView,
                       boolean hasUnknownSilhouette, boolean hasLargeIcon) {
        boolean isSpecimenCapable() {
            return hasEntityView || hasModelView || hasUnknownSilhouette || hasLargeIcon;
        }
    }

    /** Complete adaptive gallery layout plan combining resolved mode, grid slots, and icon sizing. */
    record AdaptivePlan(CardMode mode, OverviewGalleryLayout.GridPlan grid, int iconSize, boolean spaciousRow) {
    }

    /** Normalized {@code overview.gallery_mode} / {@code gallery.card_layout} value ({@code auto}, {@code specimen}, {@code row}). */
    static String normalizeGalleryMode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "auto";
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if ("specimen".equals(norm) || "row".equals(norm) || "auto".equals(norm)) {
            return norm;
        }
        return "auto";
    }

    /** Fast scan of an entry's raw description (unifying both {@code nodes} and {@code items} chapters). */
    static EntrySignal inspectEntry(String key, @Nullable String descriptionText,
                                    boolean unknownSilhouette, boolean largeIcon) {
        boolean entity = false;
        boolean model = false;
        if (descriptionText != null && !descriptionText.isEmpty()) {
            String lower = descriptionText.toLowerCase(Locale.ROOT);
            entity = lower.contains("{entity_view:");
            model = lower.contains("{model_view:");
        }
        return new EntrySignal(key == null ? "" : key, entity, model, unknownSilhouette, largeIcon);
    }

    /** Resolves {@link CardMode#SPECIMEN} vs {@link CardMode#ROW} from explicit override or chapter majority signal. */
    static CardMode resolveCardMode(@Nullable String requestedMode, List<EntrySignal> entries) {
        String norm = normalizeGalleryMode(requestedMode);
        if ("specimen".equals(norm)) {
            return CardMode.SPECIMEN;
        }
        if ("row".equals(norm)) {
            return CardMode.ROW;
        }
        if (entries == null || entries.isEmpty()) {
            return CardMode.ROW;
        }
        int specimenCount = 0;
        for (EntrySignal s : entries) {
            if (s != null && s.isSpecimenCapable()) {
                specimenCount++;
            }
        }
        return (specimenCount > 0 && specimenCount * 2 > entries.size()) ? CardMode.SPECIMEN : CardMode.ROW;
    }

    /** Dynamic specimen icon/silhouette side in GUI pixels: 1–6 -> 42px, 7–12 -> 34px, 13+ -> 28px (clamped to card). */
    static int specimenIconSize(int entryCount, int cardW, int cardH) {
        int target = entryCount <= 6 ? 42 : (entryCount <= 12 ? 34 : 28);
        int maxFit = Math.max(16, Math.min(cardW - 14, cardH - 18));
        return Math.max(16, Math.min(target, maxFit));
    }

    /** Lays out an adaptive gallery grid inside {@code (areaX, areaY, areaW, areaH)} for the resolved {@link CardMode}. */
    static AdaptivePlan layout(int areaX, int areaY, int areaW, int areaH,
                               OverviewConfig.GallerySpec spec, List<String> nodeKeys, CardMode mode) {
        OverviewConfig.GallerySpec safe = spec == null ? OverviewConfig.GallerySpec.DEFAULT : spec;
        List<String> keys = nodeKeys == null ? List.of() : nodeKeys;
        int availW = Math.max(60, areaW);
        int availH = Math.max(40, areaH);
        int count = keys.size();

        if (mode == CardMode.SPECIMEN) {
            int cols = OverviewGalleryLayout.galleryColumns(availW, safe.density());
            if (count > 0 && count <= 6 && !"compact".equals(safe.density()) && cols > 3) {
                cols = 3;
            }
            int cardW = Math.max(48, (availW - OverviewGalleryLayout.GAP_X * (cols - 1)) / cols);
            int targetIcon = count <= 6 ? 42 : (count <= 12 ? 34 : 28);
            int maxIconForW = Math.max(18, cardW - 14);
            int iconSz = Math.min(targetIcon, maxIconForW);
            int cardH = Math.max(48, iconSz + 24);
            if ("compact".equals(safe.density())) {
                cardH = Math.min(cardH, 58);
                iconSz = specimenIconSize(count, cardW, cardH);
            }
            OverviewGalleryLayout.GridPlan grid = buildGrid(areaX, areaY, cols, cardW, cardH,
                    OverviewGalleryLayout.GAP_X, OverviewGalleryLayout.GAP_Y, availH, keys);
            return new AdaptivePlan(CardMode.SPECIMEN, grid, iconSz, false);
        }

        // CardMode.ROW: 2-column horizontal cards (1-column below 300px), spacious 62px for 1–6 items, 44px for 7+
        int cols = availW >= ROW_TWO_COL_MIN_W ? 2 : 1;
        boolean spacious = count > 0 && count <= ROW_FEW_MAX_ITEMS;
        int gapX = OverviewGalleryLayout.GAP_X;
        int gapY = spacious ? ROW_FEW_GAP_Y : ROW_MANY_GAP_Y;
        int cardW = Math.max(60, (availW - gapX * (cols - 1)) / cols);
        int cardH = spacious ? ROW_FEW_CARD_H : ROW_MANY_CARD_H;
        int iconPad = spacious ? ROW_FEW_ICON_PAD : ROW_MANY_ICON_PAD;
        OverviewGalleryLayout.GridPlan grid = buildGrid(areaX, areaY, cols, cardW, cardH, gapX, gapY, availH, keys);
        return new AdaptivePlan(CardMode.ROW, grid, iconPad, spacious);
    }

    private static OverviewGalleryLayout.GridPlan buildGrid(int areaX, int areaY, int cols, int cardW, int cardH,
                                                            int gapX, int gapY, int availH, List<String> nodeKeys) {
        if (nodeKeys.isEmpty()) {
            return new OverviewGalleryLayout.GridPlan(cols, cardW, cardH, 0, 0, List.of());
        }
        List<OverviewGalleryLayout.CardSlot> cards = new ArrayList<>(nodeKeys.size());
        for (int i = 0; i < nodeKeys.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int cx = areaX + col * (cardW + gapX);
            int cy = areaY + row * (cardH + gapY);
            cards.add(new OverviewGalleryLayout.CardSlot(i, nodeKeys.get(i), cx, cy, cardW, cardH));
        }
        int rows = (nodeKeys.size() + cols - 1) / cols;
        int contentH = rows * cardH + Math.max(0, rows - 1) * gapY;
        int maxScroll = Math.max(0, contentH - availH);
        return new OverviewGalleryLayout.GridPlan(cols, cardW, cardH, contentH, maxScroll, List.copyOf(cards));
    }
}
