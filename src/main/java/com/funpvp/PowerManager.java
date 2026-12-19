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
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Server-side brain: who has which powers, and what every power actually does. */
public final class PowerManager {
    private PowerManager() {}

    // ---- tuning knobs ----
    private static final double LASER_RANGE = 48.0;
    private static final float LASER_DAMAGE = 2.0F;   // per hit...
    private static final int LASER_HIT_INTERVAL = 4;  // ...every 4 ticks  => ~10 hp/sec (kills a full-health player in ~2 s)
    private static final int DASH_COOLDOWN = 25;
    private static final int CLAP_COOLDOWN = 40;
    private static final int SMITE_COOLDOWN = 50;
    private static final int SENSES_COOLDOWN = 100;

    private static final ParticleEffect BEAM_RED = new DustParticleEffect(new Vector3f(1.0F, 0.05F, 0.05F), 1.4F);
    private static final ParticleEffect BEAM_CORE = new DustParticleEffect(new Vector3f(1.0F, 0.75F, 0.7F), 0.9F);

    private static final Map<UUID, Integer> POWERS = new HashMap<>();
    private static final Set<UUID> LASER = new HashSet<>();
    private static final Set<UUID> FLIGHT_ON = new HashSet<>();
    private static final Map<String, Integer> COOLDOWNS = new HashMap<>();
    private static final Map<UUID, Integer> DASH_END = new HashMap<>();
    private static final Map<UUID, Set<UUID>> DASH_HIT = new HashMap<>();
    private static final Map<UUID, Integer> SUPER_MARK = new HashMap<>();
    private static final List<Runnable> LATER = new ArrayList<>();

    public static void reset() {
        POWERS.clear();
        LASER.clear();
        FLIGHT_ON.clear();
        COOLDOWNS.clear();
        DASH_END.clear();
        DASH_HIT.clear();
        SUPER_MARK.clear();
        LATER.clear();
    }

    public static void stopHeld(UUID id) {
        LASER.remove(id);
    }

    public static boolean has(ServerPlayerEntity p, int bit) {
        return (POWERS.getOrDefault(p.getUuid(), 0) & bit) != 0;
    }

    public static void sync(ServerPlayerEntity p) {
        if (ServerPlayNetworking.canSend(p, StatePayload.ID)) {
            ServerPlayNetworking.send(p, new StatePayload(POWERS.getOrDefault(p.getUuid(), 0)));
        }
    }

    private static void msg(ServerPlayerEntity p, String s) {
        p.sendMessage(Text.literal(s).formatted(Formatting.DARK_RED), true);
    }

    // ================================================================= packets from the client

    public static void handle(ServerPlayerEntity p, String action) {
        if (!p.isAlive() || p.isSpectator()) return;
        int now = p.getServer().getTicks();
        switch (action) {
            case "laser_start" -> {
                if (has(p, Powers.LASER)) LASER.add(p.getUuid());
            }
            case "laser_stop" -> LASER.remove(p.getUuid());
            case "flight" -> toggleFlight(p);
            case "dash" -> dash(p, now);
            case "clap" -> clap(p, now);
            case "smite" -> smite(p, now);
            case "senses" -> senses(p, now);
            default -> {
                if (action.startsWith("grant:")) grant(p, action.substring(6));
            }
        }
    }

