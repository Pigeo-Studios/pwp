package com.pigeostudios.pwp.warfare.hud;

import com.pwp.coreclient.ui.layout.GridGuide;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;

/**
 * Раскладка табло Tab ({@code ScoreboardOverlay}) «как Squad» — шаблон Д свода (UI_DESIGN_SYSTEM, раздел 18;
 * SQUAD_UI.md §19; кадр {@code F_0655_tab_scoreboard.jpg}). Чистая логика: тест на окнах 854×480 … 3840×2160 и GUI
 * 2/3/4 без игры. Координаты — в единицах плотного экрана (рисуется не крупнее GUI 2, {@code DenseScale}).
 *
 * <pre>
 *  ТАБЛО                                                                   ⏱ 00:29:37    поле … 8 %
 *  4 %                                48 % 52 %                                   96 %
 *  [            тикеты 250 · игроков 49] | [                         игроков 50]   полоса   15 %
 *  [▓▓ ФРАКЦИЯ          ☺  ✚  ⚑  ▮▮▮ ] | [▓▓ ФРАКЦИЯ                   ▮▮▮ ]   флаг и значки колонок
 *  [7] НАЗВАНИЕ ОТРЯДА · 9          850  | ник                              84
 *  SL ник  ◇  роль        ✚  0   96  84  | ник                              56   строка ≈ 3,5 % (не меньше шрифт + 3)
 *     …                                  | …и ещё 12                               низ списков ≤ 88 %
 *                                        КАРТА       РЕЖИМ       ИГРОКОВ        подвал (2 строки) у нижнего поля
 *                                        Такмачка    Захват      49 / 50
 * </pre>
 *
 * <p>Правила (решения владельца 01.12, UI_PLAN №4; UI_SPEC UI-34):
 *
 * <ul>
 *   <li>две колонки команд <b>равной</b> ширины на весь экран, зазор ≈ 2,2 % (у Squad 48,4 → 50,6 %);
 *   <li>своя команда (и обе — у модератора-наблюдателя): тег SL, ник, ранг роли, роль, состояние, оживления, очки,
 *       пинг. <b>Убийств, смертей и помощи в бою нет</b> (решение №4). Про врага — только ник и пинг ({@link #brief});
 *   <li>ник главный: при нехватке ширины прячется роль, затем значок ранга, затем «оживления»; очки, пинг и
 *       состояние видны всегда;
 *   <li>строки отрядов: сперва строка растёт до 3,5 % высоты (как у Squad); не влезают все — строка ужимается до
 *       «шрифт + 3», затем чужие отряды сворачиваются в одну строку снизу вверх (свой отряд раскрыт — как в итогах
 *       Squad), затем «…и ещё N» с <b>заранее оставленной</b> строкой ({@link #plan});
 *   <li>список врага без прокрутки (табло — оверлей без мыши): не влезает столбцом — делится на подколонки
 *       ({@link #enemyPlan}).
 * </ul>
 */
public final class ScoreboardLayout {
    private ScoreboardLayout() {}

    /** Верх полос команд (Squad: 15 % высоты). */
    public static final double TOP_FRACTION = 0.15;

    /** Низ списков — не ниже 88 % высоты (Squad ≈ 86 %), над подвалом. */
    public static final double LIST_BOTTOM_FRACTION = 0.88;

    /** Зазор между колонками команд — доля ширины. */
    public static final double COLUMN_GAP_FRACTION = 0.022;

    /** Строка игрока у Squad — 3,5 % высоты кадра. */
    public static final double ROW_FRACTION = 0.035;

    /** Строка не выше этого (в единицах GUI), даже на высоком экране. */
    public static final int ROW_MAX = 20;

    /** Строка не ниже «высота шрифта + 3». */
    public static final int ROW_PAD = 3;

    /** Полоса команды: шрифт + 5. */
    public static final int BAND_PAD = 5;

