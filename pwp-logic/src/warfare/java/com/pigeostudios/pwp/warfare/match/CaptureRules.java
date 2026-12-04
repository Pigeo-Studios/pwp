package com.pigeostudios.pwp.warfare.match;

/**
 * Кто и как быстро влияет на точку захвата — как в Squad (v2.15). Чистая логика без Minecraft.
 *
 * <ul>
 *   <li>Точку двигает команда, у которой на ней больше живых бойцов; поровну — точка оспорена, ход стоит.
 *   <li>Скорость — от перевеса (разница бойцов), а не от числа своих: кривая «время заполнения полосы по перевесу»
 *       из патчноута Squad v2.15 (AAS/RAAS/Invasion: 220, 200, 180, 165, 150, 135, 120, 100 с при перевесе 1…8).
 *       Время точки из карты ({@code captureTimeMinutes}) — время при перевесе 1, остальное — по той же кривой.
 *   <li>Чужую (вражескую) точку сбивают только при {@code minEnemy}+ своих на ней (в Squad — 3); нейтральную берёт
 *       и один.
 * </ul>
 */
public final class CaptureRules {
    private CaptureRules() {}

    public static final String BLUE = "BLUE";
    public static final String RED = "RED";
    public static final String NONE = "NONE";
    public static final String NEUTRAL = "NEUTRAL";

    /** Минимум своих на вражеской точке, как в Squad. */
    public static final int SQUAD_MIN_ENEMY = 3;

    /** Время заполнения полосы (с) при перевесе 1…8 — Squad v2.15, AAS/RAAS/Invasion. */
    private static final int[] SQUAD_SECONDS = {220, 200, 180, 165, 150, 135, 120, 100};

    /** Кто на точке: команда с перевесом ({@link #NONE} — никого или поровну), перевес, оспорена ли. */
    public record Presence(String team, int advantage, boolean contested) {}

    public static Presence presence(int blue, int red) {
        int b = Math.max(0, blue);
        int r = Math.max(0, red);
        if (b == r) return new Presence(NONE, 0, b > 0);
        return b > r ? new Presence(BLUE, b - r, false) : new Presence(RED, r - b, false);
    }

    /** Во сколько раз быстрее, чем при перевесе 1: 1.0 … 2.2 (перевес 8 и больше). 0 — перевеса нет. */
    public static float speedFactor(int advantage) {
        if (advantage <= 0) return 0F;
        int i = Math.min(advantage, SQUAD_SECONDS.length) - 1;
        return SQUAD_SECONDS[0] / (float) SQUAD_SECONDS[i];
    }

    /**
     * Хватает ли бойцов {@code team} ({@code count} на точке), чтобы влиять на точку владельца {@code owner}: вражескую
     * — от {@code minEnemy}, нейтральную и свою — от одного.
     */
    public static boolean enoughPlayers(String owner, String team, int count, int minEnemy) {
        if (count <= 0) return false;
        boolean enemyOwned = (BLUE.equals(owner) || RED.equals(owner)) && !owner.equals(team);
        return !enemyOwned || count >= Math.max(1, minEnemy);
    }
}
