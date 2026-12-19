package dev.machineawareness.core;

import dev.machineawareness.MachineAwareness;
import dev.machineawareness.ai.AirWatchGoal;
import dev.machineawareness.ai.HeavyGoal;
import dev.machineawareness.ai.HideFromApexGoal;
import dev.machineawareness.ai.HoldCoverGoal;
import dev.machineawareness.ai.LeaveBuildingGoal;
import dev.machineawareness.ai.PostGoal;
import dev.machineawareness.ai.PatrolGoal;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.sense.LightSensor;
import dev.machineawareness.world.GroundZeroCompat;
import dev.machineawareness.world.RobotSpawner;
import dev.machineawareness.world.TripodTracker;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Подключение мехов к системе: цели при входе в мир, тик роёв и сенсоров, очистка кэшей. */
@Mod.EventBusSubscriber(modid = MachineAwareness.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MAEvents {
    private MAEvents() {
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        TripodTracker.onJoin(level, entity);

        if (!(entity instanceof Mob mob)) return;
        if (!WorldChecks.isGroundZero(level)) return;

        // Приоритеты целей. У commander собственное блуждание Warium (RandomStrollGoal) стоит на приоритете 2 и перебивало
        // наш патруль (5): командир дёргался и рвал колонну. Поэтому его цели получают номера ниже 2.
        // У тяжёлых корпусов блуждание на 5-6, поэтому HeavyGoal стоит на 4.
        boolean commander = "commander".equals(WorldChecks.pathOf(mob));

        // Цели не сохраняются вместе с сущностью, поэтому они добавляются при каждом входе в мир.
        // Прежняя версия хранила флаг "цель уже добавлена" в NBT, и после перезагрузки чанка патруль пропадал.
        if (MAConfig.APEX_AVOIDANCE_ENABLED.get() && WorldChecks.isApexAvoider(mob)
            && !hasGoal(mob, HideFromApexGoal.class)) {
            mob.goalSelector.addGoal(commander ? -3 : 2, new HideFromApexGoal(mob));
        }
        if (MAConfig.PATROLS_ENABLED.get() && WorldChecks.isPatrolCandidate(mob)
            && !hasGoal(mob, PatrolGoal.class)) {
            mob.goalSelector.addGoal(commander ? 1 : 5, new PatrolGoal(mob));
            SwarmManager.get(level).enqueue(mob);
        }

        // Наземные мехи, оказавшиеся в здании (прятались от трипода, зашли по маршруту), выходят на улицу.
        if ((WorldChecks.classOf(mob) == UnitClass.GROUND_PATROL || WorldChecks.classOf(mob) == UnitClass.GROUND_OTHER)
            && !hasGoal(mob, LeaveBuildingGoal.class)) {
            mob.goalSelector.addGoal(commander ? -1 : 4, new LeaveBuildingGoal(mob));
        }
        if ((WorldChecks.classOf(mob) == UnitClass.GROUND_PATROL || WorldChecks.classOf(mob) == UnitClass.GROUND_OTHER)
            && !hasGoal(mob, HoldCoverGoal.class)) {
            mob.goalSelector.addGoal(commander ? -2 : 3, new HoldCoverGoal(mob));
        }

        // Остальные классы Warium (0.6.0): тяжёлые, воздух, опорные установки.
        UnitClass cls = WorldChecks.classOf(mob);
        switch (cls) {
            case HEAVY -> {
                if (!hasGoal(mob, HeavyGoal.class)) mob.goalSelector.addGoal(4, new HeavyGoal(mob));
            }
            case AIR_RECON, AIR_STRIKE -> {
                if (!hasGoal(mob, AirWatchGoal.class)) mob.goalSelector.addGoal(6, new AirWatchGoal(mob, cls));
            }
            case ARTILLERY, STATIC_AA -> {
                if (!hasGoal(mob, PostGoal.class)) mob.goalSelector.addGoal(11, new PostGoal(mob));
                if (cls == UnitClass.ARTILLERY) SwarmManager.get(level).registerPost(mob);
            }
            default -> {
            }
        }
        if (MAConfig.DEBUG_LOG_TYPES.get() && cls != UnitClass.OTHER) logType(mob, cls);
    }

    private static final java.util.Set<String> LOGGED = new java.util.HashSet<>();

    /** Один раз на тип: чем реально двигается машина Warium (нужно для воздуха и тяжёлых). */
    private static void logType(Mob mob, UnitClass cls) {
        String path = WorldChecks.pathOf(mob);
        if (!LOGGED.add(path)) return;
        MachineAwareness.LOGGER.info("[types] {} class={} nav={} move={} noGravity={} class={}", path, cls,
            mob.getNavigation().getClass().getSimpleName(), mob.getMoveControl().getClass().getSimpleName(),
            mob.isNoGravity(), mob.getClass().getName());
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TripodTracker.onLeave(level, event.getEntity());
            SwarmManager.get(level).unregisterPost(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.level instanceof ServerLevel level)) return;
        if (!WorldChecks.isGroundZero(level)) return;
        long t0 = Perf.start();
        LightSensor.tick(level);
        Perf.end("сенсор: свет", t0);
        t0 = Perf.start();
        SwarmManager.get(level).tick(level);
        Perf.end("рои (мышление)", t0);
        t0 = Perf.start();
        RobotSpawner.tick(level);
        Perf.end("спавн", t0);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        SwarmManager.forget(level.dimension());
        RobotSpawner.forget(level.dimension());
        WorldChecks.forget(level.dimension());
        GroundZeroCompat.forget(level.dimension());
        TripodTracker.forget(level.dimension());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        // В одиночной игре сервер пересоздаётся внутри одной JVM, статические кэши надо сбросить.
        SwarmManager.forgetAll();
        RobotSpawner.forgetAll();
        LOGGED.clear();
        WorldChecks.forgetAll();
        GroundZeroCompat.forgetAll();
        TripodTracker.forgetAll();
    }

    private static boolean hasGoal(Mob mob, Class<? extends Goal> type) {
        return mob.goalSelector.getAvailableGoals().stream().anyMatch(w -> type.isInstance(w.getGoal()));
    }
}
