package com.kuronami.guide.scene;

import com.kuronami.guide.scene.catnip.gui.UIRenderHelper;
import com.kuronami.guide.scene.catnip.render.DefaultSuperRenderTypeBuffer;
import com.kuronami.guide.scene.catnip.render.SuperRenderTypeBuffer;
import com.kuronami.guide.scene.ponder.api.PonderPalette;
import com.kuronami.guide.scene.ponder.api.level.PonderLevel;
import com.kuronami.guide.scene.ponder.api.scene.Selection;
import com.kuronami.guide.scene.ponder.api.scene.SceneBuilder;
import com.kuronami.guide.scene.ponder.api.scene.SceneBuildingUtil;
import com.kuronami.guide.scene.ponder.api.element.TextElementBuilder;
import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * One scene embedded in a guide page: built from its JSON, played tick by tick, drawn into a frame on the page with a
 * row of controls (back, replay, next) and a progress bar under it. The drawing follows Ponder's PonderUI#renderScene,
 * sized to the frame instead of the whole screen.
 */
public final class GuideScene {

    private static final Logger LOG = LogUtils.getLogger();
    private static final Vector3f DIFFUSE_LIGHT_0 = new Vector3f(0.4F, -1.0F, 0.7F).normalize();
    private static final Vector3f DIFFUSE_LIGHT_1 = new Vector3f(-0.4F, -0.5F, 0.7F).normalize();

    /** Height of the control row under the frame. */
    public static final int CONTROLS = 20;

    /** The smallest frame a page may squeeze a scene into; below this the blocks are too small to read. */
    public static final int MIN_FRAME = 60;

    private final String id;
    private final PonderScene scene;
    private final int frameHeight;
    private final float specScale;
    private final int size;
    private final boolean staticScene;
    private int shownHeight;
    private boolean visible;

    private GuideScene(String id, PonderScene scene, int frameHeight, float specScale, int size, boolean staticScene) {
        this.id = id;
        this.scene = scene;
        this.frameHeight = frameHeight;
        this.specScale = specScale;
        this.size = size;
        this.staticScene = staticScene;
        this.shownHeight = frameHeight;
    }

    /**
     * Fits the frame and its controls to the page, so the controls are on screen when the window is small or the GUI
     * scale large. {@code below} is the room under the scene's top with the page scrolled to the start, {@code view}
     * the whole visible height. A scene that starts in the upper half of the first view takes the room under it, so
     * the frame and its controls show without scrolling; one further down fits the whole view and is reached by
     * scrolling. The view is scaled down by the same ratio, and the frame never grows past the height the scene asks
     * for.
     */
    public void fitTo(int below, int view) {
        int room = below * 2 >= view ? below : view;
        shownHeight = Math.max(MIN_FRAME, Math.min(frameHeight, room - CONTROLS));
    }

    /** The scene's id as written in the page ({@code ns:path}). */
    public String id() {
        return id;
    }

    /** Height the scene takes on the page: the frame and, only when it plays, the control row. */
    public int height() {
        return shownHeight + (staticScene ? 0 : CONTROLS);
    }

    /** Whether the scene plays its steps; a diagram with no steps (or {@code "static": true}) does not. */
    public boolean hasPlayback() {
        return !staticScene;
    }

