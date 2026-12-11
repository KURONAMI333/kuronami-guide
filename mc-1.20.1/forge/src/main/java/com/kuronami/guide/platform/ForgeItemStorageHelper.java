package com.kuronami.guide.platform;

import com.kuronami.guide.platform.ResourceIds;
import com.kuronami.guide.platform.services.IItemStorageHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandlerItem;

public class ForgeItemStorageHelper implements IItemStorageHelper {

    @Override
    public long fluidAmount(ItemStack stack, String spec) {
        if (stack.isEmpty() || spec.isEmpty()) {
            return 0;
        }
        // vanilla buckets (water, lava, milk) answer through the same capability, so they need no special case
        IFluidHandlerItem handler = stack.getCapability(ForgeCapabilities.FLUID_HANDLER_ITEM).resolve().orElse(null);
        if (handler == null) {
            return 0;
        }
        boolean byTag = spec.startsWith("#");
        ResourceLocation id = ResourceIds.tryParse(byTag ? spec.substring(1) : spec);
        if (id == null) {
            return 0;
        }
        TagKey<Fluid> tag = byTag ? TagKey.create(Registries.FLUID, id) : null;
        long total = 0;
        for (int tank = 0; tank < handler.getTanks(); tank++) {
            FluidStack fluid = handler.getFluidInTank(tank);
            if (fluid.isEmpty()) {
                continue;
            }
            boolean match = byTag ? fluid.getFluid().is(tag) : BuiltInRegistries.FLUID.getKey(fluid.getFluid()).equals(id);
            if (match) {
                total += fluid.getAmount();
            }
        }
        return total;
    }

    @Override
    public long energyStored(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        IEnergyStorage storage = stack.getCapability(ForgeCapabilities.ENERGY).resolve().orElse(null);
        return storage == null ? 0 : storage.getEnergyStored();
    }
}
