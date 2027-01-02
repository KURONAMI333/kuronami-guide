package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.client.EntityPreviewContext;
import com.kuronami.guide.api.client.GuideClientApi;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.TagParser;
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
 * The 3D entity previews of an {@code {entity_view:...}} token: one client-side entity per id (and its dressing
 * NBT, when the token carries any), created in the
 * client's own level and turned in a framed box. An id that cannot be made — unknown, or one whose renderer
 * throws — is remembered in {@link #FAILED} so the page simply shows the frame (and the spawn egg fallback the
 * screen draws) instead of failing every frame. The cache belongs to one level: a dimension change, or a
 * resource reload ({@link #clear()}), drops it with the old level.
 */
final class GuideEntityPreview {

    private static final Map<String, Entity> CACHE = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    /** Cache keys whose NBT already failed to apply once, so the warning is logged once, not every frame. */
    private static final Set<String> WARNED = new HashSet<>();
    /** The full-bright packed light the inventory screen renders its preview entity with. */
    private static final int LIGHT = 15728880;
    /** Default deep-ink silhouette tint ({@code #1A1715}). */
    static final int DEFAULT_SILHOUETTE_TINT = 0xFF1A1715;
    /** Default sumi-wash ink tint ({@code #4A423A}). */
    static final int DEFAULT_INK_TINT = 0xFF4A423A;

    private static Level level;

    private GuideEntityPreview() {
    }

    /** The cache key of one preview: the plain id, or the id with its dressing NBT when it carries any. */
    static String cacheKey(String id, @Nullable String nbt) {
        return nbt == null || nbt.isEmpty() ? id : id + "#" + nbt;
    }

    /** The client entity for {@code id}, made once and kept; null when it cannot be made (now or ever). */
    @Nullable
    static Entity entityFor(String id) {
        return entityFor(id, null);
    }

    /**
     * The client entity for {@code id} dressed with {@code nbt} when it carries any (an imported Patchouli entity
     * page's {@code {ArmorItems:[...]}}), made once per id-and-NBT and kept. NBT that will not parse or apply logs
     * one warning and falls back to the plain entity.
     */
    @Nullable
    static Entity entityFor(String id, @Nullable String nbt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || id == null || id.isEmpty()) {
            return null;
        }
        if (level != mc.level) {
            CACHE.clear();
            FAILED.clear();
            WARNED.clear();
            level = mc.level;
        }
        String key = cacheKey(id, nbt);
        if (FAILED.contains(key)) {
            return null;
        }
        Entity cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            var type = EntityType.byString(id);
            if (type.isEmpty()) {
                FAILED.add(key);
                return null;
            }
            Entity created = type.get().create(mc.level);
            if (created == null) {
                FAILED.add(key);
                return null;
            }
            if (nbt != null && !nbt.isEmpty()) {
                applyNbt(created, nbt, key);
            }
            CACHE.put(key, created);
            return created;
        } catch (Throwable t) {
            FAILED.add(key);
            return null;
        }
    }

    /** Loads one preview entity's dressing NBT onto it; a failure warns once and leaves the plain entity. */
    private static void applyNbt(Entity entity, String nbt, String key) {
        try {
            entity.load(TagParser.parseTag(nbt));
        } catch (Throwable t) {
            if (WARNED.add(key)) {
                Constants.LOG.warn("Guide entity {} NBT could not be applied: {}", key, t.toString());
            }
        }
    }

    /** Drops every cached entity and failure, so a resource reload (F3+T) re-reads the world fresh. */
    static void clear() {
        CACHE.clear();
        FAILED.clear();
        WARNED.clear();
        level = null;
        GuideModelStage.clear();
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
        return render(g, entity, id, x, y, w, h, scale, rotationDeg, offset, scissor, "normal", null);
    }

    /**
     * Draws {@code entity} with an optional visual {@code style} ({@code "normal"}, {@code "silhouette"},
     * {@code "ink"}) and optional ARGB {@code tint}. Normal rendering with no tint keeps the exact vanilla path;
     * silhouette/ink/tint wrap {@code g.bufferSource()} in a lightweight {@link TintedBufferSource} so vanilla and
     * complex animated models alike render cleanly in ink or silhouette.
     */
    static boolean render(GuiGraphics g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor,
                          @Nullable String style, @Nullable Integer tint) {
        return render(g, entity, id, x, y, w, h, scale, rotationDeg, offset, scissor, style, tint, null);
    }

    /**
     * Draws {@code entity} with AABB-based automatic bounding fit (filling ~78% of the stage regardless of tiny or
     * boss size), optional {@code style}/{@code tint}, and optional {@link EntityPreviewContext} passed to any
     * registered {@link GuideClientApi#registerEntityPreviewCustomizer} callback before rendering.
     */
    static boolean render(GuiGraphics g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor,
                          @Nullable String style, @Nullable Integer tint,
                          @Nullable EntityPreviewContext context) {
        if (entity == null || w <= 0 || h <= 0) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return false;
        }
        String baseEntityId = id != null && id.contains("#") ? id.substring(0, id.indexOf('#')) : id;
        if (baseEntityId != null && !baseEntityId.isBlank()) {
            GuideClientApi.applyEntityPreviewCustomizer(baseEntityId, entity, context);
        }
        String mode = PageDoc.normalizeEntityStyle(style, false);
        boolean customRender = !"normal".equals(mode) || tint != null;
        int resolvedTint = tint != null ? tint
                : "silhouette".equals(mode) ? DEFAULT_SILHOUETTE_TINT
                : "ink".equals(mode) ? DEFAULT_INK_TINT : 0xFFFFFFFF;
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        net.minecraft.world.phys.AABB box = entity.getBoundingBox();
        double aabbW = box != null && box.getXsize() > 0.05 ? box.getXsize() : Math.max(0.1, entity.getBbWidth());
        double aabbH = box != null && box.getYsize() > 0.05 ? box.getYsize() : Math.max(0.1, entity.getBbHeight());
        double aabbD = box != null && box.getZsize() > 0.05 ? box.getZsize() : aabbW;
        ModelStageMath.EntityFit fit = ModelStageMath.fitEntityAabb(aabbW, aabbH, aabbD, x, y, w, h, scale, offset);
        float size = fit.size();
        float cx = x + w / 2f;
        float anchorY = fit.anchorY();
        float pitchDeg = fit.pitchDeg();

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
                    .rotateX(Mth.DEG_TO_RAD * (-pitchDeg))
                    .rotateY(Mth.DEG_TO_RAD * rotationDeg);
            pose.pushPose();
            pushed = true;
            pose.translate(cx, anchorY, 50.0);
            pose.scale(size, size, -size);
            pose.mulPose(quat);
            dispatcher.overrideCameraOrientation(quat.conjugate());
            dispatcher.setRenderShadow(false);
            if ("silhouette".equals(mode)) {
                Lighting.setupForFlatItems();
            } else {
                Lighting.setupForEntityInInventory();
            }
            MultiBufferSource buffers = customRender
                    ? new TintedBufferSource(g.bufferSource(), mode, resolvedTint)
                    : g.bufferSource();
            int packedLight = LIGHT;
            RenderSystem.runAsFancy(() -> dispatcher.render(entity, 0.0, 0.0, 0.0, 0f, 1f, pose,
                    buffers, packedLight));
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

    /** Wraps every {@link RenderType} consumer with vertex colour tinting for silhouette, ink and tinted previews. */
    static final class TintedBufferSource implements MultiBufferSource {
        private final MultiBufferSource delegate;
        private final String mode;
        private final int tint;

        TintedBufferSource(MultiBufferSource delegate, String mode, int tint) {
            this.delegate = delegate;
            this.mode = mode;
            this.tint = tint;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return new TintedVertexConsumer(delegate.getBuffer(type), mode, tint);
        }
    }

    private static final class TintedVertexConsumer implements VertexConsumer {
        private final VertexConsumer out;
        private final boolean silhouette;
        private final boolean ink;
        private final int tr;
        private final int tg;
        private final int tb;
        private final int ta;

        TintedVertexConsumer(VertexConsumer out, String mode, int tint) {
            this.out = out;
            this.silhouette = "silhouette".equals(mode);
            this.ink = "ink".equals(mode);
            this.ta = (tint >>> 24) & 0xFF;
            this.tr = (tint >>> 16) & 0xFF;
            this.tg = (tint >>> 8) & 0xFF;
            this.tb = tint & 0xFF;
        }

        private int mapR(int r, int g, int b) {
            if (silhouette) {
                return tr;
            }
            if (ink) {
                float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                return clampByte(Math.round(tr * (0.55f + 0.45f * lum)));
            }
            return (r * tr) / 255;
        }

        private int mapG(int r, int g, int b) {
            if (silhouette) {
                return tg;
            }
            if (ink) {
                float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                return clampByte(Math.round(tg * (0.55f + 0.45f * lum)));
            }
            return (g * tg) / 255;
        }

        private int mapB(int r, int g, int b) {
            if (silhouette) {
                return tb;
            }
            if (ink) {
                float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                return clampByte(Math.round(tb * (0.55f + 0.45f * lum)));
            }
            return (b * tb) / 255;
        }

        private int mapA(int a) {
            return ta == 255 ? a : (a * ta) / 255;
        }

        private static int clampByte(int v) {
            return Math.max(0, Math.min(255, v));
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            out.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            out.color(mapR(red, green, blue), mapG(red, green, blue), mapB(red, green, blue), mapA(alpha));
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            out.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            if (silhouette || ink) {
                out.overlayCoords(OverlayTexture.NO_OVERLAY);
            } else {
                out.overlayCoords(u, v);
            }
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            if (silhouette) {
                out.uv2(0xF0, 0xF0);
            } else {
                out.uv2(u, v);
            }
            return this;
        }

        @Override
        public VertexConsumer normal(float normalX, float normalY, float normalZ) {
            out.normal(normalX, normalY, normalZ);
            return this;
        }

        @Override
        public void endVertex() {
            out.endVertex();
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            out.defaultColor(mapR(red, green, blue), mapG(red, green, blue), mapB(red, green, blue), mapA(alpha));
        }

        @Override
        public void unsetDefaultColor() {
            out.unsetDefaultColor();
        }

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha,
                           float texU, float texV, int overlayUV, int lightmapUV,
                           float normalX, float normalY, float normalZ) {
            int r = clampByte(Math.round(red * 255f));
            int g = clampByte(Math.round(green * 255f));
            int b = clampByte(Math.round(blue * 255f));
            int a = clampByte(Math.round(alpha * 255f));
            float mr = mapR(r, g, b) / 255f;
            float mg = mapG(r, g, b) / 255f;
            float mb = mapB(r, g, b) / 255f;
            float ma = mapA(a) / 255f;
            int ov = (silhouette || ink) ? OverlayTexture.NO_OVERLAY : overlayUV;
            int lt = silhouette ? LIGHT : lightmapUV;
            out.vertex(x, y, z, mr, mg, mb, ma, texU, texV, ov, lt, normalX, normalY, normalZ);
        }
    }

}
