package com.kuronami.guide.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.kuronami.guide.block.TaskScreenBlock;
import com.kuronami.guide.block.TaskScreenBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Draws a task screen (2026-10-22, FTB Quests parity): a face colour, the quest and task names, the task icon and the
 * progress, all from the core block entity's synced binding and progress. The face lies in the screen's width/height
 * plane, so the same renderer works for all four sizes.
 */
public class TaskScreenRenderer implements BlockEntityRenderer<TaskScreenBlockEntity, TaskScreenRenderer.State> {
    public static class State extends BlockEntityRenderState {
        boolean has = false;
        float yRot;
        int size;
        int half;
        Component title;
        Component taskName;
        Component progressText;
        int progressColor;
        float progressFrac;
        ItemStackRenderState iconState;
        boolean hasTask;
    }

    private final ItemModelResolver itemModelResolver;
    private final Font font;

    public TaskScreenRenderer(BlockEntityRendererProvider.Context context) {
        this.itemModelResolver = context.itemModelResolver();
        this.font = context.font();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(TaskScreenBlockEntity screen, State state, float partialTick, Vec3 viewPos,
                                   ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderState.extractBase(screen, state, breakProgress);
        state.has = false;
        state.hasTask = false;
        if (Minecraft.getInstance().level == null
                || !(screen.getBlockState().getBlock() instanceof TaskScreenBlock block)) {
            return;
        }
        Direction facing = screen.getBlockState().getValue(TaskScreenBlock.FACING);
        int size = block.getSize();
        state.yRot = facing.toYRot();
        state.size = size;
        state.half = size / 2;

        ClientModel model = ClientProgress.model();
        ClientModel.Node node = (model != null && !screen.node().isEmpty())
                ? model.nodesByKey.get(screen.node()) : null;
        ClientModel.Task task = (node != null && screen.taskIndex() >= 0 && screen.taskIndex() < node.tasks.size())
                ? node.tasks.get(screen.taskIndex()) : null;

        if (task == null) {
            state.has = size > 1;
            return;
        }
        long target = Math.max(1, task.count);
        long progress = Math.min(screen.progress(), target);
        state.title = node.title;
        state.taskName = task.name();
        state.progressText = Component.literal(progress + " / " + target);
        state.progressColor = progress >= target ? Ui.ACCENT : Ui.TEXT;
        state.progressFrac = progress / (float) target;
        state.iconState = new ItemStackRenderState();
        itemModelResolver.updateForTopItem(state.iconState, task.icon(), ItemDisplayContext.GUI,
                screen.getLevel(), null, 0);
        state.hasTask = true;
        state.has = true;
    }

    /**
     * A 5x5 or 7x7 screen's core block can sit outside the frustum while its face is still in view; the screen is one
     * drawn surface, so it must not blink out when that block is culled.
     */
    @Override
    public boolean shouldRenderOffScreen() {
        return true;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (!state.has) {
            return;
        }
        int half = state.half;

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(new Matrix4f().rotation(Axis.YP.rotationDegrees(180.0F - state.yRot)));
        pose.translate(-0.5, -0.5, -0.5);
        // the aux blocks run from -half to half + 1 around the core (TaskScreenBlock.screenPositions), so the face
        // starts at the first aux column and grows upward from the core's bottom
        pose.translate(-half, 0.0F, -0.02F);
        pose.scale(half * 2.0F + 1.0F, half * 2.0F + 1.0F, 1.0F);

        collector.submitCustomGeometry(pose, RenderTypes.debugQuads(), (p, buffer) -> {
            face(buffer, p, 0.02F, 0.02F, 0.98F, 0.98F, Ui.PANEL_TRANSLUCENT);
            frame(buffer, p, Ui.HAIRLINE);
            if (state.hasTask) {
                face(buffer, p, 0.08F, 0.08F, 0.92F, 0.115F, Ui.DIVIDER);
                if (state.progressFrac > 0) {
                    face(buffer, p, 0.08F, 0.08F, 0.08F + 0.84F * state.progressFrac, 0.115F, Ui.ACCENT);
                }
            }
        });

        if (state.hasTask) {
            pose.translate(0.5, 0.45, 0.0F);
            pose.scale(0.35F, 0.35F, Math.max(0.05F, 0.2F * half));
            pose.mulPose(new Matrix4f().rotation(Axis.XP.rotationDegrees(180.0F)));
            state.iconState.submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
        }
        pose.popPose();

        if (state.hasTask) {
            text(font, pose, collector, state.yRot, state.title, 0.88F, 0.09F, state.size, Ui.DIM);
            text(font, pose, collector, state.yRot, state.taskName, 0.74F, 0.16F, state.size, Ui.BRIGHT);
            text(font, pose, collector, state.yRot, state.progressText, 0.26F, 0.13F, state.size, state.progressColor);
        }
    }

    /**
     * One line lying on the face: {@code y} runs 0..1 from the bottom of the face and the line is centred. It is
     * placed in the screen's own frame rather than the face's, so the glyphs keep their aspect whatever the size and
     * whichever way the screen faces.
     */
    private static void text(Font font, PoseStack pose, SubmitNodeCollector collector, float yRot, Component text,
                             float y, float textSize, int size, int color) {
        if (text == null || text.getString().isEmpty()) {
            return;
        }
        int width = font.width(text);
        float scale = textSize * size / 9.0F;
        if (width * scale > size * 0.9F) {
            scale = size * 0.9F / width;
        }
        pose.pushPose();
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(new Matrix4f().rotation(Axis.YP.rotationDegrees(180.0F - yRot)));
        pose.translate(0.0, y * size, -0.53F);
        pose.scale(-scale, -scale, -scale);
        collector.submitText(pose, -width / 2.0F, 0.0F, text.getVisualOrderText(), false,
                Font.DisplayMode.NORMAL, 0xF000F0, color, 0, 0);
        pose.popPose();
    }

    private static void face(VertexConsumer quads, PoseStack.Pose pose, float x1, float y1, float x2, float y2,
                             int color) {
        quads.addVertex(pose, x1, y1, 0).setColor(color);
        quads.addVertex(pose, x1, y2, 0).setColor(color);
        quads.addVertex(pose, x2, y2, 0).setColor(color);
        quads.addVertex(pose, x2, y1, 0).setColor(color);
    }

    private static void frame(VertexConsumer quads, PoseStack.Pose pose, int color) {
        face(quads, pose, 0.02F, 0.02F, 0.98F, 0.04F, color);
        face(quads, pose, 0.02F, 0.96F, 0.98F, 0.98F, color);
        face(quads, pose, 0.02F, 0.02F, 0.04F, 0.98F, color);
        face(quads, pose, 0.96F, 0.02F, 0.98F, 0.98F, color);
    }
}
