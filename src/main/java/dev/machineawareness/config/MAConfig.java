package dev.machineawareness.config;

import net.minecraftforge.common.ForgeConfigSpec;

public final class MAConfig {
    public static final ForgeConfigSpec SPEC;

    // Возможности
    public static final ForgeConfigSpec.BooleanValue PATROLS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue SOUND_AWARENESS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue LIGHT_AWARENESS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue LIGHT_HELD_ITEMS;

    // Рой
    public static final ForgeConfigSpec.IntValue SWARM_JOIN_RADIUS;
    public static final ForgeConfigSpec.IntValue SWARM_MAX_MEMBERS;
    public static final ForgeConfigSpec.IntValue SWARM_LISTEN_RADIUS;
    public static final ForgeConfigSpec.IntValue SWARM_ALERT_RADIUS;
    public static final ForgeConfigSpec.IntValue MAX_SWARMS_PER_SIGNAL;

    // Дорога
    public static final ForgeConfigSpec.IntValue ROAD_Y_TOLERANCE;
    public static final ForgeConfigSpec.BooleanValue ROAD_REQUIRE_SKY;
    public static final ForgeConfigSpec.BooleanValue LEAVE_BUILDINGS;
    public static final ForgeConfigSpec.IntValue INDOOR_RESCUE_TICKS;

    // Трипод (сам трипод не меняется, подстраиваются мехи)
    public static final ForgeConfigSpec.BooleanValue APEX_AVOIDANCE_ENABLED;
    public static final ForgeConfigSpec.BooleanValue APEX_DOOMED_PANIC;
    public static final ForgeConfigSpec.BooleanValue IGNORE_TRIPOD_FAMILY;
    public static final ForgeConfigSpec.IntValue APEX_DANGER_RADIUS;
    public static final ForgeConfigSpec.BooleanValue APEX_ALLOW_INDOOR_SHELTER;
    public static final ForgeConfigSpec.IntValue APEX_HIDE_SEARCH_RADIUS;

    // Сигналы
    public static final ForgeConfigSpec.DoubleValue SOUND_MIN_VOLUME;
    public static final ForgeConfigSpec.IntValue BASE_SOUND_RANGE;
    public static final ForgeConfigSpec.IntValue MAX_SOUND_RANGE;
    public static final ForgeConfigSpec.IntValue LIGHT_SIGNAL_RANGE;
    public static final ForgeConfigSpec.IntValue LIGHT_THRESHOLD;
    public static final ForgeConfigSpec.IntValue SIGNAL_MEMORY_TICKS;
    public static final ForgeConfigSpec.BooleanValue SENSE_INCLUDE_CREATIVE;
    public static final ForgeConfigSpec.BooleanValue GUNSHOT_ENABLED;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> GUNSHOT_NAMESPACES;
    public static final ForgeConfigSpec.DoubleValue GUNSHOT_LOUDNESS;
    public static final ForgeConfigSpec.IntValue NODE_DWELL_MIN;
    public static final ForgeConfigSpec.IntValue NODE_DWELL_MAX;
    public static final ForgeConfigSpec.BooleanValue APEX_HOLD_IN_COVER;
    public static final ForgeConfigSpec.BooleanValue HEAVY_PATROL;

    // Обнаружение игрока (ограничение дальности захвата цели)
    public static final ForgeConfigSpec.BooleanValue REQUIRE_DIRECT_LINE_OF_SIGHT;
    public static final ForgeConfigSpec.IntValue SCOUT_TARGET_RANGE;
    public static final ForgeConfigSpec.IntValue INFANTRY_TARGET_RANGE;
    public static final ForgeConfigSpec.IntValue COMMAND_TARGET_RANGE;
    public static final ForgeConfigSpec.IntValue SPECIALIST_TARGET_RANGE;
    public static final ForgeConfigSpec.IntValue AIR_TARGET_RANGE;
    public static final ForgeConfigSpec.IntValue HEAVY_TARGET_RANGE;

    // Разведка (0.6.0): пинг с погрешностью, проверка зоны, огонь только по подтверждению
    public static final ForgeConfigSpec.IntValue PING_ERROR;
    public static final ForgeConfigSpec.IntValue PING_TTL;
    public static final ForgeConfigSpec.IntValue SPOT_RANGE_RAIDSCOUT;
    public static final ForgeConfigSpec.IntValue SPOT_RANGE_COMMANDER;
    public static final ForgeConfigSpec.IntValue SPOT_RANGE_AIR;
    public static final ForgeConfigSpec.IntValue VERIFY_EXTRA_RADIUS;
    public static final ForgeConfigSpec.BooleanValue VERIFIED_FIRE;

