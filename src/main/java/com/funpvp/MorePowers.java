package com.funpvp;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Superhero powers: The Boys, Marvel, DC, Invincible. */
public final class MorePowers {
    private MorePowers() {}

    private static final Random RNG = Combat.RNG;
    private static final Map<Ability, Set<UUID>> ON = new EnumMap<>(Ability.class);
    private static final Map<UUID, Integer> SIZE = new HashMap<>();
    private static final Set<UUID> SCALE_DIRTY = new HashSet<>();

    public static void reset() {
        ON.clear();
        SIZE.clear();
        SCALE_DIRTY.clear();
    }

    // ------------------------------------------------------------ scale helpers (Size Shift / Titan)

    static void setScale(ServerPlayerEntity p, double v) {
        Fx.run(p.getServer(), String.format(Locale.ROOT, "attribute %s minecraft:generic.scale base set %.2f", p.getUuidAsString(), v));
    }

    static void resetScale(ServerPlayerEntity p) {
        SIZE.remove(p.getUuid());
        setScale(p, 1.0);
    }

    static void clear(ServerPlayerEntity p) {
        UUID id = p.getUuid();
        for (Set<UUID> s : ON.values()) s.remove(id);
        Integer sz = SIZE.remove(id);
        if (sz != null && sz != 0) {
            SCALE_DIRTY.add(id);
            setScale(p, 1.0);
        }
    }

    static void onRespawn(ServerPlayerEntity np) {
        if (SCALE_DIRTY.remove(np.getUuid())) setScale(np, 1.0);
    }

    // ------------------------------------------------------------ toggles that need a tick

