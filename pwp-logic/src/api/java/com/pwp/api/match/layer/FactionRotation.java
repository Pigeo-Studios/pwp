package com.pwp.api.match.layer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Фракции без повторов (как в Squad 10.3): фракция, сыгранная в последних {@link #NO_REPEAT} раундах, в голосование
 * за стороны не попадает, если вариантов хватает; не хватает — запрет ослабляется по одному раунду (сначала забывается
 * самый старый), пока вариантов не станет достаточно. История — {@code config/pwp-layers.json → factionHistory}
 * (новые первыми, по две фракции на раунд).
 */
public final class FactionRotation {
    private FactionRotation() {}

    /** Сколько раундов фракция не повторяется. */
    public static final int NO_REPEAT = 5;
    /** Фракций в раунде (синие и красные). */
    public static final int PER_ROUND = 2;
    /** Сколько фракций помнит история. */
    public static final int HISTORY = NO_REPEAT * PER_ROUND;
    /** Вариантов в голосовании за стороны (по три на команду, {@code FactionVotingManager}). */
    public static final int VOTE_SLOTS = 6;

    /**
     * Варианты голосования из {@code available} (порядок сохраняется): без фракций последних раундов, но не меньше
     * {@code need} (больше, чем есть, не бывает). {@code recent} — история, новые первыми.
     */
    public static List<String> fresh(List<String> available, List<String> recent, int need) {
        List<String> all = available == null ? List.of() : available;
        List<String> hist = recent == null ? List.of() : recent;
        int want = Math.min(Math.max(0, need), all.size());
        for (int rounds = Math.min(NO_REPEAT, (hist.size() + PER_ROUND - 1) / PER_ROUND); rounds > 0; rounds--) {
            List<String> skip = hist.subList(0, Math.min(hist.size(), rounds * PER_ROUND));
            List<String> out = new ArrayList<>();
            for (String f : all) if (!containsIgnoreCase(skip, f)) out.add(f);
            if (out.size() >= want) return List.copyOf(out);
        }
        return List.copyOf(all);
    }

    /** То же для голосования за стороны: нужно {@link #VOTE_SLOTS} вариантов. */
    public static List<String> forVote(List<String> available, List<String> recent) {
        return fresh(available, recent, VOTE_SLOTS);
    }

    /** История после раунда: синие и красные первыми, не длиннее {@link #HISTORY}. */
    public static List<String> remember(List<String> recent, String blue, String red) {
        List<String> out = new ArrayList<>();
        for (String f : new String[] {blue, red}) {
            if (f != null && !f.isBlank()) out.add(f.trim().toLowerCase(Locale.ROOT));
        }
        if (recent != null) {
            for (String s : recent) {
                if (out.size() >= HISTORY) break;
                if (s != null && !s.isBlank()) out.add(s);
            }
        }
        return List.copyOf(out);
    }

    private static boolean containsIgnoreCase(List<String> list, String v) {
        for (String s : list) if (s != null && s.equalsIgnoreCase(v)) return true;
        return false;
    }
}
