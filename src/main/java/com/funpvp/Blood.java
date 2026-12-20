package com.funpvp;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.AbstractSkeletonEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.BlockStateParticleEffect;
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
 * All the gore. Built only from VANILLA stuff (particles, block_display, item and area_effect_cloud entities),
 * so players WITHOUT the mod still see everything when they join your LAN world.
 */
public final class Blood {
    private Blood() {}

    /** Max persistent entities (splats, gibs, guts) before the oldest batch is removed. */
    private static final int MAX_SPLATS = 2200;
    private static final String TAG = "fpm_blood";

    private static final Random RNG = new Random();
    private static final ArrayDeque<int[]> BATCHES = new ArrayDeque<>(); // {batchId, count}
    private static int nextId = (int) (System.currentTimeMillis() / 1000L);
    private static int total = 0;
    private static int curId = 0;
    private static int curCount = 0;
    private static Palette curPal;
    private static final Map<UUID, Integer> BLEED = new HashMap<>();
    private static final Map<UUID, Vec3d> LAST_POS = new HashMap<>();

    // ------------------------------------------------------------------ palettes (blood differs per creature)

    private record Palette(String[] blocks, ParticleEffect mist, ParticleEffect dark, ParticleEffect chunk,
                           ParticleEffect clot, ParticleEffect drip, Vector3f color, String[] gibs,
                           String skull, double skullChance, boolean guts, boolean meat) {
        String pick() {
            return blocks[RNG.nextInt(blocks.length)];
        }
    }

    private static ParticleEffect blk(Block b) {
        return new BlockStateParticleEffect(ParticleTypes.BLOCK, b.getDefaultState());
    }

    private static ParticleEffect fall(Block b) {
        return new BlockStateParticleEffect(ParticleTypes.FALLING_DUST, b.getDefaultState());
    }

    private static final Palette RED = new Palette(
            new String[]{"minecraft:nether_wart_block", "minecraft:red_concrete", "minecraft:nether_wart_block",
                    "minecraft:red_terracotta", "minecraft:red_nether_bricks", "minecraft:redstone_block"},
            Fx.dust(0.65F, 0.02F, 0.02F, 1.3F), Fx.dust(0.35F, 0.0F, 0.0F, 1.7F),
            blk(Blocks.REDSTONE_BLOCK), blk(Blocks.NETHER_WART_BLOCK), fall(Blocks.RED_CONCRETE),
            new Vector3f(0.55F, 0.02F, 0.02F),
            new String[]{"minecraft:beef", "minecraft:porkchop", "minecraft:mutton", "minecraft:rabbit", "minecraft:chicken",
                    "minecraft:rotten_flesh", "minecraft:rotten_flesh", "minecraft:spider_eye", "minecraft:beetroot",
                    "minecraft:bone", "minecraft:bone", "minecraft:red_dye", "minecraft:pink_dye", "minecraft:redstone"},
            "minecraft:skeleton_skull", 0.10, true, true);

    private static final Palette PURPLE = new Palette(
            new String[]{"minecraft:purple_concrete", "minecraft:magenta_concrete", "minecraft:purple_terracotta"},
            Fx.dust(0.55F, 0.1F, 0.8F, 1.3F), Fx.dust(0.25F, 0.0F, 0.4F, 1.7F),
            blk(Blocks.PURPLE_WOOL), blk(Blocks.MAGENTA_CONCRETE), fall(Blocks.PURPLE_CONCRETE),
            new Vector3f(0.5F, 0.1F, 0.75F),
            new String[]{"minecraft:ender_pearl", "minecraft:chorus_fruit", "minecraft:purple_dye", "minecraft:amethyst_shard"},
            null, 0.0, false, false);

    private static final Palette GREEN = new Palette(
            new String[]{"minecraft:lime_concrete", "minecraft:green_concrete", "minecraft:green_terracotta"},
            Fx.dust(0.3F, 0.9F, 0.2F, 1.3F), Fx.dust(0.1F, 0.4F, 0.1F, 1.7F),
            blk(Blocks.SLIME_BLOCK), blk(Blocks.GREEN_CONCRETE), fall(Blocks.LIME_CONCRETE),
            new Vector3f(0.3F, 0.8F, 0.2F),
            new String[]{"minecraft:slime_ball", "minecraft:slime_ball", "minecraft:spider_eye", "minecraft:string",
                    "minecraft:fermented_spider_eye", "minecraft:green_dye"},
            null, 0.0, false, false);

