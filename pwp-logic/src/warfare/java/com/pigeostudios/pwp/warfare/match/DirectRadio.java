package com.pigeostudios.pwp.warfare.match;

/**
 * Прямая рация командира отряда, как в Squad: нампад 1–9 — командиру отряда с этим номером, нампад 0 — командиру
 * команды. Говорит только командир отряда (не звена); слышит один адресат. Номер на клавише — номер отряда, как он
 * показан игроку; в пакете — id отряда или {@link #COMMANDER}.
 */
public final class DirectRadio {
    private DirectRadio() {}

    /** Прямой канал выключен. */
    public static final int OFF = 0;
    /** Адресат — командир команды (нампад 0). */
    public static final int COMMANDER = -1;
    /** Клавиш прямой связи: 0 — командир, 1–9 — отряды. */
    public static final int KEYS = 10;

    /** Значение пакета допустимо (id отряда, {@link #OFF} или {@link #COMMANDER}). */
    public static boolean validTarget(int target) {
        return target >= COMMANDER && target <= 10_000;
    }

    /** Можно ли говорить по прямому каналу: только командир отряда и не самому себе. */
    public static boolean allowed(boolean squadLeader, int ownSquadId, int targetSquadId) {
        return squadLeader && targetSquadId > 0 && targetSquadId != ownSquadId;
    }
}
