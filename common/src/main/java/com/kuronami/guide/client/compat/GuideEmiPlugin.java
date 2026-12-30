package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.EmbeddedRecipe;
import com.kuronami.guide.client.InventoryQuestButton;
import com.kuronami.guide.client.RecipePanelStyle;
import com.kuronami.guide.client.RecipeViewer;
import com.kuronami.guide.client.viewer.QuestViewerData;
import com.kuronami.guide.item.HiddenItems;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTextTooltip;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * EMI's side of {@link RecipeViewer}. The class carries no annotation: the Fabric entrypoint names it, and the NeoForge
 * subclass is the one EMI's annotation scanner finds. It is only loaded when EMI is installed.
 */
public class GuideEmiPlugin implements EmiPlugin {

    private static final AtomicBoolean WARNED = new AtomicBoolean();

    @Override
    public void register(EmiRegistry registry) {
        for (ItemStack hidden : HiddenItems.allStacks()) {
            registry.removeEmiStacks(EmiStack.of(hidden));
        }
        // a category with nothing to show is not registered at all (no empty tab in EMI's list)
        List<CrateViewerData.Recipe> crates = CrateViewerData.all().stream()
                .filter(crate -> !crate.contents().isEmpty()).toList();
        if (!crates.isEmpty()) {
            registry.addCategory(CrateViewerEmiCategory.CATEGORY);
            registry.addWorkstation(CrateViewerEmiCategory.CATEGORY, EmiStack.of(ViewerIcons.crate()));
            for (CrateViewerData.Recipe crate : crates) {
                registry.addRecipe(new CrateViewerEmiRecipe(crate));
            }
        }
        List<QuestViewerRecipe> quests = QuestViewerData.index().hits().stream()
                .map(QuestViewerRecipe::new)
                .filter(recipe -> !recipe.stacks().isEmpty())
                .toList();
        if (!quests.isEmpty()) {
            registry.addCategory(QuestViewerEmiCategory.CATEGORY);
            registry.addWorkstation(QuestViewerEmiCategory.CATEGORY, EmiStack.of(QuestViewerRecipe.book()));
            for (QuestViewerRecipe recipe : quests) {
                registry.addRecipe(new QuestViewerEmiRecipe(recipe));
            }
        }
        registry.addGenericExclusionArea((screen, consumer) -> {
            for (Rect2i r : InventoryQuestButton.exclusionRects(screen)) {
                consumer.accept(new Bounds(r.getX(), r.getY(), r.getWidth(), r.getHeight()));
            }
        });
        QuestViewerData.setRefreshHook(GuideEmiPlugin::reload);
        RecipeViewer.Holder.set("emi", new Viewer());
    }

    /**
     * EMI builds its list once per reload; ask it to rebuild after the index has been quiet. Returns {@code false}
     * while EMI is still loading (the caller keeps the request pending) and {@code true} once it was asked.
     */
    private static boolean reload() {
        if (Minecraft.getInstance().level == null) {
            return false;
        }
        try {
            Class<?> manager = Class.forName("dev.emi.emi.runtime.EmiReloadManager");
            if (!(Boolean) manager.getMethod("isLoaded").invoke(null)) {
                return false;
            }
            manager.getMethod("reload").invoke(null);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            if (WARNED.compareAndSet(false, true)) {
                Constants.LOG.warn("EMI is present but its reload entry point could not be called", ex);
            }
            return true;
        }
    }

