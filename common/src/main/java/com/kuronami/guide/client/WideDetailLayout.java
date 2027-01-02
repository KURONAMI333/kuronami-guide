package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Pure-Java adaptive detail layout for {@code ScrollBookScreen} (v4.0.0 Pillar 5), written to Java 17 compatibility
 * so all three version bands share byte-identical arithmetic.
 * <p>
 * Applies exclusively to horizontal scroll shells ({@code SidebarBookScreen} already owns a left navigation rail and
 * stays two-pane). Classifies each entry into:
 * <ol>
 *   <li>{@link DetailMode#TWO_COLUMN}: when {@code bodyW >= 390px} and the entry has a hero visual
 *       ({@code {entity_view}} / {@code {model_view}} / {@code {scene}}) plus either a structured block
 *       ({@code {drops}} / {@code {embed}} / {@code | table |}) or at least 100 plain body characters — placing the
 *       3D stage in a fixed 42% left column, a 14px gutter, and scrollable documentation in the 58% right column
 *       (guaranteeing &gt;= 206px text width).</li>
 *   <li>{@link DetailMode#FRAMED_SINGLE}: when the entry has a hero visual but is either short-text or rendered in a
 *       narrow viewport ({@code bodyW < 390px}) — showing a generous centered framed 3D specimen above concise prose
 *       instead of a small floating dark-grey box.</li>
 *   <li>{@link DetailMode#STANDARD}: pure reading entries without a hero 3D visual.</li>
 * </ol>
 */
final class WideDetailLayout {

    static final int TWO_COL_MIN_W = 390;
    static final int TWO_COL_GUTTER = 14;
    static final int TWO_COL_LEFT_MIN_W = 152;
    static final int TWO_COL_LEFT_MAX_W = 210;
    static final int TWO_COL_RIGHT_MIN_W = 206;
    static final int LONG_BODY_THRESHOLD = 100;
    static final int FRAMED_HEADER_H = 22;
    static final int FRAMED_STAGE_MAX_W = 260;

    private WideDetailLayout() {
    }

    enum DetailMode {
        TWO_COLUMN,
        FRAMED_SINGLE,
        STANDARD
    }

    /** Normalized {@code shell.detail_layout} override ({@code auto}, {@code two_column}, or {@code single}). */
    static String normalizeDetailLayout(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "auto";
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if ("two_column".equals(norm) || "single".equals(norm) || "auto".equals(norm)) {
            return norm;
        }
        return "auto";
    }

    /** One hero 3D visual extracted from a scroll detail entry's blocks. */
    record HeroItem(String kind, @Nullable PageDoc.EntityView entity,
                    @Nullable PageDoc.ModelView model, @Nullable PageDoc.Scene scene) {
        String caption() {
            if (entity != null) {
                return entity.name() == null ? "" : entity.name();
            }
            if (model != null) {
                return model.name() == null ? "" : model.name();
            }
            return "";
        }
    }

    /** Entry classification input extracted once per entry. */
    record Analysis(List<HeroItem> heroes, boolean hasStructuredData, int plainBodyLength) {
        boolean hasHeroVisual() {
            return heroes != null && !heroes.isEmpty();
        }
    }

    /** Computed stage, document, and optional compact header rectangles for the scroll interior. */
    record Plan(DetailMode mode,
                @Nullable GuidePageLayout.Rect headerRect,
                @Nullable GuidePageLayout.Rect stageRect,
                GuidePageLayout.Rect docRect) {
    }

    /** Walks {@link PageDoc.Block}s once to gather hero 3D visuals and structured-block signals. */
    static Analysis analyze(List<PageDoc.Block> blocks, @Nullable String plainBody) {
        return analyze(blocks, plainBody, null);
    }

    /**
     * Walks {@link PageDoc.Block}s once with an optional conditional evaluator so {@code :::if} branches contribute
     * only the currently active hero visual and structured blocks.
     */
    static Analysis analyze(List<PageDoc.Block> blocks, @Nullable String plainBody,
                            @Nullable Predicate<String> conditionEval) {
        List<HeroItem> heroes = new ArrayList<>();
        boolean[] structured = {false};
        collect(blocks, heroes, structured, conditionEval);
        int len = plainBody == null ? 0 : plainBody.strip().length();
        return new Analysis(List.copyOf(heroes), structured[0], len);
    }

    private static void collect(@Nullable List<PageDoc.Block> blocks, List<HeroItem> heroes,
                                boolean[] structured, @Nullable Predicate<String> conditionEval) {
        if (blocks == null || blocks.isEmpty()) {
            return;
        }
        for (PageDoc.Block b : blocks) {
            if (b instanceof PageDoc.EntityView e) {
                heroes.add(new HeroItem("entity_view", e, null, null));
            } else if (b instanceof PageDoc.ModelView mv) {
                heroes.add(new HeroItem("model_view", null, mv, null));
            } else if (b instanceof PageDoc.Scene s) {
                heroes.add(new HeroItem("scene", null, null, s));
            } else if (b instanceof PageDoc.Drops || b instanceof PageDoc.RecipeRow || b instanceof PageDoc.Table) {
                structured[0] = true;
            } else if (b instanceof PageDoc.Row row) {
                for (List<PageDoc.Block> col : row.columns()) {
                    collect(col, heroes, structured, conditionEval);
                }
            } else if (b instanceof PageDoc.Card card) {
                collect(card.blocks(), heroes, structured, conditionEval);
            } else if (b instanceof PageDoc.SpreadSplit split) {
                collect(split.leftBlocks(), heroes, structured, conditionEval);
                collect(split.rightBlocks(), heroes, structured, conditionEval);
            } else if (b instanceof PageDoc.Conditional cond) {
                if (conditionEval != null) {
                    collect(conditionEval.test(cond.condition()) ? cond.thenBlocks() : cond.elseBlocks(),
                            heroes, structured, conditionEval);
                } else {
                    collect(cond.thenBlocks(), heroes, structured, null);
                    collect(cond.elseBlocks(), heroes, structured, null);
                }
            }
        }
    }

    /** Selects {@link DetailMode} from explicit shell override, available scroll body width, and content analysis. */
    static DetailMode resolveMode(@Nullable String requestedDetailLayout, int bodyW, Analysis analysis) {
        if (analysis == null || !analysis.hasHeroVisual()) {
            return DetailMode.STANDARD;
        }
        String norm = normalizeDetailLayout(requestedDetailLayout);
        if ("single".equals(norm)) {
            return DetailMode.FRAMED_SINGLE;
        }
        if ("two_column".equals(norm)) {
            return bodyW >= TWO_COL_MIN_W ? DetailMode.TWO_COLUMN : DetailMode.FRAMED_SINGLE;
        }
        if (bodyW >= TWO_COL_MIN_W
                && (analysis.hasStructuredData() || analysis.plainBodyLength() >= LONG_BODY_THRESHOLD)) {
            return DetailMode.TWO_COLUMN;
        }
        return DetailMode.FRAMED_SINGLE;
    }

    /** Computes exact stage and document rectangles for the chosen {@link DetailMode}. */
    static Plan layout(int bodyX, int bodyY, int bodyW, int bodyH, DetailMode mode, boolean multiHero) {
        int safeW = Math.max(80, bodyW);
        int safeH = Math.max(60, bodyH);
        if (mode == DetailMode.TWO_COLUMN && safeW >= TWO_COL_MIN_W) {
            int maxLeft = Math.max(TWO_COL_LEFT_MIN_W, safeW - TWO_COL_GUTTER - TWO_COL_RIGHT_MIN_W);
            int targetLeft = Math.round(safeW * 0.42f);
            int stageW = Math.max(TWO_COL_LEFT_MIN_W, Math.min(Math.min(TWO_COL_LEFT_MAX_W, maxLeft), targetLeft));
            int pagerReserve = multiHero ? 20 : 6;
            int stageH = Math.max(80, Math.min(safeH - pagerReserve - 6, Math.round(safeH * 0.78f)));
            int stageY = bodyY + Math.max(2, (safeH - pagerReserve - stageH) / 2);
            GuidePageLayout.Rect stage = new GuidePageLayout.Rect(bodyX, stageY, stageW, stageH);
            int docX = bodyX + stageW + TWO_COL_GUTTER;
            int docW = Math.max(TWO_COL_RIGHT_MIN_W, safeW - stageW - TWO_COL_GUTTER);
            GuidePageLayout.Rect doc = new GuidePageLayout.Rect(docX, bodyY, docW, safeH);
            return new Plan(DetailMode.TWO_COLUMN, null, stage, doc);
        }
        if (mode == DetailMode.FRAMED_SINGLE) {
            GuidePageLayout.Rect header = new GuidePageLayout.Rect(bodyX, bodyY, safeW, FRAMED_HEADER_H);
            int pagerReserve = multiHero ? 18 : 0;
            int stageW = Math.max(100, Math.min(Math.max(100, safeW - 40), FRAMED_STAGE_MAX_W));
            int availAfterHeader = Math.max(48, safeH - FRAMED_HEADER_H - 4);
            int stageH = Math.max(64, Math.min(availAfterHeader - 30 - pagerReserve,
                    Math.round(availAfterHeader * 0.64f)));
            int stageX = bodyX + Math.max(0, (safeW - stageW) / 2);
            int stageY = bodyY + FRAMED_HEADER_H + 2;
            GuidePageLayout.Rect stage = new GuidePageLayout.Rect(stageX, stageY, stageW, stageH);
            int docY = stage.bottom() + pagerReserve + 5;
            int docH = Math.max(20, bodyY + safeH - docY);
            int docPadX = safeW >= 280 ? 12 : 4;
            GuidePageLayout.Rect doc = new GuidePageLayout.Rect(bodyX + docPadX, docY,
                    Math.max(60, safeW - docPadX * 2), docH);
            return new Plan(DetailMode.FRAMED_SINGLE, header, stage, doc);
        }
        return new Plan(DetailMode.STANDARD, null, null, new GuidePageLayout.Rect(bodyX, bodyY, safeW, safeH));
    }
}
