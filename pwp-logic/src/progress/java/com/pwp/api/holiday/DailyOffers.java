package com.pwp.api.holiday;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Магазин дня и «Ночной рынок» праздничного события — как в Valorant ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.3):
 * каждый день {@link #DEFAULT_COUNT} предложения, у каждого игрока свои; в фазе «после» — шесть закрытых карточек со
 * скидкой. Без рулетки: вещь и цена видны до покупки.
 *
 * <p><b>Гарантия, а не удача:</b> первыми идут вещи, которых игроку дольше всех не предлагали (никогда — раньше
 * всех), равные — в порядке, перемешанном сидом игрока и дня. Поэтому за {@code ⌈пул / count⌉} заходов игрок видит
 * весь пул, сколько бы дней он ни пропускал. Купленное не предлагается. Core запоминает выданные предложения дня
 * (стабильны весь день) и день последнего показа каждой вещи.
 */
public final class DailyOffers {
    public static final int DEFAULT_COUNT = 4;
    public static final int MARKET_COUNT = 6;
    public static final int MARKET_MIN_DISCOUNT = 20;
    public static final int MARKET_MAX_DISCOUNT = 50;

    private DailyOffers() {}

    /** Предложение «Ночного рынка»: вещь и скидка в процентах (кратна 5). */
    public record MarketOffer(String itemId, int discountPct) {}

    /**
     * Предложения дня. {@code pool} — id вещей события (порядок не важен), {@code owned} — купленное/полученное,
     * {@code lastOffered} — день события, когда вещь последний раз предлагалась (нет — никогда), {@code seed} — от
     * игрока, события и дня ({@link #seed}).
     */
    public static List<String> pick(
            Collection<String> pool, Set<String> owned, Map<String, Integer> lastOffered, long seed, int count) {
        List<String> cand = new ArrayList<>();
        for (String id : pool) if (id != null && !owned.contains(id) && !cand.contains(id)) cand.add(id);
        cand.sort(Comparator.<String>comparingInt(id -> lastOffered.getOrDefault(id, Integer.MIN_VALUE))
                .thenComparingLong(id -> mix(seed ^ id.hashCode()))
                .thenComparing(Comparator.naturalOrder()));
        return List.copyOf(cand.subList(0, Math.min(Math.max(0, count), cand.size())));
    }

    /** «Ночной рынок»: {@code count} вещей без купленного, скидка 20–50 % (кратна 5), порядок от сида. */
    public static List<MarketOffer> market(Collection<String> pool, Set<String> owned, long seed, int count) {
        List<String> cand = pick(pool, owned, Map.of(), seed, Integer.MAX_VALUE);
        List<MarketOffer> out = new ArrayList<>();
        int steps = (MARKET_MAX_DISCOUNT - MARKET_MIN_DISCOUNT) / 5 + 1;
        for (int i = 0; i < Math.min(Math.max(0, count), cand.size()); i++) {
            String id = cand.get(i);
            int step = (int) Math.floorMod(mix(seed * 31 + id.hashCode()), (long) steps);
            out.add(new MarketOffer(id, MARKET_MIN_DISCOUNT + step * 5));
        }
        return out;
    }

    /** Цена со скидкой (вверх до целого, не меньше 1 у платной вещи). */
    public static int discounted(int price, int discountPct) {
        if (price <= 0) return 0;
        int pct = Math.max(0, Math.min(90, discountPct));
        return Math.max(1, (int) Math.ceil(price * (100 - pct) / 100.0));
    }

    /** Сид предложений: игрок, событие и день (стабилен для одной тройки). */
    public static long seed(String uuid, String eventId, int day) {
        long h = 1125899906842597L;
        for (char ch : (String.valueOf(uuid) + '|' + eventId + '|' + day).toCharArray()) h = 31 * h + ch;
        return mix(h);
    }

    /** SplitMix64 — перемешивание без {@code java.util.Random} (одинаково на всех JVM). */
    static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