    /** Строка флага и значков колонок: шрифт + 9. */
    public static final int FACTION_PAD = 9;

    /** Вертикальный зазор между полосой, строкой флага и списком. */
    public static final int STACK_GAP = 2;

    /** Отступ ника от левого края колонки (краткая строка врага). */
    public static final int NAME_INSET = 4;

    /** Доля ширины колонки, которую не больше занимает плашка тикетов в полосе команды (Squad ≈ 40 %). */
    public static final double BAND_INFO_MAX = 0.62;

    /**
     * Кадр табло.
     *
     * @param title «ТАБЛО» (роль «название»), слева сверху
     * @param timer время боя, справа сверху (ширина — под «00:00:00»)
     * @param left колонка своей команды (у наблюдателя — синей)
     * @param right колонка врага
     * @param leftBand полоса команды: тикеты (своим) и численность
     * @param leftFaction строка флага с именем фракции и значками колонок
     * @param leftList строки отрядов и игроков
     * @param footer подвал: карта, режим, игроков — справа налево ячейками
     * @param stacked колонки не встали рядом — враг под своей
     */
    public record Frame(
            Rect title,
            Rect timer,
            Rect left,
            Rect right,
            Rect leftBand,
            Rect rightBand,
            Rect leftFaction,
            Rect rightFaction,
            Rect leftList,
            Rect rightList,
            Rect footer,
            boolean stacked) {}

    /**
     * Разметка кадра.
     *
     * @param w ширина плотного экрана (GUI)
     * @param h высота
     * @param lineH высота строки шрифта (9 у Minecraft)
     * @param titleH высота заголовка (роль «название», ×2)
     * @param timerW ширина времени боя с значком часов (резерв под «00:00:00»)
     * @param minColumn ширина, меньше которой колонке команды тесно (подробная строка с ником не короче минимума)
     */
    public static Frame frame(int w, int h, int lineH, int titleH, int timerW, int minColumn) {
        int m = GridGuide.margin(w);
        int gap = GridGuide.gap(w);
        int inner = Math.max(0, w - 2 * m);
        int tw = Math.max(0, Math.min(timerW, inner / 2));
        Rect timer = Rect.of(w - m - tw, m, tw, titleH);
        Rect title = Rect.of(m, m, Math.max(0, timer.x() - gap - m), titleH);

        int footerH = 2 * lineH + 2;
        Rect footer = Rect.of(m, Math.max(0, h - m - footerH), inner, footerH);

        int top = Math.max(title.bottom() + gap, (int) Math.round(h * TOP_FRACTION));
        int listBottom = Math.min((int) Math.round(h * LIST_BOTTOM_FRACTION), footer.y() - gap);

        int colGap = Math.max(gap, (int) Math.round(w * COLUMN_GAP_FRACTION));
        int half = (inner - colGap) / 2;
        boolean stacked = half < minColumn;
        Rect left, right;
        if (!stacked) {
            left = Rect.of(m, top, half, Math.max(0, listBottom - top));
            int rx = m + half + colGap;
            right = Rect.of(rx, top, Math.max(0, m + inner - rx), left.h());
        } else {
            // узко (окно меньше минимального при GUI 1): враг под своей, высота пополам
            int all = Math.max(0, listBottom - top);
            int upper = (all - gap) / 2;
            left = Rect.of(m, top, inner, Math.max(0, upper));
            right = Rect.of(m, top + upper + gap, inner, Math.max(0, all - upper - gap));
        }
        Rect[] l = column(left, lineH);
        Rect[] r = column(right, lineH);
        return new Frame(title, timer, left, right, l[0], r[0], l[1], r[1], l[2], r[2], footer, stacked);
    }

