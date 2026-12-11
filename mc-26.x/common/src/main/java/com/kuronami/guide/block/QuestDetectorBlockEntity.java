package com.kuronami.guide.block;

import com.kuronami.guide.server.ProgressService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * A detector's target and radius. A redstone rising edge calls {@link #pulse}: every real player inside the box gets
 * the same force-progress the {@code /kguide complete} command performs, so a quest can be finished by walking past
 * a door, a pressure plate or a machine's output.
 */
public class QuestDetectorBlockEntity extends BlockEntity {

    public static final String TARGET_KEY = "quest_target";
    public static final String RADIUS_KEY = "quest_radius";
    public static final int DEFAULT_RADIUS = 8;
    public static final int MAX_RADIUS = 64;

    private String target = "";
    private int radius = DEFAULT_RADIUS;

    public QuestDetectorBlockEntity(BlockPos pos, BlockState state) {
        this(ModBlockEntities.detector(), pos, state);
    }

    public QuestDetectorBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public String target() {
        return target;
    }

    public int radius() {
        return radius;
    }

    public void configure(String target, int radius) {
        this.target = target == null ? "" : target;
        this.radius = Math.clamp(radius, 1, MAX_RADIUS);
        setChanged();
    }

    /** Fills the target's tasks for every player in range; completion still goes through the ordinary check. */
    public void pulse(Level level, BlockPos pos) {
        if (target.isEmpty()) {
            return;
        }
        AABB box = new AABB(pos).inflate(radius);
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, box)) {
            ProgressService.detectProgress(player, target);
        }
    }

    /** Creative pick and middle-click keep the target and radius. */
    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (target.isEmpty()) {
            return;
        }
        components.set(DataComponents.CUSTOM_DATA, CustomData.of(data()));
    }

    @Override
    protected void applyImplicitComponents(DataComponentGetter input) {
        super.applyImplicitComponents(input);
        CustomData data = input.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            read(data.copyTag());
        }
    }

    /** The item form of this detector, used by the block's drops and by the command. */
    public CompoundTag data() {
        CompoundTag tag = new CompoundTag();
        tag.putString(TARGET_KEY, target);
        tag.putInt(RADIUS_KEY, radius);
        return tag;
    }

    public void read(CompoundTag tag) {
        configure(tag.getStringOr(TARGET_KEY, ""), tag.contains(RADIUS_KEY) ? tag.getIntOr(RADIUS_KEY, 0) : DEFAULT_RADIUS);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("target", target);
        output.putInt("radius", radius);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        target = input.getStringOr("target", "");
        radius = Math.clamp(input.getIntOr("radius", DEFAULT_RADIUS), 1, MAX_RADIUS);
    }

    // No @Override on either overload: 26.4 widened the superclass method to HolderGetter.Provider,
    // while pre-26.4 dispatch still calls the HolderLookup.Provider form, so both must exist.
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        return UpdateTags.save(this, registries);
    }

    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return UpdateTags.save(this, registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
