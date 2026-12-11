package com.kuronami.guide.platform;

import com.kuronami.guide.platform.services.IItemStorageHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;

public class NeoForgeItemStorageHelper implements IItemStorageHelper {

    @Override
    public long fluidAmount(ItemStack stack, String spec) {
        if (stack.isEmpty() || spec.isEmpty()) {
            return 0;
        }
        // vanilla buckets (water, lava, milk) answer through the same capability, so they need no special case
        ResourceHandler<FluidResource> handler = Capabilities.Fluid.ITEM.getCapability(stack, ItemAccess.forStack(stack));
        if (handler == null) {
            return 0;
        }
        boolean byTag = spec.startsWith("#");
        Identifier id = Identifier.tryParse(byTag ? spec.substring(1) : spec);
        if (id == null) {
            return 0;
        }
        TagKey<Fluid> tag = byTag ? TagKey.create(Registries.FLUID, id) : null;
        long total = 0;
        for (int tank = 0; tank < handler.size(); tank++) {
            FluidResource fluid = handler.getResource(tank);
            if (fluid.isEmpty()) {
                continue;
            }
            boolean match = byTag ? fluid.getFluid().builtInRegistryHolder().is(tag) : BuiltInRegistries.FLUID.getKey(fluid.getFluid()).equals(id);
            if (match) {
                total += handler.getAmountAsLong(tank);
            }
        }
        return total;
    }

    @Override
    public long energyStored(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        EnergyHandler handler = Capabilities.Energy.ITEM.getCapability(stack, ItemAccess.forStack(stack));
        return handler == null ? 0 : handler.getAmountAsLong();
    }
}
