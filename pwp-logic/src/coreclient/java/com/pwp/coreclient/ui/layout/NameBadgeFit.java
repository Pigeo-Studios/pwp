package com.pwp.coreclient.ui.layout;

/**
 * Ник и значки игрока (нашивка + титул) в одной колонке: ник главный и не ужимается ради титула, но титул не
 * пропадает. Раньше титул рисовался в остатке колонки после ника и при нике от ~11 символов (табло при GUI 3–4,
 * открытая карта) не помещался вовсе (финальная проверка 30.11).
 *
 * <ul>
 *   <li>влезает ник + значки целиком — одна строка;
 *   <li>влезает ник + хотя бы {@code minBadgeW} значков — одна строка, титул обрезается «…»;
 *   <li>иначе — значки второй строкой под ником, на всю ширину колонки (ник — целиком, если влезает в колонку).
 * </ul>
 */
public final class NameBadgeFit {
    private NameBadgeFit() {}

    /**
     * @param nameMax ширина под ник (больше — обрезать «…»)
     * @param secondLine значки — второй строкой
     * @param badgeMax ширина под значки (в своей строке)
     */
    public record Fit(int nameMax, boolean secondLine, int badgeMax) {}

    /**
     * @param room ширина колонки
     * @param nameW ширина ника целиком
     * @param badgeW ширина значков целиком (0 — значков нет)
     * @param minBadgeW сколько значкам нужно минимум, чтобы остаться в строке ника (нашивка + несколько букв)
     * @param gap зазор между ником и значками
     */
    public static Fit fit(int room, int nameW, int badgeW, int minBadgeW, int gap) {
        int r = Math.max(0, room);
        if (badgeW <= 0) return new Fit(r, false, 0);
        int need = Math.max(0, Math.min(badgeW, minBadgeW));
        if (nameW + gap + need <= r) return new Fit(nameW, false, r - nameW - gap);
        return new Fit(r, true, r);
    }
}
