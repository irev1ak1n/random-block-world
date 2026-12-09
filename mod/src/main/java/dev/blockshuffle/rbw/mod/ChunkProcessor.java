package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.Box;
import dev.blockshuffle.rbw.core.ChunkRandomizer;
import dev.blockshuffle.rbw.core.DimensionPlan;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs on a chunk worker after neighbours have placed their features and before lighting. */
public final class ChunkProcessor {
    private static final int MAX_LOGGED_FAILURES = 10;
    private static final AtomicInteger LOGGED_FAILURES = new AtomicInteger();

    private ChunkProcessor() {
    }

    public static void process(ServerLevel level, StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk) {
        ServerRuntime runtime = RandomBlockWorld.runtime();
        if (runtime == null) {
            return;
        }
        // Full, upgraded and already processed chunks must never change.
        if (!(chunk instanceof ProtoChunk proto) || chunk instanceof ImposterProtoChunk
                || chunk.getPersistedStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT)) {
            return;
        }
        AttachmentTarget target = (AttachmentTarget) proto;
        if (proto.isUpgrading() || proto.getBelowZeroRetrogen() != null
                || target.hasAttached(RandomBlockWorld.PROCESSED)) {
            runtime.stats().recordSkipped();
            return;
        }
        try {
            ServerRuntime.Generation generation = runtime.generation();
            Optional<ServerRuntime.Plan> plan = generation.plan(level);
            if (plan.isEmpty() || plan.get().rules() == null) {
                return;
            }
            DimensionPlan rules = plan.get().rules();
            long start = System.nanoTime();
            List<Box> boxes = StructureProtection.boxes(level, chunk, rules.settings().protectedStructures(),
                    (x, z) -> cache.contains(x, z)
                            ? cache.get(x, z).getChunkIfPresentUnchecked(ChunkStatus.STRUCTURE_STARTS)
                            : null);
            // Marked before writing so a chunk saved mid-pass is never processed twice.
            target.setAttached(RandomBlockWorld.PROCESSED, rules.fingerprint());
            ChunkRandomizer.Result result;
            try (McChunkView view = new McChunkView(proto, generation.catalog(),
                    rules.settings().randomizeOrientation())) {
                result = ChunkRandomizer.randomize(rules, view, boxes);
            } finally {
                // In finally so heightmaps match the blocks even after a failure.
                Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.MOTION_BLOCKING,
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Heightmap.Types.OCEAN_FLOOR,
                        Heightmap.Types.WORLD_SURFACE));
                chunk.markUnsaved();
            }
            long elapsed = System.nanoTime() - start;
            runtime.stats().record(result, elapsed);
            if (generation.loaded().config().debugLogging()) {
                RandomBlockWorld.LOGGER.info("randomized chunk {} in {}: {} of {} blocks, {} kept by structures, {} us",
                        chunk.getPos(), Compat.dimensionId(level), result.replaced(), result.examined(),
                        result.keptByStructure(), elapsed / 1000);
            }
        } catch (RuntimeException e) {
            // One bad chunk must not take the server down.
            runtime.stats().recordFailure();
            if (LOGGED_FAILURES.getAndIncrement() < MAX_LOGGED_FAILURES) {
                RandomBlockWorld.LOGGER.error("could not randomize chunk {}", chunk.getPos(), e);
            }
        }
    }
}
