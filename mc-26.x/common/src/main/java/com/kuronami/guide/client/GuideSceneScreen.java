package com.kuronami.guide.client;

import com.kuronami.guide.scene.GuideScene;
import com.kuronami.guide.scene.SceneOptions;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The full-screen scene viewer opened from a page scene's expand button: the scene drawn
 * large over the blurred, darkened page, with the layer stepper, zoom, materials and reset in a bar at the
 * foot. Dragging turns it, the wheel zooms, and {@code R}/{@code U} look the block under the pointer up in
 * the recipe viewer, exactly as on the page. Esc or the back chip returns to the page that opened it.
 * The screen keeps the parent's pause setting and its book's palette, and closing it puts the scene's zoom
 * back where it was when it opened (the layer, the single-layer choice and the turn stay as left).
 */
public final class GuideSceneScreen extends GuideScreen {

    private static final int HEADER_H = 28;
    private static final int FOOTER_H = 34;
    private static final int CHIP_H = 18;

    private record Click(int x, int y, int w, int h, Runnable action) {
    }

    private final Screen parent;
    private final GuideScene scene;
    private final SceneOptions options;
    private final String heading;
    private final ClientModel.BookMeta bookMeta;
    private final float zoomOnOpen;
    private final List<Click> clicks = new ArrayList<>();
    /** The materials card drawn by the last render; the blocks behind it stay unhovered while it is up. */
    private int cardX;
    private int cardY;
    private int cardW;
    private int cardH;
    private boolean cardShown;

    private boolean dragging;
    private double pressX;
    private double pressY;
    private int viewX;
    private int viewY;
    private int viewW;
    private int viewH;
    private int lastMouseX;
    private int lastMouseY;
    private List<Component> hoverTip;
    private ItemStack hoverStack = ItemStack.EMPTY;

    public GuideSceneScreen(@Nullable Screen parent, GuideScene scene, SceneOptions options, String heading) {
        this(parent, scene, options, heading, null);
    }

    /**
     * A viewer for one book's scene: {@code bookMeta} keeps the book's palette on this screen, so the
     * full-screen chrome matches the page it sprang from.
     */
    public GuideSceneScreen(@Nullable Screen parent, GuideScene scene, SceneOptions options, String heading,
                            @Nullable ClientModel.BookMeta bookMeta) {
        super(Component.translatable("screen.kuronami_guide.page.scene_expand"));
        this.parent = parent;
        this.scene = scene;
        this.options = options == null ? SceneOptions.DEFAULT : options;
        this.heading = heading == null ? "" : heading;
        this.bookMeta = bookMeta;
        this.zoomOnOpen = scene == null ? 1.0f : scene.zoom();
    }

