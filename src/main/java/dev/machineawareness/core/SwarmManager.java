package dev.machineawareness.core;

import dev.machineawareness.ai.TargetAwareness;
import dev.machineawareness.config.MAConfig;
import dev.machineawareness.world.GroundZeroCompat;
import dev.machineawareness.world.Standable;
import dev.machineawareness.world.StreetGraph;
import dev.machineawareness.world.TripodTracker;
import dev.machineawareness.world.WorldChecks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Координатор роёв уровня. Один на измерение.
 *
 * <p>0.5.0: (1) патруль держится улиц: узел считается достигнутым только по прибытии, завал блокирует
 * узел назначения; (2) колонна с ролями, лидер ждёт отставших; (3) коллективный разум: рой в бою
 * поднимает тревогу (ALERT), соседние рои перехватывают с разных сторон улицы, число роёв на сигнал ограничено.
 */
public final class SwarmManager {
    private static final Map<ResourceKey<Level>, SwarmManager> MANAGERS = new HashMap<>();

    private static final int PASS_INTERVAL = 10;
    private static final int ASSIGNS_PER_PASS = 16;
    private static final int THINKS_PER_PASS = 6;
    private static final long ENGAGE_HOLD = 100L;
    private static final double LAG_SLOW = 24.0D;
    private static final double LAG_WAIT = 40.0D;

    private final SignalMap signals = new SignalMap();
    private final List<Swarm> swarms = new ArrayList<>();
    private final Map<UUID, Swarm> byMember = new HashMap<>();
    private final ArrayDeque<UUID> pending = new ArrayDeque<>();
    private final Map<Long, StreetGraph> graphs = new HashMap<>();
    private int cursor;
    private final Set<UUID> posts = new HashSet<>();
    private static final long SEARCH_TICKS = 80L;
    private static final long WAIT_LIMIT = 200L;
    private static final long PROGRESS_WINDOW = 240L;
    private static final double ENGAGE_RANGE = 80.0D;
    private static final double LEG_MIN = 56.0D;
    private final Map<UUID, Long> exile = new HashMap<>();
    private final Map<UUID, UUID> exileFrom = new HashMap<>();
    private static final long PING_COOLDOWN = 400L;
    private final Map<UUID, SignalMap.Entry> pingByPlayer = new HashMap<>();
    private final Map<UUID, Long> pingCooldown = new HashMap<>();
    private final java.util.Random rnd = new java.util.Random();

