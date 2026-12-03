package com.pwp.coreclient.ui.layout;

/**
 * Раскладка итогов матча ({@code VictoryScreen}, вкладка «Сводка») «как Squad» — шаблон Д свода (SQUAD_UI.md §20,
 * кадры {@code F_4204_end_summary}, {@code F_4237_end_scoreboard}; UI_SPEC UI-37). Экран чужой сессии — здесь только
 * геометрия, подключение описано в отчёте этапа 4 (UI_PROGRESS).
 *
 * <pre>
 *            [СВОДКА] [ВКЛАД] [ТАБЛО] [ПРОГРЕСС]                       лобби через 0:29     y 7–10 %
 *                            длительность 40:02                                              y 17 %
 *  ██████████████████████████  ПОРАЖЕНИЕ  (событие ×4)  ███████████████████████████████████  y 20–41 %
 *  ██████████████████████████  Решительное  (название ×2) ███████████████████████████████
 *                         РОССИЯ — победа                                                    под полосой
 *                    [флаг | тикеты 142]   [флаг | тикеты 0]       по 19 % ширины           y 49–59 %
 *             ЛУЧШИЙ СТРЕЛОК       ЛУЧШИЙ МЕДИК       ЛУЧШИЙ СНАБЖЕНЕЦ   19 %, зазор 3,5 %   y 66–80 %
 *  Твои очки 215        Возврат в лобби через 0:29. Дальше — голосование…       [ПРОДОЛЖИТЬ]   низ
 * </pre>
 *
 * «Продолжить» у Squad нет; у нас она остаётся (плашка «Возвращаемся в лобби…», закрыть при зависшем переносе) —
 * справа внизу, как «CONTINUE» на выборе команды. Личный вклад, XP и задания — на вкладке «Вклад» ({@code body}).
 */
public final class VictoryLayout {
    private VictoryLayout() {}

    public static final double TABS_Y = 0.07;
    public static final double DURATION_Y = 0.17;
    public static final double BAND_TOP = 0.20;
    public static final double BAND_BOTTOM = 0.41;
    public static final double TICKETS_Y = 0.49;
    public static final double TICKETS_H = 0.10;
    public static final double BEST_Y = 0.66;
    public static final double BEST_H = 0.14;
    /** Ширина карточки (тикеты и лучшие) — доля экрана. */
    public static final double CARD_W = 0.19;
    /** Зазор между тремя лучшими. */
    public static final double BEST_GAP = 0.035;
    /** Зазор между двумя карточками тикетов. */
    public static final double TICKETS_GAP = 0.04;

    public static final int TABS_H = 14;
    public static final int TAB_GAP = 4;
    public static final int BUTTON_H = 20;

    /**
     * @param tabs вкладки по порядку (по центру сверху)
     * @param countdown «лобби через 0:29» — справа в строке вкладок
     * @param duration длительность раунда
     * @param band полоса исхода во всю ширину экрана
     * @param verdict «ПОБЕДА/ПОРАЖЕНИЕ» в полосе (масштаб {@code verdictScale})
     * @param degree степень победы под исходом (масштаб {@code degreeScale})
     * @param winner «X — победа» (у проигравшего — причина) под полосой
     * @param tickets две карточки: флаг и тикеты сторон
     * @param best три карточки лучших
     * @param myScore «Твои очки N» слева внизу
     * @param serverLine «что дальше» (отсчёт до лобби, голосование) — между очками и кнопкой, до двух строк
     * @param continueButton «Продолжить» справа внизу (у Squad её нет; у нас — плашка «Возвращаемся в лобби…»)
     * @param body вкладка «Вклад»: сцена вклада и блоки (мой вклад, лучшие, уровень, задания)
     */
    public record Result(
            Rect[] tabs,
            Rect countdown,
            Rect duration,
            Rect band,
            Rect verdict,
            int verdictScale,
            Rect degree,
            int degreeScale,
            Rect winner,
            Rect[] tickets,
            Rect[] best,
            Rect myScore,
            Rect serverLine,
            Rect continueButton,
            Rect body) {}