    private static void grant(ServerPlayerEntity p, String arg) {
        arg = arg.trim().toLowerCase(Locale.ROOT);
        if (arg.equals("off")) {
            revoke(p);
            msg(p, "You feel ordinary again...");
            return;
        }
        if (arg.equals("clean")) {
            Blood.cleanAll(p.getServer());
            msg(p, "Cleaned up the mess.");
            return;
        }
        int bits = arg.equals("all") ? Powers.ALL : Powers.byName(arg);
        if (bits == 0) {
            msg(p, "Unknown power. Try: all, off, clean, " + Powers.NAMES);
            return;
        }
        POWERS.merge(p.getUuid(), bits, (a, b) -> a | b);
        if ((bits & Powers.BODY) != 0) applyBody(p);
        sync(p);
        ServerWorld w = (ServerWorld) p.getWorld();
        w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1.0, p.getZ(), 1, 0, 0, 0, 0);
        msg(p, arg.equals("all") ? "You are the strongest there is." : "Power unlocked: " + arg + " (lasts until you die)");
    }

    private static void revoke(ServerPlayerEntity p) {
        UUID id = p.getUuid();
        POWERS.remove(id);
        LASER.remove(id);
        DASH_END.remove(id);
        DASH_HIT.remove(id);
        if (FLIGHT_ON.remove(id)) restoreFlight(p);
        sync(p);
    }

    // ================================================================= ticking

    public static void tick(MinecraftServer server) {
        int now = server.getTicks();

        if (!LATER.isEmpty()) {
            List<Runnable> todo = new ArrayList<>(LATER);
            LATER.clear();
            for (Runnable r : todo) r.run();
        }

        if (now % 20 == 0) {
            for (Map.Entry<UUID, Integer> en : POWERS.entrySet()) {
                if ((en.getValue() & Powers.BODY) == 0) continue;
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(en.getKey());
                if (p != null && p.isAlive()) applyBody(p);
            }
        }

        for (UUID id : new ArrayList<>(LASER)) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(id);
            if (p == null || !p.isAlive() || p.isSpectator() || !has(p, Powers.LASER)) {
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

        Blood.tick(server, now);
        if (now % 200 == 0) SUPER_MARK.values().removeIf(t -> now - t > 100);
    }

    private static void applyBody(ServerPlayerEntity p) {
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, 60, 2, true, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 60, 2, true, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 1, true, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, 60, 3, true, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 60, 0, true, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.WATER_BREATHING, 60, 0, true, false, false));
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SATURATION, 60, 0, true, false, false));
    }

    // ================================================================= damage hooks

    public static boolean allowDamage(LivingEntity entity, DamageSource src, float amount) {
        if (entity instanceof ServerPlayerEntity p && has(p, Powers.BODY)) {
            if (src.isIn(DamageTypeTags.IS_FALL)) {
                if (amount > 5.0F) slam(p, amount);
                return false;
            }
            if (src.isIn(DamageTypeTags.IS_PROJECTILE)) {
                ServerWorld w = (ServerWorld) p.getWorld();
                w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1.2, p.getZ(), 10, 0.3, 0.4, 0.3, 0.2);
                Fx.cmd(w, p.getPos(), "playsound minecraft:block.chain.hit hostile @a[distance=..24] ~ ~ ~ 0.8 1.8");
                return false;
            }
            if (src.isIn(DamageTypeTags.IS_FIRE) || src.isIn(DamageTypeTags.IS_DROWNING) || src.isIn(DamageTypeTags.IS_LIGHTNING)) {
                return false;
            }
        }
        onDamageIncoming(entity, src, amount);
        return true;
    }

    private static void onDamageIncoming(LivingEntity entity, DamageSource src, float amount) {
        if (amount <= 0.0F || !entity.isAlive()) return;
        if (entity.timeUntilRegen > 10) return; // still in invulnerability frames, vanilla ignores this hit
        if (!(entity.getWorld() instanceof ServerWorld w)) return;
        if (entity instanceof ArmorStandEntity) return;
        if (src.isIn(DamageTypeTags.IS_DROWNING) || src.isIn(DamageTypeTags.IS_FREEZING)) return;

        int now = w.getServer().getTicks();
        Entity attacker = src.getAttacker();

        // Super punch: melee hits from someone with the BODY power send people flying
        if (attacker instanceof ServerPlayerEntity ap && has(ap, Powers.BODY)
                && src.getSource() == ap && src.isOf(DamageTypes.PLAYER_ATTACK)) {
            markSuper(entity, now);
            Vec3d look = ap.getRotationVec(1.0F);
            Vec3d kb = new Vec3d(look.x * 1.8, 0.55, look.z * 1.8);
            LATER.add(() -> launch(entity, kb)); // runs after vanilla knockback so it isn't overwritten
            w.spawnParticles(ParticleTypes.CRIT, entity.getX(), entity.getY() + 1.0, entity.getZ(), 15, 0.3, 0.4, 0.3, 0.3);
        }

        Blood.onHit(w, entity, src, amount, isSuper(entity, now));
    }

    public static void afterDeath(LivingEntity entity, DamageSource src) {
        if (!(entity.getWorld() instanceof ServerWorld w)) return;
        if (!(entity instanceof ArmorStandEntity)) {
            int now = w.getServer().getTicks();
            if (isSuper(entity, now)) Blood.gib(w, entity);
            else Blood.deathPool(w, entity);
        }
        if (entity instanceof ServerPlayerEntity p) {
            revoke(p); // powers last until death
        }
        SUPER_MARK.remove(entity.getUuid());
    }

    private static void markSuper(Entity e, int now) {
        SUPER_MARK.put(e.getUuid(), now);
    }

    private static boolean isSuper(Entity e, int now) {
        Integer t = SUPER_MARK.get(e.getUuid());
        return t != null && now - t <= 40;
    }

    // ================================================================= abilities

    private record Trace(Vec3d end, LivingEntity entity, double dist, Direction side) {}

    private static Trace trace(ServerPlayerEntity p, ServerWorld w, double range) {
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d far = eye.add(look.multiply(range));
        BlockHitResult bh = w.raycast(new RaycastContext(eye, far, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, p));
        Vec3d end = bh.getType() == HitResult.Type.MISS ? far : bh.getPos();
        Direction side = bh.getType() == HitResult.Type.BLOCK ? bh.getSide() : null;
        double best = eye.distanceTo(end);
        LivingEntity hit = null;

        Box box = p.getBoundingBox().stretch(look.multiply(best)).expand(1.0);
        for (Entity e : w.getOtherEntities(p, box, en -> en instanceof LivingEntity x && x.isAlive() && !x.isSpectator())) {
            Optional<Vec3d> r = e.getBoundingBox().expand(0.3).raycast(eye, end);
            if (r.isPresent()) {
                double d = eye.distanceTo(r.get());
                if (d < best) {
                    best = d;
                    hit = (LivingEntity) e;
                    end = r.get();
                    side = null;
                }
            }
        }
        return new Trace(end, hit, best, side);
    }

    private static void fireLaser(ServerPlayerEntity p, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Trace t = trace(p, w, LASER_RANGE);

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

        if (now % 6 == 0) {
            Fx.cmd(w, p.getPos(), "playsound minecraft:entity.blaze.burn hostile @a[distance=..32] ~ ~ ~ 0.6 1.8");
        }

        if (now % LASER_HIT_INTERVAL == 0) {
            LivingEntity target = t.entity();
            if (target != null) {
                markSuper(target, now);
                target.timeUntilRegen = 0; // let every pulse count
                target.damage(w.getDamageSources().indirectMagic(p, p), LASER_DAMAGE);
                target.setOnFireFor(4);
            } else if (t.side() != null && now % 8 == 0) {
                Blood.scorch(w, t.end(), t.side());
            }
        }
    }

    private static void toggleFlight(ServerPlayerEntity p) {
        if (!has(p, Powers.FLIGHT)) return;
        UUID id = p.getUuid();
        PlayerAbilities ab = p.getAbilities();
        if (FLIGHT_ON.contains(id) && ab.flying) {
            FLIGHT_ON.remove(id);
            restoreFlight(p);
            msg(p, "Flight: OFF");
        } else {
            FLIGHT_ON.add(id);
            ab.allowFlying = true;
            ab.flying = true;
            ab.setFlySpeed(0.12F);
            p.sendAbilitiesUpdate();
            launch(p, p.getVelocity().add(0, 0.5, 0));
            msg(p, "Flight: ON  (hold W to fly where you look, Ctrl to go faster)");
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

    private static boolean ready(ServerPlayerEntity p, String name, int cooldown, int now) {
        String k = p.getUuid() + name;
        Integer next = COOLDOWNS.get(k);
        if (next != null && now < next) return false;
        COOLDOWNS.put(k, now + cooldown);
        return true;
    }

    private static void dash(ServerPlayerEntity p, int now) {
        if (!has(p, Powers.DASH) || !ready(p, "dash", DASH_COOLDOWN, now)) return;
        ServerWorld w = (ServerWorld) p.getWorld();
        launch(p, p.getRotationVec(1.0F).multiply(2.6));
        DASH_END.put(p.getUuid(), now + 12);
        DASH_HIT.put(p.getUuid(), new HashSet<>());
        w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1.0, p.getZ(), 1, 0, 0, 0, 0);
        Fx.cmd(w, p.getPos(), "playsound minecraft:entity.generic.explode hostile @a[distance=..40] ~ ~ ~ 0.6 1.6");
    }

    private static void dashTick(ServerPlayerEntity p, int now) {
        ServerWorld w = (ServerWorld) p.getWorld();
        Set<UUID> hit = DASH_HIT.get(p.getUuid());
        if (hit == null) return;
        w.spawnParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.9, p.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
        Vec3d look = p.getRotationVec(1.0F);
        for (Entity e : w.getOtherEntities(p, p.getBoundingBox().expand(1.4),
                en -> en instanceof LivingEntity x && x.isAlive() && !x.isSpectator())) {
            if (!hit.add(e.getUuid())) continue;
            LivingEntity le = (LivingEntity) e;
            markSuper(le, now);
            le.timeUntilRegen = 0;
            le.damage(w.getDamageSources().playerAttack(p), 10.0F);
            launch(le, new Vec3d(look.x * 2.5, 0.5, look.z * 2.5));
        }
    }

    private static void clap(ServerPlayerEntity p, int now) {
        if (!has(p, Powers.CLAP) || !ready(p, "clap", CLAP_COOLDOWN, now)) return;
        ServerWorld w = (ServerWorld) p.getWorld();
        w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 0.5, p.getZ(), 1, 0, 0, 0, 0);
        for (int i = 0; i < 48; i++) {
            double a = i * (Math.PI * 2 / 48);
            w.spawnParticles(ParticleTypes.CLOUD, p.getX() + Math.cos(a) * 4.5, p.getY() + 0.3, p.getZ() + Math.sin(a) * 4.5,
                    1, 0, 0.05, 0, 0.08);
        }
        Fx.cmd(w, p.getPos(), "playsound minecraft:entity.warden.sonic_boom hostile @a[distance=..48] ~ ~ ~ 1.2 1.0");
        shockwave(p, w, 9.0, 8.0F, 1.6, now);
    }

    private static void slam(ServerPlayerEntity p, float fallDmg) {
        ServerWorld w = (ServerWorld) p.getWorld();
        int now = w.getServer().getTicks();
        double radius = Math.min(12.0, 3.0 + fallDmg * 0.6);
        w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 0.3, p.getZ(), 1, 0, 0, 0, 0);
        for (int i = 0; i < 40; i++) {
            double a = i * (Math.PI * 2 / 40);
            w.spawnParticles(ParticleTypes.CLOUD, p.getX() + Math.cos(a) * radius * 0.5, p.getY() + 0.2,
                    p.getZ() + Math.sin(a) * radius * 0.5, 1, 0, 0.05, 0, 0.1);
        }
        Fx.cmd(w, p.getPos(), "playsound minecraft:entity.generic.explode hostile @a[distance=..48] ~ ~ ~ 1.0 0.7");
        shockwave(p, w, radius, Math.min(20.0F, fallDmg * 1.2F), 1.4, now);
    }

    private static void shockwave(ServerPlayerEntity p, ServerWorld w, double radius, float damage, double kb, int now) {
        Vec3d c = p.getPos();
        Box box = new Box(c, c).expand(radius);
        for (Entity e : w.getOtherEntities(p, box, en -> en instanceof LivingEntity x && x.isAlive() && !x.isSpectator())) {
            double dist = e.getPos().distanceTo(c);
            if (dist > radius) continue;
            LivingEntity le = (LivingEntity) e;
            Vec3d dir = new Vec3d(e.getX() - c.x, 0, e.getZ() - c.z);
            dir = dir.lengthSquared() < 1.0E-4 ? new Vec3d(0, 0, 1) : dir.normalize();
            double fall = 1.0 - dist / radius;
            markSuper(le, now);
            le.timeUntilRegen = 0;
            le.damage(w.getDamageSources().playerAttack(p), (float) (damage * (0.4 + 0.6 * fall)));
            launch(le, dir.multiply(kb * (0.5 + fall)).add(0, 0.5 + 0.6 * fall, 0));
        }
    }

    private static void smite(ServerPlayerEntity p, int now) {
        if (!has(p, Powers.SMITE) || !ready(p, "smite", SMITE_COOLDOWN, now)) return;
        ServerWorld w = (ServerWorld) p.getWorld();
        Trace t = trace(p, w, 100.0);
        Vec3d pos = t.end();
        Box box = new Box(pos, pos).expand(4.0);
        for (Entity e : w.getOtherEntities(p, box, en -> en instanceof LivingEntity x && x.isAlive() && !x.isSpectator())) {
            markSuper(e, now);
        }
        Fx.cmd(w, pos, String.format(Locale.ROOT, "summon minecraft:lightning_bolt %.3f %.3f %.3f", pos.x, pos.y, pos.z));
        for (Entity e : w.getOtherEntities(p, box, en -> en instanceof LivingEntity x && x.isAlive() && !x.isSpectator())) {
            LivingEntity le = (LivingEntity) e;
            le.timeUntilRegen = 0;
            le.damage(w.getDamageSources().lightningBolt(), 8.0F);
        }
    }

    private static void senses(ServerPlayerEntity p, int now) {
        if (!has(p, Powers.SENSES) || !ready(p, "senses", SENSES_COOLDOWN, now)) return;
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
        msg(p, parts.isEmpty() ? "You hear nothing but the wind..." : String.join("  |  ", parts));
    }

    // ================================================================= util

    public static void launch(LivingEntity e, Vec3d v) {
        e.setVelocity(v);
        e.velocityModified = true;
        if (e instanceof ServerPlayerEntity sp) {
            sp.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(sp));
        }
    }
}