    // Тяжёлые, воздух, статика
    public static final ForgeConfigSpec.BooleanValue HEAVY_ENABLED;
    public static final ForgeConfigSpec.IntValue HEAVY_STANDOFF;
    public static final ForgeConfigSpec.IntValue HEAVY_ALERT_RADIUS;
    public static final ForgeConfigSpec.IntValue HEAVY_PRESS_RANGE;
    public static final ForgeConfigSpec.BooleanValue AIR_ENABLED;
    public static final ForgeConfigSpec.IntValue AIR_ORBIT_RADIUS;
    public static final ForgeConfigSpec.IntValue AIR_ALTITUDE;
    public static final ForgeConfigSpec.IntValue AIR_RESPONSE_RADIUS;
    public static final ForgeConfigSpec.BooleanValue POST_ENABLED;
    public static final ForgeConfigSpec.IntValue ARTILLERY_MIN;
    public static final ForgeConfigSpec.IntValue ARTILLERY_MAX;
    public static final ForgeConfigSpec.BooleanValue ARTILLERY_NEEDS_SPOTTER;

    // Натуральный спавн
    public static final ForgeConfigSpec.BooleanValue SPAWN_ENABLED;
    public static final ForgeConfigSpec.IntValue SPAWN_INTERVAL;
    public static final ForgeConfigSpec.IntValue SPAWN_MAX_SWARMS;
    public static final ForgeConfigSpec.IntValue SPAWN_MAX_NEAR_PLAYER;
    public static final ForgeConfigSpec.IntValue SPAWN_MIN_DISTANCE;
    public static final ForgeConfigSpec.IntValue SPAWN_MAX_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue SPAWN_HEAVY_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SPAWN_AIR_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SPAWN_SCOUT_CHANCE;
    public static final ForgeConfigSpec.IntValue SPAWN_MAX_SCOUTS;
    public static final ForgeConfigSpec.IntValue SPAWN_MAX_AIR;
    public static final ForgeConfigSpec.BooleanValue SPECIAL_ENABLED;
    public static final ForgeConfigSpec.IntValue SPECIAL_INTERVAL;
    public static final ForgeConfigSpec.DoubleValue SPECIAL_CHANCE;
    public static final ForgeConfigSpec.IntValue SPECIAL_MAX;
    public static final ForgeConfigSpec.IntValue SPECIAL_MIN_FROM_SPAWN;

    public static final ForgeConfigSpec.BooleanValue DEBUG_LOG_TYPES;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("Возможности мода").push("awareness");
        PATROLS_ENABLED = b.comment("Мехи патрулируют улицы районов Ground Zero.")
            .define("patrolsEnabled", true);
        SOUND_AWARENESS_ENABLED = b.comment("Мехи реагируют на звуки игрока (шаги, взрывы, стрельба).")
            .define("soundAwarenessEnabled", true);
        LIGHT_AWARENESS_ENABLED = b.comment("Мехи реагируют на свет игрока (факел в руке, лампы).")
            .define("lightAwarenessEnabled", true);
        LIGHT_HELD_ITEMS = b.comment("Считать светом предметы со свечением в руках (факел, фонарь, лава).")
            .define("lightHeldItems", true);
        b.pop();

        b.comment("Рой: группы мехов с общей целью").push("swarm");
        NODE_DWELL_MIN = b.comment("Пауза отряда на достигнутом перекрёстке (тиков): осмотр вместо постоянного бега.")
            .defineInRange("nodeDwellMin", 60, 0, 1200);
        NODE_DWELL_MAX = b.defineInRange("nodeDwellMax", 200, 0, 2400);
        SWARM_JOIN_RADIUS = b.comment("Новый мех вступает в рой, лидер которого ближе этого расстояния.")
            .defineInRange("joinRadius", 32, 16, 128);
        SWARM_MAX_MEMBERS = b.comment("Максимальный размер роя.")
            .defineInRange("maxMembers", 12, 2, 32);
        SWARM_LISTEN_RADIUS = b.comment("Как далеко от лидера рой замечает сигналы.")
            .defineInRange("listenRadius", 96, 16, 256);
        SWARM_ALERT_RADIUS = b.comment("Дальность тревоги: рой, вступивший в бой, зовёт соседние рои в этом радиусе.")
            .defineInRange("alertRadius", 120, 32, 256);
        MAX_SWARMS_PER_SIGNAL = b.comment("Сколько роёв одновременно идут к одному сигналу (на тревогу +1).")
            .defineInRange("maxSwarmsPerSignal", 2, 1, 6);
        b.pop();