    private static final Palette ZOMBIE = new Palette(
            new String[]{"minecraft:brown_terracotta", "minecraft:nether_wart_block", "minecraft:brown_concrete", "minecraft:green_terracotta"},
            Fx.dust(0.35F, 0.12F, 0.05F, 1.3F), Fx.dust(0.18F, 0.08F, 0.03F, 1.7F),
            blk(Blocks.BROWN_CONCRETE), blk(Blocks.NETHER_WART_BLOCK), fall(Blocks.BROWN_TERRACOTTA),
            new Vector3f(0.3F, 0.1F, 0.04F),
            new String[]{"minecraft:rotten_flesh", "minecraft:rotten_flesh", "minecraft:rotten_flesh", "minecraft:bone",
                    "minecraft:poisonous_potato", "minecraft:green_dye"},
            "minecraft:zombie_head", 0.15, true, true);

    private static final Palette BONE = new Palette(
            new String[]{"minecraft:white_concrete_powder", "minecraft:light_gray_concrete_powder"},
            Fx.dust(0.9F, 0.9F, 0.85F, 1.3F), Fx.dust(0.6F, 0.6F, 0.55F, 1.5F),
            blk(Blocks.BONE_BLOCK), blk(Blocks.BONE_BLOCK), fall(Blocks.WHITE_CONCRETE_POWDER),
            new Vector3f(0.85F, 0.85F, 0.8F),
            new String[]{"minecraft:bone", "minecraft:bone", "minecraft:bone", "minecraft:bone_meal", "minecraft:bone_meal", "minecraft:arrow"},
            "minecraft:skeleton_skull", 0.40, false, false);

    private static final Palette FIERY = new Palette(
            new String[]{"minecraft:orange_concrete", "minecraft:magma_block", "minecraft:red_concrete"},
            Fx.dust(1.0F, 0.5F, 0.05F, 1.3F), Fx.dust(0.6F, 0.2F, 0.0F, 1.7F),
            blk(Blocks.MAGMA_BLOCK), blk(Blocks.ORANGE_CONCRETE), fall(Blocks.ORANGE_CONCRETE),
            new Vector3f(0.9F, 0.4F, 0.05F),
            new String[]{"minecraft:blaze_powder", "minecraft:blaze_rod", "minecraft:magma_cream", "minecraft:orange_dye", "minecraft:coal"},
            null, 0.0, false, false);

    private static final Palette GRAY = new Palette(
            new String[]{"minecraft:light_gray_concrete", "minecraft:gray_concrete"},
            Fx.dust(0.6F, 0.6F, 0.65F, 1.3F), Fx.dust(0.3F, 0.3F, 0.35F, 1.5F),
            blk(Blocks.IRON_BLOCK), blk(Blocks.GRAY_CONCRETE), fall(Blocks.GRAY_CONCRETE),
            new Vector3f(0.5F, 0.5F, 0.55F),
            new String[]{"minecraft:iron_nugget", "minecraft:iron_nugget", "minecraft:iron_ingot", "minecraft:gunpowder"},
            null, 0.0, false, false);

    private static final Palette ASH_PAL = new Palette(
            new String[]{"minecraft:light_gray_concrete_powder", "minecraft:gray_concrete_powder", "minecraft:black_concrete_powder"},
            Fx.dust(0.55F, 0.55F, 0.55F, 1.3F), Fx.dust(0.2F, 0.2F, 0.2F, 1.5F),
            blk(Blocks.GRAY_CONCRETE_POWDER), blk(Blocks.BLACK_CONCRETE_POWDER), fall(Blocks.GRAY_CONCRETE_POWDER),
            new Vector3f(0.4F, 0.4F, 0.4F),
            new String[]{"minecraft:gunpowder"}, null, 0.0, false, false);

