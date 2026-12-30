package com.kuronami.guide.client;

import com.kuronami.guide.item.ModItems;
import com.kuronami.guide.mixin.AbstractContainerScreenAccessor;
import com.kuronami.guide.platform.Services;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * The shelf of visible guide books along the top-left edge of the survival and creative inventories.
 * Every visible book — including standalone MOD guidebooks with {@code open_without_book: false} — gets a
 * one-click icon button here so players never have their hotbar cluttered with starter books on first join.
 * <p>
 * The client setting {@code inventory_button} turns the whole shelf off; FTB's own sidebar settings only affect its
 * separate entry.
 */
public final class InventoryQuestButton extends ImageButton {

    /** Vanilla's own button frame, so the shelf follows whatever the resource pack does to buttons. */
    private static final WidgetSprites SPRITES = new WidgetSprites(
            ResourceLocation.withDefaultNamespace("widget/button"),
            ResourceLocation.withDefaultNamespace("widget/button_highlighted"));
    private final AbstractContainerScreen<?> screen;
    @Nullable
    private final BookIndexLogic.VisibleBook book;
    private final int index;
    private final boolean ftbSidebarLoaded;
    private final Tooltip activeTooltip;

    private InventoryQuestButton(AbstractContainerScreen<?> screen, @Nullable BookIndexLogic.VisibleBook book,
                                 int index, boolean ftbSidebarLoaded) {
        super(0, 0, InventoryButtonLayout.SHELF_SIZE, InventoryButtonLayout.SHELF_SIZE, SPRITES,
                button -> {
                    if (book != null) {
                        ProgressScreen.openBook(book.bookId());
                    } else {
                        ProgressScreen.open();
                    }
                },
                book != null ? Component.literal(book.title())
                        : Component.translatable("item.kuronami_guide.guide_book"));
        this.screen = screen;
        this.book = book;
        this.index = index;
        this.ftbSidebarLoaded = ftbSidebarLoaded;
        this.activeTooltip = Tooltip.create(tooltip(book));
        followPanel();
    }

    /** Adds one button per visible guide book (or one generic button for ungrouped chapters) to inventory screens. */
    public static void add(Screen screen, Consumer<AbstractButton> add) {
        if (!(screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)
                || !ClientConfig.inventoryButton()) {
            return;
        }
        ClientModel model = ClientProgress.model();
        List<BookIndexLogic.VisibleBook> allBooks = BookIndexLogic.visibleBooks(model);
        boolean ftbSidebarLoaded = Services.PLATFORM.isModLoaded("ftblibrary")
                || Services.PLATFORM.isModLoaded("emi");
        if (!allBooks.isEmpty()) {
            // the shelf shows only the books whose form allows it: an empty shelf stays empty (no generic button)
            List<BookIndexLogic.VisibleBook> books = BookIndexLogic.shelfBooks(model);
            for (int i = 0; i < books.size(); i++) {
                add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen, books.get(i),
                        i, ftbSidebarLoaded));
            }
        } else if (model != null && !model.chapters.isEmpty()) {
            add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen, null, 0, ftbSidebarLoaded));
        }
    }

    /**
     * Bounding rectangle(s) of the currently visible shelf buttons for recipe-viewer exclusion zones (JEI/EMI) so
     * bookmark overlays never render on top of the guide shelf.
     */
    public static List<Rect2i> exclusionRects(@Nullable Screen screen) {
        if (!(screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)
                || !ClientConfig.inventoryButton()) {
            return List.of();
        }
        ClientModel model = ClientProgress.model();
        List<BookIndexLogic.VisibleBook> allBooks = BookIndexLogic.visibleBooks(model);
        int count = !allBooks.isEmpty() ? BookIndexLogic.shelfBooks(model).size()
                : (model != null && !model.chapters.isEmpty() ? 1 : 0);
        if (count <= 0) {
            return List.of();
        }
        boolean ftbSidebarLoaded = Services.PLATFORM.isModLoaded("ftblibrary")
                || Services.PLATFORM.isModLoaded("emi");
        int leftPos = ((AbstractContainerScreenAccessor) screen).kGuide$leftPos();
        int[] bounds = InventoryButtonLayout.shelfExclusionBounds(
                count, screen.width, leftPos, screen instanceof InventoryScreen, ftbSidebarLoaded);
        if (bounds == null) {
            return List.of();
        }
        return List.of(new Rect2i(bounds[0], bounds[1], bounds[2], bounds[3]));
    }

    private static Component tooltip(@Nullable BookIndexLogic.VisibleBook book) {
        if (book == null) {
            return Component.translatable("item.kuronami_guide.guide_book");
        }
        Component title = Component.literal(book.title());
        String modName = InventoryBookNames.modName(book.bookId(), Services.PLATFORM::modDisplayName);
        if (modName == null) {
            return title;
        }
        return Component.empty().append(title)
                .append(Component.literal("\n"))
                .append(Component.literal(modName).withStyle(ChatFormatting.BLUE));
    }

    private boolean shelfFits() {
        int x = InventoryButtonLayout.shelfX(index);
        int leftPos = ((AbstractContainerScreenAccessor) screen).kGuide$leftPos();
        int availLeft = InventoryButtonLayout.availableLeft(screen.width, leftPos, screen instanceof InventoryScreen);
        return InventoryButtonLayout.shelfFits(x, availLeft);
    }

    private boolean followPanel() {
        int x = InventoryButtonLayout.shelfX(index);
        setX(x);
        setY(InventoryButtonLayout.shelfY(index, ftbSidebarLoaded));
        boolean fits = shelfFits();
        setTooltip(fits ? activeTooltip : null);
        return fits;
    }

    @Override
    public void playDownSound(net.minecraft.client.sounds.SoundManager handler) {
        // ProgressScreen.openBook() plays the book's own click sound.
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return followPanel() && super.mouseClicked(mouseX, mouseY, button);
    }

    private ItemStack icon() {
        ClientModel model = ClientProgress.model();
        ItemStack icon = book == null || model == null ? ItemStack.EMPTY : model.bookIcon(book.bookId());
        if (icon.isEmpty() && book != null && !book.chapters().isEmpty()) {
            icon = book.chapters().get(0).displayIcon();
        }
        if (icon.isEmpty()) {
            icon = ModItems.guideBook() != null ? new ItemStack(ModItems.guideBook()) : new ItemStack(Items.BOOK);
        }
        return icon;
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Keep visible = true so closing the recipe book immediately restores the shelf on the next frame.
        if (!followPanel()) {
            return;
        }
        if (isHoveredOrFocused()) {
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0x44FFFFFF);
        }
        g.renderItem(icon(), getX() + (getWidth() - 16) / 2, getY() + (getHeight() - 16) / 2);
    }
}
