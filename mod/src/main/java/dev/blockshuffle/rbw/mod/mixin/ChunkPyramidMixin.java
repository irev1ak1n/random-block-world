package dev.blockshuffle.rbw.mod.mixin;

import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

import java.util.function.UnaryOperator;

/**
 * Vanilla lets INITIALIZE_LIGHT run while neighbouring chunks may still be
 * placing features into this one. Require them to be done, and keep structure
 * starts in reach for structure protection. Only the generation pyramid is
 * changed; loading saved chunks is untouched.
 */
@Mixin(ChunkPyramid.class)
public abstract class ChunkPyramidMixin {
    @ModifyArg(
            method = "<clinit>",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/status/ChunkPyramid$Builder;step(Lnet/minecraft/world/level/chunk/status/ChunkStatus;Ljava/util/function/UnaryOperator;)Lnet/minecraft/world/level/chunk/status/ChunkPyramid$Builder;",
                    ordinal = 0),
            slice = @Slice(from = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETSTATIC,
                    target = "Lnet/minecraft/world/level/chunk/status/ChunkStatus;INITIALIZE_LIGHT:Lnet/minecraft/world/level/chunk/status/ChunkStatus;",
                    ordinal = 0)),
            index = 1)
    private static UnaryOperator<ChunkStep.Builder> randomblockworld$orderAfterNeighbourFeatures(
            UnaryOperator<ChunkStep.Builder> original) {
        return builder -> original.apply(builder)
                .addRequirement(ChunkStatus.FEATURES, 1)
                .addRequirement(ChunkStatus.STRUCTURE_STARTS, 8);
    }
}