    @Override
    protected void init() {
        PendingToasts.clearSuspend();
        clicks.clear();
        if (bookMeta != null) {
            Ui.applyBookLook(bookMeta);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }

    @Override
    public void renderScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        hoverTip = null;
        hoverStack = ItemStack.EMPTY;
        clicks.clear();
        renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(0, 0, width, height, Ui.GROUND_SCRIM);

        int areaY = HEADER_H;
        // Reserve a dedicated caption lane below the 3D stage whenever numbered pins are active (zero 3D overlap/jump).
        int captionLane = (scene.usesAnnotationPins() && scene.hasInteractiveAnnotations()) ? 34 : 0;
        int areaH = Math.max(48, height - HEADER_H - FOOTER_H - captionLane);
        viewW = Math.max(1, width * 86 / 100);
        viewH = Math.max(1, areaH * 94 / 100);
        viewX = (width - viewW) / 2;
        viewY = areaY + (areaH - viewH) / 2;

        // Pre-update pin/box hover before 3D render for zero-lag single-box highlight
        GuideScene.setThemeStyle(Ui.ACCENT, false);
        boolean overCard = cardShown && mouseX >= cardX && mouseX < cardX + cardW
                && mouseY >= cardY && mouseY < cardY + cardH;
        if (scene.usesAnnotationPins()) {
            if (!overCard && !scene.isOverCaption(mouseX, mouseY) && inView(mouseX, mouseY)) {
                scene.updateAnnotationHover(mouseX, mouseY);
            } else {
                scene.clearAnnotationHover();
            }
        }

        g.enableScissor(viewX, HEADER_H, viewX + viewW, HEADER_H + areaH);
        try {
            scene.renderFullscreen(g, font, viewX, viewY, viewW, viewH, partialTick);
        } finally {
            g.disableScissor();
        }

        cardShown = false;
        drawMaterialsCard(g, mouseX, mouseY);
        updateHover(mouseX, mouseY);
        int scrimSurface = 0xFF000000 | (Ui.GROUND_SCRIM & 0xFFFFFF);
        GuideDecorStyle.SceneChromeColors chrome = GuideDecorStyle.sceneChrome(
                Ui.GROUND_SCRIM, Ui.BRIGHT, Ui.MUTED, Ui.DIM,
                Ui.OVERLAY_0, Ui.OVERLAY_1, Ui.OVERLAY_2, Ui.HAIRLINE);
        Ui.onSurface(scrimSurface, () -> {
            drawHeader(g, mouseX, mouseY, chrome);
            GuideScene.AnnotationCaption activeCaption = scene.usesAnnotationPins()
                    ? scene.activeAnnotationCaption() : null;
            if (activeCaption != null) {
                drawCaptionBand(g, activeCaption, mouseX, mouseY, chrome);
            } else {
                scene.clearCaptionBounds();
            }
            if (options.controls()) {
                drawFooter(g, mouseX, mouseY, chrome);
            }
        });
        if (hoverTip != null && !hoverTip.isEmpty()) {
            Ui.tooltip(g, font, hoverTip, mouseX, mouseY);
        }
    }

    private boolean inView(int mouseX, int mouseY) {
        return mouseX >= viewX && mouseX < viewX + viewW && mouseY >= viewY && mouseY < viewY + viewH;
    }

    private void updateHover(int mouseX, int mouseY) {
        if ((cardShown && mouseX >= cardX && mouseX < cardX + cardW
                && mouseY >= cardY && mouseY < cardY + cardH)
                || scene.isOverCaption(mouseX, mouseY)) {
            return;
        }
        if (!inView(mouseX, mouseY)) {
            return;
        }
        BlockState hovered = scene.pick(mouseX, mouseY);
        if (hovered != null && !hovered.isAir()) {
            hoverStack = stackFor(hovered);
        }
        if (!options.tooltip()) {
            return;
        }
        if (scene.usesAnnotationPins()) {
            if (scene.activeAnnotationCaption() != null) {
                return;
            }
        } else {
            List<Component> annotation = scene.hoverAnnotationLines(mouseX, mouseY);
            if (!annotation.isEmpty()) {
                hoverTip = annotation;
                return;
            }
        }
        if (hovered != null && !hovered.isAir()) {
            hoverTip = hoverTipOf(hovered);
        }
    }

