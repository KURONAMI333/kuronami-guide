package com.kuronami.guide.scene;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    private record Entry(BlockPos pos, BlockState state, FluidState fluid, RenderType type) {
    }

    private final String id;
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

    // the geometry of the last draw, which pick() reads back
    private int lastX;
    private int lastY;
    private int lastW;
    private int lastH;
    private double lastScale = 1;

    private GuideScene(String id, VirtualSceneLevel level, int requestedHeight, float specScale,
                       float yaw, float pitch) {
        this.id = id;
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
            built.add(new Entry(pos, state, state.getFluidState(), renderTypeOf(state)));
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
        level.setVisibleMaxY(visibleMaxY);
    }

    private static RenderType renderTypeOf(BlockState state) {
        return state.getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED
                ? ItemBlockRenderTypes.getRenderType(state, false)
                : ItemBlockRenderTypes.getChunkRenderType(state);
    }

    /** Fits the frame (and the layer row, when there is one) to the room under it, as before. */
    public void fitTo(int below, int view) {
        int room = below * 2 >= view ? below : view;
        shownHeight = Math.max(MIN_FRAME, Math.min(requestedHeight, room - (hasLayers() ? CONTROLS : 0)));
    }

    /** The scene's id as written in the page ({@code ns:path}). */
    public String id() {
        return id;
    }

    /** Height the scene takes on the page: the frame and, only for a layered scene, its row. */
    public int height() {
        return shownHeight + (hasLayers() ? CONTROLS : 0);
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
        float yaw = -35 + spec.yaw();
        float pitch = -30 + spec.pitch();
        return Optional.of(new GuideScene(target, level, spec.height(), spec.scale(), yaw, pitch));
    }

    // ------------------------------------------------------------------ view

    /** Whether the scene spans more than one layer, so the layer row is worth showing. */
    public boolean hasLayers() {
        return minY < maxY;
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
        level.setVisibleMaxY(visibleMaxY);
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

    /** Returns the view to the angles the scene was written with. */
    public void resetView() {
        yaw = initialYaw;
        pitch = initialPitch;
    }

    /** The block under a screen point in the last draw, or null when the point is off the blocks. */
    public BlockState pick(int mouseX, int mouseY) {
        if (entries.isEmpty() || lastW <= 0 || lastH <= 0) {
            return null;
        }
        var view = new ScenePicker.View(centerX, centerY, centerZ, yaw, pitch, lastScale, lastX, lastY, lastW, lastH);
        var cells = new ArrayList<ScenePicker.Cell>(entries.size());
        for (Entry entry : entries) {
            if (entry.state().getRenderShape() == RenderShape.INVISIBLE && entry.fluid().isEmpty()) {
                continue;
            }
            BlockPos pos = entry.pos();
            cells.add(new ScenePicker.Cell(pos.getX(), pos.getY(), pos.getZ()));
        }
        return ScenePicker.pick(cells, visibleMaxY, mouseX, mouseY, view)
                .map(cell -> level.blocks().get(new BlockPos(cell.x(), cell.y(), cell.z()))).orElse(null);
    }

    // ------------------------------------------------------------------ drawing

    /**
     * Draws the scene into its frame at {@code x, y}, {@code w} wide and {@link #frameHeight()} tall.
     * {@code shown} says whether any of the scene is inside the page's visible area.
     */
    public void renderView(GuiGraphics g, Font font, int x, int y, int w, float partialTicks, boolean shown) {
        int h = shownHeight;
        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;
        lastScale = fitScale(w, h);
        if (!shown || entries.isEmpty()) {
            return;
        }
        // anything queued by the page belongs to the page's projection; flush it before the frame's own begins
        g.flush();
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        try {
            // the page draws flat panels at the GUI plane; whatever depth they wrote would cut the near half of the
            // scene away. Start the frame on a clean depth buffer, and hand one back to the page when done.
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            drawScene(g, x, y, w, h, lastScale);
        } finally {
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            g.disableScissor();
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
        return scale * specScale;
    }

    /** The draw rotation (flip Y, then yaw, then pitch) applied to a scene-space vector. */
    static double[] forwardRotate(double x, double y, double z, float yawDegrees, float pitchDegrees) {
        double flippedY = -y;
        double yaw = Math.toRadians(yawDegrees);
        double cosY = Math.cos(yaw);
        double sinY = Math.sin(yaw);
        double x2 = cosY * x + sinY * z;
        double z2 = -sinY * x + cosY * z;
        double pitch = Math.toRadians(pitchDegrees);
        double cosP = Math.cos(pitch);
        double sinP = Math.sin(pitch);
        double y3 = cosP * flippedY - sinP * z2;
        double z3 = sinP * flippedY + cosP * z2;
        return new double[]{x2, y3, z3};
    }

    private void drawScene(GuiGraphics g, int x, int y, int w, int h, double scale) {
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.backupProjectionMatrix();
        PoseStack pose = g.pose();
        RenderSystem.setupLevelDiffuseLighting(DIFFUSE_LIGHT_0, DIFFUSE_LIGHT_1);

        // outside the pose transforms, for vertex sorting (the frame sits 800 in front of the GUI plane)
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        projection.translate(0, 0, 800);
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);

        pose.pushPose();
        try {
            pose.translate(x, y, -800);
            // lifted off the GUI plane so the near blocks are not clipped by the panels the page drew at z=0
            pose.translate(w / 2.0, h / 2.0, 200);
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.mulPose(new Matrix4f().scaling(1, -1, 1));
            pose.scale((float) scale, (float) scale, (float) scale);
            pose.translate(-centerX, -centerY, -centerZ);
            renderBlocks(pose);
        } finally {
            pose.popPose();
            RenderSystem.disableDepthTest();
            RenderSystem.disableBlend();
            RenderSystem.restoreProjectionMatrix();
            Lighting.setupFor3DItems();
        }
    }

    private void renderBlocks(PoseStack pose) {
        Minecraft mc = Minecraft.getInstance();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        Map<RenderType, List<Entry>> models = new LinkedHashMap<>();
        Map<RenderType, List<Entry>> fluids = new LinkedHashMap<>();
        for (Entry entry : entries) {
            if (entry.pos().getY() > visibleMaxY) {
                continue;
            }
            if (entry.state().getRenderShape() != RenderShape.INVISIBLE) {
                models.computeIfAbsent(entry.type(), type -> new ArrayList<>()).add(entry);
            }
            if (!entry.fluid().isEmpty()) {
                fluids.computeIfAbsent(ItemBlockRenderTypes.getRenderLayer(entry.fluid()), type -> new ArrayList<>())
                        .add(entry);
            }
        }
        ModelBlockRenderer.enableCaching();
        try {
            for (Map.Entry<RenderType, List<Entry>> group : sortedByLayer(models)) {
                List<Entry> list = group.getValue();
                if (layerRank(group.getKey()) >= 4) {
                    sortBackToFront(list);
                }
                for (Entry entry : list) {
                    renderBlock(entry, pose, buffer, dispatcher);
                }
                buffer.endBatch(group.getKey());
            }
            for (Map.Entry<RenderType, List<Entry>> group : sortedByLayer(fluids)) {
                List<Entry> list = group.getValue();
                if (layerRank(group.getKey()) >= 4) {
                    sortBackToFront(list);
                }
                for (Entry entry : list) {
                    renderFluid(entry, pose, buffer, dispatcher);
                }
                buffer.endBatch(group.getKey());
            }
        } finally {
            ModelBlockRenderer.clearCache();
        }
        buffer.endBatch();
    }

    private static List<Map.Entry<RenderType, List<Entry>>> sortedByLayer(Map<RenderType, List<Entry>> groups) {
        List<Map.Entry<RenderType, List<Entry>>> list = new ArrayList<>(groups.entrySet());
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
    private void sortBackToFront(List<Entry> list) {
        list.sort(Comparator.comparingDouble(entry -> {
            BlockPos pos = entry.pos();
            double[] rotated = forwardRotate(pos.getX() + 0.5 - centerX, pos.getY() + 0.5 - centerY,
                    pos.getZ() + 0.5 - centerZ, yaw, pitch);
            return rotated[2];
        }));
    }

    private void renderBlock(Entry entry, PoseStack pose, MultiBufferSource.BufferSource buffer,
                             BlockRenderDispatcher dispatcher) {
        BlockState state = entry.state();
        pose.pushPose();
        try {
            pose.translate(entry.pos().getX(), entry.pos().getY(), entry.pos().getZ());
            if (state.getRenderShape() == RenderShape.MODEL) {
                // the virtual level answers shade, tint and neighbour culling; brightness is full throughout
                dispatcher.renderBatched(state, entry.pos(), level, pose, buffer.getBuffer(entry.type()), true, random);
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
            dispatcher.renderLiquid(pos, level, buffer.getBuffer(ItemBlockRenderTypes.getRenderLayer(entry.fluid())),
                    entry.state(), entry.fluid());
        } finally {
            pose.popPose();
        }
    }
}
