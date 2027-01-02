package com.kuronami.guide.client;

/**
 * Pure-Java independent UI scale math for guide screens (inspired by GUIDEme's independent scale protection):
 * keeps reading surfaces roomy on high physical resolutions even when Minecraft's global {@code guiScale} is 4+,
 * while leaving {@code guiScale <= 3} untouched in {@code auto} mode and never shrinking the logical viewport below
 * a safe minimum.
 */
public final class GuideUiScale {

    public enum Mode {
        AUTO("auto"),
        X1("1x"),
        X2("2x"),
        X3("3x");

        public final String id;

        Mode(String id) {
            this.id = id;
        }

        public static Mode byId(String raw) {
            if (raw != null) {
                String key = raw.trim().toLowerCase(java.util.Locale.ROOT);
                for (Mode m : values()) {
                    if (m.id.equals(key)) {
                        return m;
                    }
                }
            }
            return AUTO;
        }

        public Mode next() {
            Mode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    private static final int MIN_LOGICAL_W = 427;
    private static final int MIN_LOGICAL_H = 240;

    private GuideUiScale() {
    }

    /**
     * Resolves the effective integer UI scale for a guide screen given the framebuffer size and Minecraft's current
     * {@code guiScale}. In {@link Mode#AUTO}, {@code guiScale >= 4} steps down by 1 when physical resolution has
     * room ({@code >= 1440x810}), while {@code guiScale <= 3} stays 1:1 with Minecraft.
     */
    public static int effectiveScale(Mode mode, int fbWidth, int fbHeight, int mcGuiScale) {
        int mc = Math.max(1, mcGuiScale);
        Mode m = mode == null ? Mode.AUTO : mode;
        if (m == Mode.AUTO) {
            if (mc >= 4 && fbWidth >= 1440 && fbHeight >= 810) {
                return mc - 1;
            }
            return mc;
        }
        int wanted = switch (m) {
            case X1 -> 1;
            case X2 -> 2;
            case X3 -> 3;
            case AUTO -> mc;
        };
        int maxSafeW = Math.max(1, fbWidth / MIN_LOGICAL_W);
        int maxSafeH = Math.max(1, fbHeight / MIN_LOGICAL_H);
        int maxSafe = Math.max(1, Math.min(maxSafeW, maxSafeH));
        return Math.max(1, Math.min(wanted, maxSafe));
    }

    /** Pose scale ratio relative to Minecraft's current GUI coordinate system ({@code 1.0f} when identical). */
    public static float ratio(Mode mode, int fbWidth, int fbHeight, int mcGuiScale) {
        int mc = Math.max(1, mcGuiScale);
        int eff = effectiveScale(mode, fbWidth, fbHeight, mc);
        return eff == mc ? 1f : eff / (float) mc;
    }

    /** Logical screen width or height under {@code ratio}. */
    public static int logicalExtent(int mcLogical, float ratio) {
        if (ratio <= 0f || Math.abs(ratio - 1f) < 1e-4f) {
            return mcLogical;
        }
        return Math.max(1, Math.round(mcLogical / ratio));
    }

    /** Converts a Minecraft GUI mouse coordinate into logical guide-screen space. */
    public static double toLogicalMouse(double mouse, float ratio) {
        return (ratio <= 0f || Math.abs(ratio - 1f) < 1e-4f) ? mouse : mouse / ratio;
    }

    /** Converts a logical scissor rectangle into Minecraft GUI coordinates (rounded outward so nothing clips). */
    public static int[] toMcScissor(int x1, int y1, int x2, int y2, float ratio) {
        if (ratio <= 0f || Math.abs(ratio - 1f) < 1e-4f) {
            return new int[]{x1, y1, x2, y2};
        }
        return new int[]{
                (int) Math.floor(x1 * ratio),
                (int) Math.floor(y1 * ratio),
                (int) Math.ceil(x2 * ratio),
                (int) Math.ceil(y2 * ratio)
        };
    }
}
