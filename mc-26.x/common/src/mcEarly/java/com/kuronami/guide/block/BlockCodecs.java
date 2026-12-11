package com.kuronami.guide.block;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Wave X2 version adapter (26.1.2/26.2): {@code BaseEntityBlock.codec()} is abstract there and
 * {@code BlockBehaviour.simpleCodec}/{@code propertiesCodec} exist, so the blocks' {@code codec()}
 * methods delegate here for the real codecs. In 26.3 the whole block-codec API was removed, so the
 * mcLate copy returns inert placeholders that are never called. The {@code properties} field name
 * matches what vanilla's {@code propertiesCodec()} used, so structure serialisation round-trips.
 */
public final class BlockCodecs {

    private BlockCodecs() {
    }

    public static final MapCodec<QuestBarrierBlock> QUEST_BARRIER = Block.simpleCodec(QuestBarrierBlock::new);
    public static final MapCodec<QuestDetectorBlock> QUEST_DETECTOR = Block.simpleCodec(QuestDetectorBlock::new);
    public static final MapCodec<QuestTaskBlock> QUEST_TASK = Block.simpleCodec(QuestTaskBlock::new);
    public static final MapCodec<LootCrateOpenerBlock> LOOT_CRATE_OPENER = Block.simpleCodec(LootCrateOpenerBlock::new);
    public static final MapCodec<TaskScreenBlock.Aux> TASK_SCREEN_AUX = Block.simpleCodec(TaskScreenBlock.Aux::new);

    public static final MapCodec<TaskScreenBlock> TASK_SCREEN = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BlockBehaviour.Properties.CODEC.fieldOf("properties").forGetter(Block::properties),
            Codec.INT.fieldOf("size").forGetter(TaskScreenBlock::getSize)
    ).apply(instance, TaskScreenBlock::new));
}
