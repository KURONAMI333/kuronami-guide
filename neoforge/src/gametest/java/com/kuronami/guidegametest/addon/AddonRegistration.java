package com.kuronami.guidegametest.addon;

import com.google.gson.JsonElement;
import com.kuronami.guide.api.EventSpec;
import com.kuronami.guide.api.GuideApi;
import com.kuronami.guide.api.GuideField;
import com.kuronami.guide.api.ReaderSpec;
import com.kuronami.guide.api.StateContext;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.Map;

/**
 * Registers the trial mod's whole surface through the public API only: eight named events, five numeric state
 * readers, and the server half of four page parts. Nothing here touches a Guide-internal class.
 */
public final class AddonRegistration {

    private static boolean registered;

    private AddonRegistration() {
    }

    public static synchronized void registerAll() {
        if (registered) {
            return;
        }
        registered = true;

        GuideApi.registerEvent(AddonIds.MINED_MANGANESE,
                new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));
        GuideApi.registerEvent(AddonIds.LIQUEFIED_CRYSTAL,
                new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.TEAM, false));
        GuideApi.registerEvent(AddonIds.CONNECTED_PIPE,
                new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.TEAM, false));
        GuideApi.registerEvent(AddonIds.STORED_AETHER,
                new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));
        GuideApi.registerEvent(AddonIds.EQUIPPED_CONTAINER,
                new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.PLAYER, false));
        GuideApi.registerEvent(AddonIds.FACE_TOGGLED,
                new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.TEAM, true));
        GuideApi.registerEvent(AddonIds.PRESSED_PLATE,
                new EventSpec(EventSpec.Mode.LIVE, EventSpec.Owner.TEAM, false));
        GuideApi.registerEvent(AddonIds.CRAFTED_GUN,
                new EventSpec(EventSpec.Mode.TOTAL, EventSpec.Owner.TEAM, false));

        GuideApi.registerStateReader(AddonIds.MACHINE_RUNNING,
                ReaderSpec.of(GuideField.text("machine", "fantasyindustrial.field.machine")),
                context -> {
                    if (context.pos() != null) {
                        Boolean atPos = TrialState.machineAt(context.pos());
                        if (atPos != null) {
                            return atPos ? 1 : 0;
                        }
                    }
                    String machine = arg(context, "machine");
                    return machine.isEmpty() ? Double.NaN : (TrialState.machine(machine) ? 1 : 0);
                });
        GuideApi.registerStateReader(AddonIds.TANK_LEVEL,
                ReaderSpec.of(GuideField.text("tank", "fantasyindustrial.field.tank")),
                context -> {
                    String tank = arg(context, "tank");
                    return tank.isEmpty() ? Double.NaN : TrialState.tank(tank);
                });
        GuideApi.registerStateReader(AddonIds.CONTAINER_LEVEL,
                ReaderSpec.of(GuideField.text("slot", "fantasyindustrial.field.slot")),
                context -> {
                    if (context.player() == null) {
                        return Double.NaN;
                    }
                    String slot = arg(context, "slot");
                    return TrialState.container(context.player().getUUID(), slot.isEmpty() ? "chest" : slot);
                });
        GuideApi.registerStateReader(AddonIds.FACE_EXTRACTING,
                ReaderSpec.of(GuideField.choice("face", "fantasyindustrial.field.face",
                        "north", "south", "east", "west", "up", "down")),
                context -> {
                    String face = arg(context, "face");
                    return face.isEmpty() ? Double.NaN : (TrialState.face(face) ? 1 : 0);
                });
        GuideApi.registerStateReader(AddonIds.WAREHOUSE_COUNT,
                ReaderSpec.of(GuideField.picker("item", "fantasyindustrial.field.item", GuideField.Kind.ITEM)),
                context -> {
                    String item = arg(context, "item");
                    return item.isEmpty() ? Double.NaN : TrialState.warehouse(item);
                });

        GuideApi.registerPartData(AddonIds.MACHINE_SLOTS, context -> {
            String machine = context.arg("machine");
            if (machine.isEmpty()) {
                machine = "smelter";
            }
            int[] slots = TrialState.slots(machine);
            CompoundTag tag = new CompoundTag();
            tag.putString("machine", machine);
            tag.putInt("input_slots", slots[0]);
            tag.putInt("output_slots", slots[1]);
            tag.putInt("yield_percent", slots[2]);
            tag.putInt("running", TrialState.machine(machine) ? 1 : 0);
            return tag;
        });
        GuideApi.registerPartData(AddonIds.AETHER_BAR, context -> {
            String tank = context.arg("tank");
            CompoundTag tag = new CompoundTag();
            if (!tank.isEmpty()) {
                tag.putString("label", tank);
                tag.putLong("value", TrialState.tank(tank));
                tag.putLong("capacity", TrialState.TANK_CAPACITY);
            } else {
                String slot = context.arg("slot");
                if (slot.isEmpty()) {
                    slot = "chest";
                }
                tag.putString("label", slot);
                tag.putLong("value", context.player() == null ? 0
                        : TrialState.container(context.player().getUUID(), slot));
                tag.putLong("capacity", TrialState.CONTAINER_CAPACITY);
            }
            return tag;
        });
        GuideApi.registerPartData(AddonIds.WAREHOUSE_LIST, context -> {
            ListTag entries = new ListTag();
            long total = 0;
            for (Map.Entry<String, Integer> entry : TrialState.warehouseSnapshot().entrySet()) {
                CompoundTag row = new CompoundTag();
                row.putString("id", entry.getKey());
                row.putInt("count", entry.getValue());
                entries.add(row);
                total += entry.getValue();
            }
            CompoundTag tag = new CompoundTag();
            tag.put("entries", entries);
            tag.putLong("total", total);
            return tag;
        });
        GuideApi.registerPartData(AddonIds.FACE_BUTTON, context -> {
            String face = context.arg("face");
            if (face.isEmpty()) {
                face = "north";
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("face", face);
            tag.putInt("extracting", TrialState.face(face) ? 1 : 0);
            return tag;
        });
    }

    /** One string argument of a reader condition, or empty when the pack wrote none (or a non-string). */
    private static String arg(StateContext context, String key) {
        JsonElement value = context.args() == null ? null : context.args().get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

}