    /** Fixed opaque 1px-bordered caption band inside the dedicated 34px lane below the 3D stage (0px 3D overlap). */
    private void drawCaptionBand(GuiGraphicsExtractor g, GuideScene.AnnotationCaption caption,
                                 int mouseX, int mouseY, GuideDecorStyle.SceneChromeColors chrome) {
        int bandW = Math.min(Math.max(160, width - 32), 380);
        int padX = 8;
        int padY = 4;
        int badgeSz = 12;
        int closeReserve = caption.pinned() ? 16 : 0;
        int bandX = (width - bandW) / 2;
        int textX = bandX + padX + badgeSz + 5;
        int titleRoom = Math.max(24, bandX + bandW - padX - closeReserve - textX);
        int bodyRoom = Math.max(32, bandW - padX * 2);

        String titleStr = caption.label() == null ? "" : caption.label().strip();
        String bodyRaw = caption.text() == null ? "" : caption.text().strip();
        String bodyFlat = bodyRaw.replaceAll("\\s*\\r?\\n\\s*", " ");
        String bodyLine = bodyFlat.isEmpty() ? "" : QuestBand.trim(font, bodyFlat, bodyRoom);
        boolean truncated = !bodyLine.equals(bodyFlat) || bodyRaw.contains("\n");

        int bandH = (!titleStr.isEmpty() && !bodyLine.isEmpty()) ? 30 : 22;
        int laneTop = Math.max(HEADER_H + 4, viewY + viewH + 2);
        int bandY = Math.max(laneTop, height - FOOTER_H - bandH - 2);
        scene.setCaptionBounds(bandX, bandY, bandW, bandH);

        Ui.surface(g, bandX, bandY, bandW, bandH, Ui.R2, 0xF51E1A16);
        Ui.outline(g, bandX, bandY, bandW, bandH, Ui.R2, chrome.chipBorder());

        int bx = bandX + padX;
        int by = bandY + padY;
        int accent = 0xFF000000 | (Ui.ACCENT & 0xFFFFFF);
        g.fill(bx + 1, by, bx + badgeSz - 1, by + badgeSz, accent);
        g.fill(bx, by + 1, bx + badgeSz, by + badgeSz - 1, accent);
        String num = String.valueOf(caption.number());
        int nw = font.width(num);
        int numCol = (((accent >> 16) & 0xFF) * 0.2126 + ((accent >> 8) & 0xFF) * 0.7152
                + (accent & 0xFF) * 0.0722) / 255.0 > 0.42 ? 0xFF1A1410 : 0xFFFFFFFF;
        g.text(font, num, bx + (badgeSz - nw + 1) / 2, by + 2, numCol, false);

        if (!titleStr.isEmpty()) {
            String trimmedTitle = QuestBand.trim(font, titleStr, titleRoom);
            if (!trimmedTitle.equals(titleStr)) {
                truncated = true;
            }
            Ui.text(g, font, "§l" + trimmedTitle, textX, bandY + padY + 1, chrome.bright());
            if (!bodyLine.isEmpty()) {
                Ui.text(g, font, bodyLine, bandX + padX, bandY + padY + 13, chrome.muted());
            }
        } else if (!bodyLine.isEmpty()) {
            Ui.text(g, font, bodyLine, textX, bandY + padY + 2, chrome.muted());
        }

        boolean overClose = false;
        if (caption.pinned()) {
            int cx = bandX + bandW - 16;
            int cy = bandY + 4;
            overClose = mouseX >= cx && mouseX < cx + 12 && mouseY >= cy && mouseY < cy + 12;
            Ui.surface(g, cx, cy, 12, 12, Ui.R2, overClose ? chrome.chipHover() : chrome.chipIdle());
            Tiles.icon(g, "cross", cx + 2, cy + 2, 8, overClose ? chrome.bright() : chrome.muted());
            clicks.add(new Click(cx, cy, 12, 12, () -> {
                ProgressFeedback.click();
                scene.clearPinnedAnnotation();
            }));
        }
        // Block clicks on the caption band from leaking into 3D rotation / pin toggling.
        clicks.add(new Click(bandX, bandY, bandW, bandH, () -> {}));

        boolean overBand = mouseX >= bandX && mouseX < bandX + bandW && mouseY >= bandY && mouseY < bandY + bandH;
        if (overBand && !overClose && truncated) {
            List<Component> tip = new ArrayList<>();
            if (!titleStr.isEmpty()) {
                tip.add(Component.literal(titleStr).withStyle(net.minecraft.ChatFormatting.BOLD));
            }
            if (!bodyRaw.isEmpty()) {
                for (String para : bodyRaw.split("\\r?\\n")) {
                    if (!para.isBlank()) {
                        tip.add(Component.literal(para.strip()).withStyle(net.minecraft.ChatFormatting.GRAY));
                    }
                }
            }
            if (!tip.isEmpty()) {
                hoverTip = tip;
            }
        }
    }

    private List<Component> hoverTipOf(BlockState state) {
        List<Component> tip = new ArrayList<>();
        tip.add(state.getBlock().getName());
        if (options.materials()) {
            int count = scene.countOf(state.getBlock());
            if (count > 0) {
                tip.add(Component.literal("×" + count));
            }
        }
        return tip;
    }

