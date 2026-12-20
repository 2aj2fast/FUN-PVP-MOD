package com.funpvp;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Shared building blocks for every power and gear skill: scheduler, cooldowns, damage, projectiles, dashes... */
public final class Combat {
    private Combat() {}

    public static final Random RNG = new Random();
    /** Set to false if you don't want Hollow Purple & co. to delete terrain. */
    public static final boolean ERASE_BLOCKS = true;

    private static final Map<UUID, Integer> SUPER = new HashMap<>();
    private static final Map<UUID, Integer> ASH = new HashMap<>();
    private static final Map<UUID, Integer> INVULN = new HashMap<>();
    private static final Map<String, Integer> COOLDOWNS = new HashMap<>();
    private static final Map<UUID, ArrayDeque<Snap>> HISTORY = new HashMap<>();

    private record Task(int at, Runnable action) {}
    private static final List<Task> TASKS = new ArrayList<>();

    public record Snap(double x, double y, double z, float hp, int tick, String dim) {}
    public record Trace(Vec3d end, LivingEntity entity, double dist, Direction side) {}

    public static void reset() {
        SUPER.clear();
        ASH.clear();
        INVULN.clear();
        COOLDOWNS.clear();
        HISTORY.clear();
        TASKS.clear();
    }

    // ------------------------------------------------------------ scheduler

    public static void schedule(MinecraftServer s, int delay, Runnable r) {
        TASKS.add(new Task(s.getTicks() + Math.max(1, delay), r));
    }

    public static void repeat(MinecraftServer s, int interval, int times, IntConsumer action) {
        for (int i = 0; i < times; i++) {
            final int k = i;
            schedule(s, interval * i, () -> action.accept(k));
        }
    }

