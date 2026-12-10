package dev.blockshuffle.rbw.mod.mixin;

import dev.blockshuffle.rbw.mod.MarkHolder;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ChunkAccess.class)
public abstract class ChunkAccessMixin implements MarkHolder {
    @Unique
    private String randomblockworld$mark;

    @Override
    public String randomblockworld$mark() {
        return randomblockworld$mark;
    }

    @Override
    public void randomblockworld$setMark(String mark) {
        randomblockworld$mark = mark;
    }
}
