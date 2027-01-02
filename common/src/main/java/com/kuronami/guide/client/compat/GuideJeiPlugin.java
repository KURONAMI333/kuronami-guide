package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.client.EmbeddedRecipe;
import com.kuronami.guide.client.InventoryQuestButton;
import com.kuronami.guide.client.RecipePanelStyle;
import com.kuronami.guide.client.RecipeViewer;
import com.kuronami.guide.client.viewer.QuestViewerData;
import com.kuronami.guide.client.viewer.QuestViewerIndex;
import com.kuronami.guide.client.viewer.QuestViewerIndex.Hit;
import com.kuronami.guide.item.HiddenItems;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.drawable.IScalableDrawable;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.advanced.IRecipeManagerPlugin;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.api.runtime.IJeiKeyMapping;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * JEI's side of {@link RecipeViewer}. JEI finds this class itself (the annotation on NeoForge, the {@code jei_mod_plugin}
 * entrypoint on Fabric), so it is only ever loaded when JEI is installed.
 */
@JeiPlugin
public final class GuideJeiPlugin implements IModPlugin {

    /** Embedded layouts by recipe id, rebuilt per runtime; cleared when the runtime goes away. */
    private final Map<ResourceLocation, Optional<EmbeddedRecipe>> embeds = new HashMap<>();

    /** Carousel layouts by output item and category, per runtime like {@link #embeds}. */
    private final Map<String, List<EmbeddedRecipe>> outputEmbeds = new HashMap<>();
    private final Map<String, List<EmbeddedRecipe>> categoryEmbeds = new HashMap<>();

    /**
     * The background JEI draws behind a laid-out recipe when the guide supplies one: the current book's recipe
     * panel ({@link RecipePanelStyle}). A book that asks for the viewer's own panel is drawn from JEI's default
     * layout instead, so this one never paints over it.
     */
    private static final IScalableDrawable KG_RECIPE_BACKGROUND = (g, x, y, w, h) -> {
        if (!RecipePanelStyle.isNative()) {
            RecipePanelStyle.draw(g, x, y, w, h);
        }
    };

    /** Makes the layout JEI draws: the default one, or the guide's background; built lazily for the native look. */
    private interface LayoutFactory {
        IRecipeLayoutDrawable<?> create();
    }

    /** Every recipe id JEI knows, mapped to its category and recipe: built once per runtime on the first
     *  embed (JEI has no by-id lookup, so the alternative is walking every category for every id, hit or miss);
     *  null until built, and reset whenever the runtime is replaced or goes away (a JEI reload).
     *  Package-visible for the index test. */
    Map<ResourceLocation, RecipeRef> recipeIndex;

