package com.pwp.coreclient.ui.layout;

/**
 * Раскладка выбора команды ({@code TeamSelectionScreen}) «как Squad» — шаблон В свода (SQUAD_UI.md §5, кадр
 * {@code A_2535_team_select}; UI_SPEC UI-15). Экран чужой сессии — здесь только геометрия.
 *
 * <pre>
 *  ВЫБОР КОМАНДЫ                                             Такмачка · Захват        y 0–8 %
 *  +--------------------------------+   +--------------------------------+
 *  |  арт / силуэт фракции           |   |                                |           y 14–85 % (≈ 70 %)
 *  |                          👤 12  |   |                          👤 11 |           численность — справа сверху
 *  |  УКРАИНА               АТАКА    |   |  РОССИЯ             ОБОРОНА    |           нижняя полоса ≈ 18 % карточки
 *  |  дивизия · значки техники       |   |  дивизия · значки              |
 *  +--------------------------------+   +--------------------------------+
 *  [ В меньшую команду ]   подсказка / ошибка сервера (2 строки)    [ ДАЛЬШЕ ]          y 90–94 %
 * </pre>
 *
 * Кликается вся карточка (без «ВСТУПИТЬ»); «Авто» — кнопка слева внизу, не третья карточка.
 */
public final class TeamSelectLayout {
    private TeamSelectLayout() {}

    public static final double CARDS_TOP = 0.14;
    public static final double CARDS_BOTTOM = 0.85;
    /** Нижняя полоса карточки (название, дивизия, атака/оборона) — доля высоты карточки. */
    public static final double CARD_STRIP = 0.18;

    public static final int BUTTON_H = 20;

    /**
     * @param title «ВЫБОР КОМАНДЫ» (роль «название»)
     * @param info карта · режим справа в шапке
     * @param cards две карточки сторон
     * @param strips нижние полосы карточек (имя, дивизия, атака/оборона)
     * @param counts численность — справа сверху в карточке
     * @param auto «В меньшую команду» слева внизу
     * @param next «Дальше» справа внизу (главная)
     * @param message строка между кнопками: подсказка или ошибка выбора (как «Режим · Карта» у Squad), до 2 строк
     */
    public record Result(
            Rect title, Rect info, Rect[] cards, Rect[] strips, Rect[] counts, Rect auto, Rect next, Rect message) {}

    /**
     * @param w ширина экрана (GUI)
     * @param h высота
     * @param lineH высота строки шрифта
     * @param titleH высота заголовка (×2)
     * @param autoW ширина кнопки «В меньшую команду»
     * @param nextW ширина кнопки «Дальше»
     * @param countW ширина численности «👤 99»
     */
    public static Result compute(int w, int h, int lineH, int titleH, int autoW, int nextW, int countW) {
        int m = GridGuide.margin(w);
        int gap = GridGuide.gap(w);
        int inner = Math.max(0, w - 2 * m);
        int half = Math.max(0, (inner - gap) / 2);
        Rect title = Rect.of(m, m, half, titleH);
        Rect info = Rect.of(m + half + gap, m, Math.max(0, inner - half - gap), titleH);

        int by = h - m - BUTTON_H;
        int aw = Math.min(autoW, half);
        int nw = Math.min(nextW, half);
        Rect auto = Rect.of(m, by, aw, BUTTON_H);
        Rect next = Rect.of(w - m - nw, by, nw, BUTTON_H);

        int top = Math.max(title.bottom() + gap, (int) Math.round(h * CARDS_TOP));
        int bottom = Math.min((int) Math.round(h * CARDS_BOTTOM), by - gap);
        Rect area = Rect.of(m, top, inner, Math.max(0, bottom - top));
        // карточки — с двойным зазором (крупные альтернативы, как у Squad)
        Rect[] cards = GridGuide.columns(area, 2 * gap, 50, 50);
        Rect[] strips = new Rect[2];
        Rect[] counts = new Rect[2];
        for (int i = 0; i < 2; i++) {
            Rect c = cards[i];
            int sh = Math.max(2 * lineH + 8, (int) Math.round(c.h() * CARD_STRIP));
            sh = Math.min(sh, c.h());
            strips[i] = Rect.of(c.x(), c.bottom() - sh, c.w(), sh);
            int cw = Math.min(countW, c.w() - 8);
            counts[i] = Rect.of(c.right() - 4 - cw, c.y() + 4, Math.max(0, cw), lineH);
        }
        int mx = auto.right() + gap, mr = next.x() - gap;
        Rect message = Rect.of(mx, by, Math.max(0, mr - mx), BUTTON_H);
        return new Result(title, info, cards, strips, counts, auto, next, message);
    }
}
