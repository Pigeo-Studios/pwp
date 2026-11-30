package com.pigeostudios.pwp.warfare.match;

import java.util.List;

/**
 * Звенья отряда (Браво/Чарли): кому переходит звено, когда его командир ушёл из отряда, был исключён или сам стал
 * командиром отряда. Как в Squad: звено не распускается, командование берёт следующий боец этого звена по порядку
 * вступления; если в звене никого не осталось — звено без командира, бойцы остаются в нём.
 */
public final class FireteamRules {
    private FireteamRules() {}

    /**
     * Новый командир звена или {@code null}, если передавать некому.
     *
     * @param members бойцы звена по порядку вступления (командир звена тоже в списке)
     * @param gone кто уходит с поста командира звена
     * @param squadLeader командир отряда — он командиром звена не бывает
     */
    public static String nextLeader(List<String> members, String gone, String squadLeader) {
        if (members == null) return null;
        for (String m : members) {
            if (m == null || m.isEmpty()) continue;
            if (m.equals(gone) || m.equals(squadLeader)) continue;
            return m;
        }
        return null;
    }
}
