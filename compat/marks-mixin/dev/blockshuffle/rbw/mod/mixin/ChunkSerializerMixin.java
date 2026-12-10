package dev.blockshuffle.rbw.mod.mixin;

import dev.blockshuffle.rbw.mod.ChunkMarks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkSerializer.class)
public abstract class ChunkSerializerMixin {
    @Inject(method = "write", at = @At("RETURN"))
    private static void randomblockworld$writeMark(ServerLevel level, ChunkAccess chunk,
                                                   CallbackInfoReturnable<CompoundTag> info) {
        ChunkMarks.write(chunk, info.getReturnValue());
    }

    @Inject(method = "read", at = @At("RETURN"))
    private static void randomblockworld$readMark(ServerLevel level, PoiManager poi, ChunkPos pos, CompoundTag tag,
                                                  CallbackInfoReturnable<ProtoChunk> info) {
        ChunkMarks.read(info.getReturnValue(), tag);
    }
}
