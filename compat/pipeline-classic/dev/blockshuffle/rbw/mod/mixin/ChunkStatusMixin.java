package dev.blockshuffle.rbw.mod.mixin;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.datafixers.util.Either;
import dev.blockshuffle.rbw.mod.ChunkProcessor;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/** Makes lighting wait for neighbour features, as the pyramid hook does from 1.21. */
@Mixin(ChunkStatus.class)
public abstract class ChunkStatusMixin {
    @ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/google/common/collect/ImmutableList;of(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;[Ljava/lang/Object;)Lcom/google/common/collect/ImmutableList;"))
    private static ImmutableList<ChunkStatus> randomblockworld$addFeatureRing(ImmutableList<ChunkStatus> byDistance) {
        // Ticket levels derive from this table too, so neighbours are allowed to reach features.
        List<ChunkStatus> extended = new ArrayList<>(byDistance);
        extended.add(2, ChunkStatus.FEATURES);
        return ImmutableList.copyOf(extended);
    }

    @ModifyReturnValue(method = "getRange", at = @At("RETURN"))
    private int randomblockworld$keepStructureStartsInReach(int range) {
        return (Object) this == ChunkStatus.INITIALIZE_LIGHT ? ChunkStatus.MAX_STRUCTURE_DISTANCE : range;
    }

    @Inject(method = "generate", at = @At("HEAD"))
    private void randomblockworld$randomize(Executor executor, ServerLevel level, ChunkGenerator generator,
                                            StructureTemplateManager templates, ThreadedLevelLightEngine light,
                                            Function<?, ?> toFull, List<ChunkAccess> chunks,
                                            CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> info) {
        if ((Object) this != ChunkStatus.INITIALIZE_LIGHT) {
            return;
        }
        // The neighbour list is a square stored row by row around the chunk being generated.
        int width = (int) Math.round(Math.sqrt(chunks.size()));
        int radius = width / 2;
        ChunkAccess chunk = chunks.get(chunks.size() / 2);
        ChunkAccess first = chunks.get(0);
        ChunkProcessor.process(level, (x, z) -> {
            int column = x - first.getPos().x;
            int row = z - first.getPos().z;
            boolean inside = column >= 0 && row >= 0 && column <= 2 * radius && row <= 2 * radius;
            return inside ? chunks.get(row * width + column) : null;
        }, chunk);
    }
}
