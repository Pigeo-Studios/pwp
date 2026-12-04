package com.pwp.api.cosmetics;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Шансы кейса — одна формула для выпадения (core) и процентов на экране (мод), поэтому проценты на экране всегда
 * честные. Сначала выбирается ступень по {@link CaseGrade#weight} среди ступеней, которые в кейсе есть (доля пустых
 * ступеней делится пропорционально остальным), затем предмет внутри ступени по его весу ({@code case_loot.weight},
 * 100 = равный).
 *
 * <p>Случайное число даёт вызывающий: core — {@code SecureRandom.nextDouble()}, лента в моде — своё зерно (только
 * картинка, результат уже пришёл с сервера). Поэтому {@link #pick} детерминирован и тестируется.
 */
public final class CaseOdds {
    public static final int MAX_ITEM_WEIGHT = 10_000;
    public static final int MAX_ITEMS = 64;

    private CaseOdds() {}

    /** Предмет кейса: скин, его ступень и вес внутри ступени. */
    public record Entry(String skinId, CaseGrade grade, int weight) {}

    /** Предмет и его вероятность выпасть (0..1). */
    public record Chance(Entry entry, double p) {}

    /** Вероятности всех предметов (сумма = 1, если кейс не пуст). Предметы без ступени или с весом ≤ 0 не выпадают. */
    public static List<Chance> chances(List<Entry> entries) {
        Map<CaseGrade, Long> gradeSums = gradeSums(entries);
        long gradeTotal = 0;
        for (CaseGrade g : gradeSums.keySet()) gradeTotal += g.weight;
        List<Chance> out = new ArrayList<>();
        if (gradeTotal == 0) return out;
        for (Entry e : entries) {
            if (!valid(e)) continue;
            double gradeShare = (double) e.grade().weight / gradeTotal;
            out.add(new Chance(e, gradeShare * e.weight() / gradeSums.get(e.grade())));
        }
        return out;
    }

    /** Вероятность выпадения ступени в этом кейсе (0, если её нет). */
    public static double gradeChance(List<Entry> entries, CaseGrade grade) {
        double p = 0;
        for (Chance c : chances(entries)) if (c.entry().grade() == grade) p += c.p();
        return p;
    }

    /**
     * Выпавший предмет по случайному {@code u ∈ [0, 1)}; пустой кейс — null. Одно число выбирает и ступень, и предмет
     * (остаток внутри отрезка ступени), поэтому распределение точно совпадает с {@link #chances}.
     */
    public static Entry pick(List<Entry> entries, double u) {
        Map<CaseGrade, Long> gradeSums = gradeSums(entries);
        if (gradeSums.isEmpty()) return null;
        double x = Math.min(Math.max(u, 0), Math.nextDown(1.0));
        long gradeTotal = 0;
        for (CaseGrade g : gradeSums.keySet()) gradeTotal += g.weight;
        double pos = x * gradeTotal;
        CaseGrade chosen = null;
        double start = 0;
        for (CaseGrade g : gradeSums.keySet()) { // EnumMap — порядок ступеней от дешёвой к ★
            if (pos < start + g.weight) {
                chosen = g;
                break;
            }
            start += g.weight;
        }
        if (chosen == null) { // защита от погрешности на самом краю
            chosen = lastKey(gradeSums);
            start = gradeTotal - chosen.weight;
        }
        double inGrade = Math.min((pos - start) / chosen.weight, Math.nextDown(1.0)) * gradeSums.get(chosen);
        double acc = 0;
        Entry last = null;
        for (Entry e : entries) {
            if (!valid(e) || e.grade() != chosen) continue;
            acc += e.weight();
            last = e;
            if (inGrade < acc) return e;
        }
        return last;
    }

    /** Ожидаемое число Coins, если распылять всё выпавшее (чтобы кейс оставался стоком валюты). */
    public static double expectedSalvage(List<Entry> entries) {
        double ev = 0;
        for (Chance c : chances(entries)) ev += c.p() * c.entry().grade().salvage;
        return ev;
    }

    /** Ключ lang ошибки содержимого кейса или null (годится): пусто, повтор скина, без ступени, вес вне 1..10000. */
    public static String validate(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) return "pwp_cosmetics.case.error.empty";
        if (entries.size() > MAX_ITEMS) return "pwp_cosmetics.case.error.too_many";
        Set<String> seen = new HashSet<>();
        for (Entry e : entries) {
            if (e == null || e.skinId() == null || e.skinId().isBlank()) return "pwp_cosmetics.case.error.item";
            if (!seen.add(e.skinId())) return "pwp_cosmetics.case.error.duplicate";
            if (e.grade() == null) return "pwp_cosmetics.case.error.grade";
            if (e.weight() < 1 || e.weight() > MAX_ITEM_WEIGHT) return "pwp_cosmetics.case.error.weight";
        }
        return null;
    }

    private static boolean valid(Entry e) {
        return e != null && e.grade() != null && e.weight() > 0;
    }

    private static Map<CaseGrade, Long> gradeSums(List<Entry> entries) {
        Map<CaseGrade, Long> sums = new EnumMap<>(CaseGrade.class);
        if (entries == null) return sums;
        for (Entry e : entries) if (valid(e)) sums.merge(e.grade(), (long) e.weight(), Long::sum);
        return sums;
    }

    private static CaseGrade lastKey(Map<CaseGrade, Long> m) {
        CaseGrade last = null;
        for (CaseGrade g : m.keySet()) last = g;
        return last;
    }
}
