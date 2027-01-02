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
    private double pressX;
    private double pressY;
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
        boolean expandOk = expandAvailable();
        boolean showBar = options.unifiedBarShown(scene.hasLayers(), scene.hasInteractiveAnnotations(), expandOk);
        int controls = showBar ? GuideScene.CONTROLS : 0;
        // Non-mutating frame height (v4.0.0 Pillar 2): never mutates scene.shownHeight.
        int frameH = Math.max(1, this.h - controls);
        int totalH = frameH + controls;
        int drawY = this.y + Math.max(0, (this.h - totalH) / 2);
        PageTargets.syncSceneThemeAccent();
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
        boolean overCard = cardShown && SceneControlsDraw.contains(mouseX, mouseY, cardX, cardY, cardW, cardH);
        if (scene.usesAnnotationPins()) {
            scene.reconcileExternalHover(mouseX, mouseY);
            if (!overCard && !scene.isOverCaption(mouseX, mouseY)
                    && mouseX >= this.x && mouseX < this.x + this.w
                    && mouseY >= drawY && mouseY < drawY + frameH) {
                scene.updateAnnotationHover(mouseX, mouseY);
            } else {
                scene.clearAnnotationHover();
            }
        }
        int[] sceneScissor = uiScaleRatio != 1f
                ? com.kuronami.guide.client.GuideUiScale.toMcScissor(
                        this.x + 1, drawY + 1, this.x + this.w - 1, drawY + frameH - 1, uiScaleRatio)
                : null;
        scene.renderView(g, font, this.x, drawY, this.w, frameH, partialTick, true, sceneScissor);
        if (cardShown) {
            drawMaterialsCard(g, font, scene, card);
        }
        GuideScene.AnnotationCaption activeCaption = scene.usesAnnotationPins() ? scene.activeAnnotationCaption() : null;
        if (activeCaption != null) {
            drawAnnotationCaptionBar(g, font, scene, activeCaption, drawY, drawY + frameH + controls, mouseX, mouseY);
        } else {
            scene.clearCaptionBounds();
            if (showBar) {
                drawLayerRow(g, font, scene, drawY + frameH, expandOk, mouseX, mouseY);
            } else {
                scene.setExternalAnnotationHover(-1);
            }
        }
        if (!overCard && !overCornerChip && !scene.isOverCaption(mouseX, mouseY) && options.tooltip()
                && mouseX >= this.x && mouseX < this.x + this.w && mouseY >= drawY && mouseY < drawY + frameH) {
            if (scene.usesAnnotationPins()) {
                if (activeCaption == null) {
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
            } else {
                List<Component> annTip = scene.hoverAnnotationLines(mouseX, mouseY);
                if (!annTip.isEmpty()) {
                    if (deferTooltips) {
                        pendingTip = annTip;
                        pendingMouseX = mouseX;
                        pendingMouseY = mouseY;
                    } else {
                        g.setTooltipForNextFrame(font, annTip, java.util.Optional.empty(), mouseX, mouseY);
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

    /**
     * Calm opaque 1px-bordered single-row caption bar occupying strictly the {@link GuideScene#CONTROLS} toolbar slot
     * (zero upward intrusion over the 3D stage; full multi-line annotation text appears in tooltip on bar hover).
     */
    private void drawAnnotationCaptionBar(GuiGraphicsExtractor g, Font font, GuideScene scene,
                                          GuideScene.AnnotationCaption caption, int frameTop, int barBottom,
                                          int mouseX, int mouseY) {
        int cardH = GuideScene.CONTROLS;
        int cardY = Math.max(frameTop, barBottom - cardH);
        int padX = 4;
        int badgeSz = 11;
        int closeReserve = caption.pinned() ? 14 : 0;
        int textX = x + padX + badgeSz + 4;
        int textRoom = Math.max(16, x + w - padX - closeReserve - textX);

        String titleStr = caption.label() == null ? "" : caption.label().strip();
        String bodyStr = caption.text() == null ? "" : caption.text().strip().replaceAll("\\s*\\r?\\n\\s*", " ");

        scene.setCaptionBounds(x, cardY, w, cardH);
        g.fill(x, cardY, x + w, cardY + cardH, SceneControlsDraw.panelFill());
        SceneControlsDraw.hairlineFrame(g, x, cardY, w, cardH);

        int bx = x + padX;
        int by = cardY + (cardH - badgeSz) / 2;
        int accent = 0xFF000000 | (caption.color() & 0xFFFFFF);
        g.fill(bx + 1, by, bx + badgeSz - 1, by + badgeSz, accent);
        g.fill(bx, by + 1, bx + badgeSz, by + badgeSz - 1, accent);
        String num = String.valueOf(caption.number());
        int nw = font.width(num);
        int numCol = (((accent >> 16) & 0xFF) * 0.2126 + ((accent >> 8) & 0xFF) * 0.7152
                + (accent & 0xFF) * 0.0722) / 255.0 > 0.42 ? 0xFF1A1410 : 0xFFFFFFFF;
        g.text(font, num, bx + (badgeSz - nw + 1) / 2, by + 2, numCol, false);

        int ty = cardY + (cardH - 8) / 2;
        boolean truncated = false;
        if (!titleStr.isEmpty()) {
            String boldTitle = "§l" + titleStr;
            int tw = font.width(boldTitle);
            if (tw >= textRoom || bodyStr.isEmpty()) {
                String fit = font.plainSubstrByWidth(titleStr, Math.max(8, textRoom - (tw > textRoom ? 6 : 0)));
                if (fit.length() < titleStr.length()) {
                    fit = fit + "…";
                    truncated = true;
                }
                g.text(font, "§l" + fit, textX, ty, SceneControlsDraw.plainText(), false);
                if (!bodyStr.isEmpty()) {
                    truncated = true;
                }
            } else {
                g.text(font, boldTitle, textX, ty, SceneControlsDraw.plainText(), false);
                int bodyX = textX + tw + 4;
                int bodyRoom = Math.max(0, x + w - padX - closeReserve - bodyX);
                if (bodyRoom >= 12) {
                    String sepBody = "— " + bodyStr;
                    String fit = font.plainSubstrByWidth(sepBody, bodyRoom);
                    if (fit.length() < sepBody.length()) {
                        fit = font.plainSubstrByWidth(sepBody, Math.max(6, bodyRoom - 6)) + "…";
                        truncated = true;
                    }
                    g.text(font, fit, bodyX, ty, SceneControlsDraw.mutedText(), false);
                } else {
                    truncated = true;
                }
            }
        } else if (!bodyStr.isEmpty()) {
            String fit = font.plainSubstrByWidth(bodyStr, textRoom);
            if (fit.length() < bodyStr.length()) {
                fit = font.plainSubstrByWidth(bodyStr, Math.max(6, textRoom - 6)) + "…";
                truncated = true;
            }
            g.text(font, fit, textX, ty, SceneControlsDraw.mutedText(), false);
        }

        boolean overClose = false;
        if (caption.pinned()) {
            int cx = x + w - 14;
            int cy = cardY + (cardH - 12) / 2;
            overClose = mouseX >= cx && mouseX < cx + 12 && mouseY >= cy && mouseY < cy + 12;
            SceneControlsDraw.chipFrame(g, cx, cy, 12, 12, SceneControlsDraw.chipFill(false, overClose));
            SceneControlsDraw.iconChip(g, cx, cy, 12, "cross", SceneControlsDraw.chipText(false, overClose, false));
            buttonRects.add(new int[] {cx, cy, 12, 12});
            buttonActions.add(scene::clearPinnedAnnotation);
        }
        // Consume clicks on the caption bar body so they never pass through to the 3D scene behind/above.
        buttonRects.add(new int[] {x, cardY, w, cardH});
        buttonActions.add(() -> {});

        boolean overBar = mouseX >= x && mouseX < x + w && mouseY >= cardY && mouseY < cardY + cardH;
        if (overBar && !overClose && (truncated || (caption.text() != null && caption.text().contains("\n")))) {
            List<Component> tip = new ArrayList<>();
            if (!titleStr.isEmpty()) {
                tip.add(Component.literal(titleStr).withStyle(net.minecraft.ChatFormatting.BOLD));
            }
            if (caption.text() != null && !caption.text().isBlank()) {
                for (String para : caption.text().split("\\r?\\n")) {
                    if (!para.isBlank()) {
                        tip.add(Component.literal(para.strip()).withStyle(net.minecraft.ChatFormatting.GRAY));
                    }
                }
            }
            if (!tip.isEmpty()) {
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

    /** Unified single-row control bar under the 3D scene (layers, annotation pips, materials, reset, expand). */
    private void drawLayerRow(GuiGraphicsExtractor g, Font font, GuideScene scene, int rowY, boolean expandOk,
                              int mouseX, int mouseY) {
        SceneOptions options = resolvedOptions();
        int rowH = GuideScene.CONTROLS;
        int textY = rowY + (rowH - 8) / 2;
        int gap = 3;
        int btnW = Math.min(16, Math.max(0, w));
        boolean layered = scene.hasLayers() && options.layers();
        int totalLayers = scene.maxY() - scene.minY() + 1;
        boolean allCumulative = layered && !scene.singleLayer() && scene.visibleMaxY() >= scene.maxY();
        String label = "";
        int labelW = 0;
        if (layered) {
            label = allCumulative
                    ? Component.translatable("screen.kuronami_guide.page.layers_all").getString()
                    : "Y:" + (scene.visibleMaxY() - scene.minY() + 1) + "/" + totalLayers;
            labelW = font.width(label);
        }
        String mode = layered ? Component.translatable(scene.singleLayer()
                ? "screen.kuronami_guide.page.scene_single"
                : "screen.kuronami_guide.page.scene_stack").getString() : "";
        int modeW = layered ? font.width(mode) + 8 : 0;
        String blocks = Component.translatable("screen.kuronami_guide.page.scene_blocks").getString();
        int blocksW = font.width(blocks) + 8;

        boolean showLabel = layered;
        boolean showPlus = layered;
        boolean showMode = layered;
        boolean showBlocks = options.materials();
        boolean showReset = options.reset();
        boolean showExpand = options.expand() && expandOk;
        String shortLabel = allCumulative ? "Y:" + totalLayers + "/" + totalLayers : label;
        int shortLabelW = font.width(shortLabel);
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showMode) {
            showMode = false;
        }
        if (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && allCumulative && shortLabelW < labelW) {
            label = shortLabel;
            labelW = shortLabelW;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showBlocks) {
            showBlocks = false;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showReset) {
            showReset = false;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showLabel) {
            showLabel = false;
        }
        while (rowWidth(layered, btnW, showLabel, labelW, showPlus, showMode, modeW, showBlocks, blocksW,
                showReset, showExpand, gap) > w && showPlus) {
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
        if (showExpand) {
            rightCursor -= btnW;
            int ex = rightCursor;
            boolean over = ex <= mouseX && mouseX < ex + btnW && rowY <= mouseY && mouseY < rowY + rowH;
            SceneControlsDraw.chipFrame(g, ex, rowY, btnW, rowH, SceneControlsDraw.chipFill(false, over));
            SceneControlsDraw.iconChip(g, ex, rowY, btnW, "plus", SceneControlsDraw.chipText(false, over, false));
            if (over) {
                List<Component> tip = List.of(Component.translatable("screen.kuronami_guide.page.scene_expand"));
                if (deferTooltips) {
                    pendingTip = tip;
                    pendingMouseX = mouseX;
                    pendingMouseY = mouseY;
                } else {
                    g.setTooltipForNextFrame(font, tip, java.util.Optional.empty(), mouseX, mouseY);
                }
            }
            buttonRects.add(new int[] {ex, rowY, btnW, rowH});
            buttonActions.add(() -> openExpanded(scene));
        }
        if (showReset) {
            if (showExpand) {
                rightCursor -= gap;
            }
            rightCursor -= btnW;
            int rx = rightCursor;
            boolean over = rx <= mouseX && mouseX < rx + btnW && rowY <= mouseY && mouseY < rowY + rowH;
            SceneControlsDraw.chipFrame(g, rx, rowY, btnW, rowH, SceneControlsDraw.chipFill(false, over));
            SceneControlsDraw.iconChip(g, rx, rowY, btnW, "scene_replay",
                    SceneControlsDraw.chipText(false, over, false));
            buttonRects.add(new int[] {rx, rowY, btnW, rowH});
            buttonActions.add(scene::resetView);
        }
        if (showBlocks) {
            if (showExpand || showReset) {
                rightCursor -= gap;
            }
            rightCursor -= blocksW;
            textChip(g, font, blocks, rightCursor, rowY, blocksW, rowH,
                    scene.materialsVisible(), mouseX, mouseY, scene::toggleMaterialsVisible);
        }

        int extHover = -1;
        int extX = 0, extY = 0, extW = 0, extH = 0;
        if (scene.usesAnnotationPins()) {
            List<com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin> pins = scene.placedAnnotationPins();
            int freeLeft = layered ? cursor + gap + 2 : x;
            int freeRight = rightCursor - gap - 2;
            int freeW = freeRight - freeLeft;
            if (!pins.isEmpty() && freeW >= 14) {
                int pipSz = 13;
                int pipGap = 2;
                int maxPips = Math.min(pins.size(), (freeW + pipGap) / (pipSz + pipGap));
                if (maxPips > 0) {
                    int pipsW = maxPips * pipSz + (maxPips - 1) * pipGap;
                    int px = freeLeft + Math.max(0, (freeW - pipsW) / 2);
                    int py = rowY + (rowH - pipSz) / 2;
                    for (int i = 0; i < maxPips; i++) {
                        com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin pin = pins.get(i);
                        boolean overPip = px <= mouseX && mouseX < px + pipSz && py <= mouseY && mouseY < py + pipSz;
                        if (overPip) {
                            extHover = pin.index();
                            extX = px;
                            extY = py;
                            extW = pipSz;
                            extH = pipSz;
                        }
                        SceneControlsDraw.chipFrame(g, px, py, pipSz, pipSz, SceneControlsDraw.chipFill(false, overPip));
                        String num = String.valueOf(pin.number());
                        int nw = font.width(num);
                        g.text(font, num, px + (pipSz - nw + 1) / 2, py + 3,
                                SceneControlsDraw.chipText(false, overPip, false), false);
                        int idx = pin.index();
                        buttonRects.add(new int[] {px, py, pipSz, pipSz});
                        buttonActions.add(() -> scene.togglePinnedAnnotation(idx));
                        px += pipSz + pipGap;
                    }
                }
            }
        }
        scene.setExternalAnnotationHover(extHover, extX, extY, extW, extH);
    }

    /** The row's full width with the given pieces shown, gaps included. */
    private static int rowWidth(boolean layered, int btnW, boolean showLabel, int labelW, boolean showPlus,
                                boolean showMode, int modeW, boolean showBlocks, int blocksW, boolean showReset,
                                boolean showExpand, int gap) {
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
        int rightCount = (showBlocks ? 1 : 0) + (showReset ? 1 : 0) + (showExpand ? 1 : 0);
        int rightW = (showBlocks ? blocksW : 0) + (showReset ? btnW : 0) + (showExpand ? btnW : 0)
                + Math.max(0, rightCount - 1) * gap;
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
        if (current != null && current.isOverCaption((int) mouseX, (int) mouseY)) {
            return true;
        }
        dragging = current != null;
        if (dragging) {
            pressX = mouseX;
            pressY = mouseY;
        }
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

    /** Ends the turn (or toggles a clicked annotation pin when the pointer moved less than 4px). */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean was = dragging;
        dragging = false;
        if (was && button == 0 && Math.hypot(mouseX - pressX, mouseY - pressY) < 4) {
            scene().ifPresent(sc -> {
                if (sc.usesAnnotationPins()) {
                    int hitAnn = sc.hitAnnotationAt((int) mouseX, (int) mouseY);
                    if (hitAnn >= 0) {
                        sc.togglePinnedAnnotation(hitAnn);
                    } else if (sc.pinnedAnnotationIndex() >= 0) {
                        sc.clearPinnedAnnotation();
                    }
                }
            });
        }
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
