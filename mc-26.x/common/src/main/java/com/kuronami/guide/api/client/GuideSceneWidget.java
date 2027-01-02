package com.kuronami.guide.api.client;

import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.GuiCompat;
import com.kuronami.guide.client.PageTargets;
import com.kuronami.guide.client.SceneControlsDraw;
import com.kuronami.guide.scene.GuideScene;
import com.kuronami.guide.scene.SceneOptions;
import com.kuronami.guide.scene.SceneSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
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
    private float uiScaleRatio = 1f;
    private List<Component> pendingTip;
    private int pendingMouseX;
    private int pendingMouseY;
    /** The materials card drawn by the last {@link #render}: while the pointer is over it, the 3D blocks behind
     *  it stay unhovered. Reset at the top of every render. */
    private int cardX;
    private int cardY;
    private int cardW;
    private int cardH;
    private boolean cardShown;
    private final List<int[]> buttonRects = new ArrayList<>();
    private final List<Runnable> buttonActions = new ArrayList<>();
    private @Nullable Boolean bookControls;
    private @Nullable Boolean bookMaterials;
    private @Nullable Boolean bookLayers;
    private @Nullable Boolean bookReset;
    private @Nullable Boolean bookTooltip;
    private @Nullable Boolean bookRotate;
    private @Nullable Boolean bookExpand;
    /** The host's own full-screen opener, replacing the built-in viewer when set. */
    private @Nullable Runnable expandHandler;
    /** Whether the pointer sat over a corner chip in the last render: the 3D hover behind it rests. */
    private boolean overCornerChip;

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
     * Sets the host book's scene switches (its {@code features.scene_*} values); {@code null} leaves that switch to
     * the scene file or the default. The scene file's own written value still wins over these.
     */
    public GuideSceneWidget setBookSceneSwitches(@Nullable Boolean controls, @Nullable Boolean materials,
                                                 @Nullable Boolean layers, @Nullable Boolean reset,
                                                 @Nullable Boolean tooltip, @Nullable Boolean rotate,
                                                 @Nullable Boolean expand) {
        this.bookControls = controls;
        this.bookMaterials = materials;
        this.bookLayers = layers;
        this.bookReset = reset;
        this.bookTooltip = tooltip;
        this.bookRotate = rotate;
        this.bookExpand = expand;
        return this;
    }

    /**
     * Replaces the built-in full-screen viewer with the host's own opener: the {@code Runnable} runs instead
     * of opening the scene full-screen. With a handler, the corner chip stays available even inside a
     * container screen, where the built-in viewer would fight the container's own slots; without one, the
     * chip hides there. {@code null} restores the built-in viewer.
     */
    public GuideSceneWidget setExpandHandler(@Nullable Runnable handler) {
        this.expandHandler = handler;
        return this;
    }

    /** Whether the corner expand chip may show: a host handler always may; the built-in viewer never inside a container. */
    private boolean expandAvailable() {
        if (expandHandler != null) {
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        return mc == null || !(GuiCompat.screen(mc) instanceof AbstractContainerScreen<?>);
    }

    /** The switches in force: the scene file's written value, else the host book's, else the default. */
    private SceneOptions resolvedOptions() {
        GuideScene current = scene().orElse(null);
        SceneSpec spec = current == null ? null : current.spec();
        return new SceneOptions(
                pick(spec != null ? spec.controls() : null, bookControls, true),
                pick(spec != null ? spec.materials() : null, bookMaterials, false),
                pick(spec != null ? spec.layers() : null, bookLayers, true),
                pick(spec != null ? spec.reset() : null, bookReset, true),
                pick(spec != null ? spec.tooltip() : null, bookTooltip, true),
                pick(spec != null ? spec.rotate() : null, bookRotate, true),
                pick(spec != null ? spec.expand() : null, bookExpand, true));
    }

    private static boolean pick(@Nullable Boolean sceneValue, @Nullable Boolean bookValue, boolean fallback) {
        if (sceneValue != null) {
            return sceneValue;
        }
        return bookValue != null ? bookValue : fallback;
    }

    private void openExpanded(GuideScene scene) {
        SceneOptions options = resolvedOptions();
        if (!options.expand()) {
            return;
        }
        if (expandHandler != null) {
            expandHandler.run();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || GuiCompat.screen(mc) instanceof AbstractContainerScreen<?>) {
            return;
        }
        if (GuiCompat.screen(mc) instanceof ExpandedSceneParent parent) {
            parent.markOpeningExpandedScene();
        }
        com.kuronami.guide.client.PendingToasts.suspendOnce();
        String heading = scene.spec() == null || scene.spec().title() == null ? "" : scene.spec().title();
        GuiCompat.setScreen(mc,
                new com.kuronami.guide.client.GuideSceneScreen(GuiCompat.screen(mc), scene, options, heading));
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
        pendingTip = null;
        cardShown = false;
        overCornerChip = false;
        buttonRects.clear();
        buttonActions.clear();
        Optional<GuideScene> loadedScene = scene();
        if (loadedScene.isEmpty() || g == null) {
            return;
        }
        GuideScene scene = loadedScene.get();
        SceneOptions options = resolvedOptions();
        Font font = Minecraft.getInstance().font;
        int controls = options.controlsRowShown(scene.hasLayers()) ? GuideScene.CONTROLS : 0;
        scene.fitTo(this.h, this.h, controls > 0);
        int frameH = scene.frameHeight();
        int totalH = frameH + controls;
        int drawY = this.y + Math.max(0, (this.h - totalH) / 2);
        PageTargets.syncSceneThemeAccent();
        int[] sceneScissor = uiScaleRatio != 1f
                ? com.kuronami.guide.client.GuideUiScale.toMcScissor(
                        this.x + 1, drawY + 1, this.x + this.w - 1, drawY + frameH - 1, uiScaleRatio)
                : null;
        scene.renderView(g, font, this.x, drawY, this.w, partialTick, true, sceneScissor);
        SceneControlsDraw.MaterialsLayout card = null;
        if (options.materials() && scene.materialsVisible()) {
            card = SceneControlsDraw.materialsLayout(scene.blockCounts().size(), this.x, drawY, this.w, frameH);
            if (card.fits() && card.show() + card.extra() > 0) {
                cardX = card.cardX();
                cardY = card.cardY();
                cardW = card.cardW();
                cardH = card.cardH();
                cardShown = true;
            }
        }
        if (cardShown) {
            drawMaterialsCard(g, font, scene, card);
        }
        drawCornerChips(g, font, scene, options, drawY, mouseX, mouseY);
        if (options.controlsRowShown(scene.hasLayers())) {
            drawLayerRow(g, font, scene, drawY + frameH, mouseX, mouseY);
        }
        boolean overCard = cardShown && SceneControlsDraw.contains(mouseX, mouseY, cardX, cardY, cardW, cardH);
        if (!overCard && !overCornerChip && options.tooltip()
                && mouseX >= this.x && mouseX < this.x + this.w && mouseY >= drawY && mouseY < drawY + frameH) {
            List<Component> annTip = scene.hoverAnnotationLines(mouseX, mouseY);
            if (!annTip.isEmpty()) {
                List<Component> tip = annTip;
                if (deferTooltips) {
                    pendingTip = tip;
                    pendingMouseX = mouseX;
                    pendingMouseY = mouseY;
                } else {
                    g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mouseX, mouseY);
                }
            } else {
                BlockState hovered = scene.pick(mouseX, mouseY);
                if (hovered != null && !hovered.isAir()) {
                    List<Component> tip = sceneHoverTip(scene, hovered, options.materials());
                    if (deferTooltips) {
                        pendingTip = tip;
                        pendingMouseX = mouseX;
                        pendingMouseY = mouseY;
                    } else {
                        g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mouseX, mouseY);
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

    /** Sets the host screen's active {@code GuideUiScale} ratio so internal 3D scissor stays aligned. */
    public GuideSceneWidget setUiScaleRatio(float ratio) {
        this.uiScaleRatio = (Float.isFinite(ratio) && ratio > 0f) ? ratio : 1f;
        return this;
    }

    /** Draws the tooltip the last {@link #render} held back, above the host's scissor. */
    public void renderTooltips(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (g == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int tx = uiScaleRatio != 1f ? mouseX : (pendingMouseX == 0 && pendingMouseY == 0 ? mouseX : pendingMouseX);
        int ty = uiScaleRatio != 1f ? mouseY : (pendingMouseX == 0 && pendingMouseY == 0 ? mouseY : pendingMouseY);
        if (pendingTip != null && !pendingTip.isEmpty()) {
            g.setTooltipForNextFrame(font, pendingTip, java.util.Optional.empty(), tx, ty);
        }
    }

    /** Corner chips over the frame: the expand opener, and the reset when the control row has no room for it. */
    private void drawCornerChips(GuiGraphicsExtractor g, Font font, GuideScene scene, SceneOptions options, int drawY,
                                 int mouseX, int mouseY) {
        int chip = 18;
        int cx = x + w - chip - 4;
        int cy = drawY + 4;
        if (options.expand() && expandAvailable()) {
            boolean over = mouseX >= cx && mouseX < cx + chip && mouseY >= cy && mouseY < cy + chip;
            iconChipButton(g, cx, cy, chip, "plus", mouseX, mouseY, () -> openExpanded(scene));
            if (over) {
                List<Component> tip = List.of(
                        Component.translatable("screen.kuronami_guide.page.scene_expand"));
                if (deferTooltips) {
                    pendingTip = tip;
                    pendingMouseX = mouseX;
                    pendingMouseY = mouseY;
                } else {
                    g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mouseX, mouseY);
                }
            }
            cy += chip + 4;
        }
        if (options.resetEscapesToCorner(scene.hasLayers())) {
            iconChipButton(g, cx, cy, chip, "scene_replay", mouseX, mouseY, scene::resetView);
        }
    }

    /** One corner icon chip: the shared chip frame with a tile icon centred in it, pressable like the text chips. */
    private void iconChipButton(GuiGraphicsExtractor g, int bx, int by, int size, String icon, int mouseX, int mouseY,
                                Runnable action) {
        boolean over = bx <= mouseX && mouseX < bx + size && by <= mouseY && mouseY < by + size;
        SceneControlsDraw.chipFrame(g, bx, by, size, size, SceneControlsDraw.chipFill(false, over));
        SceneControlsDraw.iconChip(g, bx, by, size, icon, SceneControlsDraw.chipText(false, over, false));
        if (over) {
            overCornerChip = true;
        }
        buttonRects.add(new int[] {bx, by, size, size});
        buttonActions.add(action);
    }

    /** The quiet row under a scene: minus, the layer shown, plus and the single/cumulative switch for a layered
     *  scene, and at the far end the materials toggle and the view reset. The two groups never overlap: as the
     *  width runs out the mode chip goes first, then the all-layers words shorten to {@code Y: N/N}, then the
     *  materials chip, the reset and last the layer words. */
    private void drawLayerRow(GuiGraphicsExtractor g, Font font, GuideScene scene, int rowY, int mouseX, int mouseY) {
        SceneOptions options = resolvedOptions();
        int rowH = GuideScene.CONTROLS;
        int textY = rowY + (rowH - 8) / 2;
        int gap = 4;
        int btnW = Math.min(18, Math.max(0, w));
        boolean layered = scene.hasLayers() && options.layers();
        int totalLayers = scene.maxY() - scene.minY() + 1;
        boolean allCumulative = layered && !scene.singleLayer() && scene.visibleMaxY() >= scene.maxY();
        String label = "";
        int labelW = 0;
        if (layered) {
            label = allCumulative
                    ? Component.translatable("screen.kuronami_guide.page.layers_all").getString()
                    : "Y: " + (scene.visibleMaxY() - scene.minY() + 1) + "/" + totalLayers;
            labelW = font.width(label);
        }
        String mode = layered ? Component.translatable(scene.singleLayer()
                ? "screen.kuronami_guide.page.scene_single"
                : "screen.kuronami_guide.page.scene_stack").getString() : "";
        int modeW = layered ? font.width(mode) + 10 : 0;
        String blocks = Component.translatable("screen.kuronami_guide.page.scene_blocks").getString();
        int blocksW = font.width(blocks) + 10;

        boolean showLabel = layered;
        boolean showPlus = layered;
        boolean showMode = layered;
        boolean showBlocks = options.materials();
        boolean showReset = options.reset();
        String shortLabel = allCumulative ? "Y: " + totalLayers + "/" + totalLayers : label;
        int shortLabelW = font.width(shortLabel);
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, gap) > w && showMode) {
            showMode = false;
        }
        if (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, gap) > w && allCumulative && shortLabelW < labelW) {
            label = shortLabel;
            labelW = shortLabelW;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, gap) > w && showBlocks) {
            showBlocks = false;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, gap) > w && showReset) {
            showReset = false;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, gap) > w && showLabel) {
            showLabel = false;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, gap) > w && showPlus) {
            showPlus = false;
        }

        int cursor = x;
        if (layered) {
            boolean minusDown = scene.visibleMaxY() <= scene.minY();
            boolean plusDown = scene.visibleMaxY() >= scene.maxY();
            layerButton(g, font, "−", cursor, rowY, btnW, rowH, true, minusDown, mouseX, mouseY,
                    () -> scene.setVisibleMaxY(scene.visibleMaxY() - 1));
            cursor += btnW;
            if (showLabel) {
                cursor += gap;
                g.text(font, label, cursor, textY, SceneControlsDraw.mutedText(), false);
                cursor += labelW;
            }
            if (showPlus) {
                cursor += gap;
                layerButton(g, font, "+", cursor, rowY, btnW, rowH, true, plusDown, mouseX, mouseY,
                        () -> scene.setVisibleMaxY(scene.visibleMaxY() + 1));
                cursor += btnW;
            }
            if (showMode) {
                cursor += gap;
                textChip(g, font, mode, cursor, rowY, modeW, rowH, scene.singleLayer(), mouseX, mouseY, () -> {
                    if (!scene.singleLayer()) {
                        scene.setSingleLayer(true);
                        scene.setVisibleMaxY(scene.minY());
                    } else {
                        scene.toggleSingleLayer();
                    }
                });
                cursor += modeW;
            }
        }
        int rightCursor = x + w;
        if (showReset) {
            rightCursor -= btnW;
            layerButton(g, font, "↺", rightCursor, rowY, btnW, rowH, true, false, mouseX, mouseY, scene::resetView);
        }
        if (showBlocks) {
            if (showReset) {
                rightCursor -= gap;
            }
            rightCursor -= blocksW;
            textChip(g, font, blocks, rightCursor, rowY, blocksW, rowH,
                    scene.materialsVisible(), mouseX, mouseY, scene::toggleMaterialsVisible);
        }
    }

    /** The row's full width with the given pieces shown, gaps included. */
    private static int rowWidth(boolean layered, int btnW, boolean showLabel, int labelW, boolean showPlus,
                                boolean showMode, int modeW, boolean showBlocks, int blocksW, boolean showReset,
                                int gap) {
        int leftW = 0;
        if (layered) {
            leftW = btnW;
            if (showLabel) {
                leftW += gap + labelW;
            }
            if (showPlus) {
                leftW += gap + btnW;
            }
            if (showMode) {
                leftW += gap + modeW;
            }
        }
        int rightW = (showReset ? btnW : 0) + (showBlocks ? blocksW + (showReset ? gap : 0) : 0);
        return leftW + rightW + (leftW > 0 && rightW > 0 ? gap : 0);
    }

    /** A labelled chip in the scene row, on the same chip fill and hairline as the page screen's row. */
    private void textChip(GuiGraphicsExtractor g, Font font, String label, int bx, int by, int bw, int bh,
                          boolean active, int mouseX, int mouseY, Runnable action) {
        boolean over = bx <= mouseX && mouseX < bx + bw && by <= mouseY && mouseY < by + bh;
        SceneControlsDraw.chipFrame(g, bx, by, bw, bh, SceneControlsDraw.chipFill(active, over));
        int color = SceneControlsDraw.chipText(active, over, false);
        g.text(font, label, bx + (bw - font.width(label)) / 2, by + (bh - 8) / 2, color, false);
        if (bw > 0) {
            buttonRects.add(new int[] {bx, by, bw, bh});
            buttonActions.add(action);
        }
    }

    /** A scene block's clean tooltip: its name and how many of it this scene shows. */
    private static List<Component> sceneHoverTip(GuideScene scene, BlockState state) {
        return sceneHoverTip(scene, state, true);
    }

    private static List<Component> sceneHoverTip(GuideScene scene, BlockState state, boolean withCount) {
        List<Component> tip = new ArrayList<>();
        tip.add(state.getBlock().getName());
        int count = withCount ? scene.countOf(state.getBlock()) : 0;
        if (count > 0) {
            tip.add(Component.literal("×" + count));
        }
        return tip;
    }

    /** The materials card over the frame's foot, at the layout {@link #render} worked out; a press on it closes it. */
    private void drawMaterialsCard(GuiGraphicsExtractor g, Font font, GuideScene scene,
                                   SceneControlsDraw.MaterialsLayout layout) {
        List<GuideScene.BlockCount> counts = scene.blockCounts();
        int cols = layout.cols();
        int pad = SceneControlsDraw.CARD_PAD;
        int rowH = SceneControlsDraw.CARD_ROW_H;
        int cardX = layout.cardX();
        int cardY = layout.cardY();
        int cardW = layout.cardW();
        int cardH = layout.cardH();
        int cellW = layout.cellW();
        g.fill(cardX, cardY, cardX + cardW, cardY + cardH, SceneControlsDraw.panelFill());
        SceneControlsDraw.hairlineFrame(g, cardX, cardY, cardW, cardH);
        for (int i = 0; i < layout.show() && i < counts.size(); i++) {
            GuideScene.BlockCount entry = counts.get(i);
            int cx = cardX + pad + (i % cols) * cellW;
            int cy = cardY + pad + (i / cols) * rowH;
            if (!entry.stack().isEmpty()) {
                g.pose().pushMatrix();
                g.pose().translate(cx, cy);
                g.pose().scale(0.75f, 0.75f);
                g.item(entry.stack(), 0, 0);
                g.pose().popMatrix();
            }
            String countText = "×" + entry.count();
            int countColor = SceneControlsDraw.heldCount(entry.stack()) >= entry.count()
                    ? SceneControlsDraw.heldText() : SceneControlsDraw.mutedText();
            int nameRoom = cellW - 16 - font.width(countText) - 4;
            String name = font.plainSubstrByWidth(entry.block().getName().getString(), Math.max(10, nameRoom));
            g.text(font, name, cx + 15, cy + 2, SceneControlsDraw.plainText(), false);
            g.text(font, countText, cx + cellW - font.width(countText) - 2, cy + 2, countColor, false);
        }
        if (layout.extraRow() && layout.extra() > 0) {
            g.text(font, "+" + layout.extra(), cardX + pad,
                    cardY + pad + (layout.rows() - 1) * rowH + 2, SceneControlsDraw.mutedText(), false);
        }
        buttonRects.add(new int[] {cardX, cardY, cardW, cardH});
        buttonActions.add(() -> scene.setMaterialsVisible(false));
    }

    private void layerButton(GuiGraphicsExtractor g, Font font, String glyph, int bx, int by, int bw, int bh,
                             boolean enabled, boolean dimmed, int mouseX, int mouseY, Runnable action) {
        boolean over = enabled && !dimmed && bx <= mouseX && mouseX < bx + bw
                && by <= mouseY && mouseY < by + bh;
        SceneControlsDraw.chipFrame(g, bx, by, bw, bh, over
                ? SceneControlsDraw.chipFill(false, true) : SceneControlsDraw.chipFill(false, false));
        int color = SceneControlsDraw.chipText(false, over, !enabled || dimmed);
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
        GuideScene current = scene().orElse(null);
        dragging = current != null;
        return dragging;
    }

    /** Turns the scene while the press from {@link #mouseClicked} is held. */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragging || button != 0) {
            return false;
        }
        if (resolvedOptions().rotate()) {
            scene().ifPresent(scene -> scene.drag(dragX, dragY));
        }
        return true;
    }

    /** Zooms with Ctrl+wheel over the widget; a plain wheel is the host's to scroll with. */
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaY) {
        if (!GuiCompat.controlDown() || mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
            return false;
        }
        GuideScene current = scene().orElse(null);
        if (current == null) {
            return false;
        }
        SceneOptions options = resolvedOptions();
        if (!options.rotate() && !options.controls()) {
            return false;
        }
        current.zoomBy(-deltaY);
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
