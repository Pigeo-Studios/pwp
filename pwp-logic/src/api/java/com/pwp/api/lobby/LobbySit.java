package com.pwp.api.lobby;

/**
 * «Сесть» в лобби ({@code docs/rules/lobby.md}): всем игрокам, без перезарядки. ПКМ пустой рукой по ступеньке или
 * нижней плите — сесть на неё; клавиша «Сесть» — сесть там, где стоишь (на ступеньке/плите под ногами — на неё), повторно
 * или Shift — встать. Сиденье — невидимая стойка-маркер под игроком; мир не меняется.
 */
public final class LobbySit {
    private LobbySit() {}

    /**
     * На сколько сиденье ниже поверхности: у сидящего игрока низ бедра на 0,24 блока выше сиденья (смещение седока
     * −0,35, тазобедренный шарнир модели +0,70, полтолщины ноги −0,12), так бёдра ложатся ровно на поверхность.
     */
    public static final double THIGH_DROP = 0.24;

    /** Дальше от игрока (до центра блока) — ПКМ по ступеньке не сажает. */
    public static final double MAX_REACH = 3.5;

    /** Причина отказа; {@link #OK} — можно садиться. */
    public enum Deny {
        OK,
        /** Не на земле (в воздухе, в воде, летит) — садиться некуда. */
        NOT_GROUNDED,
        /** Место уже занято другим сидящим. */
        TAKEN,
        /** Мёртв, наблюдатель, спит или уже сидит в чём-то — молча (заведомо не к месту). */
        BUSY
    }

    /** Высота сиденья для поверхности на высоте {@code surfaceY}. */
    public static double seatY(double surfaceY) {
        return surfaceY - THIGH_DROP;
    }

    /**
     * Можно ли сесть.
     *
     * @param onBlock садится на ступеньку/плиту по ПКМ (тогда «на земле» не нужно — до неё дотянулся)
     */
    public static Deny check(
            boolean alive,
            boolean spectator,
            boolean riding,
            boolean sleeping,
            boolean grounded,
            boolean onBlock,
            boolean taken) {
        if (!alive || spectator || riding || sleeping) return Deny.BUSY;
        if (!onBlock && !grounded) return Deny.NOT_GROUNDED;
        if (taken) return Deny.TAKEN;
        return Deny.OK;
    }

    /** Достаёт ли игрок до блока, центр которого на расстоянии² {@code distSq}. */
    public static boolean inReach(double distSq) {
        return distSq <= MAX_REACH * MAX_REACH;
    }
}
