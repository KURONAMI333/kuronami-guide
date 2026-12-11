package com.kuronami.guide.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Wave X2 version adapter (26.1.2/26.2): {@code StructureManager.getStructureWithPieceAt(int,int,int,Structure)}
 * only exists from 26.3; earlier versions take the structure's tag key instead.
 */
public final class Structures {

    private Structures() {
    }

    /** Whether a piece of the structure named {@code id} covers {@code pos} in {@code level}. */
    public static boolean hasPieceAt(ServerLevel level, BlockPos pos, Identifier id) {
        TagKey<Structure> tag = TagKey.create(Registries.STRUCTURE, id);
        return hasPieceAtTag(level, pos, tag);
    }

    /** Whether any structure in {@code tag} has a piece covering {@code pos} in {@code level}. */
    public static boolean hasPieceAtTag(ServerLevel level, BlockPos pos, TagKey<Structure> tag) {
        var start = level.structureManager().getStructureWithPieceAt(pos, tag);
        return start != null && !start.getPieces().isEmpty();
    }
}
