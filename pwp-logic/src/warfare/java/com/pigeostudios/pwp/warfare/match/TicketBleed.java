package com.pigeostudios.pwp.warfare.match;

import com.pwp.api.match.GameModes;

/**
 * Убыль тикетов от точек (раз в 2 с по тикету).
 *
 * <ul>
 *   <li>Режимы со свободным порядком точек («Плацдарм», «Стычка»): команда, держащая больше точек, отнимает тикеты у
 *       другой — как в Squad (больше флагов — у врага тают тикеты). Раньше здесь работало правило AAS, и
 *       «держите больше точек» из описания режима не работало: при 2:1 никто не терял.
 *   <li>AAS/RAAS — прежнее правило (без изменений): команда без точек теряет, если у врага все точки, кроме
 *       одной (нейтральной).
 *   <li>Invasion, «Стрельбище», «Разминка» — убыли нет.
 * </ul>
 */
public final class TicketBleed {
    public enum Side {
        NONE,
        BLUE,
        RED
    }

    private TicketBleed() {}

    /** Какая команда теряет тикеты. */
    public static Side bleeding(String modeId, int blueOwned, int redOwned, int totalPoints) {
        if (totalPoints <= 0 || GameModes.isUnscored(modeId)) return Side.NONE;
        GameModes.Mode mode = GameModes.orAas(modeId);
        switch (mode.order()) {
            case DEFEND:
                return Side.NONE;
            case FREE:
                if (blueOwned > redOwned) return Side.RED;
                if (redOwned > blueOwned) return Side.BLUE;
                return Side.NONE;
            default:
                if (blueOwned == 0 && redOwned >= totalPoints - 1) return Side.BLUE;
                if (redOwned == 0 && blueOwned >= totalPoints - 1) return Side.RED;
                return Side.NONE;
        }
    }
}