    private ItemStack stackFor(BlockState hovered) {
        for (GuideScene.BlockCount counted : scene.blockCounts()) {
            if (counted.block() == hovered.getBlock() && !counted.stack().isEmpty()) {
                return counted.stack();
            }
        }
        return hovered.getBlock().asItem() == Items.AIR ? ItemStack.EMPTY : new ItemStack(hovered.getBlock().asItem());
    }

    private void drawHeader(GuiGraphicsExtractor g, int mouseX, int mouseY, GuideDecorStyle.SceneChromeColors chrome) {
        if (!heading.isBlank()) {
            String shownHeading = GuideScene.translateKey(heading);
            Ui.text(g, font, QuestBand.trim(font, shownHeading, Math.max(10, width / 2)), 10, (HEADER_H - 8) / 2,
                    chrome.bright());
        }
        String back = Component.translatable("screen.kuronami_guide.page.scene_back").getString();
        int chipW = 11 + Ui.textWidth(font, back) + 12;
        int chipX = width - chipW - 8;
        int chipY = (HEADER_H - CHIP_H) / 2;
        boolean over = mouseX >= chipX && mouseX < chipX + chipW && mouseY >= chipY && mouseY < chipY + CHIP_H;
        Ui.surface(g, chipX, chipY, chipW, CHIP_H, Ui.R2, over ? chrome.chipHover() : chrome.chipIdle());
        Ui.outline(g, chipX, chipY, chipW, CHIP_H, Ui.R2, chrome.chipBorder());
        Tiles.icon(g, "back", chipX + 5, chipY + (CHIP_H - 9) / 2f, 9, over ? chrome.bright() : chrome.muted());
        Ui.text(g, font, back, chipX + 18, chipY + (CHIP_H - 8) / 2, over ? chrome.bright() : chrome.muted());
        clicks.add(new Click(chipX, chipY, chipW, CHIP_H, this::closeToParent));
    }

    /** What the foot bar draws and how wide it runs: on a narrow screen the mode chip goes first, then the
     *  materials chip, then the zoom words, so the bar never spills past the screen. */
    private record FooterPlan(int total, boolean layerLabel, boolean mode, boolean zoomLabel, boolean materials,
                              boolean reset) {
    }

    private FooterPlan footerPlan(String layerLabelText, String modeText, String zoomText, String blocksText) {
        boolean layered = options.layers() && scene.hasLayers();
        boolean layerLabel = layered;
        boolean mode = layered;
        boolean zoomLabel = true;
        boolean materials = options.materials();
        boolean reset = options.reset();
        int maxW = Math.max(0, width - 16);
        int total = footerTotal(layered, layerLabelText, layerLabel, modeText, mode, zoomText, zoomLabel,
                blocksText, materials, reset);
        if (total > maxW && mode) {
            mode = false;
            total = footerTotal(layered, layerLabelText, layerLabel, modeText, mode, zoomText, zoomLabel,
                    blocksText, materials, reset);
        }
        if (total > maxW && materials) {
            materials = false;
            total = footerTotal(layered, layerLabelText, layerLabel, modeText, mode, zoomText, zoomLabel,
                    blocksText, materials, reset);
        }
        if (total > maxW && zoomLabel) {
            zoomLabel = false;
            total = footerTotal(layered, layerLabelText, layerLabel, modeText, mode, zoomText, zoomLabel,
                    blocksText, materials, reset);
        }
        if (total > maxW && reset) {
            reset = false;
            total = footerTotal(layered, layerLabelText, layerLabel, modeText, mode, zoomText, zoomLabel,
                    blocksText, materials, reset);
        }
        if (total > maxW && layerLabel) {
            layerLabel = false;
            total = footerTotal(layered, layerLabelText, layerLabel, modeText, mode, zoomText, zoomLabel,
                    blocksText, materials, reset);
        }
        return new FooterPlan(total, layerLabel, mode, zoomLabel, materials, reset);
    }

