package dev.machineawareness.sense;

import dev.machineawareness.core.Perf;
import dev.machineawareness.MachineAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Звуки игрока попадают в общую карту сигналов, а не рассылаются мехам.
 *
 * <p>0.6.4: раньше принимались только категории PLAYERS и BLOCKS, а выстрелы оружейных модов (в том числе Warium)
 * играются в NEUTRAL/HOSTILE/MASTER, поэтому мехи их «не слышали». Теперь звук любой категории считается
 * звуком игрока, если он исходит от самого игрока или звучит рядом с ним (до 6 блоков). Звуки других существ
 * (шаги и выстрелы мехов, мобов) по-прежнему не считаются: рой не пугается сам себя.
 * Громкие выстрелы (громкость до 3.0) слышны дальше обычных звуков.
 */
@Mod.EventBusSubscriber(modid = MachineAwareness.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SoundSensor {
    private static final double NEAR_PLAYER = 6.0D;

    private SoundSensor() {
    }

    @SubscribeEvent
    public static void onSound(PlayLevelSoundEvent event) {
        long t0 = Perf.start();
        try {
            onSound0(event);
        } finally {
            Perf.end("сенсор: звук", t0);
        }
    }

    private static void onSound0(PlayLevelSoundEvent event) {
        if (!MAConfig.SOUND_AWARENESS_ENABLED.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!WorldChecks.isGroundZero(level)) return;

        Vec3 position = null;
        Entity source = null;
        if (event instanceof PlayLevelSoundEvent.AtPosition atPosition) {
            position = atPosition.getPosition();
        } else if (event instanceof PlayLevelSoundEvent.AtEntity atEntity) {
            source = atEntity.getEntity();
            position = source.position();
        }
        if (position == null) return;

        SoundSource category = event.getSource();
        boolean classic = category == SoundSource.PLAYERS || category == SoundSource.BLOCKS;
        if (!classic) {
            // Оружие и прочие звуки других категорий: только если их издаёт игрок или они у игрока в руках.
            if (source != null) {
                if (!(source instanceof Player p) || !WorldChecks.senses(p)) return;
            } else if (!nearPlayer(level, position)) {
                return;
            }
        }

        float volume = event.getOriginalVolume();
        if (volume < MAConfig.SOUND_MIN_VOLUME.get()) return;

        double base = MAConfig.BASE_SOUND_RANGE.get();
        double range = Math.min(MAConfig.MAX_SOUND_RANGE.get(), base * Math.max(0.5D, Math.min(3.0D, volume)));
        SwarmManager.get(level).signals().emit(SignalMap.Type.SOUND,
            position.x, position.y, position.z, range, Math.min(1.0D, volume),
            level.getGameTime(), MAConfig.SIGNAL_MEMORY_TICKS.get());
    }

    private static boolean nearPlayer(ServerLevel level, Vec3 pos) {
        for (Player p : level.players()) {
            if (!WorldChecks.senses(p)) continue;
            if (p.position().distanceToSqr(pos) <= NEAR_PLAYER * NEAR_PLAYER) return true;
        }
        return false;
    }
}
