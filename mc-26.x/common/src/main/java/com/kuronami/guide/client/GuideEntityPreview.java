package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.client.EntityPreviewContext;
import com.kuronami.guide.api.client.GuideClientApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.TagValueInput;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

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
    private static final Set<String> WARNED = new HashSet<>();

    /** Negative ids for preview entities: they can never collide with a network-assigned id. */
    private static final AtomicInteger PREVIEW_IDS = new AtomicInteger(-1);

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
            Identifier ident = Identifier.tryParse(id);
            if (ident == null) {
                FAILED.add(key);
                return null;
            }
            var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ident);
            if (type.isEmpty()) {
                FAILED.add(key);
                return null;
            }
            Entity created = type.get().create(mc.level, EntitySpawnReason.COMMAND);
            if (created == null) {
                FAILED.add(key);
                return null;
            }
            // 26.2+ leaves a client-made entity with id 0 (the level's id counter is the server's) and
            // getId() then throws, which the renderer hits while extracting a living entity's held items;
            // 26.1.2 already assigned one in the constructor, so only the unassigned case is filled in
            try {
                created.getId();
            } catch (IllegalStateException unassigned) {
                created.setId(PREVIEW_IDS.getAndDecrement());
            }
            if (nbt != null && !nbt.isEmpty()) {
                applyNbt(created, nbt, key);
            }
            CACHE.put(key, created);
            return created;
        } catch (Throwable t) {
            FAILED.add(key);
            if (WARNED.add(key)) {
                Constants.LOG.warn("Guide entity {} could not be created", key, t);
            }
            return null;
        }
    }

    /** Loads one preview entity's dressing NBT onto it; a failure warns once and leaves the plain entity. */
    private static void applyNbt(Entity entity, String nbt, String key) {
        try {
            var tag = TagParser.parseCompoundFully(nbt);
            entity.load(TagValueInput.create(ProblemReporter.DISCARDING,
                    entity.level().registryAccess(), tag));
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
     * otherwise the box itself is the clip. Follows the vanilla inventory portrait's convention exactly: the
     * orientation quaternion is the Z flip post-multiplied by the yaw (so the entity turns once around its own
     * upright axis, never twice), and that same yaw quaternion overrides the camera angle. The entity's own
     * rotations are set aside and put back, so a living preview never turns the real one. Returns false when the
     * draw failed, with {@code id} remembered as failed.
     */
    static boolean render(GuiGraphicsExtractor g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor) {
        return render(g, entity, id, x, y, w, h, scale, rotationDeg, offset, scissor, "normal", null);
    }

    /**
     * Draws {@code entity} with an optional visual {@code style} ({@code "normal"}, {@code "silhouette"},
     * {@code "ink"}) and optional ARGB {@code tint}. On 26.x {@code EntityRenderState.lightCoords} controls the
     * preview lighting: {@code 0} for full-dark silhouette, low packed light {@code (6 << 4) | (6 << 20)} for
     * muted ink shading, and untouched for {@code "normal"}.
     */
    static boolean render(GuiGraphicsExtractor g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor,
                          @Nullable String style, @Nullable Integer tint) {
        return render(g, entity, id, x, y, w, h, scale, rotationDeg, offset, scissor, style, tint, null);
    }

    /**
     * Draws {@code entity} with AABB-based automatic bounding fit (filling ~78% of the stage regardless of tiny or
     * boss size), optional {@code style}/{@code tint}, and optional {@link EntityPreviewContext} passed to any
     * registered {@link GuideClientApi#registerEntityPreviewCustomizer} callback before rendering.
     */
    static boolean render(GuiGraphicsExtractor g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor,
                          @Nullable String style, @Nullable Integer tint,
                          @Nullable EntityPreviewContext context) {
        return render(g, entity, id, x, y, w, h, scale, rotationDeg, offset, scissor, style, tint, context, Float.NaN);
    }

    static boolean render(GuiGraphicsExtractor g, Entity entity, String id, int x, int y, int w, int h,
                          float scale, float rotationDeg, float offset, @Nullable int[] scissor,
                          @Nullable String style, @Nullable Integer tint,
                          @Nullable EntityPreviewContext context, float pitchOverrideDeg) {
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
        // Display entities (ItemDisplay / BlockDisplay) are sized (0, 0) in EntityTypes; treat them as 1x1x1 unit cubes
        boolean isDisplay = entity instanceof net.minecraft.world.entity.Display;
        net.minecraft.world.phys.AABB box = isDisplay ? null : entity.getBoundingBox();
        double aabbW = isDisplay ? 1.0 : (box != null && box.getXsize() > 0.05 ? box.getXsize() : Math.max(0.1, entity.getBbWidth()));
        double aabbH = isDisplay ? 1.0 : (box != null && box.getYsize() > 0.05 ? box.getYsize() : Math.max(0.1, entity.getBbHeight()));
        double aabbD = isDisplay ? 1.0 : (box != null && box.getZsize() > 0.05 ? box.getZsize() : aabbW);
        ModelStageMath.EntityFit fit = ModelStageMath.fitEntityAabb(aabbW, aabbH, aabbD, x, y, w, h, scale, offset);
        float size = fit.size();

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

            // the dispatcher's own extraction, as the inventory portrait takes it
            EntityRenderState state = mc.getEntityRenderDispatcher().extractEntity(entity, 1.0F);
            state.shadowPieces.clear();
            state.outlineColor = 0;
            if ("silhouette".equals(mode)) {
                state.lightCoords = 0;
            } else if ("ink".equals(mode)) {
                state.lightCoords = (6 << 4) | (6 << 20);
            }
            if (state instanceof LivingEntityRenderState livingState && livingState.scale != 0f) {
                livingState.boundingBoxWidth = livingState.boundingBoxWidth / livingState.scale;
                livingState.boundingBoxHeight = livingState.boundingBoxHeight / livingState.scale;
                livingState.eyeHeight = livingState.eyeHeight / livingState.scale;
                livingState.scale = 1.0F;
            }
            float pitchDeg = Float.isFinite(pitchOverrideDeg) ? pitchOverrideDeg
                    : (isDisplay ? 14f : fit.pitchDeg());
            Quaternionf yaw = new Quaternionf().rotateY(Mth.DEG_TO_RAD * rotationDeg);
            Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI)
                    .rotateX(Mth.DEG_TO_RAD * (-pitchDeg));
            rotation.mul(yaw);
            // centre the entity vertically inside the box; Display entities are already origin-centred
            float translateY = isDisplay ? -offset : ((float) aabbH / 2f) - offset;
            Vector3f translation = new Vector3f(0.0F, translateY, 0.0F);
            g.entity(state, size, translation, rotation, yaw, x, y, x + w, y + h);
            return true;
        } catch (Throwable t) {
            if (id != null && !id.isEmpty()) {
                FAILED.add(id);
                if (WARNED.add(id)) {
                    Constants.LOG.warn("Guide entity {} could not be drawn", id, t);
                }
            }
            return false;
        } finally {
            if (clipped) {
                g.disableScissor();
            }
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
