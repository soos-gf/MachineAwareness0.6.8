package dev.machineawareness.world;

import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.Role;
import dev.machineawareness.core.UnitClass;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class WorldChecks {
    public static final String WARIUM = "crusty_chunks";
    public static final String TRIPODE = "tripode";

    /** Официальный тег Warium со всеми роботами (включая prototype_hull). */
    private static final TagKey<EntityType<?>> ROBOT_TAG =
        TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(WARIUM, "robot"));

    /** Кто патрулирует улицы. */
    private static final Set<String> PATROL_TYPES = Set.of("commander", "worker", "rifler", "striker");
    /** Наземные мехи, которые прячутся от трипода. Воздушные, турели и тяжёлые корпуса не входят. */
    private static final Set<String> APEX_AVOIDERS = Set.of(
        "commander", "worker", "rifler", "striker", "assassin", "breacher");

    private static final Map<ResourceKey<Level>, Boolean> GROUND_ZERO = new HashMap<>();

    private WorldChecks() {
    }

    /** Измерение построено генератором Ground Zero. Результат кэшируется на измерение. */
    public static boolean isGroundZero(ServerLevel level) {
        return GROUND_ZERO.computeIfAbsent(level.dimension(),
            k -> ModList.get().isLoaded("groundzero") && GroundZeroCompat.isCityGenerator(level));
    }

    public static boolean isWarium(Mob mob) {
        return mob.getType().is(ROBOT_TAG) || WARIUM.equals(namespace(mob.getType()));
    }

    /** Игрок, чьи действия создают сигналы и кого проверяют отряды (творческий режим по конфигу sense.includeCreative). */
    public static boolean senses(Player p) {
        return p.isAlive() && !p.isSpectator() && (MAConfig.SENSE_INCLUDE_CREATIVE.get() || !p.isCreative());
    }

    /**
     * Все ли чанки вдоль отрезка загружены. Нужен перед level.clip: трассировка через незагруженный чанк в ванили
     * не возвращает «пусто», а синхронно грузит (и генерирует) его, что давало секундные подвисания сервера.
     */
    public static boolean loadedAlong(ServerLevel level, Vec3 a, Vec3 b) {
        double len = a.distanceTo(b);
        int steps = Math.max(1, (int) Math.ceil(len / 8.0D));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            BlockPos p = BlockPos.containing(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
            if (!level.hasChunkAt(p)) return false;
        }
        return true;
    }

    public static String pathOf(Mob mob) {
        return WARIUM.equals(namespace(mob.getType())) ? path(mob.getType()) : "";
    }

    public static UnitClass classOf(Mob mob) {
        return UnitClass.of(pathOf(mob));
    }

    public static boolean isPatrolCandidate(Mob mob) {
        return WARIUM.equals(namespace(mob.getType())) && PATROL_TYPES.contains(path(mob.getType()));
    }

    public static boolean isApexAvoider(Mob mob) {
        return WARIUM.equals(namespace(mob.getType())) && APEX_AVOIDERS.contains(path(mob.getType()));
    }

    /** Роль меха в строю: командир ведёт, скаут идёт впереди, рабочий замыкает, остальные охраняют. */
    public static Role roleOf(Mob mob) {
        return switch (path(mob.getType())) {
            case "commander" -> Role.COMMAND;
            case "worker" -> Role.REAR;
            default -> Role.GUARD;
        };
    }

    /** Существа мода Tripode: трипод, сталкер, краулер, зонд. */
    public static boolean isTripodeFamily(net.minecraft.world.entity.Entity entity) {
        return TRIPODE.equals(namespace(entity.getType()));
    }

    public static void forget(ResourceKey<Level> dimension) {
        GROUND_ZERO.remove(dimension);
    }

    public static void forgetAll() {
        GROUND_ZERO.clear();
    }

    private static String namespace(EntityType<?> type) {
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(type);
        return key == null ? "" : key.getNamespace();
    }

    private static String path(EntityType<?> type) {
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(type);
        return key == null ? "" : key.getPath();
    }
}
