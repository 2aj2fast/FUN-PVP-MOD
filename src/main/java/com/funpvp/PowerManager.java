package com.funpvp;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Who has which (max 5) powers, the server tick, damage/death hooks and the original core powers. */
public final class PowerManager {
    private PowerManager() {}

    public static final int MAX_POWERS = 5;

    private static final double LASER_RANGE = 48.0;
    private static final float LASER_DAMAGE = 2.0F;   // every 4 ticks => ~10 hp/sec
    private static final int LASER_HIT_INTERVAL = 4;

    private static final ParticleEffect BEAM_RED = Fx.dust(1.0F, 0.05F, 0.05F, 1.4F);
    private static final ParticleEffect BEAM_CORE = Fx.dust(1.0F, 0.75F, 0.7F, 0.9F);

    private static final Map<UUID, Set<Ability>> POWERS = new HashMap<>();
    private static final Set<UUID> LASER = new HashSet<>();
    private static final Set<UUID> FLIGHT_ON = new HashSet<>();
    private static final Map<UUID, Integer> DASH_END = new HashMap<>();
    private static final Map<UUID, Set<UUID>> DASH_HIT = new HashMap<>();
    /** uuid -> {expiryTick, startTick, slamPower} for Hulk Leap / Ground Pound landings. */
    static final Map<UUID, int[]> LEAP = new HashMap<>();

    public static void reset() {
        POWERS.clear();
        LASER.clear();
        FLIGHT_ON.clear();
        DASH_END.clear();
        DASH_HIT.clear();
        LEAP.clear();
        Combat.reset();
    }

    public static void stopHeld(UUID id) {
        LASER.remove(id);
    }

    public static boolean has(ServerPlayerEntity p, Ability a) {
        Set<Ability> s = POWERS.get(p.getUuid());
        return s != null && s.contains(a);
    }

    public static void sync(ServerPlayerEntity p) {
        if (!ServerPlayNetworking.canSend(p, StatePayload.ID)) return;
        Set<Ability> s = POWERS.get(p.getUuid());
        String ids = s == null ? "" : s.stream().map(a -> a.id).collect(Collectors.joining(","));
        ServerPlayNetworking.send(p, new StatePayload(ids));
    }

    // ================================================================= packets from the client

    public static void handle(ServerPlayerEntity p, String action) {
        if (action.startsWith("grant:")) {
            grant(p, action.substring(6));
            return;
        }
        if (!p.isAlive() || p.isSpectator()) return;
        int now = p.getServer().getTicks();
        if (action.equals("laser_start")) {
            if (has(p, Ability.LASER)) LASER.add(p.getUuid());
        } else if (action.equals("laser_stop")) {
            LASER.remove(p.getUuid());
        } else if (action.startsWith("use:")) {
            Ability a = Ability.byId(action.substring(4));
            if (a != null && !a.passive && !a.hold && has(p, a)) use(p, a, now);
        } else if (action.startsWith("gear:")) {
            try {
                GearManager.use(p, Integer.parseInt(action.substring(5)) - 1, now);
            } catch (NumberFormatException ignored) {
                // malformed packet, ignore
            }
        }
    }

    private static void use(ServerPlayerEntity p, Ability a, int now) {
        switch (a.cat) {
            case CORE -> {
                switch (a) {
                    case FLIGHT -> toggleFlight(p);
                    case DASH -> {
                        if (Combat.ready(p, a, 25, now)) startDash(p, now, 2.6);
                    }
                    case CLAP -> clap(p, now);
                    case SMITE -> smite(p, now);
                    case SENSES -> senses(p, now);
                    default -> { }
                }
            }
            case HERO -> MorePowers.use(p, a, now);
            case ANIME -> AnimePowers.use(p, a, now);
        }
    }

    /** Secret command handler. Anything invalid, or any 6th power, silently does nothing. */
    private static void grant(ServerPlayerEntity p, String arg) {
        arg = arg.trim().toLowerCase(Locale.ROOT);
        if (arg.equals("off")) {
            revoke(p);
            MorePowers.resetScale(p);
            Combat.msg(p, "Powers cleared.");
            return;
        }
        if (arg.equals("clean")) {
            Blood.cleanAll(p.getServer());
            Combat.msg(p, "Cleaned up.");
            return;
        }
        if (arg.startsWith("gear")) {
            GearManager.give(p, arg.substring(4).trim());
            return;
        }
        Ability a = Ability.byId(arg);
        if (a == null) return;
        Set<Ability> set = POWERS.computeIfAbsent(p.getUuid(), k -> new LinkedHashSet<>());
        if (set.contains(a) || set.size() >= MAX_POWERS) return; // nothing happens
        set.add(a);
        if (a == Ability.BODY) applyBody(p);
        sync(p);
        Combat.msg(p, a.label + " (" + set.size() + "/" + MAX_POWERS + ")");
    }

