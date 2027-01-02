package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.client.EntityPreviewContext;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Universal 3D exhibition renderer backing {@code {model_view:...}} and {@code GuideModelWidget} across all four
 * modes:
 * <ul>
 *   <li>{@code item}: genuine 3D {@code ItemRenderer.renderStatic(FIXED)} pass so custom BEWLR / GeckoLib 3D weapons
 *       and tools render in full 3D rather than flat scaled sprites.</li>
 *   <li>{@code armor_set}: client-only invisible {@link ArmorStand} mannequin dressed in up to 6 equipment slots,
 *       rendered through the standard entity pipeline so vanilla and GeckoLib 3D armor renderers work natively.</li>
 *   <li>{@code block}: single 3D block with optional {@code block_state} via {@code BlockRenderDispatcher} plus
 *       {@code BlockEntityRenderer} when the block is an {@link EntityBlock}.</li>
 *   <li>{@code entity}: AABB auto-fitted entity preview with {@link EntityPreviewContext} customizer hook.</li>
 * </ul>
 * Also provides {@link #renderItemSilhouette} for real pixel-accurate dark item silhouettes in unknown gallery cards.
 */
final class GuideModelStage {

    private static final int LIGHT = 15728880;
    private static final Map<String, ArmorStand> MANNEQUINS = new HashMap<>();
    private static final Map<String, BlockEntity> BLOCK_ENTITIES = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static Level cachedLevel;

    private GuideModelStage() {
    }

    /** Drops cached mannequins and block entities on resource reload or dimension change. */
    static void clear() {
        MANNEQUINS.clear();
        BLOCK_ENTITIES.clear();
        FAILED.clear();
        cachedLevel = null;
    }

    private static void syncLevel(@Nullable Level level) {
        if (cachedLevel != level) {
            MANNEQUINS.clear();
            BLOCK_ENTITIES.clear();
            FAILED.clear();
            cachedLevel = level;
        }
    }

    /** Renders a parsed {@link PageTargets.ModelSpec} inside {@code (x, y, w, h)}. */
    static boolean render(GuiGraphics g, PageTargets.ModelSpec spec, int x, int y, int w, int h,
                          float yawDeg, float pitchDeg, @Nullable int[] scissor,
                          @Nullable EntityPreviewContext context) {
        if (g == null || spec == null || w <= 0 || h <= 0) {
            return false;
        }
        return switch (spec.mode()) {
            case "item" -> renderItem3d(g, spec.target(), x, y, w, h, spec.scale(), yawDeg, pitchDeg,
                    scissor, spec.style(), spec.tint());
            case "armor_set" -> renderArmorSet(g, spec, x, y, w, h, yawDeg, scissor, context);
            case "block" -> renderBlock3d(g, spec.target(), spec.blockState(), x, y, w, h,
                    spec.scale(), yawDeg, pitchDeg, scissor, spec.style(), spec.tint());
            case "entity" -> renderEntity3d(g, spec.target(), spec.nbt(), x, y, w, h,
                    spec.scale(), yawDeg, scissor, spec.style(), spec.tint(), context);
            default -> renderItem3d(g, spec.target(), x, y, w, h, spec.scale(), yawDeg, pitchDeg,
                    scissor, spec.style(), spec.tint());
        };
    }

    /** Whether the spec resolves to a renderable target in the active client registries. */
    static boolean isAvailable(@Nullable PageTargets.ModelSpec spec) {
        if (spec == null) {
            return false;
        }
        return switch (spec.mode()) {
            case "item" -> !resolveItemStack(spec.target()).isEmpty();
            case "armor_set" -> !resolveItemStack(spec.head()).isEmpty()
                    || !resolveItemStack(spec.chest()).isEmpty()
                    || !resolveItemStack(spec.legs()).isEmpty()
                    || !resolveItemStack(spec.feet()).isEmpty()
                    || !resolveItemStack(spec.mainhand()).isEmpty()
                    || !resolveItemStack(spec.offhand()).isEmpty();
            case "block" -> resolveBlockState(spec.target(), spec.blockState()) != null;
            case "entity" -> !spec.target().isBlank() && GuideEntityPreview.entityFor(spec.target(), spec.nbt()) != null;
            default -> false;
        };
    }

    /** Renders a 3D rotating item through {@code ItemRenderer.renderStatic(FIXED)} (BEWLR / GeckoLib safe). */
    static boolean renderItem3d(GuiGraphics g, String itemSpec, int x, int y, int w, int h,
                                float scale, float yawDeg, float pitchDeg, @Nullable int[] scissor,
                                @Nullable String style, @Nullable Integer tint) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || itemSpec == null || itemSpec.isBlank()) {
            return false;
        }
        ItemStack stack = resolveItemStack(itemSpec);
        if (stack.isEmpty()) {
            return false;
        }
        String failKey = "item:" + itemSpec;
        if (FAILED.contains(failKey)) {
            return false;
        }
        String mode = PageDoc.normalizeEntityStyle(style, false);
        boolean customRender = !"normal".equals(mode) || tint != null;
        int resolvedTint = ModelStageMath.resolveTint(mode, tint);
        float pxScale = ModelStageMath.fitUnitStageScale(w, h, scale, false);
        PoseStack pose = g.pose();
        boolean pushed = false;
        boolean clipped = false;
        try {
            applyScissor(g, x, y, w, h, scissor);
            clipped = true;
            pose.pushPose();
            pushed = true;
            pose.translate(x + w / 2f, y + h / 2f, 120f);
            pose.scale(pxScale, -pxScale, pxScale);
            pose.mulPose(Axis.XP.rotationDegrees(pitchDeg));
            pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
            if ("silhouette".equals(mode)) {
                Lighting.setupForFlatItems();
            } else {
                Lighting.setupFor3DItems();
            }
            MultiBufferSource buffers = customRender
                    ? new GuideEntityPreview.TintedBufferSource(g.bufferSource(), mode, resolvedTint)
                    : g.bufferSource();
            mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, LIGHT,
                    OverlayTexture.NO_OVERLAY, pose, buffers, mc.level, 0);
            g.flush();
            return true;
        } catch (Throwable t) {
            FAILED.add(failKey);
            Constants.LOG.warn("Guide model_view item '{}' render failed: {}", itemSpec, t.toString());
            return false;
        } finally {
            if (pushed) {
                pose.popPose();
            }
            if (clipped) {
                g.disableScissor();
            }
            Lighting.setupFor3DItems();
        }
    }

    /**
     * Renders a flat GUI-angle dark silhouette of an actual {@link ItemStack} (used by {@code gallery} cards with
     * {@code unknown_style: "silhouette"} so unencountered items show their true recognizable silhouette).
     */
    static boolean renderItemSilhouette(GuiGraphics g, ItemStack stack, int x, int y, int size, boolean light) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || g == null || stack == null || stack.isEmpty() || size <= 0) {
            return false;
        }
        int tint = light ? 0xE026201A : 0xD8141210;
        PoseStack pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(x + size / 2f, y + size / 2f, 100f);
            pose.scale(size, -size, size);
            Lighting.setupForFlatItems();
            MultiBufferSource buffers = new GuideEntityPreview.TintedBufferSource(
                    g.bufferSource(), "silhouette", tint);
            mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.GUI, LIGHT,
                    OverlayTexture.NO_OVERLAY, pose, buffers, mc.level, 0);
            g.flush();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            pose.popPose();
            Lighting.setupFor3DItems();
        }
    }

    /** Renders a full 3D armor set (vanilla + GeckoLib armor renderers) on an invisible client-only mannequin. */
    private static boolean renderArmorSet(GuiGraphics g, PageTargets.ModelSpec spec, int x, int y, int w, int h,
                                          float yawDeg, @Nullable int[] scissor,
                                          @Nullable EntityPreviewContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return false;
        }
        syncLevel(mc.level);
        String key = "armor|" + spec.head() + "|" + spec.chest() + "|" + spec.legs() + "|" + spec.feet()
                + "|" + spec.mainhand() + "|" + spec.offhand();
        if (FAILED.contains(key)) {
            return false;
        }
        ArmorStand stand = MANNEQUINS.get(key);
        if (stand == null) {
            try {
                stand = new ArmorStand(mc.level, 0.0, 0.0, 0.0);
                stand.setInvisible(true);
                stand.setNoBasePlate(true);
                stand.setNoGravity(true);
                ItemStack head = resolveItemStack(spec.head());
                ItemStack chest = resolveItemStack(spec.chest());
                ItemStack legs = resolveItemStack(spec.legs());
                ItemStack feet = resolveItemStack(spec.feet());
                ItemStack main = resolveItemStack(spec.mainhand());
                ItemStack off = resolveItemStack(spec.offhand());
                stand.setItemSlot(EquipmentSlot.HEAD, head);
                stand.setItemSlot(EquipmentSlot.CHEST, chest);
                stand.setItemSlot(EquipmentSlot.LEGS, legs);
                stand.setItemSlot(EquipmentSlot.FEET, feet);
                stand.setItemSlot(EquipmentSlot.MAINHAND, main);
                stand.setItemSlot(EquipmentSlot.OFFHAND, off);
                if (!main.isEmpty() || !off.isEmpty()) {
                    try {
                        stand.load(TagParser.parseTag("{ShowArms:1b,NoBasePlate:1b,Invisible:1b}"));
                        stand.setItemSlot(EquipmentSlot.HEAD, head);
                        stand.setItemSlot(EquipmentSlot.CHEST, chest);
                        stand.setItemSlot(EquipmentSlot.LEGS, legs);
                        stand.setItemSlot(EquipmentSlot.FEET, feet);
                        stand.setItemSlot(EquipmentSlot.MAINHAND, main);
                        stand.setItemSlot(EquipmentSlot.OFFHAND, off);
                    } catch (Throwable ignored) {
                    }
                }
                MANNEQUINS.put(key, stand);
            } catch (Throwable t) {
                FAILED.add(key);
                Constants.LOG.warn("Guide model_view armor_set '{}' setup failed: {}", key, t.toString());
                return false;
            }
        }
        return GuideEntityPreview.render(g, stand, key, x, y, w, h, spec.scale(), yawDeg, 0f,
                scissor, spec.style(), spec.tint(), context);
    }

    /** Renders a single 3D block (plus its {@link BlockEntityRenderer} when applicable) in full 3D rotation. */
    static boolean renderBlock3d(GuiGraphics g, String target, @Nullable String blockStateSpec,
                                 int x, int y, int w, int h, float scale, float yawDeg, float pitchDeg,
                                 @Nullable int[] scissor, @Nullable String style, @Nullable Integer tint) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return false;
        }
        syncLevel(mc.level);
        BlockState state = resolveBlockState(target, blockStateSpec);
        if (state == null || state.isAir()) {
            return false;
        }
        String key = "block:" + target + "|" + (blockStateSpec == null ? "" : blockStateSpec);
        if (FAILED.contains(key)) {
            return false;
        }
        String mode = PageDoc.normalizeEntityStyle(style, false);
        boolean customRender = !"normal".equals(mode) || tint != null;
        int resolvedTint = ModelStageMath.resolveTint(mode, tint);
        float pxScale = ModelStageMath.fitUnitStageScale(w, h, scale, true);
        PoseStack pose = g.pose();
        boolean pushed = false;
        boolean clipped = false;
        try {
            applyScissor(g, x, y, w, h, scissor);
            clipped = true;
            pose.pushPose();
            pushed = true;
            pose.translate(x + w / 2f, y + h / 2f, 120f);
            pose.scale(pxScale, -pxScale, pxScale);
            pose.mulPose(Axis.XP.rotationDegrees(pitchDeg));
            pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
            pose.translate(-0.5f, -0.5f, -0.5f);
            if ("silhouette".equals(mode)) {
                Lighting.setupForFlatItems();
            } else {
                Lighting.setupFor3DItems();
            }
            MultiBufferSource buffers = customRender
                    ? new GuideEntityPreview.TintedBufferSource(g.bufferSource(), mode, resolvedTint)
                    : g.bufferSource();
            if (state.getRenderShape() == RenderShape.MODEL) {
                mc.getBlockRenderer().renderSingleBlock(state, pose, buffers, LIGHT, OverlayTexture.NO_OVERLAY);
            }
            if (state.getBlock() instanceof EntityBlock eb) {
                BlockEntity be = BLOCK_ENTITIES.computeIfAbsent(key, k -> {
                    BlockEntity created = eb.newBlockEntity(BlockPos.ZERO, state);
                    if (created != null) {
                        created.setLevel(mc.level);
                    }
                    return created;
                });
                if (be != null) {
                    renderBlockEntityUnchecked(mc, be, pose, buffers);
                }
            }
            g.flush();
            return true;
        } catch (Throwable t) {
            FAILED.add(key);
            Constants.LOG.warn("Guide model_view block '{}' render failed: {}", key, t.toString());
            return false;
        } finally {
            if (pushed) {
                pose.popPose();
            }
            if (clipped) {
                g.disableScissor();
            }
            Lighting.setupFor3DItems();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void renderBlockEntityUnchecked(Minecraft mc, BlockEntity be, PoseStack pose,
                                                   MultiBufferSource buffers) {
        BlockEntityRenderer renderer = mc.getBlockEntityRenderDispatcher().getRenderer(be);
        if (renderer != null) {
            renderer.render(be, 0f, pose, buffers, LIGHT, OverlayTexture.NO_OVERLAY);
        }
    }

    private static boolean renderEntity3d(GuiGraphics g, String entityId, @Nullable String nbt,
                                          int x, int y, int w, int h, float scale, float yawDeg,
                                          @Nullable int[] scissor, @Nullable String style,
                                          @Nullable Integer tint, @Nullable EntityPreviewContext context) {
        if (entityId == null || entityId.isBlank()) {
            return false;
        }
        Entity entity = GuideEntityPreview.entityFor(entityId, nbt);
        if (entity == null) {
            return false;
        }
        return GuideEntityPreview.render(g, entity, GuideEntityPreview.cacheKey(entityId, nbt),
                x, y, w, h, scale, yawDeg, 0f, scissor, style, tint, context);
    }

    private static void applyScissor(GuiGraphics g, int x, int y, int w, int h, @Nullable int[] scissor) {
        if (scissor != null && scissor.length == 4) {
            g.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
        } else {
            g.enableScissor(x, y, x + w, y + h);
        }
    }

    static ItemStack resolveItemStack(@Nullable String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return ItemStack.EMPTY;
        }
        FtbText.Token tok = FtbText.Token.item(itemId.strip(), 1);
        ItemStack stack = GuidePageScreen.stackOf(tok);
        if (!stack.isEmpty() && !ClientModel.isMissingStack(stack)) {
            return stack;
        }
        ResourceLocation rl = ResourceLocation.tryParse(itemId.strip());
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    @Nullable
    static BlockState resolveBlockState(@Nullable String target, @Nullable String blockStateSpec) {
        String raw = "";
        if (blockStateSpec != null && !blockStateSpec.isBlank()) {
            String bs = blockStateSpec.strip();
            if (bs.startsWith("[") && target != null && !target.isBlank()) {
                raw = target.strip() + bs;
            } else if (bs.contains(":") || bs.contains("[")) {
                raw = bs;
            } else if (target != null && !target.isBlank()) {
                raw = target.strip() + "[" + bs + "]";
            }
        } else if (target != null) {
            raw = target.strip();
        }
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), raw, false).blockState();
        } catch (Exception ignored) {
            // Fall back to plain block default state when properties don't parse
        }
        String base = raw.contains("[") ? raw.substring(0, raw.indexOf('[')) : raw;
        ResourceLocation rl = ResourceLocation.tryParse(base);
        if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) {
            return null;
        }
        Block block = BuiltInRegistries.BLOCK.get(rl);
        return block == Blocks.AIR ? null : block.defaultBlockState();
    }
}
