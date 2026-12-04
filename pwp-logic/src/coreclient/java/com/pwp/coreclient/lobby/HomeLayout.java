package com.pwp.coreclient.lobby;

import com.pwp.coreclient.ui.layout.Rect;

/**
 * Раскладка вкладки «Главная» лобби ({@code HomeTabRenderer}) «как Squad» — главное меню Squad (кадры
 * {@code B_0102_main_menu}, {@code B_0052_main_menu_party}): слева сверху — карточка «Сейчас» (у Squad —
 * промо-карточка),
 * середина свободна под фон, справа — колонка карточек и под ними крупная главная кнопка (у Squad «FIND MATCH» и «⋮»).
 *
 * <pre>
 *  широко (≥ 600):                                   узко (340–600):              очень узко (&lt; 340):
 *  +--------------+                +----------+      +-------------+ +-------+    +------------------+
 *  | Сейчас       |                | профиль  |      | Сейчас      | |профиль|    | Сейчас           |
 *  |  шаги, этап  |      фон       | задания  |      |             | |задания|    |                  |
 *  |  карта/режим |                | лидеры   |      |             | |лидеры |    |   [ГЛАВНАЯ]      |
 *  |  ▬▬▬ 3/8     |                |          |      | ▬▬▬ 3/8     | |       |    +------------------+
 *  +--------------+                |[В БОЙ][≡]|      +-------------+ |[В БОЙ]|    | другие матчи     |
 *  | другие матчи |                +----------+      | матчи       | |  [≡]  |    +------------------+
 *  +--------------+                                  +-------------+ +-------+
 * </pre>
 *
 * Части не пересекаются по построению; правую колонку делит {@link HomeSideLayout} (главная строка — вместо прежней
 * кнопки «Меню PWP» внизу колонки).
 */
public final class HomeLayout {
    private HomeLayout() {}

    /** С этой ширины колонки идут рядом; уже — правая колонка скрыта (подробности — на своих вкладках). */
    public static final int TWO_COLUMNS_MIN_W = 340;
    /** С этой ширины — как Squad: «Сейчас» слева, середина под фон, колонка справа. */
    public static final int WIDE_MIN_W = 600;
    /** Доля «Сейчас» в широком виде. */
    public static final double WIDE_LEFT = 0.42;
    /** Доля правой колонки в широком виде. */
    public static final double WIDE_SIDE = 0.30;
    /** Доля правой колонки в узком виде (в 32 % при GUI 3 «XP» уходил на вторую строку). */
    public static final double NARROW_SIDE = 0.36;

    public static final int SIDE_MIN_W = 140;
    public static final int MAIN_MIN_W = 120;
    /** С такой высоты колонки главная кнопка высокая (как «FIND MATCH»). */
    public static final int TALL_SIDE_H = 220;
    /** Высокая главная кнопка: две строки причины в плашке «чего ждём» + поля. */
    public static final int TALL_MAIN_H = 28;

    public static final int GAP = 6;
    public static final int PAD = 6;
    public static final int BAR_H = 4;

    /**
     * @param hero карточка «Сейчас»
     * @param list остальные матчи под ней (высота 0 — нет)
     * @param side правая колонка (ширина 0 — нет)
     * @param stackH высота колонки над главной строкой для {@link HomeSideLayout#split} (вместе с зазором)
     * @param main главная кнопка / плашка «чего ждём»
     * @param hub «Меню PWP» (ширина 0 — нет: узкий вид, кнопка меню — в шапке лобби)
     * @param bar полоса сбора игроков / подготовки сервера (внизу «Сейчас»)
     * @param caption подпись под полосой
     * @param heroBottom низ подробностей «Сейчас» (выше — полоса или кнопка)
     */
    public record Result(
            Rect hero,
            Rect list,
            Rect side,
            int stackH,
            Rect main,
            Rect hub,
            Rect bar,
            Rect caption,
            int heroBottom,
            boolean wide) {}

