package com.kuronami.guide.client;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The restorable colours come from one named table, so reading and restoring them cannot drift by position. */
class UiColorSlotsTest {

    @Test
    void restoreBringsEverySlotBack() throws Exception {
        List<Ui.ColorSlot> slots = Ui.COLOR_SLOTS;
        assertEquals(82, slots.size());
        assertEquals(82, new HashSet<>(slots.stream().map(Ui.ColorSlot::name).toList()).size(),
                "slot names are unique");
        int[] original = slots.stream().mapToInt(s -> s.get().getAsInt()).toArray();
        // first restore captures the defaults table from the values as compiled
        Method restore = Ui.class.getDeclaredMethod("restoreDefaults");
        restore.setAccessible(true);
        restore.invoke(null);
        for (Ui.ColorSlot slot : slots) {
            slot.set().accept(0x01020304);
        }
        restore.invoke(null);
        for (int i = 0; i < slots.size(); i++) {
            assertEquals(original[i], slots.get(i).get().getAsInt(), slots.get(i).name());
        }
        assertTrue(true);
    }
}
