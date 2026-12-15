package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import com.kuronami.guide.mixin.AbstractContainerScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

/**
 * The guide book button above the player preview in the survival inventory (2026-10-22), made the way vanilla's recipe
 * book button is: a 20×18 {@link ImageButton}. Its frame is vanilla's {@code widget/button} sprite and its mark is the
 * guide book item, so a resource pack that restyles buttons or the book restyles this too (2026-10-22: the first,
 * own beige frame did not fit the inventory).
 * <p>
 * It reads {@code leftPos}/{@code topPos} every frame, so opening the recipe book (which moves the inventory) and
 * resizing keep it over the preview. The player chose this spot (2026-10-22), so it stays even when FTB Library adds
 * our entry to its sidebar as well; the client setting {@code inventory_button} turns this one off, and FTB's own
 * sidebar settings turn that one off.
 */
public final class InventoryQuestButton extends ImageButton {

    /** Vanilla's own button frame, so the button follows whatever the resource pack does to buttons. */
    private static final WidgetSprites SPRITES = new WidgetSprites(
            Identifier.withDefaultNamespace("widget/button"),
            Identifier.withDefaultNamespace("widget/button_highlighted"));
    private static final Identifier BOOK = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "guide_book");
    private final AbstractContainerScreen<?> screen;
    private final boolean creative;

    private InventoryQuestButton(AbstractContainerScreen<?> screen) {
        super(0, 0, InventoryButtonLayout.WIDTH, InventoryButtonLayout.HEIGHT, SPRITES,
                button -> ProgressScreen.open(),
                Component.translatable("item.kuronami_guide.guide_book"));
        this.screen = screen;
        this.creative = screen instanceof CreativeModeInventoryScreen;
        setTooltip(Tooltip.create(Component.translatable("item.kuronami_guide.guide_book")));
        followPanel();
    }

    /** Adds the button to the survival and creative inventories, once. Other screens are left alone. */
    public static void add(Screen screen, Consumer<AbstractButton> add) {
        if (!(screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen)
                || !ClientConfig.inventoryButton()) {
            return;
        }
        add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen));
    }

    private void followPanel() {
        AbstractContainerScreenAccessor a = (AbstractContainerScreenAccessor) screen;
        int leftPos = a.kGuide$leftPos();
        int topPos = a.kGuide$topPos();
        if (creative) {
            setX(InventoryButtonLayout.creativeX(leftPos, topPos));
            setY(InventoryButtonLayout.creativeY(leftPos, topPos));
            visible = InventoryButtonLayout.creativeFits(leftPos, topPos);
        } else {
            setX(InventoryButtonLayout.x(leftPos));
            setY(InventoryButtonLayout.y(topPos));
            visible = InventoryButtonLayout.fits(topPos);
        }
    }

    @Override
    public void playDownSound(net.minecraft.client.sounds.SoundManager handler) {
        // ProgressScreen.open() plays the book's own click (or locked) sound.
    }

    private static ClientModel openableModel;
    private static boolean hasOpenable;

    /** Whether any book may open without its item; the answer is kept per model, since it is asked every frame. */
    private static boolean hasOpenableBook() {
        ClientModel m = ClientProgress.model();
        if (m != openableModel) {
            openableModel = m;
            hasOpenable = !BookIndexLogic.openableBooks(m).isEmpty();
        }
        return hasOpenable;
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        // a book that asked not to open without its item leaves the button with nothing to open
        return hasOpenableBook() && super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        followPanel();
        // no openable book: draw nothing (not the frame, mark or tooltip). The widget stays visible so the
        // next frame is drawn again once a book arrives: AbstractWidget.render is final, so it cannot be
        // hidden per frame and shown again from here.
        if (!hasOpenableBook()) {
            return;
        }
        super.extractContents(g, mouseX, mouseY, partialTick);
        var bookItem = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(BOOK);
        g.item(new net.minecraft.world.item.ItemStack(bookItem != null ? bookItem : net.minecraft.world.item.Items.BOOK),
                getX() + (getWidth() - 16) / 2, getY() + (getHeight() - 16) / 2);
        if (ClientProgress.claimableCount() > 0) {
            Tiles.icon(g, "dot", getX() + getWidth() - 6, getY(), 6, Tiles.GOLD);
        }
    }
}