    /**
     * @param area область вкладки
     * @param lineH высота строки шрифта
     * @param btnH высота обычной кнопки
     * @param others есть другие матчи (список под «Сейчас»)
     * @param hubW ширина кнопки «Меню PWP» по подписи
     */
    public static Result compute(Rect area, int lineH, int btnH, boolean others, int hubW) {
        boolean two = area.w() >= TWO_COLUMNS_MIN_W;
        boolean wide = area.w() >= WIDE_MIN_W;
        int sideW = !two ? 0 : Math.max(SIDE_MIN_W, (int) Math.round(area.w() * (wide ? WIDE_SIDE : NARROW_SIDE)));
        int leftW = !two ? area.w() : wide ? (int) Math.round(area.w() * WIDE_LEFT) : area.w() - sideW - GAP;
        Rect left = Rect.of(area.x(), area.y(), leftW, area.h());
        Rect side = two ? Rect.of(area.right() - sideW, area.y(), sideW, area.h()) : Rect.of(0, 0, 0, 0);

        int heroH = others ? Math.max(96, (int) Math.round(left.h() * 0.58)) : left.h();
        Rect hero = left.withHeight(Math.min(left.h(), heroH));
        Rect list = Rect.of(left.x(), hero.bottom() + GAP, left.w(), Math.max(0, left.bottom() - hero.bottom() - GAP));
        if (list.h() < 48) list = Rect.of(left.x(), hero.bottom(), left.w(), 0);

        Rect in = hero.inset(PAD);
        Rect main, hub;
        int stackH;
        Rect bar, caption;
        int heroBottom;
        if (two) {
            int mh = side.h() >= TALL_SIDE_H ? Math.max(btnH, TALL_MAIN_H) : btnH;
            int hw = Math.min(hubW, side.w() * 2 / 5);
            int mw = side.w() - hw - GAP;
            if (mw < MAIN_MIN_W && side.w() >= MAIN_MIN_W) {
                // не влезают рядом — меню под главной кнопкой во всю ширину
                main = Rect.of(side.x(), side.bottom() - 2 * mh - GAP, side.w(), mh);
                hub = Rect.of(side.x(), side.bottom() - mh, side.w(), mh);
            } else {
                main = Rect.of(side.x(), side.bottom() - mh, Math.max(0, mw), mh);
                hub = Rect.of(main.right() + GAP, side.bottom() - mh, hw, mh);
            }
            stackH = side.h();
            // полоса и подпись — внизу «Сейчас» во всю ширину
            caption = Rect.of(in.x(), in.bottom() - lineH, in.w(), lineH);
            bar = Rect.of(in.x(), caption.y() - 2 - BAR_H, in.w(), BAR_H);
            heroBottom = bar.y() - 4;
        } else {
            // одна колонка: главная кнопка — справа внизу «Сейчас», полоса над ней, подпись слева от кнопки
            int mh = hero.h() >= 120 ? Math.max(btnH, 20) : btnH;
            int aw = Math.min(in.w(), Math.max(MAIN_MIN_W, (int) Math.round(in.w() * 0.48)));
            main = Rect.of(in.right() - aw, in.bottom() - mh, aw, mh);
            hub = Rect.of(main.x(), main.y(), 0, 0);
            stackH = 0;
            bar = Rect.of(in.x(), main.y() - 4 - BAR_H, in.w(), BAR_H);
            caption = Rect.of(in.x(), main.y() + (mh - lineH) / 2, Math.max(0, main.x() - 4 - in.x()), lineH);
            heroBottom = bar.y() - 4;
        }
        return new Result(hero, list, side, stackH, main, hub, bar, caption, heroBottom, wide);
    }

    /** Высота главной строки (кнопка и «Меню PWP») для {@link HomeSideLayout#split}: от её верха до низа колонки. */
    public static int mainRowH(Result r) {
        return r.side().w() == 0
                ? 0
                : r.side().bottom() - Math.min(r.main().y(), r.hub().y());
    }
}