    /**
     * @param w ширина экрана (GUI)
     * @param h высота
     * @param lineH высота строки шрифта (9)
     * @param tabW ширины вкладок (подпись + поля)
     * @param countdownW ширина «лобби через 0:00»
     * @param verdictW ширина «ПОБЕДА/ПОРАЖЕНИЕ» при масштабе 1
     * @param eventScale масштаб роли «событие» (4, тесно — 3)
     * @param myScoreW ширина «Твои очки 0000»
     * @param bestCount сколько карточек лучших (у Squad 3, у нас до 4: стрелок, медик, снабженец, лидер)
     * @param continueW ширина кнопки «Продолжить»
     */
    public static Result compute(
            int w,
            int h,
            int lineH,
            int[] tabW,
            int countdownW,
            int verdictW,
            int eventScale,
            int myScoreW,
            int bestCount,
            int continueW) {
        int m = GridGuide.margin(w);
        int gap = GridGuide.gap(w);
        int inner = Math.max(0, w - 2 * m);

        // строка вкладок: вкладки по центру, отсчёт справа; не влезают по центру — сдвиг влево до поля
        int tabsY = Math.max(m, (int) Math.round(h * TABS_Y));
        int cw = Math.min(countdownW, inner / 3);
        Rect countdown = Rect.of(w - m - cw, tabsY, cw, TABS_H);
        int total = 0;
        for (int t : tabW) total += t;
        total += Math.max(0, tabW.length - 1) * TAB_GAP;
        int tx = Math.max(m, Math.min((w - total) / 2, countdown.x() - gap - total));
        Rect[] tabs = new Rect[tabW.length];
        for (int i = 0; i < tabW.length; i++) {
            tabs[i] = Rect.of(tx, tabsY, tabW[i], TABS_H);
            tx += tabW[i] + TAB_GAP;
        }

        int durY = Math.max(tabsY + TABS_H + 4, (int) Math.round(h * DURATION_Y));
        Rect duration = Rect.of(m, durY, inner, lineH);

        int bandTop = Math.max(duration.bottom() + 4, (int) Math.round(h * BAND_TOP));
        int bandBottom = Math.max(bandTop + lineH * 3 + 8, (int) Math.round(h * BAND_BOTTOM));
        Rect band = Rect.of(0, bandTop, w, bandBottom - bandTop);
        int vs = verdictW * eventScale <= inner ? eventScale : 2;
        int vh = lineH * vs;
        int ds = band.h() >= vh + 4 + 2 * lineH + 8 ? 2 : 1;
        int dh = lineH * ds;
        int blockH = vh + 4 + dh;
        int vy = band.y() + (band.h() - blockH) / 2;
        int vw = Math.min(inner, verdictW * vs);
        Rect verdict = Rect.of((w - vw) / 2, vy, vw, vh);
        Rect degree = Rect.of(m, verdict.bottom() + 4, inner, dh);
        Rect winner = Rect.of(m, band.bottom() + 4, inner, lineH);

        int card = Math.max(lineH * 6, (int) Math.round(w * CARD_W));
        int tGap = Math.max(gap, (int) Math.round(w * TICKETS_GAP));
        int ty = Math.max(winner.bottom() + 6, (int) Math.round(h * TICKETS_Y));
        int th = Math.max(2 * lineH + 4, (int) Math.round(h * TICKETS_H));
        int tw = Math.min(card, (inner - tGap) / 2);
        int tLeft = (w - (2 * tw + tGap)) / 2;
        Rect[] tickets = {Rect.of(tLeft, ty, tw, th), Rect.of(tLeft + tw + tGap, ty, tw, th)};

        // нижняя строка: «Твои очки» слева, «Продолжить» справа, между ними — «что дальше» (до двух строк)
        int rowY = h - m - BUTTON_H;
        int cbw = Math.min(continueW, inner / 3);
        Rect cont = Rect.of(w - m - cbw, rowY, cbw, BUTTON_H);
        Rect myScore = Rect.of(m, rowY + (BUTTON_H - lineH) / 2, Math.min(myScoreW, inner / 3), lineH);
        int sx = myScore.right() + gap;
        Rect serverLine = Rect.of(sx, rowY, Math.max(0, cont.x() - gap - sx), BUTTON_H);

        int n = Math.max(1, bestCount);
        int bGap = Math.max(gap, (int) Math.round(w * BEST_GAP));
        int by = Math.max(tickets[0].bottom() + 8, (int) Math.round(h * BEST_Y));
        int bh = Math.max(3 * lineH + 8, (int) Math.round(h * BEST_H));
        bh = Math.max(0, Math.min(bh, rowY - gap - by));
        int bw = Math.min(card, (inner - (n - 1) * bGap) / n);
        int bLeft = (w - (n * bw + (n - 1) * bGap)) / 2;
        Rect[] best = new Rect[n];
        for (int i = 0; i < n; i++) best[i] = Rect.of(bLeft + i * (bw + bGap), by, bw, bh);

        // вкладка «Вклад»: от строки вкладок до нижней строки
        int bodyTop = tabsY + TABS_H + gap;
        Rect body = Rect.of(m, bodyTop, inner, Math.max(0, rowY - gap - bodyTop));

        return new Result(
                tabs,
                countdown,
                duration,
                band,
                verdict,
                vs,
                degree,
                ds,
                winner,
                tickets,
                best,
                myScore,
                serverLine,
                cont,
                body);
    }

    /** Три лучших и кнопка шириной 80 — прежний вызов (тесты, превью). */
    public static Result compute(
            int w, int h, int lineH, int[] tabW, int countdownW, int verdictW, int eventScale, int myScoreW) {
        return compute(w, h, lineH, tabW, countdownW, verdictW, eventScale, myScoreW, 3, 80);
    }
}
