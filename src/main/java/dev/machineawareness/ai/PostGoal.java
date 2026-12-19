package dev.machineawareness.ai;

import dev.machineawareness.config.MAConfig;
import dev.machineawareness.world.TripodTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Пост для опорных установок (ciws, mortarer): держит позицию вместо пешего блуждания Warium (RandomStrollGoal 12).
 * Цель с приоритетом 11 занимает флаг MOVE, поэтому блуждание не запускается. Если мех ушёл с поста (прятался от
 * трипода), он возвращается, но только если пост не в зоне трипода: иначе пост переносится на текущее место.
 */
public final class PostGoal extends Goal {
    private final Mob mob;
    private BlockPos post;
    private int nextCheck;
    private int runTicks;

    public PostGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (!(mob.level() instanceof ServerLevel level) || !MAConfig.POST_ENABLED.get()) return false;
        if (mob.getTarget() != null || !mob.isAlive() || mob.isPassenger()) return false;
        if (post == null) post = mob.blockPosition();
        if (mob.tickCount < nextCheck) return false;
        nextCheck = mob.tickCount + 20;

        if (MAConfig.APEX_AVOIDANCE_ENABLED.get()
            && TripodTracker.nearTripod(level, post.getX(), post.getZ(), MAConfig.APEX_DANGER_RADIUS.get())) {
            post = mob.blockPosition();
        }
        return true; // всегда занимаем MOVE: блуждание не стартует
    }

    @Override
    public void start() {
        runTicks = 0;
        if (post.distSqr(mob.blockPosition()) > 36.0D) {
            mob.getNavigation().moveTo(post.getX() + 0.5D, post.getY(), post.getZ() + 0.5D, 0.7D);
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (mob.getTarget() != null || !mob.isAlive()) return false;
        return runTicks++ < 100;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }
}
