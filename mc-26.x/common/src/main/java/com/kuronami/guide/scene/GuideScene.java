package com.kuronami.guide.scene;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;
import java.util.function.Function;

/**
 * Wave X3A stand-in: the embedded 3D scene renderer (block tessellation through the shared buffer source)
 * is rebuilt in a later wave. {@link #load} reports every scene missing, so a page with a scene simply
 * shows the rest of its text; the view API below stays so the page compiles unchanged when the real
 * renderer returns.
 */
public final class GuideScene {

    /** Height of the layer row under the frame, drawn only when the scene has more than one layer. */
    public static final int CONTROLS = 18;

    /** The smallest frame a page may squeeze a scene into. */
    public static final int MIN_FRAME = 60;

    private GuideScene() {
    }

    public static Optional<GuideScene> load(String target) {
        return Optional.empty();
    }

    public static Optional<GuideScene> load(String target, Function<String, String> fallbackJson) {
        return Optional.empty();
    }

    public void renderView(GuiGraphicsExtractor g, Font font, int x, int y, int w, float partialTick,
                           boolean shown, int[] scissor) {
    }

    public int frameHeight() {
        return MIN_FRAME;
    }

    public boolean hasLayers() {
        return false;
    }

    public String hoverAnnotation(int mouseX, int mouseY) {
        return null;
    }

    public BlockState pick(int mouseX, int mouseY) {
        return null;
    }

    public int visibleMaxY() {
        return 0;
    }

    public void setVisibleMaxY(int maxY) {
    }

    public int minY() {
        return 0;
    }

    public int maxY() {
        return 0;
    }

    public void drag(double dx, double dy) {
    }

    public void resetView() {
    }
}
