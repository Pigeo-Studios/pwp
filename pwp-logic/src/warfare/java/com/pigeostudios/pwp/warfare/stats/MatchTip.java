package com.pigeostudios.pwp.warfare.stats;

import java.util.Locale;

/**
 * Одна строка «что делать лучше» на экране итогов ({@code VictoryScreen}) — по своим данным матча, которые уже есть
 * на клиенте (пакет итогов и тип {@code matchSummary}): очки, убийства, смерти, подъёмы, захваты, защита точки,
 * был ли в отряде к концу боя, попал ли в «лучшие по ролям». Новых данных ради совета не заводим.
 *
 * <p>Порядок правил: короткий/пустой бой — без совета; хорошо сыграл — похвала (не учим того, кто и так молодец);
 * дальше — самое важное для командной игры: отряд, подъём раненых, точки, «не бегай один».
 */
public final class MatchTip {
    private MatchTip() {}

    /** Совет; {@link #id()} — хвост ключа lang {@code pwp_ui_game.victory.tip.<id>}. */
    public enum Tip {
        NONE,
        /** Хорошо сыграл. */
        PRAISE,
        /** Кончил бой без отряда — в отряде ралли, лидер и рация. */
        JOIN_SQUAD,
        /** Часто погибал и ни разу не поднял — бинтом поднимает любой боец. */
        REVIVE,
        /** Ни захвата, ни защиты точки — тикеты команде дают точки. */
        OBJECTIVE,
        /** Погибал много и почти без размена — держись отряда. */
        STICK_TOGETHER;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Бой короче — судить не по чему (досрочный конец, зашёл под конец). */
    public static final int MIN_DURATION_SEC = 180;
    /** Очков за матч не меньше — похвала (для масштаба: убийство 10, захват 25). */
    public static final long GOOD_SCORE = 300;
    /** Смертей не меньше (и ни одного подъёма) — совет поднимать бинтом. */
    public static final int REVIVE_DEATHS = 4;
    /** Смертей не меньше и вдвое больше убийств — совет держаться отряда. */
    public static final int STICK_DEATHS = 8;

    /**
     * Свои данные матча.
     *
     * @param durationSec длительность боя
     * @param score очки за матч ({@code ScoreRules})
     * @param kills убийства (с техникой)
     * @param deaths смерти
     * @param revives подъёмы раненых
     * @param captures захваты точек
     * @param defends засчитанная защита точки
     * @param inSquad в отряде к концу боя
     * @param best попал в «лучшие по ролям»
     */
    public record Stats(
            int durationSec,
            long score,
            int kills,
            int deaths,
            int revives,
            int captures,
            int defends,
            boolean inSquad,
            boolean best) {}

    public static Tip choose(Stats s) {
        if (s == null || s.durationSec() < MIN_DURATION_SEC) return Tip.NONE;
        // ничего не делал (наблюдатель, AFK) — совет не к месту
        if (s.score() <= 0 && s.kills() <= 0 && s.deaths() <= 0) return Tip.NONE;
        if (s.best() || s.score() >= GOOD_SCORE) return Tip.PRAISE;
        if (!s.inSquad()) return Tip.JOIN_SQUAD;
        if (s.deaths() >= REVIVE_DEATHS && s.revives() <= 0) return Tip.REVIVE;
        if (s.captures() <= 0 && s.defends() <= 0) return Tip.OBJECTIVE;
        if (s.deaths() >= STICK_DEATHS && s.deaths() > 2 * Math.max(0, s.kills())) return Tip.STICK_TOGETHER;
        return Tip.NONE;
    }
}
