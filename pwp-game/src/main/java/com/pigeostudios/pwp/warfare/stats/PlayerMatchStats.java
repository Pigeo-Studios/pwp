package com.pigeostudios.pwp.warfare.stats;

import com.pigeostudios.pwp.warfare.match.RoleTime;
import com.pigeostudios.pwp.warfare.match.ScoreRules;
import com.pigeostudios.pwp.warfare.match.XpRules;

/**
 * Счётчики игрока за матч. Очков здесь нет: счёт — функция счётчиков {@link ScoreRules#score} (табло, итоги, XP), см.
 * {@link #score()}.
 */
public class PlayerMatchStats {

    public String uuid;
    public String nickname;
    public String team;

    public int kills;
    public int deaths;

    public int vehicleKills;
    public int captures;
    public int revives;
    public int assists;
    public double damageDealt;
    /** HP, реально восстановленные раненым союзникам ({@code HealCredit}). */
    public double healingDone;
    /** Засчитанный подвоз в свой ФОБ ({@code SupplyCredit}: взятое с ФОБа не считается). */
    public int suppliesDelivered;
    /** Тики работы лопатой на достроенных постройках ({@code BuildCredit}). */
    public int buildTicks;

    public double longestKill;

    /** Роль при первом появлении в матче; в итоги уходит {@link #finalRole()} — где играл дольше. */
    public String role;

    public int squadId;
    public boolean wasSquadLeader;
    /** Отряд, которым игрок командовал последним (0 — не был лидером): «лучший лидер» на итогах. */
    public int ledSquad;

    public int killStreak;
    public int bestKillStreak;

    public long lastKillTime;

    public int vehiclesDestroyed;
    public int airVehiclesDestroyed;
    public int teamKills;
    // командная игра (фича 1 AAS): штуки, очки — ScoreRules
    public int fobsBuilt;
    public int ralliesPlaced;
    public int spawnsOn;
    public int fobKills;
    public int rallyKills;
    public int defends;
    public int transports;
    public int vehicleAssists;

    public long survivalTime;

    /** Секунды живым по ролям (сэмплер {@link MatchStatsTracker#tick}). */
    final RoleTime roleTime = new RoleTime();

    /** Сколько очков по категориям уже показано во «+XP». */
    final XpRules.Feed feed = new XpRules.Feed();

    /** Есть непоказанное лечение (плашка — раз в {@link XpRules#HEAL_TOAST_TICKS}). */
    boolean healPending;

    public PlayerMatchStats(String uuid, String nickname, String team) {
        this.uuid = uuid;
        this.nickname = nickname;
        this.team = team;
    }

    public void recordKill() {
        kills++;
        killStreak++;
        if (killStreak > bestKillStreak) bestKillStreak = killStreak;
    }

    public void recordDeath() {
        deaths++;
        killStreak = 0;
    }

    public void recordCapture() {
        captures++;
    }

    public void recordRevive() {
        revives++;
    }

    public void recordVehicleKill() {
        vehicleKills++;
    }

    public void recordDamage(double dmg) {
        damageDealt += dmg;
    }

    public void recordVehicleDestroyed(boolean isAir) {
        vehiclesDestroyed++;
        if (isAir) airVehiclesDestroyed++;
    }

    public void recordTeamKillStat() {
        teamKills++;
    }

    /** Счётчики для {@link ScoreRules}: убийства врагов — свои и техникой. */
    public ScoreRules.Counters counters() {
        return new ScoreRules.Counters(
                kills + vehicleKills,
                assists,
                revives,
                captures,
                vehiclesDestroyed,
                suppliesDelivered,
                healingDone,
                buildTicks,
                teamKills,
                new ScoreRules.TeamCounts(
                        fobsBuilt, ralliesPlaced, spawnsOn, fobKills, rallyKills, defends, transports, vehicleAssists));
    }

    /** Очки матча — одна формула для табло, итогов и XP. */
    public int score() {
        return ScoreRules.score(counters());
    }

    /** Очки логистики (подвоз + стройка, {@link ScoreRules}) — «лучший логист» и задание недели. */
    public int logisticsPoints() {
        return com.pigeostudios.pwp.warfare.match.MatchHighlights.logisticsPoints(suppliesDelivered, buildTicks);
    }

    /** Роль, на которой игрок провёл больше всего времени живым; нет данных — роль при входе. */
    public String finalRole() {
        return roleTime.longest(role != null ? role : "");
    }
}