    public static SwarmManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level.dimension(), k -> new SwarmManager());
    }

    public static void forget(ResourceKey<Level> dimension) {
        MANAGERS.remove(dimension);
    }

    public static void forgetAll() {
        MANAGERS.clear();
    }

    public SignalMap signals() {
        return signals;
    }

    public void enqueue(Mob mob) {
        pending.add(mob.getUUID());
    }

    public Swarm swarmOf(Mob mob) {
        return byMember.get(mob.getUUID());
    }

    /** Ближайший рой к точке в пределах radius (по XZ) или null. Для сопровождения тяжёлых и воздушного дозора. */
    public Swarm nearestSwarm(double x, double z, double radius) {
        Swarm best = null;
        double bestD = radius * radius;
        for (Swarm s : swarms) {
            double dx = s.lastX - x;
            double dz = s.lastZ - z;
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    public int swarmsNear(double x, double z, double radius) {
        int n = 0;
        double r2 = radius * radius;
        for (Swarm s : swarms) {
            if (dist2(s.lastX, s.lastZ, x, z) <= r2) n++;
        }
        return n;
    }

    /** Сколько патрульных мехов роёв ближе radius к точке (для лимитов спавна). */
    public int membersNear(double x, double z, double radius) {
        int n = 0;
        double r2 = radius * radius;
        for (Swarm s : swarms) {
            double dx = s.lastX - x;
            double dz = s.lastZ - z;
            if (dx * dx + dz * dz <= r2) n += s.members.size();
        }
        return n;
    }

    /**
     * Разведчик увидел игрока. Рою передаётся НЕ позиция игрока, а пинг: случайная точка в круге погрешности.
     * Пока старый пинг накрывает игрока, он только живёт дольше. После неудачной проверки зоны для этого игрока
     * действует пауза, чтобы отряд не бегал по кругу за одним и тем же пингом.
     */
    public void reportSighting(ServerLevel level, Player p, long now) {
        Long until = pingCooldown.get(p.getUUID());
        if (until != null) {
            if (until > now) return;
            pingCooldown.remove(p.getUUID());
        }
        long ttl = MAConfig.PING_TTL.get();
        double err = MAConfig.PING_ERROR.get();
        SignalMap.Entry old = pingByPlayer.get(p.getUUID());
        if (old != null && signals.isLive(old, now)
            && Tactics.pingStillCovers(old.x, old.z, old.error, p.getX(), p.getZ())) {
            signals.refresh(old, now, ttl);
            return;
        }
        double[] f = Tactics.fuzz(p.getX(), p.getZ(), err, rnd);
        SignalMap.Entry e = signals.emit(SignalMap.Type.PING, f[0], p.getY(), f[1], 140.0D, 0.8D, now, ttl);
        e.error = err;
        e.source = p.getUUID();
        pingByPlayer.put(p.getUUID(), e);
    }

    /** Опорная установка (mortarer): ею управляет директор артиллерии, сама она без удара по ней ничего не делает. */
    public void registerPost(Mob mob) {
        posts.add(mob.getUUID());
    }

    /** Мех покинул мир (смерть или выгрузка): при возвращении он зарегистрируется снова. */
    public void unregisterPost(UUID id) {
        posts.remove(id);
    }

    /**
     * Артиллерия как глобальная угроза: раз в секунду каждому mortarer назначается цель, если рядом с игроком есть
     * живая ALERT (подтверждённый контакт) или PING (примерная зона) и игрок в окне дальности [artilleryMin, artilleryMax].
     * Дальше цель проходит TargetAwareness.allows, так что без сигнала огня нет. Огонь ведёт собственная логика Warium.
     */
    private void directArtillery(ServerLevel level, long now) {
        if (posts.isEmpty()) return;
        List<SignalMap.Entry> cues = new ArrayList<>();
        for (SignalMap.Entry e : signals.snapshot()) {
            if ((e.type == SignalMap.Type.ALERT || e.type == SignalMap.Type.PING) && e.expires > now) cues.add(e);
        }
        double min = MAConfig.ARTILLERY_MIN.get();
        double max = MAConfig.ARTILLERY_MAX.get();
        for (Iterator<UUID> it = posts.iterator(); it.hasNext(); ) {
            UUID id = it.next();
            var ent = level.getEntity(id);
            if (ent == null) continue; // выгружен: останется в списке до возвращения
            if (!(ent instanceof Mob m) || !m.isAlive()) {
                it.remove();
                continue;
            }
            if (cues.isEmpty() || m.getTarget() != null || WorldChecks.classOf(m) != UnitClass.ARTILLERY) continue;
            Player best = null;
            double bestD = Double.MAX_VALUE;
            for (SignalMap.Entry e : cues) {
                double r = e.type == SignalMap.Type.PING ? Math.min(30.0D, e.error + 12.0D) : 30.0D;
                for (Player p : level.players()) {
                    if (!WorldChecks.senses(p)) continue;
                    if (dist2(p.getX(), p.getZ(), e.x, e.z) > r * r) continue;
                    double d = Math.sqrt(m.distanceToSqr(p));
                    if (!Tactics.inArtilleryWindow(d, min, max) || d >= bestD) continue;
                    best = p;
                    bestD = d;
                }
            }
            if (best != null) {
                m.setTarget(best);
                // Миномёт наводится медленно (до 36 с на разворот): цель живёт дольше самого сигнала.
                m.getPersistentData().putLong("ma_art_until", now + 1200L);
            }
        }
    }

    public int swarmCount() {
        return swarms.size();
    }

    public int memberCount() {
        return byMember.size();
    }

    public StreetGraph graphFor(GroundZeroCompat.DistrictInfo d) {
        return graphs.computeIfAbsent(d.key(),
            k -> new StreetGraph(d.ax(), d.az(), d.cx(), d.cz(), d.radius()));
    }

    /** Краткое описание роёв для /machineawareness swarms: состояние и причина, чтобы по выводу было видно, где затык. */
    public List<String> describe(ServerLevel level, int max) {
        List<String> lines = new ArrayList<>();
        for (Swarm s : swarms) {
            if (lines.size() >= max) break;
            double d = s.hasDest ? Math.sqrt(dist2(s.destX, s.destZ, s.lastX, s.lastZ)) : -1.0D;
            double fr = level.getEntity(s.leader) instanceof Mob lm
                ? lm.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE) : -1.0D;
            lines.add(s.id.toString().substring(0, 4) + " " + s.state + " n=" + s.members.size()
                + (s.hasLeg ? " этап" : "") + " дальн.поиска=" + (int) fr
                + " лидер(" + (int) s.lastX + "," + (int) s.lastZ + ")"
                + (s.hasDest ? " до цели " + (int) d : " без цели")
                + (s.waitForStragglers ? " ждёт" : "")
                + " бой=" + s.engaged + " завалов=" + s.blockedCount()
                + " цель-цикл=" + s.goalStarts + " сбоев-нав=" + s.navFails + " ведено=" + s.driven
                + " | " + s.note);
        }
        return lines;
    }

    // ------------------------------------------------------------------ тик

    public void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % PASS_INTERVAL != 0) return;

        signals.prune(now);
        assignPending(level, now);
        if (now % 100L == 0L) maintain(level, now);
        if (now % 20L == 0L) directArtillery(level, now);

        int total = swarms.size();
        if (total == 0) return;
        List<Swarm> snapshot = new ArrayList<>(swarms);
        int done = 0;
        for (int n = 0; n < total && done < THINKS_PER_PASS; n++) {
            Swarm s = snapshot.get((cursor + n) % total);
            if (s.nextThink > now) continue;
            think(level, s, now);
            done++;
        }
        cursor = (cursor + Math.max(1, done)) % Math.max(1, total);
    }

    /**
     * Раз в 5 секунд: чистка карт (рои живут долго), пересчёт заявок на сигналы по факту (утёкшая заявка раньше могла
     * навсегда закрыть сигнал) и слияние роёв, столкнувшихся на дороге: так отряды не трутся друг о друга и не множатся.
     */
    private void maintain(ServerLevel level, long now) {
        for (Swarm s : swarms) s.prune(now);
        pingCooldown.values().removeIf(t -> t <= now);
        pingByPlayer.values().removeIf(e -> !signals.isLive(e, now));
        exile.values().removeIf(t -> t <= now);
        exileFrom.keySet().removeIf(k -> !exile.containsKey(k));

        for (SignalMap.Entry e : signals.snapshot()) {
            int n = 0;
            for (Swarm s : swarms) if (s.focus == e) n++;
            e.claims = n;
        }

        int merges = 0;
        for (int i = 0; i < swarms.size() && merges < 2; i++) {
            Swarm a = swarms.get(i);
            if (a.state == Swarm.State.ENGAGE) continue;
            for (int j = i + 1; j < swarms.size(); j++) {
                Swarm b = swarms.get(j);
                if (b.state == Swarm.State.ENGAGE) continue;
                if (dist2(a.lastX, a.lastZ, b.lastX, b.lastZ) > 14.0D * 14.0D) continue;
                if (a.members.size() + b.members.size() > MAConfig.SWARM_MAX_MEMBERS.get()) continue;
                Swarm big = a.members.size() >= b.members.size() ? a : b;
                Swarm small = big == a ? b : a;
                for (UUID id : new ArrayList<>(small.members)) {
                    big.addMember(id, small.role(id));
                    byMember.put(id, big);
                }
                finishFocus(small, false);
                swarms.remove(small);
                merges++;
                break;
            }
        }
    }

    // ------------------------------------------------------- вступление в рой

    private void assignPending(ServerLevel level, long now) {
        int radius = MAConfig.SWARM_JOIN_RADIUS.get();
        int max = MAConfig.SWARM_MAX_MEMBERS.get();
        for (int i = 0; i < ASSIGNS_PER_PASS && !pending.isEmpty(); i++) {
            UUID id = pending.poll();
            if (byMember.containsKey(id)) continue;
            if (!(level.getEntity(id) instanceof Mob mob) || !mob.isAlive()) continue;

            // Отставших, которых отряд не дождался, берёт в свой рой они же сами: иначе они бы вернулись в тот же отряд.
            Long until = exile.get(id);
            boolean exiled = until != null && until > now;
            if (until != null && !exiled) exile.remove(id);

            Swarm best = null;
            double bestD = (double) radius * radius;
            UUID from = exiled ? exileFrom.get(id) : null;
            {
                for (Swarm s : swarms) {
                    if (s.members.size() >= max || s.id.equals(from)) continue;
                    double dx = s.lastX - mob.getX();
                    double dz = s.lastZ - mob.getZ();
                    double d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = s;
                    }
                }
            }
            if (best == null) {
                best = new Swarm();
                best.lastX = mob.getX();
                best.lastY = mob.getY();
                best.lastZ = mob.getZ();
                best.nextThink = now;
                swarms.add(best);
            }
            best.addMember(id, WorldChecks.roleOf(mob));
            byMember.put(id, best);
        }
    }

    /** Отставшие дальше LAG_WAIT не должны вечно держать отряд: они выходят из роя и образуют свой. */
    private void ejectStragglers(ServerLevel level, Swarm s, long now) {
        List<UUID> out = new ArrayList<>();
        for (UUID id : s.members) {
            if (id.equals(s.leader) || s.role(id) == Role.VANGUARD) continue;
            if (!(level.getEntity(id) instanceof Mob m)) continue;
            if (dist2(m.getX(), m.getZ(), s.lastX, s.lastZ) > LAG_WAIT * LAG_WAIT) out.add(id);
        }
        for (UUID id : out) {
            s.removeMember(id);
            byMember.remove(id);
            exile.put(id, now + 1200L);
            exileFrom.put(id, s.id);
            pending.add(id);
        }
    }

    /**
     * Дальний приказ режется на этапы по улицам: следующий перекрёсток в сторону цели. Навигация Warium не строит
     * путь дальше своей дальности поиска, поэтому прямой приказ на 100+ блоков раньше не выполнялся («через раз»).
     */
    private void updateLeg(ServerLevel level, Swarm s, long now) {
        double dd = Math.sqrt(dist2(s.destX, s.destZ, s.lastX, s.lastZ));
        if (!s.hasDest || dd <= LEG_MIN) {
            s.clearLeg();
            return;
        }
        if (s.hasLeg && dist2(s.legX, s.legZ, s.lastX, s.lastZ) > 100.0D) return; // ещё идёт к этапу

        GroundZeroCompat.DistrictInfo district = GroundZeroCompat.districtAt(level, (int) s.lastX, (int) s.lastZ);
        if (district == null) {
            s.clearLeg();
            return;
        }
        StreetGraph graph = graphFor(district);
        long cur = graph.nearestNode(s.lastX, s.lastZ);
        if (cur < 0L) {
            s.clearLeg();
            return;
        }
        double curD = dist2(graph.nodeX(cur), graph.nodeZ(cur), s.destX, s.destZ);
        long[] out = new long[4];
        int n = graph.neighbors(cur, out);
        long best = -1L;
        double bestD = curD - 16.0D;
        for (int k = 0; k < n; k++) {
            long c = out[k];
            if (s.isBlocked(c, now)) continue;
            double x = graph.nodeX(c);
            double z = graph.nodeZ(c);
            if (!level.hasChunkAt(new BlockPos((int) x, (int) s.lastY, (int) z))) continue;
            double d = dist2(x, z, s.destX, s.destZ);
            if (d < bestD) {
                bestD = d;
                best = c;
            }
        }
        if (best < 0L) {
            s.clearLeg();
            return;
        }
        BlockPos p = roadPoint(level, (int) graph.nodeX(best), (int) graph.nodeZ(best), (int) s.lastY);
        if (p == null) {
            s.block(best, now + 2400L);
            s.clearLeg();
            return;
        }
        s.hasLeg = true;
        s.legNode = best;
        s.legX = p.getX() + 0.5D;
        s.legY = p.getY();
        s.legZ = p.getZ() + 0.5D;
        s.destVersion++; // лидер перезапускает PatrolGoal на новый этап
    }

    private void driveLeader(Swarm s, Mob leader) {
        if (leader.getTarget() != null || !leader.onGround() || !leader.getNavigation().isDone()) return;
        double speed = (s.state == Swarm.State.INVESTIGATE ? 1.0D : 0.72D) * s.leaderSpeed;
        if (leader.getNavigation().moveTo(s.moveX(), s.moveY(), s.moveZ(), speed)) s.driven++;
        else s.navFails++;
    }

    /** Страховка к PatrolGoal: если мех стоит с пустой навигацией далеко от своего места в колонне, посылаем его туда. */
    private void driveFollowers(ServerLevel level, Swarm s, Mob leader) {
        int budget = 4;
        for (UUID id : s.members) {
            if (budget <= 0) break;
            if (id.equals(s.leader)) continue;
            if (!(level.getEntity(id) instanceof Mob m) || m.getTarget() != null || !m.onGround()) continue;
            if (!m.getNavigation().isDone()) continue;
            double[] w = s.slotWorld(id, leader.getX(), leader.getZ(), level.getGameTime());
            if (dist2(w[0], w[1], m.getX(), m.getZ()) < 64.0D) continue;
            BlockPos p = Standable.findRoad(level, (int) Math.floor(w[0]), leader.getBlockY(), (int) Math.floor(w[1]),
                MAConfig.ROAD_Y_TOLERANCE.get(), 3, MAConfig.ROAD_REQUIRE_SKY.get());
            if (p == null || Math.abs(p.getY() - m.getY()) > 4.5D) p = leader.blockPosition();
            m.getNavigation().moveTo(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D, 0.9D);
            budget--;
        }
    }

    // ------------------------------------------------------------- решение роя

    private void think(ServerLevel level, Swarm s, long now) {
        // 1. Чистим выбывших. Выгруженный мех тоже выбывает: при загрузке он встанет в очередь заново.
        List<UUID> gone = new ArrayList<>();
        for (UUID id : s.members) {
            if (!(level.getEntity(id) instanceof Mob m) || !m.isAlive()) gone.add(id);
        }
        for (UUID id : gone) {
            s.removeMember(id);
            byMember.remove(id);
        }
        if (s.members.isEmpty()) {
            finishFocus(s, false);
            swarms.remove(s);
            return;
        }

        s.electLeader();
        if (!(level.getEntity(s.leader) instanceof Mob leader)) {
            s.note = "лидер не загружен";
            s.nextThink = now + 20L;
            return;
        }
        s.lastX = leader.getX();
        s.lastY = leader.getY();
        s.lastZ = leader.getZ();

        // 2. Обзор отряда. В бою считается только цель ближе ENGAGE_RANGE: далёкие цели Warium (кубы 400x400,
        //    жители, голем) раньше навсегда запирали рой в режиме боя.
        int engaged = 0;
        double tx = 0.0D, ty = 0.0D, tz = 0.0D;
        double lag = 0.0D;
        for (UUID id : s.members) {
            if (!(level.getEntity(id) instanceof Mob m)) continue;
            LivingEntity target = m.getTarget();
            if (target != null && target.isAlive() && m.distanceToSqr(target) <= ENGAGE_RANGE * ENGAGE_RANGE) {
                engaged++;
                tx = target.getX();
                ty = target.getY();
                tz = target.getZ();
            }
            if (!id.equals(s.leader) && s.role(id) != Role.VANGUARD) {
                lag = Math.max(lag, Math.sqrt(dist2(m.getX(), m.getZ(), s.lastX, s.lastZ)));
            }
        }
        s.engaged = engaged;
        if (s.hasDest) s.setHeading(s.destX - s.lastX, s.destZ - s.lastZ);

        // 3. Бой: рой не ходит, а поднимает тревогу для соседей.
        if (engaged > 0) {
            if (s.state == Swarm.State.INVESTIGATE) finishFocus(s, false);
            s.state = Swarm.State.ENGAGE;
            s.lastEngaged = now;
            s.hasDest = false;
            s.clearLeg();
            s.targetNode = -1L;
            s.waitForStragglers = false;
            s.resetProgress();
            s.note = "бой: целей " + engaged + " (" + (int) tx + "," + (int) tz + ")";
            signals.emit(SignalMap.Type.ALERT, tx, ty, tz, MAConfig.SWARM_ALERT_RADIUS.get(), 1.0D, now, 400L);
            s.nextThink = now + 20L;
            return;
        }
        if (s.state == Swarm.State.ENGAGE) {
            if (now - s.lastEngaged < ENGAGE_HOLD) {
                s.note = "бой закончился, держит позицию";
                s.nextThink = now + PASS_INTERVAL;
                return;
            }
            s.state = Swarm.State.PATROL;
            s.searchUntil = now + 60L;
        }

        // 3b. Трипод рядом, а лидер в укрытии: весь отряд стоит. Выбегать под луч нельзя.
        if (MAConfig.APEX_HOLD_IN_COVER.get() && MAConfig.APEX_AVOIDANCE_ENABLED.get()
            && !level.canSeeSky(leader.blockPosition())
            && TripodTracker.nearTripod(level, s.lastX, s.lastZ, MAConfig.APEX_DANGER_RADIUS.get())) {
            s.waitForStragglers = false;
            s.resetProgress();
            s.note = "укрытие от трипода: стоит на месте";
            s.nextThink = now + 20L;
            return;
        }

        // 4. Темп колонны. Ожидание отставших ограничено: застрявшие в здании не должны замораживать отряд.
        boolean waiting = lag > LAG_WAIT;
        if (s.waitExpired(waiting, now, WAIT_LIMIT)) {
            ejectStragglers(level, s, now);
            waiting = false;
            lag = 0.0D;
            s.note = "отставшие исключены из отряда";
        }
        s.waitForStragglers = waiting;
        s.leaderSpeed = lag > LAG_SLOW ? 0.55D : 1.0D;

        updateLeg(level, s, now);

        // 4b. Контроль продвижения: лидер должен идти, а не двигается (навигация не строится или перебита).
        double ddx = s.destX - s.lastX;
        double ddz = s.destZ - s.lastZ;
        boolean moving = s.hasDest && !waiting && ddx * ddx + ddz * ddz > 256.0D;
        if (!moving) {
            s.resetProgress();
        } else if (s.noProgress(s.lastX, s.lastZ, now, PROGRESS_WINDOW, 3.0D)) {
            s.navFails++;
            if (s.hasLeg) {
                // Не дошёл до этапа: перекрёсток закрыт, следующий этап строится в обход.
                if (s.legNode >= 0L) s.block(s.legNode, now + 2400L);
                s.clearLeg();
                s.note = "этап пути закрыт, ищет обход";
                s.nextThink = now + 10L;
                return;
            }
            s.note = "нет продвижения: цель сброшена";
            if (s.state == Swarm.State.INVESTIGATE) abandonInvestigation(s, now);
            else s.failDestination(now);
            s.nextThink = now + 10L;
            return;
        } else {
            driveLeader(s, leader);
            driveFollowers(level, s, leader);
        }

        // 5. Расследование.
        if (s.state == Swarm.State.INVESTIGATE) {
            double dx = s.destX - s.lastX;
            double dz = s.destZ - s.lastZ;
            if (s.abortInvestigation) {
                s.abortInvestigation = false;
                s.note = "расследование прервано (путь закрыт)";
                abandonInvestigation(s, now);
            } else if (dx * dx + dz * dz < 144.0D) {
                // Пришли в зону: проверяем её. Огонь только если игрок реально там и виден.
                if (s.arrivedAt == 0L) s.arrivedAt = now;
                boolean isPing = s.focus != null && s.focus.type == SignalMap.Type.PING;
                // Зона вокруг самого сигнала (а не вокруг точки на улице): источник может быть вне дороги.
                double zr = s.focus == null ? 24.0D : (isPing ? s.focus.error + MAConfig.VERIFY_EXTRA_RADIUS.get() : 28.0D);
                double zx = s.focus != null ? s.focus.x : s.destX;
                double zz = s.focus != null ? s.focus.z : s.destZ;
                s.note = "проверяет зону";
                if (verifyZone(level, s, zx, zz, zr)) {
                    s.note = "игрок найден в зоне";
                    completeInvestigation(s, now, true);
                } else if (now - s.arrivedAt >= 20L && !s.closedIn && closeIn(level, s, leader, zx, zz, now)) {
                    s.note = "сходит с дороги, проверяет зону ближе";
                    s.nextThink = now + 20L;
                } else if (now - s.arrivedAt >= SEARCH_TICKS) {
                    // Зона пуста: отряд возвращается к патрулированию улиц.
                    if (isPing && s.focus.source != null) pingCooldown.put(s.focus.source, now + PING_COOLDOWN);
                    s.note = "зона пуста, возврат в патруль";
                    completeInvestigation(s, now, false);
                } else {
                    s.nextThink = now + PASS_INTERVAL;
                }
            } else if (now >= s.destUntil) {
                s.note = "время расследования вышло";
                abandonInvestigation(s, now);
            } else {
                s.note = "идёт к сигналу (" + (int) Math.sqrt(dx * dx + dz * dz) + ")";
                s.nextThink = now + 20L;
            }
            return;
        }

        if (now < s.searchUntil) {
            s.note = "осматривается";
            s.nextThink = now + PASS_INTERVAL;
            return;
        }

        SignalMap.Entry focus = signals.strongest(s.lastX, s.lastZ, Math.max(MAConfig.SWARM_LISTEN_RADIUS.get(), 140), now,
            e -> worthInvestigating(level, s, leader, e, now));
        if (focus != null) {
            startInvestigation(level, s, focus, now);
            return;
        }

        // 6. Патруль. Узел считается достигнутым только по прибытии лидера.
        double dx = s.destX - s.lastX;
        double dz = s.destZ - s.lastZ;
        boolean arrived = s.hasDest && dx * dx + dz * dz < 64.0D;
        if (arrived && s.targetNode >= 0L) {
            s.prevNode = s.node;
            s.node = s.targetNode;
            s.targetNode = -1L;
            s.clearStuck();
            // Пауза на перекрёстке: отряд осматривается, а не бежит без остановки (раньше машины казались гиперактивными).
            int lo = MAConfig.NODE_DWELL_MIN.get();
            int hi = Math.max(lo, MAConfig.NODE_DWELL_MAX.get());
            long dwell = lo + rnd.nextInt(hi - lo + 1);
            if (rnd.nextInt(100) < 15) dwell += 300L; // иногда долгая стоянка
            s.hasDest = false;
            s.clearLeg();
            s.dwellUntil = now + dwell;
            s.note = "патруль: осматривает перекрёсток (" + dwell / 20 + "с)";
            s.nextThink = now + PASS_INTERVAL;
            return;
        }
        if (!s.hasDest && now < s.dwellUntil) {
            s.note = "патруль: осматривает перекрёсток (ещё " + (s.dwellUntil - now) / 20 + "с)";
            s.nextThink = now + PASS_INTERVAL;
            return;
        }
        if (!s.hasDest || arrived) {
            planPatrol(level, s, now);
        } else if (now >= s.destUntil) {
            s.note = "патруль: время на узел вышло";
            s.failDestination(now);
            s.nextThink = now + 10L;
        } else {
            s.note = waiting ? "патруль: ждёт отставших" : "патруль: идёт к узлу (" + (int) Math.sqrt(dx * dx + dz * dz) + ")";
            s.nextThink = now + 20L;
        }
    }

    /** Игрок в зоне, виден кому-то из отряда и в пределах дальности его класса: тогда отряд берёт его целью. */
    private boolean verifyZone(ServerLevel level, Swarm s, double cx, double cz, double radius) {
        boolean confirmed = false;
        double r2 = radius * radius;
        for (Player p : level.players()) {
            if (!WorldChecks.senses(p)) continue;
            double dx = p.getX() - cx;
            double dz = p.getZ() - cz;
            if (dx * dx + dz * dz > r2) continue;
            for (UUID id : s.members) {
                if (!(level.getEntity(id) instanceof Mob m) || !m.isAlive()) continue;
                if (!TargetAwareness.inRange(m, p) || !m.hasLineOfSight(p)) continue;
                confirmed = true;
                if (MAConfig.VERIFIED_FIRE.get() && m.getTarget() == null) m.setTarget(p);
            }
        }
        return confirmed;
    }

    /**
     * С улицы зона не просматривается: один раз сходим с дороги к самому центру зоны (двор, пролом) и проверим там.
     * После проверки completeInvestigation возвращает рой на ближайший узел улицы.
     */
    private boolean closeIn(ServerLevel level, Swarm s, Mob leader, double zx, double zz, long now) {
        double y = s.focus != null ? s.focus.y : s.lastY;
        BlockPos p = Standable.find(level, (int) Math.floor(zx), (int) Math.floor(y), (int) Math.floor(zz));
        if (p == null) return false;
        double d = Math.sqrt(dist2(p.getX() + 0.5D, p.getZ() + 0.5D, s.lastX, s.lastZ));
        if (d < 8.0D || d > 60.0D) return false;
        if (Math.abs(p.getY() - s.lastY) > 5.0D) return false; // крыши и верхние этажи не проверяем; завалы ниже 5 блоков допустимы
        var path = leader.getNavigation().createPath(p, 0);
        if (path == null || !path.canReach()) return false;
        s.closedIn = true;
        s.clearLeg();
        s.destX = p.getX() + 0.5D;
        s.destY = p.getY();
        s.destZ = p.getZ() + 0.5D;
        s.destVersion++;
        s.destUntil = now + 400L;
        s.arrivedAt = 0L;
        s.resetProgress();
        return true;
    }

    private void completeInvestigation(Swarm s, long now, boolean confirmed) {
        finishFocus(s, true);
        s.state = Swarm.State.PATROL;
        s.hasDest = false;
        s.clearLeg();
        s.closedIn = false;
        s.arrivedAt = 0L;
        s.targetNode = -1L;
        s.node = -1L; // следующий патруль привяжется к ближайшему узлу улицы
        s.searchUntil = now + (confirmed ? 20L : 40L);
        s.nextThink = now + PASS_INTERVAL;
    }

    private int maxClaims(SignalMap.Entry e) {
        return MAConfig.MAX_SWARMS_PER_SIGNAL.get() + (e.type == SignalMap.Type.ALERT || e.type == SignalMap.Type.PING ? 1 : 0);
    }

    /** Свет виден только при прямой видимости; к сигналу не идут уже занятый другими, игнорируемый и лежащий в зоне трипода. */
    private boolean worthInvestigating(ServerLevel level, Swarm s, Mob leader, SignalMap.Entry e, long now) {
        if (e.claims >= maxClaims(e) || s.isIgnored(e.id, now, e.lastEmit)) return false;
        double danger = MAConfig.APEX_DANGER_RADIUS.get();
        if (MAConfig.APEX_AVOIDANCE_ENABLED.get() && TripodTracker.nearTripod(level, e.x, e.z, danger)) return false;
        if (e.type != SignalMap.Type.LIGHT) return true;
        Vec3 to = new Vec3(e.x, e.y + 1.5D, e.z);
        int checked = 0;
        for (UUID id : s.members) {
            if (checked >= 4) break;
            if (!(level.getEntity(id) instanceof Mob m)) continue;
            checked++;
            if (!WorldChecks.loadedAlong(level, m.getEyePosition(), to)) continue; // не трассируем через незагруженное
            BlockHitResult hit = level.clip(new ClipContext(m.getEyePosition(), to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, m));
            if (hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(to) < 4.0D) return true;
        }
        return false;
    }

    private void startInvestigation(ServerLevel level, Swarm s, SignalMap.Entry e, long now) {
        BlockPos p = null;

        // Тревогу и потерянный контакт рой перехватывает по улицам: у каждого роя свой узел вокруг места события.
        if (e.type == SignalMap.Type.ALERT || e.type == SignalMap.Type.SIGHT) p = cordonPoint(level, s, e, now);
        // Остальные сигналы: всегда на улицу, ближайшую к источнику (не в здание и не на крышу).
        if (p == null) p = streetApproach(level, s, e, now);
        // Вне районов Ground Zero улиц нет: тогда подойдёт любая точка рядом.
        if (p == null && GroundZeroCompat.districtAt(level, (int) e.x, (int) e.z) == null) {
            p = Standable.find(level, (int) Math.floor(e.x), (int) Math.floor(e.y), (int) Math.floor(e.z));
        }
        if (p == null) {
            s.ignore(e.id, now + 1200L, now);
            s.note = "у сигнала " + e.type + " нет доступной улицы";
            s.nextThink = now + 20L;
            return;
        }

        e.claims++;
        s.closedIn = false;
        s.arrivedAt = 0L;
        s.focus = e;
        s.state = Swarm.State.INVESTIGATE;
        s.hasDest = true;
        s.targetNode = -1L;
        s.destX = p.getX() + 0.5D;
        s.destY = p.getY();
        s.destZ = p.getZ() + 0.5D;
        s.destVersion++;
        s.clearLeg();
        s.destUntil = now + 600L;
        s.resetProgress();
        s.note = "сигнал " + e.type + ": выдвигается";
        s.nextThink = now + 20L;
    }

    /** Точка на уровне улицы у ближайшего узла графа к (x, z); null вне районов Ground Zero или без подходящей точки. Для спавна. */
    public BlockPos streetPoint(ServerLevel level, int x, int z, int hintY) {
        GroundZeroCompat.DistrictInfo district = GroundZeroCompat.districtAt(level, x, z);
        if (district == null) return null;
        StreetGraph graph = graphFor(district);
        long node = graph.nearestNode(x, z);
        if (node < 0L) return null;
        return roadPoint(level, (int) graph.nodeX(node), (int) graph.nodeZ(node), hintY);
    }

    private BlockPos streetApproach(ServerLevel level, Swarm s, SignalMap.Entry e, long now) {
        GroundZeroCompat.DistrictInfo district = GroundZeroCompat.districtAt(level, (int) e.x, (int) e.z);
        if (district == null) return null;
        StreetGraph graph = graphFor(district);
        long node = graph.nearestNode(e.x, e.z);
        if (node < 0L) return null;
        // Ближайший перекрёсток может быть закрыт или без точки на уровне улицы: пробуем и его соседей.
        long[] tries = new long[5];
        int n = 0;
        tries[n++] = node;
        long[] nb = new long[4];
        int c = graph.neighbors(node, nb);
        for (int i = 0; i < c; i++) tries[n++] = nb[i];
        for (int i = 0; i < n; i++) {
            long cand = tries[i];
            if (s.isBlocked(cand, now)) continue;
            BlockPos p = roadPoint(level, (int) graph.nodeX(cand), (int) graph.nodeZ(cand), (int) s.lastY);
            if (p != null) return p;
        }
        return null;
    }

    /**
     * Почему отряды реагируют на сигнал или нет: по строке на рой. Вызывается командой test сразу после излучения,
     * чтобы «иногда идут, иногда нет» объяснялось конкретной причиной (вне слышимости, занят, игнор, заявки заняты...).
     */
    public List<String> explain(ServerLevel level, SignalMap.Entry e, int max) {
        long now = level.getGameTime();
        List<String> lines = new ArrayList<>();
        int total = 0;
        int ok = 0;
        for (Swarm s : swarms) {
            double d = Math.sqrt(dist2(s.lastX, s.lastZ, e.x, e.z));
            if (d > 260.0D) continue;
            total++;
            String why;
            double reach = Math.min(e.radius, Math.max(MAConfig.SWARM_LISTEN_RADIUS.get(), 140));
            double danger = MAConfig.APEX_DANGER_RADIUS.get();
            if (d > reach) why = "не слышит: " + (int) d + " > " + (int) reach;
            else if (s.state == Swarm.State.ENGAGE) why = "в бою";
            else if (s.state == Swarm.State.INVESTIGATE && s.focus != e) why = "занят другим сигналом";
            else if (s.state == Swarm.State.INVESTIGATE) why = "уже идёт к нему";
            else if (now < s.searchUntil) why = "осматривается ещё " + (s.searchUntil - now) / 20 + "с";
            else if (s.isIgnored(e.id, now, e.lastEmit)) why = "игнорирует (раньше не дошёл)";
            else if (e.claims >= maxClaims(e)) why = "заявки заняты (" + e.claims + ")";
            else if (MAConfig.APEX_AVOIDANCE_ENABLED.get() && TripodTracker.nearTripod(level, e.x, e.z, danger)) why = "сигнал в зоне трипода";
            else {
                why = "РЕАГИРУЕТ в течение 1-2 с";
                ok++;
            }
            if (lines.size() < max) {
                lines.add("  рой " + s.id.toString().substring(0, 4) + " n=" + s.members.size() + " на " + (int) d + " бл.: " + why);
            }
        }
        lines.add(0, "роёв рядом: " + total + ", отреагируют: " + ok + " (лимит заявок " + maxClaims(e) + ")");
        return lines;
    }

    private BlockPos cordonPoint(ServerLevel level, Swarm s, SignalMap.Entry e, long now) {
        GroundZeroCompat.DistrictInfo district = GroundZeroCompat.districtAt(level, (int) e.x, (int) e.z);
        if (district == null) return null;
        StreetGraph graph = graphFor(district);
        long center = graph.nearestNode(e.x, e.z);
        if (center < 0L) return null;
        double danger = MAConfig.APEX_DANGER_RADIUS.get();
        boolean avoidApex = MAConfig.APEX_AVOIDANCE_ENABLED.get();
        long node = graph.cordonNode(center, s.id.hashCode(), n -> {
            if (s.isBlocked(n, now)) return false;
            double x = graph.nodeX(n);
            double z = graph.nodeZ(n);
            if (!level.hasChunkAt(new BlockPos((int) x, (int) s.lastY, (int) z))) return false;
            return !(avoidApex && TripodTracker.nearTripod(level, x, z, danger));
        });
        if (node < 0L) return null;
        return roadPoint(level, (int) graph.nodeX(node), (int) graph.nodeZ(node), (int) s.lastY);
    }

    /** Заявка на сигнал снимается; выполненный сигнал, который больше никто не расследует, удаляется. */
    private void finishFocus(Swarm s, boolean completed) {
        SignalMap.Entry e = s.focus;
        s.focus = null;
        if (e == null) return;
        e.claims = Math.max(0, e.claims - 1);
        if (completed && e.claims == 0) signals.consume(e.id);
    }

    private void abandonInvestigation(Swarm s, long now) {
        s.arrivedAt = 0L;
        s.closedIn = false;
        if (s.focus != null) s.ignore(s.focus.id, now + 1200L, now);
        finishFocus(s, false);
        s.state = Swarm.State.PATROL;
        s.hasDest = false;
        s.clearLeg();
        s.searchUntil = now + 60L;
        s.nextThink = now + PASS_INTERVAL;
    }

    // ------------------------------------------------------------ патруль по улицам

    private long pickPatrolNode(ServerLevel level, StreetGraph graph, Swarm s, long now, boolean reserve) {
        double danger = MAConfig.APEX_DANGER_RADIUS.get();
        boolean avoidApex = MAConfig.APEX_AVOIDANCE_ENABLED.get();
        return graph.nextPatrolNode(s.node, s.prevNode, bound -> level.getRandom().nextInt(bound), n -> {
            if (s.isBlocked(n, now)) return false;
            if (reserve && reservedByOther(graph, s, n)) return false;
            double x = graph.nodeX(n);
            double z = graph.nodeZ(n);
            if (!level.hasChunkAt(new BlockPos((int) x, (int) s.lastY, (int) z))) return false;
            return !(avoidApex && TripodTracker.nearTripod(level, x, z, danger));
        });
    }

    /** Узел уже занят другим роем (он стоит на нём или идёт к нему): два отряда не толкаются на одном перекрёстке. */
    private boolean reservedByOther(StreetGraph graph, Swarm me, long node) {
        for (Swarm o : swarms) {
            if (o == me || o.graphRef != graph) continue;
            if (o.targetNode == node || o.node == node) return true;
        }
        return false;
    }

    private void planPatrol(ServerLevel level, Swarm s, long now) {
        GroundZeroCompat.DistrictInfo district = GroundZeroCompat.districtAt(level, (int) s.lastX, (int) s.lastZ);
        if (district == null) {
            // Вне города патруля нет: рой стоит и проверяет снова позже.
            s.note = "патруль: вне района Ground Zero";
            s.hasDest = false;
            s.nextThink = now + 100L;
            return;
        }
        StreetGraph graph = graphFor(district);

        // Рой сменил район или его отнесло расследованием далеко от последнего узла: привязываемся заново.
        boolean far = s.node < 0L || !graph.contains(s.node)
            || dist2(graph.nodeX(s.node), graph.nodeZ(s.node), s.lastX, s.lastZ) > 80.0D * 80.0D;
        if (s.districtKey != district.key() || far) {
            s.districtKey = district.key();
            s.node = graph.nearestNode(s.lastX, s.lastZ);
            s.prevNode = -1L;
            s.targetNode = -1L;
        }
        if (s.node < 0L) {
            s.note = "патруль: нет узла графа рядом (граф пуст?)";
            s.hasDest = false;
            s.nextThink = now + 100L;
            return;
        }

        s.graphRef = graph;
        long next = pickPatrolNode(level, graph, s, now, true);
        if (next < 0L) next = pickPatrolNode(level, graph, s, now, false); // все соседи заняты другими роями: идём всё равно
        if (next < 0L) {
            s.planFails++;
            // Закрытые узлы живут недолго, но застрявший рой не должен ждать их истечения: сбрасываем и пробуем снова.
            if (s.blockedCount() > 0) s.clearBlocked();
            if (s.planFails >= 3) {
                s.node = -1L; // перепривязка к ближайшему узлу
                s.planFails = 0;
            }
            s.note = "патруль: нет доступных соседних узлов (чанки/трипод), повтор";
            s.hasDest = false;
            s.nextThink = now + 20L;
            return;
        }

        BlockPos p = roadPoint(level, (int) graph.nodeX(next), (int) graph.nodeZ(next), (int) s.lastY);
        boolean noSky = false;
        if (p == null) {
            p = roadPoint(level, (int) graph.nodeX(next), (int) graph.nodeZ(next), (int) s.lastY, true);
            noSky = p != null;
        }
        if (p == null) {
            // Точки нет даже без требования неба: узел закрыт ненадолго (мир мог измениться, чанк догрузиться).
            s.block(next, now + 400L);
            s.note = "патруль: на узле нет точки улицы (завал/здание)";
            s.nextThink = now + 20L;
            return;
        }
        double rise = p.getY() - s.lastY;
        if (noSky && rise > 1.5D) {
            // Точка без неба на другом уровне: это интерьер, туда не ходим.
            s.block(next, now + 1200L);
            s.note = "патруль: узел под крышей выше улицы, пропущен";
            s.nextThink = now + 20L;
            return;
        }
        if (rise > 2.0D) {
            // Подъём на завал проходим: решает навигация, а не высота. Не дойдёт (крыша, стена): узел закрывается ненадолго.
            boolean reachable = rise <= 8.0D;
            if (reachable && level.getEntity(s.leader) instanceof Mob lm) {
                var path = lm.getNavigation().createPath(p, 0);
                reachable = path != null && path.canReach();
            }
            if (!reachable) {
                s.block(next, now + 600L);
                s.note = "патруль: узел на высоте " + (int) rise + " недостижим, пропущен";
                s.nextThink = now + 20L;
                return;
            }
        }
        s.planFails = 0;

        s.clearLeg();
        s.targetNode = next;
        s.note = "патруль: новый узел";
        s.resetProgress();
        s.hasDest = true;
        s.destX = p.getX() + 0.5D;
        s.destY = p.getY();
        s.destZ = p.getZ() + 0.5D;
        s.destVersion++;
        s.destUntil = now + 900L;
        s.nextThink = now + 20L;
    }

    /**
     * Точка на уровне дороги: сначала по высоте земли Ground Zero, затем по высоте самого роя (он стоит на улице).
     * Окно узкое и точка под открытым небом, поэтому крыши, этажи и интерьеры не подходят.
     */
    private BlockPos roadPoint(ServerLevel level, int x, int z, int leaderY) {
        return roadPoint(level, x, z, leaderY, false);
    }

    /** relaxed = без требования неба: запасной вариант для узлов под мостами и навесами, чтобы патруль не упирался в тупик. */
    private BlockPos roadPoint(ServerLevel level, int x, int z, int leaderY, boolean relaxed) {
        int up = MAConfig.ROAD_Y_TOLERANCE.get();
        boolean sky = MAConfig.ROAD_REQUIRE_SKY.get() && !relaxed;
        int ground = GroundZeroCompat.surfaceY(level, x, z);
        BlockPos p = null;
        if (ground != Integer.MIN_VALUE) p = Standable.findRoad(level, x, ground + 1, z, up, 2, sky);
        if (p == null) p = Standable.findRoad(level, x, leaderY, z, up, 4, sky);
        return p;
    }

    private static double dist2(double ax, double az, double bx, double bz) {
        double dx = ax - bx;
        double dz = az - bz;
        return dx * dx + dz * dz;
    }
}
