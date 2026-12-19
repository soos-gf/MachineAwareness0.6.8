package dev.machineawareness.world;

import dev.machineawareness.MachineAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.core.UnitClass;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Натуральный спавн патрульных отрядов Warium на улицах Ground Zero.
 *
 * <p>Одна попытка на уровень раз в {@code spawn.intervalTicks}, по кругу по игрокам. Точка: узел улицы на расстоянии
 * [minDistance, maxDistance] от игрока, вне поля зрения всех игроков, не в зоне трипода, в тикающем чанке.
 * Лимиты: роёв на уровне и патрульных мехов рядом с игроком. Мехи создаются обычным {@code finalizeSpawn},
 * поэтому собственная инициализация Warium выполняется; после входа в мир их подхватывает MAEvents (цели, рой).
 * Обычное правило исчезновения вдали от игроков не отключается: лишние мехи сами уходят.
 */
public final class RobotSpawner {
    private static final Map<ResourceKey<Level>, Long> NEXT = new HashMap<>();
    private static final Map<ResourceKey<Level>, Integer> CURSOR = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long> NEXT_SPECIAL = new HashMap<>();
    private static final Random RND = new Random();

    private RobotSpawner() {
    }

    public static void forget(ResourceKey<Level> dimension) {
        NEXT.remove(dimension);
        NEXT_SPECIAL.remove(dimension);
        CURSOR.remove(dimension);
    }

    public static void forgetAll() {
        NEXT.clear();
        NEXT_SPECIAL.clear();
        CURSOR.clear();
    }

    public static void tick(ServerLevel level) {
        if (!MAConfig.SPAWN_ENABLED.get()) return;
        long now = level.getGameTime();
        if (now % 20L != 0L) return;
        Long next = NEXT.get(level.dimension());
        if (next == null) {
            NEXT.put(level.dimension(), now + MAConfig.SPAWN_INTERVAL.get());
            return;
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL) return;
        List<ServerPlayer> players = eligible(level);
        if (players.isEmpty()) return;
        trySpecial(level, players, now);
        if (now < next) return;
        NEXT.put(level.dimension(), now + MAConfig.SPAWN_INTERVAL.get());
        int i = CURSOR.merge(level.dimension(), 1, Integer::sum);
        attempt(level, players.get(i % players.size()), false);
    }

