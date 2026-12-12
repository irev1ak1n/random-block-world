package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.Box;
import dev.blockshuffle.rbw.core.Pillar;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

/** The obsidian towers of the End: the shell can change, the core and the crystal top cannot. */
final class EndTowers {
    private static final String END = "minecraft:the_end";

    private EndTowers() {
    }

    record Protection(List<Pillar> pillars, List<Box> boxes) {
        static final Protection NONE = new Protection(List.of(), List.of());
    }

    static Protection of(ServerLevel level, int chunkX, int chunkZ) {
        if (!Compat.dimensionId(level).equals(END)) {
            return Protection.NONE;
        }
        List<Pillar> pillars = new ArrayList<>();
        List<Box> boxes = new ArrayList<>();
        for (SpikeCompat.Spike spike : SpikeCompat.spikes(level)) {
            Pillar pillar = spike.pillar();
            if (!pillar.intersectsChunk(chunkX, chunkZ)) {
                continue;
            }
            pillars.add(pillar);
            // Bedrock under the crystal and the iron cage around it.
            int top = spike.height();
            boxes.add(new Box(pillar.centerX() - 2, top, pillar.centerZ() - 2,
                    pillar.centerX() + 2, top + 3, pillar.centerZ() + 2));
        }
        return new Protection(pillars, boxes);
    }
}
