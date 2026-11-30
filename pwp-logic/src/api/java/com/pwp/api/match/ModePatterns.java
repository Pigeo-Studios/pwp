package com.pwp.api.match;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Выбор паттерна точек ({@code map_config.capturePointPatterns}) на матч. Режим может закрепить за собой паттерн
 * ({@code modes.<режим>.pattern}: малый участок «Плацдарм», одна точка «Разминки») — такой паттерн занят: обычные
 * режимы его случайно не получают (иначе AAS на 80 человек мог выпасть на участок «Плацдарм»).
 */
public final class ModePatterns {
    private ModePatterns() {}

    /**
     * @param modeId режим матча
     * @param patternNames имена паттернов карты по порядку (null-имя — паттерн без имени)
     * @param modePatterns режим → имя его паттерна (только режимы, объявившие {@code pattern})
     * @return индекс паттерна или -1 — паттерна нет, точки берутся из {@code capturePoints}
     */
    public static int choose(String modeId, List<String> patternNames, Map<String, String> modePatterns, Random rnd) {
        if (patternNames == null || patternNames.isEmpty()) return -1;
        String own = ownPattern(modeId, modePatterns);
        if (own != null) {
            for (int i = 0; i < patternNames.size(); i++) if (own.equalsIgnoreCase(patternNames.get(i))) return i;
        }
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < patternNames.size(); i++) {
            if (!reserved(patternNames.get(i), modePatterns.values())) free.add(i);
        }
        return free.isEmpty() ? -1 : free.get(rnd.nextInt(free.size()));
    }

    /** Имя паттерна, закреплённого за режимом; null — режим своего паттерна не объявил. */
    public static String ownPattern(String modeId, Map<String, String> modePatterns) {
        if (modeId == null || modePatterns == null) return null;
        for (var e : modePatterns.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(modeId.trim()) && e.getValue() != null) {
                return e.getValue();
            }
        }
        return null;
    }

    private static boolean reserved(String name, Collection<String> taken) {
        if (name == null) return false;
        for (String t : taken) if (name.equalsIgnoreCase(t)) return true;
        return false;
    }
}
