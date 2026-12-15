package com.kuronami.guide.scene;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The stage a guide scene is drawn on: block states in a map, read through {@link BlockAndTintGetter} so the
 * vanilla block renderer can shade, tint and cull faces between neighbours exactly as it does in the world.
 * No {@code Level}: there is no chunk, light engine or block entity here, so brightness is full everywhere and
 * the biome is the plains (the tint grass, leaves and water ask for).
 *
 * <p>Blocks above {@link #visibleMaxY()} read as air, which is what the layer slider asks the renderer to draw:
 * the top face of the highest shown block is a real face again instead of a culled interior one.
 */
public final class VirtualSceneLevel implements BlockAndTintGetter {

    private static final Logger LOG = LogUtils.getLogger();

    /** Cap on live block entities: a huge structure must not put hundreds of renderers on one page frame. */
    private static final int MAX_BLOCK_ENTITIES = 256;

    private final Map<BlockPos, BlockState> blocks = new HashMap<>();
    private final Map<BlockPos, BlockEntity> blockEntities = new HashMap<>();
    private final Map<BlockPos, CompoundTag> blockEntityTags = new HashMap<>();
    private boolean blockEntityWarned;
    private int visibleMaxY = Integer.MAX_VALUE;
    private int visibleMinY = Integer.MIN_VALUE;
    private Holder<Biome> plains;

    /** Puts a state on the stage; air (or null) clears the cell. */
    public void put(BlockPos pos, @Nullable BlockState state) {
        put(pos, state, null);
    }

    /** Puts a state on the stage; air (or null) clears the cell. A block-entity block gets a fresh
     *  {@link BlockEntity} (loaded from {@code nbt} when given) so its renderer can draw it. */
    public void put(BlockPos pos, @Nullable BlockState state, @Nullable CompoundTag nbt) {
        BlockPos key = pos.immutable();
        if (state == null || state.isAir()) {
            blocks.remove(key);
            blockEntities.remove(key);
            blockEntityTags.remove(key);
            return;
        }
        blocks.put(key, state);
        blockEntities.remove(key);
        blockEntityTags.remove(key);
        if (nbt != null) {
            blockEntityTags.put(key, nbt.copy());
        }
        if (state.getBlock() instanceof EntityBlock entityBlock && blockEntities.size() < MAX_BLOCK_ENTITIES) {
            try {
                BlockEntity be = entityBlock.newBlockEntity(key, state);
                if (be != null) {
                    blockEntities.put(key, be);
                    try {
                        Minecraft mc = Minecraft.getInstance();
                        if (mc != null && mc.level != null) {
                            be.setLevel(mc.level);
                            if (nbt != null) {
                                be.loadWithComponents(nbt.copy(), mc.level.registryAccess());
                            }
                        }
                    } catch (Throwable ex) {
                        warnBlockEntity(key, ex);
                    }
                }
            } catch (Throwable ex) {
                warnBlockEntity(key, ex);
            }
        }
    }

    private void warnBlockEntity(BlockPos pos, Throwable ex) {
        if (!blockEntityWarned) {
            blockEntityWarned = true;
            LOG.warn("Guide scene: block entity at {} could not be created: {}", pos, ex.toString());
        }
    }

    /** The blocks on the stage, before the layer cut. */
    public Map<BlockPos, BlockState> blocks() {
        return Collections.unmodifiableMap(blocks);
    }

    /** The block entities created for the stage's blocks, before the layer cut. */
    public Map<BlockPos, BlockEntity> blockEntities() {
        return Collections.unmodifiableMap(blockEntities);
    }

    /** The {@code .nbt} data filed for a position, for blocks that carried one. */
    public Map<BlockPos, CompoundTag> blockEntityTags() {
        return Collections.unmodifiableMap(blockEntityTags);
    }

    /** The highest layer the renderer may show; everything above reads as air. */
    public int visibleMaxY() {
        return visibleMaxY;
    }

    public void setVisibleMaxY(int visibleMaxY) {
        this.visibleMaxY = visibleMaxY;
    }

    /** The lowest layer the renderer may show; everything below reads as air (the single-layer view). */
    public int visibleMinY() {
        return visibleMinY;
    }

    public void setVisibleYRange(int visibleMinY, int visibleMaxY) {
        this.visibleMinY = visibleMinY;
        this.visibleMaxY = visibleMaxY;
    }

    public void showAllLayers() {
        this.visibleMaxY = Integer.MAX_VALUE;
        this.visibleMinY = Integer.MIN_VALUE;
    }

    private boolean outsideRange(int y) {
        return y < visibleMinY || y > visibleMaxY;
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        if (outsideRange(pos.getY())) {
            return null;
        }
        return blockEntities.get(pos);
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        if (outsideRange(pos.getY())) {
            return Blocks.AIR.defaultBlockState();
        }
        return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Override
    public int getHeight() {
        return 384;
    }

    @Override
    public int getMinBuildHeight() {
        return -64;
    }

    /** Full brightness in both channels: light comes from the face shading below, never from a light engine. */
    @Override
    public int getBrightness(LightLayer lightType, BlockPos pos) {
        return 15;
    }

    @Override
    public int getRawBrightness(BlockPos pos, int amount) {
        return 15;
    }

    /** The plains biome the tints are taken from. */
    public @Nullable Holder<Biome> getBiome(BlockPos pos) {
        return plainsBiome();
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver colorResolver) {
        if (colorResolver == null) {
            return -1;
        }
        Holder<Biome> biome = plainsBiome();
        if (biome == null) {
            return -1;
        }
        try {
            return colorResolver.getColor(biome.value(), pos.getX(), pos.getZ());
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Face shading as in the world: up brightest, down darkest, north/south and east/west between. */
    @Override
    public float getShade(Direction direction, boolean shade) {
        if (!shade || direction == null) {
            return 1.0F;
        }
        return switch (direction) {
            case DOWN -> 0.5F;
            case UP -> 1.0F;
            case NORTH, SOUTH -> 0.8F;
            case EAST, WEST -> 0.6F;
        };
    }

    /** Unused: brightness never consults an engine (see {@link #getBrightness(LightLayer, BlockPos)}). */
    @Override
    public @Nullable LevelLightEngine getLightEngine() {
        return null;
    }

    private Holder<Biome> plainsBiome() {
        Holder<Biome> cached = plains;
        if (cached != null) {
            return cached;
        }
        try {
            var level = Minecraft.getInstance().level;
            if (level != null) {
                plains = level.registryAccess()
                    .lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
                    .getOrThrow(Biomes.PLAINS);
                return plains;
            }
        } catch (Throwable ignored) {
            // no registries yet (a test): tints fall back to untinted
        }
        return null;
    }

    /** Resolves one {@code ns:path[prop=value]} state string, or null when it does not parse. */
    static @Nullable BlockState parseState(String text) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (CommandSyntaxException | RuntimeException e) {
            LOG.warn("Guide scene: bad block state {}: {}", text, e.getMessage());
            return null;
        }
    }

    /** Cap on decompressed structure template NBT size so a malformed resource pack cannot exhaust heap. */
    private static final long MAX_STRUCTURE_BYTES = 8L * 1024L * 1024L;
    /** Coordinate bound for structure template cells, matching realistic scene extents. */
    private static final int MAX_COORD = 128;

    /** Reads a gzipped structure template from a resource stream and puts its blocks on the stage. */
    public int loadStructure(InputStream in) throws IOException {
        CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.create(MAX_STRUCTURE_BYTES));
        return putStructure(root);
    }

    /** Reads a structure template from a resource. */
    public int loadStructure(Resource resource) throws IOException {
        try (InputStream in = resource.open()) {
            return loadStructure(in);
        }
    }

    /**
     * Puts a structure template's blocks on the stage: {@code palette} entries ({@code Name} plus optional
     * {@code Properties}) are resolved through {@link BlockStateParser}, each {@code blocks} entry's {@code pos}
     * and {@code state} index place one of them; air palette entries place nothing. At most
     * {@link SceneSpec#MAX_BLOCKS} blocks are placed. Returns how many were placed.
     */
    public int putStructure(CompoundTag root) {
        if (root == null) {
            return 0;
        }
        ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
        List<BlockState> states = new ArrayList<>(palette.size());
        for (int i = 0; i < palette.size(); i++) {
            states.add(paletteState(palette.getCompound(i)));
        }
        ListTag entries = root.getList("blocks", Tag.TAG_COMPOUND);
        int placed = 0;
        for (int i = 0; i < entries.size() && placed < SceneSpec.MAX_BLOCKS; i++) {
            CompoundTag entry = entries.getCompound(i);
            int index = entry.getInt("state");
            if (index < 0 || index >= states.size()) {
                continue;
            }
            BlockState state = states.get(index);
            if (state == null || state.isAir()) {
                continue;
            }
            int[] pos = posOf(entry.get("pos"));
            if (pos == null || pos.length < 3
                    || Math.abs(pos[0]) > MAX_COORD || Math.abs(pos[1]) > MAX_COORD || Math.abs(pos[2]) > MAX_COORD) {
                continue;
            }
            Tag nbtTag = entry.get("nbt");
            put(new BlockPos(pos[0], pos[1], pos[2]), state,
                    nbtTag instanceof CompoundTag nbt ? nbt : null);
            placed++;
        }
        return placed;
    }

    private static @Nullable BlockState paletteState(CompoundTag entry) {
        String name = entry.getString("Name");
        if (name.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder(name);
        if (entry.contains("Properties", Tag.TAG_COMPOUND)) {
            CompoundTag properties = entry.getCompound("Properties");
            List<String> keys = new ArrayList<>(new TreeSet<>(properties.getAllKeys()));
            if (!keys.isEmpty()) {
                text.append('[');
                for (int i = 0; i < keys.size(); i++) {
                    if (i > 0) {
                        text.append(',');
                    }
                    String value = properties.getString(keys.get(i));
                    if (value.isEmpty() && properties.get(keys.get(i)) != null) {
                        value = properties.get(keys.get(i)).getAsString();
                    }
                    text.append(keys.get(i)).append('=').append(value);
                }
                text.append(']');
            }
        }
        return parseState(text.toString());
    }

    private static int @Nullable [] posOf(@Nullable Tag tag) {
        if (tag instanceof IntArrayTag array) {
            return array.getAsIntArray();
        }
        if (tag instanceof ListTag list) {
            int[] pos = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                Tag element = list.get(i);
                pos[i] = element instanceof NumericTag number ? number.getAsInt() : 0;
            }
            return pos;
        }
        return null;
    }
}
