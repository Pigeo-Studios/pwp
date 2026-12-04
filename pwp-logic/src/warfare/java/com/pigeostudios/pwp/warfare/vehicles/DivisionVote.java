package com.pigeostudios.pwp.warfare.vehicles;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Голосование команды за дивизию перед боем: кто победил. */
public final class DivisionVote {
    private DivisionVote() {}

    /** Сколько длится голосование, секунд (раньше кончится, если начнётся отсчёт боя). */
    public static final int SECONDS = 90;

    /** Голосовать есть за что: выбор не задан админом или лобби и вариантов хотя бы два. */
    public static boolean needed(boolean autoChosen, int candidates) {
        return autoChosen && candidates >= 2;
    }

    /**
     * Победитель: больше всего голосов; при равенстве и без голосов — {@code fallback} (уже выпавшая случайно),
     * если он среди равных, иначе случайный из равных. Голоса за чужие id не считаются.
     */
    public static String winner(List<String> candidates, Collection<String> votes, String fallback, Random rng) {
        if (candidates == null || candidates.isEmpty()) return fallback;
        Map<String, Integer> count = count(candidates, votes);
        int best = 0;
        for (int n : count.values()) best = Math.max(best, n);
        List<String> leaders = new ArrayList<>();
        for (String id : candidates) if (count.get(id) == best) leaders.add(id);
        if (leaders.contains(fallback)) return fallback;
        return leaders.get(rng.nextInt(leaders.size()));
    }

    /** Голоса по вариантам (у каждого варианта есть запись, хоть и нулевая). */
    public static Map<String, Integer> count(List<String> candidates, Collection<String> votes) {
        Map<String, Integer> count = new HashMap<>();
        for (String id : candidates) count.put(id, 0);
        for (String v : votes) count.computeIfPresent(v, (k, n) -> n + 1);
        return count;
    }
}
