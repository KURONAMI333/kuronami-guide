package com.kuronami.guide.client.compat;

import com.kuronami.guide.Constants;
import com.kuronami.guide.client.EmbeddedRecipe;
import com.kuronami.guide.client.RecipeViewer;
import com.kuronami.guide.client.viewer.QuestViewerData;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTextTooltip;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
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
        registry.addCategory(QuestViewerEmiCategory.CATEGORY);
        registry.addCategory(CrateViewerEmiCategory.CATEGORY);
        registry.addWorkstation(QuestViewerEmiCategory.CATEGORY, EmiStack.of(QuestViewerRecipe.book()));
        registry.addWorkstation(CrateViewerEmiCategory.CATEGORY, EmiStack.of(ViewerIcons.crate()));
        for (var crate : CrateViewerData.all()) {
            if (!crate.contents().isEmpty()) {
                registry.addRecipe(new CrateViewerEmiRecipe(crate));
            }
        }
        for (var hit : QuestViewerData.index().hits()) {
            QuestViewerRecipe recipe = new QuestViewerRecipe(hit);
            if (!recipe.stacks().isEmpty()) {
                registry.addRecipe(new QuestViewerEmiRecipe(recipe));
            }
        }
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

    private static final class Viewer implements RecipeViewer {

        /** Recipes are looked up once per id; a fresh viewer is made on every EMI reload, so misses do not stick. */
        private final Map<ResourceLocation, Optional<EmbeddedRecipe>> embeds = new HashMap<>();

        @Override
        public Optional<EmbeddedRecipe> embed(ResourceLocation recipeId) {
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
                    Constants.LOG.warn("EMI recipe {} could not be laid out for embedding", id, ex);
                    return Optional.empty();
                }
                return Optional.of(new EmiEmbedded(recipe, List.copyOf(widgets)));
            });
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

    /** EMI's widgets for one recipe, drawn at the caller's place the way EMI's own recipe screen draws them. */
    private static final class EmiEmbedded implements EmbeddedRecipe {

        private final EmiRecipe recipe;
        private final List<Widget> widgets;

        private EmiEmbedded(EmiRecipe recipe, List<Widget> widgets) {
            this.recipe = recipe;
            this.widgets = widgets;
        }

        @Override
        public int width() {
            return recipe.getDisplayWidth();
        }

        @Override
        public int height() {
            return recipe.getDisplayHeight();
        }

        @Override
        public void render(GuiGraphics g, int x, int y, int mouseX, int mouseY, float partialTick) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            try {
                for (Widget widget : widgets) {
                    widget.render(g, mouseX - x, mouseY - y, partialTick);
                }
            } catch (RuntimeException ex) {
                Constants.LOG.warn("EMI widget of recipe {} failed to render", recipe.getId(), ex);
            } finally {
                g.pose().popPose();
            }
        }

        @Override
        public List<Component> tooltip(int mouseX, int mouseY) {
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
        public boolean mouseClicked(int mouseX, int mouseY, int button) {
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
