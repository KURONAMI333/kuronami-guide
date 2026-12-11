package com.kuronami.guide.block;

import com.mojang.serialization.MapCodec;

/**
 * Wave X2 version adapter (26.3+): the block-codec API ({@code BaseEntityBlock.codec()},
 * {@code BlockBehaviour.simpleCodec}) was removed in 26.3, so nothing calls the blocks'
 * {@code codec()} methods any more. These inert placeholders only satisfy the shared
 * method bodies in the block classes; the mcEarly copy holds the real codecs.
 */
public final class BlockCodecs {

    private BlockCodecs() {
    }

    public static final MapCodec<QuestBarrierBlock> QUEST_BARRIER = MapCodec.unit(null);
    public static final MapCodec<QuestDetectorBlock> QUEST_DETECTOR = MapCodec.unit(null);
    public static final MapCodec<QuestTaskBlock> QUEST_TASK = MapCodec.unit(null);
    public static final MapCodec<LootCrateOpenerBlock> LOOT_CRATE_OPENER = MapCodec.unit(null);
    public static final MapCodec<TaskScreenBlock.Aux> TASK_SCREEN_AUX = MapCodec.unit(null);
    public static final MapCodec<TaskScreenBlock> TASK_SCREEN = MapCodec.unit(null);
}
