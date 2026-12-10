package dev.blockshuffle.rbw.mod;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.LeavesBlock;

final class Plants {
    private Plants() {
    }

    static boolean isPlant(Block block) {
        return block instanceof VegetationBlock || block instanceof LeavesBlock;
    }
}
