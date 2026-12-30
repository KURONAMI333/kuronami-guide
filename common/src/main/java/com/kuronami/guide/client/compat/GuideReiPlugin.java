package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.EmbeddedRecipe;
import com.kuronami.guide.client.InventoryQuestButton;
import com.kuronami.guide.client.RecipePanelStyle;
import com.kuronami.guide.client.RecipeViewer;
import com.kuronami.guide.client.viewer.QuestViewerData;
import com.kuronami.guide.item.HiddenItems;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.ClientHelper;
import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.gui.widgets.Panel;
import me.shedaniel.rei.api.client.gui.widgets.Slot;
import me.shedaniel.rei.api.client.gui.widgets.Tooltip;
import me.shedaniel.rei.api.client.gui.widgets.TooltipContext;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.entry.filtering.base.BasicFilteringRule;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.category.CategoryRegistry;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.client.registry.screen.ExclusionZones;
import me.shedaniel.rei.api.client.registry.screen.ScreenRegistry;
import me.shedaniel.rei.api.client.view.ViewSearchBuilder;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.display.DisplaySerializerRegistry;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.plugins.PluginManager;
import me.shedaniel.rei.api.common.registry.ReloadStage;
import me.shedaniel.rei.api.common.util.EntryStacks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * REI's side of {@link RecipeViewer}. The class carries no annotation: the Fabric entrypoint names it, and the NeoForge
 * subclass is the one REI's annotation scanner finds. It is only loaded when REI is installed.
 */
public class GuideReiPlugin implements REIClientPlugin {

    @Override
    public void registerCategories(CategoryRegistry registry) {
        registry.add(new QuestViewerReiCategory());
        registry.add(new CrateViewerReiCategory());
        if (!QuestViewerData.index().hits().isEmpty()) {
            registry.addWorkstations(QuestViewerReiCategory.ID, EntryStacks.of(QuestViewerRecipe.book()));
        }
    }

    @Override
    public void registerBasicEntryFiltering(BasicFilteringRule<?> rule) {
        rule.hide(GuideReiPlugin::hiddenStacks);
    }

    /** The hidden items as REI entry stacks, for the entry list filter. */
    private static List<EntryStack<?>> hiddenStacks() {
        List<EntryStack<?>> out = new ArrayList<>();
        for (ItemStack stack : HiddenItems.allStacks()) {
            out.add(EntryStacks.of(stack));
        }
        return out;
    }

    @Override
    public void registerExclusionZones(ExclusionZones zones) {
        zones.register(InventoryScreen.class, screen -> rectangles(InventoryQuestButton.exclusionRects(screen)));
        zones.register(CreativeModeInventoryScreen.class,
                screen -> rectangles(InventoryQuestButton.exclusionRects(screen)));
    }

