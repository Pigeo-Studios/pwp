package com.pwp.api.holiday;

import java.util.Locale;

/**
 * Праздничная валюта за матч ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.2): участие + очки {@code ScoreRules} + командные
 * дела + исход, с потолком за матч и за день. Убийства отдельно не доплачиваются (они уже в очках): валюта поощряет
 * командную игру. Все дела уже защищены от фарма на сервере матча ({@code HealCredit}, {@code SupplyCredit},
 * {@code BuildCredit}, кулдауны {@code TeamPlay}). Считает core при записи матча; боты сюда не попадают (core
 * отсеивает {@code BOT_NN}).
 */
public final class EventTokens {
    private EventTokens() {}

    /** Настройки (поле {@code tokens} в config события; 0/отсутствие — значение по умолчанию). */
    public record Config(
            int participation,
            int minParticipationSeconds,
            int minScore,
            int pointsPerToken,
            int deedCap,
            int supplyUnitsPerDeed,
            int win,
            int loss,
            int perMatchCap,
            int perDayCap,
            double warmupFactor) {

        public static final Config DEFAULT = new Config(5, 600, 10, 20, 10, 500, 3, 1, 30, 75, 0.5);

        /** Пустые поля (0 или меньше) — по умолчанию; {@code warmupFactor} — в [0, 1]. */
        public Config normalized() {
            Config d = DEFAULT;
            return new Config(
                    or(participation, d.participation),
                    or(minParticipationSeconds, d.minParticipationSeconds),
                    or(minScore, d.minScore),
                    or(pointsPerToken, d.pointsPerToken),
                    or(deedCap, d.deedCap),
                    or(supplyUnitsPerDeed, d.supplyUnitsPerDeed),
                    or(win, d.win),
                    or(loss, d.loss),
                    or(perMatchCap, d.perMatchCap),
                    or(perDayCap, d.perDayCap),
                    warmupFactor <= 0 || warmupFactor > 1 ? d.warmupFactor : warmupFactor);
        }

        private static int or(int v, int d) {
            return v > 0 ? v : d;
        }
    }

    /** Матч короче — ничего (как задания недели: прерванный бой не в счёт). */
    public static final int MIN_MATCH_SECONDS = 5 * 60;

    /**
     * Счётчики игрока за матч. {@code supplyUnits} — подвезённое в свой ФОБ (единицы стройки+патронов), остальное —
     * штуки, {@code spawnsOn} — возродившиеся на ФОБе/ралли игрока. Поля, которых нет в старой записи матча, — 0.
     */
    public record Line(
            String mode,
            int durationSec,
            int score,
            boolean won,
            boolean finished,
            int revives,
            int fobsBuilt,
            int ralliesPlaced,
            int supplyUnits,
            int defends,
            int transports,
            int vehicleAssists,
            int spawnsOn) {}

    /** Союзники, возродившиеся на ФОБе/ралли игрока: одно дело за столько спавнов (иначе ралли у мейна — ферма). */
    public static final int SPAWNS_PER_DEED = 3;

    /** Командные дела за матч (без потолка). */
    public static int deeds(Config c, Line l) {
        int supply = c.supplyUnitsPerDeed() > 0 ? Math.max(0, l.supplyUnits()) / c.supplyUnitsPerDeed() : 0;
        return pos(l.revives())
                + pos(l.fobsBuilt())
                + pos(l.ralliesPlaced())
                + supply
                + pos(l.defends())
                + pos(l.transports())
                + pos(l.vehicleAssists())
                + pos(l.spawnsOn()) / SPAWNS_PER_DEED;
    }

    /** Валюта за матч до дневного потолка. */
    public static int forMatch(Config cfg, Line l) {
        Config c = cfg == null ? Config.DEFAULT : cfg.normalized();
        String mode = l.mode() == null ? "" : l.mode().trim().toLowerCase(Locale.ROOT);
        if (mode.equals("training") || l.durationSec() < MIN_MATCH_SECONDS) return 0;
        int score = Math.max(0, l.score());
        int total = 0;
        if (l.durationSec() >= c.minParticipationSeconds() && score >= c.minScore()) total += c.participation();
        total += score / c.pointsPerToken();
        total += Math.min(c.deedCap(), deeds(c, l));
        if (l.finished()) total += l.won() ? c.win() : c.loss();
        total = Math.min(c.perMatchCap(), total);
        if (mode.equals("warmup")) total = (int) Math.floor(total * c.warmupFactor());
        return Math.max(0, total);
    }

    /** Сколько начислить с учётом уже заработанного за этот день МСК ({@code earnedToday}). */
    public static int capForDay(Config cfg, int earnedToday, int gain) {
        Config c = cfg == null ? Config.DEFAULT : cfg.normalized();
        int room = Math.max(0, c.perDayCap() - Math.max(0, earnedToday));
        return Math.max(0, Math.min(room, gain));
    }

    private static int pos(int v) {
        return Math.max(0, v);
    }
}
