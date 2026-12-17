package com.pigeostudios.pwp.warfare.duel;

/**
 * Одна дуэль в комнатке: раунды, счёт, кто победил. Без Minecraft — сервер ({@code DuelService}) кормит её тиками,
 * «убит» и «сдался/ушёл», а по событиям {@link Event} ставит игроков, выдаёт кит, показывает титры.
 *
 * <pre>
 * COUNTDOWN (3 с, стоят на местах) → FIGHT (урон только между двумя) → ROUND_END (3 с) → COUNTDOWN …
 *                                                       └ серия решена / раунды кончились → RESULT (5 с) → DONE
 * </pre>
 *
 * Раунд кончается смертью (очко другому) или временем: у кого больше доля здоровья — тому очко, разница меньше
 * {@link DuelRules#HP_TIE} — ничья без очка. Серия — до {@link DuelRules.Settings#wins()} побед; раундов не больше
 * {@link DuelRules.Settings#maxRounds()}: кончились — побеждает ведущий по счёту, при равном — ничья. Сдался, вышел из
 * комнатки или с сервера — поражение сразу (как на Rust-дуэлях).
 */
public final class DuelMatch {
    public enum Phase {
        COUNTDOWN,
        FIGHT,
        ROUND_END,
        RESULT,
        DONE
    }

    /** Чей раунд или серия: игрок A, игрок B, ничья. */
    public enum Side {
        A,
        B,
        DRAW
    }

    /** Что сделать серверу на этом тике. */
    public enum Event {
        /** Новый раунд: на места, кит заново, здоровье полное. */
        ROUND_START,
        /** Отсчёт кончился — бой. */
        FIGHT,
        /** Раунд кончился (итог — {@link #lastRound()}). */
        ROUND_END,
        /** Серия решена (итог — {@link #winner()}). */
        RESULT,
        /** Итог показан — вернуть обоих в хаб, освободить комнату. */
        DONE
    }

    private final String a;
    private final String b;
    private final DuelRules.Settings settings;
    private Phase phase = Phase.COUNTDOWN;
    private long phaseUntil;
    private int round = 1;
    private int scoreA;
    private int scoreB;
    private Side lastRound;
    private boolean lastByTime;
    private Side winner;
    private boolean forfeit;

    private DuelMatch(String a, String b, DuelRules.Settings settings, long now) {
        this.a = a;
        this.b = b;
        this.settings = settings;
        this.phaseUntil = now + DuelRules.COUNTDOWN_TICKS;
    }

    /** Дуэль началась: первый раунд, отсчёт. Сервер сразу делает то же, что на {@link Event#ROUND_START}. */
    public static DuelMatch start(String a, String b, DuelRules.Settings settings, long now) {
        if (a == null || b == null || a.equals(b)) throw new IllegalArgumentException("дуэль — двое разных");
        return new DuelMatch(a, b, settings, now);
    }

    /** Ход времени: смена фазы, если подошёл её срок, иначе null. {@code hpA}/{@code hpB} — доля здоровья 0..1. */
    public Event tick(long now, double hpA, double hpB) {
        switch (phase) {
            case COUNTDOWN -> {
                if (now < phaseUntil) return null;
                phase = Phase.FIGHT;
                phaseUntil = now + settings.roundTicks();
                return Event.FIGHT;
            }
            case FIGHT -> {
                if (now < phaseUntil) return null;
                double d = hpA - hpB;
                Side s = Math.abs(d) < DuelRules.HP_TIE ? Side.DRAW : d > 0 ? Side.A : Side.B;
                return endRound(s, true, now);
            }
            case ROUND_END -> {
                if (now < phaseUntil) return null;
                round++;
                phase = Phase.COUNTDOWN;
                phaseUntil = now + DuelRules.COUNTDOWN_TICKS;
                return Event.ROUND_START;
            }
            case RESULT -> {
                if (now < phaseUntil) return null;
                phase = Phase.DONE;
                return Event.DONE;
            }
            default -> {
                return null;
            }
        }
    }

    /** Игрок {@code who} «убит» (смерть ненастоящая): очко другому. Не в бою — ничего (null). */
    public Event killed(String who, long now) {
        if (phase != Phase.FIGHT || !has(who)) return null;
        return endRound(who.equals(a) ? Side.B : Side.A, false, now);
    }

    /** Сдался, ушёл из комнатки или с сервера: поражение серии сразу. Уже решено — null. */
    public Event forfeit(String who, long now) {
        if (!has(who) || phase == Phase.RESULT || phase == Phase.DONE) return null;
        forfeit = true;
        winner = who.equals(a) ? Side.B : Side.A;
        phase = Phase.RESULT;
        phaseUntil = now + DuelRules.RESULT_TICKS;
        return Event.RESULT;
    }

    private Event endRound(Side s, boolean byTime, long now) {
        lastRound = s;
        lastByTime = byTime;
        if (s == Side.A) scoreA++;
        if (s == Side.B) scoreB++;
        if (scoreA >= settings.wins() || scoreB >= settings.wins()) {
            winner = scoreA >= settings.wins() ? Side.A : Side.B;
        } else if (round >= settings.maxRounds()) {
            winner = scoreA == scoreB ? Side.DRAW : scoreA > scoreB ? Side.A : Side.B;
        }
        if (winner != null) {
            phase = Phase.RESULT;
            phaseUntil = now + DuelRules.RESULT_TICKS;
            return Event.RESULT;
        }
        phase = Phase.ROUND_END;
        phaseUntil = now + DuelRules.ROUND_END_TICKS;
        return Event.ROUND_END;
    }

    /** Урон между двумя сейчас проходит. */
    public boolean fighting() {
        return phase == Phase.FIGHT;
    }

    public boolean has(String who) {
        return a.equals(who) || b.equals(who);
    }

    /** Соперник {@code who}; не участник — null. */
    public String opponent(String who) {
        if (a.equals(who)) return b;
        if (b.equals(who)) return a;
        return null;
    }

    /** Сторона игрока: A или B; не участник — null. */
    public Side sideOf(String who) {
        if (a.equals(who)) return Side.A;
        if (b.equals(who)) return Side.B;
        return null;
    }

    /** Игрок стороны (A/B); ничья — null. */
    public String player(Side s) {
        return s == Side.A ? a : s == Side.B ? b : null;
    }

    public String a() {
        return a;
    }

    public String b() {
        return b;
    }

    public DuelRules.Settings settings() {
        return settings;
    }

    public Phase phase() {
        return phase;
    }

    public long phaseUntil() {
        return phaseUntil;
    }

    public int round() {
        return round;
    }

    public int scoreA() {
        return scoreA;
    }

    public int scoreB() {
        return scoreB;
    }

    /** Счёт глазами игрока {@code who}: {свои, чужие}. */
    public int[] score(String who) {
        return b.equals(who) ? new int[] {scoreB, scoreA} : new int[] {scoreA, scoreB};
    }

    /** Итог последнего раунда (null — ещё не было). */
    public Side lastRound() {
        return lastRound;
    }

    /** Последний раунд кончился по времени. */
    public boolean lastByTime() {
        return lastByTime;
    }

    /** Итог серии (null — не решена). */
    public Side winner() {
        return winner;
    }

    /** Серия кончилась сдачей или уходом. */
    public boolean forfeited() {
        return forfeit;
    }
}
