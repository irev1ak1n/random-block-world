package dev.blockshuffle.rbw.mod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;

final class Pipeline {
    private Pipeline() {
    }

    static boolean isOrdered() {
        var step = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.INITIALIZE_LIGHT);
        var direct = step.directDependencies();
        return direct.size() >= 2 && direct.get(1).isOrAfter(ChunkStatus.FEATURES)
                && step.accumulatedDependencies().getRadiusOf(ChunkStatus.STRUCTURE_STARTS) >= 8;
    }

    static boolean isPastGeneration(ChunkAccess chunk) {
        return chunk.getPersistedStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT);
    }

    static ChunkAccess structureStarts(ServerLevel level, int x, int z) {
        return level.getChunk(x, z, ChunkStatus.STRUCTURE_STARTS);
    }
}
