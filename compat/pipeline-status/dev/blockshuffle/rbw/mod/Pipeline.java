package dev.blockshuffle.rbw.mod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

final class Pipeline {
    private Pipeline() {
    }

    static boolean isOrdered() {
        int ring = ChunkStatus.getDistance(ChunkStatus.INITIALIZE_LIGHT) + 1;
        return ChunkStatus.getStatusAroundFullChunk(ring) == ChunkStatus.FEATURES
                && ChunkStatus.INITIALIZE_LIGHT.getRange() >= ChunkStatus.MAX_STRUCTURE_DISTANCE;
    }

    static boolean isPastGeneration(ChunkAccess chunk) {
        return chunk.getStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT);
    }

    static ChunkAccess structureStarts(ServerLevel level, int x, int z) {
        return level.getChunk(x, z, ChunkStatus.STRUCTURE_STARTS);
    }
}
