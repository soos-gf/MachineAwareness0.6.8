package dev.machineawareness.ai;

import dev.machineawareness.core.Perf;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.Swarm;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.world.Standable;
import dev.machineawareness.world.TripodTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;

/**
 * Выход на улицу. Если наземный мех больше 3 секунд не видит неба (в здании, под перекрытием), он идёт к ближайшей
 * точке улицы под открытым небом. Не работает, пока рядом трипод (там мех прячется намеренно): после ухода
 * трипода мехи сами выходят из укрытий. Принудительного переноса на улицу нет: если обычный путь не строится,
 * через {@code road.indoorRescueTicks} поиск выхода расширяется (радиус 60, до 10 вариантов с проверкой пути).
 * Пока рой расследует сигнал и сошёл с дороги к зоне проверки, цель молчит.
 *
 * <p>Приоритет 4: выше патруля (5), ниже HideFromApexGoal (2). Зависимость от roadPoint SwarmManager: узел графа улиц.
 */
public final class LeaveBuildingGoal extends Goal {
    private final Mob mob;
    private BlockPos dest;
    private int nextCheck;
    private int runTicks;
    private int indoorSince = -1;

    public LeaveBuildingGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        long t0 = Perf.start();
        try {
            return canUse0();
        } finally {
            Perf.end("цель: выход из зданий", t0);
        }
    }

    private boolean canUse0() {
        if (!(mob.level() instanceof ServerLevel level) || !MAConfig.LEAVE_BUILDINGS.get()) return false;
        if (mob.getTarget() != null || !mob.isAlive() || mob.isPassenger() || !mob.onGround()) return false;
        if (mob.tickCount < nextCheck) return false;
        nextCheck = mob.tickCount + 20;

        if (level.canSeeSky(mob.blockPosition())) {
            indoorSince = -1;
            return false;
        }
        if (indoorSince < 0) indoorSince = mob.tickCount;
        int indoor = mob.tickCount - indoorSince;
        if (indoor < 60) return false;

        Swarm sw = SwarmManager.get(level).swarmOf(mob);
        if (sw != null && sw.state == Swarm.State.INVESTIGATE) return false; // проверка зоны: сход с дороги разрешён

        if (MAConfig.APEX_AVOIDANCE_ENABLED.get()
            && TripodTracker.nearTripod(level, mob.getX(), mob.getZ(), MAConfig.APEX_DANGER_RADIUS.get())) {
            return false; // трипод рядом: мех прячется, выйдет после его ухода
        }

        boolean wide = indoor >= MAConfig.INDOOR_RESCUE_TICKS.get();
        BlockPos street = findStreet(level, wide);
        if (street == null) return false;
        Path path = mob.getNavigation().createPath(street, 0);
        if (path == null || !path.canReach()) return false;
        dest = street;
        return true;
    }

    /** Ближайшая точка улицы. wide: после долгого сидения в здании ищем шире и проверяем путь у каждого варианта. */
    private BlockPos findStreet(ServerLevel level, boolean wide) {
        BlockPos p = SwarmManager.get(level).streetPoint(level, mob.getBlockX(), mob.getBlockZ(), mob.getBlockY());
        if (p != null && !wide) return p;
        if (p != null) {
            Path path = mob.getNavigation().createPath(p, 0);
            if (path != null && path.canReach()) return p;
        }
        int radius = wide ? 60 : 20;
        int tries = wide ? 10 : 6;
        for (int i = 0; i < tries; i++) {
            int x = mob.getBlockX() + mob.getRandom().nextInt(radius * 2 + 1) - radius;
            int z = mob.getBlockZ() + mob.getRandom().nextInt(radius * 2 + 1) - radius;
            BlockPos c = Standable.findRoad(level, x, mob.getBlockY(), z, 3, 4, true);
            if (c == null) continue;
            if (!wide) return c;
            Path path = mob.getNavigation().createPath(c, 0);
            if (path != null && path.canReach()) return c;
        }
        return null;
    }

    @Override
    public void start() {
        runTicks = 0;
        mob.getNavigation().moveTo(dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D, 1.0D);
    }

    @Override
    public boolean canContinueToUse() {
        if (!(mob.level() instanceof ServerLevel level)) return false;
        if (mob.getTarget() != null || !mob.isAlive() || mob.getNavigation().isDone()) return false;
        return runTicks++ < 300 && !level.canSeeSky(mob.blockPosition());
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        dest = null;
    }
}
