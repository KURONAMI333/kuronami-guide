package com.kuronami.guide.server;

import com.kuronami.guide.platform.Services;
import net.minecraft.core.HolderSet;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;

import java.util.Optional;

/**
 * The running game's ids for {@link ProgressValidator} (DATA_MODEL.md "Validation"): an unknown item, block, fluid,
 * entity, attribute, biome, structure, dimension, advancement or recipe in the data becomes a WARNING instead of a
 * silent nothing at runtime.
 * <p>
 * The resource-manager reload pass sees this class with no server attached: dynamic registries are being filled and the
 * tags are bound only after every listener has finished, so it answers "known" for those rather than guessing. The
 * post-start pass calls {@link #attach(MinecraftServer)} for the length of one validation, after the levels exist and
 * the tags are bound, and then the dynamic registries, advancements, recipes and tags are checked for real.
 */
public final class GameRegistry implements ProgressValidator.Registry {

    public static final GameRegistry INSTANCE = new GameRegistry();

    private volatile MinecraftServer server;

    private GameRegistry() {
    }

    /** Checks against this server's loaded levels, advancements, recipes and tags until {@link #detach()}. */
    public void attach(MinecraftServer server) {
        this.server = server;
    }

    public void detach() {
        this.server = null;
    }

    @Override
    public boolean economyAvailable() {
        return Services.PLATFORM.isModLoaded("ftblibrary") && FtbLibraryCurrencyBridge.available();
    }

    @Override
    public boolean energyAvailable() {
        return Services.ITEM_STORAGE.supportsEnergy();
    }

    @Override
    public boolean known(String kind, String id) {
        Identifier rl = Identifier.tryParse(id);
        if (rl == null) {
            return false;
        }
        return switch (kind) {
            case "item" -> BuiltInRegistries.ITEM.containsKey(rl);
            case "block" -> BuiltInRegistries.BLOCK.containsKey(rl);
            case "fluid" -> BuiltInRegistries.FLUID.containsKey(rl);
            case "entity" -> BuiltInRegistries.ENTITY_TYPE.containsKey(rl);
            case "block_entity_type" -> BuiltInRegistries.BLOCK_ENTITY_TYPE.containsKey(rl);
            case "attribute" -> BuiltInRegistries.ATTRIBUTE.containsKey(rl);
            case "dimension" -> server == null || registryOr(Registries.LEVEL_STEM).get(ResourceKey.create(Registries.LEVEL_STEM, rl)).isPresent();
            case "biome" -> server == null || registryOr(Registries.BIOME).get(ResourceKey.create(Registries.BIOME, rl)).isPresent();
            case "structure" -> server == null || registryOr(Registries.STRUCTURE).get(ResourceKey.create(Registries.STRUCTURE, rl)).isPresent();
            case "advancement" -> server == null || server.getAdvancements().get(rl) != null;
            case "recipe" -> server == null || server.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, rl)).isPresent();
            default -> true;
        };
    }

    @Override
    public ProgressValidator.TagStatus tag(String kind, String id) {
        MinecraftServer current = server;
        Identifier rl = Identifier.tryParse(id);
        if (current == null || rl == null) {
            return ProgressValidator.TagStatus.OK;
        }
        return switch (kind) {
            case "item" -> tagOf(BuiltInRegistries.ITEM, Registries.ITEM, rl);
            case "block" -> tagOf(BuiltInRegistries.BLOCK, Registries.BLOCK, rl);
            case "fluid" -> tagOf(BuiltInRegistries.FLUID, Registries.FLUID, rl);
            case "entity" -> tagOf(BuiltInRegistries.ENTITY_TYPE, Registries.ENTITY_TYPE, rl);
            case "block_entity_type" -> tagOf(BuiltInRegistries.BLOCK_ENTITY_TYPE, Registries.BLOCK_ENTITY_TYPE, rl);
            case "attribute" -> tagOf(BuiltInRegistries.ATTRIBUTE, Registries.ATTRIBUTE, rl);
            case "biome" -> tagOf(current.registryAccess().lookupOrThrow(Registries.BIOME), Registries.BIOME, rl);
            case "structure" -> tagOf(current.registryAccess().lookupOrThrow(Registries.STRUCTURE), Registries.STRUCTURE, rl);
            default -> ProgressValidator.TagStatus.OK;
        };
    }

    private <T> HolderLookup.RegistryLookup<T> registryOr(ResourceKey<? extends Registry<T>> key) {
        MinecraftServer current = server;
        return current == null ? null : current.registryAccess().lookupOrThrow(key);
    }

    private static <T> ProgressValidator.TagStatus tagOf(HolderLookup.RegistryLookup<T> registry, ResourceKey<? extends Registry<T>> key,
                                                         Identifier id) {
        Optional<HolderSet.Named<T>> tag = registry.get(TagKey.create(key, id));
        if (tag.isEmpty()) {
            return ProgressValidator.TagStatus.MISSING;
        }
        return tag.get().size() == 0 ? ProgressValidator.TagStatus.EMPTY : ProgressValidator.TagStatus.OK;
    }
}
