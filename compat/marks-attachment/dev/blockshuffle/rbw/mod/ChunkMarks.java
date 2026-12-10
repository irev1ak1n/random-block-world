package dev.blockshuffle.rbw.mod;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.world.level.chunk.ChunkAccess;

// Remembers, with each saved chunk, the fingerprint of the rules that randomized it.
final class ChunkMarks {
    private static AttachmentType<String> processed;

    private ChunkMarks() {
    }

    static void init() {
        processed = AttachmentRegistry.createPersistent(Compat.id("processed"), Codec.STRING);
    }

    static String get(ChunkAccess chunk) {
        return ((AttachmentTarget) chunk).getAttached(processed);
    }

    static void set(ChunkAccess chunk, String fingerprint) {
        ((AttachmentTarget) chunk).setAttached(processed, fingerprint);
    }
}
