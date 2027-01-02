package com.kuronami.guide.client;

import com.kuronami.guide.progress.ProgressRules;
import com.kuronami.guide.scene.GuideScene;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The bridge from an entry's page to the reusable widgets ({@code GuideSceneWidget}, {@code GuideRecipeWidget},
 * {@code GuidePageWidget}): which scenes and recipe embeds a page carries, in the order the layout draws them, and
 * the viewer/scene lookups those widgets need. Kept here because the page blocks are this package's own model;
 * the widgets in {@code api.client} call these methods instead of reaching into it.
 * <p>
 * A {@code :::if} fence is judged against the player's progress, exactly as the page screen judges it, so an index
 * over the targets matches the scene the page would draw. Client only.
 */
public final class PageTargets {

    private PageTargets() {
    }

    /** Every {@code {scene:...}} target of an entry's page, in drawing order; empty when the entry is unknown. */
    public static List<String> sceneTargets(@Nullable String nodeKey) {
        List<String> out = new ArrayList<>();
        walk(nodeKey, block -> {
            if (block instanceof PageDoc.Scene scene && scene.target() != null && !scene.target().isBlank()) {
                out.add(scene.target());
            }
        });
        return List.copyOf(out);
    }

    /** Every {@code {embed:...}} spec of an entry's page, in drawing order; empty when the entry is unknown. */
    public static List<String> embedSpecs(@Nullable String nodeKey) {
        List<String> out = new ArrayList<>();
        walk(nodeKey, block -> {
            if (block instanceof PageDoc.RecipeRow recipe && recipe.target() != null && !recipe.target().isBlank()) {
                out.add(recipe.target());
            }
        });
        return List.copyOf(out);
    }

    /** Parsed {@code {entity_view:...}} view specification handed to {@code GuideEntityWidget}. */
    public record EntitySpec(String entityId, float scale, float offset, boolean rotate, float defaultRotation,
                             String nbt, String style, @Nullable Integer tint) {
    }

    /** Parsed {@code {model_view:...}} view specification handed to {@code GuideModelWidget}. */
    public record ModelSpec(String target, String mode, boolean autoScale, float scale, boolean rotate,
                            float yaw, float pitch, String style, @Nullable Integer tint,
                            String head, String chest, String legs, String feet, String mainhand, String offhand,
                            String blockState, String nbt) {
    }

    private static long entitySpecCacheRevision = Long.MIN_VALUE;
    private static final java.util.Map<String, List<EntitySpec>> ENTITY_SPEC_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Cached {@link #entitySpecs(String)} per guide revision, avoiding per-frame PageDoc parsing in gallery cards. */
    public static List<EntitySpec> cachedEntitySpecs(@Nullable String nodeKey) {
        if (nodeKey == null || nodeKey.isBlank()) {
            return List.of();
        }
        long rev = ClientProgress.revision();
        if (rev != entitySpecCacheRevision) {
            ENTITY_SPEC_CACHE.clear();
            entitySpecCacheRevision = rev;
        }
        return ENTITY_SPEC_CACHE.computeIfAbsent(nodeKey, PageTargets::entitySpecs);
    }

    /**
     * Resolves an item id ({@code ns:item}) or item tag ({@code #ns:tag}) to its localized live display name for
     * search excerpts, card summaries, and search haystacks. Returns {@code ""} when registries are unavailable
     * or the id does not match a known item.
     */
    public static String resolveLiveItemName(@Nullable String spec) {
        if (spec == null || spec.isBlank()) {
            return "";
        }
        String trimmed = spec.strip();
        try {
            if (trimmed.startsWith("#")) {
                net.minecraft.resources.Identifier tagId =
                        net.minecraft.resources.Identifier.tryParse(trimmed.substring(1));
                if (tagId == null) {
                    return "";
                }
                var tagKey = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, tagId);
                var tag = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(tagKey);
                if (tag.isPresent()) {
                    for (var holder : tag.get()) {
                        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(holder.value());
                        if (!stack.isEmpty()) {
                            return stack.getHoverName().getString();
                        }
                    }
                }
                return "";
            }
            net.minecraft.resources.Identifier rl = net.minecraft.resources.Identifier.tryParse(trimmed);
            if (rl == null) {
                return "";
            }
            var itemOpt = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(rl);
            if (itemOpt.isPresent() && itemOpt.get() != net.minecraft.world.item.Items.AIR) {
                return new net.minecraft.world.item.ItemStack(itemOpt.get()).getHoverName().getString();
            }
        } catch (RuntimeException ignored) {
            // Headless unit test environment without Minecraft registries
        }
        return "";
    }

