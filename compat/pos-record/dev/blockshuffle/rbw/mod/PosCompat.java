package dev.blockshuffle.rbw.mod;

import net.minecraft.world.level.ChunkPos;

final class PosCompat {
    private PosCompat() {
    }

    static int x(ChunkPos pos) {
        return pos.x();
    }

    static int z(ChunkPos pos) {
        return pos.z();
    }
}
