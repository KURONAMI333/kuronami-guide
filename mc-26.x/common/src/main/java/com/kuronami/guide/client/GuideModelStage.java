package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.api.client.EntityPreviewContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2fStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Universal 3D exhibition renderer backing {@code {model_view:...}} and {@code GuideModelWidget} across all four
 * modes:
 * <ul>
 *   <li>{@code item}: a client-only {@link Display.ItemDisplay} rendered through the standard entity pipeline, so
 *       custom BEWLR / GeckoLib 3D weapons and tools render in full 3D.</li>
 *   <li>{@code armor_set}: client-only invisible {@link ArmorStand} mannequin dressed in up to 6 equipment slots,
 *       rendered through the standard entity pipeline so vanilla and GeckoLib 3D armor renderers work natively.</li>
 *   <li>{@code block}: a client-only {@link Display.BlockDisplay} with optional {@code block_state} rendered
 *       through the standard entity pipeline.</li>
 *   <li>{@code entity}: AABB auto-fitted entity preview with {@link EntityPreviewContext} customizer hook.</li>
 * </ul>
 */
final class GuideModelStage {

    private static final AtomicInteger DISPLAY_IDS = new AtomicInteger(-100000);
    private static final Map<String, ArmorStand> MANNEQUINS = new HashMap<>();
    private static final Map<String, Display.ItemDisplay> ITEM_DISPLAYS = new HashMap<>();
    private static final Map<String, Display.BlockDisplay> BLOCK_DISPLAYS = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static Level cachedLevel;

    private GuideModelStage() {
    }

    /** Drops cached mannequins and display entities on resource reload or dimension change. */
    static void clear() {
        MANNEQUINS.clear();
        ITEM_DISPLAYS.clear();
        BLOCK_DISPLAYS.clear();
        FAILED.clear();
        cachedLevel = null;
    }

    private static void syncLevel(@Nullable Level level) {
        if (cachedLevel != level) {
            MANNEQUINS.clear();
            ITEM_DISPLAYS.clear();
            BLOCK_DISPLAYS.clear();
            FAILED.clear();
            cachedLevel = level;
        }
    }

