package com.kuronami.guide.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The 3D entity previews of an {@code {entity_view:...}} token: one client-side entity per id, created in the
 * client's own level and turned in a framed box. An id that cannot be made — unknown, or one whose renderer
 * throws — is remembered in {@link #FAILED} so the page simply shows the frame (and the spawn egg fallback the
 * screen draws) instead of failing every frame. The cache belongs to one level: a dimension change, or a
 * resource reload ({@link #clear()}), drops it with the old level.
 */
final class GuideEntityPreview {

    private static final Map<String, Entity> CACHE = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    /** The full-bright packed light the inventory screen renders its preview entity with. */
    private static final int LIGHT = 15728880;

    private static Level level;

    private GuideEntityPreview() {
    }

    /** The client entity for {@code id}, made once and kept; null when it cannot be made (now or ever). */
    @Nullable
    static Entity entityFor(String id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || id == null || id.isEmpty()) {
            return null;
        }
        if (level != mc.level) {
            CACHE.clear();
            FAILED.clear();
            level = mc.level;
        }
        if (FAILED.contains(id)) {
            return null;
        }
        Entity cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        try {
            var type = EntityType.byString(id);
            if (type.isEmpty()) {
                FAILED.add(id);
                return null;
            }
            Entity created = type.get().create(mc.level);
            if (created == null) {
                FAILED.add(id);
                return null;
            }
            CACHE.put(id, created);
            return created;
        } catch (Throwable t) {
            FAILED.add(id);
            return null;
        }
    }

    /** Drops every cached entity and failure, so a resource reload (F3+T) re-reads the world fresh. */
    static void clear() {
        CACHE.clear();
        FAILED.clear();
        level = null;
    }

    /**
     * Draws {@code entity} standing in the box at {@code x}/{@code y} ({@code w} by {@code h}), yawed by
     * {@code rotationDeg} and sized by an automatic fit times {@code scale}. The frame is clipped by a scissor:
     * {@code scissor}, when given, is the device-space {@code [x1,y1,x2,y2]} (the spread book's scaled rect);
     * otherwise the box itself is the clip. The entity's own rotations are set aside and put back, so a living
     * preview never turns the real one. Returns false when the draw failed, with {@code id} remembered as failed.
     */
    static boolean render(GuiGraphics g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor) {
        if (entity == null || w <= 0 || h <= 0) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return false;
        }
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        float bbW = Math.max(0.1f, entity.getBbWidth());
        float bbH = Math.max(0.1f, entity.getBbHeight());
        float fit = Math.min(w / (bbW * 2.2f), h / (bbH * 1.15f));
        float size = Math.max(1f, fit * Math.max(0.1f, scale));
        float cx = x + w / 2f;
        float anchorY = y + h - 2f - offset * size;

        float savedYRot = entity.getYRot();
        float savedXRot = entity.getXRot();
        float savedBody = 0f;
        float savedBodyO = 0f;
        float savedHead = 0f;
        float savedHeadO = 0f;
        boolean living = entity instanceof LivingEntity;
        if (entity instanceof LivingEntity le) {
            savedBody = le.yBodyRot;
            savedBodyO = le.yBodyRotO;
            savedHead = le.yHeadRot;
            savedHeadO = le.yHeadRotO;
        }
        PoseStack pose = g.pose();
        boolean pushed = false;
        boolean clipped = false;
        try {
            if (scissor != null && scissor.length == 4) {
                g.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
            } else {
                g.enableScissor(x, y, x + w, y + h);
            }
            clipped = true;
            if (living) {
                LivingEntity le = (LivingEntity) entity;
                le.yBodyRot = le.yBodyRotO = le.yHeadRot = le.yHeadRotO = 0f;
            }
            entity.setYRot(0f);
            entity.setXRot(0f);
            Quaternionf quat = new Quaternionf().rotateZ((float) Math.PI)
                    .rotateY(Mth.DEG_TO_RAD * rotationDeg);
            pose.pushPose();
            pushed = true;
            pose.translate(cx, anchorY, 50.0);
            pose.scale(size, size, -size);
            pose.mulPose(quat);
            dispatcher.overrideCameraOrientation(quat.conjugate());
            dispatcher.setRenderShadow(false);
            Lighting.setupForEntityInInventory();
            RenderSystem.runAsFancy(() -> dispatcher.render(entity, 0.0, 0.0, 0.0, 0f, 1f, pose,
                    g.bufferSource(), LIGHT));
            g.flush();
            return true;
        } catch (Throwable t) {
            if (id != null && !id.isEmpty()) {
                FAILED.add(id);
            }
            return false;
        } finally {
            if (pushed) {
                pose.popPose();
            }
            if (clipped) {
                g.disableScissor();
            }
            dispatcher.overrideCameraOrientation(null);
            dispatcher.setRenderShadow(true);
            Lighting.setupFor3DItems();
            entity.setYRot(savedYRot);
            entity.setXRot(savedXRot);
            if (entity instanceof LivingEntity le) {
                le.yBodyRot = savedBody;
                le.yBodyRotO = savedBodyO;
                le.yHeadRot = savedHead;
                le.yHeadRotO = savedHeadO;
            }
        }
    }

}
