package dev.blockshuffle.rbw.mod;

import dev.blockshuffle.rbw.core.ChunkView;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;

/**
 * Direct section access to one proto chunk. Writes bypass neighbour updates,
 * block callbacks, physics and fluid ticks. Used by a single thread.
 */
final class McChunkView implements ChunkView, AutoCloseable {
    private final ProtoChunk chunk;
    private final BlockCatalog catalog;
    private final boolean randomizeOrientation;
    private final LevelChunkSection[] sections;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    private Block lastBlock;
    private int lastId;
    private BlockState lastState;

    McChunkView(ProtoChunk chunk, BlockCatalog catalog, boolean randomizeOrientation) {
        this.chunk = chunk;
        this.catalog = catalog;
        this.randomizeOrientation = randomizeOrientation;
        this.sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            section.acquire();
        }
    }

    @Override
    public void close() {
        for (LevelChunkSection section : sections) {
            section.release();
        }
    }

    private LevelChunkSection section(int y) {
        return sections[SectionPos.blockToSectionCoord(y) - chunk.getMinSectionY()];
    }

    @Override
    public int chunkX() {
        return chunk.getPos().x;
    }

    @Override
    public int chunkZ() {
        return chunk.getPos().z;
    }

    @Override
    public int minY() {
        return chunk.getMinY();
    }

    @Override
    public int maxY() {
        return chunk.getMinY() + chunk.getHeight();
    }

    @Override
    public boolean isSectionEmpty(int sectionBottomY) {
        return section(sectionBottomY).hasOnlyAir();
    }

    @Override
    public int get(int localX, int y, int localZ) {
        lastState = section(y).getBlockState(localX, y & 15, localZ);
        Block block = lastState.getBlock();
        if (block != lastBlock) {
            lastBlock = block;
            lastId = BuiltInRegistries.BLOCK.getId(block);
        }
        return lastId;
    }

    @Override
    public boolean isUpperHalf(int localX, int y, int localZ) {
        // The randomizer asks only about the position it has just read.
        return catalog.isUpperHalf(lastId, lastState);
    }

    @Override
    public void set(int localX, int y, int localZ, int block, long variantHash) {
        BlockState state = catalog.stateFor(block, randomizeOrientation, variantHash);
        BlockState previous = section(y).setBlockState(localX, y & 15, localZ, state, false);

        ShortList[] postProcessing = chunk.getPostProcessing();
        ShortList pending = postProcessing[SectionPos.blockToSectionCoord(y) - chunk.getMinSectionY()];
        boolean hasPending = pending != null && !pending.isEmpty();
        if (!hasPending && !previous.hasBlockEntity() && !state.hasBlockEntity()) {
            return;
        }
        cursor.set((chunk.getPos().x << 4) + localX, y, (chunk.getPos().z << 4) + localZ);
        if (hasPending) {
            // A queued shape update must not run against the new block.
            short packed = ProtoChunk.packOffsetCoordinates(cursor);
            while (pending.rem(packed)) {
                // remove every occurrence
            }
        }
        if (previous.hasBlockEntity()) {
            chunk.removeBlockEntity(cursor);
        }
        if (state.hasBlockEntity() && state.getBlock() instanceof EntityBlock entityBlock) {
            BlockEntity entity = entityBlock.newBlockEntity(cursor.immutable(), state);
            if (entity != null) {
                chunk.setBlockEntity(entity);
            }
        }
    }

    ChunkAccess chunk() {
        return chunk;
    }
}
