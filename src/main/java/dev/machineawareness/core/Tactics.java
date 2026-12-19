package dev.machineawareness.core;

import java.util.Random;

/** Геометрия тактики без Minecraft: погрешность пингов, точки удержания, облёт. Проверяется самотестом. */
public final class Tactics {
    private Tactics() {
    }

    /** Случайная точка в круге радиуса error вокруг (x, z): так рой получает «примерное» положение игрока. */
    public static double[] fuzz(double x, double z, double error, Random rnd) {
        double a = rnd.nextDouble() * Math.PI * 2.0D;
        double r = error * Math.sqrt(rnd.nextDouble());
        return new double[]{x + Math.cos(a) * r, z + Math.sin(a) * r};
    }

    /** Точка на расстоянии dist от цели (tx, tz) в сторону исходной позиции (fx, fz): рубеж огня тяжёлой машины. */
    public static double[] standoff(double fx, double fz, double tx, double tz, double dist) {
        double dx = fx - tx;
        double dz = fz - tz;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-6D) return new double[]{tx + dist, tz};
        return new double[]{tx + dx / len * dist, tz + dz / len * dist};
    }

    /** Точка на окружности радиуса radius вокруг (cx, cz) под углом angle (рад). */
    public static double[] orbit(double cx, double cz, double radius, double angle) {
        return new double[]{cx + Math.cos(angle) * radius, cz + Math.sin(angle) * radius};
    }

    /** Дальность разведки с учётом приседания (вдвое хуже заметен) и ночи/дня. */
    public static double spotRange(double base, boolean sneaking, boolean night) {
        double r = base;
        if (sneaking) r *= 0.5D;
        r *= night ? 0.85D : 1.0D;
        return r;
    }

    /** Артиллерия бьёт только в окне [min, max] по горизонтали. */
    public static boolean inArtilleryWindow(double dist, double min, double max) {
        return dist >= min && dist <= max;
    }

    /** Нужно ли обновить пинг: старый пинг ещё накрывает игрока (с запасом), тогда точка не двигается, только живёт дольше. */
    public static boolean pingStillCovers(double pingX, double pingZ, double error, double px, double pz) {
        double dx = pingX - px;
        double dz = pingZ - pz;
        return dx * dx + dz * dz <= (error * 1.25D) * (error * 1.25D);
    }
}
