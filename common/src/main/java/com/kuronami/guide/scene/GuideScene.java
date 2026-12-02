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
import com.kuronami.guide.scene.ponder.enums.PonderGuiTextures;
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
    private static final int ICON = 16;

    /** A control the reader can press: which one and where it was drawn this frame. */
    public enum Control { BACK, REPLAY, NEXT }

    public record Hit(Control control, int x, int y, int w, int h) {
    }

    private final String id;
    private final PonderScene scene;
    private final int frameHeight;
    private boolean visible;

    private GuideScene(String id, PonderScene scene, int frameHeight) {
        this.id = id;
        this.scene = scene;
        this.frameHeight = frameHeight;
    }

    /** The scene's id as written in the page ({@code ns:path}). */
    public String id() {
        return id;
    }

    /** Height the scene takes on the page: the frame and the control row. */
    public int height() {
        return frameHeight + CONTROLS;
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
        float fit = Math.min(1f, spec.height() / 230f) * Math.min(1f, 6f / (spec.size() + 1));
        builder.scaleSceneView(fit * spec.scale());
        for (SceneSpec.Step step : spec.steps()) {
            add(target, builder, util, step);
        }
        builder.markAsFinished();
        scene.begin();
        return new GuideScene(target, scene, spec.height());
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
        if (!visible || scene.isFinished()) {
            return;
        }
        SceneUi.sceneTicks++;
        scene.tick();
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
     * Draws the frame at {@code x, y} {@code w} wide, and the controls under it. {@code shown} says whether any of it is
     * inside the page's visible area (only then does the scene keep playing). Returns the controls drawn.
     */
    public List<Hit> render(GuiGraphics g, Font font, int x, int y, int w, int mouseX, int mouseY, float partialTicks,
                            boolean shown) {
        visible = shown;
        List<Hit> hits = new ArrayList<>();
        int h = frameHeight;
        g.fill(x, y, x + w, y + h, 0xff0f0f12);
        g.fill(x, y, x + w, y + 1, 0xff3a3a44);
        g.fill(x, y + h - 1, x + w, y + h, 0xff3a3a44);
        if (shown) {
            float pt = scene.isFinished() ? 0 : partialTicks;
            SceneUi.scenePartialTicks = pt;
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            try {
                drawScene(g, x, y, w, h, pt);
                g.pose().pushPose();
                g.pose().translate(x, y, 0);
                scene.renderOverlay(frame(font, w, h), g, pt);
                g.pose().popPose();
            } finally {
                g.disableScissor();
                SceneUi.scenePartialTicks = -1;
            }
        }

        int cy = y + h + 2;
        Control[] order = {Control.BACK, Control.REPLAY, Control.NEXT};
        PonderGuiTextures[] icons = {PonderGuiTextures.ICON_CONFIG_PREV, PonderGuiTextures.ICON_PONDER_REPLAY,
                PonderGuiTextures.ICON_CONFIG_NEXT};
        int cx = x;
        for (int i = 0; i < order.length; i++) {
            boolean hover = mouseX >= cx && mouseX < cx + ICON && mouseY >= cy && mouseY < cy + ICON;
            g.fill(cx, cy, cx + ICON, cy + ICON, hover ? 0x60ffffff : 0x30ffffff);
            icons[i].render(g, cx, cy);
            hits.add(new Hit(order[i], cx, cy, ICON, ICON));
            cx += ICON + 3;
        }
        int barX = cx + 4;
        int barW = Math.max(10, x + w - barX);
        int barY = cy + ICON / 2 - 1;
        g.fill(barX, barY, barX + barW, barY + 2, 0x40ffffff);
        int total = Math.max(1, scene.getTotalTime());
        int done = (int) (barW * Math.min(1f, scene.getCurrentTime() / (float) total));
        g.fill(barX, barY, barX + done, barY + 2, 0xffc6ffc9);
        for (int i = 0; i < scene.getKeyframeCount(); i++) {
            int kx = barX + (int) (barW * Math.min(1f, scene.getKeyframeTime(i) / (float) total));
            g.fill(kx, barY - 2, kx + 1, barY + 4, 0xffffffff);
        }
        return hits;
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

            if (!scene.shouldHidePlatformShadow()) {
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