    /** Every active {@code {entity_view:...}} block of an entry's page, in drawing order. */
    public static List<EntitySpec> entitySpecs(@Nullable String nodeKey) {
        List<EntitySpec> out = new ArrayList<>();
        walk(nodeKey, block -> {
            if (block instanceof PageDoc.EntityView ev && !ev.entityId().isBlank()) {
                out.add(new EntitySpec(ev.entityId(), ev.scale(), ev.offset(), ev.rotate(),
                        ev.defaultRotation(), ev.nbt(), ev.style(), ev.tint()));
            } else if (block instanceof PageDoc.ModelView mv && "entity".equals(mv.mode()) && !mv.target().isBlank()) {
                out.add(new EntitySpec(mv.target(), mv.scale(), 0f, mv.rotate(),
                        mv.yaw(), mv.nbt(), mv.style(), mv.tint()));
            }
        });
        return List.copyOf(out);
    }

    /** Every active {@code {model_view:...}} block of an entry's page, in drawing order. */
    public static List<ModelSpec> modelSpecs(@Nullable String nodeKey) {
        List<ModelSpec> out = new ArrayList<>();
        walk(nodeKey, block -> {
            if (block instanceof PageDoc.ModelView mv) {
                out.add(toModelSpec(mv));
            }
        });
        return List.copyOf(out);
    }

    /** Parses a {@code {model_view:...}} spec string for {@code GuideModelWidget.forTarget}. */
    @Nullable
    public static ModelSpec parseModelSpec(@Nullable String spec) {
        PageDoc.ModelView mv = PageDoc.parseModelViewSpec(spec);
        return mv == null ? null : toModelSpec(mv);
    }

    private static ModelSpec toModelSpec(PageDoc.ModelView mv) {
        return new ModelSpec(mv.target(), mv.mode(), mv.autoScale(), mv.scale(), mv.rotate(),
                mv.yaw(), mv.pitch(), mv.style(), mv.tint(), mv.head(), mv.chest(), mv.legs(),
                mv.feet(), mv.mainhand(), mv.offhand(), mv.blockState(), mv.nbt());
    }

    /** Whether a {@link ModelSpec} resolves to a renderable 3D target in active client registries. */
    public static boolean modelAvailable(@Nullable ModelSpec spec) {
        return GuideModelStage.isAvailable(spec);
    }

    /** Renders one {@link ModelSpec} into {@code x, y, w, h}. */
    public static boolean renderModel(net.minecraft.client.gui.GuiGraphicsExtractor g, @Nullable ModelSpec spec,
                                      int x, int y, int w, int h, float yawDeg, float pitchDeg,
                                      @Nullable int[] scissor,
                                      @Nullable com.kuronami.guide.api.client.EntityPreviewContext context) {
        return GuideModelStage.render(g, spec, x, y, w, h, yawDeg, pitchDeg, scissor, context);
    }

    /** Parses an entity spec ({@code id [key=value ...]}) for {@code GuideEntityWidget.forTarget}. */
    @Nullable
    public static EntitySpec parseEntitySpec(@Nullable String spec) {
        PageDoc.EntityView ev = PageDoc.parseEntitySpec(spec);
        if (ev == null || ev.entityId().isBlank()) {
            return null;
        }
        return new EntitySpec(ev.entityId(), ev.scale(), ev.offset(), ev.rotate(),
                ev.defaultRotation(), ev.nbt(), ev.style(), ev.tint());
    }

