package dev.machineawareness.ai;

import dev.machineawareness.core.Perf;
import dev.machineawareness.MachineAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.Swarm;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.core.Tactics;
import dev.machineawareness.world.Standable;
import dev.machineawareness.world.TripodTracker;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Тяжёлая машина (eradicator/decimator/prototype корпус): отдельный тактический класс.
 * <ol>
 *   <li>Тревога, пинг или потерянный контакт (ALERT, PING, SIGHT) в радиусе alertRadius: выдвигается на рубеж
 *       pressRange от места события (давит, но не лезет вплотную).</li>
 *   <li>Иначе сопровождает ближайший рой на дистанции standoff позади лидера.</li>
 *   <li>Иначе (heavy.patrol) медленно ездит по улицам: раз в ~30 с точка на 50..90 блоков.</li>
 * </ol>
 *
 * <p>0.6.4: корпуса «не двигались с места». Теперь нет требования стоять на земле, сигналы шире (PING, SIGHT),
 * есть патруль, а если путь навигацией не строится (огромный хитбокс), движение идёт напрямую через MoveControl
 * с проверкой застревания. Тяжёлые не входят в рои и колонну не ломают; трипода не атакуют (TargetAwareness).
 * Standoff по умолчанию 44: Warium заставляет лёгких мехов расходиться с тяжёлыми корпусами примерно на 40 блоков.
 */
public final class HeavyGoal extends Goal {
    private final Mob mob;
    private BlockPos dest;
    private boolean pressing;
    private boolean direct;
    private int nextCheck;
    private int runTicks;
    private int nextPatrol;
    private Vec3 lastPos = Vec3.ZERO;
    private int stuckTicks;
    private boolean logged;

    public HeavyGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        long t0 = Perf.start();
        try {
            return canUse0();
        } finally {
            Perf.end("цель: тяжёлые", t0);
        }
    }

    private boolean canUse0() {
        if (!(mob.level() instanceof ServerLevel level) || !MAConfig.HEAVY_ENABLED.get()) return false;
        if (mob.getTarget() != null || !mob.isAlive() || mob.isPassenger()) return false;
        if (mob.tickCount < nextCheck) return false;
        nextCheck = mob.tickCount + 40 + mob.getRandom().nextInt(20);

        SwarmManager mgr = SwarmManager.get(level);
        long now = level.getGameTime();
        double danger = MAConfig.APEX_DANGER_RADIUS.get();
        boolean apex = MAConfig.APEX_AVOIDANCE_ENABLED.get();

        double gx;
        double gz;
        SignalMap.Entry cue = mgr.signals().strongest(mob.getX(), mob.getZ(), MAConfig.HEAVY_ALERT_RADIUS.get(), now,
            e -> (e.type == SignalMap.Type.ALERT || e.type == SignalMap.Type.PING || e.type == SignalMap.Type.SIGHT)
                && !(apex && TripodTracker.nearTripod(level, e.x, e.z, danger)));
        if (cue != null) {
            double press = MAConfig.HEAVY_PRESS_RANGE.get();
            double d = Math.hypot(cue.x - mob.getX(), cue.z - mob.getZ());
            if (d <= press + 8.0D) return false; // уже на рубеже: стоит и работает
            double[] pt = Tactics.standoff(mob.getX(), mob.getZ(), cue.x, cue.z, press);
            gx = pt[0];
            gz = pt[1];
            pressing = true;
        } else {
            Swarm s = mgr.nearestSwarm(mob.getX(), mob.getZ(), 120.0D);
            if (s != null) {
                double st = MAConfig.HEAVY_STANDOFF.get();
                gx = s.lastX - s.headX * st;
                gz = s.lastZ - s.headZ * st;
                if (Math.hypot(gx - mob.getX(), gz - mob.getZ()) < 14.0D) return false;
            } else if (MAConfig.HEAVY_PATROL.get() && mob.tickCount >= nextPatrol) {
                nextPatrol = mob.tickCount + 500 + mob.getRandom().nextInt(400);
                double a = mob.getRandom().nextDouble() * Math.PI * 2.0D;
                double r = 50.0D + mob.getRandom().nextDouble() * 40.0D;
                gx = mob.getX() + Math.cos(a) * r;
                gz = mob.getZ() + Math.sin(a) * r;
            } else {
                return false;
            }
            pressing = false;
        }
        if (apex && TripodTracker.nearTripod(level, gx, gz, danger)) return false;
        if (!level.hasChunkAt(new BlockPos((int) gx, mob.getBlockY(), (int) gz))) return false;
        BlockPos p = mgr.streetPoint(level, (int) Math.floor(gx), (int) Math.floor(gz), mob.getBlockY());
        if (p == null) p = Standable.findRoad(level, (int) Math.floor(gx), mob.getBlockY(), (int) Math.floor(gz), 3, 6, true);
        if (p == null) p = Standable.find(level, (int) Math.floor(gx), mob.getBlockY(), (int) Math.floor(gz));
        if (p == null) return false;
        dest = p;
        return true;
    }

    @Override
    public void start() {
        runTicks = 0;
        stuckTicks = 0;
        lastPos = mob.position();
        double speed = pressing ? 0.8D : 0.55D;
        direct = !mob.getNavigation().moveTo(dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D, speed);
        if (direct && !logged) {
            logged = true;
            MachineAwareness.LOGGER.info("Heavy {}: navigation has no path, driving directly (nav={}, move={})",
                WorldChecks.pathOf(mob), mob.getNavigation().getClass().getSimpleName(), mob.getMoveControl().getClass().getSimpleName());
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (!mob.isAlive() || mob.getTarget() != null || runTicks > 600) return false;
        if (direct) return Math.hypot(dest.getX() + 0.5D - mob.getX(), dest.getZ() + 0.5D - mob.getZ()) > 4.0D && stuckTicks < 3;
        return !mob.getNavigation().isDone();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        runTicks++;
        if (runTicks % 20 != 0) return;
        if (direct) {
            // Прямое управление: MoveControl ведёт к точке, без построения пути; застревание отслеживаем.
            mob.getMoveControl().setWantedPosition(dest.getX() + 0.5D, dest.getY(), dest.getZ() + 0.5D, pressing ? 0.8D : 0.55D);
        }
        Vec3 pos = mob.position();
        if (pos.distanceToSqr(lastPos) < 1.0D) stuckTicks++;
        else stuckTicks = 0;
        lastPos = pos;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        dest = null;
        direct = false;
    }
}