    private int footerTotal(boolean layered, String layerLabelText, boolean layerLabel, String modeText,
                            boolean mode, String zoomText, boolean zoomLabel, String blocksText,
                            boolean materials, boolean reset) {
        java.util.List<Integer> widths = new ArrayList<>();
        if (layered) {
            widths.add(CHIP_H);
            if (layerLabel) {
                widths.add(Ui.textWidth(font, layerLabelText) + 12);
            }
            widths.add(CHIP_H);
            if (mode) {
                widths.add(Ui.textWidth(font, modeText) + 12);
            }
        }
        widths.add(CHIP_H);
        if (zoomLabel) {
            widths.add(Ui.textWidth(font, zoomText) + 12);
        }
        widths.add(CHIP_H);
        if (materials) {
            widths.add(Ui.textWidth(font, blocksText) + 12);
        }
        if (reset) {
            widths.add(CHIP_H);
        }
        int total = 0;
        for (int w : widths) {
            total += w;
        }
        return total + 4 * Math.max(0, widths.size() - 1);
    }

    private void drawFooter(GuiGraphicsExtractor g, int mouseX, int mouseY, GuideDecorStyle.SceneChromeColors chrome) {
        int y = height - FOOTER_H + (FOOTER_H - CHIP_H) / 2;
        boolean layered = options.layers() && scene.hasLayers();
        String layerLabel = !scene.singleLayer() && scene.visibleMaxY() >= scene.maxY()
                ? Component.translatable("screen.kuronami_guide.page.layers_all").getString()
                : "Y: " + (scene.visibleMaxY() - scene.minY() + 1) + "/" + (scene.maxY() - scene.minY() + 1);
        String mode = Component.translatable(scene.singleLayer()
                ? "screen.kuronami_guide.page.scene_single"
                : "screen.kuronami_guide.page.scene_stack").getString();
        String zoomText = Math.round(scene.zoom() * 100) + "%";
        String blocks = Component.translatable("screen.kuronami_guide.page.scene_blocks").getString();
        FooterPlan plan = footerPlan(layerLabel, mode, zoomText, blocks);
        if (plan.total() > width) {
            return;
        }
        int cursor = (width - plan.total()) / 2;
        if (layered) {
            boolean minusDown = scene.visibleMaxY() <= scene.minY();
            cursor = iconChip(g, "minus", cursor, y, mouseX, mouseY, !minusDown, chrome,
                    () -> scene.setVisibleMaxY(scene.visibleMaxY() - 1)) + 4;
            if (plan.layerLabel()) {
                cursor = textChip(g, layerLabel, cursor, y, mouseX, mouseY, false, chrome, null) + 4;
            }
            boolean plusDown = scene.visibleMaxY() >= scene.maxY();
            cursor = iconChip(g, "plus", cursor, y, mouseX, mouseY, !plusDown, chrome,
                    () -> scene.setVisibleMaxY(scene.visibleMaxY() + 1)) + 4;
            if (plan.mode()) {
                cursor = textChip(g, mode, cursor, y, mouseX, mouseY, scene.singleLayer(), chrome, () -> {
                    if (!scene.singleLayer()) {
                        scene.setSingleLayer(true);
                        scene.setVisibleMaxY(scene.minY());
                    } else {
                        scene.toggleSingleLayer();
                    }
                }) + 4;
            }
        }
        cursor = iconChip(g, "minus", cursor, y, mouseX, mouseY, true, chrome,
                () -> scene.setZoom(scene.zoom() * 0.85f)) + 4;
        if (plan.zoomLabel()) {
            cursor = textChip(g, zoomText, cursor, y, mouseX, mouseY, false, chrome, null) + 4;
        }
        cursor = iconChip(g, "plus", cursor, y, mouseX, mouseY, true, chrome,
                () -> scene.setZoom(scene.zoom() * 1.18f)) + 4;
        if (plan.materials()) {
            cursor = textChip(g, blocks, cursor, y, mouseX, mouseY, scene.materialsVisible(), chrome,
                    scene::toggleMaterialsVisible) + 4;
        }
        if (plan.reset()) {
            cursor = iconChip(g, "scene_replay", cursor, y, mouseX, mouseY, true, chrome, scene::resetView) + 4;
        }
        // Subtle annotation pips in fullscreen footer when room remains
        int extHover = -1;
        if (scene.usesAnnotationPins()) {
            List<com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin> pins = scene.placedAnnotationPins();
            int pipSz = 15;
            int pipGap = 3;
            int pipsW = pins.isEmpty() ? 0 : pins.size() * pipSz + (pins.size() - 1) * pipGap;
            if (!pins.isEmpty() && cursor + pipsW + 8 <= width) {
                int py = y + (CHIP_H - pipSz) / 2;
                int active = scene.activeAnnotationIndex();
                for (com.kuronami.guide.scene.AnnotationPinLayout.PlacedPin pin : pins) {
                    boolean isAct = pin.index() == active;
                    boolean overPip = mouseX >= cursor && mouseX < cursor + pipSz && mouseY >= py && mouseY < py + pipSz;
                    if (overPip) {
                        extHover = pin.index();
                    }
                    Ui.surface(g, cursor, py, pipSz, pipSz, Ui.R2,
                            isAct ? chrome.chipActive() : overPip ? chrome.chipHover() : chrome.chipIdle());
                    Ui.outline(g, cursor, py, pipSz, pipSz, Ui.R2,
                            isAct || overPip ? Ui.ACCENT : chrome.chipBorder());
                    String num = String.valueOf(pin.number());
                    int nw = font.width(num);
                    g.text(font, num, cursor + (pipSz - nw + 1) / 2, py + 4,
                            isAct || overPip ? chrome.bright() : chrome.muted(), false);
                    int idx = pin.index();
                    clicks.add(new Click(cursor, py, pipSz, pipSz, () -> {
                        ProgressFeedback.click();
                        scene.togglePinnedAnnotation(idx);
                    }));
                    cursor += pipSz + pipGap;
                }
            }
        }
        scene.setExternalAnnotationHover(extHover);
    }

