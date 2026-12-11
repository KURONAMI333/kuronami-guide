package com.kuronami.guide.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Wave X2 version adapter (26.3+): {@code StructureManager.getStructureWithPieceAt(int,int,int,Structure)}
 * exists from 26.3; 26.1.2/26.2 take the structure's tag key instead (see the mcEarly copy).
 */
public final class Structures {

    private Structures() {
    }

    /** Whether a piece of the structure named {@code id} covers {@code pos} in {@code level}. */
    public static boolean hasPieceAt(ServerLevel level, BlockPos pos, Identifier id) {
        Structure structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getValue(id);
        if (structure == null) {
            return false;
        }
        var start = level.structureManager()
                .getStructureWithPieceAt(pos.getX(), pos.getY(), pos.getZ(), structure);
        return start != null && !start.getPieces().isEmpty();
    }

    /** Whether any structure in {@code tag} has a piece covering {@code pos} in {@code level}. */
    public static boolean hasPieceAtTag(ServerLevel level, BlockPos pos, TagKey<Structure> tag) {
        var start = level.structureManager().getStructureWithPieceAt(pos, tag);
        return start != null && !start.getPieces().isEmpty();
    }
}
