package com.pigeostudios.pwp.warfare.match;

/**
 * Выход с сервера посреди боя (как в Squad, анти-абуз перезахода): вышел живым или в ноке — это смерть с потерей тикета,
 * при возврате — экран смерти и деплой, как после обычной смерти. Раньше перезаход «спасал» от добивания и сохранял кит.
 */
public final class LeaveRules {
    private LeaveRules() {}

    /**
     * @param battle бой идёт (не ожидание, не после победы)
     * @param returningToLobby сервер переводит всех в лобби (конец матча) — это не выход игрока
     * @param alive игрок жив (или в ноке)
     * @param observer наблюдатель/творческий режим
     * @param teamMember игрок в синей или красной команде
     * @param inOwnMain в своём мейне — там не убивают, абуза нет
     */
    public static boolean countsAsDeath(
            boolean battle,
            boolean returningToLobby,
            boolean alive,
            boolean observer,
            boolean teamMember,
            boolean inOwnMain) {
        return battle && !returningToLobby && alive && !observer && teamMember && !inOwnMain;
    }
}