    /** One indexed recipe: its category (raw, as JEI's lookup hands it out) and the recipe object for it.
     *  Package-visible for the index test. */
    @SuppressWarnings("rawtypes")
    record RecipeRef(IRecipeCategory category, Object recipe) {
    }

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "jei");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new QuestViewerJeiCategory(registration.getJeiHelpers().getGuiHelper()),
                new CrateViewerJeiCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    /**
     * Known JEI limitation, accepted: JEI computes the unfocused category list once and caches it
     * ({@code recipeCategoriesVisibleCache}). If the player opens that list before the bundle has synced, this
     * category stays out of it until JEI reloads. The focused lookups below are live, so nothing else is stale.
     */
    @Override
    public void registerAdvanced(IAdvancedRegistration registration) {
        registration.addRecipeManagerPlugin(new QuestViewerRecipeManager());
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(QuestViewerRecipe.book(), QuestViewerJeiCategory.TYPE);
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGuiContainerHandler(InventoryScreen.class, new IGuiContainerHandler<>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(InventoryScreen screen) {
                return InventoryQuestButton.exclusionRects(screen);
            }
        });
        registration.addGuiContainerHandler(CreativeModeInventoryScreen.class, new IGuiContainerHandler<>() {
            @Override
            public List<Rect2i> getGuiExtraAreas(CreativeModeInventoryScreen screen) {
                return InventoryQuestButton.exclusionRects(screen);
            }
        });
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        embeds.clear();
        outputEmbeds.clear();
        categoryEmbeds.clear();
        recipeIndex = null;
        try {
            List<ItemStack> hidden = HiddenItems.allStacks();
            if (!hidden.isEmpty()) {
                try {
                    runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hidden);
                } catch (RuntimeException ex) {
                    Constants.LOG.warn("JEI could not hide the guide's admin items", ex);
                }
            }
            RecipeViewer.Holder.set("jei", new RecipeViewer() {
            @Override
            public void showRecipes(ItemStack stack) {
                show(runtime, stack, RecipeIngredientRole.OUTPUT);
            }

            @Override
            public void showUses(ItemStack stack) {
                show(runtime, stack, RecipeIngredientRole.INPUT);
            }

            @Override
            public void showQuestUses(ItemStack stack) {
                if (stack.isEmpty()) {
                    return;
                }
                var focus = runtime.getJeiHelpers().getFocusFactory()
                        .createFocus(RecipeIngredientRole.INPUT, VanillaTypes.ITEM_STACK, stack.copyWithCount(1));
                var manager = runtime.getRecipeManager();
                var category = manager.getRecipeCategory(QuestViewerJeiCategory.TYPE);
                List<QuestViewerRecipe> recipes = manager.createRecipeLookup(QuestViewerJeiCategory.TYPE)
                        .limitFocus(List.of(focus)).get().toList();
                runtime.getRecipesGui().showRecipes(category, recipes, List.of(focus));
            }

            @Override
            public void showCrates() {
                showCrates(null);
            }

            @Override
            public void showCrates(String tableId) {
                List<CrateViewerData.Recipe> recipes = CrateViewerData.all();
                if (recipes.isEmpty()) {
                    return;
                }
                // one table opens on its own card; without a table the category starts at its first one
                CrateViewerData.Recipe target = tableId == null ? null
                        : recipes.stream().filter(r -> r.tableId().equals(tableId)).findFirst().orElse(null);
                List<IFocus<?>> focus = target == null ? List.of()
                        : List.of(runtime.getJeiHelpers().getFocusFactory()
                                .createFocus(RecipeIngredientRole.INPUT, VanillaTypes.ITEM_STACK, target.crate()));
                runtime.getRecipesGui().showRecipes(
                        runtime.getRecipeManager().getRecipeCategory(CrateViewerJeiCategory.TYPE), recipes, focus);
            }

            @Override
            public boolean typing() {
                return runtime.getIngredientListOverlay().hasKeyboardFocus();
            }

            @Override
            public boolean isBookmarkKey(int key, int scan) {
                return runtime.getKeyMappings().getBookmark()
                        .isActiveAndMatches(InputConstants.Type.KEYSYM.getOrCreate(key));
            }

            @Override
            public Boolean toggleBookmark(ItemStack stack) {
                if (stack.isEmpty()) {
                    return null;
                }
                return runtime.getIngredientManager()
                        .createTypedIngredient(VanillaTypes.ITEM_STACK, stack.copyWithCount(1), true)
                        .map(typed -> {
                            var bookmarks = runtime.getBookmarkManager();
                            if (bookmarks.contains(typed)) {
                                return bookmarks.remove(typed) ? Boolean.FALSE : null;
                            }
                            return bookmarks.add(typed) ? Boolean.TRUE : null;
                        }).orElse(null);
            }

            @Override
            public ItemStack underMouse() {
                ItemStack s = stackOf(runtime.getIngredientListOverlay().getIngredientUnderMouse());
                if (s.isEmpty()) {
                    s = stackOf(runtime.getBookmarkOverlay().getIngredientUnderMouse());
                }
                if (s.isEmpty()) {
                    s = runtime.getRecipesGui().getIngredientUnderMouse(VanillaTypes.ITEM_STACK).orElse(ItemStack.EMPTY);
                }
                return s;
            }

            @Override
            public Optional<EmbeddedRecipe> embed(ResourceLocation recipeId) {
                return embeds.computeIfAbsent(recipeId, id -> embedOne(runtime, id));
            }

            @Override
            public List<EmbeddedRecipe> embedForOutput(ItemStack output, int limit) {
                return embedOutput(runtime, output, limit);
            }

            @Override
            public List<EmbeddedRecipe> embedForCategory(ResourceLocation categoryId, int limit) {
                return embedCategory(runtime, categoryId, limit);
            }
        });
        } finally {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(ClientProgress::onViewerReloadEnd);
            } else {
                ClientProgress.onViewerReloadEnd();
            }
        }
    }

    @Override
    public void onRuntimeUnavailable() {
        embeds.clear();
        outputEmbeds.clear();
        categoryEmbeds.clear();
        recipeIndex = null;
        RecipeViewer.Holder.set("jei", null);
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.execute(ClientProgress::onViewerReloadStart);
        } else {
            ClientProgress.onViewerReloadStart();
        }
    }

    /**
     * Opens JEI's recipe list for one item: what makes it (OUTPUT), or what uses it (INPUT). Uses focuses both
     * INPUT and CATALYST, the pair JEI's own U key passes, so a machine that only catalyses the recipe is found too.
     */
    private static void show(IJeiRuntime runtime, ItemStack stack, RecipeIngredientRole role) {
        if (stack.isEmpty()) {
            return;
        }
        var focusFactory = runtime.getJeiHelpers().getFocusFactory();
        ItemStack one = stack.copyWithCount(1);
        if (role == RecipeIngredientRole.INPUT) {
            List<IFocus<?>> focus = List.of(
                    focusFactory.createFocus(RecipeIngredientRole.INPUT, VanillaTypes.ITEM_STACK, one),
                    focusFactory.createFocus(RecipeIngredientRole.CATALYST, VanillaTypes.ITEM_STACK, one));
            runtime.getRecipesGui().show(focus);
        } else {
            runtime.getRecipesGui().show(focusFactory.createFocus(role, VanillaTypes.ITEM_STACK, one));
        }
    }

    /**
     * The same lookup for any ingredient type (fluid, energy, ...): what makes it, or the INPUT and CATALYST pair
     * JEI's U key passes for what uses it.
     */
    private static void showTyped(IJeiRuntime runtime, ITypedIngredient<?> typed, boolean uses) {
        var focusFactory = runtime.getJeiHelpers().getFocusFactory();
        if (uses) {
            List<IFocus<?>> focus = List.of(
                    focusFactory.createFocus(RecipeIngredientRole.INPUT, typed),
                    focusFactory.createFocus(RecipeIngredientRole.CATALYST, typed));
            runtime.getRecipesGui().show(focus);
        } else {
            runtime.getRecipesGui().show(focusFactory.createFocus(RecipeIngredientRole.OUTPUT, typed));
        }
    }

    private static ItemStack stackOf(Optional<ITypedIngredient<?>> typed) {
        return typed.flatMap(t -> t.getIngredient(VanillaTypes.ITEM_STACK)).orElse(ItemStack.EMPTY);
    }

    /**
     * The embedded layout for one recipe id, from the per-runtime index (built on the first call). An id JEI does
     * not know is absent from the index and answers empty at once, instead of walking every category again.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    Optional<EmbeddedRecipe> embedOne(IJeiRuntime runtime, ResourceLocation id) {
        if (recipeIndex == null) {
            recipeIndex = buildIndex(runtime);
        }
        RecipeRef ref = recipeIndex.get(id);
        if (ref == null) {
            return Optional.empty();
        }
        var manager = runtime.getRecipeManager();
        var focusGroup = runtime.getJeiHelpers().getFocusFactory().createFocusGroup(List.of());
        try {
            String key = ref.category().getRecipeType().getUid() + "|" + id;
            return layoutFor(manager, ref.category(), ref.recipe(), focusGroup)
                    .map(d -> new JeiEmbedded(d, key,
                            nativeFactory(manager, ref.category(), ref.recipe(), focusGroup), runtime));
        } catch (RuntimeException ex) {
            Constants.LOG.warn("JEI recipe {} could not be laid out", id, ex);
            return Optional.empty();
        }
    }

    /**
     * JEI's layout for one recipe: the guide's recipe panel when the category wants a border, JEI's own otherwise.
     * A runtime too old for the background overload keeps JEI's panel (caught as {@link NoSuchMethodError}).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Optional<IRecipeLayoutDrawable> layoutFor(IRecipeManager manager, IRecipeCategory category,
                                                             Object recipe, IFocusGroup focusGroup) {
        try {
            if (category.needsRecipeBorder()) {
                return manager.createRecipeLayoutDrawable(category, recipe, focusGroup, KG_RECIPE_BACKGROUND, 4);
            }
        } catch (NoSuchMethodError ex) {
            // the runtime predates the background overload: fall through to its own panel
        }
        return manager.createRecipeLayoutDrawable(category, recipe, focusGroup);
    }

    /** JEI's own panel for the same recipe, made only when a native book first asks for it; null when there is none. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static LayoutFactory nativeFactory(IRecipeManager manager, IRecipeCategory category, Object recipe,
                                               IFocusGroup focusGroup) {
        if (!category.needsRecipeBorder()) {
            return null;
        }
        return () -> (IRecipeLayoutDrawable<?>) manager.createRecipeLayoutDrawable(category, recipe, focusGroup)
                .orElse(null);
    }

    /** One drawable for one recipe in one category; empty (with a warning) when JEI cannot lay it out. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Optional<EmbeddedRecipe> drawableFor(IJeiRuntime runtime, IRecipeCategory category, Object recipe) {
        try {
            var manager = runtime.getRecipeManager();
            var focusGroup = runtime.getJeiHelpers().getFocusFactory().createFocusGroup(List.of());
            ResourceLocation name = category.getRegistryName(recipe);
            String key = category.getRecipeType().getUid() + "|"
                    + (name != null ? name : System.identityHashCode(recipe));
            return layoutFor(manager, category, recipe, focusGroup)
                    .map(drawable -> new JeiEmbedded((IRecipeLayoutDrawable) drawable, key,
                            nativeFactory(manager, category, recipe, focusGroup), runtime));
        } catch (RuntimeException ex) {
            Constants.LOG.warn("JEI recipe could not be laid out for embedding", ex);
            return Optional.empty();
        }
    }

    /** Up to {@code limit} recipes whose output is {@code output}, across every category. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    List<EmbeddedRecipe> embedOutput(IJeiRuntime runtime, ItemStack output, int limit) {
        if (output == null || output.isEmpty() || limit <= 0) {
            return List.of();
        }
        var itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.getItem());
        String key = itemId + "#" + limit;
        List<EmbeddedRecipe> known = outputEmbeds.get(key);
        if (known != null) {
            return known;
        }
        List<EmbeddedRecipe> out = new ArrayList<>();
        try {
            var manager = runtime.getRecipeManager();
            var focus = runtime.getJeiHelpers().getFocusFactory()
                    .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, output.copyWithCount(1));
            Set<ResourceLocation> seen = new HashSet<>();
            for (IRecipeCategory category : manager.createRecipeCategoryLookup().get().toList()) {
                if (out.size() >= limit) {
                    break;
                }
                if (RecipeViewer.isNonRecipeCategory(category.getRecipeType().getUid())) {
                    continue;
                }
                List<?> recipes;
                try {
                    recipes = manager.createRecipeLookup(category.getRecipeType())
                            .limitFocus(List.of(focus)).get().toList();
                } catch (RuntimeException ex) {
                    Constants.LOG.warn("JEI category {} could not be searched by output", category.getRecipeType(), ex);
                    continue;
                }
                for (Object recipe : recipes) {
                    if (out.size() >= limit) {
                        break;
                    }
                    ResourceLocation name = category.getRegistryName(recipe);
                    if (name != null && !seen.add(name)) {
                        continue;
                    }
                    drawableFor(runtime, category, recipe).ifPresent(out::add);
                }
            }
        } catch (RuntimeException ex) {
            Constants.LOG.warn("JEI output lookup failed", ex);
            return List.of();
        }
        List<EmbeddedRecipe> result = List.copyOf(out);
        outputEmbeds.put(key, result);
        return result;
    }

    /** Up to {@code limit} recipes of the category JEI names {@code categoryId} by uid. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    List<EmbeddedRecipe> embedCategory(IJeiRuntime runtime, ResourceLocation categoryId, int limit) {
        if (categoryId == null || limit <= 0) {
            return List.of();
        }
        String key = categoryId + "#" + limit;
        List<EmbeddedRecipe> known = categoryEmbeds.get(key);
        if (known != null) {
            return known;
        }
        List<EmbeddedRecipe> out = new ArrayList<>();
        try {
            var manager = runtime.getRecipeManager();
            IRecipeCategory match = null;
            for (IRecipeCategory category : manager.createRecipeCategoryLookup().get().toList()) {
                if (categoryId.equals(category.getRecipeType().getUid())) {
                    match = category;
                    break;
                }
            }
            if (match == null && manager.getRecipeType(categoryId).isPresent()) {
                var type = manager.getRecipeType(categoryId).get();
                for (IRecipeCategory category : manager.createRecipeCategoryLookup().get().toList()) {
                    if (category.getRecipeType().equals(type)) {
                        match = category;
                        break;
                    }
                }
            }
            if (match != null) {
                for (Object recipe : manager.createRecipeLookup(match.getRecipeType()).get().toList()) {
                    if (out.size() >= limit) {
                        break;
                    }
                    drawableFor(runtime, match, recipe).ifPresent(out::add);
                }
            }
        } catch (RuntimeException ex) {
            Constants.LOG.warn("JEI category {} could not be laid out", categoryId, ex);
            return List.of();
        }
        List<EmbeddedRecipe> result = List.copyOf(out);
        categoryEmbeds.put(key, result);
        return result;
    }

    /**
     * The whole id-to-recipe index for this runtime: every category walked once, every recipe JEI names filed
     * under that name (the first category naming an id keeps it). Built lazily by the first embed, so a session
     * that never embeds a recipe never pays for it.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Map<ResourceLocation, RecipeRef> buildIndex(IJeiRuntime runtime) {
        var manager = runtime.getRecipeManager();
        Map<ResourceLocation, RecipeRef> index = new HashMap<>();
        for (IRecipeCategory category : manager.createRecipeCategoryLookup().includeHidden().get().toList()) {
            try {
                for (Object recipe : manager.createRecipeLookup(category.getRecipeType()).includeHidden().get()
                        .toList()) {
                    ResourceLocation name = category.getRegistryName(recipe);
                    if (name != null) {
                        index.putIfAbsent(name, new RecipeRef(category, recipe));
                    }
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("JEI category {} could not be indexed", category.getRecipeType(), ex);
            }
        }
        return index;
    }

    /** JEI's layout drawable as an {@link EmbeddedRecipe}; tooltips stay JEI's own, drawn by {@code drawOverlays}. */
    private static final class JeiEmbedded implements EmbeddedRecipe {

        private final IRecipeLayoutDrawable<?> drawable;
        private final LayoutFactory nativeFactory;
        private final String dedupeKey;
        /** The runtime this embed was made from, for slot lookups; kept per embed like the layout itself. */
        private final IJeiRuntime runtime;
        private final int width;
        private final int height;
        private IRecipeLayoutDrawable<?> nativeDrawable;
        private boolean nativeTried;
        /** The layout the last frame drew, so a click or tick reaches exactly what the player saw. */
        private IRecipeLayoutDrawable<?> lastShown;

        private JeiEmbedded(IRecipeLayoutDrawable<?> drawable, String dedupeKey, LayoutFactory nativeFactory,
                IJeiRuntime runtime) {
            this.drawable = drawable;
            this.nativeFactory = nativeFactory;
            this.dedupeKey = dedupeKey;
            this.runtime = runtime;
            var withBorder = drawable.getRectWithBorder();
            this.width = Math.max(1, withBorder.getWidth());
            this.height = Math.max(1, withBorder.getHeight());
        }

        /**
         * The layout to draw now: JEI's own for a book that asks for the native panel, else the guide's background.
         * The choice is made per frame because the same embed is cached and reused by every book.
         */
        private IRecipeLayoutDrawable<?> shown() {
            if (nativeFactory == null || !RecipePanelStyle.isNative()) {
                return drawable;
            }
            if (!nativeTried) {
                nativeTried = true;
                try {
                    nativeDrawable = nativeFactory.create();
                } catch (RuntimeException ex) {
                    Constants.LOG.warn("JEI recipe {} could not be laid out for the native panel", dedupeKey, ex);
                }
            }
            return nativeDrawable != null ? nativeDrawable : drawable;
        }

        @Override
        public String dedupeKey() {
            return dedupeKey;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        /**
         * Rescues pointer hits on the decorative outer frame of oversized OUTPUT slots (such as crafting/machine
         * 26x26 output bezels around a 16x16 inner item hitbox). Only consulted when JEI's native
         * {@code getSlotUnderMouse} reports empty so adjacent input/catalyst slots are never shadowed.
         */
        @SuppressWarnings("removal")
        private static IRecipeSlotDrawable findRescuedOutputSlot(IRecipeLayoutDrawable<?> active,
                                                                 int mouseX, int mouseY) {
            if (active.getSlotUnderMouse(mouseX, mouseY).isPresent()) {
                return null;
            }
            Rect2i layoutRect = active.getRect();
            int localX = mouseX - layoutRect.getX();
            int localY = mouseY - layoutRect.getY();
            var slotsView = active.getRecipeSlotsView();
            if (slotsView == null) {
                return null;
            }
            for (IRecipeSlotView view : slotsView.getSlotViews(RecipeIngredientRole.OUTPUT)) {
                if (!(view instanceof IRecipeSlotDrawable slot) || slot.isEmpty()) {
                    continue;
                }
                Rect2i inner = slot.getRect();
                if (contains(inner, localX, localY, 4)) {
                    return slot;
                }
                try {
                    Rect2i bg = slot.getAreaIncludingBackground();
                    if (bg != null && contains(bg, localX, localY, 0)) {
                        return slot;
                    }
                } catch (NoSuchMethodError ignored) {
                    // Older JEI runtime: the +/-4px expansion of getRect() above already covers the outer ring.
                }
            }
            return null;
        }

        private static boolean contains(Rect2i r, int x, int y, int pad) {
            return r != null && x >= r.getX() - pad && x < r.getX() + r.getWidth() + pad
                    && y >= r.getY() - pad && y < r.getY() + r.getHeight() + pad;
        }

        @SuppressWarnings("removal")
        private static int[] slotCenter(IRecipeLayoutDrawable<?> active, IRecipeSlotDrawable slot) {
            Rect2i layoutRect = active.getRect();
            Rect2i r = slot.getRect();
            return new int[] {
                    layoutRect.getX() + r.getX() + r.getWidth() / 2,
                    layoutRect.getY() + r.getY() + r.getHeight() / 2
            };
        }

        @Override
        public void render(GuiGraphics g, int x, int y, int mouseX, int mouseY, float partialTick) {
            IRecipeLayoutDrawable<?> active = shown();
            lastShown = active;
            var rect = active.getRect();
            var withBorder = active.getRectWithBorder();
            int offX = Math.max(0, (withBorder.getWidth() - rect.getWidth()) / 2);
            int offY = Math.max(0, (withBorder.getHeight() - rect.getHeight()) / 2);
            active.setPosition(x + offX, y + offY);
            int drawMouseX = mouseX;
            int drawMouseY = mouseY;
            IRecipeSlotDrawable rescued = findRescuedOutputSlot(active, mouseX, mouseY);
            if (rescued != null) {
                int[] c = slotCenter(active, rescued);
                drawMouseX = c[0];
                drawMouseY = c[1];
            }
            active.drawRecipe(g, drawMouseX, drawMouseY);
        }

        /** JEI's tooltips and slot highlights, drawn by the host after its page scissor is lifted. */
        @Override
        public void renderOverlay(GuiGraphics g, int x, int y, int mouseX, int mouseY, float partialTick) {
            IRecipeLayoutDrawable<?> active = lastShown != null ? lastShown : shown();
            var rect = active.getRect();
            var withBorder = active.getRectWithBorder();
            int offX = Math.max(0, (withBorder.getWidth() - rect.getWidth()) / 2);
            int offY = Math.max(0, (withBorder.getHeight() - rect.getHeight()) / 2);
            active.setPosition(x + offX, y + offY);
            IRecipeSlotDrawable rescued = findRescuedOutputSlot(active, mouseX, mouseY);
            if (rescued != null) {
                rescued.drawTooltip(g, mouseX, mouseY);
                return;
            }
            active.drawOverlays(g, mouseX, mouseY);
        }

        /**
         * The layout to act on now, moved to this embed's own origin: the host hands pointer coordinates that are
         * local to the embed, so the layout must sit at (0, 0) plus the border offset before JEI hit-tests them.
         * The next frame repositions it for drawing.
         */
        private IRecipeLayoutDrawable<?> positionedActive() {
            IRecipeLayoutDrawable<?> active = lastShown != null ? lastShown : shown();
            var rect = active.getRect();
            var withBorder = active.getRectWithBorder();
            int offX = Math.max(0, (withBorder.getWidth() - rect.getWidth()) / 2);
            int offY = Math.max(0, (withBorder.getHeight() - rect.getHeight()) / 2);
            active.setPosition(offX, offY);
            return active;
        }

        @Override
        public boolean mouseClicked(int mouseX, int mouseY, int button) {
            IRecipeLayoutDrawable<?> active = positionedActive();
            var input = new MouseInput(InputConstants.Type.MOUSE.getOrCreate(button));
            if (active.getInputHandler().handleInput(mouseX, mouseY, input)) {
                return true;
            }
            IRecipeSlotDrawable rescued = findRescuedOutputSlot(active, mouseX, mouseY);
            if (rescued != null) {
                int[] c = slotCenter(active, rescued);
                if (active.getInputHandler().handleInput(c[0], c[1], input)) {
                    return true;
                }
            }
            if (button == 0) {
                return openSlotLookup(mouseX, mouseY, false);
            }
            if (button == 1) {
                return openSlotLookup(mouseX, mouseY, true);
            }
            return false;
        }

        @Override
        public boolean openSlotLookup(int mouseX, int mouseY, boolean uses) {
            if (runtime == null) {
                return false;
            }
            IRecipeLayoutDrawable<?> active = positionedActive();
            Optional<ITypedIngredient<?>> typed = active.getSlotUnderMouse(mouseX, mouseY)
                    .flatMap(slot -> slot.slot().getDisplayedIngredient());
            if (typed.isEmpty()) {
                IRecipeSlotDrawable rescued = findRescuedOutputSlot(active, mouseX, mouseY);
                if (rescued != null) {
                    typed = rescued.getDisplayedIngredient();
                }
            }
            if (typed.isEmpty()) {
                return false;
            }
            showTyped(runtime, typed.get(), uses);
            return true;
        }

        @Override
        public void tick() {
            IRecipeLayoutDrawable<?> active = lastShown != null ? lastShown : shown();
            active.tick();
        }
    }

    /** A mouse press as JEI's input handlers expect it; not simulated, so handlers act on it for real. */
    private record MouseInput(InputConstants.Key key) implements IJeiUserInput {

        @Override
        public InputConstants.Key getKey() {
            return key;
        }

        @Override
        public int getModifiers() {
            return 0;
        }

        @Override
        public boolean isSimulate() {
            return false;
        }

        @Override
        public boolean is(KeyMapping mapping) {
            return key.getType() == InputConstants.Type.MOUSE && mapping.matchesMouse(key.getValue());
        }

        @Override
        public boolean is(IJeiKeyMapping mapping) {
            return mapping.isActiveAndMatches(key);
        }
    }

    /**
     * Answers JEI's ingredient lookups from the live index, so a quest becomes visible as soon as its chapter arrives
     * and its state text follows the player without rebuilding the display list.
     */
    private static final class QuestViewerRecipeManager implements IRecipeManagerPlugin {

        /** The whole list is only rebuilt when the index is replaced; JEI asks for it on every category open. */
        private static QuestViewerIndex.Index cachedIndex;
        private static List<QuestViewerRecipe> cachedRecipes = List.of();

        @Override
        public <T, V> List<T> getRecipes(IRecipeCategory<T> category, IFocus<V> focus) {
            Object ingredient = focus.getTypedValue().getIngredient();
            if (!(ingredient instanceof ItemStack stack) || stack.isEmpty()) {
                return List.of();
            }
            if (category instanceof CrateViewerJeiCategory) {
                if (focus.getRole() == RecipeIngredientRole.CATALYST) {
                    return stack.is(ViewerIcons.crate().getItem()) ? crateRecipes() : List.of();
                }
                return crateRecipes(stack);
            }
            if (!(category instanceof QuestViewerJeiCategory)) {
                return List.of();
            }
            if (focus.getRole() == RecipeIngredientRole.CATALYST) {
                return stack.is(QuestViewerRecipe.book().getItem()) ? all() : List.of();
            }
            var index = QuestViewerData.index();
            var query = QuestViewerData.query(stack);
            RecipeIngredientRole role = focus.getRole();
            if (role != RecipeIngredientRole.INPUT && role != RecipeIngredientRole.OUTPUT) {
                return List.of();
            }
            List<Hit> hits = role == RecipeIngredientRole.INPUT ? index.uses(query) : index.rewards(query);
            return recipes(hits);
        }

        @Override
        public <T> List<T> getRecipes(IRecipeCategory<T> category) {
            if (category instanceof CrateViewerJeiCategory) {
                return crateRecipes();
            }
            return category instanceof QuestViewerJeiCategory ? all() : List.of();
        }

        @Override
        public <V> List<RecipeType<?>> getRecipeTypes(IFocus<V> focus) {
            Object ingredient = focus.getTypedValue().getIngredient();
            if (!(ingredient instanceof ItemStack stack) || stack.isEmpty()) {
                return List.of();
            }
            if (focus.getRole() == RecipeIngredientRole.CATALYST) {
                List<RecipeType<?>> types = new java.util.ArrayList<>(2);
                if (stack.is(QuestViewerRecipe.book().getItem()) && !all().isEmpty()) {
                    types.add(QuestViewerJeiCategory.TYPE);
                }
                if (stack.is(ViewerIcons.crate().getItem()) && !crateRecipes().isEmpty()) {
                    types.add(CrateViewerJeiCategory.TYPE);
                }
                return types;
            }
            var index = QuestViewerData.index();
            var query = QuestViewerData.query(stack);
            RecipeIngredientRole role = focus.getRole();
            if (role != RecipeIngredientRole.INPUT && role != RecipeIngredientRole.OUTPUT) {
                return List.of();
            }
            List<RecipeType<?>> types = new java.util.ArrayList<>(2);
            // RENDER_ONLY and other roles are not a lookup in this category: only a real input/output focuses it
            boolean has = role == RecipeIngredientRole.INPUT
                    ? !index.uses(query).isEmpty() : !index.rewards(query).isEmpty();
            if (has) {
                types.add(QuestViewerJeiCategory.TYPE);
            }
            if (!CrateViewerData.matching(stack).isEmpty()) {
                types.add(CrateViewerJeiCategory.TYPE);
            }
            return types;
        }

        @SuppressWarnings("unchecked")
        private static <T> List<T> all() {
            var index = QuestViewerData.index();
            if (index != cachedIndex) {
                cachedRecipes = recipes(index.hits());
                cachedIndex = index;
            }
            return (List<T>) cachedRecipes;
        }

        @SuppressWarnings("unchecked")
        private static <T> List<T> recipes(List<Hit> hits) {
            return (List<T>) hits.stream()
                    .map(QuestViewerRecipe::new)
                    .filter(recipe -> !recipe.stacks().isEmpty())
                    .toList();
        }

        @SuppressWarnings("unchecked")
        private static <T> List<T> crateRecipes() {
            return (List<T>) CrateViewerData.all();
        }

        @SuppressWarnings("unchecked")
        private static <T> List<T> crateRecipes(ItemStack stack) {
            return (List<T>) CrateViewerData.matching(stack);
        }
    }
}
