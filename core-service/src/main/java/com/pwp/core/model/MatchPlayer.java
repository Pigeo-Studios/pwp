package com.pwp.core.model;

public class MatchPlayer {
    public String uuid;
    public String team;
    public int kills;
    public int deaths;
    public int assists;
    public int score;
    public int vehicleKills;
    public int captures;
    public int revives;
    public int shotsFired;
    public int shotsHit;
    public double damageDealt;
    public double healingDone;
    public int suppliesDelivered;
    public double longestKill;
    public String role;
    public int squadId;
    public boolean wasSquadLeader;
    public int vehiclesDestroyed;
    public int airVehiclesDestroyed;
    public int headshots;
    /** Очки подвоза и стройки по ScoreRules (сервер матча) — для задания недели «логистика». */
    public int logisticsPoints;
    /** Секунды живым на каждой роли за матч (ключ — {@code RoleRank.roleKey}) — ранги ролей; боты не шлют. */
    public java.util.Map<String, Long> roleSeconds;
    /** Болванчик ({@code Bots.isBot}): праздничной валюты и наград не получает. Старые моды не шлют — false. */
    public boolean bot;

    // ── Счётчики матча, которые мод считает с этапа 5 (командная игра — правила TeamPlay/ScoreRules в pwp-logic).
    // Старый мод их не шлёт — Gson оставляет 0. Колонки match_players — MatchPlayerColumns. Читают их начисления
    // по записи матча (QuestService, праздничная валюта) прямо из MatchResult, без запроса в БД.

    public int teamKills;
    public int bestKillStreak;
    /** Время живым за матч, миллисекунды (как {@code player_stats.survival_time}). */
    public long survivalTime;
    /** Отряд, которым игрок командовал последним (0 — не был лидером). */
    public int ledSquad;
    /** Тики работы лопатой на достроенных постройках ({@code BuildCredit}). */
    public int buildTicks;
    /** Построенные ФОБы (радио). */
    public int fobsBuilt;
    /** Поставленные ралли. */
    public int ralliesPlaced;
    /** Союзники, возродившиеся на ФОБе/ралли игрока. */
    public int spawnsOn;
    /** Разрушенные вражеские ФОБы. */
    public int fobKills;
    /** Разрушенные вражеские ралли. */
    public int rallyKills;
    /** Защита своей точки (убийство у своей точки). */
    public int defends;
    /** Подвоз союзников техникой. */
    public int transports;
    /** Помощь в уничтожении техники. */
    public int vehicleAssists;
}
