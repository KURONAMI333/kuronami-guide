package com.kuronami.guide.item;

import com.kuronami.guide.client.ClientModel;
import com.kuronami.guide.client.ClientProgress;
import com.kuronami.guide.platform.Services;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The guide book (2026-10-20): a portable way into the progression screen, like FTB Quests' book. A plain copy
 * opens the library when the pack holds several books and the usual screen otherwise; a copy bound to one book
 * (a {@code /kguide book} gift) opens that book. The screen classes are client-only, so opening goes through the
 * platform helper; the bound title is read through the client model, which exists only where tooltips do.
 */
public class GuideBookItem extends Item {

    /** The CUSTOM_DATA key holding the bound book id, e.g. {@code kuronami_fi:main}. */
    public static final String BOOK_KEY = "kuronami_guide_book";

    public GuideBookItem(Properties properties) {
        super(properties);
    }

    /**
     * A guide book bound to one book. A positive-int {@code bookModel} (e.g. {@code "101"}) also sets the custom
     * model data, so a resource pack can draw each bound book differently.
     */
    public static ItemStack ofBook(String bookId, @Nullable String bookModel) {
        Item item = ModItems.guideBook();
        if (item == null || bookId == null || bookId.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putString(BOOK_KEY, bookId);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Integer model = positiveInt(bookModel);
        if (model != null) {
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(model));
        }
        return stack;
    }

    /** The book id bound to this stack, or null for a plain guide book. */
    @Nullable
    public static String bookIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(BOOK_KEY)) {
            return null;
        }
        String id = tag.getString(BOOK_KEY);
        return id == null || id.isEmpty() ? null : id;
    }

    private static Integer positiveInt(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            int value = Integer.parseInt(text.strip());
            return value > 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        String bookId = bookIdOf(stack);
        if (bookId != null) {
            tooltip.add(Component.literal(boundTitle(bookId)).withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("item.kuronami_guide.guide_book.desc").withStyle(ChatFormatting.GRAY));
        }
    }

    /**
     * The bound book's title from the client model; the raw id when this client has no such book. The client
     * model classes exist only on a client, so a dedicated server reaching this tooltip must see the raw id
     * instead of a linkage failure.
     */
    private static String boundTitle(String bookId) {
        try {
            ClientModel model = ClientProgress.model();
            if (model == null) {
                return bookId;
            }
            ClientModel.BookMeta meta = model.bookMeta(bookId);
            return meta != null && meta.title() != null && !meta.title().isEmpty() ? meta.title() : bookId;
        } catch (LinkageError | RuntimeException ignored) {
            return bookId;
        }
    }

    /**
     * Whether using this item may open a book at all ({@code features.book_item}): a bound copy opens only its own
     * book, a plain copy only when some book in the pack may open from an item. Without a synced model the item
     * still opens, as it did before the switch existed. Explicit opens (the client API, admin commands) never
     * come through here and are not gated.
     */
    public static boolean allowsItemOpen(@Nullable String boundBookId) {
        try {
            ClientModel model = ClientProgress.model();
            if (model == null) {
                return true;
            }
            if (boundBookId != null) {
                ClientModel.BookMeta meta = model.bookMeta(boundBookId);
                return meta == null || meta.bookItem();
            }
            boolean seen = false;
            for (ClientModel.Chapter chapter : model.chapters) {
                if (chapter.bookId == null) {
                    continue;
                }
                seen = true;
                ClientModel.BookMeta meta = model.bookMeta(chapter.bookId);
                if (meta == null || meta.bookItem()) {
                    return true;
                }
            }
            return !seen;
        } catch (LinkageError | RuntimeException ignored) {
            return true;
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            String bookId = bookIdOf(stack);
            if (allowsItemOpen(bookId)) {
                Services.PLATFORM.openBookScreen(bookId);
            }
        }
        return InteractionResultHolder.success(stack);
    }
}
