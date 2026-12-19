import dev.machineawareness.core.Role;
import dev.machineawareness.core.SignalMap;
import dev.machineawareness.core.Swarm;
import dev.machineawareness.core.Tactics;
import dev.machineawareness.core.UnitClass;
import dev.machineawareness.world.StreetGraph;

import java.util.Random;
import java.util.UUID;

/** Запуск: см. selftest/run.sh. Проверяет только логику без Minecraft. */
public final class SelfTest {
    private static int checks;

    public static void main(String[] args) {
        signalMap();
        streetGraph();
        cordon();
        swarmFormation();
        swarmStuck();
        claims();
        unitClasses();
        tactics();
        pings();
        vanguardSweep();
        waitAndProgress();
        ignoreAndLeg();
        pruneAndBlocks();
        System.out.println("OK: " + checks + " проверок пройдено");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError("ПРОВАЛ: " + message);
    }

    private static void signalMap() {
        SignalMap map = new SignalMap();

        // Слияние: близкие однотипные сигналы дают одну запись и продлевают жизнь.
        SignalMap.Entry a = map.emit(SignalMap.Type.SOUND, 0, 64, 0, 40, 0.5, 100, 240);
        SignalMap.Entry b = map.emit(SignalMap.Type.SOUND, 3, 64, 3, 40, 0.8, 150, 240);
        check(a == b, "близкие звуки сливаются в одну запись");
        check(map.size() == 1, "после слияния одна запись");
        check(b.strength == 0.8, "сила берётся максимальная");
        check(b.expires == 390, "время жизни продлевается");

        // Разные типы не сливаются.
        map.emit(SignalMap.Type.LIGHT, 1, 64, 1, 40, 0.5, 150, 240);
        check(map.size() == 2, "свет и звук раздельны");

        // Выбор: ближний и сильный выигрывает у дальнего слабого.
        SignalMap m2 = new SignalMap();
        m2.emit(SignalMap.Type.SOUND, 10, 64, 0, 40, 0.5, 0, 240);
        SignalMap.Entry near = m2.emit(SignalMap.Type.LIGHT, 5, 64, 0, 40, 0.9, 0, 240);
        check(m2.strongest(0, 0, 96, 10, null) == near, "выбирается самый заметный сигнал");

        // Слух слушателя ограничивает дальность.
        check(m2.strongest(0, 0, 3, 10, null) == null, "за пределом слуха сигнал не слышен");
        // Радиус самого сигнала тоже.
        check(m2.strongest(100, 0, 500, 10, null) == null, "за пределом радиуса сигнала он не заметен");

        // Фильтр.
        check(m2.strongest(0, 0, 96, 10, e -> e.type == SignalMap.Type.SOUND).type == SignalMap.Type.SOUND,
            "фильтр по типу работает");

        // Истечение и consume.
        check(m2.strongest(0, 0, 96, 240, null) == null, "истёкший сигнал игнорируется");
        m2.prune(240);
        check(m2.size() == 0, "prune удаляет истёкшие");
        SignalMap m3 = new SignalMap();
        SignalMap.Entry e = m3.emit(SignalMap.Type.SIGHT, 0, 0, 0, 20, 1.0, 0, 100);
        m3.consume(e.id);
        check(m3.size() == 0, "consume удаляет запись");

        // Ёмкость ограничена, слабые вытесняются, сильные остаются.
        SignalMap m4 = new SignalMap();
        SignalMap.Entry strong = m4.emit(SignalMap.Type.SOUND, 0, 0, 0, 50, 1.0, 0, 1000);
        for (int i = 1; i <= 400; i++) {
            m4.emit(SignalMap.Type.SOUND, i * 20.0, 0, 0, 50, 0.1, 0, 1000);
        }
        check(m4.size() <= 128, "ёмкость не превышена: " + m4.size());
        check(m4.strongest(0, 0, 50, 1, null) == strong, "сильный сигнал не вытеснен слабыми");
    }

