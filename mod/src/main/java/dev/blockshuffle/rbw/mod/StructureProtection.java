package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.Box;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/** Turns the pieces of protected structures that reach into a chunk into boxes. */
final class StructureProtection {
    private StructureProtection() {
    }

    /** Looks up the chunk holding a structure start, or null if it is unavailable. */
    interface StartChunks extends BiFunction<Integer, Integer, ChunkAccess> {
    }

    static boolean isProtected(Registry<Structure> registry, Structure structure, List<String> selectors) {
        var key = registry.getKey(structure);
        String id = key == null ? "" : key.toString();
        for (String selector : selectors) {
            if (selector.startsWith("#")) {
                String tag = selector.substring(1);
                if (registry.wrapAsHolder(structure).tags().anyMatch(t -> t.location().toString().equals(tag))) {
                    return true;
                }
            } else if (selector.equals(id)) {
                return true;
            }
        }
        return false;
    }

    static List<Box> boxes(ServerLevel level, ChunkAccess chunk, List<String> selectors, StartChunks chunks) {
        if (selectors.isEmpty() || chunk.getAllReferences().isEmpty()) {
            return List.of();
        }
        Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        List<Box> boxes = new ArrayList<>();
        for (Map.Entry<Structure, LongSet> reference : chunk.getAllReferences().entrySet()) {
            Structure structure = reference.getKey();
            if (!isProtected(registry, structure, selectors)) {
                continue;
            }
            for (long packed : reference.getValue()) {
                ChunkAccess origin = chunks.apply(ChunkPos.getX(packed), ChunkPos.getZ(packed));
                if (origin == null) {
                    throw new IllegalStateException("structure start chunk is not available");
                }
                StructureStart start = origin.getStartForStructure(structure);
                if (start == null || !start.isValid()) {
                    continue;
                }
                for (StructurePiece piece : start.getPieces()) {
                    BoundingBox box = piece.getBoundingBox();
                    Box converted = new Box(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
                    if (converted.intersectsChunk(chunk.getPos().x, chunk.getPos().z)) {
                        boxes.add(converted);
                    }
                }
            }
        }
        return boxes;
    }
}
