package com.pwp.api.holiday;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Общая цель сообщества ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.5): счётчик по всем матчам события (обе команды
 * вместе, только люди), цель и ступени. Ступень дают всем, кто сыграл в событии хотя бы один матч, в том числе тем, кто
 * зайдёт позже. Последняя ступень может включить вид для всех (зимний камуфляж технике).
 */
public final class CommunityGoal {
    private CommunityGoal() {}

    /** Что считается. */
    public enum Counter {
        REVIVES,
        FOBS,
        SUPPLIES,
        CAPTURES,
        DEEDS;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Counter byId(String id) {
            if (id == null) return REVIVES;
            for (Counter c : values()) if (c.id().equalsIgnoreCase(id.trim())) return c;
            return REVIVES;
        }
    }

    /** Ступень цели: порог и награда всем (вещь и/или флаг вида, например {@code vehicleSkin.winter}). */
    public record Tier(long threshold, String skinId, String unlock) {}

    /** Вклад одного игрока за матч. {@code captures} — захваты; подвоз — в единицах (сотни → 1). */
    public static long gain(Counter c, EventTokens.Line l, int captures) {
        return switch (c) {
            case REVIVES -> Math.max(0, l.revives());
            case FOBS -> Math.max(0, l.fobsBuilt());
            case SUPPLIES -> Math.max(0, l.supplyUnits()) / 100;
            case CAPTURES -> Math.max(0, captures);
            case DEEDS -> EventTokens.deeds(EventTokens.Config.DEFAULT, l) + Math.max(0, captures);
        };
    }

    /** Сколько ступеней взято. */
    public static int reached(List<Tier> tiers, long progress) {
        int n = 0;
        for (Tier t : tiers) if (t != null && t.threshold() > 0 && progress >= t.threshold()) n++;
        return n;
    }

    /** Ступени, взятые при росте {@code before} → {@code after}. */
    public static List<Tier> newlyReached(List<Tier> tiers, long before, long after) {
        List<Tier> out = new ArrayList<>();
        for (Tier t : tiers) {
            if (t != null && t.threshold() > 0 && before < t.threshold() && after >= t.threshold()) out.add(t);
        }
        return out;
    }

    /** Включён ли флаг вида {@code unlock} взятыми ступенями. */
    public static boolean unlocked(List<Tier> tiers, long progress, String unlock) {
        for (Tier t : tiers) {
            if (t != null && unlock.equals(t.unlock()) && t.threshold() > 0 && progress >= t.threshold()) return true;
        }
        return false;
    }

    /** Доля выполнения 0..1 (для лаунчера и сайта). */
    public static double fraction(long progress, long target) {
        if (target <= 0) return 0;
        return Math.max(0, Math.min(1, progress / (double) target));
    }

    /**
     * Стоит ли сообщить рост цели (SSE {@code season}): прошли очередные {@code stepPct} процентов, не чаще
     * {@code minGapMs} с прошлого сообщения.
     */
    public static boolean shouldAnnounce(
            long before, long after, long target, int stepPct, long sinceLastMs, long minGapMs) {
        if (target <= 0 || after <= before) return false;
        int step = Math.max(1, stepPct);
        long b = (long) Math.floor(fraction(before, target) * 100 / step);
        long a = (long) Math.floor(fraction(after, target) * 100 / step);
        return a > b && sinceLastMs >= minGapMs;
    }
}