    private static StreetGraph.Lines lines(int kMin, int kMax, int period, int offset, int avenueEvery) {
        int n = kMax - kMin + 1;
        int[] pos = new int[n];
        int[] half = new int[n];
        boolean[] avenue = new boolean[n];
        for (int k = kMin; k <= kMax; k++) {
            pos[k - kMin] = offset + k * period;
            half[k - kMin] = 5;
            avenue[k - kMin] = Math.floorMod(k, avenueEvery) == 0;
        }
        return new StreetGraph.Lines(kMin, pos, half, avenue);
    }

    private static void streetGraph() {
        StreetGraph.Lines ax = lines(-8, 8, 48, 0, 4);
        StreetGraph.Lines az = lines(-8, 8, 48, 0, 4);
        StreetGraph g = new StreetGraph(ax, az, 0, 0, 200);

        check(g.nodeCount() > 20, "в районе есть узлы: " + g.nodeCount());
        long n0 = g.nearestNode(3, -2);
        check(n0 >= 0, "ближайший узел найден");
        check(g.nodeX(n0) == 0 && g.nodeZ(n0) == 0, "ближайший узел к (3,-2) это перекрёсток (0,0)");
        check(g.isAvenueNode(n0), "перекрёсток k=0 лежит на авеню");

        // Соседство симметрично, узлы вне радиуса не попадают в граф.
        long[] nb = new long[4];
        long[] back = new long[4];
        int edges = 0;
        for (int i = 0; i < ax.size(); i++) {
            for (int j = 0; j < az.size(); j++) {
                long node = StreetGraph.pack(i, j);
                if (!g.contains(node)) continue;
                int c = g.neighbors(node, nb);
                for (int k = 0; k < c; k++) {
                    check(g.contains(nb[k]), "сосед существует");
                    int cb = g.neighbors(nb[k], back);
                    boolean found = false;
                    for (int m = 0; m < cb; m++) if (back[m] == node) found = true;
                    check(found, "соседство симметрично");
                    edges++;
                }
            }
        }
        check(edges > 0, "рёбра есть");
        check(!g.contains(StreetGraph.pack(0, 0)), "угловой узел (-8,-8)*48 вне радиуса");

        // Случайный обход: не выходит за граф и не разворачивается, когда есть куда идти.
        Random random = new Random(42);
        long cur = n0;
        long prev = -1L;
        int reversals = 0;
        int forced = 0;
        for (int step = 0; step < 20000; step++) {
            long next = g.nextPatrolNode(cur, prev, random::nextInt, n -> true);
            check(next >= 0, "обход не застревает");
            check(g.contains(next), "обход остаётся в графе");
            if (next == prev) {
                reversals++;
                int c = g.neighbors(cur, nb);
                if (c == 1) forced++;
            }
            prev = cur;
            cur = next;
        }
        check(reversals == forced, "разворот допускается только в тупике: " + reversals + " vs " + forced);

        // Авеню посещаются чаще боковых улиц.
        Random r2 = new Random(7);
        int onAvenue = 0;
        int total = 0;
        cur = n0;
        prev = -1L;
        for (int step = 0; step < 20000; step++) {
            long next = g.nextPatrolNode(cur, prev, r2::nextInt, n -> true);
            prev = cur;
            cur = next;
            total++;
            if (g.isAvenueNode(cur)) onAvenue++;
        }
        double share = onAvenue / (double) total;
        check(share > 0.40, "авеню предпочтительнее, доля=" + share);

        // Фильтр allowed: запрещённый узел никогда не выбирается.
        long banned = StreetGraph.pack(StreetGraph.unpackI(n0) + 1, StreetGraph.unpackJ(n0));
        Random r3 = new Random(1);
        for (int step = 0; step < 2000; step++) {
            long next = g.nextPatrolNode(n0, -1L, r3::nextInt, n -> n != banned);
            check(next != banned, "запрещённый узел не выбирается");
        }

        // Полная изоляция узла даёт -1.
        check(g.nextPatrolNode(n0, -1L, r3::nextInt, n -> false) == -1L, "если идти некуда, возвращается -1");

        // Пустой район.
        StreetGraph empty = new StreetGraph(ax, az, 5000, 5000, 10);
        check(empty.nodeCount() == 0 && empty.nearestNode(0, 0) == -1L, "пустой район не ломается");
    }