    /** The shelf's areas as REI's rectangles (REI overlays must not draw over the buttons). */
    private static List<Rectangle> rectangles(List<Rect2i> areas) {
        List<Rectangle> out = new ArrayList<>(areas.size());
        for (Rect2i area : areas) {
            out.add(new Rectangle(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
        }
        return out;
    }

    @Override
    public void registerDisplays(DisplayRegistry registry) {
        DisplaySerializerRegistry.getInstance().registerNotSerializable(QuestViewerReiCategory.ID);
        DisplaySerializerRegistry.getInstance().registerNotSerializable(CrateViewerReiCategory.ID);
        registry.registerGlobalDisplayGenerator(new QuestViewerReiGenerator());
        registry.registerGlobalDisplayGenerator(new CrateViewerReiGenerator());
    }

    @Override
    public void preStage(PluginManager<REIClientPlugin> manager, ReloadStage stage) {
        if (stage == ReloadStage.START) {
            RecipeViewer.Holder.set("rei", null);
        }
    }

    @Override
    public void postStage(PluginManager<REIClientPlugin> manager, ReloadStage stage) {
        if (stage == ReloadStage.END) {
            RecipeViewer.Holder.set("rei", new Viewer());
        }
    }

    private static final class Viewer implements RecipeViewer {

        /** Displays are looked up once per id; a fresh viewer is made on every REI reload, so misses do not stick. */
        private final Map<ResourceLocation, Optional<EmbeddedRecipe>> embeds = new HashMap<>();
        private final Map<String, List<EmbeddedRecipe>> lists = new HashMap<>();

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Optional<EmbeddedRecipe> embed(ResourceLocation recipeId) {
            return embeds.computeIfAbsent(recipeId, id -> {
                Display display = null;
                for (List<Display> displays : DisplayRegistry.getInstance().getAll().values()) {
                    for (Display candidate : displays) {
                        if (candidate.getDisplayLocation().filter(id::equals).isPresent()) {
                            display = candidate;
                            break;
                        }
                    }
                    if (display != null) {
                        break;
                    }
                }
                if (display == null) {
                    return Optional.empty();
                }
                return build(display);
            });
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static Optional<EmbeddedRecipe> build(Display display) {
            var config = CategoryRegistry.getInstance().tryGet(display.getCategoryIdentifier());
            if (config.isEmpty()) {
                return Optional.empty();
            }
            DisplayCategory category = config.get().getCategory();
            try {
                int w = category.getDisplayWidth(display);
                int h = category.getDisplayHeight();
                if (w <= 0 || h <= 0) {
                    return Optional.empty();
                }
                List<Widget> widgets = category.setupDisplay(display, new Rectangle(0, 0, w, h));
                // REI's own panel is kept only for a book that asks for the native look; the embed draws the
                // guide's panel otherwise (the predicate is asked every frame, so the cached widgets stay shared)
                for (Widget widget : widgets) {
                    if (widget instanceof Panel panel) {
                        panel.rendering(p -> RecipePanelStyle.isNative());
                    }
                }
                String key = String.valueOf(display.getCategoryIdentifier().getIdentifier()) + "|"
                        + display.getDisplayLocation().map(Object::toString)
                                .orElseGet(() -> String.valueOf(System.identityHashCode(display)));
                return Optional.of(new ReiEmbedded(w, h, List.copyOf(widgets), key));
            } catch (RuntimeException ex) {
                Constants.LOG.warn("REI display {} could not be laid out for embedding",
                        display.getDisplayLocation().orElse(null), ex);
                return Optional.empty();
            }
        }

        @Override
        public List<EmbeddedRecipe> embedForOutput(ItemStack output, int limit) {
            if (output == null || output.isEmpty() || limit <= 0) {
                return List.of();
            }
            var itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.getItem());
            String key = "out:" + itemId + "#" + limit;
            List<EmbeddedRecipe> known = lists.get(key);
            if (known != null) {
                return known;
            }
            List<EmbeddedRecipe> out = new ArrayList<>();
            try {
                for (List<Display> displays : DisplayRegistry.getInstance().getAll().values()) {
                    for (Display display : displays) {
                        if (out.size() >= limit) {
                            break;
                        }
                        if (display != null && !RecipeViewer.isNonRecipeCategory(
                                display.getCategoryIdentifier().getIdentifier()) && outputs(display, output)) {
                            build(display).ifPresent(out::add);
                        }
                    }
                    if (out.size() >= limit) {
                        break;
                    }
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("REI output lookup failed", ex);
                return List.of();
            }
            List<EmbeddedRecipe> result = List.copyOf(out);
            lists.put(key, result);
            return result;
        }

        private static boolean outputs(Display display, ItemStack output) {
            for (var ingredient : display.getOutputEntries()) {
                for (EntryStack<?> stack : ingredient) {
                    Object value = stack.getValue();
                    if (value instanceof ItemStack item && !item.isEmpty()
                            && item.getItem() == output.getItem()) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public List<EmbeddedRecipe> embedForCategory(ResourceLocation categoryId, int limit) {
            if (categoryId == null || limit <= 0) {
                return List.of();
            }
            String key = "cat:" + categoryId + "#" + limit;
            List<EmbeddedRecipe> known = lists.get(key);
            if (known != null) {
                return known;
            }
            List<EmbeddedRecipe> out = new ArrayList<>();
            try {
                var all = DisplayRegistry.getInstance().getAll();
                List<Display> displays = null;
                var exact = me.shedaniel.rei.api.common.category.CategoryIdentifier.of(categoryId);
                if (all.containsKey(exact)) {
                    displays = all.get(exact);
                } else {
                    for (var entrySet : all.entrySet()) {
                        var id = entrySet.getKey().getIdentifier();
                        // REI files crafting under minecraft:plugins/crafting and information under
                        // roughlyenoughitems:plugins/information, while pages name the bare category id
                        if (id.equals(categoryId) || (id.getNamespace().equals(categoryId.getNamespace())
                                && id.getPath().equals("plugins/" + categoryId.getPath()))) {
                            displays = entrySet.getValue();
                            break;
                        }
                    }
                }
                if (displays != null) {
                    for (Display display : displays) {
                        if (out.size() >= limit) {
                            break;
                        }
                        if (display != null) {
                            build(display).ifPresent(out::add);
                        }
                    }
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("REI category {} could not be laid out", categoryId, ex);
                return List.of();
            }
            List<EmbeddedRecipe> result = List.copyOf(out);
            lists.put(key, result);
            return result;
        }

        @Override
        public void showRecipes(ItemStack stack) {
            show(stack, false);
        }

        @Override
        public void showUses(ItemStack stack) {
            show(stack, true);
        }

        private static void show(ItemStack stack, boolean uses) {
            if (stack.isEmpty()) {
                return;
            }
            ViewSearchBuilder builder = ViewSearchBuilder.builder();
            EntryStack<ItemStack> entry = EntryStacks.of(stack.copyWithCount(1));
            if (uses) {
                builder.addUsagesFor(entry);
            } else {
                builder.addRecipesFor(entry);
            }
            ClientHelper.getInstance().openView(builder);
        }

        @Override
        public boolean typing() {
            var field = REIRuntime.getInstance().getSearchTextField();
            return field != null && field.isFocused();
        }

        @Override
        public ItemStack underMouse() {
            Minecraft mc = Minecraft.getInstance();
            Screen screen = mc.screen;
            if (screen == null) {
                return ItemStack.EMPTY;
            }
            double sx = mc.getWindow().getGuiScaledWidth() / (double) mc.getWindow().getScreenWidth();
            double sy = mc.getWindow().getGuiScaledHeight() / (double) mc.getWindow().getScreenHeight();
            Point point = new Point((int) (mc.mouseHandler.xpos() * sx), (int) (mc.mouseHandler.ypos() * sy));
            EntryStack<?> stack = ScreenRegistry.getInstance().getFocusedStack(screen, point);
            return stack != null && stack.getValue() instanceof ItemStack item ? item : ItemStack.EMPTY;
        }
    }

    /**
     * One REI display's widgets, laid out at the origin and drawn at the caller's place. REI widgets read the
     * pointer from a static stack, so the caller's local pointer is pushed for the duration of each call.
     */
    private static final class ReiEmbedded implements EmbeddedRecipe {

        private final int width;
        private final int height;
        private final List<Widget> widgets;
        private final String dedupeKey;

        private ReiEmbedded(int width, int height, List<Widget> widgets, String dedupeKey) {
            this.width = width;
            this.height = height;
            this.widgets = widgets;
            this.dedupeKey = dedupeKey;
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

        @Override
        public void render(GuiGraphics g, int x, int y, int mouseX, int mouseY, float partialTick) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            Widget.pushMouse(new Point(mouseX - x, mouseY - y));
            try {
                if (!RecipePanelStyle.isNative()) {
                    RecipePanelStyle.draw(g, 0, 0, width, height);
                }
                // the plain overload: REI's (graphics, bounds, ...) one is deprecated and, on a slot, stretches the
                // slot to those bounds for the call, which drew every item at the whole display's size
                for (Widget widget : widgets) {
                    widget.render(g, mouseX - x, mouseY - y, partialTick);
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("REI widget failed to render", ex);
            } finally {
                Widget.popMouse();
                g.pose().popPose();
            }
        }

        @Override
        public List<Component> tooltip(int mouseX, int mouseY) {
            Widget.pushMouse(new Point(mouseX, mouseY));
            try {
                var context = TooltipContext.of(new Point(mouseX, mouseY), Item.TooltipContext.EMPTY);
                for (Widget widget : widgets) {
                    if (!widget.containsMouse(mouseX, mouseY)) {
                        continue;
                    }
                    Tooltip tip = widget instanceof Slot slot ? slot.getCurrentTooltip(context) : widget.getTooltip(context);
                    if (tip == null) {
                        continue;
                    }
                    List<Component> lines = new ArrayList<>();
                    for (Tooltip.Entry entry : tip.entries()) {
                        if (entry.isText() && entry.getAsText() != null) {
                            lines.add(entry.getAsText());
                        }
                    }
                    if (!lines.isEmpty()) {
                        return lines;
                    }
                }
                return List.of();
            } finally {
                Widget.popMouse();
            }
        }

        @Override
        public boolean mouseClicked(int mouseX, int mouseY, int button) {
            Widget.pushMouse(new Point(mouseX, mouseY));
            try {
                for (int i = widgets.size() - 1; i >= 0; i--) {
                    if (widgets.get(i).mouseClicked(mouseX, mouseY, button)) {
                        return true;
                    }
                }
                return false;
            } finally {
                Widget.popMouse();
            }
        }
    }
}
