package dev.machineawareness.core;

/**
 * Тактический класс машины Warium по реестровому имени (crusty_chunks:&lt;path&gt;).
 * Чистая Java: проверяется самотестом без Minecraft.
 */
public enum UnitClass {
    /** commander, raidscout, worker, rifler, striker: ходят колонной по улицам. */
    GROUND_PATROL,
    /** assassin, breacher: наземные, но без колонны (пока только прячутся от трипода). */
    GROUND_OTHER,
    /** mortarer: опорная артиллерия, держит позицию и стреляет по подтверждённому целеуказанию. */
    ARTILLERY,
    /** ciws: статичная зенитка. */
    STATIC_AA,
    /** scout: воздушный дрон-разведчик Warium (FlyingMoveControl): кружит над отрядом и пингует. */
    AIR_RECON,
    /** hunter: воздушная ударная машина, дозор над районом. */
    AIR_STRIKE,
    /** eradicator_hull, decimator_hull, prototype_hull: тяжёлые корпуса. */
    HEAVY,
    /** Турели составных машин: отдельной логики не получают, едут вместе с корпусом. */
    TURRET,
    OTHER;

    public static UnitClass of(String path) {
        return switch (path) {
            case "commander", "worker", "rifler", "striker" -> GROUND_PATROL;
            case "assassin", "breacher" -> GROUND_OTHER;
            case "mortarer" -> ARTILLERY;
            case "ciws" -> STATIC_AA;
            // raidscout и reaper: скриптованные рейдовые мобы Warium (режим апокалипсиса): не трогаем совсем (OTHER).
            case "scout" -> AIR_RECON;
            case "hunter" -> AIR_STRIKE;
            case "eradicator_hull", "decimator_hull", "prototype_hull" -> HEAVY;
            case "eradicator_turret", "eradicator_tank_turret", "decimator_ifv_turret",
                 "decimator_flamer_turret", "decimator_support_turret" -> TURRET;
            default -> OTHER;
        };
    }

    public boolean isAir() {
        return this == AIR_RECON || this == AIR_STRIKE;
    }

    /** Ведёт разведку: передаёт рою примерное положение игрока (PING). */
    public static boolean isSpotter(String path) {
        return path.equals("scout") || path.equals("commander");
    }
}
