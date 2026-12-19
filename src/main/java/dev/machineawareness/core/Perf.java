package dev.machineawareness.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Лёгкий профайлер мода: сколько времени сервера съедает каждая часть (рой, цели, сенсоры, спавн).
 * Стоимость замера: два вызова nanoTime. Отчёт: /machineawareness perf (сброс: /machineawareness perf reset).
 */
public final class Perf {
    private static final Map<String, long[]> DATA = new ConcurrentHashMap<>(); // [сумма нс, вызовы, максимум нс]
    private static volatile long since = System.nanoTime();

    private Perf() {
    }

    public static long start() {
        return System.nanoTime();
    }

    public static void end(String key, long t0) {
        long d = System.nanoTime() - t0;
        long[] a = DATA.computeIfAbsent(key, k -> new long[3]);
        a[0] += d;
        a[1]++;
        if (d > a[2]) a[2] = d;
    }

    public static void reset() {
        DATA.clear();
        since = System.nanoTime();
    }

    /** Строки отчёта: от самого дорогого. Всего мс/с и доля бюджета тика (1000 мс/с = 20 тиков по 50 мс). */
    public static List<String> report() {
        double sec = Math.max(1.0D, (System.nanoTime() - since) / 1.0E9D);
        List<Map.Entry<String, long[]>> list = new ArrayList<>(DATA.entrySet());
        list.sort(Comparator.comparingLong((Map.Entry<String, long[]> e) -> e.getValue()[0]).reversed());
        List<String> out = new ArrayList<>();
        double total = 0.0D;
        for (Map.Entry<String, long[]> e : list) total += e.getValue()[0] / 1.0E6D / sec;
        out.add(String.format("Замер за %.0f с. Всего мод: %.1f мс/с (%.1f%% бюджета сервера; 1000 мс/с = полный бюджет).", sec, total, total / 10.0D));
        int shown = 0;
        for (Map.Entry<String, long[]> e : list) {
            if (shown++ >= 12) break;
            long[] a = e.getValue();
            out.add(String.format("  %-22s %7.2f мс/с  вызовов/с %6.0f  макс %.2f мс",
                e.getKey(), a[0] / 1.0E6D / sec, a[1] / sec, a[2] / 1.0E6D));
        }
        return out;
    }
}
