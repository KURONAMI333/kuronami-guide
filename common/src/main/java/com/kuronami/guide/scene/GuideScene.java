package com.kuronami.guide.scene;

import com.kuronami.guide.platform.ClientServices;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.FluidState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * One scene embedded in a guide page, drawn with the vanilla block renderer alone: the blocks of its JSON (and of
 * its optional structure file) sit in a {@link VirtualSceneLevel}, the frame turns them around their centre, and
 * each block is tessellated into the shared buffer source in render-layer order. There is no playback: a
 * {@code set_block} step folds into the final shape, every other step is skipped. The view can be dragged to
 * turn, cut down layer by layer, and clicked through (see {@link #pick(int, int)}).
 */
public final class GuideScene {

    private static final Logger LOG = LogUtils.getLogger();
    private static final Vector3f DIFFUSE_LIGHT_0 = new Vector3f(0.4F, -1.0F, 0.7F).normalize();
    private static final Vector3f DIFFUSE_LIGHT_1 = new Vector3f(-0.4F, -0.5F, 0.7F).normalize();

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

    private record Entry(BlockPos pos, BlockState state, FluidState fluid) {
    }

    /** One draw in a render-type batch: a block model, or a fluid, of one placed {@link Entry}. */
    private record DrawItem(Entry entry, boolean fluid) {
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
    private final RandomSource random = RandomSource.create();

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
            built.add(new Entry(pos, state, state.getFluidState()));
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
        ResourceLocation rl = ResourceLocation.tryParse(target);
        Minecraft mc = Minecraft.getInstance();
        if (rl == null || mc == null || mc.level == null) {
            return Optional.empty();
        }
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath(rl.getNamespace(),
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

    private static Optional<GuideScene> build(String target, ResourceLocation rl, SceneSpec spec) {
        Minecraft mc = Minecraft.getInstance();
        VirtualSceneLevel level = new VirtualSceneLevel();
        if (spec.hasStructure()) {
            ResourceLocation structureId = ResourceLocation.tryParse(spec.structure());
            if (structureId != null) {
                ResourceLocation file = ResourceLocation.fromNamespaceAndPath(structureId.getNamespace(),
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
        if (state.isAir() || state.getBlock().asItem() == net.minecraft.world.item.Items.AIR) {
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
            ItemStack stack = item == net.minecraft.world.item.Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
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
    public void renderView(GuiGraphics g, Font font, int x, int y, int w, float partialTicks, boolean shown) {
        renderView(g, font, x, y, w, partialTicks, shown, null);
    }

    /** The same draw with an explicit scissor rect {@code {x1, y1, x2, y2}} in screen coordinates (a blown-up
     *  spread book pushes its clip out through the fit scale); null frames the scene itself. */
    public void renderView(GuiGraphics g, Font font, int x, int y, int w, float partialTicks, boolean shown,
                           @org.jetbrains.annotations.Nullable int[] scissor) {
        renderView(g, font, x, y, w, shownHeight, partialTicks, shown, scissor);
    }

    /**
     * Non-mutating draw overload (v4.0.0 Pillar 2): renders into the layout-decided {@code frameH} without ever
     * modifying {@link #shownHeight}, so every downstream pass (hits, materials card, layer bar, annotation pins)
     * shares the exact same height in a single pass.
     */
    public void renderView(GuiGraphics g, Font font, int x, int y, int w, int frameH, float partialTicks,
                           boolean shown, @org.jetbrains.annotations.Nullable int[] scissor) {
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
        // anything queued by the page belongs to the page's projection; flush it before the frame's own begins
        g.flush();
        if (scissor != null && scissor.length == 4) {
            g.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
        } else {
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        }
        try {
            // the page draws flat panels at the GUI plane; whatever depth they wrote would cut the near half of the
            // scene away. Start the frame on a clean depth buffer, and hand one back to the page when done.
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            drawScene(g, x, y, w, h, lastScale, partialTicks);
            // annotations draw as 2D overlays after the 3D blocks; clear depth so the blocks do not occlude them
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            drawAnnotations(g, font, x, y, w, h, lastScale);
        } finally {
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            g.disableScissor();
        }
    }

    /**
     * Draws the scene into an explicit rectangle with no scissor, for the full-screen viewer: the caller owns
     * the rectangle (a wide area above the control bar), so the silhouette is fitted into it and never cut
     * at a frame edge. Picking reads back the same geometry as {@link #renderView}.
     */
    public void renderFullscreen(GuiGraphics g, Font font, int x, int y, int w, int h, float partialTicks) {
        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;
        lastScale = fitScale(w, h);
        if (w <= 0 || h <= 0 || entries.isEmpty()) {
            lastPlacedPins = List.of();
            return;
        }
        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        try {
            drawScene(g, x, y, w, h, lastScale, partialTicks);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            drawAnnotations(g, font, x, y, w, h, lastScale);
        } finally {
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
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
    @org.jetbrains.annotations.Nullable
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
    private void drawAnnotations(GuiGraphics g, Font font, int x, int y, int w, int h, double scale) {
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
                // 1px crisp outline at alpha 0.80 (pairs with the 3D 0.18 translucent faces drawn in drawScene)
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

    private void drawNonBoxAnnotations(GuiGraphics g, ScenePicker.View view) {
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
    private static void drawNumberedPin(GuiGraphics g, Font font, AnnotationPinLayout.PlacedPin pin, boolean active) {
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
        g.drawString(font, num, tx, ty, textColor, false);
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

    /** Delicate 1px projected wireframe outline for the single active annotation box (no corner dots). */
    private void drawThinBoxOutline(GuiGraphics g, ScenePicker.View view, SceneSpec.BoxAnnotation box, int color) {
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
    private static void drawThinScreenLine(GuiGraphics g, double x1, double y1, double x2, double y2, int color) {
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

    private void drawBox(GuiGraphics g, ScenePicker.View view, SceneSpec.BoxAnnotation box) {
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
    private static void drawScreenLine(GuiGraphics g, double x1, double y1, double x2, double y2, int color) {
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
    private static void drawDiamond(GuiGraphics g, double cx, double cy, int color) {
        drawDiamondAt(g, (int) Math.round(cx), (int) Math.round(cy), 4, 0xFF000000);
        drawDiamondAt(g, (int) Math.round(cx), (int) Math.round(cy), 3, color);
    }

    private static void drawDiamondAt(GuiGraphics g, int cx, int cy, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = radius - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    private void drawScene(GuiGraphics g, int x, int y, int w, int h, double scale, float partialTicks) {
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.backupProjectionMatrix();
        PoseStack pose = g.pose();
        RenderSystem.setupLevelDiffuseLighting(DIFFUSE_LIGHT_0, DIFFUSE_LIGHT_1);

        // The depth range fits this scene at this scale instead of a fixed near/far: a large structure, or the
        // same one zoomed in, reaches much farther toward the viewer than a small one, and a fixed range would
        // clip its near corner or squeeze its depth until faces z-fight. Only the projection's depth mapping
        // changes; the scene is centred at the depth the range was worked out for, in front of the GUI plane.
        float mvZ = RenderSystem.getModelViewMatrix().m32();
        SceneDepth.Depth depth = SceneDepth.compute(boundsMinX, boundsMaxX, minY, maxY, boundsMinZ, boundsMaxZ,
                scale, mvZ);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        projection.m22(-2.0f / (depth.zFar() - depth.zNear()));
        projection.m32(-(depth.zFar() + depth.zNear()) / (depth.zFar() - depth.zNear()));
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);

        pose.pushPose();
        try {
            pose.translate(x + w / 2.0, y + h / 2.0, depth.zCenter());
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.mulPose(new Matrix4f().scaling(1, -1, 1));
            pose.scale((float) scale, (float) scale, (float) scale);
            pose.translate(-centerX, -centerY, -centerZ);
            // The scene writes its own depth instead of leaving whatever the page left on: translucent blocks
            // must be depth-tested against the opaque ones drawn before them, not blended over them.
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            renderBlocks(pose, partialTicks);
            renderActiveAnnotationFaces(pose);
        } finally {
            pose.popPose();
            RenderSystem.disableDepthTest();
            RenderSystem.disableBlend();
            RenderSystem.restoreProjectionMatrix();
            Lighting.setupFor3DItems();
        }
    }

    private void renderBlocks(PoseStack pose, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        // One batch per render type, blocks and fluids together: a translucent block and the fluid inside it
        // share a type on some loaders and paint correctly only in one back-to-front pass. A block whose model
        // names several types registers under each; a block-entity block with a working renderer registers
        // under none, so the block entity below is not drawn twice (once as a model, once as itself).
        Map<RenderType, List<DrawItem>> groups = new LinkedHashMap<>();
        Map<BlockState, List<RenderType>> typeCache = new HashMap<>();
        var drawnSingles = new HashSet<Entry>();
        for (Entry entry : entries) {
            if (!inRange(entry.pos().getY())) {
                continue;
            }
            if (entry.state().getRenderShape() != RenderShape.INVISIBLE
                    && !(entry.state().getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED
                            && hasBlockEntityRenderer(entry.pos()))) {
                for (RenderType type : typeCache.computeIfAbsent(entry.state(),
                        state -> ClientServices.CLIENT_RENDER.blockRenderTypes(state, random))) {
                    groups.computeIfAbsent(type, t -> new ArrayList<>()).add(new DrawItem(entry, false));
                }
            }
            if (!entry.fluid().isEmpty()) {
                groups.computeIfAbsent(ItemBlockRenderTypes.getRenderLayer(entry.fluid()), type -> new ArrayList<>())
                        .add(new DrawItem(entry, true));
            }
        }
        ModelBlockRenderer.enableCaching();
        try {
            for (Map.Entry<RenderType, List<DrawItem>> group : sortedByLayer(groups)) {
                List<DrawItem> list = group.getValue();
                if (layerRank(group.getKey()) >= 4) {
                    sortBackToFront(list);
                }
                for (DrawItem item : list) {
                    if (item.fluid()) {
                        renderFluid(item.entry(), pose, buffer, dispatcher);
                    } else if (item.entry().state().getRenderShape() == RenderShape.MODEL) {
                        renderBlock(item.entry(), pose, buffer, dispatcher, group.getKey());
                    } else if (drawnSingles.add(item.entry())) {
                        // renderSingleBlock ignores the batch type, so an entry registered under several types
                        // must still draw only once
                        renderBlock(item.entry(), pose, buffer, dispatcher, group.getKey());
                    }
                }
                buffer.endBatch(group.getKey());
            }
            renderBlockEntities(pose, buffer, partialTick);
        } finally {
            ModelBlockRenderer.clearCache();
        }
        try {
            buffer.endBatch();
        } catch (RuntimeException ex) {
            LOG.warn("Guide scene: flushing the block buffer failed", ex);
        }
    }

    /** Draws subtle translucent faces (alpha 0.18) for ONLY the single hovered or click-pinned box annotation. */
    private void renderActiveAnnotationFaces(PoseStack pose) {
        int active = activeAnnotationIndex();
        if (active < 0) {
            return;
        }
        List<SceneSpec.BoxAnnotation> boxes = interactiveBoxes();
        if (active >= boxes.size()) {
            return;
        }
        SceneSpec.BoxAnnotation box = boxes.get(active);
        if (!isBoxVisibleNow(box)) {
            return;
        }
        int col = box.useThemeColor() ? themeAccentColor : colorOf(box.color());
        float r = ((col >> 16) & 0xFF) / 255f;
        float gr = ((col >> 8) & 0xFF) / 255f;
        float b = (col & 0xFF) / 255f;
        float a = 0.18f;
        double eps = 0.005;
        double minX = Math.min(box.from().x(), box.to().x()) - eps;
        double maxX = Math.max(box.from().x(), box.to().x()) + eps;
        double minY = Math.min(box.from().y(), box.to().y()) - eps;
        double maxY = Math.max(box.from().y(), box.to().y()) + eps;
        double minZ = Math.min(box.from().z(), box.to().z()) - eps;
        double maxZ = Math.max(box.from().z(), box.to().z()) + eps;
        MultiBufferSource.BufferSource buffer = Minecraft.getInstance().renderBuffers().bufferSource();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            VertexConsumer vc = buffer.getBuffer(RenderType.debugFilledBox());
            LevelRenderer.addChainedFilledBoxVertices(pose, vc, minX, minY, minZ, maxX, maxY, maxZ, r, gr, b, a);
            buffer.endBatch(RenderType.debugFilledBox());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
        }
    }

    /** Draws each shown block entity with its own renderer. One bad renderer skips its block only. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void renderBlockEntities(PoseStack pose, MultiBufferSource.BufferSource buffer, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        var dispatcher = mc.getBlockEntityRenderDispatcher();
        if (dispatcher == null) {
            return;
        }
        for (Map.Entry<BlockPos, BlockEntity> entry : level.blockEntities().entrySet()) {
            BlockPos pos = entry.getKey();
            if (!inRange(pos.getY()) || failedBlockEntities.contains(pos)) {
                continue;
            }
            BlockEntity be = entry.getValue();
            // A scene built before a world was joined had no level to load its saved data against: attach the
            // client level and apply the pending tag once, here, right before the renderer needs it.
            if (be.getLevel() == null && mc.level != null) {
                try {
                    be.setLevel(mc.level);
                    CompoundTag pending = level.blockEntityTags().get(pos);
                    if (pending != null) {
                        be.loadWithComponents(pending.copy(), mc.level.registryAccess());
                    }
                } catch (Throwable ex) {
                    if (failedBlockEntities.add(pos)) {
                        LOG.warn("Guide scene: block entity at {} could not be loaded: {}", pos, ex.toString());
                    }
                    continue;
                }
            }
            // The renderer gets its own stack seeded from the frame's: one that pushes without popping, or throws
            // mid-push, cannot corrupt the page's own pose.
            PoseStack local = new PoseStack();
            local.last().pose().set(pose.last().pose());
            local.last().normal().set(pose.last().normal());
            try {
                BlockEntityRenderer renderer = dispatcher.getRenderer(be);
                if (renderer != null) {
                    local.translate(pos.getX(), pos.getY(), pos.getZ());
                    renderer.render(be, partialTick, local, buffer, LightTexture.FULL_BRIGHT,
                            OverlayTexture.NO_OVERLAY);
                }
            } catch (Throwable ex) {
                if (failedBlockEntities.add(pos)) {
                    LOG.warn("Guide scene: block entity at {} could not be drawn: {}", pos, ex.toString());
                }
            }
        }
    }

    /** Whether the block entity at {@code pos} can be drawn by its own renderer right now (its model is then
     *  skipped, so the block is not drawn twice). A failed or missing renderer falls back to the model. */
    private boolean hasBlockEntityRenderer(BlockPos pos) {
        BlockEntity be = level.blockEntities().get(pos);
        if (be == null || failedBlockEntities.contains(pos)) {
            return false;
        }
        var dispatcher = Minecraft.getInstance().getBlockEntityRenderDispatcher();
        if (dispatcher == null) {
            return false;
        }
        try {
            return dispatcher.getRenderer(be) != null;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static List<Map.Entry<RenderType, List<DrawItem>>> sortedByLayer(Map<RenderType, List<DrawItem>> groups) {
        List<Map.Entry<RenderType, List<DrawItem>>> list = new ArrayList<>(groups.entrySet());
        list.sort(Comparator.comparingInt(entry -> layerRank(entry.getKey())));
        return list;
    }

    /** Opaque first, then cutout, then translucent; unknown custom layers fall back to translucent-side ordering. */
    private static int layerRank(RenderType type) {
        String name = type.toString();
        if (name.contains("solid")) {
            return 0;
        }
        if (name.contains("cutout_mipped")) {
            return 1;
        }
        if (name.contains("cutout")) {
            return 2;
        }
        if (name.contains("tripwire")) {
            return 3;
        }
        if (name.contains("translucent")) {
            return 4;
        }
        return 5;
    }

    /** Farthest first, so translucent layers paint over the ones behind them. */
    private void sortBackToFront(List<DrawItem> list) {
        list.sort(Comparator.comparingDouble(item -> {
            BlockPos pos = item.entry().pos();
            double[] rotated = forwardRotate(pos.getX() + 0.5 - centerX, pos.getY() + 0.5 - centerY,
                    pos.getZ() + 0.5 - centerZ, yaw, pitch);
            return rotated[2];
        }));
    }

    private void renderBlock(Entry entry, PoseStack pose, MultiBufferSource.BufferSource buffer,
                             BlockRenderDispatcher dispatcher, RenderType type) {
        BlockState state = entry.state();
        pose.pushPose();
        try {
            pose.translate(entry.pos().getX(), entry.pos().getY(), entry.pos().getZ());
            if (state.getRenderShape() == RenderShape.MODEL) {
                // the virtual level answers shade, tint and neighbour culling; brightness is full throughout
                ClientServices.CLIENT_RENDER.renderBatchedBlock(dispatcher, state, entry.pos(), level, pose,
                        buffer.getBuffer(type), true, random, type);
            } else {
                // block-entity blocks with no model of their own (chests and the like) go through the item model
                dispatcher.renderSingleBlock(state, pose, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            }
        } finally {
            pose.popPose();
        }
    }

    private void renderFluid(Entry entry, PoseStack pose, MultiBufferSource.BufferSource buffer,
                             BlockRenderDispatcher dispatcher) {
        pose.pushPose();
        try {
            // the liquid renderer writes section-relative offsets, so the pose goes to the section's corner
            BlockPos pos = entry.pos();
            pose.translate(pos.getX() - (pos.getX() & 15), pos.getY() - (pos.getY() & 15), pos.getZ() - (pos.getZ() & 15));
            // the liquid renderer writes section-relative offsets with no pose of its own, so the buffer goes
            // through a consumer that stamps this pose on every vertex it forwards
            VertexConsumer consumer = new PoseVertexConsumer(
                    buffer.getBuffer(ItemBlockRenderTypes.getRenderLayer(entry.fluid())), pose.last());
            dispatcher.renderLiquid(pos, level, consumer, entry.state(), entry.fluid());
        } finally {
            pose.popPose();
        }
    }
}
