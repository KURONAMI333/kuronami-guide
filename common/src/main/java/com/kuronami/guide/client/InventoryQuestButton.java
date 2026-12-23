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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.function.Consumer;

/**
 * The shelf of visible guide books along the left edge of the survival and creative inventories. Each button is a
 * vanilla {@link ImageButton} holding its book's icon, tooltip, and direct open action. The shelf is positioned from
 * the inventory panel every frame so it follows panel movement and clears FTB Library's sidebar when present.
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
    private final BookIndexLogic.VisibleBook book;
    private final int index;
    private final boolean ftbSidebarLoaded;

    private InventoryQuestButton(AbstractContainerScreen<?> screen, BookIndexLogic.VisibleBook book,
                                 int index, boolean ftbSidebarLoaded) {
        super(0, 0, InventoryButtonLayout.SHELF_SIZE, InventoryButtonLayout.SHELF_SIZE, SPRITES,
                button -> ProgressScreen.openBook(book.bookId()),
                Component.literal(book.title()));
        this.screen = screen;
        this.book = book;
        this.index = index;
        this.ftbSidebarLoaded = ftbSidebarLoaded;
        setTooltip(Tooltip.create(tooltip(book)));
        followPanel();
    }

    /** Adds one button per visible guide book to the survival and creative inventories. */
    public static void add(Screen screen, Consumer<AbstractButton> add) {
        if (!(screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)
                || !ClientConfig.inventoryButton()) {
            return;
        }
        List<BookIndexLogic.VisibleBook> books = BookIndexLogic.visibleBooks(ClientProgress.model());
        boolean ftbSidebarLoaded = Services.PLATFORM.isModLoaded("ftblibrary")
                || Services.PLATFORM.isModLoaded("emi");
        for (int i = 0; i < books.size(); i++) {
            add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen, books.get(i),
                    i, ftbSidebarLoaded));
        }
    }

    private static Component tooltip(BookIndexLogic.VisibleBook book) {
        Component title = Component.literal(book.title());
        String modName = InventoryBookNames.modName(book.bookId(), Services.PLATFORM::modDisplayName);
        if (modName == null) {
            return title;
        }
        return Component.empty().append(title)
                .append(Component.literal("\n"))
                .append(Component.literal(modName).withStyle(ChatFormatting.BLUE));
    }

    private void followPanel() {
        int x = InventoryButtonLayout.shelfX(index);
        setX(x);
        setY(InventoryButtonLayout.shelfY(index, ftbSidebarLoaded));
        visible = InventoryButtonLayout.shelfFits(x,
                ((AbstractContainerScreenAccessor) screen).kGuide$leftPos());
    }

    @Override
    public void playDownSound(net.minecraft.client.sounds.SoundManager handler) {
        // ProgressScreen.openBook() plays the book's own click sound.
    }

    private ItemStack icon() {
        ClientModel model = ClientProgress.model();
        ItemStack icon = model == null ? ItemStack.EMPTY : model.bookIcon(book.bookId());
        if (icon.isEmpty() && !book.chapters().isEmpty()) {
            icon = book.chapters().get(0).displayIcon();
        }
        if (icon.isEmpty()) {
            icon = ModItems.guideBook() != null ? new ItemStack(ModItems.guideBook()) : new ItemStack(Items.BOOK);
        }
        return icon;
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        followPanel();
        if (!visible) {
            return;
        }
        super.renderWidget(g, mouseX, mouseY, partialTick);
        g.renderItem(icon(), getX() + (getWidth() - 16) / 2, getY() + (getHeight() - 16) / 2);
    }
}
