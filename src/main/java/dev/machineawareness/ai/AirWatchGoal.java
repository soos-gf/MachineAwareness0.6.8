package dev.machineawareness.ai;

import dev.machineawareness.core.Perf;
import dev.machineawareness.MachineAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.Swarm;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.core.Tactics;
import dev.machineawareness.core.UnitClass;
import dev.machineawareness.world.TripodTracker;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Воздушный дозор (scout, hunter, reaper). Не входит в наземные рои.
 *
 * <p>0.6.1: управление напрямую скоростью ({@code setDeltaMovement}) каждый тик, а не через навигацию: у воздушных
 * машин Warium нет подходящей путевой навигации, поэтому прежняя версия ничего не делала. Цели выполняются после
 * baseTick Warium, так что наш вектор скорости побеждает его собственный. Курс по высоте считается по карте высот
 * вдоль пути (с запасом над самым высоким зданием впереди), чтобы не врезаться в здания.
 * Без собственной цели машина кружит над центром дозора: сильнейший сигнал PING/ALERT/SIGHT в радиусе
 * responseRadius, иначе ближайший рой, иначе точка появления. С целью (бой) управление отдаётся Warium.
 */
public final class AirWatchGoal extends Goal {
    private static final double CLEARANCE = 8.0D;

    private final Mob mob;
    private final boolean recon;
    private BlockPos home;
    private double wantX, wantY, wantZ;
    private boolean planned;
    private int nextPlan;
    private int nextAlt;
    private double safeY;
    private boolean gravityLogged;
    // Центр дозора держится 150 тиков: раньше он прыгал между роем и сигналами, и машина дёргалась на месте.
    private double centerX, centerZ, centerRadius;
    private int centerUntil;
    // Против застревания в каркасах: проверка продвижения и отрыв вверх в случайную сторону.
    private Vec3 lastPos = Vec3.ZERO;
    private int nextStuckCheck;
    private int stuckStrikes;
    private int escapeUntil;
    private double escapeX, escapeZ;
    private boolean blockedAhead;

    public AirWatchGoal(Mob mob, UnitClass cls) {
        this.mob = mob;
        this.recon = cls == UnitClass.AIR_RECON;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        return MAConfig.AIR_ENABLED.get() && mob.level() instanceof ServerLevel
            && !engaged() && mob.isAlive() && !mob.isPassenger();
    }

    /** Бой: цель рядом и видна. Далёкая или невидимая цель Warium дозор не отменяет (раньше машина висела без дела). */
    private boolean engaged() {
        var t = mob.getTarget();
        if (t == null || !t.isAlive()) return false;
        if (recon) return true; // scout сам ведёт разведку цели (его процедура Warium), не мешаем
        return mob.distanceToSqr(t) < 64.0D * 64.0D && mob.hasLineOfSight(t);
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        planned = false;
        nextPlan = 0;
        nextAlt = 0;
        centerUntil = 0;
        stuckStrikes = 0;
        escapeUntil = 0;
        lastPos = mob.position();
        nextStuckCheck = mob.tickCount + 20;
        if (home == null) home = mob.blockPosition();
        if (!mob.isNoGravity()) {
            mob.setNoGravity(true);
            if (!gravityLogged) {
                gravityLogged = true;
                MachineAwareness.LOGGER.info("Air watch: gravity off for {}", WorldChecks.pathOf(mob));
            }
        }
    }

    @Override
    public void stop() {
        planned = false;
    }

    @Override
    public void tick() {
        long t0 = Perf.start();
        try {
            tick0();
        } finally {
            Perf.end("цель: воздушный дозор", t0);
        }
    }

    private void tick0() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        if (mob.tickCount >= nextPlan) {
            nextPlan = mob.tickCount + 30;
            plan(level);
        }
        if (!planned) return;

        Vec3 pos = mob.position();
        if (mob.tickCount >= nextAlt) {
            nextAlt = mob.tickCount + 5;
            safeY = computeSafeY(level, pos);
            blockedAhead = rayBlocked(level, pos);
        }
        if (mob.tickCount >= nextStuckCheck) {
            nextStuckCheck = mob.tickCount + 20;
            boolean collided = mob.horizontalCollision || mob.verticalCollision;
            if (pos.distanceToSqr(lastPos) < 0.8D || (collided && pos.distanceToSqr(lastPos) < 4.0D)) {
                if (++stuckStrikes >= 2) {
                    // Застряли (каркас здания, хитбокс): отрыв вверх в случайную сторону, затем новый центр дозора.
                    double a = mob.getRandom().nextDouble() * Math.PI * 2.0D;
                    escapeX = Math.cos(a) * 0.25D;
                    escapeZ = Math.sin(a) * 0.25D;
                    escapeUntil = mob.tickCount + 40;
                    centerUntil = 0;
                    nextPlan = 0;
                    stuckStrikes = 0;
                }
            } else {
                stuckStrikes = 0;
            }
            lastPos = pos;
        }
        double tx = wantX - pos.x;
        double tz = wantZ - pos.z;
        double horiz = Math.sqrt(tx * tx + tz * tz);
        if (horiz < 3.0D) nextPlan = 0; // дошли: следующая точка орбиты

