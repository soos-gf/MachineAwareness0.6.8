package dev.machineawareness.ai;

import dev.machineawareness.config.MAConfig;
import dev.machineawareness.world.TripodTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Стоять в укрытии: пока трипод в радиусе опасности, а мех под крышей, он остаётся на месте (приоритет 3 с флагом MOVE
 * блокирует патруль и блуждание Warium). Укрытие от прямой угрозы по-прежнему ищет HideFromApexGoal (приоритет 2).
 * Когда трипод ушёл или погиб, цель отпускает меха: дальше его выводит LeaveBuildingGoal.
 */
public final class HoldCoverGoal extends Goal {
    private final Mob mob;
    private int nextCheck;
    private boolean holding;

    public HoldCoverGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    private boolean shouldHold() {
        if (!(mob.level() instanceof ServerLevel level)) return false;
        if (!MAConfig.APEX_HOLD_IN_COVER.get() || !MAConfig.APEX_AVOIDANCE_ENABLED.get()) return false;
        if (mob.getTarget() != null || !mob.isAlive() || mob.isPassenger()) return false;
        if (level.canSeeSky(mob.blockPosition())) return false;
        return TripodTracker.nearTripod(level, mob.getX(), mob.getZ(), MAConfig.APEX_DANGER_RADIUS.get());
    }

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextCheck) return false;
        nextCheck = mob.tickCount + 10;
        return shouldHold();
    }

    @Override
    public boolean canContinueToUse() {
        if (mob.tickCount >= nextCheck) {
            nextCheck = mob.tickCount + 20;
            holding = shouldHold();
        }
        return holding;
    }

    @Override
    public void start() {
        holding = true;
        mob.getNavigation().stop();
    }

    @Override
    public void stop() {
        holding = false;
    }
}
