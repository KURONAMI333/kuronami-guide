package com.kuronami.guide.scene;

import com.kuronami.guide.client.ClientModel;
import org.jetbrains.annotations.Nullable;

/**
 * The seven per-scene switches after resolution: the scene JSON's own value when written, otherwise the
 * book's {@code features.scene_*} value, otherwise the default (materials off, the rest on).
 */
public record SceneOptions(boolean controls, boolean materials, boolean layers,
                           boolean reset, boolean tooltip, boolean rotate, boolean expand) {

    /** Defaults when neither the scene nor the book says anything: materials off, everything else on. */
    public static final SceneOptions DEFAULT = new SceneOptions(true, false, true, true, true, true, true);

    /** Every switch on, for callers that carry no book context. */
    public static final SceneOptions ALL_ON = new SceneOptions(true, true, true, true, true, true, true);

    /**
     * Resolves one scene's switches. A {@code null} spec or features value falls through to the next layer;
     * a {@code null} book means the defaults above. The materials default is {@code false} so a bare scene
     * never grows a materials row.
     */
    public static SceneOptions resolve(@Nullable SceneSpec spec, @Nullable ClientModel.BookFeatures bookFeatures) {
        boolean controls = pick(spec != null ? spec.controls() : null,
                bookFeatures != null ? bookFeatures.sceneControls() : null, true);
        boolean materials = pick(spec != null ? spec.materials() : null,
                bookFeatures != null ? bookFeatures.sceneMaterials() : null, false);
        boolean layers = pick(spec != null ? spec.layers() : null,
                bookFeatures != null ? bookFeatures.sceneLayers() : null, true);
        boolean reset = pick(spec != null ? spec.reset() : null,
                bookFeatures != null ? bookFeatures.sceneReset() : null, true);
        boolean tooltip = pick(spec != null ? spec.tooltip() : null,
                bookFeatures != null ? bookFeatures.sceneTooltip() : null, true);
        boolean rotate = pick(spec != null ? spec.rotate() : null,
                bookFeatures != null ? bookFeatures.sceneRotate() : null, true);
        boolean expand = pick(spec != null ? spec.expand() : null,
                bookFeatures != null ? bookFeatures.sceneExpand() : null, true);
        return new SceneOptions(controls, materials, layers, reset, tooltip, rotate, expand);
    }

    private static boolean pick(@Nullable Boolean sceneValue, @Nullable Boolean bookValue, boolean fallback) {
        if (sceneValue != null) {
            return sceneValue;
        }
        if (bookValue != null) {
            return bookValue;
        }
        return fallback;
    }

    /**
     * Whether the control row under the frame carries anything to draw. The row exists only when a layered
     * scene shows its layer stepper, or materials are on; a lone reset chip does not justify the row (it
     * moves to the frame corner instead).
     */
    public boolean controlsRowShown(boolean layered) {
        if (!controls) {
            return false;
        }
        return (layered && layers) || materials;
    }

    /** Whether the reset chip escapes to the frame corner: controls on, row hidden, reset allowed. */
    public boolean resetEscapesToCorner(boolean layered) {
        return controls && reset && !controlsRowShown(layered);
    }

    /**
     * Whether the v4.0.0 unified single-row control bar under the 3D scene has at least one control to show
     * (layers, annotation pips, materials, reset, or expand — eliminating floating corner chips).
     */
    public boolean unifiedBarShown(boolean layered, boolean hasAnnotations, boolean expandAvailable) {
        if (!controls) {
            return false;
        }
        return (layered && layers) || hasAnnotations || materials || reset || (expand && expandAvailable);
    }
}
