package com.kuronami.guide.client;

import com.kuronami.guide.item.ModItems;
import com.kuronami.guide.mixin.AbstractContainerScreenAccessor;
import com.kuronami.guide.platform.Services;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
import net.minecraft.resources.Identifier;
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
            Identifier.withDefaultNamespace("widget/button"),
            Identifier.withDefaultNamespace("widget/button_highlighted"));
    private final AbstractContainerScreen<?> screen;
    @Nullable
    private final BookIndexLogic.VisibleBook book;
    private final boolean libraryButton;
    private final int libraryBookCount;
    private final int index;
    private final boolean ftbSidebarLoaded;
    private Tooltip activeTooltip;
    private String lastLocale = "";
    private long lastModelRevision = Long.MIN_VALUE;

    private InventoryQuestButton(AbstractContainerScreen<?> screen, @Nullable BookIndexLogic.VisibleBook book,
                                 boolean libraryButton, int libraryBookCount,
                                 int index, boolean ftbSidebarLoaded) {
        super(0, 0, InventoryButtonLayout.SHELF_SIZE, InventoryButtonLayout.SHELF_SIZE, SPRITES,
                button -> {
                    if (libraryButton) {
                        ProgressScreen.openLibrary();
                    } else if (book != null) {
                        ProgressScreen.openBook(book.bookId());
                    } else {
                        ProgressScreen.open();
                    }
                },
                libraryButton ? libraryLabel(ClientProgress.model())
                        : book != null ? Component.literal(liveBookTitle(ClientProgress.model(), book))
                        : Component.translatable("item.kuronami_guide.guide_book"));
        this.screen = screen;
        this.book = book;
        this.libraryButton = libraryButton;
        this.libraryBookCount = libraryBookCount;
        this.index = index;
        this.ftbSidebarLoaded = ftbSidebarLoaded;
        refreshLocaleIfNeeded();
        followPanel();
    }

    /** Adds one button per visible guide book (or one consolidated library button when configured) to inventory screens. */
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
            if (model != null && model.librarySettings().isLibraryInventoryButton() && books.size() >= 2) {
                add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen, null,
                        true, books.size(), 0, ftbSidebarLoaded));
                return;
            }
            for (int i = 0; i < books.size(); i++) {
                add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen, books.get(i),
                        false, 0, i, ftbSidebarLoaded));
            }
        } else if (model != null && !model.chapters.isEmpty()) {
            add.accept(new InventoryQuestButton((AbstractContainerScreen<?>) screen, null,
                    false, 0, 0, ftbSidebarLoaded));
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
        int shelfSize = !allBooks.isEmpty() ? BookIndexLogic.shelfBooks(model).size() : 0;
        boolean libMode = model != null && model.librarySettings().isLibraryInventoryButton();
        int count = InventoryButtonLayout.shelfButtonCount(shelfSize, libMode,
                allBooks.isEmpty() && model != null && !model.chapters.isEmpty());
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

    private static Component libraryLabel(@Nullable ClientModel model) {
        String custom = model == null ? null : model.librarySettings().title();
        return custom != null && !custom.isBlank()
                ? Component.literal(custom)
                : Component.translatable("screen.kuronami_guide.book_library");
    }

    private static Component libraryTooltip(@Nullable ClientModel model, int bookCount) {
        Component head = libraryLabel(model);
        String sub = model == null ? null : model.librarySettings().subtitle();
        Component second = sub != null && !sub.isBlank()
                ? Component.literal(sub).withStyle(ChatFormatting.GRAY)
                : Component.translatable("screen.kuronami_guide.library_books_count", bookCount)
                        .withStyle(ChatFormatting.GRAY);
        return Component.empty().append(head).append(Component.literal("\n")).append(second);
    }

    /** Pure-Java helper resolving the latest book title, preferring live meta over constructor fallback. */
    static String resolvedBookTitle(@Nullable String metaTitle, @Nullable String fallbackTitle,
                                    @Nullable String bookId) {
        if (metaTitle != null && !metaTitle.isBlank()) {
            return metaTitle;
        }
        if (fallbackTitle != null && !fallbackTitle.isBlank()) {
            return fallbackTitle;
        }
        return bookId == null ? "" : bookId;
    }

    private static String liveBookTitle(@Nullable ClientModel model, BookIndexLogic.VisibleBook book) {
        String metaTitle = model == null ? null : model.bookMeta(book.bookId()).title();
        return resolvedBookTitle(metaTitle, book.title(), book.bookId());
    }

    /** Suppresses the second-line mod name when it duplicates the book's own title (case-insensitive, trimmed). */
    static boolean shouldShowModSubtitle(@Nullable String title, @Nullable String modName) {
        if (modName == null || modName.isBlank()) {
            return false;
        }
        return title == null || !title.trim().equalsIgnoreCase(modName.trim());
    }

    private static Component tooltip(@Nullable ClientModel model, @Nullable BookIndexLogic.VisibleBook book) {
        if (book == null) {
            return Component.translatable("item.kuronami_guide.guide_book");
        }
        String titleText = liveBookTitle(model, book);
        Component title = Component.literal(titleText);
        String modName = InventoryBookNames.modName(book.bookId(), Services.PLATFORM::modDisplayName);
        if (!shouldShowModSubtitle(titleText, modName)) {
            ClientModel.BookMeta meta = model == null ? null : model.bookMeta(book.bookId());
            String summary = meta == null ? null : meta.summary();
            if (summary != null && !summary.isBlank() && !summary.trim().equalsIgnoreCase(titleText.trim())) {
                return Component.empty().append(title)
                        .append(Component.literal("\n"))
                        .append(Component.literal(summary.trim()).withStyle(ChatFormatting.GRAY));
            }
            return title;
        }
        return Component.empty().append(title)
                .append(Component.literal("\n"))
                .append(Component.literal(modName).withStyle(ChatFormatting.BLUE));
    }

    /** Re-resolves label and tooltip whenever Minecraft's active language or the synced model changes. */
    private void refreshLocaleIfNeeded() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        String locale = (mc != null && mc.getLanguageManager() != null && mc.getLanguageManager().getSelected() != null)
                ? mc.getLanguageManager().getSelected() : "";
        long rev = ClientProgress.revision();
        if (activeTooltip != null && locale.equals(lastLocale) && rev == lastModelRevision) {
            return;
        }
        lastLocale = locale;
        lastModelRevision = rev;
        ClientModel model = ClientProgress.model();
        if (model != null) {
            model.ensureLocaleCurrent();
        }
        if (libraryButton) {
            setMessage(libraryLabel(model));
            activeTooltip = Tooltip.create(libraryTooltip(model, libraryBookCount));
        } else if (book != null) {
            setMessage(Component.literal(liveBookTitle(model, book)));
            activeTooltip = Tooltip.create(tooltip(model, book));
        } else {
            Component fallback = Component.translatable("item.kuronami_guide.guide_book");
            setMessage(fallback);
            activeTooltip = Tooltip.create(fallback);
        }
    }

    private boolean shelfFits() {
        int x = InventoryButtonLayout.shelfX(index);
        int leftPos = ((AbstractContainerScreenAccessor) screen).kGuide$leftPos();
        int availLeft = InventoryButtonLayout.availableLeft(screen.width, leftPos, screen instanceof InventoryScreen);
        return InventoryButtonLayout.shelfFits(x, availLeft);
    }

    private boolean followPanel() {
        refreshLocaleIfNeeded();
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
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        return followPanel() && super.mouseClicked(event, doubleClick);
    }

    @Nullable
    private Identifier iconTexture() {
        ClientModel model = ClientProgress.model();
        if (model == null) {
            return null;
        }
        if (libraryButton) {
            Identifier libTex = model.libraryIconTexture();
            if (libTex != null) {
                return libTex;
            }
            if (!model.libraryIconStack().isEmpty()) {
                return null;
            }
            BookIndexLogic.VisibleBook pick = pickLibraryIconBook(model);
            if (pick != null) {
                Identifier bt = model.bookIconTexture(pick.bookId());
                if (bt != null) {
                    return bt;
                }
                if (model.bookIcon(pick.bookId()).isEmpty() && !pick.chapters().isEmpty()) {
                    return pick.chapters().get(0).iconTexture;
                }
            }
            return null;
        }
        if (book != null) {
            Identifier bt = model.bookIconTexture(book.bookId());
            if (bt != null) {
                return bt;
            }
            if (model.bookIcon(book.bookId()).isEmpty() && !book.chapters().isEmpty()) {
                return book.chapters().get(0).iconTexture;
            }
        }
        return null;
    }

    @Nullable
    private static BookIndexLogic.VisibleBook pickLibraryIconBook(ClientModel model) {
        List<BookIndexLogic.VisibleBook> shelf = BookIndexLogic.shelfBooks(model);
        for (BookIndexLogic.VisibleBook b : shelf) {
            ClientModel.BookMeta meta = model.bookMeta(b.bookId());
            if (meta != null && meta.isFeatured()) {
                return b;
            }
        }
        return shelf.isEmpty() ? null : shelf.get(0);
    }

    private ItemStack icon() {
        ClientModel model = ClientProgress.model();
        if (libraryButton && model != null) {
            ItemStack libStack = model.libraryIconStack();
            if (!libStack.isEmpty()) {
                return libStack;
            }
            BookIndexLogic.VisibleBook pick = pickLibraryIconBook(model);
            if (pick != null) {
                ItemStack bs = model.bookIcon(pick.bookId());
                if (!bs.isEmpty()) {
                    return bs;
                }
                if (!pick.chapters().isEmpty()) {
                    ItemStack cs = pick.chapters().get(0).displayIcon();
                    if (!cs.isEmpty()) {
                        return cs;
                    }
                }
            }
            return ModItems.guideBook() != null ? new ItemStack(ModItems.guideBook()) : new ItemStack(Items.BOOK);
        }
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
    public void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // Keep visible = true so closing the recipe book immediately restores the shelf on the next frame.
        if (!followPanel()) {
            return;
        }
        if (isHoveredOrFocused()) {
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0x44FFFFFF);
        }
        int ix = getX() + (getWidth() - 16) / 2;
        int iy = getY() + (getHeight() - 16) / 2;
        Identifier tex = iconTexture();
        if (tex != null) {
            int[] dims = Tiles.textureSize(tex);
            if (dims[0] > 0 && dims[1] > 0) {
                GuiCompat.blit(g, tex, ix, iy, 0, 0, 16, 16, dims[0], dims[1], dims[0], dims[1]);
                return;
            }
        }
        g.item(icon(), ix, iy);
    }
}