    /** Колонка команды: полоса, строка флага, список. */
    private static Rect[] column(Rect c, int lineH) {
        Rect band = Rect.of(c.x(), c.y(), c.w(), Math.min(c.h(), lineH + BAND_PAD));
        Rect faction = Rect.of(
                c.x(),
                band.bottom() + STACK_GAP,
                c.w(),
                Math.max(0, Math.min(lineH + FACTION_PAD, c.bottom() - band.bottom() - STACK_GAP)));
        int ly = faction.bottom() + STACK_GAP;
        Rect list = Rect.of(c.x(), ly, c.w(), Math.max(0, c.bottom() - ly));
        return new Rect[] {band, faction, list};
    }

    /** Плашка тикетов/численности в полосе команды — справа, по ширине текста, не шире {@link #BAND_INFO_MAX}. */
    public static Rect bandInfo(Rect band, int textW) {
        int pad = 6;
        int w = Math.min(textW + 2 * pad, (int) Math.round(band.w() * BAND_INFO_MAX));
        return Rect.of(band.right() - w, band.y(), Math.max(0, w), band.h());
    }

    // ================================================================ колонки строки

    /**
     * Замеры шрифта (GUI-пиксели).
     *
     * @param tag тег лидера «SL» (с зазором справа — не входит)
     * @param nick самый длинный ник в списках (не шире 16 символов)
     * @param nickMin меньше этого ник не ужимаем, пока есть что прятать (≈ 13 символов)
     * @param badge значок ранга роли (квадрат)
     * @param role колонка роли — наименьшая
     * @param roleMax до этой ширины роль растёт, если место есть
     * @param state колонка состояния (значок «ранен»)
     * @param num колонка числа («0000»)
     * @param ping колонка пинга («0000»)
     * @param gap зазор между колонками
     */
    public record Metrics(
            int tag, int nick, int nickMin, int badge, int role, int roleMax, int state, int num, int ping, int gap) {}

    /**
     * Колонки строки — смещения от левого края колонки команды; {@code -1} — скрыта. У краткой строки (враг) есть
     * только ник и пинг.
     */
    public record Columns(
            int tagX,
            int nameX,
            int nameW,
            int badgeX,
            int roleX,
            int roleW,
            int stateX,
            int revivesX,
            int scoreX,
            int pingX) {
        public boolean showRole() {
            return roleX >= 0;
        }

        public boolean detailed() {
            return scoreX >= 0;
        }
    }

    /** Ширина колонки, при которой подробная строка ещё держит ник {@code nickMin} (без роли, ранга и оживлений). */
    public static int minDetailed(Metrics m) {
        return m.tag() + m.gap() + m.nickMin() + m.gap() + m.state() + m.gap() + m.num() + m.gap() + m.ping();
    }

    /** Ширина краткой строки с ником {@code nickMin}. */
    public static int minBrief(Metrics m) {
        return NAME_INSET + m.nickMin() + m.gap() + m.ping();
    }

    /** Подробная строка (своя команда, наблюдатель): SL · ник · ранг · роль · состояние · оживления · очки · пинг. */
    public static Columns detailed(int w, Metrics m) {
        boolean role = true, badge = true, rev = true;
        if (nameRoom(w, m, role, badge, rev) < m.nick()) role = false;
        if (nameRoom(w, m, role, badge, rev) < m.nick()) badge = false;
        if (nameRoom(w, m, role, badge, rev) < m.nickMin()) rev = false;
        int roleW = 0;
        if (role) {
            int spare = nameRoom(w, m, true, badge, rev) - m.nick();
            roleW = m.role() + clamp(spare, 0, Math.max(0, m.roleMax() - m.role()));
        }
        // справа налево: пинг, очки, оживления, состояние, роль, ранг
        int pingX = Math.max(0, w - m.ping());
        int scoreX = Math.max(0, pingX - m.gap() - m.num());
        int cur = scoreX - m.gap();
        int revX = -1;
        if (rev) {
            revX = cur - m.num();
            cur = revX - m.gap();
        }
        int stateX = Math.max(0, cur - m.state());
        cur = stateX - m.gap();
        int roleX = -1;
        if (role) {
            roleX = cur - roleW;
            cur = roleX - m.gap();
        }
        int badgeX = -1;
        if (badge) {
            badgeX = cur - m.badge();
            cur = badgeX - m.gap();
        }
        int nameX = m.tag() + m.gap();
        return new Columns(0, nameX, Math.max(0, cur - nameX), badgeX, roleX, roleW, stateX, revX, scoreX, pingX);
    }

