package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.Pillar;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;

import java.util.List;

final class SpikeCompat {
    private SpikeCompat() {
    }

    record Spike(Pillar pillar, int height) {
    }

    static List<Spike> spikes(ServerLevel level) {
        return SpikeFeature.getSpikesForLevel(level).stream()
                .map(s -> new Spike(new Pillar(s.getCenterX(), s.getCenterZ(), s.getRadius(), s.getHeight()),
                        s.getHeight()))
                .toList();
    }
}
