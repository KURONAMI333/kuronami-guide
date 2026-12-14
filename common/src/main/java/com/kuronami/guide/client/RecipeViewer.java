package com.kuronami.guide.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The bridge to a recipe viewer (JEI), set by its plugin when the viewer is installed and left empty otherwise, so the
 * screen never needs the viewer at runtime. Traffic goes both ways (2026-10-18, a gap against Tenet): an item in a task
 * or reward opens its recipes or uses, and the open key over an item in the viewer or an inventory opens the quest
 * that wants it.
 */
public interface RecipeViewer {

    void showRecipes(ItemStack stack);

    void showUses(ItemStack stack);

    /** The uses of {@code stack} in the quest category only; viewers without one fall back to all uses. */
    default void showQuestUses(ItemStack stack) {
        showUses(stack);
    }

    /** Opens the crate category (one crate and its possible rewards); viewers without one do nothing. */
    default void showCrates() {
    }

    /** Opens the crate category on one table's card; viewers that cannot focus a card show the whole category. */
    default void showCrates(String tableId) {
        showCrates();
    }

    /** Whether the viewer's own search field is being typed in. */
    boolean typing();

    /** Whether the press is the viewer's bookmark key (JEI's own key binding), so its bookmarks stay one concept. */
    default boolean isBookmarkKey(int key, int scan) {
        return false;
    }

    /**
     * Adds or removes {@code stack} in the viewer's bookmarks: {@code true} added, {@code false} removed, {@code null}
     * when this viewer has no bookmarks. Only JEI has them.
     */
    default Boolean toggleBookmark(ItemStack stack) {
        return null;
    }

    /** The item under the pointer in the viewer's own lists, or empty. */
    ItemStack underMouse();

    /**
     * The viewer's own drawing of one recipe, for a page's {@code {embed:}} row, or empty when this viewer has no
     * such recipe. Viewers that cannot draw a layout outside their own screens leave the default empty, and the
     * page then shows nothing for the row.
     */
    default Optional<EmbeddedRecipe> embed(ResourceLocation recipeId) {
        return Optional.empty();
    }

    /** Up to {@code limit} recipes whose output is {@code output}, for a {@code #tag} or item carousel entry. */
    default List<EmbeddedRecipe> embedForOutput(ItemStack output, int limit) {
        return List.of();
    }

    /** Up to {@code limit} recipes in the category {@code categoryId}, for a {@code type:} carousel entry. */
    default List<EmbeddedRecipe> embedForCategory(ResourceLocation categoryId, int limit) {
        return List.of();
    }

    /**
     * Every recipe a {@code {embed:...}} token asks for, in written order and capped at its limit: a plain id
     * draws that recipe (or, when it names an item instead, the item's output recipes), a {@code #tag} draws
     * its items' output recipes, and {@code type:} draws the category's recipes.
     */
    default List<EmbeddedRecipe> embedAll(String spec) {
        EmbedSpec parsed = EmbedSpec.parse(spec);
        if (parsed.isEmpty()) {
            return List.of();
        }
        List<EmbeddedRecipe> out = new ArrayList<>();
        Set<EmbeddedRecipe> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (EmbedSpec.Entry entry : parsed.entries) {
            if (out.size() >= parsed.limit) {
                break;
            }
            List<EmbeddedRecipe> found;
            switch (entry.kind()) {
                case CATEGORY -> {
                    ResourceLocation category = ResourceLocation.tryParse(entry.id());
                    found = category == null ? List.of()
                            : safe(() -> embedForCategory(category, parsed.limit - out.size()));
                }
                case TAG -> found = embedTag(entry.id(), parsed.limit - out.size());
                case RECIPE -> found = embedPlain(entry.id(), parsed.limit - out.size());
                default -> found = List.of();
            }
            for (EmbeddedRecipe recipe : found) {
                if (out.size() >= parsed.limit) {
                    break;
                }
                if (recipe != null && seen.add(recipe)) {
                    out.add(recipe);
                }
            }
        }
        return List.copyOf(out);
    }

    private List<EmbeddedRecipe> embedPlain(String id, int limit) {
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        if (parsed == null) {
            return List.of();
        }
        Optional<EmbeddedRecipe> direct = safe(() -> embed(parsed));
        if (direct != null && direct.isPresent()) {
            return List.of(direct.get());
        }
        return safe(() -> BuiltInRegistries.ITEM.getOptional(parsed)
                .map(item -> embedForOutput(new ItemStack(item), limit)).orElse(List.of()));
    }

    private List<EmbeddedRecipe> embedTag(String id, int limit) {
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        if (parsed == null || limit <= 0) {
            return List.of();
        }
        return safe(() -> {
            List<EmbeddedRecipe> out = new ArrayList<>();
            var tag = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, parsed));
            if (tag.isEmpty()) {
                return List.of();
            }
            for (var holder : tag.get()) {
                Item item = holder.value();
                if (item != null) {
                    out.addAll(embedForOutput(new ItemStack(item), limit - out.size()));
                    if (out.size() >= limit) {
                        break;
                    }
                }
            }
            return out;
        });
    }

    /** True for viewer categories that describe information or guide quests rather than crafting recipes. */
    static boolean isNonRecipeCategory(ResourceLocation categoryId) {
        if (categoryId == null) {
            return false;
        }
        String ns = categoryId.getNamespace();
        String path = categoryId.getPath();
        return ("jei".equals(ns) && "information".equals(path))
                || ("emi".equals(ns) && "info".equals(path))
                || ("minecraft".equals(ns) && "plugins/information".equals(path))
                || (com.kuronami.guide.Constants.MOD_ID.equals(ns) && ("quest".equals(path) || "crate".equals(path)));
    }

    private static <T> T safe(java.util.function.Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * The installed viewers, keyed by plugin. More than one can be present (a pack may ship JEI and a viewer that
     * embeds it), and the screen still talks to one: EMI first, then REI, then JEI, the order of their features.
     */
    final class Holder {
        private static final String[] PRIORITY = {"emi", "rei", "jei"};
        private static volatile Map<String, RecipeViewer> viewers = Map.of();
        private static volatile RecipeViewer viewer;

        private Holder() {
        }

        /** Registers a viewer under its plugin name, or removes it when {@code v} is null. */
        public static synchronized void set(String id, RecipeViewer v) {
            if (id == null) {
                return;
            }
            Map<String, RecipeViewer> next = new HashMap<>(viewers);
            if (v == null) {
                next.remove(id);
            } else {
                next.put(id, v);
            }
            viewers = Map.copyOf(next);
            RecipeViewer chosen = null;
            for (String name : PRIORITY) {
                chosen = next.get(name);
                if (chosen != null) {
                    break;
                }
            }
            viewer = chosen;
        }

        public static RecipeViewer get() {
            return viewer;
        }

        /** Whether JEI itself is currently registered (only JEI fires reload start/end lifecycle hooks). */
        public static boolean hasJei() {
            return viewers.containsKey("jei");
        }
    }
}
