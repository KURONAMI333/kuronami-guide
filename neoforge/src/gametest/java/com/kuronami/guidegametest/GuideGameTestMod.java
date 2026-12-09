package com.kuronami.guidegametest;

import com.kuronami.guidegametest.addon.AddonCommand;
import com.kuronami.guidegametest.addon.AddonRegistration;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Dev-only companion mod; the GameTests are found through {@code @GameTestHolder}. */
@Mod("kuronami_guide_gametest")
public final class GuideGameTestMod {

    public GuideGameTestMod(IEventBus bus) {
        AddonRegistration.registerAll();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (RegisterCommandsEvent event) -> AddonCommand.register(event.getDispatcher()));
        bus.addListener(this::registerEnergy);
        String diffSteps = System.getProperty("kguide.ftbqDiff");
        if (diffSteps != null) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.server.ServerStartedEvent e) -> FtbqDiff.run(e.getServer(), Integer.parseInt(diffSteps)));
        }
    }

    /**
     * Gives a redstone block a full 1000 FE store so the "energy" task has something real to count (nothing in the
     * game outside mods stores energy, so the test would otherwise only ever see 0). Dev only: the companion mod is
     * never shipped.
     */
    private void registerEnergy(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.EnergyStorage.ITEM, (stack, ctx) -> new IEnergyStorage() {
            @Override
            public int receiveEnergy(int toReceive, boolean simulate) {
                return 0;
            }

            @Override
            public int extractEnergy(int toExtract, boolean simulate) {
                return 0;
            }

            @Override
            public int getEnergyStored() {
                return 1000;
            }

            @Override
            public int getMaxEnergyStored() {
                return 1000;
            }

            @Override
            public boolean canExtract() {
                return false;
            }

            @Override
            public boolean canReceive() {
                return false;
            }
        }, Items.REDSTONE_BLOCK);
    }
}
