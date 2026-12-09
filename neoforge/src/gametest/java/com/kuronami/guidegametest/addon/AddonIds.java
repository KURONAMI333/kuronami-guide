package com.kuronami.guidegametest.addon;

import net.minecraft.resources.ResourceLocation;

/** Trial ids for the stage-4 addon: one invented industrial mod, {@code fantasyindustrial}. */
public final class AddonIds {

    public static final String NAMESPACE = "fantasyindustrial";

    public static final ResourceLocation MINED_MANGANESE = id("mined_manganese");
    public static final ResourceLocation LIQUEFIED_CRYSTAL = id("liquefied_crystal");
    public static final ResourceLocation CONNECTED_PIPE = id("connected_pipe");
    public static final ResourceLocation STORED_AETHER = id("stored_aether");
    public static final ResourceLocation EQUIPPED_CONTAINER = id("equipped_container");
    public static final ResourceLocation FACE_TOGGLED = id("face_toggled");
    public static final ResourceLocation PRESSED_PLATE = id("pressed_plate");
    public static final ResourceLocation CRAFTED_GUN = id("crafted_gun");

    public static final ResourceLocation MACHINE_RUNNING = id("machine_running");
    public static final ResourceLocation TANK_LEVEL = id("tank_level");
    public static final ResourceLocation CONTAINER_LEVEL = id("container_level");
    public static final ResourceLocation FACE_EXTRACTING = id("face_extracting");
    public static final ResourceLocation WAREHOUSE_COUNT = id("warehouse_count");

    public static final ResourceLocation MACHINE_SLOTS = id("machine_slots");
    public static final ResourceLocation AETHER_BAR = id("aether_bar");
    public static final ResourceLocation WAREHOUSE_LIST = id("warehouse_list");
    public static final ResourceLocation FACE_BUTTON = id("face_button");

    private AddonIds() {
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
    }

    /** The read-back id of an event counter, as {@code GuideProgress.value} names it. */
    public static ResourceLocation eventValue(ResourceLocation event) {
        return ResourceLocation.fromNamespaceAndPath("kuronami_guide", "event/" + NAMESPACE + "/" + event.getPath());
    }
}
