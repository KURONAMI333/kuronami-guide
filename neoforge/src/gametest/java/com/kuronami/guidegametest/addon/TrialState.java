package com.kuronami.guidegametest.addon;

import net.minecraft.core.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The trial mod's pretend machine state. There are no real blocks here: the numbers are a table a test (or the
 * {@code /kgaddon} command) writes, which the registered readers and page-part providers read back.
 */
public final class TrialState {

    public static final long TANK_CAPACITY = 8000;
    public static final long CONTAINER_CAPACITY = 2000;

    private static final Map<String, Boolean> MACHINES = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> MACHINES_AT_POS = new ConcurrentHashMap<>();
    private static final Map<String, Long> TANKS = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String, Long>> CONTAINERS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> FACES = new ConcurrentHashMap<>();
    private static final Map<String, Integer> WAREHOUSE = new ConcurrentHashMap<>();
    private static final Map<String, int[]> SLOTS = new ConcurrentHashMap<>();

    static {
        reset();
    }

    private TrialState() {
    }

    public static synchronized void reset() {
        MACHINES.clear();
        MACHINES_AT_POS.clear();
        TANKS.clear();
        CONTAINERS.clear();
        FACES.clear();
        WAREHOUSE.clear();
        SLOTS.clear();
        MACHINES.put("smelter", false);
        MACHINES.put("press", false);
        TANKS.put("main", 3000L);
        TANKS.put("gun", 1200L);
        FACES.put("north", true);
        FACES.put("south", false);
        WAREHOUSE.put("minecraft:iron_ingot", 16);
        WAREHOUSE.put("minecraft:raw_iron", 4);
        SLOTS.put("smelter", new int[]{1, 1, 75});
        SLOTS.put("press", new int[]{1, 1, 100});
    }

    public static void setMachine(String machine, boolean running) {
        if (machine != null && !machine.isBlank()) {
            MACHINES.put(machine, running);
        }
    }

    /** Whether the named machine runs; an unknown machine reads as stopped. */
    public static boolean machine(String machine) {
        return machine != null && MACHINES.getOrDefault(machine, false);
    }

    public static void setMachineAt(BlockPos pos, boolean running) {
        if (pos != null) {
            MACHINES_AT_POS.put(pos.toShortString(), running);
        }
    }

    /** The running flag written for this exact position, or null when none was. */
    public static Boolean machineAt(BlockPos pos) {
        return pos == null ? null : MACHINES_AT_POS.get(pos.toShortString());
    }

    public static void setTank(String tank, long amount) {
        if (tank != null && !tank.isBlank()) {
            TANKS.put(tank, Math.max(0, amount));
        }
    }

    public static long tank(String tank) {
        return tank == null ? 0 : TANKS.getOrDefault(tank, 0L);
    }

    public static void setContainer(UUID player, String slot, long amount) {
        if (player != null && slot != null && !slot.isBlank()) {
            CONTAINERS.computeIfAbsent(player, ignored -> new ConcurrentHashMap<>())
                    .put(slot, Math.max(0, amount));
        }
    }

    public static long container(UUID player, String slot) {
        if (player == null || slot == null) {
            return 0;
        }
        Map<String, Long> bySlot = CONTAINERS.get(player);
        return bySlot == null ? 0 : bySlot.getOrDefault(slot, 0L);
    }

    public static void setFace(String face, boolean extracting) {
        if (face != null && !face.isBlank()) {
            FACES.put(face, extracting);
        }
    }

    public static boolean face(String face) {
        return face != null && FACES.getOrDefault(face, false);
    }

    public static void setWarehouse(String item, int count) {
        if (item != null && !item.isBlank()) {
            WAREHOUSE.put(item, Math.max(0, count));
        }
    }

    public static int warehouse(String item) {
        return item == null ? 0 : WAREHOUSE.getOrDefault(item, 0);
    }

    /** The warehouse contents sorted by item id, for the list part and its providers. */
    public static Map<String, Integer> warehouseSnapshot() {
        return new TreeMap<>(WAREHOUSE);
    }

    /** Writes one machine's slot counts and yield percent (input, output, yield). */
    public static void setSlots(String machine, int input, int output, int yieldPercent) {
        if (machine != null && !machine.isBlank()) {
            SLOTS.put(machine, new int[]{Math.max(0, input), Math.max(0, output), clampPercent(yieldPercent)});
        }
    }

    /** One machine's {@code [input slots, output slots, yield percent]}; unknown machines read as empty. */
    public static int[] slots(String machine) {
        int[] found = machine == null ? null : SLOTS.get(machine);
        return found == null ? new int[]{0, 0, 0} : found.clone();
    }

    private static int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    /** A sorted copy of one player's container amounts, keyed by slot name. */
    public static Map<String, Long> containerSnapshot(UUID player) {
        Map<String, Long> found = player == null ? null : CONTAINERS.get(player);
        return found == null ? new LinkedHashMap<>() : new LinkedHashMap<>(new TreeMap<>(found));
    }
}
