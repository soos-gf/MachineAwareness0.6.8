package dev.machineawareness.ai;

import dev.machineawareness.core.Perf;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.Role;
import dev.machineawareness.core.Swarm;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.world.Standable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Исполнитель приказа роя. Лидер идёт к точке назначения по улице, остальные держат своё место в колонне
 * относительно <b>текущей</b> позиции лидера.
 *
 * <p>0.6.8: цель больше не заканчивается, когда мех дошёл. Пока мех состоит в рое и не в бою, цель остаётся
 * активной и занимает флаг MOVE: на месте она «держит строй» (holding), при необходимости снова идёт.
 * Это важно: из разбора Warium 1.3.12 известно, что у мехов есть собственные цели движения, которые раньше
 * вклинивались в паузы нашей цели: RandomStrollGoal у commander стоит на приоритете 2 (у остальных 9-13),
 * а AvoidEntityGoal заставляет rifler, striker и assassin разбегаться друг от друга в радиусе 20 блоков.
 * Поэтому командир дёргался, а охрана «дрожала» и расползалась. Теперь у commander приоритет патруля 1
 * (ниже его блуждания 2), у остальных 5 (выше блуждания 9-13 и разбегания 6-8, но ниже уклонения от тяжёлых корпусов 3-5).
 *
 * <p>Контроль дороги: если мех несколько проверок подряд не под открытым небом (зашёл в здание), движение
 * прерывается, а лидеру это засчитывается как застревание (узел блокируется).
 */
public final class PatrolGoal extends Goal {
    private static final int OFF_ROAD_LIMIT = 4;

    private final Mob mob;
    private Swarm swarm;
    private BlockPos target;
    private boolean leader;
    private boolean holding;
    private int seenVersion = -1;
    private int runTicks;
    private int nextCheck;
    private int offRoad;
    private int nextMoveTry;
    private boolean investigating;
    private boolean aborted;
    private boolean offRoadAbort;

