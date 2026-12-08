package dev.blockshuffle.rbw.core;

/** The part of a chunk the randomizer needs. Local x and z are 0..15; y is a world coordinate. */
public interface ChunkView {
    int chunkX();

    int chunkZ();

    int minY();

    /** Exclusive. */
    int maxY();

    /** True if the 16-block-tall section starting at {@code sectionBottomY} contains only air. */
    boolean isSectionEmpty(int sectionBottomY);

    /** Catalog index of the block at the position. */
    int get(int localX, int y, int localZ);

    /** True for the upper half of a two-block-tall block such as a door or tall flower. */
    boolean isUpperHalf(int localX, int y, int localZ);

    void set(int localX, int y, int localZ, int block, long variantHash);
}
