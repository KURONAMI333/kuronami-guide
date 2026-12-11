package com.kuronami.guide;

import com.kuronami.guide.block.TaskScreenAccess;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/**
 * The NeoForge transfer capabilities of a task screen (26.x: the old IItemHandler/IFluidHandler/IEnergyStorage
 * capability interfaces are gone in favour of ResourceHandler/EnergyHandler); both the core and its aux blocks
 * expose the same one. Insertion applies immediately, as the old handlers did: the inserted amount becomes task
 * progress at once.
 */
final class NeoForgeTaskScreenCapabilities {

    private NeoForgeTaskScreenCapabilities() {
    }

    static ResourceHandler<ItemResource> item(TaskScreenAccess screen) {
        return new ScreenItemHandler(screen);
    }

    static ResourceHandler<FluidResource> fluid(TaskScreenAccess screen) {
        return new ScreenFluidHandler(screen);
    }

    static EnergyHandler energy(TaskScreenAccess screen) {
        return new ScreenEnergyHandler(screen);
    }

    private record ScreenItemHandler(TaskScreenAccess screen) implements ResourceHandler<ItemResource> {

        @Override
        public int size() {
            return 1;
        }

        @Override
        public ItemResource getResource(int slot) {
            return ItemResource.EMPTY;
        }

        @Override
        public long getAmountAsLong(int slot) {
            return 0;
        }

        @Override
        public long getCapacityAsLong(int slot, ItemResource resource) {
            if (slot != 0 || resource.isEmpty()) {
                return 0;
            }
            return Math.min(64, screen.itemCapacity(resource.toStack(1)));
        }

        @Override
        public boolean isValid(int slot, ItemResource resource) {
            return slot == 0 && !resource.isEmpty() && screen.itemCapacity(resource.toStack(1)) > 0;
        }

        @Override
        public int insert(int slot, ItemResource resource, int amount, TransactionContext transaction) {
            if (slot != 0 || resource.isEmpty() || amount <= 0) {
                return 0;
            }
            ItemStack stack = resource.toStack(amount);
            long accepted = Math.min(stack.getCount(), screen.itemCapacity(stack));
            if (accepted <= 0) {
                return 0;
            }
            stack.setCount((int) accepted);
            screen.insertScreenItem(stack);
            return (int) accepted;
        }

        @Override
        public int extract(int slot, ItemResource resource, int amount, TransactionContext transaction) {
            return 0;
        }
    }

    private record ScreenFluidHandler(TaskScreenAccess screen) implements ResourceHandler<FluidResource> {

        @Override
        public int size() {
            return 1;
        }

        @Override
        public FluidResource getResource(int slot) {
            return FluidResource.EMPTY;
        }

        @Override
        public long getAmountAsLong(int slot) {
            return 0;
        }

        @Override
        public long getCapacityAsLong(int slot, FluidResource resource) {
            if (slot != 0 || resource.isEmpty()) {
                return 0;
            }
            return screen.fluidCapacity(resource.getFluid());
        }

        @Override
        public boolean isValid(int slot, FluidResource resource) {
            return slot == 0 && !resource.isEmpty() && screen.fluidCapacity(resource.getFluid()) > 0;
        }

        @Override
        public int insert(int slot, FluidResource resource, int amount, TransactionContext transaction) {
            if (slot != 0 || resource.isEmpty() || amount <= 0) {
                return 0;
            }
            long take = Math.min(amount, screen.fluidCapacity(resource.getFluid()));
            if (take <= 0) {
                return 0;
            }
            return (int) screen.insertScreenFluid(resource.getFluid(), take);
        }

        @Override
        public int extract(int slot, FluidResource resource, int amount, TransactionContext transaction) {
            return 0;
        }
    }

    private record ScreenEnergyHandler(TaskScreenAccess screen) implements EnergyHandler {

        @Override
        public long getAmountAsLong() {
            return screen.screenProgress();
        }

        @Override
        public long getCapacityAsLong() {
            return screen.screenProgress() + screen.energyCapacity();
        }

        @Override
        public int insert(int amount, TransactionContext transaction) {
            if (amount <= 0) {
                return 0;
            }
            long take = Math.min(amount, screen.energyCapacity());
            if (take <= 0) {
                return 0;
            }
            return (int) screen.insertScreenEnergy(take);
        }

        @Override
        public int extract(int amount, TransactionContext transaction) {
            return 0;
        }
    }
}
