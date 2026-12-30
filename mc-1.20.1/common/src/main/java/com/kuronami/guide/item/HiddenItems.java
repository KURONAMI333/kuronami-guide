package com.kuronami.guide.item;

import com.kuronami.guide.Constants;
import com.kuronami.guide.block.ModBlocks;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The mod's utility items that players never see in a creative tab or a recipe viewer: they are handed out by the
 * admin command instead. The registry entries stay registered; only their display is hidden.
 */
public final class HiddenItems {

    /** Every hidden item's registry path, in a fixed order. */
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

    /** The hidden items an admin may hand out; the loot crate is left out because it needs a table's data. */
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

    private HiddenItems() {
    }

    /** Whether a registry path is one of the hidden items. */
    public static boolean isHiddenPath(String path) {
        return path != null && ALL_PATHS.contains(path);
    }

    @Nullable
    private static Item itemForPath(String path) {
        return switch (path) {
            case "guide_book" -> ModItems.guideBook();
            case "quest_task_block" -> ModBlocks.taskItem();
            case "quest_barrier" -> ModBlocks.barrierItem();
            case "quest_detector" -> ModBlocks.detectorItem();
            case "task_screen_1" -> ModBlocks.taskScreenItem(1);
            case "task_screen_3" -> ModBlocks.taskScreenItem(3);
            case "task_screen_5" -> ModBlocks.taskScreenItem(5);
            case "task_screen_7" -> ModBlocks.taskScreenItem(7);
            case "task_screen_configurator" -> ModItems.taskScreenConfigurator();
            case "loot_crate_opener" -> ModBlocks.lootCrateOpenerItem();
            case "loot_crate" -> ModItems.lootCrate();
            default -> null;
        };
    }

    /** The registered hidden items, skipping any the loader has not filled in yet. */
    public static List<Item> allItems() {
        List<Item> out = new ArrayList<>(ALL_PATHS.size());
        for (String path : ALL_PATHS) {
            Item item = itemForPath(path);
            if (item != null) {
                out.add(item);
            }
        }
        return List.copyOf(out);
    }

    /** One plain stack per hidden item, for the recipe viewers to remove. */
    public static List<ItemStack> allStacks() {
        List<ItemStack> out = new ArrayList<>();
        for (Item item : allItems()) {
            ItemStack stack = new ItemStack(item);
            if (!stack.isEmpty()) {
                out.add(stack);
            }
        }
        return List.copyOf(out);
    }

    /**
     * The item an admin named, by bare path or full id ({@code kuronami_guide:quest_barrier}); null when the name is
     * unknown or the item is not registered.
     */
    @Nullable
    public static Item adminItem(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        String path = name.startsWith(Constants.MOD_ID + ":")
                ? name.substring(Constants.MOD_ID.length() + 1) : name;
        if (!ADMIN_ITEM_NAMES.contains(path)) {
            return null;
        }
        return itemForPath(path);
    }
}
