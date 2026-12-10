package dev.blockshuffle.rbw.mod;

import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.structure.StructureStart;

final class UpgradeCompat {
    private UpgradeCompat() {
    }

    static boolean isFromOlderWorld(ProtoChunk chunk) {
        return chunk.isUpgrading() || chunk.getBelowZeroRetrogen() != null;
    }

    static boolean isUsable(StructureStart start) {
        return start != null && start.isValid();
    }
}