    /**
     * Reads {@code assets/<ns>/kuronami_guide/scenes/<path>.json} and builds the scene. Empty when the file is missing,
     * unreadable, or has no blocks; problems with single blocks or steps are logged and those parts left out.
     */
    public static Optional<GuideScene> load(String target) {
        ResourceLocation rl = ResourceLocation.tryParse(target);
        Minecraft mc = Minecraft.getInstance();
        if (rl == null || mc.level == null) {
            return Optional.empty();
        }
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath(rl.getNamespace(),
                "kuronami_guide/scenes/" + rl.getPath() + ".json");
        Optional<Resource> res = mc.getResourceManager().getResource(file);
        if (res.isEmpty()) {
            LOG.warn("Guide scene {} not found at {}", target, file);
            return Optional.empty();
        }
        SceneSpec.Result parsed;
        try (Reader reader = res.get().openAsReader()) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            for (int n; (n = reader.read(buf)) > 0; ) {
                sb.append(buf, 0, n);
            }
            parsed = SceneSpec.parse(sb.toString());
        } catch (IOException e) {
            LOG.warn("Guide scene {} could not be read", target, e);
            return Optional.empty();
        }
        for (String error : parsed.errors()) {
            LOG.warn("Guide scene {}: {}", target, error);
        }
        if (!parsed.ok()) {
            return Optional.empty();
        }
        try {
            return Optional.of(build(target, rl, parsed.spec()));
        } catch (RuntimeException e) {
            LOG.warn("Guide scene {} could not be built", target, e);
            return Optional.empty();
        }
    }

    private static GuideScene build(String target, ResourceLocation rl, SceneSpec spec) {
        Minecraft mc = Minecraft.getInstance();
        PonderLevel world = new PonderLevel(BlockPos.ZERO, mc.level);
        for (SceneSpec.Fill fill : spec.blocks()) {
            BlockState state = state(target, fill.state());
            if (state == null) {
                continue;
            }
            SceneSpec.Pos a = fill.area().min();
            SceneSpec.Pos b = fill.area().max();
            for (int x = a.x(); x <= b.x(); x++) {
                for (int y = a.y(); y <= b.y(); y++) {
                    for (int z = a.z(); z <= b.z(); z++) {
                        world.setBlock(new BlockPos(x, y, z), state, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        world.createBackup();

        PonderScene scene = new PonderScene(world, rl.getNamespace(), rl);
        SceneBuilder builder = scene.builder();
        SceneBuildingUtil util = scene.getSceneBuildingUtil();
        builder.title(rl.getPath().replace('/', '.'), spec.title());
        builder.configureBasePlate(0, 0, spec.size());
        // the frame's own scale is set every draw (renderView); the spec's value only multiplies it
        builder.scaleSceneView(spec.scale());
        if (spec.isStatic()) {
            // a diagram stands finished from the first frame: the plate and every block, then fast-forward
            builder.showBasePlate();
            for (SceneSpec.Fill fill : spec.blocks()) {
                builder.world().showSection(select(util, fill.area()), Direction.UP);
            }
        } else {
            for (SceneSpec.Step step : spec.steps()) {
                add(target, builder, util, step);
            }
        }
        builder.markAsFinished();
        scene.begin();
        if (spec.isStatic()) {
            scene.getTransform().xRotation.setValue(-30 + spec.pitch());
            scene.getTransform().yRotation.setValue(-35 + spec.yaw());
            scene.seekToTime(Integer.MAX_VALUE);
        }
        return new GuideScene(target, scene, spec.height(), spec.scale(), spec.size(), spec.isStatic());
    }

    private static void add(String target, SceneBuilder b, SceneBuildingUtil util, SceneSpec.Step step) {
        switch (step) {
            case SceneSpec.ShowBase s -> b.showBasePlate();
            case SceneSpec.Show s -> b.world().showSection(select(util, s.area()), direction(s.side()));
            case SceneSpec.Hide s -> b.world().hideSection(select(util, s.area()), direction(s.side()));
            case SceneSpec.Wait s -> b.idle(s.ticks());
            case SceneSpec.Keyframe s -> b.addKeyframe();
            case SceneSpec.RotateCamera s -> b.rotateCameraY(s.degrees());
            case SceneSpec.Redstone s -> b.world().toggleRedstonePower(select(util, s.area()));
            case SceneSpec.SetBlock s -> {
                BlockState state = state(target, s.state());
                if (state != null) {
                    b.world().setBlocks(select(util, s.area()), state, false);
                }
            }
            case SceneSpec.Outline s -> b.overlay().showOutline(palette(s.color()), new Object(),
                    select(util, s.area()), s.ticks());
            case SceneSpec.Sound s -> {
                ResourceLocation sound = ResourceLocation.tryParse(s.sound());
                if (sound == null) {
                    LOG.warn("Guide scene {}: bad sound id {}", target, s.sound());
                } else {
                    b.addInstruction(new SoundInstruction(sound, s.volume(), s.pitch()));
                }
            }
            case SceneSpec.Text s -> {
                TextElementBuilder text = b.overlay().showText(s.ticks()).text(s.text()).colored(palette(s.color()));
                if (s.at() != null) {
                    BlockPos pos = new BlockPos(s.at().x(), s.at().y(), s.at().z());
                    text.pointAt(util.vector().blockSurface(pos, Direction.WEST)).placeNearTarget();
                } else {
                    text.independent();
                }
                if (s.keyframe()) {
                    text.attachKeyFrame();
                }
            }
        }
    }

    private static Selection select(SceneBuildingUtil util, SceneSpec.Area area) {
        SceneSpec.Pos a = area.min();
        SceneSpec.Pos c = area.max();
        return util.select().fromTo(a.x(), a.y(), a.z(), c.x(), c.y(), c.z());
    }

    private static Direction direction(String side) {
        Direction d = Direction.byName(side);
        return d == null ? Direction.DOWN : d;
    }

    private static PonderPalette palette(String color) {
        try {
            return PonderPalette.valueOf(color.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return PonderPalette.WHITE;
        }
    }

    private static BlockState state(String target, String text) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (CommandSyntaxException e) {
            LOG.warn("Guide scene {}: bad block state {}: {}", target, text, e.getMessage());
            return null;
        }
    }

    /** Advances the scene by one game tick while it was on screen in the last frame. */
    public void tick() {
        if (staticScene || !visible || scene.isFinished()) {
            return;
        }
        SceneUi.sceneTicks++;
        scene.tick();
    }

    /**
     * Turns the view by a pointer drag in the frame: {@code dx} around the vertical axis, {@code dy} up and down. Only
     * a scene drawn on the page takes the drag.
     */
    public void drag(double dx, double dy) {
        com.kuronami.guide.scene.ponder.foundation.PonderScene.SceneTransform transform = scene.getTransform();
        transform.yRotation.setValue(transform.yRotation.getValue() + dx * 0.6);
        float pitch = transform.xRotation.getValue() + (float) (dy * 0.4);
        transform.xRotation.setValue(Math.max(-80, Math.min(15, pitch)));
    }

    /** Jumps back to the start of the current part (or the part before, when already at its start). */
    public void back() {
        int now = scene.getCurrentTime();
        int target = 0;
        for (int i = 0; i < scene.getKeyframeCount(); i++) {
            int k = scene.getKeyframeTime(i);
            if (k < now - 10) {
                target = Math.max(target, k);
            }
        }
        seek(target);
    }

    /** Jumps to the next part, or to the end when there is none. */
    public void next() {
        int now = scene.getCurrentTime();
        int target = scene.getTotalTime();
        for (int i = 0; i < scene.getKeyframeCount(); i++) {
            int k = scene.getKeyframeTime(i);
            if (k > now) {
                target = Math.min(target, k);
            }
        }
        seek(target);
    }

    /** Plays the scene again from the start. */
    public void replay() {
        seek(0);
    }

    private void seek(int time) {
        SoundInstruction.silent = true;
        try {
            if (time < scene.getCurrentTime() || scene.isFinished() && time < scene.getTotalTime()) {
                scene.begin();
            }
            scene.seekToTime(time);
        } finally {
            SoundInstruction.silent = false;
        }
    }

    /**
     * Draws the scene into its frame at {@code x, y}, {@code w} wide and {@link #frameHeight()} tall. The frame's
     * panel and the controls under it belong to the page, which draws them in the book's own look. {@code shown} says
     * whether any of the scene is inside the page's visible area (only then does it keep playing).
     */
    public void renderView(GuiGraphics g, Font font, int x, int y, int w, float partialTicks, boolean shown) {
        visible = shown;
        int h = shownHeight;
        // the frame's size follows the window; keep ~10% breathing margin around tall structures
        float target = Math.min(w / 230f, h / 165f) * Math.min(1.32f, 6.6f / (size + 1));
        scene.setScaleFactor(target * specScale);
        if (!shown) {
            return;
        }
        float pt = scene.isFinished() ? 0 : partialTicks;
        SceneUi.scenePartialTicks = pt;
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        try {
            drawScene(g, x, y, w, h, pt);
            g.pose().pushPose();
            try {
                g.pose().translate(x, y, 0);
                scene.renderOverlay(frame(font, w, h), g, pt);
            } finally {
                g.pose().popPose();
            }
        } finally {
            g.disableScissor();
            SceneUi.scenePartialTicks = -1;
        }
    }

    /** Height of the frame the scene is drawn into, after {@link #fitTo}. */
    public int frameHeight() {
        return shownHeight;
    }

    /** How far the scene has played, from 0 to 1. */
    public float progress() {
        return Math.min(1f, scene.getCurrentTime() / (float) Math.max(1, scene.getTotalTime()));
    }

    /** Where each key frame sits along the scene, from 0 to 1. */
    public float[] keyframes() {
        int total = Math.max(1, scene.getTotalTime());
        float[] out = new float[scene.getKeyframeCount()];
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.min(1f, scene.getKeyframeTime(i) / (float) total);
        }
        return out;
    }

    private SceneScreen frame(Font font, int w, int h) {
        return new SceneScreen() {
            @Override
            public Font getFontRenderer() {
                return font;
            }

            @Override
            public int width() {
                return w;
            }

            @Override
            public int height() {
                return h;
            }
        };
    }

    /** Ponder's PonderUI#renderScene with the frame's size as the screen and without the slide between scenes. */
    private void drawScene(GuiGraphics g, int x, int y, int w, int h, float pt) {
        SuperRenderTypeBuffer buffer = DefaultSuperRenderTypeBuffer.getInstance();
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.backupProjectionMatrix();
        PoseStack poseStack = g.pose();
        RenderSystem.setupLevelDiffuseLighting(DIFFUSE_LIGHT_0, DIFFUSE_LIGHT_1);

        // has to be outside of the pose transforms, for vertex sorting (as in Ponder)
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        projection.translate(0, 0, 800);
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);

        poseStack.pushPose();
        try {
            poseStack.translate(x, y, -800);
            scene.getTransform().updateScreenParams(w, h, 0);
            scene.getTransform().apply(poseStack, pt);
            scene.getTransform().updateSceneRVE(pt);
            scene.renderScene(buffer, g, pt);
            buffer.draw();

            if (hasPlayback() && !scene.shouldHidePlatformShadow()) {
                RenderSystem.enableCull();
                poseStack.pushPose();
                poseStack.translate(scene.getBasePlateOffsetX(), 0, scene.getBasePlateOffsetZ());
                UIRenderHelper.flipForGuiRender(poseStack);
                for (int f = 0; f < 4; f++) {
                    poseStack.translate(scene.getBasePlateSize(), 0, 0);
                    poseStack.pushPose();
                    poseStack.translate(0, 0, 1 / 1024f);
                    g.fillGradient(0, 0, -scene.getBasePlateSize(), 4, 0, 0x66000000, 0x00000000);
                    poseStack.popPose();
                    poseStack.mulPose(Axis.YP.rotationDegrees(-90));
                }
                poseStack.popPose();
                RenderSystem.disableCull();
            }
        } finally {
            poseStack.popPose();
            RenderSystem.disableDepthTest();
            RenderSystem.restoreProjectionMatrix();
        }
    }
}
