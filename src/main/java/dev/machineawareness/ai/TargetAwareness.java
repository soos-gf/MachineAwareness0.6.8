package dev.machineawareness.ai;

import dev.machineawareness.core.Perf;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.core.Tactics;
import dev.machineawareness.core.UnitClass;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Ограничивает назначение целей Warium: каждый получатель цели должен сам проходить проверку
 * дальности и видимости. Это же блокирует AutoscoutingProcedure Warium, который выбирает
 * самую дальнюю цель в кубе 400x400 и раздаёт её удалённым мехам.
 *
 * <p>Warium ставит цели через Mob.setTarget, а Forge 1.20.1 шлёт при этом LivingChangeTargetEvent,
 * поэтому перехват работает. Дополнительно: потерянный контакт превращается в сигнал для роя
 * (рой идёт проверить последнее место), а трипод и его создания никогда не становятся целью мехов.
 */
@Mod.EventBusSubscriber(modid = "machineawareness", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TargetAwareness {
    private TargetAwareness() {
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        long t0 = Perf.start();
        try {
            onLivingTick0(event);
        } finally {
            Perf.end("проверка целей", t0);
        }
    }

    private static void onLivingTick0(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) return;
        if (mob.level().isClientSide || mob.tickCount % 10 != 0) return;
        LivingEntity current = mob.getTarget();
        if (current == null) return;
        if (!(mob.level() instanceof ServerLevel level)) return;
        if (!WorldChecks.isWarium(mob) || !WorldChecks.isGroundZero(level)) return;

        if (current instanceof Player player) {
            if (!allows(level, mob, player)) {
                mob.setTarget(null);
                SwarmManager.get(level).signals().emit(SignalMap.Type.SIGHT,
                    player.getX(), player.getY(), player.getZ(),
                    48.0D, 0.9D, level.getGameTime(), MAConfig.SIGNAL_MEMORY_TICKS.get());
            }
        } else if (!allowsOther(mob, current)) {
            // Жители, големы и прочие цели Warium: тоже только в пределах дальности и видимости,
            // иначе дальняя цель навсегда держит отряд в режиме боя.
            mob.setTarget(null);
        }
    }

    /** Цель не игрок: трипод и его создания никогда; роботов Warium не трогаем; остальные по дальности и видимости. */
    private static boolean allowsOther(Mob mob, LivingEntity target) {
        if (MAConfig.IGNORE_TRIPOD_FAMILY.get() && WorldChecks.isTripodeFamily(target)) return false;
        if (target instanceof Mob m && WorldChecks.isWarium(m)) return true;
        double r = getMaxRange(mob);
        if (mob.distanceToSqr(target) > r * r) return false;
        return !MAConfig.REQUIRE_DIRECT_LINE_OF_SIGHT.get() || mob.hasLineOfSight(target);
    }

    @SubscribeEvent
    public static void onTargetChange(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) return;
        LivingEntity newTarget = event.getNewTarget();
        if (newTarget == null) return;
        if (!(mob.level() instanceof ServerLevel level)) return;
        if (!WorldChecks.isWarium(mob) || !WorldChecks.isGroundZero(level)) return;

        // Трипода с 1000 HP мех не победит, а взрыв луча запускает HurtByTargetGoal против него.
        if (MAConfig.IGNORE_TRIPOD_FAMILY.get() && WorldChecks.isTripodeFamily(newTarget)) {
            event.setCanceled(true);
            return;
        }

        if (newTarget instanceof Player player) {
            if (!allows(level, mob, player)) event.setCanceled(true);
        } else if (!allowsOther(mob, newTarget)) {
            event.setCanceled(true);
        }
    }

    /**
     * Можно ли этому меху вести огонь по игроку. Пехота, воздух и тяжёлые: дальность своего класса и прямая видимость.
     * Миномёт: окно дальности [artilleryMin, artilleryMax]; без собственной видимости бьёт только если рядом с целью
     * есть подтверждённая тревога (ALERT: кто-то из отряда видит цель), то есть по целеуказанию, а не по пингу.
     */
    public static boolean allows(ServerLevel level, Mob mob, Player player) {
        double dist = Math.sqrt(mob.distanceToSqr(player));
        boolean los = !MAConfig.REQUIRE_DIRECT_LINE_OF_SIGHT.get() || mob.hasLineOfSight(player);
        if (WorldChecks.classOf(mob) == UnitClass.ARTILLERY && MAConfig.POST_ENABLED.get()) {
            if (!Tactics.inArtilleryWindow(dist, MAConfig.ARTILLERY_MIN.get(), MAConfig.ARTILLERY_MAX.get())) return false;
            if (los) return true;
            if (level.getGameTime() < mob.getPersistentData().getLong("ma_art_until")) return true; // цель выдал директор артиллерии
            if (!MAConfig.ARTILLERY_NEEDS_SPOTTER.get()) return false;
            SignalMap sm = SwarmManager.get(level).signals();
            long now = level.getGameTime();
            return sm.hasNear(SignalMap.Type.ALERT, player.getX(), player.getZ(), 30.0D, now)
                || sm.hasNear(SignalMap.Type.PING, player.getX(), player.getZ(), 30.0D, now);
        }
        double maxRange = getMaxRange(mob);
        return dist <= maxRange && los;
    }

    public static boolean inRange(Mob mob, Player player) {
        double r = getMaxRange(mob);
        return mob.distanceToSqr(player) <= r * r;
    }

    public static double getMaxRange(Mob mob) {
        var key = ForgeRegistries.ENTITY_TYPES.getKey(mob.getType());
        if (key == null) return MAConfig.INFANTRY_TARGET_RANGE.get();
        return switch (key.getPath()) {
            case "scout", "raidscout" -> MAConfig.SCOUT_TARGET_RANGE.get();
            case "striker", "rifler", "worker" -> MAConfig.INFANTRY_TARGET_RANGE.get();
            case "commander" -> MAConfig.COMMAND_TARGET_RANGE.get();
            case "assassin", "mortarer", "ciws", "breacher" -> MAConfig.SPECIALIST_TARGET_RANGE.get();
            case "hunter", "reaper" -> MAConfig.AIR_TARGET_RANGE.get();
            case "eradicator_hull", "eradicator_turret", "eradicator_tank_turret",
                 "decimator_hull", "decimator_ifv_turret", "decimator_flamer_turret",
                 "decimator_support_turret", "prototype_hull" -> MAConfig.HEAVY_TARGET_RANGE.get();
            default -> MAConfig.INFANTRY_TARGET_RANGE.get();
        };
    }
}
