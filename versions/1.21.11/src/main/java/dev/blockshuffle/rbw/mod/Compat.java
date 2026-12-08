package dev.blockshuffle.rbw.mod;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

/** The few places where Minecraft 1.21.11 differs from other supported versions. */
final class Compat {
    private Compat() {
    }

    static String dimensionId(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    static boolean hasPermission(CommandSourceStack source, int level) {
        var check = switch (level) {
            case 3 -> Commands.LEVEL_ADMINS;
            case 4 -> Commands.LEVEL_OWNERS;
            default -> Commands.LEVEL_GAMEMASTERS;
        };
        return check.check(source.permissions());
    }

    static <T> AttachmentType<T> persistentAttachment(String namespace, String path, Codec<T> codec) {
        return AttachmentRegistry.createPersistent(Identifier.fromNamespaceAndPath(namespace, path), codec);
    }
}
