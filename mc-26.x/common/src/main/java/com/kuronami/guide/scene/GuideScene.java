package com.kuronami.guide.scene;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * One scene embedded in a guide page. The blocks of its JSON (and of its optional structure file) sit in a
 * {@link VirtualSceneLevel}; the frame turns them around their centre. There is no playback: a {@code set_block}
 * step folds into the final shape, every other step is skipped. The view can be dragged to turn, cut down layer
 * by layer, and clicked through (see {@link #pick(int, int)}).
 * <p>
 * 26.x draws each block through its item model ({@code GuiGraphicsExtractor.item}) in painter's order — farthest
 * first, by the same rotation {@link ScenePicker} projects and picks with — because the immediate block
 * tessellation the 1.21.1 renderer used no longer exists in the GUI pipeline. A block with no item (a liquid, say)
 * still shows as a flat cell in its map colour, and fluids get a translucent cell over the blocks.
 */
public final class GuideScene {

    private static final Logger LOG = LogUtils.getLogger();

    /** Height of the layer row under the frame, drawn only when the scene has more than one layer. */
    public static final int CONTROLS = 18;

    /** The smallest frame a page may squeeze a scene into. */
    public static final int MIN_FRAME = 60;

    /** Share of the frame the scene's silhouette may claim; the rest is breathing room. */
    private static final double FRAME_FILL = 0.90;

    /** Smallest user zoom: the fitted silhouette at 40%. */
    public static final float MIN_ZOOM = 0.4f;
    /** Largest user zoom: the fitted silhouette at 300%. */
    public static final float MAX_ZOOM = 3.0f;

    private record Entry(BlockPos pos, BlockState state, FluidState fluid, ItemStack stack, int fallbackColor) {
    }

    private final String id;
    private final SceneSpec spec;
    private final VirtualSceneLevel level;
    private final List<Entry> entries;
    private final int requestedHeight;
    private final float specScale;
    private final float initialYaw;
    private final float initialPitch;
    private final int boundsMinX;
    private final int boundsMaxX;
    private final int boundsMinZ;
    private final int boundsMaxZ;
    private final int minY;
    private final int maxY;
    private final double centerX;
    private final double centerY;
    private final double centerZ;

    private int shownHeight;
    private float yaw;
    private float pitch;
    private int visibleMaxY;
    /** Single-layer view: only the layer at {@link #visibleMaxY} is drawn and picked, the rest of the stack hidden. */
    private boolean singleLayer;
    /** Whether the materials card is laid over the frame's foot. */
    private boolean materialsVisible;
    /** User zoom over the fitted silhouette; 1 is the fit. */
    private float zoom = 1.0f;
    /** Block entities whose renderer already failed once; skipped (and warned about only on that first failure). */
    private final Set<BlockPos> failedBlockEntities = new HashSet<>();
    /** {@link #blockCounts()} memo, keyed by (visibleMaxY, singleLayer); null until first use. */
    private List<BlockCount> cachedCounts;
    private long cachedCountsKey = Long.MIN_VALUE;

    // the geometry of the last draw, which pick() reads back
    private int lastX;
    private int lastY;
    private int lastW;
    private int lastH;
    private double lastScale = 1;

    // v4.0.0 Pillar 3: numbered pin annotations (default "pins" mode)
    private int hoveredAnnotationIndex = -1;
    private int externalHoveredAnnotationIndex = -1;
    private int pinnedAnnotationIndex = -1;
    private List<AnnotationPinLayout.PlacedPin> lastPlacedPins = List.of();
    private int lastPipX;
    private int lastPipY;
    private int lastPipW;
    private int lastPipH;
    private int lastCaptionX;
    private int lastCaptionY;
    private int lastCaptionW;
    private int lastCaptionH;

    /** Resolved caption payload for the currently hovered or click-pinned box annotation. */
    public record AnnotationCaption(int index, int number, String label, String text,
                                    int color, boolean useThemeColor, boolean pinned) {
    }

    private GuideScene(String id, VirtualSceneLevel level, int requestedHeight, float specScale,
                       float yaw, float pitch, SceneSpec spec) {
        this.id = id;
        this.spec = spec;
        this.level = level;
        this.requestedHeight = requestedHeight;
        this.specScale = specScale;
        this.initialYaw = yaw;
        this.initialPitch = pitch;
        this.yaw = yaw;
        this.pitch = pitch;
        this.shownHeight = requestedHeight;

        int minX = Integer.MAX_VALUE;
        int minYY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxYY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        List<BlockPos> positions = new ArrayList<>(level.blocks().keySet());
        positions.sort(Comparator.comparingInt((BlockPos p) -> p.getY())
                .thenComparingInt(p -> p.getX()).thenComparingInt(p -> p.getZ()));
        List<Entry> built = new ArrayList<>(positions.size());
        for (BlockPos pos : positions) {
            BlockState state = level.blocks().get(pos);
            minX = Math.min(minX, pos.getX());
            maxX = Math.max(maxX, pos.getX());
            minYY = Math.min(minYY, pos.getY());
            maxYY = Math.max(maxYY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxZ = Math.max(maxZ, pos.getZ());
            var item = state.getBlock().asItem();
            ItemStack stack = item != null && item != Items.AIR ? new ItemStack(item) : ItemStack.EMPTY;
            built.add(new Entry(pos, state, state.getFluidState(), stack, fallbackColorOf(state, pos, level)));
        }
        this.entries = List.copyOf(built);
        this.boundsMinX = built.isEmpty() ? 0 : minX;
        this.boundsMaxX = built.isEmpty() ? 0 : maxX;
        this.boundsMinZ = built.isEmpty() ? 0 : minZ;
        this.boundsMaxZ = built.isEmpty() ? 0 : maxZ;
        this.minY = built.isEmpty() ? 0 : minYY;
        this.maxY = built.isEmpty() ? 0 : maxYY;
        this.visibleMaxY = this.maxY;
        this.centerX = built.isEmpty() ? 0 : (minX + maxX + 1) / 2.0;
        this.centerY = built.isEmpty() ? 0 : (minYY + maxYY + 1) / 2.0;
        this.centerZ = built.isEmpty() ? 0 : (minZ + maxZ + 1) / 2.0;
        syncLevelRange();
    }

    /** Keeps the virtual level's shown range in step with the view: one layer alone in single mode, the
     *  cumulative stack otherwise, so neighbour culling and pick see the same blocks the eye does. */
    private void syncLevelRange() {
        if (singleLayer) {
            level.setVisibleYRange(visibleMaxY, visibleMaxY);
        } else {
            level.setVisibleYRange(Integer.MIN_VALUE, visibleMaxY);
        }
    }

    /** A flat cell colour for blocks that have no item to draw: the block's map colour, or a neutral grey. */
    private static int fallbackColorOf(BlockState state, BlockPos pos, VirtualSceneLevel level) {
        try {
            MapColor color = state.getMapColor(level, pos);
            if (color != null) {
                return color.calculateARGBColor(MapColor.Brightness.NORMAL);
            }
        } catch (RuntimeException ignored) {
            // no colour mapped: the grey below stands
        }
        return 0xFF8A8D93;
    }

    /** Fits the frame (and the layer row, when there is one) to the room under it, as before. */
    public void fitTo(int below, int view) {
        fitTo(below, view, hasControls());
    }

    /**
     * Fits the frame to the room under it, reserving the control-row height only when {@code reserveControls}
     * says a row will actually be drawn, so a scene drawn without its row keeps the full height.
     */
    public void fitTo(int below, int view, boolean reserveControls) {
        int room = below * 2 >= view ? below : view;
        shownHeight = Math.max(MIN_FRAME, Math.min(requestedHeight, room - (reserveControls ? CONTROLS : 0)));
    }

    /** The scene's id as written in the page ({@code ns:path}). */
    public String id() {
        return id;
    }

    /** Height the scene takes on the page: the frame and, only for a layered scene, its row. */
    public int height() {
        return shownHeight + (hasControls() ? CONTROLS : 0);
    }

    /** Height of the frame the scene is drawn into, after {@link #fitTo}. */
    public int frameHeight() {
        return shownHeight;
    }

    /**
     * Reads {@code assets/<ns>/kuronami_guide/scenes/<path>.json} and builds the scene: its optional
     * {@code .nbt} structure first, the JSON fills over it, then every {@code set_block} step folded into the
     * final shape. Empty when the file is missing or unreadable, or when nothing was placed.
     */
    public static Optional<GuideScene> load(String target) {
        return load(target, null);
    }

    /**
     * As {@link #load(String)}, with a second source: an imported guide's scene is not in the client's resources, so
     * its JSON comes from the synced bundle. The resource file wins when a pack ships one, so a resource pack can
     * replace an imported scene; {@code fallbackJson} is asked only when there is no file, and may return null.
     */
    public static Optional<GuideScene> load(String target, Function<String, String> fallbackJson) {
        Identifier rl = Identifier.tryParse(target);
        Minecraft mc = Minecraft.getInstance();
        if (rl == null || mc == null || mc.level == null) {
            return Optional.empty();
        }
        Identifier file = Identifier.fromNamespaceAndPath(rl.getNamespace(),
                "kuronami_guide/scenes/" + rl.getPath() + ".json");
        String json = null;
        Optional<Resource> res = mc.getResourceManager().getResource(file);
        if (res.isPresent()) {
            try (Reader reader = res.get().openAsReader()) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = reader.read(buf)) > 0; ) {
                    sb.append(buf, 0, n);
                }
                json = sb.toString();
            } catch (IOException e) {
                LOG.warn("Guide scene {} could not be read", target, e);
            }
        }
        if (json == null && fallbackJson != null) {
            json = fallbackJson.apply(rl.toString());
        }
        if (json == null) {
            LOG.warn("Guide scene {} not found at {}", target, file);
            return Optional.empty();
        }
        SceneSpec.Result parsed = SceneSpec.parse(json);
        for (String error : parsed.errors()) {
            LOG.warn("Guide scene {}: {}", target, error);
        }
        if (!parsed.ok()) {
            return Optional.empty();
        }
        try {
            return build(target, rl, parsed.spec());
        } catch (RuntimeException e) {
            LOG.warn("Guide scene {} could not be built", target, e);
            return Optional.empty();
        }
    }

    private static Optional<GuideScene> build(String target, Identifier rl, SceneSpec spec) {
        Minecraft mc = Minecraft.getInstance();
        VirtualSceneLevel level = new VirtualSceneLevel();
        if (spec.hasStructure()) {
            Identifier structureId = Identifier.tryParse(spec.structure());
            if (structureId != null) {
                Identifier file = Identifier.fromNamespaceAndPath(structureId.getNamespace(),
                        "kuronami_guide/structures/" + structureId.getPath() + ".nbt");
                Optional<Resource> res = mc.getResourceManager().getResource(file);
                if (res.isEmpty()) {
                    LOG.warn("Guide scene {}: structure {} not found at {}", target, spec.structure(), file);
                } else {
                    try {
                        level.loadStructure(res.get());
                    } catch (IOException | RuntimeException e) {
                        LOG.warn("Guide scene {}: structure {} could not be read", target, spec.structure(), e);
                    }
                }
            }
        }
        // Structure, fills and set_block steps share one block budget on the render thread (2026-12-09 review
        // C1): the structure template already caps itself, and every fill or step that would pass what remains
        // of the budget is left out whole, so a careless scene cannot freeze the page. Overwriting a cell also
        // spends budget, which keeps the check simple and never over the limit.
        long budget = SceneSpec.MAX_BLOCKS - level.blocks().size();
        for (SceneSpec.Fill fill : spec.blocks()) {
            BlockState state = VirtualSceneLevel.parseState(fill.state());
            if (state == null) {
                continue;
            }
            long cells = SceneSpec.cells(fill.area());
            if (cells > budget) {
                LOG.warn("Guide scene {}: a fill of {} blocks was left out (scene budget {})", target, cells,
                        SceneSpec.MAX_BLOCKS);
                continue;
            }
            budget -= cells;
            SceneSpec.Pos a = fill.area().min();
            SceneSpec.Pos b = fill.area().max();
            for (int x = a.x(); x <= b.x(); x++) {
                for (int y = a.y(); y <= b.y(); y++) {
                    for (int z = a.z(); z <= b.z(); z++) {
                        level.put(new BlockPos(x, y, z), state);
                    }
                }
            }
        }
        // the steps do not play; set_block ones settle the shape the diagram stands in
        int stepCount = 0;
        for (SceneSpec.Step step : spec.steps()) {
            if (++stepCount > SceneSpec.MAX_STEPS) {
                LOG.warn("Guide scene {}: steps past {} were left out", target, SceneSpec.MAX_STEPS);
                break;
            }
            if (step instanceof SceneSpec.SetBlock set) {
                BlockState state = VirtualSceneLevel.parseState(set.state());
                if (state == null) {
                    continue;
                }
                long cells = SceneSpec.cells(set.area());
                if (cells > budget) {
                    LOG.warn("Guide scene {}: a set_block of {} blocks was left out (scene budget {})", target,
                            cells, SceneSpec.MAX_BLOCKS);
                    continue;
                }
                budget -= cells;
                SceneSpec.Pos a = set.area().min();
                SceneSpec.Pos b = set.area().max();
                for (int x = a.x(); x <= b.x(); x++) {
                    for (int y = a.y(); y <= b.y(); y++) {
                        for (int z = a.z(); z <= b.z(); z++) {
                            level.put(new BlockPos(x, y, z), state);
                        }
                    }
                }
            }
        }
        if (level.blocks().isEmpty()) {
            LOG.warn("Guide scene {}: nothing was placed", target);
            return Optional.empty();
        }
        float yaw = spec.initialYaw();
        float pitch = spec.initialPitch();
        return Optional.of(new GuideScene(target, level, spec.height(), spec.scale(), yaw, pitch, spec));
    }

    // ------------------------------------------------------------------ view

    /** Whether the scene spans more than one layer, so the layer row is worth showing. */
    public boolean hasLayers() {
        return minY < maxY;
    }

    /** Whether the control row under the frame is shown: every loaded scene carries the materials and reset chips,
     *  and a layered one the layer stepper too, so the row is there even for a single-layer scene. */
    public boolean hasControls() {
        return !entries.isEmpty();
    }

    /** Whether only the {@link #visibleMaxY} layer is shown (the rest hidden), against the cumulative cut. */
    public boolean singleLayer() {
        return singleLayer;
    }

    /** Switches the single-layer view. Turning it on from the full stack drops to the bottom layer first, so the
     *  switch always lands on one visible layer rather than on the whole scene. */
    public void setSingleLayer(boolean singleLayer) {
        if (singleLayer && visibleMaxY >= maxY) {
            setVisibleMaxY(minY);
        }
        this.singleLayer = singleLayer;
        syncLevelRange();
    }

    /** Flips between the cumulative cut and the single layer. */
    public void toggleSingleLayer() {
        setSingleLayer(!singleLayer);
    }

    /** Whether the materials card is laid over the frame's foot. */
    public boolean materialsVisible() {
        return materialsVisible;
    }

    public void setMaterialsVisible(boolean materialsVisible) {
        this.materialsVisible = materialsVisible;
    }

    public void toggleMaterialsVisible() {
        materialsVisible = !materialsVisible;
    }

    private boolean inRange(int y) {
        return SceneRange.inRange(y, visibleMaxY, maxY, singleLayer);
    }

    public int minY() {
        return minY;
    }

    public int maxY() {
        return maxY;
    }

    /** The highest layer currently shown; {@code maxY} means every layer. */
    public int visibleMaxY() {
        return visibleMaxY;
    }

    /** Shows the layers up to {@code y}, held inside the scene's own layers. */
    public void setVisibleMaxY(int y) {
        visibleMaxY = Math.max(minY, Math.min(maxY, y));
        syncLevelRange();
    }

    /** Shows every layer again. */
    public void showAllLayers() {
        setVisibleMaxY(maxY);
    }

    /** The current yaw in degrees. */
    public float yaw() {
        return yaw;
    }

    /** The current pitch in degrees (the X rotation; negative looks from above). */
    public float pitch() {
        return pitch;
    }

    /** Turns the view by a pointer drag in the frame: {@code dx} around the vertical axis, {@code dy} up and down. */
    public void drag(double dx, double dy) {
        yaw += (float) (dx * 0.6);
        float next = pitch + (float) (dy * 0.4);
        pitch = Math.max(-80, Math.min(15, next));
    }

    /** Returns the view to the angles the scene was written with, back to the cumulative cut. */
    public void resetView() {
        yaw = initialYaw;
        pitch = initialPitch;
        singleLayer = false;
        zoom = 1.0f;
        pinnedAnnotationIndex = -1;
        syncLevelRange();
    }

    /** The current user zoom over the fitted silhouette; 1 is the fit. */
    public float zoom() {
        return zoom;
    }

    /** Sets the user zoom, held inside [{@link #MIN_ZOOM}, {@link #MAX_ZOOM}]. */
    public void setZoom(float zoom) {
        if (!Float.isFinite(zoom)) {
            return;
        }
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
    }

    /** Scales the user zoom by a wheel step: a notch up (negative delta) zooms in. */
    public void zoomBy(double scrollDelta) {
        setZoom(zoom * (float) Math.pow(1.15, -scrollDelta));
    }

    /** A cell whose block itself draws (any visible render shape, waterlogged blocks included): picked first. */
    static boolean isSolidCell(RenderShape shape) {
        return shape != RenderShape.INVISIBLE;
    }

    /** A cell that is nothing but its fluid (an invisible block state carrying one): picked only on a solid miss. */
    static boolean isPureFluidCell(RenderShape shape, boolean fluidEmpty) {
        return shape == RenderShape.INVISIBLE && !fluidEmpty;
    }

    /**
     * The pick over two cell sets: solids first, fluids only when no solid is under the point — a fluid in front
     * of its block must not steal the block's own hit.
     */
    static Optional<ScenePicker.Cell> pickPriority(List<ScenePicker.Cell> solids, List<ScenePicker.Cell> fluids,
                                                   int visibleMaxY, int mouseX, int mouseY, ScenePicker.View view) {
        Optional<ScenePicker.Cell> hit = ScenePicker.pick(solids, visibleMaxY, mouseX, mouseY, view);
        return hit.isPresent() ? hit : ScenePicker.pick(fluids, visibleMaxY, mouseX, mouseY, view);
    }

    /** The block under a screen point in the last draw, or null when the point is off the blocks. */
    public BlockState pick(int mouseX, int mouseY) {
        if (entries.isEmpty() || lastW <= 0 || lastH <= 0) {
            return null;
        }
        var view = new ScenePicker.View(centerX, centerY, centerZ, yaw, pitch, lastScale, lastX, lastY, lastW, lastH);
        var solids = new ArrayList<ScenePicker.Cell>(entries.size());
        var fluids = new ArrayList<ScenePicker.Cell>();
        for (Entry entry : entries) {
            BlockPos pos = entry.pos();
            if (!inRange(pos.getY())) {
                continue;
            }
            RenderShape shape = entry.state().getRenderShape();
            if (isSolidCell(shape)) {
                solids.add(new ScenePicker.Cell(pos.getX(), pos.getY(), pos.getZ()));
            } else if (isPureFluidCell(shape, entry.fluid().isEmpty())) {
                fluids.add(new ScenePicker.Cell(pos.getX(), pos.getY(), pos.getZ()));
            }
        }
        return pickPriority(solids, fluids, visibleMaxY, mouseX, mouseY, view)
                .map(cell -> level.blocks().get(new BlockPos(cell.x(), cell.y(), cell.z()))).orElse(null);
    }

    /** One block kind the shown range needs, with how many of it and a stack to draw it by. */
    public record BlockCount(Block block, ItemStack stack, int count) {
    }

    /** Whether a placed state counts as a needed block: fluids and itemless blocks need nothing, and the upper
     *  half of a two-block plant or the head of a bed is the same block as its lower half, counted once there. */
    private static boolean isCounted(BlockState state) {
        if (state.isAir() || state.getBlock().asItem() == Items.AIR) {
            return false;
        }
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return false;
        }
        return !(state.hasProperty(BlockStateProperties.BED_PART)
                && state.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD);
    }

    /** The blocks the shown range needs, most numerous first (ties by registration id). Memoised on the shown
     *  range, so hovering a block does not recount the whole scene every frame. */
    public List<BlockCount> blockCounts() {
        long key = ((long) visibleMaxY << 1) | (singleLayer ? 1L : 0L);
        if (cachedCounts != null && cachedCountsKey == key) {
            return cachedCounts;
        }
        List<SceneRange.Counted<Block>> cells = new ArrayList<>();
        for (Entry entry : entries) {
            if (!isCounted(entry.state())) {
                continue;
            }
            Block block = entry.state().getBlock();
            cells.add(new SceneRange.Counted<>(block, entry.pos().getY(), BuiltInRegistries.BLOCK.getId(block)));
        }
        List<BlockCount> out = new ArrayList<>();
        for (Map.Entry<Block, Integer> e : SceneRange.tally(cells, visibleMaxY, maxY, singleLayer)) {
            var item = e.getKey().asItem();
            ItemStack stack = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
            out.add(new BlockCount(e.getKey(), stack, e.getValue()));
        }
        cachedCounts = List.copyOf(out);
        cachedCountsKey = key;
        return cachedCounts;
    }

    /** How many of {@code block} the shown range needs. */
    public int countOf(Block block) {
        if (block == null) {
            return 0;
        }
        for (BlockCount counted : blockCounts()) {
            if (counted.block() == block) {
                return counted.count();
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------ drawing

    /**
     * Draws the scene into its frame at {@code x, y}, {@code w} wide and {@link #frameHeight()} tall.
     * {@code shown} says whether any of the scene is inside the page's visible area.
     */
    public void renderView(GuiGraphicsExtractor g, Font font, int x, int y, int w, float partialTicks, boolean shown) {
        renderView(g, font, x, y, w, partialTicks, shown, null);
    }

    /** The same draw with an explicit scissor rect {@code {x1, y1, x2, y2}} in screen coordinates (a blown-up
     *  spread book pushes its clip out through the fit scale); null frames the scene itself. */
    public void renderView(GuiGraphicsExtractor g, Font font, int x, int y, int w, float partialTicks, boolean shown,
                           @Nullable int[] scissor) {
        renderView(g, font, x, y, w, shownHeight, partialTicks, shown, scissor);
    }

    /**
     * Non-mutating draw overload (v4.0.0 Pillar 2): renders into the layout-decided {@code frameH} without ever
     * modifying {@link #shownHeight}, so every downstream pass (hits, materials card, layer bar, annotation pins)
     * shares the exact same height in a single pass.
     */
    public void renderView(GuiGraphicsExtractor g, Font font, int x, int y, int w, int frameH, float partialTicks,
                           boolean shown, @Nullable int[] scissor) {
        int h = Math.max(1, frameH);
        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;
        lastScale = fitScale(w, h);
        if (!shown || entries.isEmpty()) {
            lastPlacedPins = List.of();
            return;
        }
        if (scissor != null && scissor.length == 4) {
            g.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
        } else {
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        }
        try {
            drawScene(g, x, y, w, h, lastScale);
            drawAnnotations(g, font, x, y, w, h, lastScale);
        } finally {
            g.disableScissor();
        }
    }

    /**
     * Draws the scene into an explicit rectangle with no scissor, for the full-screen viewer: the caller owns
     * the rectangle (a wide area above the control bar), so the silhouette is fitted into it and never cut
     * at a frame edge. Picking reads back the same geometry as {@link #renderView}.
     */
    public void renderFullscreen(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, float partialTicks) {
        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;
        lastScale = fitScale(w, h);
        if (w <= 0 || h <= 0 || entries.isEmpty()) {
            lastPlacedPins = List.of();
            return;
        }
        drawScene(g, x, y, w, h, lastScale);
        drawAnnotations(g, font, x, y, w, h, lastScale);
    }

    /** The scale that fits the whole scene's silhouette (at the opening angles) into the frame with room to spare. */
    private double fitScale(int w, int h) {
        double minSX = Double.POSITIVE_INFINITY;
        double maxSX = Double.NEGATIVE_INFINITY;
        double minSY = Double.POSITIVE_INFINITY;
        double maxSY = Double.NEGATIVE_INFINITY;
        for (int corner = 0; corner < 8; corner++) {
            // the scene's block box, seen from its centre; bounds come from the placed blocks themselves
            double px = (corner & 1) == 0 ? boundsMinX : boundsMaxX + 1;
            double py = (corner & 2) == 0 ? minY : maxY + 1;
            double pz = (corner & 4) == 0 ? boundsMinZ : boundsMaxZ + 1;
            double[] rotated = forwardRotate(px - centerX, py - centerY, pz - centerZ, initialYaw, initialPitch);
            minSX = Math.min(minSX, rotated[0]);
            maxSX = Math.max(maxSX, rotated[0]);
            minSY = Math.min(minSY, rotated[1]);
            maxSY = Math.max(maxSY, rotated[1]);
        }
        double rangeX = maxSX - minSX;
        double rangeY = maxSY - minSY;
        double scale = Double.POSITIVE_INFINITY;
        if (rangeX > 1e-6) {
            scale = Math.min(scale, w * FRAME_FILL / rangeX);
        }
        if (rangeY > 1e-6) {
            scale = Math.min(scale, h * FRAME_FILL / rangeY);
        }
        if (!Double.isFinite(scale) || scale <= 0) {
            scale = Math.min(w, h) * FRAME_FILL;
        }
        return scale * specScale * zoom;
    }

    /** The draw rotation (flip Y, then yaw, then pitch) applied to a scene-space vector. */
    static double[] forwardRotate(double x, double y, double z, float yawDegrees, float pitchDegrees) {
        return ScenePicker.forwardRotate(x, y, z, yawDegrees, pitchDegrees);
    }

    /** The scene this was built from: its annotations and its {@code outline} steps ride along for the drawing. */
    public SceneSpec spec() {
        return spec;
    }

    private ScenePicker.View pickerView(int x, int y, int w, int h, double scale) {
        return new ScenePicker.View(centerX, centerY, centerZ, yaw, pitch, scale, x, y, w, h);
    }

    private double[] project(ScenePicker.View view, SceneSpec.Pt point) {
        return ScenePicker.forwardProject(point.x(), point.y(), point.z(), view);
    }

    /** Every box to frame: the written box annotations, plus each {@code outline} step drawn the same way. */
    private List<SceneSpec.BoxAnnotation> boxes() {
        List<SceneSpec.BoxAnnotation> out = new ArrayList<>();
        for (SceneSpec.Annotation annotation : spec.annotations()) {
            if (annotation instanceof SceneSpec.BoxAnnotation box) {
                out.add(box);
            }
        }
        for (SceneSpec.Step step : spec.steps()) {
            if (step instanceof SceneSpec.Outline outline) {
                SceneSpec.Pos from = outline.area().min();
                SceneSpec.Pos to = outline.area().max();
                out.add(new SceneSpec.BoxAnnotation(
                        new SceneSpec.Pt(from.x(), from.y(), from.z()),
                        new SceneSpec.Pt(to.x() + 1, to.y() + 1, to.z() + 1),
                        outlineColor(outline.color()), "", ""));
            }
        }
        return out;
    }

    /** The hover words over the last draw at a screen point, or empty: diamonds within 8px, boxes by ray hit. */
    public String hoverAnnotation(int mouseX, int mouseY) {
        if (lastW <= 0 || lastH <= 0 || lastScale <= 0) {
            return "";
        }
        ScenePicker.View view = pickerView(lastX, lastY, lastW, lastH, lastScale);
        for (SceneSpec.Annotation annotation : spec.annotations()) {
            if (annotation instanceof SceneSpec.DiamondAnnotation diamond) {
                double[] at = project(view, diamond.pos());
                if (Math.hypot(mouseX - at[0], mouseY - at[1]) <= 8 && !diamond.hoverText().isEmpty()) {
                    return resolveTip(diamond.hoverText());
                }
            }
        }
        for (SceneSpec.BoxAnnotation box : boxes()) {
            if (box.hoverText().isEmpty()) {
                continue;
            }
            SceneSpec.Pt a = box.from();
            SceneSpec.Pt b = box.to();
            if (ScenePicker.boxHit(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()),
                    Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()),
                    mouseX, mouseY, view)) {
                return resolveMultiTip(box.hoverText());
            }
        }
        for (SceneSpec.Annotation annotation : spec.annotations()) {
            if (annotation instanceof SceneSpec.LineAnnotation line && !line.hoverText().isEmpty()) {
                double[] a = project(view, line.from());
                double[] b = project(view, line.to());
                if (distanceToSegment(mouseX, mouseY, a[0], a[1], b[0], b[1]) <= 4) {
                    return resolveTip(line.hoverText());
                }
            }
        }
        return "";
    }

    private static double distanceToSegment(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len2 = dx * dx + dy * dy;
        if (len2 <= 1e-9) {
            return Math.hypot(px - x1, py - y1);
        }
        double t = Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / len2));
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }

    /**
     * Rich multi-line tooltip components for the annotation under {@code (mouseX, mouseY)}, or an empty list when
     * none is hovered: when a {@link SceneSpec.BoxAnnotation} carries an explicit {@code label}, line 0 renders bold
     * and the body renders in muted grey; multi-line plain tooltips without a {@code label} keep normal styling.
     */
    public List<net.minecraft.network.chat.Component> hoverAnnotationLines(int mouseX, int mouseY) {
        if (lastW <= 0 || lastH <= 0 || annotationsEmpty()) {
            return List.of();
        }
        ScenePicker.View view = pickerView(lastX, lastY, lastW, lastH, lastScale);
        for (SceneSpec.BoxAnnotation box : boxes()) {
            if (box.hoverText().isEmpty()) {
                continue;
            }
            SceneSpec.Pt a = box.from();
            SceneSpec.Pt b = box.to();
            if (ScenePicker.boxHit(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()),
                    Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()),
                    mouseX, mouseY, view)) {
                List<net.minecraft.network.chat.Component> out = new ArrayList<>();
                boolean hasLabel = !box.label().isEmpty();
                if (hasLabel) {
                    out.add(net.minecraft.network.chat.Component.literal(resolveTip(box.label()))
                            .withStyle(net.minecraft.ChatFormatting.BOLD));
                }
                String body = !box.tooltip().isEmpty() ? box.tooltip() : box.text();
                if (!body.isEmpty()) {
                    for (String line : resolveMultiTip(body).split("\n")) {
                        if (!line.isBlank()) {
                            var comp = net.minecraft.network.chat.Component.literal(line.strip());
                            out.add(hasLabel ? comp.withStyle(net.minecraft.ChatFormatting.GRAY) : comp);
                        }
                    }
                }
                if (!out.isEmpty()) {
                    return out;
                }
            }
        }
        String raw = hoverAnnotation(mouseX, mouseY);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<net.minecraft.network.chat.Component> out = new ArrayList<>();
        for (String part : raw.split("\n")) {
            if (!part.isBlank()) {
                out.add(net.minecraft.network.chat.Component.literal(part.strip()));
            }
        }
        return out;
    }

    private static volatile java.util.function.Function<String, String> packTranslator;

    /** Registers the client model's pack translation lookup so scene titles and annotations read pack lang JSONs. */
    public static void setPackTranslator(@org.jetbrains.annotations.Nullable java.util.function.Function<String, String> fn) {
        packTranslator = fn;
    }

    /** Translates a scene title or annotation string via the synced guide lang map first, then Minecraft Language. */
    public static String translateKey(String tip) {
        return resolveTip(tip);
    }

    /** Translates each newline-separated piece independently so {@code label} and {@code text} keys both resolve. */
    private static String resolveMultiTip(String tip) {
        if (tip == null || tip.isEmpty()) {
            return "";
        }
        if (!tip.contains("\n")) {
            return resolveTip(tip);
        }
        String[] parts = tip.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(resolveTip(parts[i]));
        }
        return sb.toString();
    }

    /** A hover tip as written, translated via synced pack lang JSON first, else Minecraft Language. */
    private static String resolveTip(String tip) {
        if (tip == null || tip.isEmpty()) {
            return "";
        }
        var fn = packTranslator;
        if (fn != null) {
            try {
                String tr = fn.apply(tip);
                if (tr != null && !tr.isEmpty() && !tr.equals(tip)) {
                    return tr;
                }
            } catch (RuntimeException ignored) {
            }
        }
        try {
            if (net.minecraft.locale.Language.getInstance().has(tip)) {
                return net.minecraft.network.chat.Component.translatable(tip).getString();
            }
        } catch (RuntimeException ignored) {
            // no language loaded (tests): the words as written stand
        }
        return tip;
    }

    private static volatile int themeAccentColor = 0xFF5EC4FF;
    private static volatile boolean lightPaperTheme;

    /** Sets the active book theme accent colour used by box annotations that omit an explicit {@code color}. */
    public static void setThemeAccent(int argb) {
        if ((argb >>> 24) > 0) {
            themeAccentColor = argb;
        }
    }

    /** Sets both the active theme accent and whether the current surface is light paper (for pin contrast). */
    public static void setThemeStyle(int accentArgb, boolean light) {
        setThemeAccent(accentArgb);
        lightPaperTheme = light;
    }

    /** Normalized annotation display style ({@code "pins"}, {@code "wireframe"}, or {@code "hidden"}). */
    public String annotationStyle() {
        return AnnotationPinLayout.normalizeStyle(spec == null ? null : spec.annotationStyle());
    }

    /** Whether this scene renders numbered pins with single-box highlight on hover/pin (the v4.0.0 default). */
    public boolean usesAnnotationPins() {
        return "pins".equals(annotationStyle());
    }

    /** Interactive box annotations (non-empty hover text), in stable JSON order. */
    public List<SceneSpec.BoxAnnotation> interactiveBoxes() {
        if (spec == null || spec.annotations().isEmpty()) {
            return List.of();
        }
        List<SceneSpec.BoxAnnotation> out = new ArrayList<>();
        for (SceneSpec.Annotation annotation : spec.annotations()) {
            if (annotation instanceof SceneSpec.BoxAnnotation box && !box.hoverText().isEmpty()) {
                out.add(box);
            }
        }
        return out;
    }

    /** Whether this scene carries at least one interactive box annotation. */
    public boolean hasInteractiveAnnotations() {
        return !interactiveBoxes().isEmpty();
    }

    /** Placed 2D pins from the last render pass (Y-sliced hidden boxes excluded). */
    public List<AnnotationPinLayout.PlacedPin> placedAnnotationPins() {
        return lastPlacedPins;
    }

    private boolean isBoxVisibleNow(SceneSpec.BoxAnnotation box) {
        double y0 = Math.min(box.from().y(), box.to().y());
        double y1 = Math.max(box.from().y(), box.to().y());
        return AnnotationPinLayout.isBoxVisible(y0, y1, visibleMaxY, maxY, singleLayer);
    }

    /** External hover (e.g. from control-bar annotation pips); pass {@code -1} when not hovering a pip. */
    public void setExternalAnnotationHover(int index) {
        setExternalAnnotationHover(index, 0, 0, 0, 0);
    }

    /** External hover recording the pip rectangle so caption replacement can release hover once the pointer leaves. */
    public void setExternalAnnotationHover(int index, int pipX, int pipY, int pipW, int pipH) {
        externalHoveredAnnotationIndex = index;
        if (index >= 0 && pipW > 0 && pipH > 0) {
            lastPipX = pipX;
            lastPipY = pipY;
            lastPipW = pipW;
            lastPipH = pipH;
        } else {
            lastPipW = 0;
            lastPipH = 0;
        }
    }

    /** Releases a pip-initiated external hover as soon as the pointer leaves both the pip and the caption bar. */
    public void reconcileExternalHover(int mouseX, int mouseY) {
        if (externalHoveredAnnotationIndex < 0) {
            return;
        }
        boolean overPip = lastPipW > 0 && lastPipH > 0
                && mouseX >= lastPipX && mouseX < lastPipX + lastPipW
                && mouseY >= lastPipY && mouseY < lastPipY + lastPipH;
        if (!overPip && !isOverCaption(mouseX, mouseY)) {
            externalHoveredAnnotationIndex = -1;
            lastPipW = 0;
            lastPipH = 0;
        }
    }

    /** Records the active caption bar/band rectangle so click/hover handlers can block pass-through to the 3D view. */
    public void setCaptionBounds(int x, int y, int w, int h) {
        lastCaptionX = x;
        lastCaptionY = y;
        lastCaptionW = Math.max(0, w);
        lastCaptionH = Math.max(0, h);
    }

    /** Clears the active caption bounds when no caption is displayed. */
    public void clearCaptionBounds() {
        lastCaptionW = 0;
        lastCaptionH = 0;
    }

    /** Whether the pointer currently lies inside the rendered annotation caption bar/band. */
    public boolean isOverCaption(int mouseX, int mouseY) {
        return lastCaptionW > 0 && lastCaptionH > 0
                && mouseX >= lastCaptionX && mouseX < lastCaptionX + lastCaptionW
                && mouseY >= lastCaptionY && mouseY < lastCaptionY + lastCaptionH;
    }

    /** Currently pinned annotation index, or {@code -1}. */
    public int pinnedAnnotationIndex() {
        return pinnedAnnotationIndex;
    }

    /** Toggles click-pinned selection for {@code index} (clicking the same index unpins it). */
    public void togglePinnedAnnotation(int index) {
        if (index < 0) {
            pinnedAnnotationIndex = -1;
            return;
        }
        pinnedAnnotationIndex = (pinnedAnnotationIndex == index) ? -1 : index;
    }

    public void clearPinnedAnnotation() {
        pinnedAnnotationIndex = -1;
    }

    /**
     * Resolves the single currently active annotation index (external pip hover -> 3D pin/box hover -> click-pinned),
     * automatically suppressing indices that have been sliced away by the current Y layer range.
     */
    public int activeAnnotationIndex() {
        if (!usesAnnotationPins()) {
            return -1;
        }
        List<SceneSpec.BoxAnnotation> boxes = interactiveBoxes();
        int[] candidates = {externalHoveredAnnotationIndex, hoveredAnnotationIndex, pinnedAnnotationIndex};
        for (int idx : candidates) {
            if (idx >= 0 && idx < boxes.size() && isBoxVisibleNow(boxes.get(idx))) {
                return idx;
            }
        }
        return -1;
    }

    /** Updates 3D pin/box hover state from the pointer and returns the hovered annotation index (or {@code -1}). */
    public int updateAnnotationHover(int mouseX, int mouseY) {
        int hit = hitAnnotationAt(mouseX, mouseY);
        hoveredAnnotationIndex = hit;
        return hit;
    }

    /** Clears 3D pointer hover (called when the pointer leaves the scene frame). */
    public void clearAnnotationHover() {
        hoveredAnnotationIndex = -1;
    }

    /** Hit-tests placed numbered pins first, then visible interactive 3D boxes by ray intersection. */
    public int hitAnnotationAt(int mouseX, int mouseY) {
        if (!usesAnnotationPins() || lastW <= 0 || lastH <= 0 || lastScale <= 0) {
            return -1;
        }
        int pinHit = AnnotationPinLayout.hitTest(lastPlacedPins, mouseX, mouseY);
        if (pinHit >= 0) {
            return pinHit;
        }
        List<SceneSpec.BoxAnnotation> boxes = interactiveBoxes();
        if (boxes.isEmpty()) {
            return -1;
        }
        ScenePicker.View view = pickerView(lastX, lastY, lastW, lastH, lastScale);
        for (int i = 0; i < boxes.size(); i++) {
            SceneSpec.BoxAnnotation box = boxes.get(i);
            if (!isBoxVisibleNow(box)) {
                continue;
            }
            SceneSpec.Pt a = box.from();
            SceneSpec.Pt b = box.to();
            if (ScenePicker.boxHit(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()),
                    Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()),
                    mouseX, mouseY, view)) {
                return i;
            }
        }
        return -1;
    }

    /** Returns the resolved caption for the active hovered/pinned annotation, or {@code null} at rest. */
    @Nullable
    public AnnotationCaption activeAnnotationCaption() {
        int idx = activeAnnotationIndex();
        if (idx < 0) {
            return null;
        }
        List<SceneSpec.BoxAnnotation> boxes = interactiveBoxes();
        if (idx >= boxes.size()) {
            return null;
        }
        SceneSpec.BoxAnnotation box = boxes.get(idx);
        int number = idx + 1;
        for (AnnotationPinLayout.PlacedPin p : lastPlacedPins) {
            if (p.index() == idx) {
                number = p.number();
                break;
            }
        }
        String label = !box.label().isEmpty() ? resolveTip(box.label()) : "";
        String rawBody = !box.tooltip().isEmpty() ? box.tooltip() : box.text();
        String body = rawBody.isEmpty() ? "" : resolveMultiTip(rawBody);
        if (label.isEmpty() && body.contains("\n")) {
            int nl = body.indexOf('\n');
            label = body.substring(0, nl).strip();
            body = body.substring(nl + 1).strip();
        }
        int col = box.useThemeColor() ? themeAccentColor : colorOf(box.color());
        return new AnnotationCaption(idx, number, label, body, col, box.useThemeColor(), idx == pinnedAnnotationIndex);
    }

    /** {@code #RRGGBB} / {@code #AARRGGBB}, a named outline colour, or the annotation default. */
    static int colorOf(String color) {
        if (color == null || color.isBlank()) {
            return 0xFF5EC4FF;
        }
        String value = color.strip();
        if (value.startsWith("#")) {
            try {
                int rgb = Integer.parseInt(value.substring(1), 16);
                return value.length() == 7 ? 0xFF000000 | rgb : rgb;
            } catch (NumberFormatException notHex) {
                return 0xFF5EC4FF;
            }
        }
        return switch (value.toLowerCase(java.util.Locale.ROOT)) {
            case "black" -> 0xFF000000;
            case "white" -> 0xFFFFFFFF;
            case "red" -> 0xFFFF5555;
            case "green" -> 0xFF55FF55;
            case "yellow" -> 0xFFFFFF55;
            case "blue" -> 0xFF5555FF;
            case "orange" -> 0xFFFFAA00;
            case "purple", "magenta" -> 0xFFFF55FF;
            case "cyan", "aqua" -> 0xFF55FFFF;
            default -> 0xFF5EC4FF;
        };
    }

    private static String outlineColor(String color) {
        if (color == null || color.strip().startsWith("#")) {
            return color == null || color.isBlank() ? SceneSpec.DEFAULT_ANNOTATION_COLOR : color.strip();
        }
        return String.format(java.util.Locale.ROOT, "#%06X", colorOf(color) & 0xFFFFFF);
    }

    /** The annotations and outline frames over the blocks, in screen space, after the 3D draw. */
    private void drawAnnotations(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, double scale) {
        if (annotationsEmpty()) {
            lastPlacedPins = List.of();
            return;
        }
        String style = annotationStyle();
        if ("hidden".equals(style)) {
            lastPlacedPins = List.of();
            return;
        }
        ScenePicker.View view = pickerView(x, y, w, h, scale);
        if ("wireframe".equals(style)) {
            lastPlacedPins = List.of();
            for (SceneSpec.BoxAnnotation box : boxes()) {
                drawBox(g, view, box);
            }
            drawNonBoxAnnotations(g, view);
            return;
        }

        // Default "pins" style (v4.0.0 Pillar 3):
        // - Zero always-on rainbow wireframes or corner dots at rest.
        // - Non-interactive Outline steps and Line/Diamond annotations remain compatible.
        for (SceneSpec.Step step : spec.steps()) {
            if (step instanceof SceneSpec.Outline outline) {
                SceneSpec.Pos from = outline.area().min();
                SceneSpec.Pos to = outline.area().max();
                SceneSpec.BoxAnnotation ob = new SceneSpec.BoxAnnotation(
                        new SceneSpec.Pt(from.x(), from.y(), from.z()),
                        new SceneSpec.Pt(to.x() + 1, to.y() + 1, to.z() + 1),
                        outlineColor(outline.color()), "", "");
                if (isBoxVisibleNow(ob)) {
                    drawThinBoxOutline(g, view, ob, 0xCC000000 | (colorOf(ob.color()) & 0xFFFFFF));
                }
            }
        }
        drawNonBoxAnnotations(g, view);

        List<SceneSpec.BoxAnnotation> interactive = interactiveBoxes();
        int active = activeAnnotationIndex();
        if (active >= 0 && active < interactive.size()) {
            SceneSpec.BoxAnnotation activeBox = interactive.get(active);
            if (isBoxVisibleNow(activeBox)) {
                int baseCol = activeBox.useThemeColor() ? themeAccentColor : colorOf(activeBox.color());
                // Subtle translucent wash (alpha 0.18) over the projected box silhouette + 1px crisp outline (0.80)
                drawProjectedBoxWash(g, view, activeBox, 0x2E000000 | (baseCol & 0xFFFFFF));
                drawThinBoxOutline(g, view, activeBox, 0xCC000000 | (baseCol & 0xFFFFFF));
            }
        }

        List<AnnotationPinLayout.PinInput> inputs = new ArrayList<>(interactive.size());
        for (int i = 0; i < interactive.size(); i++) {
            SceneSpec.BoxAnnotation box = interactive.get(i);
            if (!isBoxVisibleNow(box)) {
                continue;
            }
            double cx = (box.from().x() + box.to().x()) * 0.5;
            double topY = Math.max(box.from().y(), box.to().y()) + 0.15;
            double cz = (box.from().z() + box.to().z()) * 0.5;
            double[] proj = ScenePicker.forwardProject(cx, topY, cz, view);
            int expColor = box.useThemeColor() ? themeAccentColor : colorOf(box.color());
            inputs.add(new AnnotationPinLayout.PinInput(i, proj[0], proj[1], expColor, box.useThemeColor()));
        }
        lastPlacedPins = AnnotationPinLayout.resolveCollisions(inputs, x, y, w, h);
        if (lastPlacedPins.isEmpty() || font == null) {
            return;
        }
        int leaderColor = (0x80 << 24) | (themeAccentColor & 0xFFFFFF);
        // Draw leaders behind pins, then inactive pins, then active pin on top
        for (AnnotationPinLayout.PlacedPin pin : lastPlacedPins) {
            if (pin.needsLeader()) {
                drawThinScreenLine(g, pin.anchorX(), pin.anchorY(), pin.centerX(), pin.centerY(), leaderColor);
                int ax = (int) Math.round(pin.anchorX());
                int ay = (int) Math.round(pin.anchorY());
                g.fill(ax - 1, ay - 1, ax + 2, ay + 2, 0xCC000000 | (themeAccentColor & 0xFFFFFF));
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            boolean wantActive = pass == 1;
            for (AnnotationPinLayout.PlacedPin pin : lastPlacedPins) {
                boolean isActive = pin.index() == active;
                if (isActive != wantActive) {
                    continue;
                }
                drawNumberedPin(g, font, pin, isActive);
            }
        }
    }

    private void drawNonBoxAnnotations(GuiGraphicsExtractor g, ScenePicker.View view) {
        for (SceneSpec.Annotation annotation : spec.annotations()) {
            if (annotation instanceof SceneSpec.LineAnnotation line) {
                double[] a = project(view, line.from());
                double[] b = project(view, line.to());
                drawScreenLine(g, a[0], a[1], b[0], b[1], colorOf(line.color()));
            } else if (annotation instanceof SceneSpec.DiamondAnnotation diamond) {
                double[] at = project(view, diamond.pos());
                drawDiamond(g, at[0], at[1], colorOf(diamond.color()));
            }
        }
    }

    /** Draws one rounded 13x13 numbered pin with unified theme rim and contrast-safe explicit colour dot. */
    private static void drawNumberedPin(GuiGraphicsExtractor g, Font font, AnnotationPinLayout.PlacedPin pin, boolean active) {
        int px = pin.x();
        int py = pin.y();
        int sz = pin.size();
        int accent = 0xFF000000 | (themeAccentColor & 0xFFFFFF);
        int fill;
        int rim;
        int textColor;
        if (active) {
            fill = accent;
            rim = lightPaperTheme ? 0xFF2B2016 : 0xFFFFFFFF;
            textColor = relativeLuminance(fill) > 0.42 ? 0xFF1A1410 : 0xFFFFFFFF;
        } else {
            fill = lightPaperTheme ? 0xF2F7EFE0 : 0xF0231E1A;
            rim = 0xD4000000 | (themeAccentColor & 0xFFFFFF);
            textColor = lightPaperTheme ? 0xFF2A2016 : 0xFFF4EFE6;
        }
        // Subtle 1px drop shadow under the pin
        g.fill(px + 2, py + sz, px + sz - 1, py + sz + 1, 0x44000000);
        // Rounded 13x13 fill (1px corner cut)
        g.fill(px + 1, py, px + sz - 1, py + sz, fill);
        g.fill(px, py + 1, px + sz, py + sz - 1, fill);
        // 1px rounded rim
        g.fill(px + 1, py, px + sz - 1, py + 1, rim);
        g.fill(px + 1, py + sz - 1, px + sz - 1, py + sz, rim);
        g.fill(px, py + 1, px + 1, py + sz - 1, rim);
        g.fill(px + sz - 1, py + 1, px + sz, py + sz - 1, rim);
        // Preserve explicit JSON semantic colour as a quiet inner colour dot while keeping rim/leader unified
        if (!pin.useThemeColor() && !active) {
            int dot = ensurePinDotContrast(pin.explicitColor(), fill);
            g.fill(px + sz - 4, py + sz - 4, px + sz - 2, py + sz - 2, dot);
        }
        String num = String.valueOf(pin.number());
        int nw = font.width(num);
        int tx = px + (sz - nw + 1) / 2;
        int ty = py + (sz - 8) / 2 + 1;
        g.text(font, num, tx, ty, textColor, false);
    }

    private static double relativeLuminance(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
    }

    private static int ensurePinDotContrast(int dotColor, int bgColor) {
        double bgL = relativeLuminance(bgColor);
        double dotL = relativeLuminance(dotColor);
        if (Math.abs(bgL - dotL) >= 0.22) {
            return 0xFF000000 | (dotColor & 0xFFFFFF);
        }
        // Nudge luminance slightly away from bg so the semantic dot stays legible on both paper and dark themes
        int r = (dotColor >> 16) & 0xFF;
        int g = (dotColor >> 8) & 0xFF;
        int b = dotColor & 0xFF;
        if (bgL > 0.5) {
            r = Math.max(0, (int) (r * 0.6));
            g = Math.max(0, (int) (g * 0.6));
            b = Math.max(0, (int) (b * 0.6));
        } else {
            r = Math.min(255, r + (255 - r) / 2);
            g = Math.min(255, g + (255 - g) / 2);
            b = Math.min(255, b + (255 - b) / 2);
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Scanline-fills the 2D convex hull of the active box's 8 projected corners for an even translucent wash. */
    private void drawProjectedBoxWash(GuiGraphicsExtractor g, ScenePicker.View view,
                                      SceneSpec.BoxAnnotation box, int fillColor) {
        SceneSpec.Pt a = box.from();
        SceneSpec.Pt b = box.to();
        double minX = Math.min(a.x(), b.x());
        double maxX = Math.max(a.x(), b.x());
        double minY = Math.min(a.y(), b.y());
        double maxY = Math.max(a.y(), b.y());
        double minZ = Math.min(a.z(), b.z());
        double maxZ = Math.max(a.z(), b.z());
        double[][] pts = new double[8][];
        for (int i = 0; i < 8; i++) {
            double cx = (i & 1) == 0 ? minX : maxX;
            double cy = (i & 2) == 0 ? minY : maxY;
            double cz = (i & 4) == 0 ? minZ : maxZ;
            pts[i] = ScenePicker.forwardProject(cx, cy, cz, view);
        }
        java.util.Arrays.sort(pts, (p1, p2) -> {
            int cx = Double.compare(p1[0], p2[0]);
            return cx != 0 ? cx : Double.compare(p1[1], p2[1]);
        });
        double[][] hull = new double[16][];
        int k = 0;
        for (double[] p : pts) {
            while (k >= 2 && cross2D(hull[k - 2], hull[k - 1], p) <= 0) {
                k--;
            }
            hull[k++] = p;
        }
        int lower = k + 1;
        for (int i = pts.length - 2; i >= 0; i--) {
            double[] p = pts[i];
            while (k >= lower && cross2D(hull[k - 2], hull[k - 1], p) <= 0) {
                k--;
            }
            hull[k++] = p;
        }
        int n = Math.max(0, k - 1);
        if (n < 3) {
            return;
        }
        double topD = Double.POSITIVE_INFINITY;
        double botD = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            topD = Math.min(topD, hull[i][1]);
            botD = Math.max(botD, hull[i][1]);
        }
        int yStart = (int) Math.ceil(topD);
        int yEnd = (int) Math.floor(botD);
        for (int py = yStart; py <= yEnd; py++) {
            double minIx = Double.POSITIVE_INFINITY;
            double maxIx = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                double[] p1 = hull[i];
                double[] p2 = hull[(i + 1) % n];
                double y1 = p1[1];
                double y2 = p2[1];
                if ((y1 <= py && y2 > py) || (y2 <= py && y1 > py)) {
                    double ix = p1[0] + (py - y1) * (p2[0] - p1[0]) / (y2 - y1);
                    minIx = Math.min(minIx, ix);
                    maxIx = Math.max(maxIx, ix);
                }
            }
            if (minIx <= maxIx) {
                int lx = (int) Math.round(minIx);
                int rx = (int) Math.round(maxIx);
                if (rx > lx) {
                    g.fill(lx, py, rx, py + 1, fillColor);
                }
            }
        }
    }

    private static double cross2D(double[] o, double[] a, double[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    /** Delicate 1px projected wireframe outline for the single active annotation box (no corner dots). */
    private void drawThinBoxOutline(GuiGraphicsExtractor g, ScenePicker.View view, SceneSpec.BoxAnnotation box, int color) {
        SceneSpec.Pt a = box.from();
        SceneSpec.Pt b = box.to();
        double minX = Math.min(a.x(), b.x());
        double maxX = Math.max(a.x(), b.x());
        double minY = Math.min(a.y(), b.y());
        double maxY = Math.max(a.y(), b.y());
        double minZ = Math.min(a.z(), b.z());
        double maxZ = Math.max(a.z(), b.z());
        double[][] corner = new double[8][];
        for (int i = 0; i < 8; i++) {
            double cx = (i & 1) == 0 ? minX : maxX;
            double cy = (i & 2) == 0 ? minY : maxY;
            double cz = (i & 4) == 0 ? minZ : maxZ;
            corner[i] = ScenePicker.forwardProject(cx, cy, cz, view);
        }
        int[][] edges = {{0, 1}, {0, 2}, {0, 4}, {1, 3}, {1, 5}, {2, 3}, {2, 6}, {3, 7}, {4, 5}, {4, 6}, {5, 7}, {6, 7}};
        for (int[] edge : edges) {
            drawThinScreenLine(g, corner[edge[0]][0], corner[edge[0]][1], corner[edge[1]][0], corner[edge[1]][1], color);
        }
    }

    /** True 1px screen-space line for calm annotation outlines and pin leader lines. */
    private static void drawThinScreenLine(GuiGraphicsExtractor g, double x1, double y1, double x2, double y2, int color) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double length = Math.hypot(dx, dy);
        int steps = Math.max(1, (int) Math.ceil(length));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            int px = (int) Math.round(x1 + dx * t);
            int py = (int) Math.round(y1 + dy * t);
            g.fill(px, py, px + 1, py + 1, color);
        }
    }

    private boolean annotationsEmpty() {
        if (!spec.annotations().isEmpty()) {
            return false;
        }
        for (SceneSpec.Step step : spec.steps()) {
            if (step instanceof SceneSpec.Outline) {
                return false;
            }
        }
        return true;
    }

    private void drawBox(GuiGraphicsExtractor g, ScenePicker.View view, SceneSpec.BoxAnnotation box) {
        SceneSpec.Pt a = box.from();
        SceneSpec.Pt b = box.to();
        double minX = Math.min(a.x(), b.x());
        double maxX = Math.max(a.x(), b.x());
        double minY = Math.min(a.y(), b.y());
        double maxY = Math.max(a.y(), b.y());
        double minZ = Math.min(a.z(), b.z());
        double maxZ = Math.max(a.z(), b.z());
        double[][] corner = new double[8][];
        for (int i = 0; i < 8; i++) {
            double cx = (i & 1) == 0 ? minX : maxX;
            double cy = (i & 2) == 0 ? minY : maxY;
            double cz = (i & 4) == 0 ? minZ : maxZ;
            corner[i] = ScenePicker.forwardProject(cx, cy, cz, view);
        }
        int color = box.useThemeColor()
                ? themeAccentColor
                : colorOf(box.color());
        int[][] edges = {{0, 1}, {0, 2}, {0, 4}, {1, 3}, {1, 5}, {2, 3}, {2, 6}, {3, 7}, {4, 5}, {4, 6}, {5, 7}, {6, 7}};
        for (int[] edge : edges) {
            drawScreenLine(g, corner[edge[0]][0], corner[edge[0]][1], corner[edge[1]][0], corner[edge[1]][1], color);
        }
        // Subtle crisp corner dots so delicate wireframe boxes read clearly against bright or busy blocks
        int accent = 0xCC000000 | (color & 0xFFFFFF);
        for (int i = 0; i < 8; i++) {
            int cx = (int) Math.round(corner[i][0]);
            int cy = (int) Math.round(corner[i][1]);
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, accent);
        }
    }

    /** A 1px line stepped between two screen points, drawn as 2x2 fills so it survives the GUI scale. */
    private static void drawScreenLine(GuiGraphicsExtractor g, double x1, double y1, double x2, double y2, int color) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double length = Math.hypot(dx, dy);
        int steps = Math.max(1, (int) Math.ceil(length));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            int px = (int) Math.round(x1 + dx * t);
            int py = (int) Math.round(y1 + dy * t);
            g.fill(px, py, px + 2, py + 2, color);
        }
    }

    /** A 7x7 diamond of {@code color} with a black edge one pixel wider around it. */
    private static void drawDiamond(GuiGraphicsExtractor g, double cx, double cy, int color) {
        drawDiamondAt(g, (int) Math.round(cx), (int) Math.round(cy), 4, 0xFF000000);
        drawDiamondAt(g, (int) Math.round(cx), (int) Math.round(cy), 3, color);
    }

    private static void drawDiamondAt(GuiGraphicsExtractor g, int cx, int cy, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = radius - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    /**
     * The blocks themselves: each visible block's item model at its projected centre, farthest first so nearer
     * blocks paint over farther ones, then a translucent cell wherever a fluid stands. A block with no item
     * falls back to a flat cell in its map colour, so the structure still reads.
     */
    private void drawScene(GuiGraphicsExtractor g, int x, int y, int w, int h, double scale) {
        ScenePicker.View view = pickerView(x, y, w, h, scale);
        List<Entry> visible = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            if (!inRange(entry.pos().getY())) {
                continue;
            }
            if (entry.state().getRenderShape() == RenderShape.INVISIBLE && entry.fluid().isEmpty()) {
                continue;
            }
            visible.add(entry);
        }
        // farthest first: the same ascending depth order the layered renderer used for translucent groups
        visible.sort(Comparator.comparingDouble(entry -> {
            BlockPos pos = entry.pos();
            double[] rotated = forwardRotate(pos.getX() + 0.5 - centerX, pos.getY() + 0.5 - centerY,
                    pos.getZ() + 0.5 - centerZ, yaw, pitch);
            return rotated[2];
        }));
        float blockPx = (float) scale;
        // Blocks and their fluids paint in one back-to-front pass: a fluid drawn in a separate pass over every
        // block would wash over nearer blocks it sits behind. On 26.x each block goes through its item model
        // (GuiGraphicsExtractor.item, a per-item PictureInPicture), which submits the item model's own layers
        // itself, so no render-type batching is needed here; a block-entity block is drawn once by that same
        // item path (26.x RenderShape has no ENTITYBLOCK_ANIMATED value, and this pipeline has no
        // block-entity renderer pass that could double-draw it).
        for (Entry entry : visible) {
            drawBlock(g, view, entry, blockPx);
            if (!entry.fluid().isEmpty()) {
                drawFluidCell(g, view, entry, blockPx);
            }
        }
    }

    /** The translucent cell a fluid stands as, painted at its block's projected centre. */
    private void drawFluidCell(GuiGraphicsExtractor g, ScenePicker.View view, Entry entry, float blockPx) {
        double[] at = ScenePicker.forwardProject(entry.pos().getX() + 0.5, entry.pos().getY() + 0.5,
                entry.pos().getZ() + 0.5, view);
        int half = Math.max(1, (int) Math.round(blockPx * 0.45));
        int px = (int) Math.round(at[0]);
        int py = (int) Math.round(at[1]);
        int color = (entry.fallbackColor() & 0x00FFFFFF) | 0xB3000000;
        g.fill(px - half, py - half, px + half, py + half, color);
    }

    private void drawBlock(GuiGraphicsExtractor g, ScenePicker.View view, Entry entry, float blockPx) {
        if (entry.state().getRenderShape() == RenderShape.INVISIBLE) {
            return;
        }
        double[] at = ScenePicker.forwardProject(entry.pos().getX() + 0.5, entry.pos().getY() + 0.5,
                entry.pos().getZ() + 0.5, view);
        if (!entry.stack().isEmpty()) {
            // the GUI item model leaves a small inset inside its 16px cell, so it is drawn a touch larger than
            // the cell: at the cell's own size neighbouring blocks showed a seam the tessellated scene never had
            float drawn = blockPx * 1.15f;
            float itemScale = drawn / 16f;
            g.pose().pushMatrix();
            g.pose().translate((float) at[0] - drawn / 2f, (float) at[1] - drawn / 2f);
            g.pose().scale(itemScale, itemScale);
            long packed = entry.pos().asLong();
            g.item(entry.stack(), 0, 0, (int) (packed ^ (packed >>> 32)));
            g.pose().popMatrix();
        } else {
            int half = Math.max(1, (int) Math.round(blockPx / 2f));
            int px = (int) Math.round(at[0]);
            int py = (int) Math.round(at[1]);
            g.fill(px - half, py - half, px + half, py + half, entry.fallbackColor());
        }
    }
}
