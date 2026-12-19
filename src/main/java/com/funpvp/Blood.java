package com.funpvp;

import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * All the gore. Everything is built from VANILLA stuff (particles + block_display entities),
 * so players WITHOUT the mod still see the blood when they join your LAN world.
 */
public final class Blood {
    private Blood() {}

    /** Max number of persistent splatter entities before the oldest ones get removed. */
    private static final int MAX_SPLATS = 1200;
    private static final String TAG = "fpm_blood";

    private static final Random RNG = new Random();
    private static final ArrayDeque<int[]> BATCHES = new ArrayDeque<>(); // {batchId, count}
    private static int nextId = (int) (System.currentTimeMillis() / 1000L);
    private static int total = 0;
    private static int curId = 0;
    private static int curCount = 0;
    private static final Map<UUID, Integer> BLEED = new HashMap<>();

    private static final String[] BLOOD_BLOCKS = {
            "minecraft:nether_wart_block", "minecraft:red_concrete",
            "minecraft:nether_wart_block", "minecraft:red_terracotta"
    };

    private static final ParticleEffect MIST = new DustParticleEffect(new Vector3f(0.65F, 0.02F, 0.02F), 1.3F);
    private static final ParticleEffect DARK_MIST = new DustParticleEffect(new Vector3f(0.35F, 0.0F, 0.0F), 1.7F);
    private static final ParticleEffect CHUNK = new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.getDefaultState());
    private static final ParticleEffect CLOT = new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.NETHER_WART_BLOCK.getDefaultState());
    private static final ParticleEffect DRIP = new BlockStateParticleEffect(ParticleTypes.FALLING_DUST, Blocks.RED_CONCRETE.getDefaultState());
    private static final ParticleEffect MEAT = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.BEEF));
    private static final ParticleEffect FLESH = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.ROTTEN_FLESH));
    private static final ParticleEffect BONE = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.BONE));

    public static void reset() {
        BATCHES.clear();
        BLEED.clear();
        total = 0;
    }

    /** Removes every splatter + scorch mark this mod ever made (that is in a loaded chunk). */
    public static void cleanAll(MinecraftServer server) {
        Fx.run(server, "kill @e[type=minecraft:block_display,tag=" + TAG + "]");
        BATCHES.clear();
        total = 0;
    }

    // ------------------------------------------------------------------ hits

    public static void onHit(ServerWorld w, LivingEntity e, DamageSource src, float dmg, boolean heavy) {
        Vec3d c = chest(e);
        Vec3d dir = awayDir(e, src);

        int n = Math.max(4, Math.min(24, (int) (dmg * 2) + 4));
        if (heavy) n = Math.min(n * 3, 72);

        for (int i = 0; i < n; i++) {
            double sp = 0.12 + RNG.nextDouble() * (heavy ? 0.55 : 0.30);
            double vx = dir.x * sp + (RNG.nextDouble() - 0.5) * 0.25;
            double vy = 0.05 + RNG.nextDouble() * 0.30;
            double vz = dir.z * sp + (RNG.nextDouble() - 0.5) * 0.25;
            w.spawnParticles(RNG.nextInt(3) == 0 ? CLOT : CHUNK, c.x, c.y, c.z, 0, vx, vy, vz, 1.0);
        }
        w.spawnParticles(MIST, c.x, c.y, c.z, n, 0.25, 0.3, 0.25, 0.02);
        if (heavy) {
            w.spawnParticles(DARK_MIST, c.x, c.y, c.z, n / 2, 0.35, 0.4, 0.35, 0.02);
            w.spawnParticles(DRIP, c.x, c.y, c.z, 12, 0.4, 0.4, 0.4, 0.05);
        }

        beginBatch();
        floorDrops(w, e, e.getPos(), heavy ? 5 : 1 + RNG.nextInt(2), heavy ? 1.6 : 0.9, 0.12, 0.45);
        if (heavy) splatRays(w, e, c, 4, 4.0, 0.9);
        endBatch(w.getServer());

        if (e instanceof ServerPlayerEntity && dmg >= 2.0F) {
            int add = (int) (dmg * 12) + 40;
            BLEED.merge(e.getUuid(), Math.min(300, add), (a, b) -> Math.min(300, Math.max(a, b)));
        }
    }

    // ------------------------------------------------------------------ deaths

    /** Normal death: a pool + some splatter. */
    public static void deathPool(ServerWorld w, LivingEntity e) {
        Vec3d c = chest(e);
        w.spawnParticles(CHUNK, c.x, c.y, c.z, 50, 0.3, 0.4, 0.3, 0.25);
        w.spawnParticles(MIST, c.x, c.y, c.z, 40, 0.4, 0.5, 0.4, 0.05);
        w.spawnParticles(DRIP, c.x, c.y, c.z, 25, 0.5, 0.5, 0.5, 0.05);
        Fx.cmd(w, c, "playsound minecraft:entity.slime.squish hostile @a[distance=..32] ~ ~ ~ 1.0 0.6");
        beginBatch();
        floorDrops(w, e, e.getPos(), 1, 0.0, 0.9, 1.3);
        floorDrops(w, e, e.getPos(), 5, 1.6, 0.1, 0.4);
        splatRays(w, e, c, 6, 4.5, 0.8);
        endBatch(w.getServer());
    }

    /** SUPERNATURAL death: the victim explodes into a mortal-kombat-style cloud of gore. */
    public static void gib(ServerWorld w, LivingEntity e) {
        Vec3d c = chest(e);
        Vec3d base = e.getPos();

        Fx.cmd(w, c, "playsound minecraft:entity.generic.explode hostile @a[distance=..48] ~ ~ ~ 0.9 0.6");
        Fx.cmd(w, c, "playsound minecraft:entity.slime.squish hostile @a[distance=..48] ~ ~ ~ 1.8 0.5");
        Fx.cmd(w, c, "playsound minecraft:block.honey_block.break hostile @a[distance=..48] ~ ~ ~ 1.5 0.5");

        w.spawnParticles(CHUNK, c.x, c.y, c.z, 260, 0.35, 0.5, 0.35, 0.55);
        w.spawnParticles(CLOT, c.x, c.y, c.z, 160, 0.4, 0.5, 0.4, 0.45);
        w.spawnParticles(MIST, c.x, c.y, c.z, 140, 0.8, 0.9, 0.8, 0.10);
        w.spawnParticles(DARK_MIST, c.x, c.y, c.z, 100, 1.0, 1.0, 1.0, 0.10);
        w.spawnParticles(DRIP, c.x, c.y + 0.5, c.z, 90, 1.2, 0.8, 1.2, 0.05);
        w.spawnParticles(MEAT, c.x, c.y, c.z, 22, 0.3, 0.4, 0.3, 0.5);
        w.spawnParticles(FLESH, c.x, c.y, c.z, 14, 0.3, 0.4, 0.3, 0.45);
        w.spawnParticles(BONE, c.x, c.y, c.z, 10, 0.3, 0.4, 0.3, 0.5);

        beginBatch();
        floorDrops(w, e, base, 1, 0.0, 1.8, 2.4);   // big pool where they stood
        floorDrops(w, e, base, 14, 3.0, 0.2, 0.9);  // splashes around it
        splatRays(w, e, c, 24, 7.5, 1.5);           // walls / ceiling / floor everywhere
        endBatch(w.getServer());
    }

    /** Small black scorch mark (laser burn). */
    public static void scorch(ServerWorld w, Vec3d pos, Direction side) {
        beginBatch();
        double s = 0.25 + RNG.nextDouble() * 0.3;
        splat(w, pos, side.getOffsetX(), side.getOffsetY(), side.getOffsetZ(), s, s * (0.7 + RNG.nextDouble() * 0.6), "minecraft:black_concrete");
        endBatch(w.getServer());
    }

    // ------------------------------------------------------------------ bleeding

    public static void tick(MinecraftServer server, int now) {
        if (now % 5 != 0) return;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            UUID id = p.getUuid();
            if (!p.isAlive() || p.isSpectator()) {
                BLEED.remove(id);
                continue;
            }
            Integer t = BLEED.get(id);
            boolean low = p.getHealth() <= 6.0F;
            if (low) t = Math.max(t == null ? 0 : t, 30);
            if (t == null || t <= 0 || p.getHealth() >= p.getMaxHealth()) {
                BLEED.remove(id);
                continue;
            }
            ServerWorld w = (ServerWorld) p.getWorld();
            w.spawnParticles(DRIP, p.getX(), p.getY() + 0.9, p.getZ(), low ? 4 : 2, 0.25, 0.4, 0.25, 0.0);
            if (RNG.nextInt(3) == 0) {
                beginBatch();
                floorDrops(w, p, p.getPos(), 1, 0.3, 0.08, 0.22);
                endBatch(server);
            }
            BLEED.put(id, t - 5);
        }
    }

    // ------------------------------------------------------------------ splatter engine

    private static void beginBatch() {
        curId = nextId++;
        curCount = 0;
    }

    private static void endBatch(MinecraftServer server) {
        if (curCount > 0) {
            BATCHES.add(new int[]{curId, curCount});
            total += curCount;
        }
        while (total > MAX_SPLATS && !BATCHES.isEmpty()) {
            int[] old = BATCHES.poll();
            total -= old[1];
            Fx.run(server, "kill @e[type=minecraft:block_display,tag=fpm_b" + old[0] + "]");
        }
    }

    private static String pick() {
        return BLOOD_BLOCKS[RNG.nextInt(BLOOD_BLOCKS.length)];
    }

    private static void floorDrops(ServerWorld w, Entity ctx, Vec3d center, int count, double spread, double minSize, double maxSize) {
        for (int i = 0; i < count; i++) {
            double ox = (RNG.nextDouble() * 2 - 1) * spread;
            double oz = (RNG.nextDouble() * 2 - 1) * spread;
            Vec3d from = new Vec3d(center.x + ox, center.y + 1.2, center.z + oz);
            Vec3d to = from.add(0, -5, 0);
            BlockHitResult h = w.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, ctx));
            if (h.getType() != HitResult.Type.BLOCK || h.getSide() != Direction.UP) continue;
            double s = minSize + RNG.nextDouble() * (maxSize - minSize);
            if (s > 0.7) {
                cluster(w, h.getPos(), Direction.UP, s);
            } else {
                splat(w, h.getPos(), 0, 1, 0, s * (0.7 + RNG.nextDouble() * 0.8), s * (0.7 + RNG.nextDouble() * 0.8), pick());
            }
        }
    }

    private static void splatRays(ServerWorld w, Entity ctx, Vec3d origin, int rays, double len, double size) {
        for (int i = 0; i < rays; i++) {
            Vec3d d = randomDir();
            BlockHitResult h = w.raycast(new RaycastContext(origin, origin.add(d.multiply(len)),
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, ctx));
            if (h.getType() != HitResult.Type.BLOCK) continue;
            cluster(w, h.getPos(), h.getSide(), size * (0.5 + RNG.nextDouble()));
        }
    }

    /** One main blotch + a few satellite droplets on the same surface. */
    private static void cluster(ServerWorld w, Vec3d p, Direction s, double size) {
        int nx = s.getOffsetX(), ny = s.getOffsetY(), nz = s.getOffsetZ();
        splat(w, p, nx, ny, nz, size * (0.7 + RNG.nextDouble() * 0.6), size * (0.7 + RNG.nextDouble() * 0.6), pick());
        int sat = 2 + RNG.nextInt(3);
        for (int j = 0; j < sat; j++) {
            double a = RNG.nextDouble() * Math.PI * 2;
            double r = size * (0.5 + RNG.nextDouble() * 0.9);
            double u = Math.cos(a) * r;
            double v = Math.sin(a) * r;
            Vec3d q;
            if (ny != 0) q = p.add(u, 0, v);
            else if (nx != 0) q = p.add(0, u, v);
            else q = p.add(u, v, 0);
            double sm = size * (0.12 + RNG.nextDouble() * 0.25);
            splat(w, q, nx, ny, nz, sm, sm * (0.7 + RNG.nextDouble() * 0.6), pick());
        }
    }

    /** Spawns one flat, randomly rotated block_display lying on a surface with the given normal. */
    private static void splat(ServerWorld w, Vec3d surface, int nx, int ny, int nz, double a, double b, String block) {
        final double th = 0.012;
        float sx, sy, sz;
        if (ny != 0) {
            sx = (float) a; sy = (float) th; sz = (float) b;
        } else if (nx != 0) {
            sx = (float) th; sy = (float) a; sz = (float) b;
        } else {
            sx = (float) a; sy = (float) b; sz = (float) th;
        }
        float ang = (float) (RNG.nextDouble() * Math.PI * 2);
        Quaternionf q = new Quaternionf().rotationAxis(ang, Math.abs(nx), Math.abs(ny), Math.abs(nz));
        Vector3f ctr = new Vector3f(sx * 0.5F, sy * 0.5F, sz * 0.5F);
        q.transform(ctr); // where the box centre ends up after scale+rotation; we translate it back to the entity origin

        double off = th * 0.5 + 0.004;
        double px = surface.x + nx * off;
        double py = surface.y + ny * off;
        double pz = surface.z + nz * off;

        String command = String.format(Locale.ROOT,
                "summon minecraft:block_display %.4f %.4f %.4f {Tags:[\"%s\",\"fpm_b%d\"],block_state:{Name:\"%s\"},"
                        + "transformation:{left_rotation:[%.5ff,%.5ff,%.5ff,%.5ff],right_rotation:[0f,0f,0f,1f],"
                        + "scale:[%.4ff,%.4ff,%.4ff],translation:[%.5ff,%.5ff,%.5ff]},view_range:0.6f}",
                px, py, pz, TAG, curId, block,
                q.x, q.y, q.z, q.w,
                sx, sy, sz,
                -ctr.x, -ctr.y, -ctr.z);
        Fx.cmd(w, surface, command);
        curCount++;
    }

    // ------------------------------------------------------------------ helpers

    private static Vec3d chest(LivingEntity e) {
        return new Vec3d(e.getX(), e.getY() + e.getHeight() * 0.65, e.getZ());
    }

    private static Vec3d awayDir(LivingEntity e, DamageSource src) {
        Entity a = src.getAttacker();
        Vec3d d = a != null ? e.getPos().subtract(a.getPos()) : new Vec3d(RNG.nextDouble() - 0.5, 0, RNG.nextDouble() - 0.5);
        d = new Vec3d(d.x, 0, d.z);
        if (d.lengthSquared() < 1.0E-4) d = new Vec3d(RNG.nextDouble() - 0.4, 0, RNG.nextDouble() - 0.5);
        return d.normalize();
    }

    private static Vec3d randomDir() {
        double z = RNG.nextDouble() * 2 - 1;
        double a = RNG.nextDouble() * Math.PI * 2;
        double r = Math.sqrt(1 - z * z);
        return new Vec3d(r * Math.cos(a), z, r * Math.sin(a));
    }
}