    private static List<ServerPlayer> eligible(ServerLevel level) {
        List<ServerPlayer> list = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (WorldChecks.senses(p)) list.add(p);
        }
        return list;
    }

    /** Попытка спавна отряда у игрока. force = команда отладки: без лимитов и без требования скрытности. Возвращает число созданных. */
    public static int attempt(ServerLevel level, ServerPlayer player, boolean force) {
        SwarmManager mgr = SwarmManager.get(level);
        if (!force) {
            if (mgr.swarmCount() >= MAConfig.SPAWN_MAX_SWARMS.get()) return 0;
            if (mgr.membersNear(player.getX(), player.getZ(), 160.0D) >= MAConfig.SPAWN_MAX_NEAR_PLAYER.get()) return 0;
            if (mgr.swarmsNear(player.getX(), player.getZ(), 160.0D) >= 2) return 0; // рядом уже есть отряды: ещё не нужны
        }
        double min = force ? 24.0D : MAConfig.SPAWN_MIN_DISTANCE.get();
        double max = Math.max(min + 8.0D, force ? 60.0D : MAConfig.SPAWN_MAX_DISTANCE.get());
        double danger = MAConfig.APEX_DANGER_RADIUS.get();

        BlockPos spot = findSpot(level, mgr, player, min, max, force);
        if (spot == null) return 0;

        List<String> group = compose(level, force);
        int made = 0;
        for (int i = 0; i < group.size(); i++) {
            int ox = (i % 3 - 1) * 2;
            int oz = (i / 3) * -2;
            BlockPos at = Standable.findRoad(level, spot.getX() + ox, spot.getY(), spot.getZ() + oz, 2, 3, true);
            if (at == null) at = spot;
            if (spawnOne(level, group.get(i), at, false)) made++;
        }
        if (force) delay(level, 6000L);
        if (made > 0) MachineAwareness.LOGGER.debug("Spawned patrol of {} at {}", made, spot);
        return made;
    }

    /**
     * Состав отряда. Полный набор ролей колонны: командир ведёт, охрана парами, worker замыкает, дрон scout над группой.
     * В обычном спавне шанс командира, скаута и рабочего ниже 100%, но без них отряд всё равно собирается
     * (лидером становится охрана). {@code force} (команда) даёт полный состав всегда, чтобы проверять строй.
     */
    /** Точка на улице: узел графа в кольце [min, max] от игрока, вне поля зрения, не в зоне трипода, в тикающем чанке. */
    private static BlockPos findSpot(ServerLevel level, SwarmManager mgr, ServerPlayer player, double min, double max, boolean force) {
        double danger = MAConfig.APEX_DANGER_RADIUS.get();
        for (int tries = 0; tries < 6; tries++) {
            double a = RND.nextDouble() * Math.PI * 2.0D;
            double d = min + RND.nextDouble() * (max - min);
            int x = (int) Math.floor(player.getX() + Math.cos(a) * d);
            int z = (int) Math.floor(player.getZ() + Math.sin(a) * d);
            if (!level.hasChunkAt(new BlockPos(x, player.getBlockY(), z))) continue;
            BlockPos p = mgr.streetPoint(level, x, z, player.getBlockY());
            if (p == null || !level.isPositionEntityTicking(p)) continue;
            if (MAConfig.APEX_AVOIDANCE_ENABLED.get() && TripodTracker.nearTripod(level, p.getX(), p.getZ(), danger)) continue;
            if (!force && !hiddenFromAll(level, p, min)) continue;
            return p;
        }
        return null;
    }

    /** Откладывает естественный спавн: после ручного /spawn игрок должен видеть только свои отряды. */
    public static void delay(ServerLevel level, long ticks) {
        NEXT.put(level.dimension(), level.getGameTime() + ticks);
    }

    /**
     * Редкий спавн тяжёлых корпусов и опорных установок: далеко от точки старта мира, на дистанции 90..140 от игрока,
     * только если рядом уже есть патрули (есть «жизнь» района) и не больше specialMax таких машин на уровне.
     */
    private static void trySpecial(ServerLevel level, List<ServerPlayer> players, long now) {
        if (!MAConfig.SPECIAL_ENABLED.get() || MAConfig.SPECIAL_MAX.get() <= 0) return;
        Long next = NEXT_SPECIAL.get(level.dimension());
        if (next == null) {
            NEXT_SPECIAL.put(level.dimension(), now + MAConfig.SPECIAL_INTERVAL.get());
            return;
        }
        if (now < next) return;
        NEXT_SPECIAL.put(level.dimension(), now + MAConfig.SPECIAL_INTERVAL.get());
        if (RND.nextDouble() >= MAConfig.SPECIAL_CHANCE.get()) return;

        int existing = 0;
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof Mob m) || !WorldChecks.isWarium(m)) continue;
            UnitClass c = WorldChecks.classOf(m);
            if (c == UnitClass.HEAVY || c == UnitClass.ARTILLERY || c == UnitClass.STATIC_AA) existing++;
        }
        if (existing >= MAConfig.SPECIAL_MAX.get()) return;

        ServerPlayer player = players.get(RND.nextInt(players.size()));
        SwarmManager mgr = SwarmManager.get(level);
        if (mgr.membersNear(player.getX(), player.getZ(), 160.0D) < 3) return;
        BlockPos origin = level.getSharedSpawnPos();
        double minFromSpawn = MAConfig.SPECIAL_MIN_FROM_SPAWN.get();
        BlockPos spot = findSpot(level, mgr, player, 90.0D, 140.0D, false);
        if (spot == null) return;
        double dx = spot.getX() - origin.getX();
        double dz = spot.getZ() - origin.getZ();
        if (dx * dx + dz * dz < minFromSpawn * minFromSpawn) return;

        double r = RND.nextDouble();
        String path;
        if (r < 0.4D) {
            String[] hulls = {"eradicator_hull", "decimator_hull", "prototype_hull"};
            path = hulls[RND.nextInt(hulls.length)];
        } else {
            path = r < 0.7D ? "mortarer" : "ciws";
        }
        if (spawnOne(level, path, spot, false)) MachineAwareness.LOGGER.debug("Special spawn {} at {}", path, spot);
    }

    private static List<String> compose(ServerLevel level, boolean force) {
        List<String> g = new ArrayList<>();
        if (force || RND.nextDouble() < 0.85D) g.add("commander");
        int riflers = 2 + RND.nextInt(2);
        for (int i = 0; i < riflers; i++) g.add("rifler");
        if (force || RND.nextDouble() < 0.6D) g.add("striker");
        if (force || RND.nextDouble() < 0.75D) g.add("worker");
        if (RND.nextDouble() < MAConfig.SPAWN_HEAVY_CHANCE.get()) g.add(RND.nextBoolean() ? "eradicator_hull" : "decimator_hull");
        // Воздух: scout только в составе наземной группы (кружит над ней и пингует), hunter отдельно и реже.
        // raidscout и reaper скриптованные рейдовые мобы: не спавним и не трогаем.
        if (force || (RND.nextDouble() < MAConfig.SPAWN_SCOUT_CHANCE.get() && countOf(level, "scout") < MAConfig.SPAWN_MAX_SCOUTS.get())) g.add("scout");
        if (!force && RND.nextDouble() < MAConfig.SPAWN_AIR_CHANCE.get() && countOf(level, "hunter") < MAConfig.SPAWN_MAX_AIR.get()) g.add("hunter");
        return g;
    }

    /** Команда /machineawareness spawn air: scout и hunter рядом с игроком на высоте дозора. */
    public static int attemptAir(ServerLevel level, ServerPlayer player) {
        int made = 0;
        for (String path : new String[]{"scout", "hunter"}) {
            double a = RND.nextDouble() * Math.PI * 2.0D;
            int x = (int) Math.floor(player.getX() + Math.cos(a) * 30.0D);
            int z = (int) Math.floor(player.getZ() + Math.sin(a) * 30.0D);
            if (!level.hasChunkAt(new BlockPos(x, player.getBlockY(), z))) continue;
            if (spawnOne(level, path, new BlockPos(x, player.getBlockY(), z), false)) made++;
        }
        return made;
    }

    /** Сколько машин данного типа сейчас в мире (раз в минуту при спавне, не в горячем пути). */
    private static int countOf(ServerLevel level, String path) {
        int n = 0;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof Mob m && path.equals(WorldChecks.pathOf(m))) n++;
        }
        return n;
    }

    private static boolean spawnOne(ServerLevel level, String path, BlockPos at, boolean ignored) {
        ResourceLocation id = new ResourceLocation(WorldChecks.WARIUM, path);
        // У реестра сущностей есть значение по умолчанию: неизвестное имя не должно превратиться в свинью.
        if (!ForgeRegistries.ENTITY_TYPES.containsKey(id)) return false;
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(id);
        if (type == null) return false;
        Entity e = type.create(level);
        if (!(e instanceof Mob mob)) return false;
        boolean air = path.equals("hunter") || path.equals("scout");
        double y = at.getY();
        if (air && level.hasChunkAt(at)) {
            y = Math.min(level.getMaxBuildHeight() - 4,
                level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()) + MAConfig.AIR_ALTITUDE.get());
        }
        mob.moveTo(at.getX() + 0.5D, y, at.getZ() + 0.5D, RND.nextFloat() * 360.0F, 0.0F);
        if (!air && !level.noCollision(mob)) {
            mob.discard();
            return false;
        }
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.NATURAL, null, null);
        return level.addFreshEntity(mob);
    }

    /** Ни один игрок не ближе minDistance и не видит точку (трассировка от глаз игрока). */
    private static boolean hiddenFromAll(ServerLevel level, BlockPos p, double minDistance) {
        Vec3 to = new Vec3(p.getX() + 0.5D, p.getY() + 1.6D, p.getZ() + 0.5D);
        for (ServerPlayer pl : level.players()) {
            if (!pl.isAlive() || pl.isSpectator()) continue;
            double dx = pl.getX() - to.x;
            double dz = pl.getZ() - to.z;
            double d2 = dx * dx + dz * dz;
            if (d2 < minDistance * minDistance) return false;
            if (d2 > 160.0D * 160.0D) continue;
            if (!WorldChecks.loadedAlong(level, pl.getEyePosition(), to)) continue; // незагруженное игрок не видит
            BlockHitResult hit = level.clip(new ClipContext(pl.getEyePosition(), to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, pl));
            boolean visible = hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(to) < 4.0D;
            if (visible) return false;
        }
        return true;
    }
}