    /** Краткая строка (враг или игрок без команды): ник и пинг в подколонке ширины {@code w}. */
    public static Columns brief(int w, Metrics m) {
        int pingX = Math.max(0, w - m.ping());
        int nameW = Math.max(0, pingX - m.gap() - NAME_INSET);
        return new Columns(-1, NAME_INSET, nameW, -1, -1, 0, -1, -1, -1, pingX);
    }

    // ================================================================ строки по высоте

    /** Высота строки, которой хотел бы Squad (3,5 % высоты), в пределах «шрифт + 3» … {@link #ROW_MAX}. */
    public static int preferredRow(int h, int lineH) {
        int min = lineH + ROW_PAD;
        return Math.max(min, Math.min(ROW_MAX, (int) Math.round(h * ROW_FRACTION)));
    }

    /** Наибольшая строка от {@code prefRow} до {@code minRow}, при которой {@code rows} строк влезают в {@code availH}. */
    public static int fitRow(int availH, int minRow, int prefRow, int rows) {
        int min = Math.max(1, minRow);
        for (int r = Math.max(min, prefRow); r > min; r--) if (rows * r <= availH) return r;
        return min;
    }

    /** Отряд в списке своей команды: число бойцов и «это мой отряд» (он не сворачивается). */
    public record Squad(int members, boolean mine) {}

    /**
     * План списка своей команды.
     *
     * @param rowH высота строки
     * @param collapsed отряд свёрнут в одну строку (число бойцов — в его строке)
     * @param headerShown строка отряда видна
     * @param membersShown сколько бойцов отряда видно строками
     * @param hiddenPlayers игроков не видно ни строкой, ни в числе свёрнутого отряда — для «…и ещё N»
     * @param moreLine под строками — «…и ещё N» (место под неё оставлено)
     */
    public record Plan(
            int rowH,
            boolean[] collapsed,
            boolean[] headerShown,
            int[] membersShown,
            int hiddenPlayers,
            boolean moreLine) {
        /** Строк занято (с «…и ещё N»). */
        public int rows() {
            int n = moreLine ? 1 : 0;
            for (int i = 0; i < headerShown.length; i++) n += (headerShown[i] ? 1 : 0) + membersShown[i];
            return n;
        }
    }

    /**
     * План строк своей команды в высоте {@code availH}: строка от {@code prefRow} вниз до {@code minRow}, пока все не
     * влезут; не влезли и на минимуме — чужие отряды сворачиваются снизу вверх; не влезли и так — обрезка с «…и ещё
     * N» на заранее оставленной строке.
     */
    public static Plan plan(int availH, int minRow, int prefRow, List<Squad> squads) {
        int n = squads.size();
        boolean[] collapsed = new boolean[n];
        int min = Math.max(1, minRow);
        int pref = Math.max(min, prefRow);
        int full = rows(squads, collapsed);
        for (int r = pref; r >= min; r--) {
            if (full * r <= availH) return shown(r, squads, collapsed);
        }
        for (int i = n - 1; i >= 0; i--) {
            if (squads.get(i).mine() || squads.get(i).members() == 0) continue;
            collapsed[i] = true;
            if (rows(squads, collapsed) * min <= availH) return shown(min, squads, collapsed);
        }
        // не влезает и свёрнутым: строки по порядку, последняя — «…и ещё N»
        int cap = Math.max(0, availH / min - 1);
        boolean[] header = new boolean[n];
        int[] members = new int[n];
        int used = 0, hidden = 0;
        for (int i = 0; i < n; i++) {
            Squad s = squads.get(i);
            if (used < cap) {
                header[i] = true;
                used++;
                if (!collapsed[i]) {
                    int take = Math.min(s.members(), cap - used);
                    members[i] = take;
                    used += take;
                    hidden += s.members() - take;
                }
            } else {
                hidden += s.members();
            }
        }
        boolean more = hidden > 0 && availH / min > 0;
        return new Plan(min, collapsed, header, members, hidden, more);
    }

