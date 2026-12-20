package com.funpvp;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Secret gear. Items are vanilla item types carrying signed custom data, so they can't be forged with
 * /give (the signature needs a secret that only lives in config/funpvp_secret.txt) and need no client mod to look right.
 * Skills only work while the item is held in the main hand.
 */
public final class GearManager {
    private GearManager() {}

    private static final Random RNG = Combat.RNG;
    private static String secret;

    // ------------------------------------------------------------ signing

    private static String secret() {
        if (secret != null) return secret;
        try {
            Path f = FabricLoader.getInstance().getConfigDir().resolve("funpvp_secret.txt");
            if (Files.exists(f)) {
                secret = Files.readString(f, StandardCharsets.UTF_8).trim();
            } else {
                secret = UUID.randomUUID() + "-" + UUID.randomUUID();
                Files.writeString(f, secret, StandardCharsets.UTF_8);
            }
        } catch (Exception ex) {
            secret = "fallback-" + System.getProperty("user.name", "x");
        }
        return secret;
    }

    private static String sig(String id, String nonce) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest((secret() + "|" + id + "|" + nonce).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    // ------------------------------------------------------------ giving + detecting

    public static void give(ServerPlayerEntity p, String id) {
        Gear g = Gear.byId(id);
        if (g == null) return; // unknown gear: nothing happens
        Item item = Registries.ITEM.get(Identifier.of(g.item));
        ItemStack st = new ItemStack(item);
        NbtCompound tag = new NbtCompound();
        String nonce = Long.toHexString(RNG.nextLong());
        tag.putString("funpvp_gear", g.id);
        tag.putString("n", nonce);
        tag.putString("s", sig(g.id, nonce));
        st.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
        st.set(DataComponentTypes.CUSTOM_NAME, Text.literal(g.title).styled(s -> s.withItalic(false).withColor(Formatting.GOLD).withBold(true)));
        List<Text> lore = new ArrayList<>();
        for (int i = 0; i < g.skills.length; i++) {
            final int n = i + 1;
            lore.add(Text.literal("Skill " + n + ": " + g.skills[i]).styled(s -> s.withItalic(false).withColor(Formatting.GRAY)));
        }
        st.set(DataComponentTypes.LORE, new LoreComponent(lore));
        st.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        st.set(DataComponentTypes.MAX_STACK_SIZE, 1);
        if (g.durable) st.set(DataComponentTypes.MAX_DAMAGE, 100000);
        p.getInventory().offerOrDrop(st);
        Combat.msg(p, g.title);
    }

    static Gear held(ServerPlayerEntity p) {
        ItemStack st = p.getMainHandStack();
        NbtComponent nc = st.get(DataComponentTypes.CUSTOM_DATA);
        if (nc == null) return null;
        NbtCompound tag = nc.copyNbt();
        Gear g = Gear.byId(tag.getString("funpvp_gear"));
        if (g == null) return null;
        if (!sig(g.id, tag.getString("n")).equals(tag.getString("s"))) return null; // forged
        return g;
    }

    // ------------------------------------------------------------ skills

    private static final ParticleEffect SUN = Fx.dust(1.0F, 0.45F, 0.05F, 1.8F);
    private static final ParticleEffect PURPLE = Fx.dust(0.6F, 0.2F, 0.9F, 2.0F);
    private static final ParticleEffect STEEL = Fx.dust(0.7F, 0.75F, 0.8F, 1.3F);
    private static final ParticleEffect BLACK_RED = Fx.dust(0.1F, 0.0F, 0.05F, 2.4F);

    private static String key(Gear g, int slot) {
        return "gear_" + g.id + slot;
    }

    private static boolean rdy(ServerPlayerEntity p, Gear g, int slot, int cd, int now) {
        return Combat.ready(p, key(g, slot), g.skills[slot], cd, now);
    }

    public static void use(ServerPlayerEntity p, int slot, int now) {
        Gear g = held(p);
        if (g == null || slot < 0 || slot >= g.skills.length) return;
        switch (g) {
            case GAUNTLET -> gauntlet(p, slot, now);
            case MJOLNIR -> mjolnir(p, slot, now);
            case SHIELD -> shield(p, slot, now);
            case SUNBLADE -> sunblade(p, slot, now);
            case ZANGETSU -> zangetsu(p, slot, now);
            case WADO -> wado(p, slot, now);
            case DEATHNOTE -> deathnote(p, slot, now);
            case SCORPION -> scorpion(p, slot, now);
        }
    }

    // ---------------- Infinity Gauntlet

    private static void gauntlet(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        Vec3d eye = p.getEyePos();
        switch (slot) {
            case 0 -> { // Power
                if (!rdy(p, Gear.GAUNTLET, slot, 40, now)) return;
                Combat.beamBlast(p, w, Fx.dust(0.7F, 0.2F, 1.0F, 2.2F), 24.0F, 4.0, 2.4, 70.0, now);
            }
            case 1 -> { // Space
                if (!rdy(p, Gear.GAUNTLET, slot, 30, now)) return;
                MorePowers.blink(p, w);
            }
            case 2 -> { // Reality: three random curses on whoever you're looking at
                LivingEntity t = Combat.trace(p, w, 60.0).entity();
                if (t == null || !rdy(p, Gear.GAUNTLET, slot, 100, now)) return;
                List<RegistryEntry<StatusEffect>> pool = new ArrayList<>(List.of(StatusEffects.LEVITATION, StatusEffects.SLOWNESS,
                        StatusEffects.BLINDNESS, StatusEffects.NAUSEA, StatusEffects.WEAKNESS, StatusEffects.POISON, StatusEffects.DARKNESS));
                Collections.shuffle(pool, RNG);
                for (int i = 0; i < 3; i++) Combat.effVis(t, pool.get(i), 100 + RNG.nextInt(100), 1);
                Combat.markSuperFor(t, now, 300);
                w.spawnParticles(Fx.dust(1.0F, 0.1F, 0.1F, 1.6F), t.getX(), t.getY() + 1, t.getZ(), 60, 0.6, 0.9, 0.6, 0.1);
            }
            case 3 -> { // Time: rewind yourself ~5 seconds
                if (!rdy(p, Gear.GAUNTLET, slot, 200, now)) return;
                if (!Combat.rewind(p, w, now)) Combat.msg(p, "Nothing to rewind to.");
            }
            case 4 -> { // Mind
                if (!rdy(p, Gear.GAUNTLET, slot, 300, now)) return;
                for (ServerPlayerEntity o : s.getPlayerManager().getPlayerList()) {
                    if (o == p || o.getWorld() != p.getWorld() || o.distanceTo(p) > 40) continue;
                    Combat.effVis(o, StatusEffects.NAUSEA, 240, 0);
                    Combat.effVis(o, StatusEffects.DARKNESS, 160, 0);
                    Combat.effVis(o, StatusEffects.SLOWNESS, 80, 1);
                    o.sendMessage(Text.literal("Your thoughts are not your own.").formatted(Formatting.YELLOW), true);
                }
                w.spawnParticles(Fx.dust(1.0F, 0.9F, 0.1F, 1.8F), p.getX(), p.getY() + 1.5, p.getZ(), 80, 1.5, 1.0, 1.5, 0.1);
            }
            case 5 -> { // Soul
                LivingEntity t = Combat.trace(p, w, 40.0).entity();
                if (t == null || !rdy(p, Gear.GAUNTLET, slot, 120, now)) return;
                Combat.hurt(p, w, t, 14.0F, now);
                p.heal(14.0F);
                Combat.line(w, ParticleTypes.SOUL, t.getPos().add(0, 1, 0), p.getPos().add(0, 1, 0), 0.3);
                Fx.sound(w, t.getPos(), "minecraft:particle.soul_escape", 1.5F, 0.6F);
            }
            case 6 -> snap(p, w, s, now);
            default -> { }
        }
    }

    /** Half of everything living nearby turns to ash. */
    private static void snap(ServerPlayerEntity p, ServerWorld w, MinecraftServer s, int now) {
        if (!rdy(p, Gear.GAUNTLET, 6, 3600, now)) return;
        Fx.title(w, p.getPos(), 60, "I AM INEVITABLE", "dark_purple");
        Fx.sound(w, p.getPos(), "minecraft:entity.wither.spawn", 1.5F, 0.5F);
        Combat.schedule(s, 30, () -> {
            for (LivingEntity le : Combat.nearby(w, p, 48.0)) {
                if (RNG.nextBoolean()) continue;
                Combat.markAsh(le, s.getTicks(), 40);
                le.timeUntilRegen = 0;
                le.damage(w.getDamageSources().indirectMagic(p, p), 5000.0F);
            }
        });
    }

    // ---------------- Mjolnir

    private static void mjolnir(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Vec3d eye = p.getEyePos();
        switch (slot) {
            case 0 -> {
                if (!rdy(p, Gear.MJOLNIR, slot, 50, now)) return;
                Combat.strike(p, w, Combat.trace(p, w, 100.0).end(), now);
            }
            case 1 -> {
                if (!rdy(p, Gear.MJOLNIR, slot, 70, now)) return;
                Combat.Trace t = Combat.trace(p, w, 45.0);
                Combat.line(w, STEEL, eye.add(0, -0.3, 0), t.end(), 0.3);
                Combat.line(w, ParticleTypes.ELECTRIC_SPARK, eye.add(0, -0.3, 0), t.end(), 0.5);
                Combat.blastAt(p, w, t.end(), 3.0, 14.0F, 2.0, now);
                Combat.strike(p, w, t.end(), now);
            }
            case 2 -> {
                if (!rdy(p, Gear.MJOLNIR, slot, 120, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 1.2F, 0.7F);
                Combat.shockwave(p, w, 9.0, 12.0F, 1.8, now);
                for (int i = 0; i < 3; i++) {
                    Vec3d g = Combat.groundAt(w, p, p.getX() + (RNG.nextDouble() - 0.5) * 10, p.getY(), p.getZ() + (RNG.nextDouble() - 0.5) * 10);
                    Combat.strike(p, w, g, now);
                }
            }
            case 3 -> {
                if (!rdy(p, Gear.MJOLNIR, slot, 60, now)) return;
                PowerManager.startDash(p, now, 3.6);
                Combat.aura(p, 20, 2, ParticleTypes.ELECTRIC_SPARK, ParticleTypes.CLOUD);
            }
            default -> { }
        }
    }

    // ---------------- Captain America's shield

    private static void shield(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Vec3d eye = p.getEyePos();
        switch (slot) {
            case 0 -> { // ricochet through up to four targets
                LivingEntity first = Combat.trace(p, w, 40.0).entity();
                if (first == null || !rdy(p, Gear.SHIELD, slot, 60, now)) return;
                Set<UUID> used = new HashSet<>();
                LivingEntity cur = first;
                Vec3d from = eye.add(0, -0.3, 0);
                for (int i = 0; i < 4 && cur != null; i++) {
                    used.add(cur.getUuid());
                    Vec3d to = cur.getPos().add(0, cur.getHeight() * 0.5, 0);
                    Combat.line(w, STEEL, from, to, 0.3);
                    Combat.hurt(p, w, cur, 8.0F, now);
                    w.spawnParticles(ParticleTypes.CRIT, to.x, to.y, to.z, 10, 0.3, 0.3, 0.3, 0.3);
                    Fx.sound(w, to, "minecraft:item.shield.block", 1.2F, 1.4F);
                    from = to;
                    LivingEntity next = null;
                    double bd = 100.0;
                    for (LivingEntity le : Combat.nearby(w, cur, 10.0)) {
                        if (le == p || used.contains(le.getUuid())) continue;
                        double d = le.squaredDistanceTo(cur);
                        if (d < bd) {
                            bd = d;
                            next = le;
                        }
                    }
                    cur = next;
                }
            }
            case 1 -> {
                if (!rdy(p, Gear.SHIELD, slot, 60, now)) return;
                PowerManager.startDash(p, now, 3.0);
            }
            case 2 -> {
                if (!rdy(p, Gear.SHIELD, slot, 100, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:item.shield.break", 1.5F, 0.8F);
                Fx.ring(w, ParticleTypes.CRIT, p.getPos().add(0, 0.3, 0), 3.0, 30);
                Combat.shockwave(p, w, 6.0, 8.0F, 1.2, now);
            }
            default -> { }
        }
    }

    // ---------------- Tanjiro: Hinokami Kagura (Sun Breathing)

    private static void sunSlashRing(ServerWorld w, Vec3d c, double r) {
        Fx.ring(w, ParticleTypes.SWEEP_ATTACK, c.add(0, 1.0, 0), r, 24);
        Fx.ring(w, ParticleTypes.FLAME, c.add(0, 1.0, 0), r, 40);
        Fx.ring(w, SUN, c.add(0, 1.0, 0), r, 40);
    }

    private static void sunblade(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        switch (slot) {
            case 0 -> { // Dance
                if (!rdy(p, Gear.SUNBLADE, slot, 40, now)) return;
                for (int i = 0; i < 2; i++) {
                    Combat.schedule(s, i * 6, () -> {
                        sunSlashRing(w, p.getPos(), 4.5);
                        Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.sweep", 1.4F, 0.7F);
                        for (LivingEntity le : Combat.nearby(w, p, 5.0)) le.setOnFireFor(4);
                        Combat.blastAt(p, w, p.getPos(), 5.0, 10.0F, 1.4, s.getTicks());
                    });
                }
            }
            case 1 -> { // Clear Blue Sky
                if (!rdy(p, Gear.SUNBLADE, slot, 30, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.sweep", 1.4F, 1.1F);
                Combat.dashStrike(p, w, 12.0, 14.0F, 1.8, SUN, now);
                w.spawnParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 1, p.getZ(), 40, 0.6, 0.6, 0.6, 0.1);
            }
            case 2 -> { // Raging Sun: a rising crescent
                if (!rdy(p, Gear.SUNBLADE, slot, 50, now)) return;
                for (int i = 0; i < 18; i++) {
                    double a = -0.9 + i * 0.1;
                    Vec3d q = eye.add(look.multiply(3.0 * Math.cos(a))).add(0, 3.0 * Math.sin(a) + 0.5, 0);
                    w.spawnParticles(ParticleTypes.SWEEP_ATTACK, q.x, q.y, q.z, 1, 0, 0, 0, 0);
                    w.spawnParticles(SUN, q.x, q.y, q.z, 5, 0.2, 0.2, 0.2, 0);
                    w.spawnParticles(ParticleTypes.FLAME, q.x, q.y, q.z, 3, 0.15, 0.15, 0.15, 0.02);
                }
                for (LivingEntity le : Combat.cone(p, w, 8.0, 0.5)) {
                    le.setOnFireFor(6);
                    Combat.hurt(p, w, le, 12.0F, now);
                    Combat.launch(le, new Vec3d(look.x * 0.4, 1.6, look.z * 0.4));
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.sweep", 1.4F, 0.6F);
            }
            case 3 -> { // Sun Halo Dragon Head Dance
                if (!rdy(p, Gear.SUNBLADE, slot, 140, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.ender_dragon.growl", 1.5F, 1.2F);
                Combat.wave(p, w, eye.add(look.multiply(1.5)), look, 1.6, 24, 2.4, 20.0F, 2.4,
                        ParticleTypes.FLAME, SUN, false, 0, le -> le.setOnFireFor(8));
                Combat.repeat(s, 1, 24, i -> {
                    Vec3d q = eye.add(look.multiply(1.5 + i * 1.6));
                    double a = i * 0.8;
                    w.spawnParticles(ParticleTypes.LAVA, q.x + Math.cos(a) * 1.6, q.y + Math.sin(a) * 1.6, q.z, 2, 0.1, 0.1, 0.1, 0);
                    w.spawnParticles(ParticleTypes.FLAME, q.x - Math.cos(a) * 1.6, q.y - Math.sin(a) * 1.6, q.z, 4, 0.1, 0.1, 0.1, 0.01);
                });
            }
            case 4 -> { // Thirteenth Form
                LivingEntity t = Combat.nearest(Combat.nearby(w, p, 14.0), p);
                if (t == null || !rdy(p, Gear.SUNBLADE, slot, 400, now)) return;
                Combat.markSuperFor(t, now, 200);
                Fx.sound(w, p.getPos(), "minecraft:entity.blaze.shoot", 1.2F, 0.6F);
                for (int i = 0; i < 13; i++) {
                    final int k = i;
                    Combat.schedule(s, 2 * i + 1, () -> {
                        if (!t.isAlive() || !p.isAlive()) return;
                        double a = RNG.nextDouble() * Math.PI * 2;
                        Vec3d spot = Combat.findSpot(w, t.getPos().add(Math.cos(a) * 2.0, 0, Math.sin(a) * 2.0), true);
                        if (spot != null) Fx.tp(w, p, spot);
                        Vec3d c = t.getPos().add(0, t.getHeight() * 0.6, 0);
                        Combat.hurt(p, w, t, k == 12 ? 12.0F : 4.0F, s.getTicks());
                        w.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 3, 0.4, 0.4, 0.4, 0);
                        w.spawnParticles(ParticleTypes.FLAME, c.x, c.y, c.z, 14, 0.4, 0.5, 0.4, 0.05);
                        Fx.sound(w, c, "minecraft:entity.player.attack.sweep", 1.0F, 0.8F + RNG.nextFloat() * 0.5F);
                        if (k == 12) {
                            w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 2, 0.4, 0.4, 0.4, 0);
                            w.spawnParticles(ParticleTypes.FLASH, c.x, c.y, c.z, 1, 0, 0, 0, 0);
                            sunSlashRing(w, t.getPos(), 4.0);
                        }
                    });
                }
            }
            default -> { }
        }
    }

    // ---------------- Ichigo: Zangetsu

    private static void zangetsu(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        switch (slot) {
            case 0 -> {
                if (!rdy(p, Gear.ZANGETSU, slot, 60, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.sweep", 1.6F, 0.5F);
                Combat.wave(p, w, eye.add(look.multiply(1.5)), look, 1.8, 22, 2.2, 22.0F, 2.5,
                        BLACK_RED, Fx.dust(1.0F, 0.1F, 0.1F, 2.0F), false, 0, null);
            }
            case 1 -> { // Bankai
                if (!rdy(p, Gear.ZANGETSU, slot, 800, now)) return;
                Combat.eff(p, StatusEffects.SPEED, 400, 4);
                Combat.eff(p, StatusEffects.STRENGTH, 400, 3);
                Combat.eff(p, StatusEffects.RESISTANCE, 400, 1);
                Combat.aura(p, 400, 2, BLACK_RED, Fx.dust(1.0F, 0.1F, 0.1F, 1.4F));
                Fx.sound(w, p.getPos(), "minecraft:entity.wither.spawn", 1.0F, 1.5F);
            }
            case 2 -> { // Mugetsu
                if (!rdy(p, Gear.ZANGETSU, slot, 600, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.warden.sonic_boom", 2.0F, 0.4F);
                w.spawnParticles(ParticleTypes.FLASH, p.getX(), p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
                Combat.wave(p, w, eye.add(look.multiply(1.5)), look, 2.5, 24, 5.0, 45.0F, 4.0,
                        BLACK_RED, Fx.dust(1.0F, 0.1F, 0.1F, 3.0F), false, 0, null);
            }
            default -> { }
        }
    }

    // ---------------- Zoro: Santoryu

    private static void wado(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        switch (slot) {
            case 0 -> { // Oni Giri: three slashes
                if (!rdy(p, Gear.WADO, slot, 60, now)) return;
                Vec3d side = look.crossProduct(new Vec3d(0, 1, 0));
                side = side.lengthSquared() < 1.0E-4 ? new Vec3d(1, 0, 0) : side.normalize();
                for (int i = -1; i <= 1; i++) {
                    Vec3d o = side.multiply(i * 0.7);
                    Combat.line(w, STEEL, eye.add(o), eye.add(look.multiply(10)).add(o), 0.35);
                }
                Fx.sound(w, p.getPos(), "minecraft:entity.player.attack.sweep", 1.5F, 0.8F);
                Combat.dashStrike(p, w, 10.0, 12.0F, 1.6, STEEL, now);
            }
            case 1 -> { // Dragon Twister: a tornado in front of you
                if (!rdy(p, Gear.WADO, slot, 160, now)) return;
                Vec3d c = Combat.groundAt(w, p, eye.x + look.x * 6, p.getY(), eye.z + look.z * 6);
                Fx.sound(w, c, "minecraft:entity.ender_dragon.flap", 1.5F, 0.8F);
                Combat.repeat(s, 2, 14, i -> {
                    for (int k = 0; k < 20; k++) {
                        double a = k * 0.5 + i * 0.6;
                        double y = k * 0.25;
                        double r = 0.6 + y * 0.35;
                        w.spawnParticles(ParticleTypes.CLOUD, c.x + Math.cos(a) * r, c.y + y, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
                        if (k % 5 == 0) w.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x + Math.cos(a) * r, c.y + y, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
                    }
                    for (LivingEntity le : Combat.livingIn(w, p, new net.minecraft.util.math.Box(c, c).expand(6.0))) {
                        Vec3d to = c.subtract(le.getPos());
                        Combat.launch(le, new Vec3d(to.x * 0.12, 0.7, to.z * 0.12));
                        if (i % 2 == 0) Combat.hurt(p, w, le, 2.5F, s.getTicks());
                    }
                });
            }
            case 2 -> { // Ashura
                if (!rdy(p, Gear.WADO, slot, 250, now)) return;
                Fx.sound(w, p.getPos(), "minecraft:entity.wither.spawn", 1.2F, 1.5F);
                Combat.repeat(s, 2, 9, i -> {
                    Vec3d c = p.getPos().add(0, 1.0, 0);
                    Vec3d d = MorePowers.randomDir().multiply(6.0);
                    Combat.line(w, STEEL, c.add(d), c.subtract(d), 0.35);
                    w.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 6, 2.5, 1.0, 2.5, 0);
                });
                Combat.schedule(s, 20, () -> {
                    w.spawnParticles(ParticleTypes.SOUL, p.getX(), p.getY() + 2, p.getZ(), 40, 1.5, 1.5, 1.5, 0.05);
                    Combat.shockwave(p, w, 8.0, 24.0F, 2.0, s.getTicks());
                });
            }
            default -> { }
        }
    }

    // ---------------- Light Yagami: Death Note

    private static void deathnote(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        switch (slot) {
            case 0 -> { // Write the name of the player you're looking at; 40 seconds later, heart attack.
                LivingEntity t = Combat.trace(p, w, 120.0).entity();
                if (!(t instanceof ServerPlayerEntity target) || !rdy(p, Gear.DEATHNOTE, slot, 900, now)) return;
                Combat.msg(p, target.getName().getString() + " - 40 seconds.");
                Combat.schedule(s, 740, () -> {
                    if (!target.isAlive() || !p.isAlive()) return;
                    Combat.effVis(target, StatusEffects.SLOWNESS, 80, 3);
                    Combat.effVis(target, StatusEffects.NAUSEA, 80, 0);
                    target.sendMessage(Text.literal("Your chest tightens...").formatted(Formatting.DARK_RED), true);
                });
                Combat.schedule(s, 800, () -> {
                    if (!target.isAlive() || !p.isAlive()) return;
                    target.timeUntilRegen = 0;
                    target.damage(((ServerWorld) target.getWorld()).getDamageSources().indirectMagic(p, p), 5000.0F);
                });
            }
            case 1 -> { // Shinigami Eyes: names, health and distance of everyone, with glow
                if (!rdy(p, Gear.DEATHNOTE, slot, 200, now)) return;
                List<String> parts = new ArrayList<>();
                for (ServerPlayerEntity o : s.getPlayerManager().getPlayerList()) {
                    if (o == p || !o.isAlive()) continue;
                    parts.add(String.format(Locale.ROOT, "%s %.0fhp %dm", o.getName().getString(), o.getHealth(), (int) o.distanceTo(p)));
                    Combat.effVis(o, StatusEffects.GLOWING, 100, 0);
                }
                Combat.msg(p, parts.isEmpty() ? "No one else is here." : String.join("  |  ", parts));
            }
            default -> { }
        }
    }

    // ---------------- Scorpion

    private static void scorpion(ServerPlayerEntity p, int slot, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        MinecraftServer s = p.getServer();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        switch (slot) {
            case 0 -> { // GET OVER HERE!
                LivingEntity t = Combat.trace(p, w, 40.0).entity();
                if (t == null || !rdy(p, Gear.SCORPION, slot, 80, now)) return;
                Fx.title(w, p.getPos(), 40, "GET OVER HERE!", "gold");
                Combat.line(w, STEEL, eye.add(0, -0.3, 0), t.getPos().add(0, 1, 0), 0.25);
                Vec3d to = p.getPos().subtract(t.getPos());
                Combat.launch(t, to.normalize().multiply(Math.min(3.2, to.length() * 0.3 + 0.8)).add(0, 0.3, 0));
                Combat.effVis(t, StatusEffects.SLOWNESS, 30, 4);
                Combat.hurt(p, w, t, 4.0F, now);
                Fx.sound(w, t.getPos(), "minecraft:entity.fishing_bobber.retrieve", 1.5F, 0.6F);
            }
            case 1 -> { // Hellfire
                if (!rdy(p, Gear.SCORPION, slot, 120, now)) return;
                Vec3d c = Combat.trace(p, w, 30.0).end();
                Fx.sound(w, c, "minecraft:item.firecharge.use", 1.5F, 0.5F);
                Combat.repeat(s, 2, 10, i -> {
                    for (double y = 0; y < 6; y += 0.5) {
                        w.spawnParticles(ParticleTypes.FLAME, c.x, c.y + y, c.z, 4, 0.8, 0, 0.8, 0.03);
                        w.spawnParticles(ParticleTypes.LAVA, c.x, c.y + y, c.z, 1, 0.8, 0, 0.8, 0);
                    }
                });
                for (LivingEntity le : Combat.livingIn(w, p, new net.minecraft.util.math.Box(c, c).expand(3.0))) {
                    le.setOnFireFor(10);
                    Combat.hurt(p, w, le, 14.0F, now);
                    Combat.launch(le, new Vec3d(0, 1.3, 0));
                }
            }
            case 2 -> { // Teleport Punch
                LivingEntity t = Combat.trace(p, w, 40.0).entity();
                if (t == null || !rdy(p, Gear.SCORPION, slot, 100, now)) return;
                Vec3d behind = t.getPos().subtract(t.getRotationVec(1.0F).multiply(1.6));
                Vec3d spot = Combat.findSpot(w, behind, true);
                w.spawnParticles(ParticleTypes.LARGE_SMOKE, p.getX(), p.getY() + 1, p.getZ(), 40, 0.4, 0.8, 0.4, 0.05);
                if (spot != null) Fx.tp(w, p, spot);
                Vec3d dir = t.getPos().subtract(p.getPos());
                dir = new Vec3d(dir.x, 0, dir.z);
                dir = dir.lengthSquared() < 1.0E-4 ? look : dir.normalize();
                Combat.hurt(p, w, t, 12.0F, now);
                Combat.launch(t, dir.multiply(2.6).add(0, 0.6, 0));
                Fx.sound(w, t.getPos(), "minecraft:entity.player.attack.knockback", 1.5F, 0.6F);
            }
            default -> { }
        }
    }
}
