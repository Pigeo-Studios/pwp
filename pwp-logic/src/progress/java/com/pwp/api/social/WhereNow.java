package com.pwp.api.social;

import java.util.Locale;

/**
 * Где человек сейчас — одно правило на игру, core, сайт и лаунчер (волна 3Б, шаг L). Места: не в сети, в лаунчере,
 * на сайте, в лобби, в бою (игра важнее: в игре и с открытым лаунчером — «в игре»). Кто что видит:
 * <ul>
 *   <li>сам, друзья, соклановцы, участники пати ({@link Viewer#CLOSE}) — место, в бою — карта и режим;
 *   <li>остальные — только «в сети / не в сети» ({@link Status#ONLINE}), ни лобби, ни боя, ни карты.
 * </ul>
 * Место в бою (позиция, отряд, команда) этим путём не уходит никому — только «в бою» и карта своим.
 */
public final class WhereNow {
    /** Порядок — на проводе по имени; {@code ONLINE} — грубое «в сети» для чужих. */
    public enum Status {
        OFFLINE,
        ONLINE,
        LAUNCHER,
        SITE,
        LOBBY,
        MATCH
    }

    /** Кто смотрит. */
    public enum Viewer {
        CLOSE,
        OTHER
    }

    private WhereNow() {}

    /**
     * Место по источникам: игра ({@code inGame}: null — не в игре, true — лобби, false — матч) важнее приложения
     * ({@code app}: {@code LAUNCHER}/{@code SITE}/null).
     */
    public static Status of(Boolean inGameLobby, String app) {
        if (inGameLobby != null) return inGameLobby ? Status.LOBBY : Status.MATCH;
        if ("LAUNCHER".equalsIgnoreCase(app)) return Status.LAUNCHER;
        if ("SITE".equalsIgnoreCase(app)) return Status.SITE;
        return Status.OFFLINE;
    }

    /** Что показать смотрящему. */
    public static Status shown(Status actual, Viewer viewer) {
        if (actual == null) return Status.OFFLINE;
        if (viewer == Viewer.CLOSE) return actual;
        return actual == Status.OFFLINE ? Status.OFFLINE : Status.ONLINE;
    }

    /** Карта и режим боя — только своим и только в бою. */
    public static boolean showsMatchDetails(Status actual, Viewer viewer) {
        return viewer == Viewer.CLOSE && actual == Status.MATCH;
    }

    public static boolean online(Status s) {
        return s != null && s != Status.OFFLINE;
    }

    /** Можно звать (в пати, написать и ждать ответа сразу): в сети и не в бою. */
    public static boolean free(Status s) {
        return s == Status.LOBBY || s == Status.LAUNCHER || s == Status.SITE || s == Status.ONLINE;
    }

    /** Форма точки статуса ({@code UIStatus} в игре, тот же вид на сайте и в лаунчере): ONLINE / BUSY / OFFLINE. */
    public static String dot(Status s) {
        if (s == Status.MATCH) return "BUSY";
        return online(s) ? "ONLINE" : "OFFLINE";
    }

    /** Строка с провода; неизвестное и пустое — «не в сети». */
    public static Status parse(String s) {
        if (s == null || s.isEmpty()) return Status.OFFLINE;
        try {
            return Status.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Status.OFFLINE;
        }
    }
}
