package dev.blockshuffle.rbw.core;

/** Inclusive block bounding box in world coordinates. */
public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean intersectsChunk(int chunkX, int chunkZ) {
        int x = chunkX << 4;
        int z = chunkZ << 4;
        return maxX >= x && minX <= x + 15 && maxZ >= z && minZ <= z + 15;
    }
}