    public static void tick(MinecraftServer server, int now) {
        if (!TASKS.isEmpty()) {
            List<Task> due = new ArrayList<>();
            Iterator<Task> it = TASKS.iterator();
            while (it.hasNext()) {
                Task t = it.next();
                if (t.at() <= now) {
                    due.add(t);
                    it.remove();
                }
            }
            for (Task t : due) {
                try {
                    t.action().run();
                } catch (RuntimeException ex) {
                    // a broken task must never kill the server tick
                }
            }
        }
        if (now % 5 == 0) {
            for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
                if (!p.isAlive()) continue;
                ArrayDeque<Snap> q = HISTORY.computeIfAbsent(p.getUuid(), k -> new ArrayDeque<>());
                q.addLast(new Snap(p.getX(), p.getY(), p.getZ(), p.getHealth(), now,
                        p.getWorld().getRegistryKey().getValue().toString()));
                while (q.size() > 48) q.pollFirst();
            }
        }
        if (now % 200 == 0) {
            SUPER.values().removeIf(t -> now > t + 60);
            ASH.values().removeIf(t -> now > t + 60);
            INVULN.values().removeIf(t -> now > t + 60);
        }
    }

    // ------------------------------------------------------------ misc state

    public static void msg(ServerPlayerEntity p, String s) {
        p.sendMessage(Text.literal(s).formatted(Formatting.DARK_RED), true);
    }

    public static boolean ready(ServerPlayerEntity p, Ability a, int cd, int now) {
        return ready(p, a.id, a.label, cd, now);
    }

    public static boolean ready(ServerPlayerEntity p, String key, String label, int cd, int now) {
        String k = p.getUuid() + key;
        Integer next = COOLDOWNS.get(k);
        if (next != null && now < next) {
            msg(p, label + " recharging: " + String.format(Locale.ROOT, "%.1f", (next - now) / 20.0) + "s");
            return false;
        }
        COOLDOWNS.put(k, now + cd);
        return true;
    }

    public static void markSuper(Entity e, int now) {
        markSuperFor(e, now, 40);
    }

    public static void markSuperFor(Entity e, int now, int ticks) {
        SUPER.merge(e.getUuid(), now + ticks, Math::max);
    }

    public static boolean isSuper(Entity e, int now) {
        Integer t = SUPER.get(e.getUuid());
        return t != null && now <= t;
    }

    public static void markAsh(Entity e, int now, int ticks) {
        ASH.merge(e.getUuid(), now + ticks, Math::max);
        markSuperFor(e, now, ticks);
    }

    public static boolean isAsh(Entity e, int now) {
        Integer t = ASH.get(e.getUuid());
        return t != null && now <= t;
    }

    public static void clearMarks(UUID id) {
        SUPER.remove(id);
        ASH.remove(id);
        INVULN.remove(id);
    }

    public static void invuln(UUID id, int until) {
        INVULN.merge(id, until, Math::max);
    }

    public static boolean isInvuln(UUID id, int now) {
        Integer t = INVULN.get(id);
        return t != null && now <= t;
    }

    public static void eff(LivingEntity e, RegistryEntry<StatusEffect> type, int dur, int amp) {
        e.addStatusEffect(new StatusEffectInstance(type, dur, amp, true, false, false));
    }

    public static void effVis(LivingEntity e, RegistryEntry<StatusEffect> type, int dur, int amp) {
        e.addStatusEffect(new StatusEffectInstance(type, dur, amp, false, true, true));
    }

    // ------------------------------------------------------------ targeting

    public static List<LivingEntity> livingIn(ServerWorld w, Entity except, Box box) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : w.getOtherEntities(except, box, en -> en instanceof LivingEntity x && x.isAlive() && !x.isSpectator())) {
            out.add((LivingEntity) e);
        }
        return out;
    }

    public static List<LivingEntity> nearby(ServerWorld w, Entity p, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity le : livingIn(w, p, p.getBoundingBox().expand(radius))) {
            if (le.distanceTo(p) <= radius) out.add(le);
        }
        return out;
    }

    public static List<LivingEntity> cone(ServerPlayerEntity p, ServerWorld w, double range, double minDot) {
        List<LivingEntity> out = new ArrayList<>();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        for (LivingEntity le : livingIn(w, p, p.getBoundingBox().expand(range))) {
            Vec3d to = le.getPos().add(0, le.getHeight() * 0.5, 0).subtract(eye);
            double d = to.length();
            if (d > range || d < 0.01) continue;
            if (to.normalize().dotProduct(look) >= minDot) out.add(le);
        }
        return out;
    }

    public static LivingEntity nearest(List<LivingEntity> list, Entity from) {
        LivingEntity best = null;
        double bd = Double.MAX_VALUE;
        for (LivingEntity le : list) {
            double d = le.squaredDistanceTo(from);
            if (d < bd) {
                bd = d;
                best = le;
            }
        }
        return best;
    }

    public static Trace trace(ServerPlayerEntity p, ServerWorld w, double range) {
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
        for (LivingEntity le : livingIn(w, p, box)) {
            java.util.Optional<Vec3d> r = le.getBoundingBox().expand(0.3).raycast(eye, end);
            if (r.isPresent()) {
                double d = eye.distanceTo(r.get());
                if (d < best) {
                    best = d;
                    hit = le;
                    end = r.get();
                    side = null;
                }
            }
        }
        return new Trace(end, hit, best, side);
    }

    public static Vec3d groundAt(ServerWorld w, Entity ctx, double x, double y, double z) {
        BlockHitResult h = w.raycast(new RaycastContext(new Vec3d(x, y + 8, z), new Vec3d(x, y - 24, z),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, ctx));
        return h.getType() == HitResult.Type.BLOCK ? h.getPos() : new Vec3d(x, y, z);
    }

    /** Finds a standable spot (feet position) near d, or null. */
    public static Vec3d findSpot(ServerWorld w, Vec3d d, boolean floorHit) {
        BlockPos base = BlockPos.ofFloored(d.x, floorHit ? d.y : d.y - 1.0, d.z);
        int[] offs = {0, 1, -1, 2, -2};
        for (int o : offs) {
            BlockPos feet = base.up(o);
            if (w.getBlockState(feet).getCollisionShape(w, feet).isEmpty()
                    && w.getBlockState(feet.up()).getCollisionShape(w, feet.up()).isEmpty()) {
                return new Vec3d(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
            }
        }
        return null;
    }

    // ------------------------------------------------------------ damage + movement

    public static void hurt(ServerPlayerEntity p, ServerWorld w, LivingEntity t, float dmg, int now) {
        markSuper(t, now);
        t.timeUntilRegen = 0;
        t.damage(w.getDamageSources().indirectMagic(p, p), dmg);
    }

    public static void kill(ServerPlayerEntity p, ServerWorld w, LivingEntity t, int now) {
        markSuperFor(t, now, 100);
        t.timeUntilRegen = 0;
        t.damage(w.getDamageSources().indirectMagic(p, p), 5000.0F);
    }

    public static void launch(LivingEntity e, Vec3d v) {
        e.setVelocity(v);
        e.velocityModified = true;
        if (e instanceof ServerPlayerEntity sp) {
            sp.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(sp));
        }
    }

    public static void line(ServerWorld w, ParticleEffect fx, Vec3d a, Vec3d b, double step) {
        Vec3d d = b.subtract(a);
        double len = d.length();
        if (len < 0.01) return;
        Vec3d u = d.multiply(1.0 / len);
        for (double t = 0; t < len; t += step) {
            Vec3d q = a.add(u.multiply(t));
            w.spawnParticles(fx, q.x, q.y, q.z, 1, 0, 0, 0, 0);
        }
    }

    public static void aura(ServerPlayerEntity p, int ticks, int interval, ParticleEffect a, ParticleEffect b) {
        MinecraftServer s = p.getServer();
        repeat(s, interval, Math.max(1, ticks / interval), i -> {
            if (!p.isAlive()) return;
            ServerWorld w = (ServerWorld) p.getWorld();
            w.spawnParticles(a, p.getX(), p.getY() + 1.0, p.getZ(), 10, 0.45, 0.9, 0.45, 0.02);
            if (b != null) w.spawnParticles(b, p.getX(), p.getY() + 1.0, p.getZ(), 4, 0.4, 0.8, 0.4, 0.05);
        });
    }

    public static void blastAt(ServerPlayerEntity p, ServerWorld w, Vec3d at, double radius, float dmg, double kb, int now) {
        for (LivingEntity le : livingIn(w, p, new Box(at, at).expand(radius))) {
            double dist = le.getPos().add(0, le.getHeight() * 0.5, 0).distanceTo(at);
            if (dist > radius) continue;
            double fall = 1.0 - dist / radius;
            Vec3d dir = new Vec3d(le.getX() - at.x, 0, le.getZ() - at.z);
            dir = dir.lengthSquared() < 1.0E-4 ? new Vec3d(0, 0, 1) : dir.normalize();
            hurt(p, w, le, (float) (dmg * (0.4 + 0.6 * fall)), now);
            launch(le, dir.multiply(kb * (0.5 + fall)).add(0, 0.4 + 0.5 * fall, 0));
        }
    }

    public static void shockwave(ServerPlayerEntity p, ServerWorld w, double radius, float dmg, double kb, int now) {
        blastAt(p, w, p.getPos(), radius, dmg, kb, now);
    }

    public static void slam(ServerPlayerEntity p, float power) {
        ServerWorld w = (ServerWorld) p.getWorld();
        int now = w.getServer().getTicks();
        double radius = Math.min(13.0, 3.0 + power * 0.6);
        w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 0.3, p.getZ(), 1, 0, 0, 0, 0);
        Fx.ring(w, ParticleTypes.CLOUD, p.getPos().add(0, 0.2, 0), radius * 0.5, 40);
        Fx.sound(w, p.getPos(), "minecraft:entity.generic.explode", 1.0F, 0.7F);
        shockwave(p, w, radius, Math.min(22.0F, power * 1.2F), 1.4, now);
    }

    /** Blast at the end of a straight beam from the player's eyes. */
    public static void beamBlast(ServerPlayerEntity p, ServerWorld w, ParticleEffect beam, float dmg, double radius,
                                 double kb, double range, int now) {
        Trace t = trace(p, w, range);
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d start = eye.add(look.multiply(0.9)).add(0, -0.15, 0);
        line(w, beam, start, t.end(), 0.3);
        Vec3d e = t.end();
        w.spawnParticles(ParticleTypes.EXPLOSION, e.x, e.y, e.z, 3, 0.4, 0.4, 0.4, 0.0);
        w.spawnParticles(ParticleTypes.FLASH, e.x, e.y, e.z, 1, 0, 0, 0, 0);
        Fx.sound(w, e, "minecraft:entity.generic.explode", 1.0F, 1.3F);
        blastAt(p, w, e, radius, dmg, kb, now);
    }

    /** A travelling projectile / beam head that hurts everything it passes through. */
    public static void wave(ServerPlayerEntity p, ServerWorld w, Vec3d start, Vec3d dir, double speed, int steps,
                            double radius, float dmg, double kb, ParticleEffect core, ParticleEffect glow,
                            boolean erase, int eraseR, Consumer<LivingEntity> onHit) {
        MinecraftServer s = w.getServer();
        Vec3d unit = dir.normalize();
        Set<UUID> hit = new HashSet<>();
        boolean[] done = {false};
        for (int i = 0; i < steps; i++) {
            final int k = i;
            schedule(s, i + 1, () -> {
                if (done[0]) return;
                int now = s.getTicks();
                Vec3d pos = start.add(unit.multiply(speed * (k + 1)));
                boolean eraseNow = erase && ERASE_BLOCKS;
                if (eraseNow) {
                    eraseBlocks(w, pos, eraseR);
                } else {
                    BlockPos bp = BlockPos.ofFloored(pos);
                    if (!w.getBlockState(bp).getCollisionShape(w, bp).isEmpty()) {
                        done[0] = true;
                        w.spawnParticles(ParticleTypes.EXPLOSION, pos.x, pos.y, pos.z, 2, 0.3, 0.3, 0.3, 0);
                        blastAt(p, w, pos, radius + 1.0, dmg * 0.4F, kb * 0.5, now);
                        return;
                    }
                }
                w.spawnParticles(core, pos.x, pos.y, pos.z, 8, radius * 0.25, radius * 0.25, radius * 0.25, 0.0);
                if (glow != null) w.spawnParticles(glow, pos.x, pos.y, pos.z, 6, radius * 0.5, radius * 0.5, radius * 0.5, 0.02);
                for (LivingEntity le : livingIn(w, p, new Box(pos, pos).expand(radius))) {
                    if (hit.add(le.getUuid())) {
                        hurt(p, w, le, dmg, now);
                        launch(le, unit.multiply(kb).add(0, 0.35, 0));
                        if (onHit != null) onHit.accept(le);
                    }
                }
            });
        }
    }

    public static void eraseBlocks(ServerWorld w, Vec3d c, int r) {
        BlockPos o = BlockPos.ofFloored(c);
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + y * y + z * z > r * r) continue;
                    BlockPos bp = o.add(x, y, z);
                    BlockState st = w.getBlockState(bp);
                    if (st.isAir() || st.getHardness(w, bp) < 0) continue;
                    w.setBlockState(bp, Blocks.AIR.getDefaultState(), 3);
                }
            }
        }
    }

    /** Instant dash along the look direction, hitting everything on the way. */
    public static void dashStrike(ServerPlayerEntity p, ServerWorld w, double dist, float dmg, double kb,
                                  ParticleEffect trail, int now) {
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0F);
        Vec3d far = eye.add(look.multiply(dist));
        BlockHitResult bh = w.raycast(new RaycastContext(eye, far, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, p));
        Vec3d end = bh.getType() == HitResult.Type.MISS ? far : bh.getPos().subtract(look.multiply(0.9));
        Box box = p.getBoundingBox().stretch(look.multiply(dist)).expand(1.5);
        for (LivingEntity le : livingIn(w, p, box)) {
            if (le.getBoundingBox().expand(0.9).raycast(eye, end).isPresent()) {
                hurt(p, w, le, dmg, now);
                launch(le, new Vec3d(look.x * kb, 0.45, look.z * kb));
            }
        }
        line(w, trail, p.getPos().add(0, 1.0, 0), end.add(0, -0.6, 0), 0.3);
        Fx.tp(w, p, new Vec3d(end.x, end.y - 1.62, end.z));
        w.spawnParticles(ParticleTypes.EXPLOSION, end.x, end.y - 0.5, end.z, 1, 0, 0, 0, 0);
    }

    /** A flurry of hits on one target, then a finisher. */
    public static void combo(ServerPlayerEntity p, ServerWorld w, LivingEntity t, int hits, int interval, float dmg,
                             ParticleEffect fx, Runnable finisher) {
        MinecraftServer s = w.getServer();
        markSuperFor(t, s.getTicks(), hits * interval + 80);
        repeat(s, interval, hits, i -> {
            if (!t.isAlive() || !p.isAlive()) return;
            Vec3d c = t.getPos().add(0, t.getHeight() * 0.6, 0);
            hurt(p, w, t, dmg, s.getTicks());
            w.spawnParticles(fx, c.x, c.y, c.z, 6, 0.4, 0.4, 0.4, 0.1);
            w.spawnParticles(ParticleTypes.CRIT, c.x, c.y, c.z, 6, 0.3, 0.3, 0.3, 0.3);
            Fx.sound(w, c, "minecraft:entity.player.attack.strong", 0.8F, 0.8F + RNG.nextFloat() * 0.6F);
            Vec3d look = p.getRotationVec(1.0F);
            launch(t, new Vec3d(look.x * 0.15, 0.12, look.z * 0.15));
        });
        if (finisher != null) schedule(s, hits * interval + 2, finisher);
    }

    public static void strike(ServerPlayerEntity p, ServerWorld w, Vec3d pos, int now) {
        Box box = new Box(pos, pos).expand(4.0);
        List<LivingEntity> hit = livingIn(w, p, box);
        for (LivingEntity le : hit) markSuper(le, now);
        Fx.cmd(w, pos, String.format(Locale.ROOT, "summon minecraft:lightning_bolt %.3f %.3f %.3f", pos.x, pos.y, pos.z));
        for (LivingEntity le : hit) {
            le.timeUntilRegen = 0;
            le.damage(w.getDamageSources().lightningBolt(), 8.0F);
        }
    }

    // ------------------------------------------------------------ time stone

    public static boolean rewind(ServerPlayerEntity p, ServerWorld w, int now) {
        ArrayDeque<Snap> q = HISTORY.get(p.getUuid());
        if (q == null || q.isEmpty()) return false;
        Snap pick = q.peekFirst();
        Iterator<Snap> it = q.descendingIterator();
        while (it.hasNext()) {
            Snap s = it.next();
            if (s.tick() <= now - 100) {
                pick = s;
                break;
            }
        }
        if (!pick.dim().equals(w.getRegistryKey().getValue().toString())) return false;
        w.spawnParticles(ParticleTypes.REVERSE_PORTAL, p.getX(), p.getY() + 1, p.getZ(), 60, 0.5, 1.0, 0.5, 0.2);
        Fx.tp(w, p, new Vec3d(pick.x(), pick.y(), pick.z()));
        p.setHealth(Math.max(p.getHealth(), Math.min(p.getMaxHealth(), pick.hp())));
        w.spawnParticles(ParticleTypes.REVERSE_PORTAL, pick.x(), pick.y() + 1, pick.z(), 60, 0.5, 1.0, 0.5, 0.2);
        Fx.sound(w, new Vec3d(pick.x(), pick.y(), pick.z()), "minecraft:block.respawn_anchor.charge", 1.0F, 1.5F);
        return true;
    }
}