    /** Renders a parsed {@link PageTargets.ModelSpec} inside {@code (x, y, w, h)}. */
    static boolean render(GuiGraphicsExtractor g, PageTargets.ModelSpec spec, int x, int y, int w, int h,
                          float yawDeg, float pitchDeg, @Nullable int[] scissor,
                          @Nullable EntityPreviewContext context) {
        if (g == null || spec == null || w <= 0 || h <= 0) {
            return false;
        }
        return switch (spec.mode()) {
            case "item" -> renderItem3d(g, spec.target(), x, y, w, h, spec.scale(), yawDeg, pitchDeg, scissor,
                    spec.style(), spec.tint());
            case "armor_set" -> renderArmorSet(g, spec, x, y, w, h, yawDeg, pitchDeg, scissor, context);
            case "block" -> renderBlock3d(g, spec.target(), spec.blockState(), x, y, w, h,
                    spec.scale(), yawDeg, pitchDeg, scissor, spec.style(), spec.tint());
            case "entity" -> renderEntity3d(g, spec.target(), spec.nbt(), x, y, w, h,
                    spec.scale(), yawDeg, pitchDeg, scissor, spec.style(), spec.tint(), context);
            default -> renderItem3d(g, spec.target(), x, y, w, h, spec.scale(), yawDeg, pitchDeg, scissor,
                    spec.style(), spec.tint());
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

    /** Renders a 3D rotating item through a client-only item display entity. */
    static boolean renderItem3d(GuiGraphicsExtractor g, String itemSpec, int x, int y, int w, int h,
                                float scale, float yawDeg, float pitchDeg, @Nullable int[] scissor,
                                @Nullable String style, @Nullable Integer tint) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || itemSpec == null || itemSpec.isBlank()) {
            return false;
        }
        syncLevel(mc.level);
        ItemStack stack = resolveItemStack(itemSpec);
        if (stack.isEmpty()) {
            return false;
        }
        String key = "model-view-item:" + itemSpec;
        if (FAILED.contains(key)) {
            return false;
        }
        Display.ItemDisplay display = ITEM_DISPLAYS.get(key);
        if (display == null) {
            try {
                @SuppressWarnings("unchecked")
                EntityType<Display.ItemDisplay> itemDisplayType = (EntityType<Display.ItemDisplay>)
                        BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("item_display"));
                if (itemDisplayType == null) {
                    return false;
                }
                display = new Display.ItemDisplay(itemDisplayType, mc.level);
                ensureId(display);
                CompoundTag tag = new CompoundTag();
                tag.putString("item_display", "fixed");
                tag.putFloat("width", 1.0f);
                tag.putFloat("height", 1.0f);
                var encoded = ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, stack.copy()).result();
                if (encoded.isPresent()) {
                    tag.put("item", encoded.get());
                }
                display.load(TagValueInput.create(ProblemReporter.DISCARDING,
                        mc.level.registryAccess(), tag));
                if (encoded.isEmpty()) {
                    display.getSlot(0).set(stack.copy());
                }
                // Display.tick() populates renderState and itemRenderState from SynchedEntityData
                display.tick();
                ITEM_DISPLAYS.put(key, display);
            } catch (Throwable t) {
                FAILED.add(key);
                Constants.LOG.warn("Guide model_view item '{}' setup failed: {}", itemSpec, t.toString());
                return false;
            }
        }
        boolean ok = GuideEntityPreview.render(g, display, key, x, y, w, h, scale, yawDeg, 0f,
                scissor, style, tint, null, pitchDeg);
        if (!ok) {
            FAILED.add(key);
        }
        return ok;
    }

    /**
     * Dark pixel silhouette for {@code gallery} cards with {@code unknown_style: "silhouette"}: routes through the
     * {@code Display.ItemDisplay} pipeline with {@code style="silhouette"} ({@code lightCoords = 0}) so undiscovered
     * items never leak full-color pixels; returns {@code false} if unavailable so callers fall back to a dark emblem.
     */
    static boolean renderItemSilhouette(GuiGraphicsExtractor g, ItemStack stack, int x, int y, int size, boolean light) {
        if (g == null || stack == null || stack.isEmpty() || size <= 0) {
            return false;
        }
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null) {
            return false;
        }
        float ratio = Ui.guideUiScaleRatio();
        int[] sc = ratio != 1f
                ? GuideUiScale.toMcScissor(x - 1, y - 1, x + size + 1, y + size + 1, ratio)
                : null;
        return renderItem3d(g, itemId.toString(), x, y, size, size, 1.0f, 0f, 0f, sc, "silhouette", null);
    }

    /** Renders a full 3D armor set (vanilla + GeckoLib armor renderers) on an invisible client-only mannequin. */
    private static boolean renderArmorSet(GuiGraphicsExtractor g, PageTargets.ModelSpec spec, int x, int y, int w, int h,
                                          float yawDeg, float pitchDeg, @Nullable int[] scissor,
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
                if (!main.isEmpty() || !off.isEmpty()) {
                    stand.setShowArms(true);
                }
                stand.setItemSlot(EquipmentSlot.HEAD, head);
                stand.setItemSlot(EquipmentSlot.CHEST, chest);
                stand.setItemSlot(EquipmentSlot.LEGS, legs);
                stand.setItemSlot(EquipmentSlot.FEET, feet);
                stand.setItemSlot(EquipmentSlot.MAINHAND, main);
                stand.setItemSlot(EquipmentSlot.OFFHAND, off);
                MANNEQUINS.put(key, stand);
            } catch (Throwable t) {
                FAILED.add(key);
                Constants.LOG.warn("Guide model_view armor_set '{}' setup failed: {}", key, t.toString());
                return false;
            }
        }
        return GuideEntityPreview.render(g, stand, key, x, y, w, h, spec.scale(), yawDeg, 0f,
                scissor, spec.style(), spec.tint(), context, pitchDeg);
    }

    /** Renders a single 3D block through a client-only block display entity. */
    static boolean renderBlock3d(GuiGraphicsExtractor g, String target, @Nullable String blockStateSpec,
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
        String key = "model-view-block:" + target + "|" + (blockStateSpec == null ? "" : blockStateSpec);
        if (FAILED.contains(key)) {
            return false;
        }
        Display.BlockDisplay display = BLOCK_DISPLAYS.get(key);
        if (display == null) {
            try {
                @SuppressWarnings("unchecked")
                EntityType<Display.BlockDisplay> blockDisplayType = (EntityType<Display.BlockDisplay>)
                        BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("block_display"));
                if (blockDisplayType == null) {
                    return false;
                }
                display = new Display.BlockDisplay(blockDisplayType, mc.level);
                ensureId(display);
                CompoundTag tag = new CompoundTag();
                tag.putFloat("width", 1.0f);
                tag.putFloat("height", 1.0f);
                // BlockDisplay draws over [0..1]^3; center it on the entity origin so yaw/pitch orbits the cube center
                CompoundTag tr = new CompoundTag();
                ListTag translation = new ListTag();
                translation.add(FloatTag.valueOf(-0.5f));
                translation.add(FloatTag.valueOf(-0.5f));
                translation.add(FloatTag.valueOf(-0.5f));
                tr.put("translation", translation);
                ListTag identityQuat = new ListTag();
                identityQuat.add(FloatTag.valueOf(0f));
                identityQuat.add(FloatTag.valueOf(0f));
                identityQuat.add(FloatTag.valueOf(0f));
                identityQuat.add(FloatTag.valueOf(1f));
                tr.put("left_rotation", identityQuat);
                tr.put("right_rotation", identityQuat.copy());
                ListTag unitScale = new ListTag();
                unitScale.add(FloatTag.valueOf(1f));
                unitScale.add(FloatTag.valueOf(1f));
                unitScale.add(FloatTag.valueOf(1f));
                tr.put("scale", unitScale);
                tag.put("transformation", tr);
                var encoded = BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).result();
                if (encoded.isEmpty()) {
                    return false;
                }
                tag.put("block_state", encoded.get());
                display.load(TagValueInput.create(ProblemReporter.DISCARDING,
                        mc.level.registryAccess(), tag));
                // Display.tick() populates renderState and blockRenderState from SynchedEntityData
                display.tick();
                BLOCK_DISPLAYS.put(key, display);
            } catch (Throwable t) {
                FAILED.add(key);
                Constants.LOG.warn("Guide model_view block '{}' setup failed: {}", key, t.toString());
                return false;
            }
        }
        boolean ok = GuideEntityPreview.render(g, display, key, x, y, w, h, scale, yawDeg, 0f,
                scissor, style, tint, null, pitchDeg);
        if (!ok) {
            FAILED.add(key);
        }
        return ok;
    }

    private static boolean renderEntity3d(GuiGraphicsExtractor g, String entityId, @Nullable String nbt,
                                          int x, int y, int w, int h, float scale, float yawDeg, float pitchDeg,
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
                x, y, w, h, scale, yawDeg, 0f, scissor, style, tint, context, pitchDeg);
    }

    private static void ensureId(Entity entity) {
        try {
            entity.getId();
        } catch (IllegalStateException unassigned) {
            entity.setId(DISPLAY_IDS.getAndDecrement());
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
        Identifier rl = Identifier.tryParse(itemId.strip());
        if (rl == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.getValue(rl);
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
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
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, raw, false).blockState();
        } catch (Exception ignored) {
            // Fall back to plain block default state when properties don't parse
        }
        String base = raw.contains("[") ? raw.substring(0, raw.indexOf('[')) : raw;
        Identifier rl = Identifier.tryParse(base);
        if (rl == null) {
            return null;
        }
        Block block = BuiltInRegistries.BLOCK.getValue(rl);
        return block == null || block == Blocks.AIR ? null : block.defaultBlockState();
    }
}
