package dev.blockshuffle.rbw.mod.mixin;

import dev.blockshuffle.rbw.mod.MarkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
    @Inject(method = "<init>(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ProtoChunk;"
            + "Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;)V", at = @At("TAIL"))
    private void randomblockworld$keepMark(ServerLevel level, ProtoChunk proto, LevelChunk.PostLoadProcessor processor,
                                           CallbackInfo info) {
        ((MarkHolder) this).randomblockworld$setMark(((MarkHolder) proto).randomblockworld$mark());
    }
}
