package dev.blockshuffle.rbw.core;

/** A solid cylinder whose outer shell may change while its core stays as generated. */
public record Pillar(int centerX, int centerZ, int radius, int topY) {
    public boolean intersectsChunk(int chunkX, int chunkZ) {
        return centerX + radius >= chunkX << 4 && centerX - radius <= (chunkX << 4) + 15
                && centerZ + radius >= chunkZ << 4 && centerZ - radius <= (chunkZ << 4) + 15;
    }

    /** True for blocks below the shell: the top layer and the rim are left out. */
    public boolean isCore(int x, int y, int z) {
        return y < topY - 1 && inDisk(x, z) && inDisk(x + 1, z) && inDisk(x - 1, z)
                && inDisk(x, z + 1) && inDisk(x, z - 1);
    }

    private boolean inDisk(int x, int z) {
        int dx = x - centerX;
        int dz = z - centerZ;
        return dx * dx + dz * dz <= radius * radius + 1;
    }
}
