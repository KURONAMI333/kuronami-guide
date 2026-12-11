package com.kuronami.guide.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kuronami.guide.data.ProgressModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The reward-table payout decision: an {@code as_crate} reward hands out the crate item itself, decided
 * before the payable-entries check so a crate table with no payable entries still pays its crate.
 */
class RewardsTableGateTest {

    @Test
    void asCratePaysTheCrateEvenWithNoPayableEntries() {
        JsonObject rw = JsonParser.parseString(
                "{\"type\": \"table\", \"table\": \"t:crate\", \"as_crate\": true}").getAsJsonObject();
        JsonObject table = JsonParser.parseString(
                "{\"entries\": [], \"loot_crate\": {\"item\": \"minecraft:chest\"}}").getAsJsonObject();
        boolean asCrate = ProgressModel.boolOf(rw, "as_crate");
        boolean anyPayable = RewardTableEdit.entries(table).stream().anyMatch(e -> e.reward() != null);

        org.junit.jupiter.api.Assertions.assertTrue(asCrate);
        assertFalse(anyPayable, "an empty entries list has nothing payable");
        assertEquals(RewardGate.TableGate.PAY_CRATE, RewardGate.tableGate(asCrate, anyPayable, true),
                "the crate is the payout even when no entry could be paid directly");
    }

    @Test
    void withoutACrateTheEntriesPayOrNothingPays() {
        assertEquals(RewardGate.TableGate.PAY_ENTRIES, RewardGate.tableGate(true, true, false),
                "no crate to give: the contents arrive directly");
        assertEquals(RewardGate.TableGate.FAIL, RewardGate.tableGate(true, false, false));
        assertEquals(RewardGate.TableGate.FAIL, RewardGate.tableGate(false, false, true));
        assertEquals(RewardGate.TableGate.PAY_ENTRIES, RewardGate.tableGate(false, true, false));
    }
}
