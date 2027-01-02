package com.kuronami.guide.client;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Pure-Java geometry and spin math for the v3.0.0 universal 3D exhibition stage ({@code {model_view:...}} /
 * {@code GuideModelWidget}) and upgraded AABB auto-fit on {@code {entity_view:...}}. Kept free of Minecraft runtime
 * classes so JUnit tests exercise bounding-box scaling across tiny, standard, wide and boss entities directly.
 */
final class ModelStageMath {

    static final long RESUME_DELAY_MS = 3000L;
    static final float SPIN_DEG_PER_SEC = 30f;
    static final float TARGET_FILL_FRACTION = 0.78f;

    private ModelStageMath() {
    }

    /** Computed placement for an entity inside a preview rectangle. */
    record EntityFit(float size, float anchorY, float pitchDeg) {
    }

    /**
     * Fits an entity of real AABB dimensions {@code (aabbW, aabbH, aabbD)} into {@code (boxX, boxY, boxW, boxH)} so
     * it fills roughly 75-82% of the stage regardless of whether it is a small fish/bee or a towering boss, then
     * applies the explicit {@code scaleMultiplier} (1.0 for {@code scale=auto}) and vertical {@code offset}.
     */
    static EntityFit fitEntityAabb(double aabbW, double aabbH, double aabbD,
                                   int boxX, int boxY, int boxW, int boxH,
                                   float scaleMultiplier, float offset) {
        double safeW = Double.isFinite(aabbW) && aabbW > 0.05 ? aabbW : 0.6;
        double safeH = Double.isFinite(aabbH) && aabbH > 0.05 ? aabbH : 1.0;
        double safeD = Double.isFinite(aabbD) && aabbD > 0.05 ? aabbD : safeW;
        // Effective rotating horizontal silhouette accounts for 3D diagonal width AND elongated visual meshes
        // (e.g. fish tails, insect wings, quadruped legs whose visual bounds exceed their narrow hitbox).
        double horiz = Math.hypot(safeW, safeD);
        double effW = Math.max(0.65, horiz * 1.02);
        double effH = Math.max(0.55, safeH * 1.04);
        if (safeH < Math.max(safeW, safeD) * 0.85) {
            effW = Math.max(effW, Math.max(safeW, safeD) * 1.95);
        }
        double availW = Math.max(8.0, boxW * TARGET_FILL_FRACTION);
        double availH = Math.max(8.0, boxH * TARGET_FILL_FRACTION);
        double fit = Math.min(availW / effW, availH / effH);
        float mult = Float.isFinite(scaleMultiplier) && scaleMultiplier > 0f
                ? Math.max(0.1f, Math.min(4.0f, scaleMultiplier)) : 1.0f;
        float size = (float) Math.max(2.0, fit * mult);
        float drawnH = (float) (safeH * size);
        float anchorY = boxY + (boxH + drawnH) / 2f - (Float.isFinite(offset) ? offset : 0f) * size;
        float pitchDeg = safeH < Math.max(safeW, safeD) * 0.85 ? 24f : 12f;
        return new EntityFit(size, anchorY, pitchDeg);
    }

    /** Computes the display scale (in GUI pixels per 1-block unit) for a 3D item or block stage. */
    static float fitUnitStageScale(int boxW, int boxH, float scaleMultiplier, boolean blockMode) {
        float base = Math.min(Math.max(8, boxW), Math.max(8, boxH)) * (blockMode ? 0.56f : 0.68f);
        float mult = Float.isFinite(scaleMultiplier) && scaleMultiplier > 0f
                ? Math.max(0.1f, Math.min(4.0f, scaleMultiplier)) : 1.0f;
        return Math.max(4f, base * mult);
    }

    /** Normalizes a {@code {model_view}} mode string to {@code item}, {@code armor_set}, {@code block} or {@code entity}. */
    static String normalizeMode(@Nullable String raw, boolean hasArmorSlots, boolean hasBlockState) {
        if (raw != null && !raw.isBlank()) {
            String s = raw.strip().toLowerCase(Locale.ROOT);
            switch (s) {
                case "item" -> { return "item"; }
                case "armor", "armor_set", "armour", "armour_set", "mannequin" -> { return "armor_set"; }
                case "block" -> { return "block"; }
                case "entity", "mob" -> { return "entity"; }
                default -> { }
            }
        }
        if (hasArmorSlots) {
            return "armor_set";
        }
        if (hasBlockState) {
            return "block";
        }
        return "item";
    }

    /** Resolves an optional {@code scale} string ({@code "auto"} or float) into a safe multiplier. */
    static boolean isAutoScale(@Nullable String raw) {
        return raw == null || raw.isBlank() || "auto".equalsIgnoreCase(raw.strip());
    }

    /**
     * Computes live yaw in degrees, supporting hand drag with {@link #RESUME_DELAY_MS} pause before smooth
     * auto-rotation resumes from the released angle (never jumping).
     */
    static float spinYaw(float defaultYaw, boolean autoRotate, boolean dragging,
                         boolean hasUserYaw, float userYaw, long releasedAtMs, long nowMs) {
        if (hasUserYaw) {
            if (dragging || !autoRotate || releasedAtMs <= 0L) {
                return userYaw;
            }
            long idle = nowMs - releasedAtMs;
            if (idle <= RESUME_DELAY_MS) {
                return userYaw;
            }
            return userYaw + (idle - RESUME_DELAY_MS) / 1000f * SPIN_DEG_PER_SEC;
        }
        if (!autoRotate) {
            return defaultYaw;
        }
        return defaultYaw + (nowMs % 12000L) / 1000f * SPIN_DEG_PER_SEC;
    }

    /** Resolves tint color for {@code normal} / {@code silhouette} / {@code ink}. */
    static int resolveTint(@Nullable String style, @Nullable Integer explicitTint) {
        if (explicitTint != null) {
            return explicitTint;
        }
        String mode = PageDoc.normalizeEntityStyle(style, false);
        if ("silhouette".equals(mode)) {
            return 0xFF1A1715;
        }
        if ("ink".equals(mode)) {
            return 0xFF4A423A;
        }
        return 0xFFFFFFFF;
    }
}
