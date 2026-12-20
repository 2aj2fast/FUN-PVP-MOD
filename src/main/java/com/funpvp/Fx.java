package com.funpvp;

import net.minecraft.entity.Entity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.Locale;

/** Silent server commands (sounds, summons, titles, teleports) + small particle helpers. */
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

    public static void sound(ServerWorld w, Vec3d pos, String id, float vol, float pitch) {
        cmd(w, pos, String.format(Locale.ROOT, "playsound %s hostile @a[distance=..64] ~ ~ ~ %.2f %.2f", id, vol, pitch));
    }

    public static void title(ServerWorld w, Vec3d pos, double radius, String text, String color) {
        cmd(w, pos, String.format(Locale.ROOT,
                "title @a[distance=..%d] title {\"text\":\"%s\",\"color\":\"%s\",\"bold\":true}", (int) radius, text, color));
    }

    public static void title(ServerWorld w, Vec3d pos, double radius, String text, String sub, String color) {
        cmd(w, pos, String.format(Locale.ROOT,
                "title @a[distance=..%d] subtitle {\"text\":\"%s\",\"color\":\"%s\"}", (int) radius, sub, color));
        title(w, pos, radius, text, color);
    }

    public static void tp(ServerWorld w, Entity e, Vec3d pos) {
        cmd(w, e.getPos(), String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f", e.getUuidAsString(), pos.x, pos.y, pos.z));
    }

    public static ParticleEffect dust(float r, float g, float b, float size) {
        return new DustParticleEffect(new Vector3f(r, g, b), size);
    }

    public static void ring(ServerWorld w, ParticleEffect fx, Vec3d c, double radius, int n) {
        for (int i = 0; i < n; i++) {
            double a = i * (Math.PI * 2.0 / n);
            w.spawnParticles(fx, c.x + Math.cos(a) * radius, c.y, c.z + Math.sin(a) * radius, 1, 0, 0.02, 0, 0.02);
        }
    }
}
