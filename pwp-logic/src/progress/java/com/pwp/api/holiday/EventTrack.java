package com.pwp.api.holiday;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Дорожка события — бесплатный пропуск, как событийный пропуск Valorant ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.3):
 * ступени по <b>заработанной</b> за событие валюте (не по балансу: покупки дорожку не двигают и не тормозят). Награда
 * ступени — вещь ({@code skinId}) и/или валюта. Платной дорожки нет.
 */
public final class EventTrack {
    private EventTrack() {}

    /** Ступень: порог заработанного, награда вещью (может быть пустой) и валютой. */
    public record Tier(int threshold, String skinId, int tokens) {}

    /** Ступени по возрастанию порога, без пустых и отрицательных. */
    public static List<Tier> normalized(List<Tier> tiers) {
        List<Tier> out = new ArrayList<>();
        if (tiers == null) return out;
        for (Tier t : tiers) if (t != null && t.threshold() > 0) out.add(t);
        out.sort(Comparator.comparingInt(Tier::threshold));
        return out;
    }

    /** Сколько ступеней взято при заработанном {@code earned}. */
    public static int reached(List<Tier> tiers, long earned) {
        int n = 0;
        for (Tier t : normalized(tiers)) if (earned >= t.threshold()) n++;
        return n;
    }

    /** Ступени, взятые этим начислением ({@code before} → {@code after}). */
    public static List<Tier> newlyReached(List<Tier> tiers, long before, long after) {
        List<Tier> out = new ArrayList<>();
        for (Tier t : normalized(tiers)) if (before < t.threshold() && after >= t.threshold()) out.add(t);
        return out;
    }
}
