package dev.blockshuffle.rbw.mod;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

final class Compat {
    private Compat() {
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(RandomBlockWorld.MOD_ID, path);
    }

    static String dimensionId(ServerLevel level) {
        return level.dimension().location().toString();
    }

    static Predicate<CommandSourceStack> requires(IntSupplier level) {
        return source -> source.hasPermission(level.getAsInt());
    }
}
