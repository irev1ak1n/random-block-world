package dev.blockshuffle.rbw.core;

/** Local x and z are 0..15; y is a world coordinate. */
public interface ChunkView {
    int chunkX();

    int chunkZ();

    int minY();

    /** Exclusive. */
    int maxY();

    boolean isSectionEmpty(int sectionBottomY);

    /** Returns a catalog index. */
    int get(int localX, int y, int localZ);

    boolean isUpperHalf(int localX, int y, int localZ);

    /** Whether the block just read has fluid in it, like a waterlogged slab. */
    default boolean holdsFluid(int localX, int y, int localZ) {
        return false;
    }

    void set(int localX, int y, int localZ, int block, long variantHash);
}
