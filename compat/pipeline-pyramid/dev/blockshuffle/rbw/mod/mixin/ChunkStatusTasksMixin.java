package dev.blockshuffle.rbw.mod.mixin;

import dev.blockshuffle.rbw.mod.ChunkProcessor;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

@Mixin(ChunkStatusTasks.class)
public abstract class ChunkStatusTasksMixin {
    @Inject(method = "initializeLight", at = @At("HEAD"))
    private static void randomblockworld$randomize(WorldGenContext context, ChunkStep step,
                                                   StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                   CallbackInfoReturnable<CompletableFuture<ChunkAccess>> info) {
        // The loading pyramid runs this same task for saved chunks.
        if (step == ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.INITIALIZE_LIGHT)) {
            ChunkProcessor.process(context.level(), (x, z) -> cache.contains(x, z)
                    ? cache.get(x, z).getChunkIfPresentUnchecked(ChunkStatus.STRUCTURE_STARTS)
                    : null, chunk);
        }
    }
}