    public PatrolGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        long t0 = Perf.start();
        try {
            return canUse0();
        } finally {
            Perf.end("цель: патруль (canUse)", t0);
        }
    }

    private boolean canUse0() {
        if (!(mob.level() instanceof ServerLevel level)) return false;
        if (mob.tickCount < nextCheck) return false;
        nextCheck = mob.tickCount + 5 + mob.getRandom().nextInt(5);

        if (mob.getTarget() != null || mob.isPassenger() || !mob.isAlive()) return false;
        Swarm s = SwarmManager.get(level).swarmOf(mob);
        if (s == null || s.leader == null) return false;
        if (s.state == Swarm.State.ENGAGE && s.role(mob.getUUID()) != Role.VANGUARD) return false;

        this.swarm = s;
        this.leader = mob.getUUID().equals(s.leader);
        this.holding = true;
        this.target = null;
        return true;
    }

    @Override
    public void start() {
        runTicks = 0;
        offRoad = 0;
        nextMoveTry = 0;
        aborted = false;
        offRoadAbort = false;
        if (mob.level() instanceof ServerLevel level) reevaluate(level);
    }

    @Override
    public boolean canContinueToUse() {
        if (aborted || mob.getTarget() != null || !mob.isAlive() || swarm == null) return false;
        return !(swarm.state == Swarm.State.ENGAGE && swarm.role(mob.getUUID()) != Role.VANGUARD);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        long t0 = Perf.start();
        try {
            tick0();
        } finally {
            Perf.end("цель: патруль (tick)", t0);
        }
    }

    private void tick0() {
        runTicks++;
        if (runTicks % 10 != 0 || !(mob.level() instanceof ServerLevel level)) return;

        if (SwarmManager.get(level).swarmOf(mob) != swarm) { // рой сменился (слияние, исключение): перезапуск
            aborted = true;
            return;
        }

        // Контроль дороги раз в секунду, только пока идём.
        if (!holding && runTicks % 20 == 0) {
            if (MAConfig.ROAD_REQUIRE_SKY.get() && !level.canSeeSky(mob.blockPosition())
                && !(swarm.state == Swarm.State.INVESTIGATE && swarm.closedIn)) {
                if (++offRoad >= OFF_ROAD_LIMIT) {
                    aborted = true;
                    offRoadAbort = leader;
                    return;
                }
            } else {
                offRoad = 0;
            }
        }
        reevaluate(level);
    }

    /** Нужно ли идти: к цели роя (лидер) или к своему месту в колонне. Иначе держим строй на месте. */
    private void reevaluate(ServerLevel level) {
        BlockPos t = null;
        double threshold;
        if (leader) {
            if (swarm.hasDest && !swarm.waitForStragglers) t = BlockPos.containing(swarm.moveX(), swarm.moveY(), swarm.moveZ());
            threshold = 16.0D;
        } else {
            t = followerSlot(level, swarm);
            threshold = 36.0D;
        }

        boolean far = t != null && t.distToCenterSqr(mob.getX(), mob.getY(), mob.getZ()) > threshold;
        if (far && mob.onGround()) {
            investigating = swarm.state == Swarm.State.INVESTIGATE;
            boolean fresh = holding || target == null || t.distSqr(target) > (leader ? 4.0D : 36.0D)
                || (leader && swarm.destVersion != seenVersion);
            if (fresh || mob.getNavigation().isDone()) {
                if (runTicks < nextMoveTry) return;
                holding = false;
                target = t;
                seenVersion = swarm.destVersion;
                if (!moveToTarget()) {
                    // Путь не построился: лидеру это засчитывается как застревание, остальные повторят позже.
                    swarm.navFails++;
                    if (leader) swarm.reportStuck(level.getGameTime());
                    nextMoveTry = runTicks + 40;
                    holding = true;
                    target = null;
                } else if (leader && fresh) {
                    swarm.goalStarts++;
                }
            }
        } else if (!far && !holding) {
            holding = true;
            target = null;
            mob.getNavigation().stop();
        }
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        // Лидер ушёл с дороги и застрял: узел блокируется.
        if (offRoadAbort && swarm != null && mob.level() instanceof ServerLevel level) {
            swarm.reportStuck(level.getGameTime());
        }
        swarm = null;
        target = null;
        holding = false;
    }

    private boolean moveToTarget() {
        return mob.getNavigation().moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, speed());
    }

    /** Скорость: лидер задаёт темп колонны, остальные догоняют, если отстали. */
    private double speed() {
        if (leader) return (investigating ? 1.0D : 0.72D) * swarm.leaderSpeed;
        if (swarm.role(mob.getUUID()) == Role.VANGUARD) return 0.95D;
        double dist = Math.sqrt(target.distToCenterSqr(mob.getX(), mob.getY(), mob.getZ()));
        double catchUp = Math.max(0.0D, Math.min(0.8D, (dist - 10.0D) / 20.0D));
        return 0.75D + catchUp; // отставшие бегут до 1.55 скорости и быстрее собирают колонну
    }

    /** Место этого меха в колонне: относительно лидера по направлению движения, на уровне дороги. */
    private BlockPos followerSlot(ServerLevel level, Swarm s) {
        if (!(level.getEntity(s.leader) instanceof Mob lead)) return null;
        double[] w = s.slotWorld(mob.getUUID(), lead.getX(), lead.getZ(), level.getGameTime());
        BlockPos found = Standable.findRoad(level, (int) Math.floor(w[0]), lead.getBlockY(), (int) Math.floor(w[1]),
            MAConfig.ROAD_Y_TOLERANCE.get(), 3, MAConfig.ROAD_REQUIRE_SKY.get());
        if (found != null && Math.abs(found.getY() - lead.getBlockY()) > 4) found = null; // другой уровень (этаж, крыша); завалы до 4 блоков проходим
        return found != null ? found : lead.blockPosition();
    }
}