    private int iconChip(GuiGraphicsExtractor g, String icon, int x, int y, int mouseX, int mouseY,
                         boolean enabled, GuideDecorStyle.SceneChromeColors chrome, Runnable action) {
        boolean over = enabled && mouseX >= x && mouseX < x + CHIP_H && mouseY >= y && mouseY < y + CHIP_H;
        Ui.surface(g, x, y, CHIP_H, CHIP_H, Ui.R2, over ? chrome.chipHover() : chrome.chipIdle());
        Ui.outline(g, x, y, CHIP_H, CHIP_H, Ui.R2, chrome.chipBorder());
        Tiles.icon(g, icon, x + (CHIP_H - 11) / 2f, y + (CHIP_H - 11) / 2f, 11,
                !enabled ? chrome.dim() : over ? chrome.bright() : chrome.muted());
        if (enabled && action != null) {
            clicks.add(new Click(x, y, CHIP_H, CHIP_H, action));
        }
        return x + CHIP_H;
    }

    private int textChip(GuiGraphicsExtractor g, String label, int x, int y, int mouseX, int mouseY,
                         boolean active, GuideDecorStyle.SceneChromeColors chrome, @Nullable Runnable action) {
        int w = Ui.textWidth(font, label) + 12;
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + CHIP_H;
        Ui.surface(g, x, y, w, CHIP_H, Ui.R2, active ? chrome.chipActive() : over ? chrome.chipHover() : chrome.chipIdle());
        Ui.outline(g, x, y, w, CHIP_H, Ui.R2, chrome.chipBorder());
        Ui.text(g, font, label, x + (w - Ui.textWidth(font, label)) / 2, y + (CHIP_H - 8) / 2,
                active || over ? chrome.bright() : chrome.muted());
        if (action != null) {
            clicks.add(new Click(x, y, w, CHIP_H, action));
        }
        return x + w;
    }

