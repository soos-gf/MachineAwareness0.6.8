package dev.machineawareness;

import com.mojang.brigadier.context.CommandContext;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.SwarmManager;
import dev.machineawareness.world.GroundZeroCompat;
import dev.machineawareness.world.RobotSpawner;
import dev.machineawareness.world.StreetGraph;
import net.minecraft.server.level.ServerPlayer;
import dev.machineawareness.world.TripodTracker;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** /machineawareness status | graph: диагностика состояния без отладчика. */
@Mod.EventBusSubscriber(modid = MachineAwareness.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MACommands {
    private MACommands() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("machineawareness")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("status").executes(MACommands::status))
            .then(Commands.literal("graph").executes(MACommands::graph))
            .then(Commands.literal("swarms").executes(MACommands::swarms))
            .then(Commands.literal("signals").executes(MACommands::signals))
            .then(Commands.literal("spawn").executes(MACommands::spawn)
                .then(Commands.literal("air").executes(MACommands::spawnAir)))
            .then(Commands.literal("probe").executes(MACommands::probe))
            .then(Commands.literal("perf").executes(c -> perf(c, false))
                .then(Commands.literal("reset").executes(c -> perf(c, true))))
            .then(Commands.literal("test")
                .then(Commands.literal("sound").executes(c -> test(c, SignalMap.Type.SOUND)))
                .then(Commands.literal("light").executes(c -> test(c, SignalMap.Type.LIGHT)))
                .then(Commands.literal("sight").executes(c -> test(c, SignalMap.Type.SIGHT)))
                .then(Commands.literal("alert").executes(c -> test(c, SignalMap.Type.ALERT)))
                .then(Commands.literal("ping").executes(c -> test(c, SignalMap.Type.PING)))));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level)) {
            send(source, "Это измерение не построено генератором Ground Zero: мод не активен.");
            return 0;
        }
        SwarmManager manager = SwarmManager.get(level);
        send(source, "Роёв: " + manager.swarmCount() + ", мехов в роях: " + manager.memberCount());
        send(source, "Сигналов в памяти: " + manager.signals().size());
        send(source, "Триподов на уровне: " + TripodTracker.count(level));
        return 1;
    }

    private static int graph(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level)) {
            send(source, "Это измерение не построено генератором Ground Zero.");
            return 0;
        }
        int x = (int) Math.floor(source.getPosition().x);
        int z = (int) Math.floor(source.getPosition().z);
        GroundZeroCompat.DistrictInfo d = GroundZeroCompat.districtAt(level, x, z);
        if (d == null) {
            send(source, "Здесь нет района Ground Zero (или API не удалось прочитать, см. лог).");
            return 0;
        }
        StreetGraph graph = SwarmManager.get(level).graphFor(d);
        send(source, "Район " + d.rx() + "," + d.rz() + " (" + d.kind() + "), центр " + d.cx() + "," + d.cz()
            + ", радиус " + (int) d.radius());
        send(source, "Узлов графа улиц: " + graph.nodeCount());
        return 1;
    }

    private static int swarms(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level)) {
            send(source, "Это измерение не построено генератором Ground Zero.");
            return 0;
        }
        var lines = SwarmManager.get(level).describe(level, 12);
        if (lines.isEmpty()) send(source, "Роёв пока нет.");
        for (String line : lines) send(source, line);
        return 1;
    }

    private static int signals(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level)) {
            send(source, "Это измерение не построено генератором Ground Zero.");
            return 0;
        }
        var list = SwarmManager.get(level).signals().snapshot();
        long now = level.getGameTime();
        if (list.isEmpty()) send(source, "Сигналов нет.");
        int shown = 0;
        for (var e : list) {
            if (shown++ >= 15) break;
            send(source, e.type + " (" + (int) e.x + "," + (int) e.z + ") сила=" + String.format("%.2f", e.strength)
                + " погрешность=" + (int) e.error + " заявок=" + e.claims + " осталось=" + Math.max(0L, e.expires - now) + "т");
        }
        return 1;
    }

    /** Нагрузка мода и перепись сущностей: помогает понять, мод это или чужие процедуры/взрывы. */
    private static int perf(CommandContext<CommandSourceStack> ctx, boolean reset) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (reset) {
            dev.machineawareness.core.Perf.reset();
            send(source, "Счётчики сброшены. Поиграй минуту и выполни /machineawareness perf.");
            return 1;
        }
        for (String line : dev.machineawareness.core.Perf.report()) send(source, line);
        int total = 0, projectiles = 0, living = 0;
        java.util.EnumMap<dev.machineawareness.core.UnitClass, Integer> byClass = new java.util.EnumMap<>(dev.machineawareness.core.UnitClass.class);
        for (var e : level.getAllEntities()) {
            total++;
            if (e instanceof net.minecraft.world.entity.projectile.Projectile) projectiles++;
            if (e instanceof net.minecraft.world.entity.LivingEntity) living++;
            if (e instanceof net.minecraft.world.entity.Mob m && WorldChecks.isWarium(m)) byClass.merge(WorldChecks.classOf(m), 1, Integer::sum);
        }
        var mgr = SwarmManager.get(level);
        send(source, "Сущностей: " + total + " (живых " + living + ", снарядов " + projectiles + "). Роёв " + mgr.swarmCount()
            + ", мехов в роях " + mgr.memberCount() + ", сигналов " + mgr.signals().size() + ".");
        send(source, "Warium по классам: " + byClass);
        return 1;
    }

    private static int spawnAir(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level) || !(source.getEntity() instanceof ServerPlayer player)) {
            send(source, "Нужен игрок в измерении Ground Zero.");
            return 0;
        }
        int n = RobotSpawner.attemptAir(level, player);
        send(source, "Воздушных машин создано: " + n + " (scout и hunter в 30 блоках, на высоте дозора).");
        return n > 0 ? 1 : 0;
    }

    /** Диагностика ближайшего меха Warium (до 14 блоков): цели, навигация, рой. Вывод присылать Аудитору при сбоях. */
    private static int probe(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        var pos = source.getPosition();
        net.minecraft.world.entity.Mob best = null;
        double bestD = 14.0D * 14.0D;
        var box = new net.minecraft.world.phys.AABB(pos.x - 14, pos.y - 14, pos.z - 14, pos.x + 14, pos.y + 14, pos.z + 14);
        for (var m : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box)) {
            if (!WorldChecks.isWarium(m)) continue;
            double d = m.distanceToSqr(pos.x, pos.y, pos.z);
            if (d < bestD) {
                bestD = d;
                best = m;
            }
        }
        if (best == null) {
            send(source, "Рядом (14 блоков) нет мехов Warium.");
            return 0;
        }
        var m = best;
        var sw = SwarmManager.get(level).swarmOf(m);
        send(source, WorldChecks.pathOf(m) + " класс=" + WorldChecks.classOf(m) + " (" + (int) m.getX() + "," + (int) m.getY() + "," + (int) m.getZ() + ")"
            + " земля=" + m.onGround() + " безгравит=" + m.isNoGravity() + " небо=" + level.canSeeSky(m.blockPosition()));
        send(source, "цель=" + (m.getTarget() == null ? "нет" : m.getTarget().getType().toShortString())
            + " nav=" + m.getNavigation().getClass().getSimpleName() + " готов=" + m.getNavigation().isDone()
            + " move=" + m.getMoveControl().getClass().getSimpleName());
        send(source, sw == null ? "в рое: нет" : "рой " + sw.id.toString().substring(0, 4) + " " + sw.state + " роль=" + sw.role(m.getUUID())
            + (m.getUUID().equals(sw.leader) ? " ЛИДЕР" : "") + " | " + sw.note);
        var goals = new java.util.ArrayList<>(m.goalSelector.getAvailableGoals());
        goals.sort(java.util.Comparator.comparingInt(w -> w.getPriority()));
        for (var w : goals) {
            send(source, "  цель p=" + w.getPriority() + " " + w.getGoal().getClass().getSimpleName() + (w.isRunning() ? " [РАБОТАЕТ]" : ""));
        }
        return 1;
    }

    /** Принудительный спавн патруля рядом с исполнителем (без лимитов): проверка спавна без ожидания. */
    private static int spawn(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level)) {
            send(source, "Это измерение не построено генератором Ground Zero.");
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            send(source, "Команду должен выполнять игрок.");
            return 0;
        }
        int n = RobotSpawner.attempt(level, player, true);
        send(source, n > 0 ? "Создано мехов: " + n + " (24-60 блоков от тебя, на улице)." : "Подходящей точки на улице не нашлось, попробуй ещё раз или выйди на улицу района.");
        return n > 0 ? 1 : 0;
    }

    /** Искусственный сигнал в точке исполнителя: проверка реакции роёв без игровых ситуаций. */
    private static int test(CommandContext<CommandSourceStack> ctx, SignalMap.Type type) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        if (!WorldChecks.isGroundZero(level)) {
            send(source, "Это измерение не построено генератором Ground Zero.");
            return 0;
        }
        var pos = source.getPosition();
        var entry = SwarmManager.get(level).signals().emit(type, pos.x, pos.y, pos.z, 90.0D, 1.0D, level.getGameTime(), 900L);
        if (type == SignalMap.Type.PING) entry.error = 16.0D;
        send(source, "Сигнал " + type + " создан здесь.");
        for (String line : SwarmManager.get(level).explain(level, entry, 10)) send(source, line);
        return 1;
    }

    private static void send(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }
}
