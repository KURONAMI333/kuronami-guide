package com.kuronami.guide.client.compat;

import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.helpers.IJeiHelpers;
import mezz.jei.api.recipe.IRecipeCategoriesLookup;
import mezz.jei.api.recipe.IRecipeLookup;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JEI embed index: built once per runtime from a full category walk, then answered from the map (a miss
 * included) without walking again; {@code buildIndex} files every id JEI names, first category winning.
 * The runtime is a {@link Proxy} fake answering only what the index builder and {@code embedOne} ask.
 */
class GuideJeiEmbedIndexTest {

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("test", path);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class || type == long.class || type == short.class || type == byte.class) {
            return 0;
        }
        if (type == double.class || type == float.class) {
            return 0.0;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(GuideJeiEmbedIndexTest.class.getClassLoader(),
                new Class<?>[]{iface}, handler);
    }

    /** A lookup stand-in: {@code includeHidden()} is itself, {@code get()} streams the given items. */
    private static <T> T lookup(Class<T> iface, List<?> items) {
        return proxy(iface, (self, method, args) -> switch (method.getName()) {
            case "includeHidden" -> self;
            case "get" -> items.stream();
            default -> defaultValue(method.getReturnType());
        });
    }

    /** A fake JEI runtime: category one holds recipes naming {@code a} and {@code b}; category two names
     *  {@code a} again (the first category keeps the id). No layout drawable is ever made. */
    private static final class FakeJei {

        final AtomicInteger categoryLookups = new AtomicInteger();
        final Map<RecipeType<?>, List<Object>> recipesByType = new HashMap<>();
        final Map<Object, ResourceLocation> nameByRecipe = new HashMap<>();
        final IJeiRuntime runtime;

        FakeJei() {
            IRecipeCategory<String> first = category("cat1", Map.of("r:a", id("a"), "r:b", id("b")));
            IRecipeCategory<String> second = category("cat2", Map.of("r:dup", id("a")));
            List<IRecipeCategory<?>> categories = List.of(first, second);

            IRecipeManager manager = proxy(IRecipeManager.class, (self, method, args) -> switch (method.getName()) {
                case "createRecipeCategoryLookup" -> {
                    categoryLookups.incrementAndGet();
                    yield lookup(IRecipeCategoriesLookup.class, categories);
                }
                case "createRecipeLookup" -> lookup(IRecipeLookup.class,
                        recipesByType.getOrDefault(args[0], List.of()));
                case "createRecipeLayoutDrawable" -> Optional.empty();
                default -> defaultValue(method.getReturnType());
            });
            IFocusFactory focusFactory = proxy(IFocusFactory.class,
                    (self, method, args) -> defaultValue(method.getReturnType()));
            IJeiHelpers helpers = proxy(IJeiHelpers.class, (self, method, args) -> switch (method.getName()) {
                case "getFocusFactory" -> focusFactory;
                default -> defaultValue(method.getReturnType());
            });
            runtime = proxy(IJeiRuntime.class, (self, method, args) -> switch (method.getName()) {
                case "getRecipeManager" -> manager;
                case "getJeiHelpers" -> helpers;
                default -> defaultValue(method.getReturnType());
            });
        }

        private IRecipeCategory<String> category(String typeId, Map<String, ResourceLocation> recipes) {
            RecipeType<String> type = new RecipeType<>(id(typeId), String.class);
            List<Object> held = new java.util.ArrayList<>();
            for (Map.Entry<String, ResourceLocation> recipe : recipes.entrySet()) {
                held.add(recipe.getKey());
                nameByRecipe.put(recipe.getKey(), recipe.getValue());
            }
            recipesByType.put(type, held);
            return proxy(IRecipeCategory.class, (self, method, args) -> switch (method.getName()) {
                case "getRecipeType" -> type;
                case "getRegistryName" -> nameByRecipe.get(args[0]);
                default -> defaultValue(method.getReturnType());
            });
        }
    }

    @Test
    void buildIndexFilesEveryNamedRecipeFirstCategoryWins() {
        FakeJei jei = new FakeJei();
        Map<ResourceLocation, GuideJeiPlugin.RecipeRef> index = GuideJeiPlugin.buildIndex(jei.runtime);
        assertEquals(java.util.Set.of(id("a"), id("b")), index.keySet());
        assertEquals("r:a", index.get(id("a")).recipe(), "the first category naming an id keeps it");
        assertEquals("r:b", index.get(id("b")).recipe());
    }

    @Test
    void theIndexIsBuiltOncePerRuntimeAndRebuiltWhenItIsReset() {
        FakeJei jei = new FakeJei();
        GuideJeiPlugin plugin = new GuideJeiPlugin();

        assertTrue(plugin.embedOne(jei.runtime, id("a")).isEmpty(), "no drawable, but the index was built");
        assertEquals(1, jei.categoryLookups.get(), "the first embed walks the categories once");
        plugin.embedOne(jei.runtime, id("b"));
        plugin.embedOne(jei.runtime, id("absent"));
        assertEquals(1, jei.categoryLookups.get(), "later embeds (hit or miss) are answered from the index");

        plugin.recipeIndex = null; // what a JEI reload does via onRuntimeAvailable
        plugin.embedOne(jei.runtime, id("a"));
        assertEquals(2, jei.categoryLookups.get(), "a replaced runtime rebuilds its index");
    }
}
