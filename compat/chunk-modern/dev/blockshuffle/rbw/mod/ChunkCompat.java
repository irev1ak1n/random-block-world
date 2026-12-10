package dev.blockshuffle.rbw.mod;

import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.Structure;

final class ChunkCompat {
    private ChunkCompat() {
    }

    static int minY(ChunkAccess chunk) {
        return chunk.getMinY();
    }

    static int minSectionY(ChunkAccess chunk) {
        return chunk.getMinSectionY();
    }

    static void markUnsaved(ChunkAccess chunk) {
        chunk.markUnsaved();
    }

    static Registry<Structure> structures(RegistryAccess access) {
        return access.lookupOrThrow(Registries.STRUCTURE);
    }
}
