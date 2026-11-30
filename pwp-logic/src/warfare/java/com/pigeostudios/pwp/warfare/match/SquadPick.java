package com.pigeostudios.pwp.warfare.match;

import java.util.List;

/**
 * «Быстро в отряд» (этап 5 беты): новичок вступает в уже открытый отряд своей команды, а свой создаёт, только если
 * вступить некуда — как авто-вступление в Squad. Создавший отряд становится лидером и берёт роль лидера
 * ({@link KitLimits#leaderKit}).
 */
public final class SquadPick {
    /** Мест в отряде (как в Squad). */
    public static final int MAX_MEMBERS = 9;

    private SquadPick() {}

    /**
     * Отряд-кандидат.
     *
     * @param sameTeam отряд команды игрока
     * @param sameDimension в измерении игрока (или без измерения)
     */
    public record Squad(int id, boolean sameTeam, boolean sameDimension, boolean locked, int members) {}

    /** id отряда для вступления или -1 — вступить некуда, создать свой. Из подходящих — самый ранний (меньший id). */
    public static int pick(List<Squad> squads) {
        int best = -1;
        for (Squad s : squads) {
            if (!s.sameTeam() || !s.sameDimension() || s.locked() || s.members() >= MAX_MEMBERS) continue;
            if (best < 0 || s.id() < best) best = s.id();
        }
        return best;
    }
}
