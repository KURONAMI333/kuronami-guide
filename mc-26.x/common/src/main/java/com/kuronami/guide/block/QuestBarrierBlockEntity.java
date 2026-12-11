package com.kuronami.guide.block;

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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.server.level.ServerPlayer;

/**
 * A gate that opens for a completed quest ({@code node}) or a stage ({@code stage}). The key and mode are saved with
 * the block entity, and the collision shape asks this object on every player movement.
 */
public class QuestBarrierBlockEntity extends BlockEntity {

    private String mode = "node";
    private String key = "";
    /** Null until the barrier is given a teleport destination. */
    private BarrierTeleport teleport;

    public QuestBarrierBlockEntity(BlockPos pos, BlockState state) {
        this(ModBlockEntities.barrier(), pos, state);
    }

    public QuestBarrierBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public String mode() {
        return mode;
    }

    public String key() {
        return key;
    }

    public void setGate(String mode, String key) {
        this.mode = "stage".equals(mode) ? "stage" : "node";
        this.key = key == null ? "" : key;
        setChanged();
    }

    public BarrierTeleport teleport() {
        return teleport;
    }

    public void setTeleport(BarrierTeleport teleport) {
        this.teleport = teleport;
        setChanged();
    }

    /** Whether this player may pass now. An empty key keeps the gate closed, so a misconfigured block is safe. */
    public boolean allows(Player player) {
        if (key.isEmpty()) {
            return false;
        }
        if (player instanceof ServerPlayer sp) {
            return com.kuronami.guide.server.ProgressService.barrierAllows(sp, mode, key);
        }
        return false; // client-side prediction comes with the Wave X3 client model; the server branch above is authoritative
    }

    /** Creative pick and middle-click carry the gate's key, not just a plain barrier block. */
    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (key.isEmpty()) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("quest_key", key);
        tag.putString("quest_mode", mode);
        writeTeleport(tag);
        components.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    @Override
    protected void applyImplicitComponents(DataComponentGetter input) {
        super.applyImplicitComponents(input);
        CustomData data = input.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            CompoundTag tag = data.copyTag();
            setGate(tag.getStringOr("quest_mode", ""), tag.getStringOr("quest_key", ""));
            setTeleport(teleportFrom(tag));
        }
    }

    /** Copies only the teleport part of an item's data, so the gate key and destination travel together. */
    public void readTeleport(CompoundTag tag) {
        setTeleport(teleportFrom(tag));
    }

    private void writeTeleport(CompoundTag tag) {
        if (teleport == null) {
            return;
        }
        CompoundTag saved = new CompoundTag();
        saved.putBoolean("relative", teleport.relative());
        saved.putString("dimension", teleport.dimension());
        saved.putInt("x", teleport.x());
        saved.putInt("y", teleport.y());
        saved.putInt("z", teleport.z());
        if (teleport.yaw() != null) {
            saved.putFloat("yaw", teleport.yaw());
        }
        if (teleport.pitch() != null) {
            saved.putFloat("pitch", teleport.pitch());
        }
        tag.put("teleport", saved);
    }

    private static BarrierTeleport teleportFrom(CompoundTag tag) {
        if (!tag.contains("teleport")) {
            return null;
        }
        CompoundTag saved = tag.getCompoundOrEmpty("teleport");
        return new BarrierTeleport(saved.getBooleanOr("relative", false), saved.getStringOr("dimension", ""),
                saved.getIntOr("x", 0), saved.getIntOr("y", 0), saved.getIntOr("z", 0),
                saved.contains("yaw") ? saved.getFloatOr("yaw", 0.0f) : null,
                saved.contains("pitch") ? saved.getFloatOr("pitch", 0.0f) : null);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("mode", mode);
        output.putString("key", key);
        if (teleport != null) {
            CompoundTag tag = new CompoundTag();
            writeTeleport(tag);
            output.store("teleport", CompoundTag.CODEC, tag.getCompoundOrEmpty("teleport"));
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        mode = "stage".equals(input.getStringOr("mode", "node")) ? "stage" : "node";
        key = input.getStringOr("key", "");
        teleport = input.read("teleport", CompoundTag.CODEC)
                .map(saved -> {
                    CompoundTag wrap = new CompoundTag();
                    wrap.put("teleport", saved);
                    return teleportFrom(wrap);
                }).orElse(null);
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
