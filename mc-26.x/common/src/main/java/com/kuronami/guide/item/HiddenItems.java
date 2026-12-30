package com.kuronami.guide.item;

import com.kuronami.guide.Constants;
import com.kuronami.guide.block.ModBlocks;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The items the guide ships that players should never meet in a creative tab or a recipe viewer: the pack tools and
 * the book itself. Registry entries stay; only their listings go.
 */
public final class HiddenItems {

    /** Every hidden item's registry path, in the order the recipe-viewer tag lists them. */
    public static final List<String> ALL_PATHS = List.of(
            "guide_book", "quest_task_block", "quest_barrier", "quest_detector",
            "task_screen_1", "task_screen_3", "task_screen_5", "task_screen_7",
            "task_screen_configurator", "loot_crate_opener", "loot_crate");

    /** The hidden items an operator may give themselves with {@code /kguide admin_item}, most useful first. */
    public static final List<String> ADMIN_ITEM_NAMES = List.of(
            "quest_task_block", "quest_barrier", "quest_detector",
            "task_screen_1", "task_screen_3", "task_screen_5", "task_screen_7",
            "task_screen_configurator", "loot_crate_opener", "guide_book");

    private HiddenItems() {
    }

    public static boolean isHiddenPath(String path) {
        return path != null && ALL_PATHS.contains(path);
    }

    /** The hidden items that are registered in this run, in {@link #ALL_PATHS} order. */
    public static List<Item> allItems() {
        List<Item> out = new ArrayList<>(ALL_PATHS.size());
        for (String path : ALL_PATHS) {
            Item item = itemFor(path);
            if (item != null) {
                out.add(item);
            }
        }
        return List.copyOf(out);
    }

    /** The same items as plain stacks, empty ones left out. */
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
     * The hidden item a name stands for: either a bare path ({@code guide_book}) or a full id
     * ({@code kuronami_guide:guide_book}). Unknown names and unregistered items are null.
     */
    @Nullable
    public static Item adminItem(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String id = name.indexOf(':') >= 0 ? name : Constants.MOD_ID + ":" + name;
        Identifier parsed = Identifier.tryParse(id);
        if (parsed == null || !Constants.MOD_ID.equals(parsed.getNamespace())
                || !ADMIN_ITEM_NAMES.contains(parsed.getPath())) {
            return null;
        }
        return itemFor(parsed.getPath());
    }

    @Nullable
    private static Item itemFor(String path) {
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
}
