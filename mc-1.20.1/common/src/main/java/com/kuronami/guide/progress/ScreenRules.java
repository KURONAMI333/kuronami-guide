package com.kuronami.guide.progress;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kuronami.guide.data.ProgressModel;

import java.util.Locale;

/**
 * What a task screen may insert (2026-10-22, parity with FTB Quests' task screens): only the three task types that
 * hold a resource. Item screens use the same component-aware matcher as a hand-in; a fluid task takes its fluid, and
 * an energy task takes FE.
 * <p>
 * Wave 1 (1.20.1) pure half: {@code acceptsItem} (live stacks and registries) and {@code acceptsFluid} (live fluid
 * holders) name 1.21.1 Minecraft types and land with the loader port in Wave 2; everything below is verbatim.
 */
public final class ScreenRules {

    private ScreenRules() {
    }

    /** The task type a screen can serve: {@code item}, {@code fluid} or {@code energy}. */
    public static boolean screenCapable(JsonObject task) {
        String type = type(task);
        return type.equals("item") || type.equals("fluid") || type.equals("energy");
    }

    /**
     * FTB Quests' {@code task_screen_only}: the inventory scan and the crafting result leave this item task alone, so
     * only a task screen moves it.
     */
    public static boolean screenOnly(JsonObject task) {
        return task != null && ProgressModel.boolOf(task, "task_screen_only");
    }

    /** A screen serves an item task when the task consumes what is inserted, or when it is screen-only. */
    public static boolean takesItem(ProgressModel.Node node, JsonObject task) {
        return type(task).equals("item")
                && (ProgressRules.consumes(node, task) || screenOnly(task));
    }

    public static boolean acceptsEnergy(JsonObject task) {
        return type(task).equals("energy");
    }

    /**
     * FTB Quests' {@code max_input}: the most one transfer may add to an energy task. 0 (the value FTB Quests writes
     * when it is not set, and the default when the key is missing) means no cap.
     */
    public static long maxInput(JsonObject task) {
        if (task == null || !task.has("max_input") || !task.get("max_input").isJsonPrimitive()) {
            return 0;
        }
        try {
            return Math.max(0, task.get("max_input").getAsLong());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** The fluid a task names, as written by the importer ({@code fluid} for FTB Quests). */
    public static String fluidSpec(JsonObject task) {
        JsonElement e = task == null ? null : task.get("fluid");
        if (e == null || e.isJsonNull()) {
            return "";
        }
        if (e.isJsonPrimitive()) {
            return e.getAsString();
        }
        if (e.isJsonObject() && e.getAsJsonObject().has("id")) {
            return e.getAsJsonObject().get("id").getAsString();
        }
        return "";
    }

    private static String type(JsonObject task) {
        return task != null && task.has("type") && task.get("type").isJsonPrimitive()
                ? task.get("type").getAsString().toLowerCase(Locale.ROOT) : "";
    }
}
