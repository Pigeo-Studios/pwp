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
}
