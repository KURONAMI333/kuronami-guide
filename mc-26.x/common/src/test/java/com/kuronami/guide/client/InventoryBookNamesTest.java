package com.kuronami.guide.client;

import com.kuronami.guide.Constants;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryBookNamesTest {

    @Test
    void usesTheOtherModsOwnDisplayName() {
        assertEquals("Another Mod", InventoryBookNames.modName("another_mod:handbook", id -> "Another Mod"));
    }

    @Test
    void hidesVanillaAndOurOwnBooksWithoutLookingThemUp() {
        AtomicBoolean asked = new AtomicBoolean();
        assertNull(InventoryBookNames.modName("minecraft:crafting", id -> {
            asked.set(true);
            return "Minecraft";
        }));
        assertNull(InventoryBookNames.modName(Constants.MOD_ID + ":guide", id -> {
            asked.set(true);
            return "KURONAMI Guide";
        }));
        assertTrue(!asked.get());
    }

    @Test
    void hidesWhenTheDisplayNameCannotBeResolved() {
        assertNull(InventoryBookNames.modName("another_mod:handbook", id -> null));
        assertNull(InventoryBookNames.modName("another_mod:handbook", id -> "   "));
        assertNull(InventoryBookNames.modName(null, id -> "Another Mod"));
        assertNull(InventoryBookNames.modName("handbook", id -> "Another Mod"));
        assertNull(InventoryBookNames.modName(":handbook", id -> "Another Mod"));
    }
}