    /** Normalises an entity preview style ({@code "normal"}, {@code "silhouette"}, {@code "ink"}). */
    public static String normalizeEntityStyle(@Nullable String style, boolean silhouetteFlag) {
        return PageDoc.normalizeEntityStyle(style, silhouetteFlag);
    }

    /** Normalises a {@code {model_view}} mode alias ({@code item}, {@code armor_set}, {@code block}, {@code entity}). */
    public static String normalizeModelMode(@Nullable String mode) {
        return ModelStageMath.normalizeMode(mode, false, false);
    }

    /** Syncs the active GUI theme accent colour into {@link GuideScene} before standalone widget rendering. */
    public static void syncSceneThemeAccent() {
        GuideScene.setThemeAccent(Ui.ACCENT);
    }

    /** Parses a hex colour string into ARGB, or null when absent/invalid. */
    @Nullable
    public static Integer parseColor(@Nullable String raw) {
        return PageDoc.parseColorArg(raw);
    }

    /** Whether a client-side preview entity can be constructed for {@code entityId}. */
    public static boolean entityAvailable(@Nullable String entityId, @Nullable String nbt) {
        return entityId != null && !entityId.isBlank()
                && GuideEntityPreview.entityFor(entityId, nbt) != null;
    }

    /** Renders one preview entity into {@code x, y, w, h}, returning whether the 3D draw succeeded. */
    public static boolean renderEntity(net.minecraft.client.gui.GuiGraphicsExtractor g, @Nullable String entityId,
                                       @Nullable String nbt, int x, int y, int w, int h, float scale,
                                       float rotationDeg, float offset, @Nullable String style,
                                       @Nullable Integer tint) {
        return renderEntity(g, entityId, nbt, x, y, w, h, scale, rotationDeg, offset, style, tint, null);
    }

    /** Renders one preview entity with an optional {@code EntityPreviewContext} and explicit MC scissor rect. */
    public static boolean renderEntity(net.minecraft.client.gui.GuiGraphicsExtractor g, @Nullable String entityId,
                                       @Nullable String nbt, int x, int y, int w, int h, float scale,
                                       float rotationDeg, float offset, @Nullable String style,
                                       @Nullable Integer tint,
                                       @Nullable com.kuronami.guide.api.client.EntityPreviewContext context) {
        return renderEntity(g, entityId, nbt, x, y, w, h, scale, rotationDeg, offset, null, style, tint, context);
    }

    /** Renders one preview entity with an optional explicit MC-space scissor and {@code EntityPreviewContext}. */
    public static boolean renderEntity(net.minecraft.client.gui.GuiGraphicsExtractor g, @Nullable String entityId,
                                       @Nullable String nbt, int x, int y, int w, int h, float scale,
                                       float rotationDeg, float offset, @Nullable int[] scissor,
                                       @Nullable String style, @Nullable Integer tint,
                                       @Nullable com.kuronami.guide.api.client.EntityPreviewContext context) {
        if (entityId == null || entityId.isBlank()) {
            return false;
        }
        net.minecraft.world.entity.Entity entity = GuideEntityPreview.entityFor(entityId, nbt);
        if (entity == null) {
            return false;
        }
        return GuideEntityPreview.render(g, entity, GuideEntityPreview.cacheKey(entityId, nbt),
                x, y, w, h, scale, rotationDeg, offset, scissor, style, tint, context);
    }

    /** Loads one scene from the client's resources, falling back to the JSON the server synced with the bundle. */
    public static Optional<GuideScene> scene(@Nullable String target) {
        if (target == null || target.isBlank()) {
            return Optional.empty();
        }
        return GuideScene.load(target, id -> {
            ClientModel model = ClientProgress.model();
            return model == null ? null : model.sceneJson(id);
        });
    }

