package com.pigeostudios.pwp.warfare.match;

/**
 * Засчитанное лечение (этап 4 ROADMAP): очки только за раненых союзников и только за реально восстановленное HP.
 * Себя, врага и здорового (лечение «в потолок») не считаем: бинт/аптечка на полном HP — 0.
 */
public final class HealCredit {
    private HealCredit() {}

    /**
     * HP в зачёт лечащему: {@code before}/{@code after} — здоровье цели до и после, {@code self} — лечит себя,
     * {@code ally} — цель в команде лечащего (у игрока без команды союзников нет).
     */
    public static double credited(boolean self, boolean ally, double before, double after) {
        if (self || !ally) return 0;
        double d = after - before;
        return d > 0 ? d : 0;
    }
}
