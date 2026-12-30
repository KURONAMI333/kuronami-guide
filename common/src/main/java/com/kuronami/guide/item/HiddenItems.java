package com.kuronami.guide.item;

import com.kuronami.guide.block.ModBlocks;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The mod's own items that never reach a creative tab or a recipe viewer: they are placed by the editor and handed
 * out by {@code /kguide admin_item}. The registry entries stay, so worlds that already hold them keep working.
 */
public final class HiddenItems {

    /** Every hidden item's registry path, in the order the admin list shows them. */
    public static final List<String> ALL_PATHS = List.of(
            "guide_book",
            "quest_task_block",
            "quest_barrier",
            "quest_detector",
            "task_screen_1",
            "task_screen_3",
            "task_screen_5",
            "task_screen_7",
            "task_screen_configurator",
            "loot_crate_opener",
            "loot_crate");

    /** The hidden items {@code /kguide admin_item} offers: {@code loot_crate} is left out (its table id is a component). */
    public static final List<String> ADMIN_ITEM_NAMES = List.of(
            "quest_task_block",
            "quest_barrier",
            "quest_detector",
            "task_screen_1",
            "task_screen_3",
            "task_screen_5",
            "task_screen_7",
            "task_screen_configurator",
            "loot_crate_opener",
            "guide_book");

    private static final String NAMESPACE = "kuronami_guide";

    private HiddenItems() {
    }

    /** Whether this registry path (bare or {@code kuronami_guide:}-prefixed) is one of the hidden items. */
    public static boolean isHiddenPath(String path) {
        String bare = barePath(path);
        return bare != null && ALL_PATHS.contains(bare);
    }

    /** Every hidden item that is registered right now, in {@link #ALL_PATHS} order. */
    public static List<Item> allItems() {
        List<Item> out = new ArrayList<>(ALL_PATHS.size());
        for (String path : ALL_PATHS) {
            Item item = item(path);
            if (item != null) {
                out.add(item);
            }
        }
        return List.copyOf(out);
    }

    /** A plain stack for each of {@link #allItems()}, for the viewers' hide lists. */
    public static List<ItemStack> allStacks() {
        return allItems().stream().map(ItemStack::new).filter(stack -> !stack.isEmpty()).toList();
    }

    /**
     * The item {@code /kguide admin_item} names, plain or {@code kuronami_guide:}-prefixed: null when the name is
     * not an admin item or the item is not registered.
     */
    @Nullable
    public static Item adminItem(String name) {
        String bare = barePath(name);
        if (bare == null || !ADMIN_ITEM_NAMES.contains(bare)) {
            return null;
        }
        return item(bare);
    }

    @Nullable
    private static String barePath(@Nullable String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        if (trimmed.startsWith(NAMESPACE + ":")) {
            return trimmed.substring(NAMESPACE.length() + 1);
        }
        return trimmed;
    }

    @Nullable
    private static Item item(String path) {
        // plain branches, not a switch expression: its bootstrap constants would resolve every item class eagerly
        if ("guide_book".equals(path)) {
            return ModItems.guideBook();
        }
        if ("quest_task_block".equals(path)) {
            return ModBlocks.taskItem();
        }
        if ("quest_barrier".equals(path)) {
            return ModBlocks.barrierItem();
        }
        if ("quest_detector".equals(path)) {
            return ModBlocks.detectorItem();
        }
        if ("task_screen_1".equals(path)) {
            return ModBlocks.taskScreenItem(1);
        }
        if ("task_screen_3".equals(path)) {
            return ModBlocks.taskScreenItem(3);
        }
        if ("task_screen_5".equals(path)) {
            return ModBlocks.taskScreenItem(5);
        }
        if ("task_screen_7".equals(path)) {
            return ModBlocks.taskScreenItem(7);
        }
        if ("task_screen_configurator".equals(path)) {
            return ModItems.taskScreenConfigurator();
        }
        if ("loot_crate_opener".equals(path)) {
            return ModBlocks.lootCrateOpenerItem();
        }
        if ("loot_crate".equals(path)) {
            return ModItems.lootCrate();
        }
        return null;
    }
}