    static void revoke(ServerPlayerEntity p) {
        UUID id = p.getUuid();
        POWERS.remove(id);
        LASER.remove(id);
        DASH_END.remove(id);
        DASH_HIT.remove(id);
        LEAP.remove(id);
        Combat.clearMarks(id);
        MorePowers.clear(p);
        if (FLIGHT_ON.remove(id)) restoreFlight(p);
        sync(p);
    }

    // ================================================================= ticking

    public static void tick(MinecraftServer server) {
        int now = server.getTicks();
        Combat.tick(server, now);

        if (now % 20 == 0) {
            for (Map.Entry<UUID, Set<Ability>> en : POWERS.entrySet()) {
                if (!en.getValue().contains(Ability.BODY)) continue;
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(en.getKey());
                if (p != null && p.isAlive()) applyBody(p);
            }
        }

        for (UUID id : new ArrayList<>(LASER)) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(id);
            if (p == null || !p.isAlive() || p.isSpectator() || !has(p, Ability.LASER)) {
                LASER.remove(id);
                continue;
            }
            fireLaser(p, now);
        }

        Iterator<Map.Entry<UUID, Integer>> it = DASH_END.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> en = it.next();
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(en.getKey());
            if (p == null || !p.isAlive() || now > en.getValue()) {
                it.remove();
                DASH_HIT.remove(en.getKey());
                continue;
            }
            dashTick(p, now);
        }

        Iterator<Map.Entry<UUID, int[]>> li = LEAP.entrySet().iterator();
        while (li.hasNext()) {
            Map.Entry<UUID, int[]> en = li.next();
            int[] st = en.getValue();
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(en.getKey());
            if (p == null || !p.isAlive() || now > st[0]) {
                li.remove();
                continue;
            }
            if (now >= st[1] + 3 && p.isOnGround()) {
                li.remove();
                Combat.slam(p, st[2]);
            }
        }

        MorePowers.tick(server, now);
        Blood.tick(server, now);
    }

    private static void applyBody(ServerPlayerEntity p) {
        Combat.eff(p, StatusEffects.STRENGTH, 60, 2);
        Combat.eff(p, StatusEffects.RESISTANCE, 60, 2);
        Combat.eff(p, StatusEffects.REGENERATION, 60, 1);
        Combat.eff(p, StatusEffects.JUMP_BOOST, 60, 3);
        Combat.eff(p, StatusEffects.FIRE_RESISTANCE, 60, 0);
        Combat.eff(p, StatusEffects.WATER_BREATHING, 60, 0);
        Combat.eff(p, StatusEffects.SATURATION, 60, 0);
    }

    // ================================================================= damage / death hooks

    public static boolean allowDamage(LivingEntity entity, DamageSource src, float amount) {
        if (entity instanceof ServerPlayerEntity p) {
            int now = p.getServer().getTicks();
            boolean bypass = src.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY);
            if (!bypass && Combat.isInvuln(p.getUuid(), now)) {
                ((ServerWorld) p.getWorld()).spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1.2, p.getZ(), 6, 0.4, 0.5, 0.4, 0.2);
                return false;
            }
            int[] leap = LEAP.get(p.getUuid());
            boolean leaping = leap != null && now <= leap[0];
            boolean body = has(p, Ability.BODY);
            if (src.isIn(DamageTypeTags.IS_FALL) && (leaping || body)) {
                if (!leaping && amount > 5.0F) Combat.slam(p, amount);
                return false;
            }
            if (body) {
                if (src.isIn(DamageTypeTags.IS_PROJECTILE)) {
                    ServerWorld w = (ServerWorld) p.getWorld();
                    w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1.2, p.getZ(), 10, 0.3, 0.4, 0.3, 0.2);
                    Fx.sound(w, p.getPos(), "minecraft:block.chain.hit", 0.8F, 1.8F);
                    return false;
                }
                if (src.isIn(DamageTypeTags.IS_FIRE) || src.isIn(DamageTypeTags.IS_DROWNING) || src.isIn(DamageTypeTags.IS_LIGHTNING)) {
                    return false;
                }
            }
        }
        onDamageIncoming(entity, src, amount);
        return true;
    }

    private static void onDamageIncoming(LivingEntity entity, DamageSource src, float amount) {
        if (amount <= 0.0F || !entity.isAlive()) return;
        if (entity.timeUntilRegen > 10) return; // vanilla ignores this hit
        if (!(entity.getWorld() instanceof ServerWorld w)) return;
        if (entity instanceof ArmorStandEntity) return;
        if (src.isIn(DamageTypeTags.IS_DROWNING) || src.isIn(DamageTypeTags.IS_FREEZING)) return;

        int now = w.getServer().getTicks();
        Entity attacker = src.getAttacker();

        // Super punch: melee from someone with the BODY power sends people flying
        if (attacker instanceof ServerPlayerEntity ap && has(ap, Ability.BODY)
                && src.getSource() == ap && src.isOf(DamageTypes.PLAYER_ATTACK)) {
            Combat.markSuper(entity, now);
            Vec3d look = ap.getRotationVec(1.0F);
            Vec3d kb = new Vec3d(look.x * 1.8, 0.55, look.z * 1.8);
            Combat.schedule(w.getServer(), 1, () -> Combat.launch(entity, kb)); // after vanilla knockback
            w.spawnParticles(ParticleTypes.CRIT, entity.getX(), entity.getY() + 1.0, entity.getZ(), 15, 0.3, 0.4, 0.3, 0.3);
        }
        Blood.onHit(w, entity, src, amount, Combat.isSuper(entity, now));
    }

    public static boolean allowDeath(LivingEntity entity, DamageSource src, float amount) {
        if (entity instanceof ServerPlayerEntity p && has(p, Ability.PHOENIX)
                && !src.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            POWERS.get(p.getUuid()).remove(Ability.PHOENIX);
            sync(p);
            ServerWorld w = (ServerWorld) p.getWorld();
            MinecraftServer srv = p.getServer();
            int now = srv.getTicks();
            p.setHealth(p.getMaxHealth());
            p.extinguish();
            Combat.schedule(srv, 1, () -> p.setHealth(p.getMaxHealth()));
            w.spawnParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 1.0, p.getZ(), 250, 1.2, 1.2, 1.2, 0.25);
            w.spawnParticles(ParticleTypes.LAVA, p.getX(), p.getY() + 1.0, p.getZ(), 60, 1.0, 1.0, 1.0, 0.0);
            w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 1.0, p.getZ(), 2, 1.0, 0.5, 1.0, 0.0);
            Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 1.5F, 0.6F);
            Combat.blastAt(p, w, p.getPos(), 7.0, 20.0F, 2.5, now);
            Combat.msg(p, "Phoenix Rebirth!");
            return false;
        }
        return true;
    }

    public static void afterDeath(LivingEntity entity, DamageSource src) {
        if (!(entity.getWorld() instanceof ServerWorld w)) return;
        if (!(entity instanceof ArmorStandEntity)) {
            int now = w.getServer().getTicks();
            if (Combat.isAsh(entity, now)) Blood.ash(w, entity);
            else if (Combat.isSuper(entity, now)) Blood.gib(w, entity);
            else Blood.deathPool(w, entity);
        }
        Combat.clearMarks(entity.getUuid());
        if (entity instanceof ServerPlayerEntity p) revoke(p); // powers last until death
    }

    // ================================================================= core powers

    private static void fireLaser(ServerPlayerEntity p, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Combat.Trace t = Combat.trace(p, w, LASER_RANGE);
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d start = eye.add(look.multiply(0.9)).add(0, -0.15, 0);
        Vec3d diff = t.end().subtract(start);
        double len = diff.length();
        if (len > 0.1) {
            Vec3d unit = diff.normalize();
            for (double d = (now % 2) * 0.45; d < len; d += 0.9) {
                Vec3d pt = start.add(unit.multiply(d));
                w.spawnParticles(((int) (d * 10)) % 2 == 0 ? BEAM_RED : BEAM_CORE, pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
            }
        }
        Vec3d e = t.end();
        w.spawnParticles(ParticleTypes.FLAME, e.x, e.y, e.z, 3, 0.1, 0.1, 0.1, 0.03);
        w.spawnParticles(ParticleTypes.SMOKE, e.x, e.y, e.z, 2, 0.1, 0.1, 0.1, 0.02);
        w.spawnParticles(ParticleTypes.LAVA, e.x, e.y, e.z, 1, 0.1, 0.1, 0.1, 0.0);
        if (now % 6 == 0) Fx.sound(w, p.getPos(), "minecraft:entity.blaze.burn", 0.6F, 1.8F);

        if (now % LASER_HIT_INTERVAL == 0) {
            LivingEntity target = t.entity();
            if (target != null) {
                Combat.markSuper(target, now);
                target.timeUntilRegen = 0;
                target.damage(w.getDamageSources().indirectMagic(p, p), LASER_DAMAGE);
                target.setOnFireFor(4);
            } else if (t.side() != null && now % 8 == 0) {
                Blood.scorch(w, t.end(), t.side());
            }
        }
    }

    private static void toggleFlight(ServerPlayerEntity p) {
        UUID id = p.getUuid();
        PlayerAbilities ab = p.getAbilities();
        if (FLIGHT_ON.contains(id) && ab.flying) {
            FLIGHT_ON.remove(id);
            restoreFlight(p);
            Combat.msg(p, "Flight: OFF");
        } else {
            FLIGHT_ON.add(id);
            ab.allowFlying = true;
            ab.flying = true;
            ab.setFlySpeed(0.12F);
            p.sendAbilitiesUpdate();
            Combat.launch(p, p.getVelocity().add(0, 0.5, 0));
            Combat.msg(p, "Flight: ON (hold forward to fly where you look, sprint = faster)");
        }
    }

    private static void restoreFlight(ServerPlayerEntity p) {
        PlayerAbilities ab = p.getAbilities();
        boolean allow = p.isCreative() || p.isSpectator();
        ab.allowFlying = allow;
        if (!allow) ab.flying = false;
        ab.setFlySpeed(0.05F);
        p.sendAbilitiesUpdate();
    }

    /** Launches the player forward; anything they crash into gets hit. Used by Dash, Storm Flight, Shield Charge. */
    static void startDash(ServerPlayerEntity p, int now, double speed) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Combat.launch(p, p.getRotationVec(1.0F).multiply(speed));
        DASH_END.put(p.getUuid(), now + 12);
        DASH_HIT.put(p.getUuid(), new HashSet<>());
        w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1.0, p.getZ(), 1, 0, 0, 0, 0);
        Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 0.6F, 1.6F);
    }

    private static void dashTick(ServerPlayerEntity p, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Set<UUID> hit = DASH_HIT.get(p.getUuid());
        if (hit == null) return;
        w.spawnParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.9, p.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
        Vec3d look = p.getRotationVec(1.0F);
        for (LivingEntity le : Combat.livingIn(w, p, p.getBoundingBox().expand(1.4))) {
            if (!hit.add(le.getUuid())) continue;
            Combat.hurt(p, w, le, 10.0F, now);
            Combat.launch(le, new Vec3d(look.x * 2.5, 0.5, look.z * 2.5));
        }
    }

    private static void clap(ServerPlayerEntity p, int now) {
        if (!Combat.ready(p, Ability.CLAP, 40, now)) return;
        ServerWorld w = (ServerWorld) p.getWorld();
        w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 0.5, p.getZ(), 1, 0, 0, 0, 0);
        Fx.ring(w, ParticleTypes.CLOUD, p.getPos().add(0, 0.3, 0), 4.5, 48);
        Fx.sound(w, p.getPos(), "minecraft:entity.warden.sonic_boom", 1.2F, 1.0F);
        Combat.shockwave(p, w, 9.0, 8.0F, 1.6, now);
    }

    private static void smite(ServerPlayerEntity p, int now) {
        if (!Combat.ready(p, Ability.SMITE, 50, now)) return;
        ServerWorld w = (ServerWorld) p.getWorld();
        Combat.strike(p, w, Combat.trace(p, w, 100.0).end(), now);
    }

    private static void senses(ServerPlayerEntity p, int now) {
        if (!Combat.ready(p, Ability.SENSES, 100, now)) return;
        String[] names = {"E", "SE", "S", "SW", "W", "NW", "N", "NE"};
        List<String> parts = new ArrayList<>();
        for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList()) {
            if (o == p || !o.isAlive()) continue;
            if (o.getWorld() != p.getWorld()) {
                parts.add(o.getName().getString() + " (other dimension)");
                continue;
            }
            double dx = o.getX() - p.getX();
            double dz = o.getZ() - p.getZ();
            int idx = (int) Math.round(Math.toDegrees(Math.atan2(dz, dx)) / 45.0);
            idx = ((idx % 8) + 8) % 8;
            parts.add(String.format(Locale.ROOT, "%s - %dm %s (%.0f hp)", o.getName().getString(),
                    (int) Math.sqrt(dx * dx + dz * dz), names[idx], o.getHealth()));
            o.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 100, 0, false, false, false));
        }
        Combat.msg(p, parts.isEmpty() ? "You hear nothing but the wind..." : String.join("  |  ", parts));
    }
}
