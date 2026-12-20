package com.funpvp;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Random;

/** Anime and video game powers. */
public final class AnimePowers {
    private AnimePowers() {}

    private static final Random RNG = Combat.RNG;

    private static final ParticleEffect BLUE = Fx.dust(0.2F, 0.5F, 1.0F, 1.6F);
    private static final ParticleEffect RED = Fx.dust(1.0F, 0.1F, 0.1F, 1.6F);
    private static final ParticleEffect PURPLE = Fx.dust(0.7F, 0.2F, 1.0F, 3.2F);
    private static final ParticleEffect PURPLE_GLOW = Fx.dust(0.45F, 0.1F, 0.85F, 2.2F);
    private static final ParticleEffect DARK = Fx.dust(0.08F, 0.0F, 0.12F, 2.0F);
    private static final ParticleEffect GOLD = Fx.dust(1.0F, 0.85F, 0.1F, 1.5F);
    private static final ParticleEffect CYAN = Fx.dust(0.3F, 0.9F, 1.0F, 2.0F);
    private static final ParticleEffect ORANGE = Fx.dust(1.0F, 0.5F, 0.05F, 1.8F);
    private static final ParticleEffect SKIN = Fx.dust(0.95F, 0.75F, 0.6F, 1.2F);
    private static final ParticleEffect YELLOW_BOLT = Fx.dust(1.0F, 1.0F, 0.3F, 1.2F);

    private static boolean rdy(ServerPlayerEntity p, Ability a, int cd, int now) {
        return Combat.ready(p, a, cd, now);
    }

    static void use(ServerPlayerEntity p, Ability a, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d eye = p.getEyePos();

        switch (a) {
            case PURPLE -> {
                if (!rdy(p, a, 600, now)) return;
                purple(p, w, s);
            }

            case BLUE -> { // Lapse: Blue - a singularity at the crosshair
                if (!rdy(p, a, 160, now)) return;
                Vec3d c = Combat.trace(p, w, 40.0).end();
                Fx.sound(w, c, "minecraft:block.beacon.power_select", 1.5F, 1.4F);
                Combat.repeat(s, 2, 25, i -> {
                    int t = s.getTicks();
                    for (int k = 0; k < 10; k++) {
                        Vec3d d = MorePowers.randomDir().multiply(3.0);
                        w.spawnParticles(BLUE, c.x + d.x, c.y + d.y, c.z + d.z, 1, 0, 0, 0, 0);
                    }
                    w.spawnParticles(BLUE, c.x, c.y, c.z, 6, 0.3, 0.3, 0.3, 0);
                    for (LivingEntity le : Combat.livingIn(w, p, new Box(c, c).expand(14.0))) {
                        Vec3d to = c.subtract(le.getPos().add(0, le.getHeight() * 0.5, 0));
                        double dist = to.length();
                        if (dist < 0.5) {
                            if (i % 2 == 0) Combat.hurt(p, w, le, 3.0F, t);
                            continue;
                        }
                        Combat.launch(le, to.normalize().multiply(Math.min(1.4, 0.4 + 6.0 / (dist + 2.0))));
                    }
                });
                Combat.schedule(s, 52, () -> {
                    w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 1, 0, 0, 0, 0);
                    Combat.blastAt(p, w, c, 5.0, 10.0F, 1.6, s.getTicks());
                });
            }

            case RED -> { // Reversal: Red - repulsion blast at the crosshair
                if (!rdy(p, a, 140, now)) return;
                Vec3d c = Combat.trace(p, w, 50.0).end();
                Combat.repeat(s, 2, 6, i -> w.spawnParticles(RED, c.x, c.y, c.z, 12, 0.5 - i * 0.07, 0.5 - i * 0.07, 0.5 - i * 0.07, 0));
                Combat.schedule(s, 12, () -> {
                    w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 2, 0.6, 0.6, 0.6, 0);
                    w.spawnParticles(RED, c.x, c.y, c.z, 80, 2.0, 2.0, 2.0, 0.3);
                    Fx.sound(w, c, "minecraft:entity.generic.explode", 1.5F, 0.8F);
                    Combat.blastAt(p, w, c, 8.0, 22.0F, 3.6, s.getTicks());
                });
            }