        b.comment("Дорога: патруль держится улиц").push("road");
        ROAD_Y_TOLERANCE = b.comment("Насколько выше уровня земли Ground Zero может быть точка патруля (завалы, бордюры).")
            .defineInRange("yTolerance", 3, 1, 8);
        ROAD_REQUIRE_SKY = b.comment("Точка патруля должна быть под открытым небом: не заводит мехов в здания и под перекрытия.")
            .define("requireSky", true);
        LEAVE_BUILDINGS = b.comment("Патрульный мех, простоявший 3 секунды без неба над головой (в здании), сам выходит на улицу.")
            .define("leaveBuildings", true);
        INDOOR_RESCUE_TICKS = b.comment("Мех в здании дольше этого срока ищет выход шире (радиус 60, до 10 вариантов). Переноса на дорогу нет: только обычная навигация.")
            .defineInRange("indoorRescueTicks", 600, 100, 12000);
        b.pop();

        b.comment("Трипод. Мод Tripode не изменяется: мехи сами прячутся от его теплового луча.").push("apex");
        APEX_AVOIDANCE_ENABLED = b.comment("Мехи прячутся от трипода за зданиями или уходят из зоны обстрела.")
            .define("avoidanceEnabled", true);
        APEX_DOOMED_PANIC = b.comment("Мехи, которых луч выбрал целью (25% по UUID), уходят дальше и быстрее.")
            .define("doomedPanic", true);
        IGNORE_TRIPOD_FAMILY = b.comment("Мехи не берут целью трипода, сталкера, краулера и зонд (например, после взрыва луча).")
            .define("ignoreTripodFamily", true);
        APEX_HOLD_IN_COVER = b.comment("Пока трипод рядом, мех в здании стоит неподвижно (и весь его отряд ждёт), а не выбегает и не бродит.")
            .define("holdInCover", true);
        APEX_ALLOW_INDOOR_SHELTER = b.comment("Пока трипод рядом, мехам разрешено прятаться внутри зданий. После ухода трипода они выходят на улицу сами.")
            .define("allowIndoorShelter", true);
        APEX_DANGER_RADIUS = b.comment("Радиус опасности: луч бьёт примерно на 150 блоков, остальное запас.")
            .defineInRange("dangerRadius", 165, 64, 300);
        APEX_HIDE_SEARCH_RADIUS = b.comment("Как далеко от себя мех ищет укрытие.")
            .defineInRange("hideSearchRadius", 28, 8, 64);
        b.pop();

        b.comment("Сигналы").push("signals");
        SENSE_INCLUDE_CREATIVE = b.comment("Игроки в творческом режиме тоже создают сигналы (звук, свет, пинги разведки) и попадают под проверку зоны. Удобно для теста; в выживании ничего не меняется.")
            .define("includeCreative", true);
        GUNSHOT_ENABLED = b.comment("Выстрел игрока из оружейного мода (TaCZ и др.) создаёт сигнал звука по появлению пули. Нужен, потому что такие моды играют выстрел на клиенте, и серверного события звука нет.")
            .define("gunshotEnabled", true);
        GUNSHOT_NAMESPACES = b.comment("Пространства имён сущностей-пуль, которые считаются выстрелом игрока.")
            .defineList("gunshotNamespaces", java.util.List.of("tacz", "crusty_chunks"), o -> o instanceof String);
        GUNSHOT_LOUDNESS = b.comment("Громкость выстрела (множитель baseSoundRange, не дальше maxSoundRange). Глушители не учитываются.")
            .defineInRange("gunshotLoudness", 2.5D, 0.5D, 4.0D);
        SOUND_MIN_VOLUME = b.comment("Минимальная громкость звука, который замечают мехи. Шаги в ванили ~0.15: поставь 0.1, чтобы мехи слышали шаги.")
            .defineInRange("soundMinVolume", 0.2D, 0.05D, 1.0D);
        BASE_SOUND_RANGE = b.comment("Дальность звука с громкостью 1.0; громкие выстрелы (до 3.0) слышны дальше, но не дальше maxSoundRange.")
            .defineInRange("baseSoundRange", 36, 8, 128);
        MAX_SOUND_RANGE = b.defineInRange("maxSoundRange", 96, 8, 256);
        LIGHT_SIGNAL_RANGE = b.comment("Базовая дальность света: днём 60%, ночью 150%.")
            .defineInRange("lightSignalRange", 40, 8, 128);
        LIGHT_THRESHOLD = b.comment("Минимальный уровень света (0..15), который считается заметным.")
            .defineInRange("lightThreshold", 12, 1, 15);
        SIGNAL_MEMORY_TICKS = b.comment("Сколько тиков сигнал остаётся в памяти роя.")
            .defineInRange("signalMemoryTicks", 240, 20, 6000);
        b.pop();