    private void drawMaterialsCard(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (!options.materials() || !scene.materialsVisible()) {
            return;
        }
        SceneControlsDraw.MaterialsLayout laid = SceneControlsDraw.materialsLayout(
                scene.blockCounts().size(), viewX, viewY, viewW, viewH);
        if (!laid.fits() || laid.show() + laid.extra() <= 0) {
            return;
        }
        cardX = laid.cardX();
        cardY = laid.cardY();
        cardW = laid.cardW();
        cardH = laid.cardH();
        cardShown = true;
        var counts = scene.blockCounts();
        int pad = SceneControlsDraw.CARD_PAD;
        int rowH = SceneControlsDraw.CARD_ROW_H;
        Ui.surface(g, laid.cardX(), laid.cardY(), laid.cardW(), laid.cardH(), Ui.R2, Ui.PANEL);
        Ui.outline(g, laid.cardX(), laid.cardY(), laid.cardW(), laid.cardH(), Ui.R2, Ui.HAIRLINE);
        for (int i = 0; i < laid.show() && i < counts.size(); i++) {
            GuideScene.BlockCount entry = counts.get(i);
            int cx = laid.cardX() + pad + (i % laid.cols()) * laid.cellW();
            int cy = laid.cardY() + pad + (i / laid.cols()) * rowH;
            if (!entry.stack().isEmpty()) {
                g.pose().pushMatrix();
                g.pose().translate(cx, cy);
                g.pose().scale(0.75f, 0.75f);
                g.item(entry.stack(), 0, 0);
                g.pose().popMatrix();
            }
            String countText = "×" + entry.count();
            int countColor = SceneControlsDraw.heldCount(entry.stack()) >= entry.count()
                    ? Tiles.GREEN_TEXT : Ui.MUTED;
            int nameRoom = laid.cellW() - 16 - Ui.textWidth(font, countText) - 4;
            String name = entry.block().getName().getString();
            Ui.text(g, font, QuestBand.trim(font, name, Math.max(10, nameRoom)), cx + 15, cy + 2, Ui.TEXT);
            Ui.text(g, font, countText, cx + laid.cellW() - Ui.textWidth(font, countText) - 2, cy + 2, countColor);
        }
        if (laid.extraRow() && laid.extra() > 0) {
            Ui.text(g, font, "+" + laid.extra(), laid.cardX() + pad,
                    laid.cardY() + pad + (laid.rows() - 1) * rowH + 2, Ui.MUTED);
        }
        clicks.add(new Click(laid.cardX(), laid.cardY(), laid.cardW(), laid.cardH(),
                () -> scene.setMaterialsVisible(false)));
    }

    private void closeToParent() {
        if (scene != null) {
            scene.setZoom(zoomOnOpen);
        }
        PendingToasts.suspendOnce();
        GuiCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), parent);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        int mx = (int) mouseX;
        int my = (int) mouseY;
        for (Click click : clicks) {
            if (mx >= click.x() && mx < click.x() + click.w() && my >= click.y() && my < click.y() + click.h()) {
                click.action().run();
                return true;
            }
        }
        if (inView(mx, my)) {
            dragging = true;
            pressX = mouseX;
            pressY = mouseY;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging && button == 0) {
            if (options.rotate()) {
                scene.drag(dragX, dragY);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean was = dragging;
        dragging = false;
        if (was && button == 0 && Math.hypot(mouseX - pressX, mouseY - pressY) < 4 && scene.usesAnnotationPins()) {
            int hitAnn = scene.hitAnnotationAt((int) mouseX, (int) mouseY);
            if (hitAnn >= 0) {
                scene.togglePinnedAnnotation(hitAnn);
                ProgressFeedback.click();
            } else if (scene.pinnedAnnotationIndex() >= 0) {
                scene.clearPinnedAnnotation();
            }
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (inView((int) mouseX, (int) mouseY)) {
            if (!options.rotate() && !options.controls()) {
                return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
            }
            scene.zoomBy(-scrollY);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            closeToParent();
            return true;
        }
        RecipeViewer viewer = RecipeViewer.Holder.get();
        boolean plainMod = !GuiCompat.controlDown() && !GuiCompat.altDown();
        BlockState hovered = inView(lastMouseX, lastMouseY) ? scene.pick(lastMouseX, lastMouseY) : null;
        ItemStack stack = hovered != null && !hovered.isAir() ? stackFor(hovered) : hoverStack;
        if (viewer != null && plainMod && !stack.isEmpty() && !ClientModel.isMissingStack(stack)) {
            if (keyCode == com.mojang.blaze3d.platform.InputConstants.KEY_R) {
                viewer.showRecipes(stack.copy());
                return true;
            }
            if (keyCode == com.mojang.blaze3d.platform.InputConstants.KEY_U) {
                viewer.showUses(stack.copy());
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