            case INFINITY -> { // Limitless: nothing can touch you for 8 seconds, and everything is pushed away
                if (!rdy(p, a, 500, now)) return;
                Combat.invuln(p.getUuid(), now + 160);
                Combat.repeat(s, 2, 80, i -> {
                    if (!p.isAlive()) return;
                    Fx.ring(w, ParticleTypes.END_ROD, p.getPos().add(0, 0.2 + (i % 10) * 0.2, 0), 1.6, 12);
                    for (LivingEntity le : Combat.nearby(w, p, 3.0)) {
                        Vec3d away = le.getPos().subtract(p.getPos());
                        away = new Vec3d(away.x, 0, away.z);
                        if (away.lengthSquared() < 1.0E-4) away = new Vec3d(0, 0, 1);
                        Combat.launch(le, away.normalize().multiply(0.6).add(0, 0.15, 0));
                    }
                });
                Fx.sound(w, p.getPos(), "minecraft:block.beacon.activate", 1.0F, 2.0F);
            }

            case DOMAIN -> {
                if (!rdy(p, a, 1200, now)) return;
                domain(p, w, s);
            }

            case DISMANTLE -> { // Sukuna's invisible slashes
                if (!rdy(p, a, 50, now)) return;
                for (int i = 0; i < 8; i++) {
                    Vec3d off = new Vec3d((RNG.nextDouble() - 0.5) * 6, (RNG.nextDouble() - 0.5) * 3, (RNG.nextDouble() - 0.5) * 6);
                    Vec3d a1 = eye.add(look.multiply(3)).add(off);
                    Vec3d a2 = eye.add(look.multiply(16)).add(off.multiply(1.6));
                    Combat.line(w, RED, a1, a2, 0.4);
                    w.spawnParticles(ParticleTypes.SWEEP_ATTACK, a2.x, a2.y, a2.z, 2, 0.5, 0.5, 0.5, 0);
                }
                for (LivingEntity le : Combat.cone(p, w, 16.0, 0.8)) {
                    Combat.hurt(p, w, le, 9.0F, now);
                    w.spawnParticles(ParticleTypes.SWEEP_ATTACK, le.getX(), le.getY() + 1, le.getZ(), 4, 0.5, 0.6, 0.5, 0);
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.sweep", 1.5F, 0.6F);
            }

            case KAMEHAMEHA -> {
                if (!rdy(p, a, 300, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:block.beacon.power_select", 1.5F, 0.8F);
                Combat.repeat(s, 2, 13, i -> {
                    if (!p.isAlive()) return;
                    Vec3d l = p.getRotationVec(1.0F);
                    Vec3d hand = p.getEyePos().add(l.multiply(1.3)).add(0, -0.4, 0);
                    w.spawnParticles(Fx.dust(0.3F, 0.7F, 1.0F, 0.7F + i * 0.15F), hand.x, hand.y, hand.z, 8, 0.1, 0.1, 0.1, 0);
                });
                Combat.schedule(s, 30, () -> {
                    if (!p.isAlive()) return;
                    Vec3d l = p.getRotationVec(1.0F);
                    Vec3d start = p.getEyePos().add(l.multiply(1.3)).add(0, -0.4, 0);
                    Vec3d end = Combat.trace(p, w, 60.0).end();
                    Fx.sound(w, start, "minecraft:entity.warden.sonic_boom", 2.0F, 0.6F);
                    Combat.repeat(s, 1, 8, i -> Combat.line(w, CYAN, start, end, 0.45));
                    Combat.wave(p, w, start, l, 3.0, 22, 2.4, 34.0F, 3.2, BLUE, CYAN, false, 0, null);
                });
            }

            case SSJ -> {
                if (!rdy(p, a, 1200, now)) return;
                Combat.eff(p, StatusEffects.STRENGTH, 600, 3);
                Combat.eff(p, StatusEffects.SPEED, 600, 3);
                Combat.eff(p, StatusEffects.RESISTANCE, 600, 1);
                Combat.eff(p, StatusEffects.JUMP_BOOST, 600, 1);
                Combat.aura(p, 600, 2, GOLD, ParticleTypes.ELECTRIC_SPARK);
                w.spawnParticles(ParticleTypes.FLASH, p.getX(), p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
                Fx.sound(w, p.getPos(), "minecraft:entity.lightning_bolt.thunder", 0.8F, 1.4F);
            }

            case KAIOKEN -> {
                if (!rdy(p, a, 600, now)) return;
                Combat.eff(p, StatusEffects.STRENGTH, 200, 5);
                Combat.eff(p, StatusEffects.SPEED, 200, 5);
                Combat.aura(p, 200, 2, RED, ParticleTypes.FLAME);
                Combat.repeat(s, 10, 20, i -> {
                    if (p.isAlive() && p.getHealth() > 4.0F) p.setHealth(p.getHealth() - 1.0F);
                });
                Fx.sound(w, p.getPos(), "minecraft:entity.blaze.shoot", 1.0F, 0.5F);
            }

            case RASENGAN -> {
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 6.0, 0.5), p);
                if (t == null || !rdy(p, a, 80, now)) return;
                Combat.repeat(s, 1, 8, i -> {
                    Vec3d l = p.getRotationVec(1.0F);
                    Vec3d hand = p.getEyePos().add(l.multiply(1.2)).add(0, -0.4, 0);
                    w.spawnParticles(Fx.dust(0.4F, 0.7F, 1.0F, 1.4F), hand.x, hand.y, hand.z, 10, 0.15, 0.15, 0.15, 0.05);
                    w.spawnParticles(ParticleTypes.CLOUD, hand.x, hand.y, hand.z, 4, 0.2, 0.2, 0.2, 0.1);
                });
                Combat.schedule(s, 9, () -> {
                    if (!t.isAlive()) return;
                    Vec3d l = p.getRotationVec(1.0F);
                    Combat.hurt(p, w, t, 18.0F, s.getTicks());
                    Combat.launch(t, new Vec3d(l.x * 4.2, 0.9, l.z * 4.2));
                    w.spawnParticles(ParticleTypes.EXPLOSION, t.getX(), t.getY() + 1, t.getZ(), 3, 0.3, 0.3, 0.3, 0);
                    Fx.sound(w, t.getPos(), "minecraft:entity.generic.explode", 1.0F, 1.2F);
                });
            }

            case CHIDORI -> {
                if (!rdy(p, a, 100, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.parrot.imitate.vex", 1.5F, 1.8F);
                Combat.dashStrike(p, w, 14.0, 15.0F, 2.0, YELLOW_BOLT, now);
                w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(), 60, 0.8, 0.8, 0.8, 0.4);
            }

            case AMATERASU -> {
                LivingEntity t = Combat.trace(p, w, 50.0).entity();
                if (t == null || !rdy(p, a, 300, now)) return;
                Fx.sound(w, t.getPos(), "minecraft:item.firecharge.use", 1.5F, 0.5F);
                Combat.repeat(s, 5, 24, i -> {
                    if (!t.isAlive()) return;
                    t.setOnFireFor(2);
                    w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, t.getX(), t.getY() + 1, t.getZ(), 14, 0.4, 0.8, 0.4, 0.03);
                    w.spawnParticles(Fx.dust(0.02F, 0.0F, 0.05F, 1.6F), t.getX(), t.getY() + 1, t.getZ(), 10, 0.4, 0.8, 0.4, 0);
                    Combat.hurt(p, w, t, 1.6F, s.getTicks());
                });
            }

            case SHINRA -> { // Almighty Push
                if (!rdy(p, a, 160, now)) return;
                Fx.ring(w, ParticleTypes.CLOUD, p.getPos().add(0, 0.4, 0), 3, 30);
                Fx.ring(w, ParticleTypes.CLOUD, p.getPos().add(0, 0.4, 0), 7, 50);
                Fx.ring(w, ParticleTypes.CLOUD, p.getPos().add(0, 0.4, 0), 12, 70);
                w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 1, p.getZ(), 3, 2.0, 0.5, 2.0, 0);
                Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 2.0F, 0.4F);
                Combat.blastAt(p, w, p.getPos(), 16.0, 8.0F, 4.6, now);
            }