        b.comment("Дальность захвата цели игрока по типам мехов").push("detection");
        REQUIRE_DIRECT_LINE_OF_SIGHT = b.comment("Захват цели только при прямой видимости.")
            .define("requireDirectLineOfSight", true);
        SCOUT_TARGET_RANGE = b.defineInRange("scoutTargetRange", 48, 8, 256);
        INFANTRY_TARGET_RANGE = b.defineInRange("infantryTargetRange", 30, 8, 256);
        COMMAND_TARGET_RANGE = b.defineInRange("commandTargetRange", 40, 8, 256);
        SPECIALIST_TARGET_RANGE = b.defineInRange("specialistTargetRange", 42, 8, 256);
        AIR_TARGET_RANGE = b.defineInRange("airTargetRange", 64, 8, 256);
        HEAVY_TARGET_RANGE = b.defineInRange("heavyTargetRange", 56, 8, 256);
        b.pop();

        b.comment("Разведка: скаут, командир и воздушный скаут передают рою ПРИМЕРНОЕ положение игрока").push("recon");
        PING_ERROR = b.comment("Погрешность пинга: настоящее положение игрока лежит где-то в этом радиусе от точки пинга.")
            .defineInRange("pingError", 16, 4, 48);
        PING_TTL = b.comment("Сколько тиков живёт пинг (потом отряд забывает).")
            .defineInRange("pingTtl", 400, 60, 6000);
        SPOT_RANGE_RAIDSCOUT = b.defineInRange("spotRangeRaidscout", 56, 8, 160);
        SPOT_RANGE_COMMANDER = b.defineInRange("spotRangeCommander", 48, 8, 160);
        SPOT_RANGE_AIR = b.comment("Дальность обзора воздушного скаута (с прямой видимостью).")
            .defineInRange("spotRangeAir", 80, 8, 200);
        VERIFY_EXTRA_RADIUS = b.comment("Зона проверки у точки пинга = pingError + это значение.")
            .defineInRange("verifyExtraRadius", 10, 0, 32);
        VERIFIED_FIRE = b.comment("Отряд, проверивший зону пинга и увидевший игрока, берёт его целью сам (проверка дальности и видимости остаётся).")
            .define("verifiedFire", true);
        b.pop();

        b.comment("Тяжёлые машины (eradicator/decimator/prototype корпуса)").push("heavy");
        HEAVY_ENABLED = b.comment("Тяжёлые корпуса сопровождают отряды и давят на тревогу.")
            .define("enabled", true);
        HEAVY_PATROL = b.comment("Без тревоги и отряда тяжёлая машина медленно ездит по улицам сама (раз в ~30 с выбирает точку на 50..90 блоков).")
            .define("patrol", true);
        HEAVY_STANDOFF = b.comment("Дистанция, на которой тяжёлая машина держится позади лидера отряда.")
            .defineInRange("standoff", 22, 8, 64);
        HEAVY_ALERT_RADIUS = b.comment("На тревогу в этом радиусе тяжёлая машина выдвигается.")
            .defineInRange("alertRadius", 200, 32, 300);
        HEAVY_PRESS_RANGE = b.comment("Тяжёлая машина останавливается на этом расстоянии до места тревоги (рубеж огня).")
            .defineInRange("pressRange", 40, 16, 96);
        b.pop();

        b.comment("Воздушные машины (scout, hunter, reaper)").push("air");
        AIR_ENABLED = b.comment("Воздушный дозор: облёт района, реакция на сигналы. Не входят в наземные рои.")
            .define("enabled", true);
        AIR_ORBIT_RADIUS = b.defineInRange("orbitRadius", 45, 16, 128);
        AIR_ALTITUDE = b.comment("Высота дозора над уровнем крыш.")
            .defineInRange("altitude", 22, 8, 64);
        AIR_RESPONSE_RADIUS = b.comment("Воздушные машины реагируют на сигналы (PING, ALERT, SIGHT) в этом радиусе.")
            .defineInRange("responseRadius", 150, 32, 300);
        b.pop();

