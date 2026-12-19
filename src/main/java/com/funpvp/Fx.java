package com.funpvp;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

/** Tiny helper to run silent server commands (sounds, summons, lightning...). */
public final class Fx {
    private Fx() {}

    public static void cmd(ServerWorld w, Vec3d pos, String command) {
        MinecraftServer s = w.getServer();
        ServerCommandSource src = s.getCommandSource().withWorld(w).withPosition(pos).withSilent();
        s.getCommandManager().executeWithPrefix(src, command);
    }

    public static void run(MinecraftServer s, String command) {
        s.getCommandManager().executeWithPrefix(s.getCommandSource().withSilent(), command);
    }
}
