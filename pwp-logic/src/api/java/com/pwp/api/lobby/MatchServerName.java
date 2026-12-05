package com.pwp.api.lobby;

/**
 * Имя матч-сервера в heartbeat — имя его папки ({@code match_07}), по нему core и лобби понимают номер матча.
 */
public final class MatchServerName {
    private static final String PREFIX = "match_";

    private MatchServerName() {}

    /** Имя для heartbeat по имени папки: приставка {@code match_} добавляется, только если её ещё нет. */
    public static String of(String dirName) {
        return dirName.startsWith(PREFIX) ? dirName : PREFIX + dirName;
    }

    /** Номер матча лобби по имени сервера ({@code match_07} → 7); не матч или непонятное имя — -1. */
    public static int id(String server) {
        if (server == null || !server.startsWith(PREFIX)) return -1;
        try {
            return Integer.parseInt(server.substring(PREFIX.length()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