    /** The installed viewer's drawings for one embed spec, or empty when no viewer is installed or it threw. */
    public static List<EmbeddedRecipe> embedAll(@Nullable String spec) {
        RecipeViewer viewer = RecipeViewer.Holder.get();
        if (viewer == null || spec == null || spec.isBlank()) {
            return List.of();
        }
        try {
            List<EmbeddedRecipe> all = viewer.embedAll(spec);
            return all == null ? List.of() : all;
        } catch (RuntimeException | LinkageError ex) {
            return List.of();
        }
    }

    /** The entry's parsed page blocks, or none when the entry is unknown or nothing is synced. */
    static List<PageDoc.Block> blocks(@Nullable String nodeKey) {
        ClientModel model = ClientProgress.model();
        ClientModel.Node node = model == null || nodeKey == null ? null : model.nodesByKey.get(nodeKey);
        return node == null || node.description == null ? List.of() : PageDoc.parse(node.description);
    }

    private static void walk(@Nullable String nodeKey, Consumer<PageDoc.Block> out) {
        walkBlocks(blocks(nodeKey), nodeKey, out);
    }

    private static void walkBlocks(List<PageDoc.Block> blocks, @Nullable String nodeKey,
                                   Consumer<PageDoc.Block> out) {
        for (PageDoc.Block block : blocks) {
            if (block instanceof PageDoc.Row row) {
                for (List<PageDoc.Block> column : row.columns()) {
                    walkBlocks(column, nodeKey, out);
                }
            } else if (block instanceof PageDoc.Conditional conditional) {
                walkBlocks(conditionHolds(nodeKey, conditional.condition())
                        ? conditional.thenBlocks() : conditional.elseBlocks(), nodeKey, out);
            } else if (block instanceof PageDoc.Card card) {
                walkBlocks(card.blocks(), nodeKey, out);
            } else if (block instanceof PageDoc.SpreadSplit spread) {
                walkBlocks(spread.leftBlocks(), nodeKey, out);
                walkBlocks(spread.rightBlocks(), nodeKey, out);
            } else {
                out.accept(block);
            }
        }
    }

    /** Whether a {@code :::if} expression holds for this entry right now, as the page screen judges it. */
    public static boolean conditionHolds(@Nullable String nodeKey, @Nullable String expression) {
        return PageConditions.eval(expression, chapterOf(nodeKey), nodeKey, state());
    }

    @Nullable
    private static String chapterOf(@Nullable String nodeKey) {
        if (nodeKey == null) {
            return null;
        }
        int slash = nodeKey.lastIndexOf('/');
        return slash < 0 ? null : nodeKey.substring(0, slash);
    }

    /** What a condition may ask, answered from the synced progress like the page screen answers it. */
    static PageConditions.State conditionState() {
        return state();
    }

    private static PageConditions.State state() {
        return new PageConditions.State() {
            @Override
            public boolean done(String key) {
                ProgressRules.State state = ClientProgress.state(key);
                return state == ProgressRules.State.DONE || state == ProgressRules.State.CLAIM;
            }

            @Override
            public boolean claimed(String key) {
                return ClientProgress.state(key) == ProgressRules.State.DONE;
            }

            @Override
            public boolean unlocked(String key) {
                ProgressRules.State state = ClientProgress.state(key);
                return ClientProgress.visible(key) && state != ProgressRules.State.LOCKED
                        && state != ProgressRules.State.EXCLUDED;
            }

            @Override
            public boolean read(String key) {
                ClientModel model = ClientProgress.model();
                ClientModel.Node node = model == null ? null : model.nodesByKey.get(key);
                return BookReadState.get().isRead(key, node != null && node.readByDefault);
            }

            @Override
            public int stage(String key) {
                GuideClientView view = ClientProgress.view();
                return view == null ? 0 : view.stageIndex(key);
            }

            @Override
            public boolean reached(String key) {
                return ClientProgress.isGuideReached(key);
            }

            @Override
            public boolean advancement(String id) {
                return ClientProgress.isAdvancementDone(id);
            }
        };
    }
}
