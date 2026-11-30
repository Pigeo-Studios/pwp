package com.pwp.core.api;

/**
 * Какие heartbeat показывать игрокам как «идущий бой» (сайт {@code /public/online}, {@code /public/seeding}).
 *
 * <ul>
 *   <li>Лобби (шлёт пороги сбора — {@code seedingBelow}) кладёт в свой heartbeat данные идущего матча для
 *       админ-статуса; на сайте это не второй бой, а карточка «Лобби» без карты и тикетов.
 *   <li>Запасной матч-сервер в предпрогреве (стадия {@code AWAITING_SETTINGS}/{@code ERROR}, настройки лобби не
 *       применены) — не бой: карта и режим у него из map_config по умолчанию. Скрыт.
 * </ul>
 */
final class PublicServerView {
    private PublicServerView() {}

    /** Heartbeat лобби: только оно шлёт пороги сбора игроков. */
    static boolean isLobby(Integer seedingBelow) {
        return seedingBelow != null;
    }

    /** Предпрогретый сервер ждёт настроек лобби — матча на нём ещё нет. Старые серверы без стадии — не запас. */
    static boolean isReserve(String prepStage, boolean settingsApplied) {
        return prepStage != null && !prepStage.isEmpty() && !settingsApplied;
    }
}