    /** Whether EMI has finished building its recipe list; {@code true} when that cannot be asked, as before. */
    private static boolean emiLoaded() {
        try {
            return (Boolean) Class.forName("dev.emi.emi.runtime.EmiReloadManager").getMethod("isLoaded").invoke(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            return true;
        }
    }

    private static final class Viewer implements RecipeViewer {

        /**
         * Recipes are looked up once per id; a fresh viewer is made on every EMI reload. EMI registers this viewer
         * before its recipe list is built and builds it off-thread after joining, so a page opened in that window
         * is answered without caching: the miss must not stick once EMI finishes.
         */
        private final Map<ResourceLocation, Optional<EmbeddedRecipe>> embeds = new HashMap<>();
        private final Map<String, List<EmbeddedRecipe>> lists = new HashMap<>();

        @Override
        public Optional<EmbeddedRecipe> embed(ResourceLocation recipeId) {
            Optional<EmbeddedRecipe> known = embeds.get(recipeId);
            if (known != null) {
                return known;
            }
            if (!emiLoaded()) {
                return Optional.empty();
            }
            return embeds.computeIfAbsent(recipeId, id -> {
                EmiRecipe recipe;
                try {
                    recipe = EmiApi.getRecipeManager().getRecipe(id);
                } catch (RuntimeException ex) {
                    Constants.LOG.warn("EMI could not look up recipe {}", id, ex);
                    return Optional.empty();
                }
                if (recipe == null) {
                    return Optional.empty();
                }
                return build(recipe);
            });
        }

        private static Optional<EmbeddedRecipe> build(EmiRecipe recipe) {
            List<Widget> widgets = new ArrayList<>();
            try {
                recipe.addWidgets(new WidgetHolder() {
                    @Override
                    public int getWidth() {
                        return recipe.getDisplayWidth();
                    }

                    @Override
                    public int getHeight() {
                        return recipe.getDisplayHeight();
                    }

                    @Override
                    public <T extends Widget> T add(T widget) {
                        widgets.add(widget);
                        return widget;
                    }
                });
            } catch (RuntimeException ex) {
                Constants.LOG.warn("EMI recipe {} could not be laid out for embedding", recipe.getId(), ex);
                return Optional.empty();
            }
            return Optional.of(new EmiEmbedded(recipe, List.copyOf(widgets)));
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
            if (!emiLoaded()) {
                return List.of();
            }
            List<EmbeddedRecipe> out = new ArrayList<>();
            try {
                for (EmiRecipe recipe : EmiApi.getRecipeManager()
                        .getRecipesByOutput(EmiStack.of(output.copyWithCount(1)))) {
                    if (out.size() >= limit) {
                        break;
                    }
                    if (recipe != null && (recipe.getCategory() == null
                            || !RecipeViewer.isNonRecipeCategory(recipe.getCategory().getId()))) {
                        build(recipe).ifPresent(out::add);
                    }
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("EMI output lookup failed", ex);
                return List.of();
            }
            List<EmbeddedRecipe> result = List.copyOf(out);
            lists.put(key, result);
            return result;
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
            if (!emiLoaded()) {
                return List.of();
            }
            List<EmbeddedRecipe> out = new ArrayList<>();
            try {
                var manager = EmiApi.getRecipeManager();
                for (var category : manager.getCategories()) {
                    if (category == null || !categoryId.equals(category.getId())) {
                        continue;
                    }
                    for (EmiRecipe recipe : manager.getRecipes(category)) {
                        if (out.size() >= limit) {
                            break;
                        }
                        if (recipe != null) {
                            build(recipe).ifPresent(out::add);
                        }
                    }
                    break;
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("EMI category {} could not be laid out", categoryId, ex);
                return List.of();
            }
            List<EmbeddedRecipe> result = List.copyOf(out);
            lists.put(key, result);
            return result;
        }

        @Override
        public void showRecipes(ItemStack stack) {
            if (!stack.isEmpty()) {
                EmiApi.displayRecipes(EmiStack.of(stack.copyWithCount(1)));
            }
        }

        @Override
        public void showUses(ItemStack stack) {
            if (!stack.isEmpty()) {
                EmiApi.displayUses(EmiStack.of(stack.copyWithCount(1)));
            }
        }

        @Override
        public boolean typing() {
            return EmiApi.isSearchFocused();
        }

        @Override
        public ItemStack underMouse() {
            EmiStackInteraction hit = EmiApi.getHoveredStack(false);
            if (hit == null || hit.isEmpty()) {
                return ItemStack.EMPTY;
            }
            for (EmiStack stack : hit.getStack().getEmiStacks()) {
                ItemStack item = stack.getItemStack();
                if (!item.isEmpty()) {
                    return item;
                }
            }
            return ItemStack.EMPTY;
        }
    }

    /**
     * EMI's widgets for one recipe on EMI's own panel. EMI draws its recipes on the grey panel of its recipe screen
     * and its text assumes that ground, so a book that asks for the native look keeps it: the 9x9 nine-patch at the
     * top-left of {@code emi:textures/gui/background.png}, 4px corners around a 1px centre, as EMI's
     * {@code RecipeScreen} draws it. Every other book draws its recipe panel instead (see RecipePanelStyle).
     * The recipe sits {@link #PAD} inside the panel.
     */
    private static final class EmiEmbedded implements EmbeddedRecipe {

        private static final ResourceLocation PANEL = ResourceLocation.fromNamespaceAndPath("emi",
                "textures/gui/background.png");
        private static final int CORNER = 4;
        private static final int PAD = 5;

        private final EmiRecipe recipe;
        private final List<Widget> widgets;

        private EmiEmbedded(EmiRecipe recipe, List<Widget> widgets) {
            this.recipe = recipe;
            this.widgets = widgets;
        }

        @Override
        public int width() {
            return recipe.getDisplayWidth() + PAD * 2;
        }

        @Override
        public int height() {
            return recipe.getDisplayHeight() + PAD * 2;
        }

        @Override
        public String dedupeKey() {
            var category = recipe.getCategory();
            String categoryId = category != null ? String.valueOf(category.getId()) : "emi";
            return categoryId + "|"
                    + (recipe.getId() != null ? recipe.getId() : System.identityHashCode(recipe));
        }

        private static void panel(GuiGraphics g, int x, int y, int w, int h) {
            if (!RecipePanelStyle.isNative()) {
                RecipePanelStyle.draw(g, x, y, w, h);
                return;
            }
            int c = CORNER;
            int midW = Math.max(0, w - 2 * c);
            int midH = Math.max(0, h - 2 * c);
            g.blit(PANEL, x, y, c, c, 0, 0, c, c, 256, 256);
            g.blit(PANEL, x + c, y, midW, c, c, 0, 1, c, 256, 256);
            g.blit(PANEL, x + c + midW, y, c, c, c + 1, 0, c, c, 256, 256);
            g.blit(PANEL, x, y + c, c, midH, 0, c, c, 1, 256, 256);
            g.blit(PANEL, x + c, y + c, midW, midH, c, c, 1, 1, 256, 256);
            g.blit(PANEL, x + c + midW, y + c, c, midH, c + 1, c, c, 1, 256, 256);
            g.blit(PANEL, x, y + c + midH, c, c, 0, c + 1, c, c, 256, 256);
            g.blit(PANEL, x + c, y + c + midH, midW, c, c, c + 1, 1, c, 256, 256);
            g.blit(PANEL, x + c + midW, y + c + midH, c, c, c + 1, c + 1, c, c, 256, 256);
        }

        @Override
        public void render(GuiGraphics g, int x, int y, int mouseX, int mouseY, float partialTick) {
            panel(g, x, y, width(), height());
            g.pose().pushPose();
            g.pose().translate(x + PAD, y + PAD, 0);
            try {
                for (Widget widget : widgets) {
                    widget.render(g, mouseX - x - PAD, mouseY - y - PAD, partialTick);
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("EMI widget of recipe {} failed to render", recipe.getId(), ex);
            } finally {
                g.pose().popPose();
            }
        }

        @Override
        public List<Component> tooltip(int panelX, int panelY) {
            int mouseX = panelX - PAD;
            int mouseY = panelY - PAD;
            for (Widget widget : widgets) {
                if (!widget.getBounds().contains(mouseX, mouseY)) {
                    continue;
                }
                List<Component> lines = new ArrayList<>();
                for (ClientTooltipComponent part : widget.getTooltip(mouseX, mouseY)) {
                    Component line = textLine(part);
                    if (line != null) {
                        lines.add(line);
                    }
                }
                if (!lines.isEmpty()) {
                    return lines;
                }
            }
            return List.of();
        }

        @Override
        public boolean mouseClicked(int panelX, int panelY, int button) {
            int mouseX = panelX - PAD;
            int mouseY = panelY - PAD;
            for (int i = widgets.size() - 1; i >= 0; i--) {
                Widget widget = widgets.get(i);
                if (widget.getBounds().contains(mouseX, mouseY) && widget.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * A text tooltip part as a component with its styles kept; image parts (bundle and map previews) have no
         * text form and are left out. {@code ClientTextTooltip} keeps its sequence in a private field with no
         * accessor, so the line is read back from it.
         */
        private static Component textLine(ClientTooltipComponent part) {
            if (!(part instanceof ClientTextTooltip text)) {
                return null;
            }
            FormattedCharSequence seq;
            try {
                var field = ClientTextTooltip.class.getDeclaredField("text");
                field.setAccessible(true);
                seq = (FormattedCharSequence) field.get(text);
            } catch (ReflectiveOperationException ex) {
                Constants.LOG.warn("Could not read an EMI tooltip line", ex);
                return null;
            }
            MutableComponent out = Component.empty();
            StringBuilder run = new StringBuilder();
            Style[] runStyle = {Style.EMPTY};
            seq.accept((codePoint, style, index) -> {
                if (!style.equals(runStyle[0])) {
                    if (!run.isEmpty()) {
                        out.append(Component.literal(run.toString()).withStyle(runStyle[0]));
                        run.setLength(0);
                    }
                    runStyle[0] = style;
                }
                run.appendCodePoint(codePoint);
                return true;
            });
            if (!run.isEmpty()) {
                out.append(Component.literal(run.toString()).withStyle(runStyle[0]));
            }
            return out;
        }
    }
}
