package dev.blockshuffle.rbw.mod;

import com.mojang.serialization.MapCodec;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

final class Compat {
    private Compat() {
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(RandomBlockWorld.MOD_ID, path);
    }

    static String dimensionId(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    static Predicate<CommandSourceStack> requires(IntSupplier level) {
        // 26.4 rejects plain predicates, so the check has to be a vanilla permission object.
        return Commands.hasPermission(new PermissionCheck() {
            @Override
            public boolean check(PermissionSet permissions) {
                return permissions.hasPermission(switch (level.getAsInt()) {
                    case 3 -> Permissions.COMMANDS_ADMIN;
                    case 4 -> Permissions.COMMANDS_OWNER;
                    default -> Permissions.COMMANDS_GAMEMASTER;
                });
            }

            @Override
            public MapCodec<? extends PermissionCheck> codec() {
                return MapCodec.unit(this);
            }
        });
    }
}