        double targetY = Math.max(wantY, safeY);
        double ty = targetY - pos.y;
        double speed = recon ? 0.30D : 0.26D;
        // Ниже безопасной высоты: сначала набор высоты, горизонтальная скорость падает.
        double lowFactor = pos.y < safeY - 2.0D || blockedAhead ? 0.2D : 1.0D;
        double hx = horiz > 1.0E-3D ? tx / horiz * speed * lowFactor : 0.0D;
        double hz = horiz > 1.0E-3D ? tz / horiz * speed * lowFactor : 0.0D;
        double vy = Mth.clamp(ty * 0.08D, -0.12D, 0.18D);
        if (blockedAhead) vy = Math.max(vy, 0.22D); // впереди препятствие: набираем высоту
        if (mob.tickCount < escapeUntil) {
            hx = escapeX;
            hz = escapeZ;
            vy = 0.25D;
        }

        Vec3 v = mob.getDeltaMovement();
        Vec3 desired = new Vec3(hx, vy, hz);
        Vec3 nv = v.add(desired.subtract(v).scale(0.15D));
        mob.setDeltaMovement(nv);
        if (nv.x * nv.x + nv.z * nv.z > 1.0E-4D) {
            float yaw = (float) (Mth.atan2(nv.z, nv.x) * (180.0D / Math.PI)) - 90.0F;
            mob.setYRot(yaw);
            mob.yBodyRot = yaw;
            mob.yHeadRot = yaw;
        }
        mob.hasImpulse = true;
    }

    private void plan(ServerLevel level) {
        SwarmManager mgr = SwarmManager.get(level);
        long now = level.getGameTime();
        double danger = MAConfig.APEX_DANGER_RADIUS.get();
        boolean apex = MAConfig.APEX_AVOIDANCE_ENABLED.get();

        if (mob.tickCount >= centerUntil) {
            centerUntil = mob.tickCount + 150;
            double radius0 = MAConfig.AIR_ORBIT_RADIUS.get();
            SignalMap.Entry sig = mgr.signals().strongest(mob.getX(), mob.getZ(), MAConfig.AIR_RESPONSE_RADIUS.get(), now,
                e -> e.type != SignalMap.Type.SOUND && e.type != SignalMap.Type.LIGHT
                    && !(apex && TripodTracker.nearTripod(level, e.x, e.z, danger)));
            if (sig != null) {
                centerX = sig.x;
                centerZ = sig.z;
                centerRadius = recon ? radius0 * 0.7D : Math.min(radius0, 32.0D);
            } else {
                Swarm s = mgr.nearestSwarm(mob.getX(), mob.getZ(), 200.0D);
                if (s != null) {
                    centerX = s.lastX;
                    centerZ = s.lastZ;
                } else {
                    centerX = home.getX();
                    centerZ = home.getZ();
                }
                centerRadius = radius0;
            }
        }
        double cx = centerX;
        double cz = centerZ;
        double radius = centerRadius;
        // Идём по окружности: от текущего угла вперёд. Далеко от окружности: напрямую к ближайшей её точке.
        double cur = Math.atan2(mob.getZ() - cz, mob.getX() - cx);
        double dist = Math.hypot(mob.getZ() - cz, mob.getX() - cx);
        double step = dist > radius * 1.5D ? 0.0D : 0.7D;
        double[] pt = Tactics.orbit(cx, cz, radius, cur + step);
        if (apex && TripodTracker.nearTripod(level, pt[0], pt[1], danger)) {
            planned = false;
            return;
        }
        int bx = (int) Math.floor(pt[0]);
        int bz = (int) Math.floor(pt[1]);
        wantX = pt[0];
        wantZ = pt[1];
        // Высота цели: только по уже загруженным чанкам (getHeight иначе грузит чанк синхронно).
        int ground = groundAt(level, bx, bz, (int) mob.getY() - MAConfig.AIR_ALTITUDE.get());
        wantY = Math.min(level.getMaxBuildHeight() - 4, ground + MAConfig.AIR_ALTITUDE.get());
        planned = true;
    }

    /** Прямой луч вперёд на 8 блоков: если упирается в блок, надо набирать высоту. */
    private boolean rayBlocked(ServerLevel level, Vec3 pos) {
        double dx = wantX - pos.x;
        double dz = wantZ - pos.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0D) return false;
        Vec3 to = pos.add(dx / len * 8.0D, 0.0D, dz / len * 8.0D);
        if (!WorldChecks.loadedAlong(level, pos, to)) return false;
        HitResult hit = level.clip(new ClipContext(pos, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        return hit.getType() != HitResult.Type.MISS;
    }

    private double computeSafeY(ServerLevel level, Vec3 pos) {
        double dx = wantX - pos.x;
        double dz = wantZ - pos.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        int fallback = (int) pos.y - 8;
        int max = groundAt(level, (int) Math.floor(pos.x), (int) Math.floor(pos.z), fallback);
        if (len > 1.0D) {
            for (int k = 1; k <= 4; k++) {
                double f = Math.min(len, 8.0D * k) / len;
                int g = groundAt(level, (int) Math.floor(pos.x + dx * f), (int) Math.floor(pos.z + dz * f), fallback);
                if (g > max) max = g;
            }
        }
        return Math.min(level.getMaxBuildHeight() - 4, max + CLEARANCE);
    }

    private static int groundAt(ServerLevel level, int x, int z, int fallback) {
        if (!level.hasChunkAt(new BlockPos(x, 64, z))) return fallback;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }
}
