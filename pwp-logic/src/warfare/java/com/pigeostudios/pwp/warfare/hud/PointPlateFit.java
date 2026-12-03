package com.pigeostudios.pwp.warfare.hud;

/**
 * Ширина плашки точки захвата в верхнем стеке HUD (TopHud) по лестнице свода (UI_DESIGN_SYSTEM, раздел 24): имя точки —
 * смысловой текст, «…» не режется (живая игра 02.12: «Центральная…» при фиксированных 180).
 *
 * <ol>
 *   <li>одна строка «значок · имя … состояние» — плашка шире базовой, сколько нужно, в пределах стека;
 *   <li>не влезло — имя отдельной строкой под строкой состояния (во всю ширину плашки);
 *   <li>и так не влезло — имя переносится по словам в этой строке (экран — {@code TextFit.wrap} без лимита строк).
 * </ol>
 */
public final class PointPlateFit {
    private PointPlateFit() {}

    /** Зазор между именем и состоянием в одной строке. */
    public static final int NAME_GAP = 8;

    /**
     * @param width ширина плашки
     * @param nameOwnLine имя — своей строкой под строкой состояния
     * @param nameWidth ширина строки имени (для переноса во втором и третьем случаях)
     */
    public record Fit(int width, boolean nameOwnLine, int nameWidth) {}

    /**
     * @param nameW ширина имени
     * @param labelW ширина подписи состояния («ОСПАРИВАЕТСЯ»)
     * @param lead поле слева со значком (полоса + отступ + значок + зазор)
     * @param pad поле справа
     * @param baseW обычная ширина плашки
     * @param maxW ширина стека верх-центра
     */
    public static Fit fit(int nameW, int labelW, int lead, int pad, int baseW, int maxW) {
        int max = Math.max(1, maxW);
        int one = lead + nameW + NAME_GAP + labelW + pad;
        if (one <= max) {
            int w = Math.min(max, Math.max(baseW, one));
            return new Fit(w, false, w - lead - labelW - NAME_GAP - pad);
        }
        int head = lead + labelW + pad;
        int own = Math.max(head, lead + nameW + pad);
        int w = Math.min(max, Math.max(Math.min(baseW, max), own));
        return new Fit(w, true, Math.max(1, w - lead - pad));
    }
}
