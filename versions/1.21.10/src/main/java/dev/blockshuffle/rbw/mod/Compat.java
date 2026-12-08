package dev.blockshuffle.rbw.mod;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** The few places where Minecraft 1.21.10 differs from other supported versions. */
final class Compat {
    private Compat() {
    }

    static String dimensionId(ServerLevel level) {
        return level.dimension().location().toString();
    }

    static boolean hasPermission(CommandSourceStack source, int level) {
        return source.hasPermission(level);
    }

    static <T> AttachmentType<T> persistentAttachment(String namespace, String path, Codec<T> codec) {
        return AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath(namespace, path), codec);
    }
}