            case PISTOL -> { // Gomu Gomu no Pistol
                if (!rdy(p, a, 20, now)) return;
                Combat.Trace t = Combat.trace(p, w, 14.0);
                Vec3d hand = eye.add(look.multiply(0.8)).add(0, -0.3, 0);
                Combat.line(w, SKIN, hand, t.end(), 0.22);
                w.spawnParticles(ParticleTypes.CRIT, t.end().x, t.end().y, t.end().z, 14, 0.3, 0.3, 0.3, 0.3);
                Fx.sound(w, t.end(), "minecraft:entity.player.attack.knockback", 1.2F, 0.7F);
                if (t.entity() != null) {
                    Combat.hurt(p, w, t.entity(), 13.0F, now);
                    Combat.launch(t.entity(), new Vec3d(look.x * 3.4, 0.5, look.z * 3.4));
                }
            }

            case GATLING -> {
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 8.0, 0.6), p);
                if (t == null || !rdy(p, a, 120, now)) return;
                Combat.combo(p, w, t, 16, 1, 2.2F, ParticleTypes.CRIT, () -> {
                    if (!t.isAlive()) return;
                    Combat.launch(t, new Vec3d(look.x * 3.0, 0.6, look.z * 3.0));
                    w.spawnParticles(ParticleTypes.EXPLOSION, t.getX(), t.getY() + 1, t.getZ(), 2, 0.3, 0.3, 0.3, 0);
                });
            }

            case FIREFIST -> { // Ace's Hiken
                if (!rdy(p, a, 100, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.blaze.shoot", 1.5F, 0.6F);
                Combat.wave(p, w, eye.add(look.multiply(1.5)), look, 1.4, 22, 2.5, 18.0F, 2.8,
                        ParticleTypes.FLAME, ORANGE, false, 0, le -> le.setOnFireFor(8));
            }

            case SMASH -> { // All Might's Detroit Smash
                if (!rdy(p, a, 120, now)) return;
                for (LivingEntity le : Combat.cone(p, w, 22.0, 0.65)) {
                    Combat.hurt(p, w, le, 22.0F, now);
                    Combat.launch(le, new Vec3d(look.x * 4.2, 0.9, look.z * 4.2));
                }
                for (int i = 0; i < 36; i++) {
                    Vec3d q = eye.add(look.multiply(1.0 + i * 0.6));
                    w.spawnParticles(ParticleTypes.CLOUD, q.x, q.y, q.z, 4, 0.3 + i * 0.05, 0.3 + i * 0.05, 0.3 + i * 0.05, 0.1);
                    if (i % 6 == 0) w.spawnParticles(ParticleTypes.EXPLOSION, q.x, q.y, q.z, 1, 0.3, 0.3, 0.3, 0);
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 2.0F, 0.5F);
                Fx.sound(w, p.getPos(), "minecraft:entity.warden.sonic_boom", 2.0F, 0.5F);
            }

            case BAKUGO -> { // Howitzer Impact
                if (!rdy(p, a, 100, now)) return;
                Vec3d c = eye.add(look.multiply(2.6));
                w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 2, 0.5, 0.5, 0.5, 0);
                w.spawnParticles(ParticleTypes.FLAME, c.x, c.y, c.z, 60, 1.0, 1.0, 1.0, 0.2);
                Fx.sound(w, c, "minecraft:entity.generic.explode", 2.0F, 0.9F);
                Combat.blastAt(p, w, c, 6.0, 18.0F, 3.0, now);
                Combat.launch(p, look.multiply(-1.3).add(0, 0.4, 0));
            }

            case GODSPEED -> { // Zenitsu
                if (!rdy(p, a, 60, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.lightning_bolt.impact", 1.2F, 1.8F);
                Combat.dashStrike(p, w, 24.0, 13.0F, 2.2, YELLOW_BOLT, now);
                w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(), 50, 0.6, 0.8, 0.6, 0.4);
            }

            case TITAN -> { // Eren
                if (!rdy(p, a, 1200, now)) return;
                MorePowers.setScale(p, 4.0);
                Combat.eff(p, StatusEffects.STRENGTH, 600, 3);
                Combat.eff(p, StatusEffects.RESISTANCE, 600, 2);
                Combat.aura(p, 600, 5, ParticleTypes.CLOUD, ParticleTypes.POOF);
                w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 1, p.getZ(), 2, 1.0, 1.0, 1.0, 0);
                Fx.sound(w, p.getPos(), "minecraft:entity.lightning_bolt.thunder", 1.0F, 0.8F);
                Combat.schedule(s, 600, () -> MorePowers.setScale(p, 1.0));
            }

            case HADOUKEN -> {
                if (!rdy(p, a, 50, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.blaze.shoot", 1.5F, 0.7F);
                Combat.wave(p, w, eye.add(look.multiply(1.5)).add(0, -0.4, 0), look, 1.1, 28, 1.4, 14.0F, 2.2,
                        Fx.dust(0.3F, 0.6F, 1.0F, 2.0F), ParticleTypes.SOUL_FIRE_FLAME, false, 0, null);
            }

            case SHORYUKEN -> {
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 4.5, 0.4), p);
                if (!rdy(p, a, 60, now)) return;
                Combat.launch(p, new Vec3d(look.x * 0.4, 1.2, look.z * 0.4));
                Combat.repeat(s, 1, 10, i -> w.spawnParticles(ParticleTypes.FLAME, p.getX(), p.getY(), p.getZ(), 8, 0.3, 0.2, 0.3, 0.05));
                Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.strong", 1.5F, 0.6F);
                if (t != null) {
                    Combat.hurt(p, w, t, 14.0F, now);
                    Combat.launch(t, new Vec3d(0, 1.5, 0));
                    t.setOnFireFor(4);
                    Combat.schedule(s, 6, () -> {
                        if (t.isAlive()) Combat.hurt(p, w, t, 6.0F, s.getTicks());
                    });
                }
            }

            case RAGINGDEMON -> { // Akuma's Shun Goku Satsu
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 5.0, 0.3), p);
                if (t == null || !rdy(p, a, 400, now)) return;
                Fx.title(w, p.getPos(), 40, "SHUN GOKU SATSU", "dark_red");
                for (LivingEntity le : Combat.nearby(w, p, 30.0)) {
                    if (le != p) Combat.effVis(le, StatusEffects.BLINDNESS, 50, 0);
                }
                Combat.effVis(t, StatusEffects.SLOWNESS, 80, 9);
                Fx.sound(w, p.getPos(), "minecraft:entity.wither.spawn", 1.0F, 1.4F);
                Combat.combo(p, w, t, 8, 3, 3.5F, RED, () -> {
                    w.spawnParticles(ParticleTypes.FLASH, t.getX(), t.getY() + 1, t.getZ(), 1, 0, 0, 0, 0);
                    Fx.sound(w, t.getPos(), "minecraft:entity.generic.explode", 2.0F, 0.5F);
                    if (t.isAlive()) Combat.kill(p, w, t, s.getTicks());
                });
            }

            case FATALITY -> { // Mortal Kombat
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 8.0, 0.4), p);
                if (t == null) return;
                if (t.getHealth() > Math.max(8.0F, t.getMaxHealth() * 0.4F)) {
                    Combat.msg(p, "Weaken them first...");
                    return;
                }
                if (!rdy(p, a, 100, now)) return;
                Fx.title(w, t.getPos(), 48, "FATALITY", "dark_red");
                Combat.effVis(t, StatusEffects.SLOWNESS, 60, 9);
                Fx.sound(w, t.getPos(), "minecraft:entity.wither.spawn", 1.0F, 0.5F);
                int variant = RNG.nextInt(3);
                Combat.markSuperFor(t, now, 100);
                Combat.schedule(s, 14, () -> {
                    if (!t.isAlive()) return;
                    Blood.fatalityExtras(w, t, variant);
                    Combat.kill(p, w, t, s.getTicks());
                });
            }

            default -> { }
        }
    }

    // ------------------------------------------------------------ the big ones

    private static void purple(ServerPlayerEntity p, ServerWorld w, MinecraftServer s) {
        Fx.sound(w, p.getPos(), "minecraft:block.beacon.activate", 1.5F, 0.5F);
        Combat.repeat(s, 2, 17, i -> { // ~34 ticks of Blue and Red spiralling together
            if (!p.isAlive()) return;
            Vec3d look = p.getRotationVec(1.0F);
            Vec3d c = p.getEyePos().add(look.multiply(2.4));
            double r = 1.6 * (1.0 - i / 17.0) + 0.1;
            double ang = i * 0.7;
            Vec3d side = look.crossProduct(new Vec3d(0, 1, 0));
            if (side.lengthSquared() < 1.0E-4) side = new Vec3d(1, 0, 0);
            side = side.normalize();
            Vec3d up = side.crossProduct(look).normalize();
            Vec3d off = side.multiply(Math.cos(ang) * r).add(up.multiply(Math.sin(ang) * r));
            Vec3d bp = c.add(off);
            Vec3d rp = c.subtract(off);
            w.spawnParticles(BLUE, bp.x, bp.y, bp.z, 6, 0.1, 0.1, 0.1, 0);
            w.spawnParticles(RED, rp.x, rp.y, rp.z, 6, 0.1, 0.1, 0.1, 0);
            if (i >= 13) w.spawnParticles(PURPLE, c.x, c.y, c.z, 10, 0.25, 0.25, 0.25, 0);
        });
        Combat.schedule(s, 38, () -> {
            if (!p.isAlive()) return;
            Vec3d look = p.getRotationVec(1.0F);
            Vec3d start = p.getEyePos().add(look.multiply(2.4));
            Fx.sound(w, start, "minecraft:entity.warden.sonic_boom", 2.0F, 0.5F);
            Fx.sound(w, start, "minecraft:entity.generic.explode", 2.0F, 0.4F);
            w.spawnParticles(ParticleTypes.FLASH, start.x, start.y, start.z, 1, 0, 0, 0, 0);
            Combat.wave(p, w, start, look, 1.5, 40, 3.2, 60.0F, 3.0, PURPLE, PURPLE_GLOW, true, 3, null);
        });
    }

    private static void domain(ServerPlayerEntity p, ServerWorld w, MinecraftServer s) {
        final Vec3d c = p.getPos();
        final double R = 14.0;
        Fx.title(w, c, 40, "Domain Expansion", "Malevolent Shrine", "dark_red");
        Fx.sound(w, c, "minecraft:entity.wither.spawn", 1.5F, 0.6F);
        Fx.sound(w, c, "minecraft:block.beacon.deactivate", 2.0F, 0.5F);
        Combat.repeat(s, 5, 36, i -> {
            if (!p.isAlive()) return;
            int t = s.getTicks();
            for (int k = 0; k < 44; k++) {
                Vec3d d = MorePowers.randomDir().multiply(R);
                w.spawnParticles(k % 4 == 0 ? RED : DARK, c.x + d.x, c.y + d.y, c.z + d.z, 1, 0, 0, 0, 0);
            }
            Fx.ring(w, ParticleTypes.SOUL_FIRE_FLAME, c.add(0, 0.2, 0), R, 48);
            boolean last = i == 35;
            for (LivingEntity le : Combat.livingIn(w, p, new Box(c, c).expand(R))) {
                if (le.getPos().distanceTo(c) > R) continue;
                Combat.effVis(le, StatusEffects.DARKNESS, 40, 0);
                Combat.effVis(le, StatusEffects.SLOWNESS, 20, 2);
                Vec3d ch = le.getPos().add(0, le.getHeight() * 0.6, 0);
                Vec3d dir = MorePowers.randomDir().multiply(1.6);
                Combat.line(w, RED, ch.add(dir), ch.subtract(dir), 0.25);
                w.spawnParticles(ParticleTypes.SWEEP_ATTACK, ch.x, ch.y, ch.z, 3, 0.5, 0.5, 0.5, 0);
                Combat.hurt(p, w, le, last ? 20.0F : 1.8F, t);
            }
            if (last) {
                Fx.sound(w, c, "minecraft:entity.generic.explode", 2.0F, 0.5F);
                Fx.title(w, c, 40, "Cleave", "dark_red");
            }
        });
    }
}
