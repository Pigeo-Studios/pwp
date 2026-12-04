package com.pwp.coreclient.ui.layout;

/**
 * Раскладка экрана «ранен» ({@code DownedScreen}) «как Squad» — SQUAD_UI.md §17 (кадры {@code B_0021_downed},
 * {@code B_0036_reviving}); UI_SPEC UI-35. Экран чужой сессии — здесь только геометрия.
 *
 * <pre>
 *        мир затемнён мягко (без красной рамки); компас и говорящие остаются
 *                 +--------------------------------------+   x ≈ 33–67 %, y ≈ 56–87 %, без рамки
 *                 |              ( ◉ кольцо )            |   значок; кольцо = ход подъёма (ClientRevive)
 *                 |   Ближайший свой: 14 м — ник          |   крупнее: роль ×1 основным цветом
 *                 |   Оружие                              |   причина — серой строкой (отличие от Squad)
 *                 |        истечёт через 261 с            |   таймер один, мелко
 *                 |   [ СДАТЬСЯ ]      [ ПОЗВАТЬ МЕДИКА ] |   две равные кнопки; действие — справа
 *                 +--------------------------------------+
 * </pre>
 */
public final class DownedLayout {
    private DownedLayout() {}

    public static final double PANEL_X = 0.33;
    public static final double PANEL_W = 0.34;
    public static final double PANEL_Y = 0.56;
    public static final double PANEL_H = 0.31;
    public static final int PAD = 8;
    public static final int BUTTON_H = 20;
    /** Кнопка не уже этого (длинный русский глагол «ПОЗВАТЬ МЕДИКА» + поля). */
    public static final int BUTTON_MIN_W = 70;

    /**
     * @param panel блок (без рамки, полупрозрачная подложка)
     * @param ring значок с кольцом прогресса подъёма
     * @param ally «Ближайший свой» / «Вас поднимает X»
     * @param cause причина ранения (серым)
     * @param timer «истечёт через N с»
     * @param giveUp «Сдаться» (слева)
     * @param callMedic «Позвать медика» (справа, главная)
     */
    public record Result(Rect panel, Rect ring, Rect ally, Rect cause, Rect timer, Rect giveUp, Rect callMedic) {}

    /**
     * @param w ширина экрана (GUI)
     * @param h высота
     * @param lineH высота строки шрифта
     * @param buttonW ширина кнопки по самой длинной подписи (обе кнопки — одной ширины)
     */
    public static Result compute(int w, int h, int lineH, int buttonW) {
        int m = GridGuide.margin(w);
        int inner = Math.max(0, w - 2 * m);
        int bw = Math.max(BUTTON_MIN_W, buttonW);
        int pw = Math.max((int) Math.round(w * PANEL_W), 2 * bw + PAD * 3);
        pw = Math.min(pw, inner);
        bw = Math.min(bw, (pw - 3 * PAD) / 2);
        int ring = Math.max(24, GridGuide.snap((int) Math.round(h * 0.07)));
        int need = PAD + ring + 4 + lineH + 2 + lineH + 2 + lineH + 8 + BUTTON_H + PAD;
        int ph = Math.max(need, (int) Math.round(h * PANEL_H));
        ph = Math.min(ph, Math.max(0, h - 2 * m));
        int px = (w - pw) / 2;
        int py = Math.max(m, Math.min((int) Math.round(h * PANEL_Y), h - m - ph));
        Rect panel = Rect.of(px, py, pw, ph);
        Rect body = panel.inset(PAD);
        int y = body.y();
        Rect ringR = Rect.of(panel.centerX() - ring / 2, y, ring, ring);
        y = ringR.bottom() + 4;
        Rect ally = Rect.of(body.x(), y, body.w(), lineH);
        y = ally.bottom() + 2;
        Rect cause = Rect.of(body.x(), y, body.w(), lineH);
        y = cause.bottom() + 2;
        Rect timer = Rect.of(body.x(), y, body.w(), lineH);
        int by = body.bottom() - BUTTON_H;
        int gap = PAD;
        int left = panel.centerX() - gap / 2 - bw;
        Rect giveUp = Rect.of(left, by, bw, BUTTON_H);
        Rect call = Rect.of(panel.centerX() + (gap - gap / 2), by, bw, BUTTON_H);
        return new Result(panel, ringR, ally, cause, timer, giveUp, call);
    }
}
