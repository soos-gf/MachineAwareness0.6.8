package dev.machineawareness.core;

/** Роль меха в отряде. Определяет место в строю и право вести колонну. */
public enum Role {
    /** Командир: ведёт колонну. */
    COMMAND(0),
    /** Охрана (rifler, striker): фланги рядом с лидером. */
    GUARD(1),
    /** Тыл (worker): замыкает колонну. */
    REAR(2),
    /** Авангард (raidscout): идёт впереди, не ведёт. */
    VANGUARD(3);

    /** Чем меньше, тем охотнее роль становится лидером. */
    public final int leadPriority;

    Role(int leadPriority) {
        this.leadPriority = leadPriority;
    }
}
