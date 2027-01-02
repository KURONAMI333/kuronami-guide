package com.kuronami.guide.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure responsive grid layout for the {@code gallery} and {@code catalog} overview patterns. Game-independent so
 * column counts, card dimensions, narrow-viewport clamping (including {@code 427x240}), and scroll bounds are
 * verified directly in JUnit without Minecraft.
 */
final class OverviewGalleryLayout {

    static final int GAP_X = 6;
    static final int GAP_Y = 6;

    private OverviewGalleryLayout() {
    }

    /** One placed card in a gallery or catalog grid, relative to the viewport origin before scroll subtraction. */
    record CardSlot(int index, String nodeKey, int x, int y, int w, int h) {
    }

    /** Complete grid plan for a scrollable gallery or catalog area. */
    record GridPlan(int columns, int cardW, int cardH, int contentH, int maxScroll, List<CardSlot> cards) {
    }

    /**
     * Lays out a {@code gallery} 2D specimen card grid inside {@code (areaX, areaY, areaW, areaH)} respecting
     * {@code spec.density()}:
     * <ul>
     *   <li>{@code compact}: targets 4–5 columns (auto-drops to 3 or 2 on narrow screens so cards stay &gt;= 52px).</li>
     *   <li>{@code standard}: targets 3 columns (auto-drops to 2 on narrow screens).</li>
     *   <li>{@code showcase}: targets 2 columns with taller cards carrying a 1-line summary (auto-drops to 1 on ultra-narrow).</li>
     * </ul>
     */
    static GridPlan layoutGallery(int areaX, int areaY, int areaW, int areaH,
                                  OverviewConfig.GallerySpec spec, List<String> nodeKeys) {
        OverviewConfig.GallerySpec safe = spec == null ? OverviewConfig.GallerySpec.DEFAULT : spec;
        int availW = Math.max(60, areaW);
        int availH = Math.max(40, areaH);
        int cols = galleryColumns(availW, safe.density());
        int cardW = Math.max(44, (availW - GAP_X * (cols - 1)) / cols);
        int cardH = switch (safe.density()) {
            case "compact" -> Math.max(42, Math.min(54, cardW - 6));
            case "showcase" -> 54;
            default -> 48;
        };
        return buildGrid(areaX, areaY, cols, cardW, cardH, availH, nodeKeys);
    }

    /** Column count for a gallery width and density preset; guarantees zero horizontal overflow on narrow viewports. */
    static int galleryColumns(int availW, String density) {
        String d = OverviewConfig.GallerySpec.normalizeDensity(density);
        return switch (d) {
            case "compact" -> {
                if (availW >= 360) {
                    yield 5;
                }
                if (availW >= 260) {
                    yield 4;
                }
                if (availW >= 180) {
                    yield 3;
                }
                yield 2;
            }
            case "showcase" -> availW >= 210 ? 2 : 1;
            default -> {
                if (availW >= 240) {
                    yield 3;
                }
                if (availW >= 140) {
                    yield 2;
                }
                yield 1;
            }
        };
    }

    /**
     * Lays out the right-page {@code catalog} 2-column visual index inside {@code (areaX, areaY, areaW, areaH)}.
     * Uses 2 columns whenever each card has at least 76px (automatically collapsing to 1 roomy column on very narrow
     * viewports so labels never crush).
     */
    static GridPlan layoutCatalog(int areaX, int areaY, int areaW, int areaH, List<String> nodeKeys) {
        int availW = Math.max(60, areaW);
        int availH = Math.max(40, areaH);
        int cols = availW >= 164 ? 2 : 1;
        int cardW = Math.max(56, (availW - GAP_X * (cols - 1)) / cols);
        int cardH = cols == 2 ? 38 : 34;
        return buildGrid(areaX, areaY, cols, cardW, cardH, availH, nodeKeys);
    }

    private static GridPlan buildGrid(int areaX, int areaY, int cols, int cardW, int cardH, int availH,
                                      List<String> nodeKeys) {
        if (nodeKeys == null || nodeKeys.isEmpty()) {
            return new GridPlan(cols, cardW, cardH, 0, 0, List.of());
        }
        List<CardSlot> cards = new ArrayList<>(nodeKeys.size());
        for (int i = 0; i < nodeKeys.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            int cx = areaX + col * (cardW + GAP_X);
            int cy = areaY + row * (cardH + GAP_Y);
            cards.add(new CardSlot(i, nodeKeys.get(i), cx, cy, cardW, cardH));
        }
        int rows = (nodeKeys.size() + cols - 1) / cols;
        int contentH = rows * cardH + Math.max(0, rows - 1) * GAP_Y;
        int maxScroll = Math.max(0, contentH - availH);
        return new GridPlan(cols, cardW, cardH, contentH, maxScroll, List.copyOf(cards));
    }

    /** Computes the 1-line summary snippet for a node (subtitle first, else first clean sentence of body; empty when unknown). */
    static String oneLineSummary(String subtitle, String plainBody, boolean unknown) {
        if (unknown) {
            return "";
        }
        if (subtitle != null && !subtitle.isBlank()) {
            return subtitle.replace('\n', ' ').trim();
        }
        if (plainBody == null || plainBody.isBlank()) {
            return "";
        }
        String clean = plainBody.replaceAll("\\s+", " ").trim();
        int cut = clean.length();
        for (int i = 0; i < Math.min(clean.length(), 72); i++) {
            char ch = clean.charAt(i);
            if (ch == '。' || (ch == '.' && (i + 1 >= clean.length() || clean.charAt(i + 1) == ' '))) {
                cut = i + 1;
                break;
            }
        }
        return clean.substring(0, Math.min(cut, 72)).trim();
    }
}
