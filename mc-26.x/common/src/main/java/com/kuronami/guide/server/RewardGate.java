package com.kuronami.guide.server;

/**
 * Reward table payment decision. An {@code as_crate} table pays the crate
 * itself even when no entries are payable (the crate is the reward); a
 * plain table pays its payable entries, or nothing.
 */
final class RewardGate {

    enum TableGate { PAY_CRATE, PAY_ENTRIES, FAIL }

    private RewardGate() {
    }

    static TableGate tableGate(boolean asCrate, boolean anyPayable, boolean crateAvailable) {
        if (asCrate && crateAvailable) {
            return TableGate.PAY_CRATE;
        }
        return anyPayable ? TableGate.PAY_ENTRIES : TableGate.FAIL;
    }
}