    private static void cordon() {
        StreetGraph g = new StreetGraph(lines(-8, 8, 48, 0, 4), lines(-8, 8, 48, 0, 4), 0, 0, 200);
        long center = g.nearestNode(0, 0);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int salt = 0; salt < 5; salt++) seen.add(g.cordonNode(center, salt, n -> true));
        check(seen.size() == 5, "5 роёв получают 5 разных узлов перехвата: " + seen.size());
        check(g.cordonNode(center, -7, n -> true) >= 0, "отрицательный salt не ломает выбор");
        long banned = g.cordonNode(center, 1, n -> true);
        for (int salt = 0; salt < 20; salt++) {
            check(g.cordonNode(center, salt, n -> n != banned) != banned, "запрещённый узел перехвата не выбирается");
        }
        check(g.cordonNode(center, 3, n -> false) == -1L, "если некуда, возвращается -1");
    }

    private static UUID uuid(int n) {
        return new UUID(0L, n);
    }

    private static void swarmFormation() {
        Swarm s = new Swarm();
        s.addMember(uuid(1), Role.GUARD);
        s.addMember(uuid(2), Role.COMMAND);
        s.addMember(uuid(3), Role.VANGUARD);
        s.addMember(uuid(4), Role.REAR);
        s.addMember(uuid(5), Role.GUARD);
        s.addMember(uuid(6), Role.GUARD);
        s.electLeader();
        check(s.leader.equals(uuid(2)), "командир ведёт, даже если его UUID не минимальный");

        // Командир погиб: лидером становится охрана с меньшим UUID, а не скаут и не тыл.
        s.removeMember(uuid(2));
        s.electLeader();
        check(s.leader.equals(uuid(1)), "без командира ведёт охрана с меньшим UUID");

        // Строй при курсе по +X: вперёд это +X, вбок это +Z.
        s.setHeading(10, 0);
        double[] scout = s.slotOffset(uuid(3));
        check(scout[0] > 10, "авангард впереди лидера: " + scout[0]);
        double[] g5 = s.slotOffset(uuid(5));
        double[] g6 = s.slotOffset(uuid(6));
        check(g5[0] < 0 && g6[0] < 0, "охрана позади лидера");
        check(g5[1] * g6[1] < 0, "охрана парой на разных флангах");
        double[] rear = s.slotOffset(uuid(4));
        check(rear[0] < Math.min(g5[0], g6[0]), "тыл дальше охраны");
        check(s.slotOffset(uuid(1))[0] == 0 && s.slotOffset(uuid(1))[1] == 0, "лидер в нуле строя");

        double[] world = s.slotWorld(uuid(3), 100, 200);
        check(world[0] > 110 && Math.abs(world[1] - 200) < 4.1, "скаут при курсе +X: x больше, z почти прежний");

        // Колонна поворачивает вместе с курсом: при курсе по +Z "вперёд" это +Z.
        s.setHeading(0, 10);
        double[] turned = s.slotWorld(uuid(3), 100, 200);
        check(turned[1] > 210 && Math.abs(turned[0] - 100) < 4.1, "при курсе +Z скаут впереди по Z");

        // Короткий вектор курс не меняет (лидер стоит на месте).
        s.setHeading(0.5, 0.5);
        double[] same = s.slotWorld(uuid(3), 100, 200);
        check(same[0] == turned[0] && same[1] == turned[1], "малое смещение не сбивает курс");
    }

    private static void swarmStuck() {
        Swarm s = new Swarm();
        s.addMember(uuid(1), Role.GUARD);
        s.electLeader();

        // Патруль: узел назначения блокируется, последний достигнутый нет.
        s.node = 11L;
        s.targetNode = 22L;
        s.hasDest = true;
        s.reportStuck(100);
        s.reportStuck(100);
        check(!s.isBlocked(22L, 100), "после двух сообщений завала ещё нет");
        s.reportStuck(100);
        check(s.isBlocked(22L, 101), "после трёх блокируется узел назначения");
        check(!s.isBlocked(11L, 101), "достигнутый узел не блокируется");
        check(s.targetNode == -1L && !s.hasDest, "цель сброшена");
        check(s.node == 11L, "последний достигнутый узел сохранён");
        check(!s.isBlocked(22L, 6200), "блокировка истекает");

        // Расследование: застревание прерывает его и не блокирует патрульные узлы.
        Swarm t = new Swarm();
        t.addMember(uuid(1), Role.GUARD);
        t.node = 5L;
        t.targetNode = -1L;
        t.state = Swarm.State.INVESTIGATE;
        t.reportStuck(50);
        t.reportStuck(50);
        t.reportStuck(50);
        check(t.abortInvestigation, "застревание при расследовании прерывает его");
        check(t.blockedCount() == 0, "патрульные узлы при этом не блокируются");

        // Игнор сигнала.
        t.ignore(77L, 500);
        check(t.isIgnored(77L, 400) && !t.isIgnored(77L, 500), "игнор сигнала истекает вовремя");
    }

    private static void claims() {
        SignalMap map = new SignalMap();
        SignalMap.Entry alert = map.emit(SignalMap.Type.ALERT, 10, 64, 10, 120, 1.0, 0, 400);
        check(alert.type == SignalMap.Type.ALERT, "тип ALERT поддерживается");
        // Рой, который не идёт к занятому сигналу: фильтр по заявкам.
        alert.claims = 3;
        check(map.strongest(0, 0, 96, 1, e -> e.claims < 3) == null, "занятый сигнал отфильтрован");
        alert.claims = 1;
        check(map.strongest(0, 0, 96, 1, e -> e.claims < 3) == alert, "свободный сигнал доступен");
        // Тревога заметнее обычного звука на том же расстоянии.
        SignalMap.Entry sound = map.emit(SignalMap.Type.SOUND, 12, 64, 12, 120, 0.5, 0, 400);
        check(map.strongest(0, 0, 96, 1, null) == alert, "тревога сильнее звука");
        check(sound != alert, "звук и тревога не сливаются");
    }

    private static void unitClasses() {
        check(UnitClass.of("commander") == UnitClass.GROUND_PATROL, "commander патрулирует");
        check(UnitClass.of("raidscout") == UnitClass.OTHER, "raidscout рейдовый скриптованный моб: логики нет");
        check(UnitClass.of("mortarer") == UnitClass.ARTILLERY, "mortarer артиллерия");
        check(UnitClass.of("ciws") == UnitClass.STATIC_AA, "ciws статичная зенитка");
        check(UnitClass.of("scout") == UnitClass.AIR_RECON && UnitClass.of("scout").isAir(), "scout воздушный дрон-разведчик");
        check(UnitClass.of("hunter") == UnitClass.AIR_STRIKE && UnitClass.of("hunter").isAir(), "hunter воздух");
        check(UnitClass.of("reaper") == UnitClass.OTHER, "reaper не трогаем");
        for (String h : new String[]{"eradicator_hull", "decimator_hull", "prototype_hull"}) {
            check(UnitClass.of(h) == UnitClass.HEAVY, h + " тяжёлый");
        }
        check(UnitClass.of("decimator_ifv_turret") == UnitClass.TURRET, "турель не получает логики");
        check(UnitClass.of("nonsense") == UnitClass.OTHER, "неизвестное имя OTHER");
        check(UnitClass.isSpotter("scout") && UnitClass.isSpotter("commander") && !UnitClass.isSpotter("raidscout"), "разведчики: scout и commander");
        check(!UnitClass.isSpotter("rifler") && !UnitClass.isSpotter("hunter"), "не разведчики");
    }

    private static void tactics() {
        Random r = new Random(7);
        for (int i = 0; i < 5000; i++) {
            double[] f = Tactics.fuzz(100, -50, 16, r);
            double d = Math.hypot(f[0] - 100, f[1] + 50);
            check(d <= 16.0001, "погрешность пинга не больше радиуса");
        }
        // Пинг не совпадает с игроком в большинстве случаев: рой не знает точных координат.
        int exact = 0;
        for (int i = 0; i < 1000; i++) {
            double[] f = Tactics.fuzz(0, 0, 16, r);
            if (Math.hypot(f[0], f[1]) < 0.5) exact++;
        }
        check(exact < 20, "пинг почти никогда не точен");

        double[] s = Tactics.standoff(100, 0, 0, 0, 40);
        check(Math.abs(s[0] - 40) < 1e-9 && Math.abs(s[1]) < 1e-9, "рубеж на линии к тяжёлой машине");
        double[] s2 = Tactics.standoff(0, 0, 0, 0, 40);
        check(Math.hypot(s2[0], s2[1]) == 40.0, "рубеж при совпадении точек не вырождается");
        double[] o = Tactics.orbit(10, 10, 30, 0);
        check(Math.abs(o[0] - 40) < 1e-9 && Math.abs(o[1] - 10) < 1e-9, "облёт по окружности");

        check(Tactics.spotRange(56, true, false) == 28.0, "присевший игрок заметен вдвое хуже");
        check(Tactics.spotRange(56, false, true) < 56.0, "ночью обзор короче");
        check(Tactics.inArtilleryWindow(50, 16, 96) && !Tactics.inArtilleryWindow(10, 16, 96)
            && !Tactics.inArtilleryWindow(120, 16, 96), "окно дальности миномёта");
        check(Tactics.pingStillCovers(0, 0, 16, 10, 10), "старый пинг накрывает игрока рядом");
        check(!Tactics.pingStillCovers(0, 0, 16, 60, 0), "ушедший игрок требует нового пинга");
    }

    private static void pings() {
        SignalMap map = new SignalMap();
        SignalMap.Entry p = map.emit(SignalMap.Type.PING, 50, 64, 50, 100, 0.8, 0, 400);
        p.error = 16;
        check(p.type == SignalMap.Type.PING && p.error == 16, "тип PING и погрешность");
        check(map.isLive(p, 100), "пинг жив");
        map.refresh(p, 300, 400);
        check(p.expires == 700, "refresh продлевает жизнь");
        check(map.hasNear(SignalMap.Type.PING, 55, 55, 10, 100), "hasNear находит пинг рядом");
        check(!map.hasNear(SignalMap.Type.ALERT, 55, 55, 10, 100), "hasNear различает типы");
        check(!map.hasNear(SignalMap.Type.PING, 55, 55, 10, 800), "истёкший пинг не считается");
        map.consume(p.id);
        check(!map.isLive(p, 100), "съеденный пинг не жив");
        check(map.snapshot().isEmpty(), "снимок пуст после consume");
        // Целеуказание миномёта: ALERT рядом с целью подтверждает, далёкий нет.
        map.emit(SignalMap.Type.ALERT, 0, 64, 0, 120, 1.0, 0, 400);
        check(map.hasNear(SignalMap.Type.ALERT, 20, 20, 30, 10), "ALERT рядом подтверждает цель");
        check(!map.hasNear(SignalMap.Type.ALERT, 80, 80, 30, 10), "далёкая цель не подтверждена");
    }

    private static void vanguardSweep() {
        Swarm s = new Swarm();
        UUID cmd = new UUID(0, 1);
        UUID scout = new UUID(0, 2);
        UUID rifle = new UUID(0, 3);
        s.addMember(cmd, Role.COMMAND);
        s.addMember(scout, Role.VANGUARD);
        s.addMember(rifle, Role.GUARD);
        s.electLeader();
        s.setHeading(1, 0);
        s.hasDest = true;
        double minAhead = 1e9;
        double maxAhead = -1e9;
        for (long t = 0; t < 2000; t += 5) {
            double[] w = s.slotWorld(scout, 0, 0, t);
            minAhead = Math.min(minAhead, w[0]);
            maxAhead = Math.max(maxAhead, w[0]);
            check(w[0] > 6.0, "авангард всегда впереди лидера");
        }
        check(maxAhead - minAhead > 4.0, "авангард ходит дозором, а не стоит на месте");
        s.hasDest = false;
        double[] c1 = s.slotWorld(scout, 0, 0, 0);
        double[] c2 = s.slotWorld(scout, 0, 0, 500);
        check(c1[0] == c2[0] && c1[1] == c2[1], "без цели (пауза на узле) авангард стоит на месте");
        double[] g1 = s.slotWorld(rifle, 0, 0, 0);
        double[] g2 = s.slotWorld(rifle, 0, 0, 999);
        check(g1[0] == g2[0] && g1[1] == g2[1], "охрана держит постоянное место");
    }

    private static void waitAndProgress() {
        Swarm s = new Swarm();
        // Ожидание отставших ограничено: через 200 тиков отряд перестаёт ждать.
        check(!s.waitExpired(true, 100, 200), "ожидание началось");
        check(!s.waitExpired(true, 250, 200), "ещё не истекло (150 тиков)");
        check(s.waitExpired(true, 300, 200), "ожидание истекло через 200 тиков");
        check(!s.waitExpired(true, 310, 200), "после сброса отсчёт идёт заново");
        check(!s.waitExpired(false, 320, 200) && s.waitSince == 0L, "не ждёт: счётчик сброшен");

        // Контроль продвижения: стоит на месте 240 тиков: сигнал сбоя; движется: нет.
        Swarm p = new Swarm();
        check(!p.noProgress(0, 0, 0, 240, 3.0), "первая отметка");
        check(!p.noProgress(0.5, 0, 100, 240, 3.0), "рано судить");
        check(p.noProgress(0.5, 0, 240, 240, 3.0), "не сдвинулся за окно: сбой");
        check(!p.noProgress(0.5, 0, 300, 240, 3.0), "после сбоя окно начинается заново");
        Swarm q = new Swarm();
        q.noProgress(0, 0, 0, 240, 3.0);
        check(!q.noProgress(10, 0, 200, 240, 3.0), "сдвинулся: нет сбоя");
        check(!q.noProgress(10, 0, 400, 240, 3.0), "отметка обновилась при движении");
        q.resetProgress();
        check(!q.noProgress(10, 0, 1000, 240, 3.0), "после reset новая отметка");
    }

    private static void ignoreAndLeg() {
        Swarm s = new Swarm();
        s.ignore(5L, 1200, 100);
        check(s.isIgnored(5L, 200, 100), "игнор действует, пока сигнал не обновлялся");
        check(s.isIgnored(5L, 200, 150), "повтор раньше чем через 100 тиков игнор не снимает");
        check(!s.isIgnored(5L, 300, 250), "свежий повтор сигнала снимает игнор");
        check(!s.isIgnored(5L, 400, 250), "и игнор остаётся снятым");

        SignalMap map = new SignalMap();
        SignalMap.Entry e = map.emit(SignalMap.Type.SOUND, 0, 0, 0, 40, 0.5, 100, 240);
        check(e.lastEmit == 100, "время излучения записано");
        map.emit(SignalMap.Type.SOUND, 2, 0, 2, 40, 0.5, 300, 240);
        check(e.lastEmit == 300, "слияние обновляет время излучения");

        Swarm l = new Swarm();
        l.destX = 100; l.destY = 64; l.destZ = 100;
        check(l.moveX() == 100 && l.moveZ() == 100, "без этапа цель конечная");
        l.hasLeg = true; l.legX = 30; l.legY = 64; l.legZ = 5;
        check(l.moveX() == 30 && l.moveZ() == 5, "с этапом идём к этапу");
        l.clearLeg();
        check(l.moveX() == 100 && !l.hasLeg && l.legNode == -1L, "clearLeg возвращает конечную цель");
    }

    private static void pruneAndBlocks() {
        Swarm s = new Swarm();
        s.block(7L, 500);
        s.block(8L, 5000);
        s.ignore(1L, 400, 0);
        s.ignore(2L, 9000, 0);
        check(s.blockedCount() == 2, "два закрытых узла");
        s.prune(1000);
        check(s.blockedCount() == 1, "просроченный узел вычищен");
        check(!s.isIgnored(1L, 1000), "просроченный игнор вычищен");
        check(s.isIgnored(2L, 1000), "живой игнор остался");
        s.clearBlocked();
        check(s.blockedCount() == 0, "clearBlocked снимает все блокировки");
        check(!s.isBlocked(8L, 1000), "узел снова доступен");
    }
}
