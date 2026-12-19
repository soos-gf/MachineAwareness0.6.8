package dev.machineawareness.sense;

import dev.machineawareness.core.Perf;
import dev.machineawareness.MachineAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.core.Tactics;
import dev.machineawareness.core.UnitClass;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * «Глаза роя»: commander (наземная разведка) и воздушный scout раз в секунду ищут игрока
 * в пределах своей дальности и с прямой видимостью. Рою уходит не позиция игрока, а пинг с погрешностью
 * (см. SwarmManager.reportSighting): отряд приходит в зону, проверяет её и только потом открывает огонь.
 */
@Mod.EventBusSubscriber(modid = MachineAwareness.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ReconSensor {
    private ReconSensor() {
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        long t0 = Perf.start();
        try {
            onLivingTick0(event);
        } finally {
            Perf.end("сенсор: разведка", t0);
        }
    }

    private static void onLivingTick0(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) return;
        if (mob.level().isClientSide || (mob.tickCount + mob.getId()) % 20 != 0) return;
        if (!(mob.level() instanceof ServerLevel level) || !mob.isAlive()) return;
        String path = WorldChecks.pathOf(mob);
        if (path.isEmpty() || !UnitClass.isSpotter(path)) return;
        if (!WorldChecks.isGroundZero(level)) return;

        double base = path.equals("commander") ? MAConfig.SPOT_RANGE_COMMANDER.get() : MAConfig.SPOT_RANGE_AIR.get();
        boolean night = level.isNight();
        Player best = null;
        double bestD = Double.MAX_VALUE;
        for (Player p : level.players()) {
            if (!WorldChecks.senses(p)) continue;
            double range = Tactics.spotRange(base, p.isCrouching(), night);
            double d = mob.distanceToSqr(p);
            if (d > range * range || d >= bestD) continue;
            if (!mob.hasLineOfSight(p)) continue;
            best = p;
            bestD = d;
        }
        if (best != null) SwarmManager.get(level).reportSighting(level, best, level.getGameTime());
    }
}
