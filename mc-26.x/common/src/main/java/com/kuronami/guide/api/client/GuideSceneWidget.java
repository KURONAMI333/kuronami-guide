package com.kuronami.guide.api.client;

import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.PageTargets;
import com.kuronami.guide.scene.GuideScene;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One 3D scene from a guide page as a reusable widget: the blocks (block entities included) drawn without a frame
 * into any rectangle, turned by dragging, cut down layer by layer, and hovered for a block's name. It is the page
 * screen's own scene, wrapped, so a canvas book or an overlay draws exactly what the page would.
 * <h2>Making one</h2>
 * {@link #forTarget(String)} names a scene file ({@code ns:path}); {@link #forEntry(String, int)} takes the
 * {@code index}-th scene of one entry's page (0 when there is one). Both read lazily: the scene is loaded on the
 * first draw and reloaded when the synced data changes the target, so a widget built before the guide data arrived
 * still works.
 * <h2>Using one</h2>
 * Call {@link #render} from the host screen's render pass with the rectangle it should fill, then hand the same
 * rectangle's presses and drags to {@link #mouseClicked}, {@link #mouseDragged} and {@link #mouseReleased}. Only a
 * press inside the rectangle is taken. {@link #resetView()} returns the angles and layers to their opening state.
 * <h2>Loading</h2>
 * Client only: nothing on a dedicated server refers to this class.
 */
public final class GuideSceneWidget {

    private final Supplier<String> target;
    private String loadedTarget;
    private long loadedRevision = Long.MIN_VALUE;
    private Optional<GuideScene> loaded = Optional.empty();

    private int x;
    private int y;
    private int w;
    private int h;
    private boolean dragging;
    private boolean deferTooltips;
    private ItemStack pendingStack = ItemStack.EMPTY;
    private List<Component> pendingTip;
    private int pendingMouseX;
    private int pendingMouseY;
    private final List<int[]> buttonRects = new ArrayList<>();
    private final List<Runnable> buttonActions = new ArrayList<>();

    private GuideSceneWidget(Supplier<String> target) {
        this.target = target;
    }

    /** A widget for one scene file ({@code ns:path}). */
    public static GuideSceneWidget forTarget(@Nullable String sceneTarget) {
        String fixed = sceneTarget;
        return new GuideSceneWidget(() -> fixed);
    }

    /** A widget for the {@code index}-th scene of one entry's page; empty while the page has no such scene. */
    public static GuideSceneWidget forEntry(@Nullable String nodeKey, int index) {
        int wanted = Math.max(0, index);
        return new GuideSceneWidget(() -> {
            List<String> targets = PageTargets.sceneTargets(nodeKey);
            return wanted < targets.size() ? targets.get(wanted) : null;
        });
    }

    /** The scene this widget would draw now, loaded once per target and guide-data generation. */
    private Optional<GuideScene> scene() {
        String wanted = target.get();
        if (wanted == null || wanted.isBlank()) {
            loadedTarget = null;
            loadedRevision = Long.MIN_VALUE;
            loaded = Optional.empty();
            return loaded;
        }
        long revision = ClientProgress.revision();
        if (!wanted.equals(loadedTarget) || revision != loadedRevision) {
            loadedTarget = wanted;
            loadedRevision = revision;
            loaded = PageTargets.scene(wanted);
        }
        return loaded;
    }

    /** Whether a scene is loaded under the current target. */
    public boolean isAvailable() {
        return scene().isPresent();
    }

    /**
     * Draws the scene into {@code x, y, w, h}, centred when the scene keeps a smaller frame, with the layer row under
     * a layered scene. {@code mouseX, mouseY} are screen coordinates, used for the hover tooltip and the layer buttons.
     */
    public void render(GuiGraphicsExtractor g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        this.x = x;
        this.y = y;
        this.w = Math.max(1, w);
        this.h = Math.max(1, h);
        pendingStack = ItemStack.EMPTY;
        pendingTip = null;
        buttonRects.clear();
        buttonActions.clear();
        Optional<GuideScene> loadedScene = scene();
        if (loadedScene.isEmpty() || g == null) {
            return;
        }
        GuideScene scene = loadedScene.get();
        Font font = Minecraft.getInstance().font;
        int controls = scene.hasLayers() ? GuideScene.CONTROLS : 0;
        scene.fitTo(this.h, this.h);
        int frameH = scene.frameHeight();
        int totalH = frameH + controls;
        int drawY = this.y + Math.max(0, (this.h - totalH) / 2);
        scene.renderView(g, font, this.x, drawY, this.w, partialTick, true);
        if (scene.hasLayers()) {
            drawLayerRow(g, font, scene, drawY + frameH, mouseX, mouseY);
        }
        if (mouseX >= this.x && mouseX < this.x + this.w && mouseY >= drawY && mouseY < drawY + frameH) {
            String annotation = scene.hoverAnnotation(mouseX, mouseY);
            if (annotation != null && !annotation.isEmpty()) {
                List<Component> tip = List.of(Component.literal(annotation));
                if (deferTooltips) {
                    pendingTip = tip;
                    pendingMouseX = mouseX;
                    pendingMouseY = mouseY;
                } else {
                    g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mouseX, mouseY);
                }
            } else {
                BlockState hovered = scene.pick(mouseX, mouseY);
                if (hovered != null && !hovered.isAir() && hovered.getBlock().asItem() != net.minecraft.world.item.Items.AIR) {
                    ItemStack stack = new ItemStack(hovered.getBlock().asItem());
                    if (deferTooltips) {
                        pendingStack = stack;
                        pendingMouseX = mouseX;
                        pendingMouseY = mouseY;
                    } else {
                        g.setTooltipForNextFrame(font, stack, mouseX, mouseY);
                    }
                }
            }
        }
    }

    /** Whether tooltips are held for {@link #renderTooltips} (a host drawing under a scissor) instead of drawn now. */
    public GuideSceneWidget setDeferTooltips(boolean defer) {
        this.deferTooltips = defer;
        return this;
    }

    /** Draws the tooltip the last {@link #render} held back, above the host's scissor. */
    public void renderTooltips(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (g == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int tx = pendingMouseX == 0 && pendingMouseY == 0 ? mouseX : pendingMouseX;
        int ty = pendingMouseX == 0 && pendingMouseY == 0 ? mouseY : pendingMouseY;
        if (!pendingStack.isEmpty()) {
            g.setTooltipForNextFrame(font, pendingStack, tx, ty);
        } else if (pendingTip != null && !pendingTip.isEmpty()) {
            g.setTooltipForNextFrame(font, pendingTip, java.util.Optional.empty(), tx, ty);
        }
    }

    /** The quiet row under a layered scene: minus, the layer shown, plus, and the view reset at the far end. */
    private void drawLayerRow(GuiGraphicsExtractor g, Font font, GuideScene scene, int rowY, int mouseX, int mouseY) {
        int rowH = GuideScene.CONTROLS;
        int textY = rowY + (rowH - 8) / 2;
        boolean minusDown = scene.visibleMaxY() <= scene.minY();
        boolean plusDown = scene.visibleMaxY() >= scene.maxY();
        layerButton(g, font, "−", x, rowY, 18, rowH, true, minusDown, mouseX, mouseY,
                () -> scene.setVisibleMaxY(scene.visibleMaxY() - 1));
        String label = scene.visibleMaxY() >= scene.maxY()
                ? Component.translatable("screen.kuronami_guide.page.layers_all").getString()
                : "Y: " + (scene.visibleMaxY() - scene.minY() + 1) + "/" + (scene.maxY() - scene.minY() + 1);
        int labelX = x + 22;
        g.text(font, label, labelX, textY, 0xFF9AA0A6, false);
        int plusX = labelX + font.width(label) + 4;
        layerButton(g, font, "+", plusX, rowY, 18, rowH, true, plusDown, mouseX, mouseY,
                () -> scene.setVisibleMaxY(scene.visibleMaxY() + 1));
        int resetX = x + Math.max(0, w - 18);
        layerButton(g, font, "↺", resetX, rowY, 18, rowH, true, false, mouseX, mouseY, scene::resetView);
    }

    private void layerButton(GuiGraphicsExtractor g, Font font, String glyph, int bx, int by, int bw, int bh,
                             boolean enabled, boolean dimmed, int mouseX, int mouseY, Runnable action) {
        boolean over = enabled && !dimmed && bx <= mouseX && mouseX < bx + bw
                && by <= mouseY && mouseY < by + bh;
        if (over) {
            g.fill(bx, by, bx + bw, by + bh, 0x22FFFFFF);
        }
        int color = !enabled || dimmed ? 0xFF555A63 : over ? 0xFFFFFFFF : 0xFF9AA0A6;
        int glyphW = font.width(glyph);
        g.text(font, glyph, bx + (bw - glyphW) / 2, by + (bh - 8) / 2, color, false);
        if (enabled && !dimmed) {
            buttonRects.add(new int[] {bx, by, bw, bh});
            buttonActions.add(action);
        }
    }

    /** Takes a press inside the widget: a layer button first, otherwise the start of a turn. */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
            return false;
        }
        for (int i = 0; i < buttonRects.size(); i++) {
            int[] r = buttonRects.get(i);
            if (mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
                buttonActions.get(i).run();
                return true;
            }
        }
        dragging = scene().isPresent();
        return dragging;
    }

    /** Turns the scene while the press from {@link #mouseClicked} is held. */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragging || button != 0) {
            return false;
        }
        scene().ifPresent(scene -> scene.drag(dragX, dragY));
        return true;
    }

    /** Ends the turn. */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    /** Returns the view to the angles the scene was written with and shows every layer again. */
    public void resetView() {
        scene().ifPresent(scene -> {
            scene.resetView();
            scene.showAllLayers();
        });
    }
}
