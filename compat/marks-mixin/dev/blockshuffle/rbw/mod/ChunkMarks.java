package dev.blockshuffle.rbw.mod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;

// Fabric has no data attachments here, so this writes the same tag layout that newer versions read.
public final class ChunkMarks {
    private static final String ATTACHMENTS = "fabric:attachments";
    private static final String PROCESSED = RandomBlockWorld.MOD_ID + ":processed";

    private ChunkMarks() {
    }

    static void init() {
    }

    static String get(ChunkAccess chunk) {
        return holder(chunk).randomblockworld$mark();
    }

    static void set(ChunkAccess chunk, String fingerprint) {
        holder(chunk).randomblockworld$setMark(fingerprint);
    }

    public static void write(ChunkAccess chunk, CompoundTag tag) {
        String mark = get(chunk);
        if (mark != null) {
            CompoundTag attachments = tag.getCompound(ATTACHMENTS);
            attachments.putString(PROCESSED, mark);
            tag.put(ATTACHMENTS, attachments);
        }
    }

    public static void read(ChunkAccess chunk, CompoundTag tag) {
        CompoundTag attachments = tag.getCompound(ATTACHMENTS);
        if (attachments.contains(PROCESSED)) {
            set(chunk, attachments.getString(PROCESSED));
        }
    }

    private static MarkHolder holder(ChunkAccess chunk) {
        return (MarkHolder) (chunk instanceof ImposterProtoChunk imposter ? imposter.getWrapped() : chunk);
    }
}