    private static Plan shown(int rowH, List<Squad> squads, boolean[] collapsed) {
        int n = squads.size();
        boolean[] header = new boolean[n];
        int[] members = new int[n];
        for (int i = 0; i < n; i++) {
            header[i] = true;
            members[i] = collapsed[i] ? 0 : squads.get(i).members();
        }
        return new Plan(rowH, collapsed, header, members, 0, false);
    }

    private static int rows(List<Squad> squads, boolean[] collapsed) {
        int n = 0;
        for (int i = 0; i < squads.size(); i++)
            n += 1 + (collapsed[i] ? 0 : squads.get(i).members());
        return n;
    }

    /**
     * План списка врага (только ники и пинг).
     *
     * @param subColumns подколонок
     * @param subW ширина подколонки
     * @param perColumn строк в подколонке
     * @param shown показано игроков
     * @param hidden не показано — «…и ещё N» в последней ячейке
     */
    public record EnemyPlan(int subColumns, int subW, int perColumn, int shown, int hidden) {
        /** Левый край подколонки {@code i} (смещение от колонки команды). */
        public int subX(int i, int gap) {
            return i * (subW + gap);
        }
    }

    /**
     * Враг: в одну колонку, если все влезают; иначе в подколонки (не уже краткой строки с ником {@code nickMin}); не
     * влезли и так — последняя ячейка отдана «…и ещё N».
     */
    public static EnemyPlan enemyPlan(int availH, int colW, int rowH, int players, Metrics m) {
        int per = rowH <= 0 ? 0 : Math.max(0, availH / rowH);
        int gap = m.gap() * 2;
        int maxSub = Math.max(1, (colW + gap) / (minBrief(m) + gap));
        int sub = 1;
        if (per > 0 && players > per) sub = Math.min(maxSub, (players + per - 1) / per);
        int subW = Math.max(0, (colW - (sub - 1) * gap) / sub);
        int cap = per * sub;
        if (players <= cap) return new EnemyPlan(sub, subW, per, players, 0);
        int shown = Math.max(0, cap - 1);
        return new EnemyPlan(sub, subW, per, shown, players - shown);
    }

    // ================================================================ подвал

    /**
     * Ячейки подвала справа налево (как строка сервера у Squad): ячейка {@code i} шириной {@code widths[i]}, порядок
     * слева направо. Не влезающие слева отбрасываются (ширина 0) — самая правая (главная) остаётся всегда.
     */
    public static Rect[] footerCells(Rect footer, int gap, int... widths) {
        Rect[] out = new Rect[widths.length];
        int x = footer.right();
        boolean full = false;
        for (int i = widths.length - 1; i >= 0; i--) {
            int w = Math.max(0, widths[i]);
            if (!full && (x - w >= footer.x() || i == widths.length - 1)) {
                int cw = Math.min(w, x - footer.x());
                out[i] = Rect.of(x - cw, footer.y(), Math.max(0, cw), footer.h());
                x -= cw + gap;
            } else {
                full = true;
                out[i] = Rect.of(footer.x(), footer.y(), 0, 0);
            }
        }
        return out;
    }

    private static int nameRoom(int w, Metrics m, boolean role, boolean badge, boolean rev) {
        int used = m.tag() + m.gap(); // тег SL слева
        used += m.state() + m.gap() + m.num() + m.gap() + m.ping() + m.gap();
        if (rev) used += m.num() + m.gap();
        if (role) used += m.role() + m.gap();
        if (badge) used += m.badge() + m.gap();
        return w - used;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