    static void tick(MinecraftServer server, int now) {
        for (Map.Entry<Ability, Set<UUID>> en : ON.entrySet()) {
            Ability a = en.getKey();
            for (UUID id : new ArrayList<>(en.getValue())) {
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(id);
                if (p == null || !p.isAlive() || !PowerManager.has(p, a)) {
                    en.getValue().remove(id);
                    continue;
                }
                ServerWorld w = (ServerWorld) p.getWorld();
                switch (a) {
                    case SPEED -> {
                        if (now % 5 == 0) Combat.eff(p, StatusEffects.SPEED, 20, 7);
                        w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 0.6, p.getZ(), 3, 0.25, 0.4, 0.25, 0.05);
                        if (now % 3 == 0) w.spawnParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.2, p.getZ(), 1, 0.1, 0.0, 0.1, 0.01);
                    }
                    case CLOAK -> {
                        if (now % 5 == 0) Combat.eff(p, StatusEffects.INVISIBILITY, 25, 0);
                    }
                    case FLAME -> {
                        if (now % 5 == 0) Combat.eff(p, StatusEffects.FIRE_RESISTANCE, 30, 0);
                        w.spawnParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 1.0, p.getZ(), 8, 0.6, 0.9, 0.6, 0.03);
                        if (now % 10 == 0) {
                            for (LivingEntity le : Combat.nearby(w, p, 4.5)) {
                                le.setOnFireFor(4);
                                Combat.hurt(p, w, le, 1.5F, now);
                            }
                        }
                    }
                    case AQUA -> {
                        if (now % 5 == 0) {
                            Combat.eff(p, StatusEffects.CONDUIT_POWER, 25, 0);
                            Combat.eff(p, StatusEffects.DOLPHINS_GRACE, 25, 1);
                            Combat.eff(p, StatusEffects.WATER_BREATHING, 25, 0);
                        }
                    }
                    default -> { }
                }
            }
        }
    }

    private static void toggle(ServerPlayerEntity p, Ability a) {
        Set<UUID> s = ON.computeIfAbsent(a, k -> new HashSet<>());
        if (s.remove(p.getUuid())) {
            Combat.msg(p, a.label + ": OFF");
        } else {
            s.add(p.getUuid());
            Combat.msg(p, a.label + ": ON");
        }
    }

    private static boolean rdy(ServerPlayerEntity p, Ability a, int cd, int now) {
        return Combat.ready(p, a, cd, now);
    }

    // ------------------------------------------------------------ the powers

    static void use(ServerPlayerEntity p, Ability a, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d eye = p.getEyePos();

        switch (a) {
            case SPEED, CLOAK, FLAME, AQUA -> toggle(p, a);

            case THROW -> { // Queen Maeve / Hulk
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 6.0, 0.55), p);
                if (t == null || !rdy(p, a, 30, now)) return;
                Combat.markSuperFor(t, now, 120);
                Combat.hurt(p, w, t, 6.0F, now);
                Combat.launch(t, new Vec3d(look.x * 3.2, 0.6, look.z * 3.2));
                Fx.sound(w, t.getPos(), "minecraft:entity.player.attack.knockback", 1.0F, 0.6F);
                Combat.schedule(s, 6, () -> {
                    if (t.isAlive() && t.horizontalCollision) Combat.hurt(p, w, t, 12.0F, s.getTicks());
                });
            }

            case NOVA -> { // Soldier Boy
                if (!rdy(p, a, 200, now)) return;
                w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 1.0, p.getZ(), 4, 3.0, 1.0, 3.0, 0.0);
                for (int r = 3; r <= 12; r += 3) Fx.ring(w, ParticleTypes.CLOUD, p.getPos().add(0, 0.3, 0), r, r * 8);
                Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 1.5F, 0.5F);
                Fx.sound(w, p.getPos(), "minecraft:entity.warden.sonic_boom", 1.5F, 0.7F);
                Combat.shockwave(p, w, 14.0, 24.0F, 2.4, now);
            }

            case RAGE -> { // Butcher / Battle Beast
                if (!rdy(p, a, 600, now)) return;
                Combat.eff(p, StatusEffects.STRENGTH, 300, 4);
                Combat.eff(p, StatusEffects.SPEED, 300, 2);
                Combat.eff(p, StatusEffects.RESISTANCE, 300, 2);
                Combat.aura(p, 300, 4, ParticleTypes.ANGRY_VILLAGER, Fx.dust(0.5F, 0.0F, 0.0F, 1.5F));
                Fx.sound(w, p.getPos(), "minecraft:entity.ravager.roar", 1.2F, 0.7F);
            }

            case SURGE -> { // Stormfront chain lightning
                if (!rdy(p, a, 60, now)) return;
                List<LivingEntity> pool = Combat.nearby(w, p, 18.0);
                Set<UUID> used = new HashSet<>();
                Vec3d cur = eye;
                for (int i = 0; i < 6; i++) {
                    LivingEntity best = null;
                    double bd = Double.MAX_VALUE;
                    for (LivingEntity le : pool) {
                        if (used.contains(le.getUuid())) continue;
                        double d = le.getPos().squaredDistanceTo(cur);
                        if (d < bd) {
                            bd = d;
                            best = le;
                        }
                    }
                    if (best == null) break;
                    used.add(best.getUuid());
                    Vec3d tp = best.getPos().add(0, best.getHeight() * 0.5, 0);
                    Combat.line(w, ParticleTypes.ELECTRIC_SPARK, cur, tp, 0.35);
                    Combat.hurt(p, w, best, 6.0F, now);
                    cur = tp;
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.lightning_bolt.impact", 0.8F, 1.6F);
            }

            case FLASH -> { // Starlight / Captain Marvel
                if (!rdy(p, a, 160, now)) return;
                w.spawnParticles(ParticleTypes.FLASH, p.getX(), p.getY() + 1.5, p.getZ(), 1, 0, 0, 0, 0);
                w.spawnParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0, p.getZ(), 120, 2.0, 1.5, 2.0, 0.3);
                for (LivingEntity le : Combat.nearby(w, p, 14.0)) {
                    Combat.effVis(le, StatusEffects.BLINDNESS, 100, 0);
                    Combat.effVis(le, StatusEffects.GLOWING, 100, 0);
                    Combat.hurt(p, w, le, 2.0F, now);
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.firework_rocket.large_blast", 1.5F, 1.0F);
            }

            case SIZE -> { // Ant-Man / Giant-Man / Termite
                int next = (SIZE.getOrDefault(p.getUuid(), 0) + 1) % 3;
                SIZE.put(p.getUuid(), next);
                setScale(p, next == 0 ? 1.0 : next == 1 ? 0.3 : 3.0);
                Combat.msg(p, next == 0 ? "Normal size" : next == 1 ? "Tiny" : "Giant");
            }

            case REPULSOR -> { // Iron Man
                if (!rdy(p, a, 30, now)) return;
                Combat.beamBlast(p, w, Fx.dust(0.6F, 0.9F, 1.0F, 1.6F), 12.0F, 3.0, 2.0, 60.0, now);
            }

            case LANTERN -> { // Green Lantern
                if (!rdy(p, a, 30, now)) return;
                Combat.beamBlast(p, w, Fx.dust(0.1F, 1.0F, 0.2F, 1.8F), 10.0F, 4.0, 1.6, 60.0, now);
            }

            case STORM -> { // Thor
                if (!rdy(p, a, 240, now)) return;
                Vec3d c = Combat.trace(p, w, 80.0).end();
                for (int i = 0; i < 10; i++) {
                    Combat.schedule(s, i * 4, () -> {
                        Vec3d g = Combat.groundAt(w, p, c.x + (RNG.nextDouble() - 0.5) * 14, c.y, c.z + (RNG.nextDouble() - 0.5) * 14);
                        Combat.strike(p, w, g, s.getTicks());
                    });
                }
            }

            case LEAP -> { // Hulk
                if (!rdy(p, a, 60, now)) return;
                PowerManager.LEAP.put(p.getUuid(), new int[]{now + 240, now, 10});
                Combat.launch(p, new Vec3d(look.x * 1.3, 1.5, look.z * 1.3));
                Fx.sound(w, p.getPos(), "minecraft:entity.ravager.roar", 1.0F, 0.9F);
            }

            case POUND -> { // dive-bomb
                if (!rdy(p, a, 60, now)) return;
                PowerManager.LEAP.put(p.getUuid(), new int[]{now + 240, now + 6, 16});
                if (p.isOnGround()) {
                    Combat.launch(p, new Vec3d(0, 1.1, 0));
                    Combat.schedule(s, 8, () -> Combat.launch(p, new Vec3d(0, -3.2, 0)));
                } else {
                    Combat.launch(p, new Vec3d(0, -3.2, 0));
                }
            }

            case BLINK -> { // Nightcrawler / Doctor Strange
                if (!rdy(p, a, 30, now)) return;
                blink(p, w);
            }

            case PUSH -> { // Force Push / Super Breath
                if (!rdy(p, a, 40, now)) return;
                for (LivingEntity le : Combat.cone(p, w, 18.0, 0.75)) {
                    Combat.hurt(p, w, le, 3.0F, now);
                    Combat.launch(le, new Vec3d(look.x * 3.0, 0.4, look.z * 3.0));
                }
                for (int i = 0; i < 30; i++) {
                    Vec3d q = eye.add(look.multiply(1.0 + i * 0.6));
                    w.spawnParticles(ParticleTypes.CLOUD, q.x, q.y, q.z, 3, 0.2 + i * 0.03, 0.2 + i * 0.03, 0.2 + i * 0.03, 0.05);
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.warden.sonic_boom", 0.8F, 1.2F);
            }

            case PULL -> { // Magneto / Force Pull
                if (!rdy(p, a, 40, now)) return;
                for (LivingEntity le : Combat.cone(p, w, 24.0, 0.7)) {
                    Vec3d to = p.getPos().subtract(le.getPos());
                    double d = to.length();
                    if (d < 0.5) continue;
                    Combat.launch(le, to.normalize().multiply(Math.min(2.4, d * 0.2 + 0.6)).add(0, 0.3, 0));
                }
                Combat.line(w, ParticleTypes.REVERSE_PORTAL, eye.add(look.multiply(20)), eye.add(look.multiply(1)), 0.5);
            }

            case LEVITATE -> { // Scarlet Witch
                LivingEntity t = Combat.trace(p, w, 40.0).entity();
                if (t == null || !rdy(p, a, 100, now)) return;
                Combat.effVis(t, StatusEffects.LEVITATION, 120, 3);
                Combat.markSuperFor(t, now, 300); // if the fall kills them, they burst
                w.spawnParticles(ParticleTypes.WITCH, t.getX(), t.getY() + 1, t.getZ(), 40, 0.5, 0.8, 0.5, 0.1);
            }

            case DISINTEGRATE -> { // Dr. Manhattan / Thanos
                LivingEntity t = Combat.trace(p, w, 80.0).entity();
                if (t == null || !rdy(p, a, 120, now)) return;
                Combat.markAsh(t, now, 60);
                Combat.line(w, Fx.dust(0.3F, 0.8F, 1.0F, 1.5F), eye.add(0, -0.2, 0), t.getPos().add(0, 1, 0), 0.3);
                t.timeUntilRegen = 0;
                t.damage(w.getDamageSources().indirectMagic(p, p), 5000.0F);
            }

            case WEB -> { // Spider-Man
                LivingEntity t = Combat.trace(p, w, 30.0).entity();
                if (t == null || !rdy(p, a, 120, now)) return;
                Combat.effVis(t, StatusEffects.SLOWNESS, 100, 6);
                BlockPos bp = t.getBlockPos();
                Fx.cmd(w, t.getPos(), "setblock " + bp.getX() + " " + bp.getY() + " " + bp.getZ() + " minecraft:cobweb keep");
                Fx.cmd(w, t.getPos(), "setblock " + bp.getX() + " " + (bp.getY() + 1) + " " + bp.getZ() + " minecraft:cobweb keep");
                Combat.schedule(s, 200, () -> Fx.cmd(w, t.getPos(), "fill " + bp.getX() + " " + bp.getY() + " " + bp.getZ() + " "
                        + bp.getX() + " " + (bp.getY() + 1) + " " + bp.getZ() + " minecraft:air replace minecraft:cobweb"));
                ParticleEffect web = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.COBWEB));
                w.spawnParticles(web, t.getX(), t.getY() + 1, t.getZ(), 30, 0.5, 0.8, 0.5, 0.1);
                Combat.line(w, web, eye.add(0, -0.3, 0), t.getPos().add(0, 1, 0), 0.4);
            }

            case FREEZE -> { // Superman / Iceman / Sub-Zero
                if (!rdy(p, a, 80, now)) return;
                for (LivingEntity le : Combat.cone(p, w, 12.0, 0.7)) {
                    le.setFrozenTicks(260);
                    Combat.effVis(le, StatusEffects.SLOWNESS, 100, 3);
                    Combat.hurt(p, w, le, 2.0F, now);
                }
                for (int i = 0; i < 70; i++) {
                    double dist = 1.0 + RNG.nextDouble() * 11.0;
                    Vec3d q = eye.add(look.multiply(dist)).add((RNG.nextDouble() - 0.5) * dist * 0.5,
                            (RNG.nextDouble() - 0.5) * dist * 0.5, (RNG.nextDouble() - 0.5) * dist * 0.5);
                    w.spawnParticles(ParticleTypes.SNOWFLAKE, q.x, q.y, q.z, 1, 0, 0, 0, 0.02);
                }
                Fx.sound(w, p.getPos(), "minecraft:block.glass.break", 1.0F, 0.6F);
            }

            case LASSO -> { // Wonder Woman
                LivingEntity t = Combat.trace(p, w, 40.0).entity();
                if (t == null || !rdy(p, a, 50, now)) return;
                Vec3d to = p.getPos().subtract(t.getPos());
                Combat.line(w, Fx.dust(1.0F, 0.85F, 0.2F, 1.2F), eye.add(0, -0.3, 0), t.getPos().add(0, 1, 0), 0.3);
                Combat.launch(t, to.normalize().multiply(Math.min(3.0, to.length() * 0.25 + 0.8)).add(0, 0.3, 0));
                Combat.effVis(t, StatusEffects.SLOWNESS, 40, 2);
            }

            case GRAPPLE -> { // Batman / Spider-Man / ODM gear
                if (!rdy(p, a, 20, now)) return;
                Combat.Trace t = Combat.trace(p, w, 70.0);
                if (t.side() == null && t.entity() == null) {
                    Combat.msg(p, "Nothing to grab.");
                    return;
                }
                Vec3d to = t.end().subtract(eye);
                Combat.line(w, Fx.dust(0.5F, 0.5F, 0.55F, 1.0F), eye.add(0, -0.3, 0), t.end(), 0.35);
                Combat.launch(p, to.normalize().multiply(Math.min(3.2, 0.9 + to.length() * 0.08)));
                p.fallDistance = 0.0F;
                Fx.sound(w, p.getPos(), "minecraft:entity.fishing_bobber.retrieve", 1.0F, 1.2F);
            }

            case SMOKE -> { // Batman
                if (!rdy(p, a, 200, now)) return;
                w.spawnParticles(ParticleTypes.LARGE_SMOKE, p.getX(), p.getY() + 1.0, p.getZ(), 220, 2.5, 1.2, 2.5, 0.02);
                for (LivingEntity le : Combat.nearby(w, p, 8.0)) Combat.effVis(le, StatusEffects.BLINDNESS, 80, 0);
                Combat.eff(p, StatusEffects.INVISIBILITY, 100, 0);
                Combat.eff(p, StatusEffects.SPEED, 100, 1);
                Fx.sound(w, p.getPos(), "minecraft:block.fire.extinguish", 1.2F, 0.7F);
            }

            case TIMESLOW -> { // Flash / Quicksilver
                if (!rdy(p, a, 400, now)) return;
                for (LivingEntity le : Combat.nearby(w, p, 24.0)) {
                    Combat.effVis(le, StatusEffects.SLOWNESS, 160, 4);
                    Combat.effVis(le, StatusEffects.MINING_FATIGUE, 160, 2);
                    Combat.effVis(le, StatusEffects.WEAKNESS, 160, 1);
                    w.spawnParticles(ParticleTypes.REVERSE_PORTAL, le.getX(), le.getY() + 1, le.getZ(), 20, 0.4, 0.8, 0.4, 0.1);
                }
                Combat.eff(p, StatusEffects.SPEED, 160, 3);
                Combat.eff(p, StatusEffects.HASTE, 160, 3);
                Fx.sound(w, p.getPos(), "minecraft:block.respawn_anchor.deplete", 1.0F, 0.6F);
            }

            case BEATDOWN -> { // Omni-Man
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 10.0, 0.7), p);
                if (t == null || !rdy(p, a, 160, now)) return;
                Combat.combo(p, w, t, 8, 2, 3.0F, ParticleTypes.CRIT, () -> {
                    if (!t.isAlive()) return;
                    Combat.hurt(p, w, t, 8.0F, s.getTicks());
                    Combat.launch(t, new Vec3d(look.x * 3.5, 0.7, look.z * 3.5));
                    w.spawnParticles(ParticleTypes.EXPLOSION, t.getX(), t.getY() + 1, t.getZ(), 2, 0.3, 0.3, 0.3, 0);
                    Fx.sound(w, t.getPos(), "minecraft:entity.generic.explode", 1.0F, 1.0F);
                });
            }

            case HEAL -> { // Atom Eve / Wolverine / Deadpool
                if (!rdy(p, a, 200, now)) return;
                p.setHealth(p.getMaxHealth());
                p.extinguish();
                Combat.eff(p, StatusEffects.ABSORPTION, 400, 2);
                Blood.stopBleed(p.getUuid());
                w.spawnParticles(ParticleTypes.HEART, p.getX(), p.getY() + 1.5, p.getZ(), 12, 0.5, 0.5, 0.5, 0.1);
                w.spawnParticles(ParticleTypes.HAPPY_VILLAGER, p.getX(), p.getY() + 1.0, p.getZ(), 30, 0.6, 0.8, 0.6, 0.1);
            }

            case BARRIER -> { // Atom Eve / Invisible Woman
                if (!rdy(p, a, 300, now)) return;
                Combat.invuln(p.getUuid(), now + 100);
                Combat.repeat(s, 3, 34, i -> {
                    if (!p.isAlive()) return;
                    for (int k = 0; k < 14; k++) {
                        Vec3d d = randomDir().multiply(1.7);
                        w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX() + d.x, p.getY() + 1.0 + d.y, p.getZ() + d.z, 1, 0, 0, 0, 0);
                    }
                });
                Fx.sound(w, p.getPos(), "minecraft:block.beacon.activate", 1.0F, 1.6F);
            }

            case ORBITAL -> { // satellite / Cyclops-level beam
                if (!rdy(p, a, 240, now)) return;
                Vec3d c = Combat.trace(p, w, 100.0).end();
                Fx.sound(w, c, "minecraft:block.beacon.activate", 2.0F, 0.6F);
                Combat.repeat(s, 4, 10, i -> Fx.ring(w, Fx.dust(1.0F, 0.1F, 0.1F, 2.0F), c.add(0, 0.2, 0), 7.0 - i * 0.3, 28));
                Combat.schedule(s, 42, () -> {
                    for (double y = 0; y < 70; y += 1.5) {
                        w.spawnParticles(ParticleTypes.FLAME, c.x, c.y + y, c.z, 5, 0.5, 0.0, 0.5, 0.02);
                        w.spawnParticles(Fx.dust(1.0F, 0.95F, 0.9F, 3.0F), c.x, c.y + y, c.z, 4, 0.3, 0.0, 0.3, 0);
                    }
                    w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 1, c.z, 5, 3.0, 0.5, 3.0, 0.0);
                    Fx.sound(w, c, "minecraft:entity.generic.explode", 2.0F, 0.5F);
                    Fx.sound(w, c, "minecraft:entity.warden.sonic_boom", 2.0F, 0.6F);
                    Combat.blastAt(p, w, c, 8.0, 28.0F, 2.6, s.getTicks());
                });
            }

            case DRAIN -> { // vampire / Rogue
                LivingEntity t = Combat.nearest(Combat.cone(p, w, 12.0, 0.6), p);
                if (t == null || !rdy(p, a, 40, now)) return;
                Combat.hurt(p, w, t, 8.0F, now);
                p.heal(8.0F);
                Combat.line(w, Fx.dust(0.6F, 0.0F, 0.05F, 1.3F), t.getPos().add(0, 1, 0), p.getPos().add(0, 1, 0), 0.3);
                Fx.sound(w, p.getPos(), "minecraft:entity.phantom.bite", 1.0F, 0.7F);
            }

            case NIGHTMARE -> { // Scarecrow
                if (!rdy(p, a, 300, now)) return;
                for (ServerPlayerEntity o : s.getPlayerManager().getPlayerList()) {
                    if (o == p || o.getWorld() != p.getWorld() || o.distanceTo(p) > 30) continue;
                    Combat.effVis(o, StatusEffects.NAUSEA, 200, 0);
                    Combat.effVis(o, StatusEffects.DARKNESS, 160, 0);
                    o.sendMessage(Text.literal("Something is watching you...").formatted(Formatting.DARK_PURPLE), true);
                }
                Fx.sound(w, p.getPos(), "minecraft:ambient.cave", 1.5F, 0.6F);
            }

            default -> { }
        }
    }

    /** Teleport to the crosshair (up to 64 blocks). Also used by the Space Stone. */
    static void blink(ServerPlayerEntity p, ServerWorld w) {
        Combat.Trace t = Combat.trace(p, w, 64.0);
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d d = t.side() != null ? t.end().subtract(look.multiply(0.7)) : t.end();
        Vec3d spot = Combat.findSpot(w, d, t.side() == Direction.UP);
        if (spot == null) {
            Combat.msg(p, "No room there.");
            return;
        }
        w.spawnParticles(ParticleTypes.PORTAL, p.getX(), p.getY() + 1, p.getZ(), 50, 0.4, 0.8, 0.4, 0.3);
        Fx.tp(w, p, spot);
        w.spawnParticles(ParticleTypes.PORTAL, spot.x, spot.y + 1, spot.z, 50, 0.4, 0.8, 0.4, 0.3);
        Fx.sound(w, spot, "minecraft:entity.enderman.teleport", 1.0F, 1.0F);
    }

    static Vec3d randomDir() {
        double z = RNG.nextDouble() * 2 - 1;
        double a = RNG.nextDouble() * Math.PI * 2;
        double r = Math.sqrt(1 - z * z);
        return new Vec3d(r * Math.cos(a), z, r * Math.sin(a));
    }
}
