package dev.blockshuffle.rbw.mod;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.Permissions;

final class Compat {
    private Compat() {
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(RandomBlockWorld.MOD_ID, path);
    }

    static String dimensionId(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    static boolean hasPermission(CommandSourceStack source, int level) {
        var permission = switch (level) {
            case 3 -> Permissions.COMMANDS_ADMIN;
            case 4 -> Permissions.COMMANDS_OWNER;
            default -> Permissions.COMMANDS_GAMEMASTER;
        };
        return source.permissions().hasPermission(permission);
    }
}
