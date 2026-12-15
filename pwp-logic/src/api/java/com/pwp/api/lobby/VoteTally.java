package com.pwp.api.lobby;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Подсчёт голосований лобби (слой, режим, стороны) — одно правило для сервера и экрана:
 *
 * <ul>
 *   <li>в счёт идут только голоса за предложенные варианты;
 *   <li>больше всех голосов — победил; ничья среди лидеров — случайный из них (как у голосования за дивизию),
 *       а не «кто раньше в списке»: раньше ничья всегда отдавалась первому варианту;
 *   <li>голосов нет — первый предложенный (порядок вариантов уже учитывает сидинг и ротацию);
 *   <li>«лидирует» на экране — только единственный лидер; при ничьей — никто (иначе экран обещал бы не того,
 *       кто выиграет).
 * </ul>
 *
 * Голоса вышедших из лобби не считаются: их снимает сервер при выходе ({@code LobbyMod.onPlayerLeave}).
 */
public final class VoteTally {
    private VoteTally() {}

    /** Голосов за каждый вариант (голоса мимо {@code offered} отброшены). */
    public static Map<String, Integer> count(Collection<String> votes, List<String> offered) {
        Map<String, Integer> out = new HashMap<>();
        if (votes == null || offered == null) return out;
        for (String v : votes) {
            if (v != null && offered.contains(v)) out.merge(v, 1, Integer::sum);
        }
        return out;
    }

    /** Варианты с наибольшим (ненулевым) числом голосов, в порядке {@code offered}; голосов нет — пусто. */
    public static List<String> leaders(Map<String, Integer> counts, List<String> offered) {
        List<String> out = new ArrayList<>();
        if (counts == null || offered == null) return out;
        int best = 0;
        for (String o : offered) best = Math.max(best, counts.getOrDefault(o, 0));
        if (best <= 0) return out;
        for (String o : offered) if (counts.getOrDefault(o, 0) == best) out.add(o);
        return out;
    }

    /** Лидер для экрана: единственный вариант с наибольшим числом голосов; ничья или голосов нет — null. */
    public static String leader(Map<String, Integer> counts, List<String> offered) {
        List<String> top = leaders(counts, offered);
        return top.size() == 1 ? top.get(0) : null;
    }

    /** Ничья среди лидеров (два и больше вариантов с одинаковым наибольшим числом голосов). */
    public static boolean tied(Map<String, Integer> counts, List<String> offered) {
        return leaders(counts, offered).size() > 1;
    }

    /**
     * Победитель: единственный лидер; ничья — случайный из лидеров; голосов нет — первый предложенный;
     * вариантов нет — null.
     */
    public static String winner(Map<String, Integer> counts, List<String> offered, Random rnd) {
        if (offered == null || offered.isEmpty()) return null;
        List<String> top = leaders(counts, offered);
        if (top.isEmpty()) return offered.get(0);
        if (top.size() == 1) return top.get(0);
        return top.get((rnd == null ? new Random() : rnd).nextInt(top.size()));
    }
}