        b.comment("Статичные и опорные установки (ciws, mortarer)").push("posts");
        POST_ENABLED = b.comment("Опорные установки держат пост и не бродят по дорогам.")
            .define("enabled", true);
        ARTILLERY_MIN = b.comment("Минимальная дистанция огня миномёта (собственный предел Warium: 25).")
            .defineInRange("artilleryMin", 26, 4, 64);
        ARTILLERY_MAX = b.comment("Максимальная дистанция огня миномёта по целеуказанию (ALERT и PING): сверхдальняя артиллерия. Собственный предел Warium: 300 блоков.")
            .defineInRange("artilleryMax", 295, 32, 300);
        ARTILLERY_NEEDS_SPOTTER = b.comment("Миномёт стреляет без собственной видимости только если рядом с целью есть подтверждённая тревога (кто-то из отряда видит цель).")
            .define("needsSpotter", true);
        b.pop();

        b.comment("Натуральный спавн роботов Warium на улицах Ground Zero").push("spawn");
        SPAWN_ENABLED = b.define("enabled", true);
        SPAWN_INTERVAL = b.comment("Тиков между попытками спавна (одна попытка на уровень).")
            .defineInRange("intervalTicks", 1200, 100, 12000);
        SPAWN_MAX_SWARMS = b.comment("Предел роёв на уровне: при достижении спавн не идёт.")
            .defineInRange("maxSwarms", 6, 1, 64);
        SPAWN_MAX_NEAR_PLAYER = b.comment("Предел патрульных мехов в 128 блоках от игрока.")
            .defineInRange("maxNearPlayer", 8, 2, 64);
        SPAWN_MIN_DISTANCE = b.comment("Минимальная дистанция до любого игрока (вне поля зрения).")
            .defineInRange("minDistance", 56, 24, 128);
        SPAWN_MAX_DISTANCE = b.defineInRange("maxDistance", 112, 48, 200);
        SPAWN_HEAVY_CHANCE = b.comment("Шанс, что к отряду добавится тяжёлый корпус. По умолчанию 0: составные машины могут не собраться вне родного спавна Warium.")
            .defineInRange("heavyChance", 0.0D, 0.0D, 1.0D);
        SPAWN_AIR_CHANCE = b.comment("Шанс воздушной машины hunter рядом с отрядом (других воздушных в спавне нет).")
            .defineInRange("airChance", 0.1D, 0.0D, 1.0D);
        SPAWN_SCOUT_CHANCE = b.comment("Шанс, что к наземному отряду добавится воздушный дрон scout (только в составе наземной группы). Каждый scout сам сканирует мир в радиусе 200 блоков, поэтому их немного.")
            .defineInRange("scoutChance", 0.3D, 0.0D, 1.0D);
        SPAWN_MAX_SCOUTS = b.comment("Предел scout на уровне.").defineInRange("maxScouts", 3, 0, 32);
        SPAWN_MAX_AIR = b.comment("Предел hunter на уровне.").defineInRange("maxHunters", 2, 0, 32);
        SPECIAL_ENABLED = b.comment("Редкий спавн тяжёлых корпусов и опорных установок (ciws, mortarer) вдали от точки старта.")
            .define("specialEnabled", true);
        SPECIAL_INTERVAL = b.comment("Тиков между попытками редкого спавна.")
            .defineInRange("specialIntervalTicks", 6000, 600, 72000);
        SPECIAL_CHANCE = b.defineInRange("specialChance", 0.3D, 0.0D, 1.0D);
        SPECIAL_MAX = b.comment("Предел тяжёлых и опорных машин на уровне.")
            .defineInRange("specialMax", 3, 0, 32);
        SPECIAL_MIN_FROM_SPAWN = b.comment("Минимальная дистанция от точки старта мира.")
            .defineInRange("specialMinFromSpawn", 200, 0, 2000);
        b.pop();

        b.comment("Отладка").push("debug");
        DEBUG_LOG_TYPES = b.comment("Писать в лог при первом появлении каждого типа Warium: навигацию и контроль движения (для воздуха и тяжёлых).")
            .define("logTypes", false);
        b.pop();

        SPEC = b.build();
    }

    private MAConfig() {
    }
}
