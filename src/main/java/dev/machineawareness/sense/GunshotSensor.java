package dev.machineawareness.sense;

import dev.machineawareness.core.Perf;
import dev.machineawareness.MachineAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Выстрел игрока из оружейного мода как сигнал звука. TaCZ и подобные моды проигрывают выстрел на клиенте по своему
 * пакету, поэтому серверное PlayLevelSoundEvent не срабатывает, и SoundSensor выстрел не слышит. Зато пуля это серверная
 * сущность (у TaCZ наследник Projectile) с владельцем-игроком: по её появлению в мире создаётся сигнал в точке игрока.
 * Автоматический огонь и дробь сливаются в один сигнал (SignalMap объединяет близкие сигналы одного типа).
 * Работает без зависимости от TaCZ: берётся только пространство имён типа сущности (gunshotNamespaces).
 */
@Mod.EventBusSubscriber(modid = MachineAwareness.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GunshotSensor {
    private GunshotSensor() {
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        long t0 = Perf.start();
        try {
            onJoin0(event);
        } finally {
            Perf.end("сенсор: выстрелы", t0);
        }
    }

    private static void onJoin0(EntityJoinLevelEvent event) {
        if (!MAConfig.GUNSHOT_ENABLED.get() || !MAConfig.SOUND_AWARENESS_ENABLED.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof Projectile bullet)) return;
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(bullet.getType());
        if (key == null || !MAConfig.GUNSHOT_NAMESPACES.get().contains(key.getNamespace())) return;
        if (!(bullet.getOwner() instanceof Player shooter) || !WorldChecks.senses(shooter)) return;
        if (!WorldChecks.isGroundZero(level)) return;

        double range = Math.min(MAConfig.MAX_SOUND_RANGE.get(), MAConfig.BASE_SOUND_RANGE.get() * MAConfig.GUNSHOT_LOUDNESS.get());
        SwarmManager.get(level).signals().emit(SignalMap.Type.SOUND,
            shooter.getX(), shooter.getY(), shooter.getZ(), range, 1.0D,
            level.getGameTime(), MAConfig.SIGNAL_MEMORY_TICKS.get());
    }
}
