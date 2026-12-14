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
            } else {
                out.accept(block);
            }
        }
    }

    /** Whether a {@code :::if} expression holds for this entry right now, as the page screen judges it. */
    static boolean conditionHolds(@Nullable String nodeKey, @Nullable String expression) {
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
        };
    }
}
