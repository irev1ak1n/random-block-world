package dev.blockshuffle.rbw.core;

import java.util.Arrays;
import java.util.List;

/** Applies a {@link DimensionPlan} to one chunk in a single bottom-up pass. */
public final class ChunkRandomizer {
    private ChunkRandomizer() {
    }

    public record Result(int examined, int replaced, int keptByStructure, int budgetFallbacks) {
        public static final Result NONE = new Result(0, 0, 0, 0);
    }

    public static Result randomize(DimensionPlan plan, ChunkView chunk, List<Box> protectedBoxes) {
        if (plan.settings().intensity() <= 0) {
            return Result.NONE;
        }
        int baseX = chunk.chunkX() << 4;
        int baseZ = chunk.chunkZ() << 4;
        Box[] boxes = protectedBoxes.stream()
                .filter(box -> box.intersectsChunk(chunk.chunkX(), chunk.chunkZ()))
                .toArray(Box[]::new);
        int budget = plan.settings().maxExpensivePerChunk();
        boolean replacesAir = !plan.settings().keptTraits().contains(Trait.AIR);
        // Plants must not outlive replaced soil, so the layer below is remembered.
        boolean[] replacedBelow = new boolean[256];

        int examined = 0;
        int replaced = 0;
        int keptByStructure = 0;
        int fallbacks = 0;
        int expensiveUsed = 0;

        for (int y = chunk.minY(); y < chunk.maxY(); y++) {
            if ((y & 15) == 0 && !replacesAir && chunk.isSectionEmpty(y)) {
                Arrays.fill(replacedBelow, false);
                y += 15;
                continue;
            }
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int column = z << 4 | x;
                    boolean supportReplaced = replacedBelow[column];
                    replacedBelow[column] = false;

                    int original = chunk.get(x, y, z);
                    if (!plan.isReplaceable(original)) {
                        continue;
                    }
                    examined++;
                    int worldX = baseX + x;
                    int worldZ = baseZ + z;
                    if (isInside(boxes, worldX, y, worldZ)) {
                        keptByStructure++;
                        continue;
                    }
                    if (!(supportReplaced && plan.isSupportDependent(original))) {
                        // Both halves of a tall block share one roll, or it could be split.
                        int rollY = chunk.isUpperHalf(x, y, z) ? y - 1 : y;
                        if (!plan.selects(worldX, rollY, worldZ)) {
                            continue;
                        }
                    }
                    int choice = plan.choose(original, worldX, y, worldZ);
                    if (budget >= 0 && plan.isExpensive(choice)) {
                        if (expensiveUsed < budget) {
                            expensiveUsed++;
                        } else {
                            fallbacks++;
                            choice = plan.chooseInert(original, worldX, y, worldZ);
                            if (choice < 0) {
                                continue;
                            }
                        }
                    }
                    replacedBelow[column] = true;
                    if (choice != original) {
                        chunk.set(x, y, z, choice, plan.variantHash(worldX, y, worldZ));
                        replaced++;
                    }
                }
            }
        }
        return new Result(examined, replaced, keptByStructure, fallbacks);
    }

    private static boolean isInside(Box[] boxes, int x, int y, int z) {
        for (Box box : boxes) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }
}