    private static final ParticleEffect MEAT = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.BEEF));
    private static final ParticleEffect FLESH = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.ROTTEN_FLESH));
    private static final ParticleEffect BONE_P = new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.BONE));

    private static Palette paletteFor(LivingEntity e) {
        EntityType<?> t = e.getType();
        if (t == EntityType.ENDERMAN || t == EntityType.ENDERMITE || t == EntityType.SHULKER || t == EntityType.ENDER_DRAGON) return PURPLE;
        if (t == EntityType.MAGMA_CUBE || t == EntityType.BLAZE) return FIERY;
        if (e instanceof SlimeEntity || t == EntityType.SPIDER || t == EntityType.CAVE_SPIDER || t == EntityType.SILVERFISH) return GREEN;
        if (e instanceof AbstractSkeletonEntity) return BONE;
        if (e instanceof ZombieEntity) return ZOMBIE;
        if (t == EntityType.IRON_GOLEM) return GRAY;
        return RED;
    }

    public static void reset() {
        BATCHES.clear();
        BLEED.clear();
        LAST_POS.clear();
        total = 0;
    }

    /** Removes every splatter, gib and scorch mark this mod ever made (in loaded chunks). */
    public static void cleanAll(MinecraftServer server) {
        Fx.run(server, "kill @e[tag=" + TAG + "]");
        BATCHES.clear();
        total = 0;
    }

    public static void stopBleed(UUID id) {
        BLEED.remove(id);
    }

    // ------------------------------------------------------------------ hits

    public static void onHit(ServerWorld w, LivingEntity e, DamageSource src, float dmg, boolean heavy) {
        Palette pal = paletteFor(e);
        Vec3d c = chest(e);
        Vec3d dir = awayDir(e, src);

        int n = Math.max(6, Math.min(40, (int) (dmg * 3) + 6));
        if (heavy) n = Math.min(n * 3, 120);

        for (int i = 0; i < n; i++) {
            double sp = 0.12 + RNG.nextDouble() * (heavy ? 0.7 : 0.4);
            double vx = dir.x * sp + (RNG.nextDouble() - 0.5) * 0.3;
            double vy = 0.05 + RNG.nextDouble() * (heavy ? 0.5 : 0.3);
            double vz = dir.z * sp + (RNG.nextDouble() - 0.5) * 0.3;
            w.spawnParticles(RNG.nextInt(3) == 0 ? pal.clot() : pal.chunk(), c.x, c.y, c.z, 0, vx, vy, vz, 1.0);
        }
        w.spawnParticles(pal.mist(), c.x, c.y, c.z, n, 0.25, 0.3, 0.25, 0.02);
        if (pal == RED) w.spawnParticles(ParticleTypes.CRIMSON_SPORE, c.x, c.y, c.z, n / 2, 0.3, 0.3, 0.3, 0.05);
        if (heavy) {
            w.spawnParticles(pal.dark(), c.x, c.y, c.z, n / 2, 0.35, 0.4, 0.35, 0.02);
            w.spawnParticles(pal.drip(), c.x, c.y, c.z, 16, 0.4, 0.4, 0.4, 0.05);
        }
        if (dmg >= 6.0F || heavy) spurt(w, c, pal, heavy ? 8 : 4);

        beginBatch(pal);
        floorDrops(w, e, e.getPos(), heavy ? 7 : 1 + RNG.nextInt(3), heavy ? 2.0 : 1.0, 0.12, heavy ? 0.7 : 0.5);
        if (heavy) splatRays(w, e, c, 6, 4.5, 1.0);
        endBatch(w.getServer());

        if (e instanceof ServerPlayerEntity && dmg >= 2.0F) {
            BLEED.merge(e.getUuid(), Math.min(400, (int) (dmg * 14) + 50), (a, b) -> Math.min(400, Math.max(a, b)));
        }
    }

    /** A short arterial jet. */
    private static void spurt(ServerWorld w, Vec3d c, Palette pal, int ticks) {
        Combat.repeat(w.getServer(), 1, ticks, i -> {
            for (int k = 0; k < 6; k++) {
                w.spawnParticles(pal.chunk(), c.x, c.y, c.z, 0, (RNG.nextDouble() - 0.5) * 0.25, 0.35 + RNG.nextDouble() * 0.4,
                        (RNG.nextDouble() - 0.5) * 0.25, 1.0);
            }
        });
    }

    // ------------------------------------------------------------------ deaths

    /** Ordinary death: a pool, some splatter, a few scraps. */
    public static void deathPool(ServerWorld w, LivingEntity e) {
        Palette pal = paletteFor(e);
        Vec3d c = chest(e);
        w.spawnParticles(pal.chunk(), c.x, c.y, c.z, 80, 0.3, 0.4, 0.3, 0.3);
        w.spawnParticles(pal.mist(), c.x, c.y, c.z, 60, 0.4, 0.5, 0.4, 0.05);
        w.spawnParticles(pal.drip(), c.x, c.y, c.z, 30, 0.5, 0.5, 0.5, 0.05);
        Fx.sound(w, c, "minecraft:entity.slime.squish", 1.0F, 0.6F);
        beginBatch(pal);
        Vec3d pool = floorPoint(w, e, e.getPos());
        if (pool != null) {
            cluster(w, pool, Direction.UP, 1.2);
            growPool(w, pool, pal, 1.4);
        }
        floorDrops(w, e, e.getPos(), 7, 1.8, 0.1, 0.45);
        splatRays(w, e, c, 8, 4.5, 0.9);
        gibItems(w, e, pal, 3 + RNG.nextInt(3), 0.5, false);
        if (pal.guts() && RNG.nextInt(3) == 0) guts(w, e, e.getPos(), 7);
        endBatch(w.getServer());
    }

    /** SUPERNATURAL death: the victim detonates in a Mortal-Kombat-grade cloud of gore. */
    public static void gib(ServerWorld w, LivingEntity e) {
        Palette pal = paletteFor(e);
        MinecraftServer s = w.getServer();
        Vec3d c = chest(e);
        Vec3d base = e.getPos();

        if (e instanceof ServerPlayerEntity && RNG.nextBoolean()) Fx.title(w, base, 48, "FATALITY", "dark_red");

        Fx.sound(w, c, "minecraft:entity.generic.explode", 1.2F, 0.5F);
        Fx.sound(w, c, "minecraft:entity.slime.squish", 2.0F, 0.5F);
        Fx.sound(w, c, "minecraft:block.honey_block.break", 2.0F, 0.5F);
        Fx.sound(w, c, "minecraft:entity.zombie.break_wooden_door", 1.0F, 0.6F);

        w.spawnParticles(pal.chunk(), c.x, c.y, c.z, 420, 0.4, 0.6, 0.4, 0.7);
        w.spawnParticles(pal.clot(), c.x, c.y, c.z, 260, 0.5, 0.6, 0.5, 0.55);
        w.spawnParticles(pal.mist(), c.x, c.y, c.z, 220, 1.0, 1.0, 1.0, 0.12);
        w.spawnParticles(pal.dark(), c.x, c.y, c.z, 160, 1.2, 1.2, 1.2, 0.12);
        w.spawnParticles(pal.drip(), c.x, c.y + 0.5, c.z, 140, 1.5, 1.0, 1.5, 0.06);
        if (pal == RED) w.spawnParticles(ParticleTypes.CRIMSON_SPORE, c.x, c.y, c.z, 120, 1.5, 1.2, 1.5, 0.1);
        if (pal.meat()) {
            w.spawnParticles(MEAT, c.x, c.y, c.z, 36, 0.3, 0.4, 0.3, 0.6);
            w.spawnParticles(FLESH, c.x, c.y, c.z, 24, 0.3, 0.4, 0.3, 0.55);
            w.spawnParticles(BONE_P, c.x, c.y, c.z, 18, 0.3, 0.4, 0.3, 0.6);
        }

        beginBatch(pal);
        cloud(w, c, pal);
        Vec3d pool = floorPoint(w, e, base);
        if (pool != null) {
            cluster(w, pool, Direction.UP, 2.8);
            growPool(w, pool, pal, 3.0);
            for (int i = 0; i < 7; i++) streak(w, e, pool, RNG.nextDouble() * Math.PI * 2, 1.5 + RNG.nextDouble() * 2.5);
        }
        floorDrops(w, e, base, 26, 4.0, 0.2, 1.1);
        splatRays(w, e, c, 44, 9.0, 1.8);
        gibItems(w, e, pal, 22 + RNG.nextInt(10), 1.0, true);
        if (pal.guts()) {
            for (int i = 0; i < 3; i++) guts(w, e, base, 10 + RNG.nextInt(8));
        }
        endBatch(s);

        geyser(w, c, pal);
        bloodRain(w, e, base, pal);
    }

    /** Extra flavour for a Fatality (head pop / spine rip / heart rip), on top of the normal gib. */
    public static void fatalityExtras(ServerWorld w, LivingEntity e, int variant) {
        Palette pal = paletteFor(e);
        Vec3d c = chest(e);
        beginBatch(pal);
        switch (variant) {
            case 0 -> { // head pop
                Vec3d head = new Vec3d(e.getX(), e.getY() + e.getHeight() - 0.2, e.getZ());
                spawnItem(w, head, skullItem(e, pal, true), 0.1, 1.1, 0.1);
                w.spawnParticles(pal.chunk(), head.x, head.y, head.z, 240, 0.2, 0.2, 0.2, 0.7);
                spurt(w, head, pal, 24);
            }
            case 1 -> { // spine rip
                for (int i = 0; i < 12; i++) {
                    spawnItem(w, c, "{id:\"minecraft:bone\",count:1}", (RNG.nextDouble() - 0.5) * 0.6, 0.4 + RNG.nextDouble() * 0.4, (RNG.nextDouble() - 0.5) * 0.6);
                }
                if (pal.guts()) guts(w, e, e.getPos(), 12);
            }
            default -> { // heart rip
                spawnItem(w, c, "{id:\"minecraft:beetroot\",count:1}", 0.0, 0.9, 0.0);
                spawnItem(w, c, "{id:\"minecraft:beetroot\",count:1}", 0.2, 0.8, -0.1);
                w.spawnParticles(pal.mist(), c.x, c.y, c.z, 160, 0.6, 0.6, 0.6, 0.2);
                spurt(w, c, pal, 20);
            }
        }
        Fx.sound(w, c, "minecraft:entity.zombie.break_wooden_door", 1.5F, 0.5F);
        endBatch(w.getServer());
    }

    /** Disintegration (Thanos snap, Manhattan): no gore, just ash. */
    public static void ash(ServerWorld w, LivingEntity e) {
        Vec3d c = chest(e);
        Fx.sound(w, c, "minecraft:block.sand.break", 1.5F, 0.5F);
        w.spawnParticles(ParticleTypes.ASH, c.x, c.y, c.z, 260, 0.5, 0.8, 0.5, 0.08);
        w.spawnParticles(ParticleTypes.WHITE_ASH, c.x, c.y, c.z, 160, 0.5, 0.8, 0.5, 0.1);
        w.spawnParticles(ASH_PAL.mist(), c.x, c.y, c.z, 120, 0.5, 0.8, 0.5, 0.05);
        w.spawnParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 40, 0.4, 0.6, 0.4, 0.05);
        beginBatch(ASH_PAL);
        floorDrops(w, e, e.getPos(), 9, 1.2, 0.2, 0.7);
        endBatch(w.getServer());
    }

    public static void scorch(ServerWorld w, Vec3d pos, Direction side) {
        beginBatch(RED);
        double s = 0.25 + RNG.nextDouble() * 0.3;
        splat(w, pos, side.getOffsetX(), side.getOffsetY(), side.getOffsetZ(), s, s * (0.7 + RNG.nextDouble() * 0.6), "minecraft:black_concrete", null);
        endBatch(w.getServer());
    }

    // ------------------------------------------------------------------ bleeding wounds

    public static void tick(MinecraftServer server, int now) {
        if (now % 5 != 0) return;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            UUID id = p.getUuid();
            if (!p.isAlive() || p.isSpectator()) {
                BLEED.remove(id);
                LAST_POS.remove(id);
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
            w.spawnParticles(RED.drip(), p.getX(), p.getY() + 0.9, p.getZ(), low ? 5 : 3, 0.25, 0.4, 0.25, 0.0);
            Vec3d prev = LAST_POS.get(id);
            LAST_POS.put(id, p.getPos());
            if (RNG.nextInt(2) == 0) {
                beginBatch(RED);
                if (prev != null && prev.squaredDistanceTo(p.getPos()) > 0.04) {
                    Vec3d floor = floorPoint(w, p, p.getPos());
                    if (floor != null) {
                        Vec3d mv = p.getPos().subtract(prev);
                        splat(w, floor, 0, 1, 0, 0.45 + RNG.nextDouble() * 0.3, 0.07 + RNG.nextDouble() * 0.06, RED.pick(),
                                Math.atan2(-mv.z, mv.x));
                    }
                } else {
                    floorDrops(w, p, p.getPos(), 1, 0.3, 0.08, 0.25);
                }
                endBatch(server);
            }
            BLEED.put(id, t - 5);
        }
    }

    // ------------------------------------------------------------------ effects of the big gib

    private static void geyser(ServerWorld w, Vec3d c, Palette pal) {
        Combat.repeat(w.getServer(), 2, 16, i -> {
            for (int k = 0; k < 14; k++) {
                w.spawnParticles(pal.chunk(), c.x, c.y, c.z, 0, (RNG.nextDouble() - 0.5) * 0.35, 0.7 + RNG.nextDouble() * 0.8,
                        (RNG.nextDouble() - 0.5) * 0.35, 1.0);
            }
            w.spawnParticles(pal.mist(), c.x, c.y + 1.0, c.z, 12, 0.4, 0.8, 0.4, 0.05);
        });
    }

    private static void bloodRain(ServerWorld w, Entity ctx, Vec3d base, Palette pal) {
        MinecraftServer s = w.getServer();
        Combat.repeat(s, 3, 14, i -> {
            w.spawnParticles(pal.drip(), base.x, base.y + 4.5, base.z, 18, 2.6, 1.0, 2.6, 0.0);
            w.spawnParticles(pal.mist(), base.x, base.y + 3.0, base.z, 10, 2.6, 1.0, 2.6, 0.0);
            if (i % 2 == 0) {
                beginBatch(pal);
                Vec3d f = floorPoint(w, ctx, base.add((RNG.nextDouble() - 0.5) * 6, 0, (RNG.nextDouble() - 0.5) * 6));
                if (f != null) {
                    double sz = 0.15 + RNG.nextDouble() * 0.5;
                    splat(w, f, 0, 1, 0, sz, sz * (0.7 + RNG.nextDouble() * 0.6), pal.pick(), null);
                }
                endBatch(s);
            }
        });
    }

    private static void cloud(ServerWorld w, Vec3d c, Palette pal) {
        Vector3f col = pal.color();
        String cmd = String.format(Locale.ROOT,
                "summon minecraft:area_effect_cloud %.3f %.3f %.3f {Duration:110,Radius:3.2f,RadiusPerTick:-0.02f,WaitTime:0,"
                        + "Particle:{type:\"minecraft:dust\",color:[%.2ff,%.2ff,%.2ff],scale:2.0f},Tags:[\"%s\",\"fpm_b%d\"]}",
                c.x, c.y - 0.5, c.z, col.x, col.y, col.z, TAG, curId);
        Fx.cmd(w, c, cmd);
        curCount++;
    }

    private static void growPool(ServerWorld w, Vec3d pool, Palette pal, double baseSize) {
        MinecraftServer s = w.getServer();
        for (int k = 1; k <= 4; k++) {
            final double size = baseSize + k * 0.45;
            Combat.schedule(s, k * 30, () -> {
                beginBatch(pal);
                splat(w, pool, 0, 1, 0, size * (0.8 + RNG.nextDouble() * 0.3), size * (0.8 + RNG.nextDouble() * 0.3), pal.pick(), null);
                endBatch(s);
            });
        }
    }

    // ------------------------------------------------------------------ gibs (physical items) + guts

    private static String skullItem(LivingEntity e, Palette pal, boolean forceHead) {
        if (e instanceof ServerPlayerEntity sp) {
            String n = sp.getName().getString();
            if (n.matches("[A-Za-z0-9_]{1,16}")) {
                return "{id:\"minecraft:player_head\",count:1,components:{\"minecraft:profile\":\"" + n + "\"}}";
            }
        }
        return "{id:\"" + (pal.skull() == null ? "minecraft:skeleton_skull" : pal.skull()) + "\",count:1}";
    }

    private static void gibItems(ServerWorld w, LivingEntity e, Palette pal, int count, double speed, boolean big) {
        Vec3d c = chest(e);
        for (int i = 0; i < count; i++) {
            String id = pal.gibs()[RNG.nextInt(pal.gibs().length)];
            spawnItem(w, c, "{id:\"" + id + "\",count:1}", (RNG.nextDouble() - 0.5) * speed * 1.4,
                    0.25 + RNG.nextDouble() * speed * 0.6, (RNG.nextDouble() - 0.5) * speed * 1.4);
        }
        double chance = e instanceof ServerPlayerEntity ? (big ? 0.45 : 0.12) : pal.skullChance() * (big ? 1.5 : 0.5);
        if ((pal.skull() != null || e instanceof ServerPlayerEntity) && RNG.nextDouble() < chance) {
            Vec3d head = new Vec3d(e.getX(), e.getY() + e.getHeight() - 0.2, e.getZ());
            spawnItem(w, head, skullItem(e, pal, false), (RNG.nextDouble() - 0.5) * 0.5, 0.5 + RNG.nextDouble() * 0.4, (RNG.nextDouble() - 0.5) * 0.5);
        }
    }

    /** Item entities that can never be picked up or despawn: they fly, bounce and stay as gore until cleaned. */
    private static void spawnItem(ServerWorld w, Vec3d at, String itemNbt, double vx, double vy, double vz) {
        String cmd = String.format(Locale.ROOT,
                "summon minecraft:item %.3f %.3f %.3f {Item:%s,PickupDelay:32767s,Age:-32768s,Motion:[%.3fd,%.3fd,%.3fd],Tags:[\"%s\",\"fpm_b%d\"]}",
                at.x, at.y, at.z, itemNbt, vx, vy, vz, TAG, curId);
        Fx.cmd(w, at, cmd);
        curCount++;
    }

    /** A wavy trail of pink/red segments lying on the floor: intestines. */
    private static void guts(ServerWorld w, Entity ctx, Vec3d origin, int segments) {
        double a0 = RNG.nextDouble() * Math.PI * 2;
        Vec3d dir = new Vec3d(Math.cos(a0), 0, Math.sin(a0));
        Vec3d perp = new Vec3d(-dir.z, 0, dir.x);
        String[] gutBlocks = {"minecraft:pink_concrete", "minecraft:pink_terracotta", "minecraft:red_terracotta", "minecraft:pink_concrete"};
        for (int i = 0; i < segments; i++) {
            double t = i * 0.34;
            double wob = Math.sin(i * 0.9) * 0.3;
            Vec3d pos = origin.add(dir.multiply(t)).add(perp.multiply(wob));
            Vec3d f = floorPoint(w, ctx, pos);
            if (f == null) continue;
            double a = 0.2 + RNG.nextDouble() * 0.1;
            splat(w, f, 0, 1, 0, a, a * (0.8 + RNG.nextDouble() * 0.4), gutBlocks[RNG.nextInt(gutBlocks.length)], null);
        }
    }

    // ------------------------------------------------------------------ splatter engine

    private static void beginBatch(Palette pal) {
        curPal = pal;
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
            Fx.run(server, "kill @e[tag=fpm_b" + old[0] + "]");
        }
    }

    private static Vec3d floorPoint(ServerWorld w, Entity ctx, Vec3d at) {
        Entity c = ctx;
        if (c == null) return null;
        Vec3d from = new Vec3d(at.x, at.y + 1.2, at.z);
        BlockHitResult h = w.raycast(new RaycastContext(from, from.add(0, -6, 0), RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, c));
        return h.getType() == HitResult.Type.BLOCK && h.getSide() == Direction.UP ? h.getPos() : null;
    }

    private static void floorDrops(ServerWorld w, Entity ctx, Vec3d center, int count, double spread, double minSize, double maxSize) {
        for (int i = 0; i < count; i++) {
            double ox = (RNG.nextDouble() * 2 - 1) * spread;
            double oz = (RNG.nextDouble() * 2 - 1) * spread;
            Vec3d f = floorPoint(w, ctx, center.add(ox, 0, oz));
            if (f == null) continue;
            double s = minSize + RNG.nextDouble() * (maxSize - minSize);
            if (s > 0.7) cluster(w, f, Direction.UP, s);
            else splat(w, f, 0, 1, 0, s * (0.7 + RNG.nextDouble() * 0.8), s * (0.7 + RNG.nextDouble() * 0.8), curPal.pick(), null);
        }
    }

    private static void streak(ServerWorld w, Entity ctx, Vec3d from, double ang, double len) {
        Vec3d mid = from.add(Math.cos(ang) * len * 0.5, 0, Math.sin(ang) * len * 0.5);
        Vec3d f = floorPoint(w, ctx, mid);
        if (f == null) return;
        splat(w, f, 0, 1, 0, len, 0.08 + RNG.nextDouble() * 0.1, curPal.pick(), Math.atan2(-Math.sin(ang), Math.cos(ang)));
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

    /** One main blotch, satellite droplets, and (on walls) drips running down. */
    private static void cluster(ServerWorld w, Vec3d p, Direction s, double size) {
        int nx = s.getOffsetX(), ny = s.getOffsetY(), nz = s.getOffsetZ();
        splat(w, p, nx, ny, nz, size * (0.7 + RNG.nextDouble() * 0.6), size * (0.7 + RNG.nextDouble() * 0.6), curPal.pick(), null);
        int sat = 2 + RNG.nextInt(4);
        for (int j = 0; j < sat; j++) {
            double a = RNG.nextDouble() * Math.PI * 2;
            double r = size * (0.5 + RNG.nextDouble() * 1.0);
            double u = Math.cos(a) * r;
            double v = Math.sin(a) * r;
            Vec3d q;
            if (ny != 0) q = p.add(u, 0, v);
            else if (nx != 0) q = p.add(0, u, v);
            else q = p.add(u, v, 0);
            double sm = size * (0.12 + RNG.nextDouble() * 0.25);
            splat(w, q, nx, ny, nz, sm, sm * (0.7 + RNG.nextDouble() * 0.6), curPal.pick(), null);
        }
        if (ny == 0 && RNG.nextInt(100) < 65) {
            double len = 0.4 + RNG.nextDouble() * 1.4 + size * 0.4;
            double wd = 0.05 + RNG.nextDouble() * 0.06;
            Vec3d q = p.add(0, -len * 0.5 - size * 0.15, 0);
            splat(w, q, nx, ny, nz, wd, len, curPal.pick(), 0.0);
        }
    }

    /**
     * One flat, thin block_display lying on a surface with the given normal.
     * (a = horizontal/first extent, b = vertical/second extent). angle == null means a random rotation.
     */
    private static void splat(ServerWorld w, Vec3d surface, int nx, int ny, int nz, double a, double b, String block, Double angle) {
        final double th = 0.012;
        float sx, sy, sz;
        if (ny != 0) {
            sx = (float) a; sy = (float) th; sz = (float) b;
        } else if (nx != 0) {
            sx = (float) th; sy = (float) b; sz = (float) a;
        } else {
            sx = (float) a; sy = (float) b; sz = (float) th;
        }
        float ang = angle == null ? (float) (RNG.nextDouble() * Math.PI * 2) : angle.floatValue();
        Quaternionf q = new Quaternionf().rotationAxis(ang, Math.abs(nx), Math.abs(ny), Math.abs(nz));
        Vector3f ctr = new Vector3f(sx * 0.5F, sy * 0.5F, sz * 0.5F);
        q.transform(ctr);

        double off = th * 0.5 + 0.003 + RNG.nextInt(10) * 0.0013; // tiny layering offset avoids z-fighting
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
