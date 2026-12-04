package com.pwp.coreclient.ui.layout;

import java.util.ArrayList;
import java.util.List;

/**
 * Раскладка тактической карты по Squad (UI-25, UI_DIFF.md «Карта M», SQUAD_MAP_DETAIL.md §1–2, §5, §7, §9.1; кадры
 * {@code C_0222_map_overlay}, {@code H_0141_map_top_bar}, {@code H_0141_map_scale_bottom}, {@code wiki_commander_map}).
 * Названа {@code MapScreenLayout}, чтобы не путать с раскладкой карты матча {@code warfare.layout.MapLayout}.
 *
 * <p><b>Карта M</b> («командная карта» Squad, решение владельца — полный экран):
 *
 * <pre>
 *  ОТРЯДЫ ====== 25,5 % | [Позиция: C4-7] [Курсор: D5-1]      [флаг 605] [⏱ 12:40] [▣][★]   строка 14 px
 *  список отрядов       | +-------------------------------------------------------------+
 *                       | |A    B    C    D       (сетка и подписи — слои карты)          |
 *                       | |[★ ПОДДЕРЖКА]                                                 |
 *                       | |[ список ударов ]                                             |
 *                       | |                                                     100 м —  |
 *                       | |[админ: телепорт]                                    300 м —— |
 *  [имя] [создать]      | |[подсказка прицела, две строки]                      900 м ———|
 *                       | |                                         Такмачка · Разминка  |
 *                       | +-------------------------------------------------------------+
 * </pre>
 *
 * Без рамки, без розы «С», без плашки зума и подписи клавиш (в Squad их нет, §8). Техника — окном по значку в строке
 * ({@link #window}), не постоянной колонкой.
 *
 * <p><b>Быстрая карта</b> (держать {@code CapsLock}): панель справа прежнего размера ({@link #quickPanel} — её читают HUD
 * и превью), внутри — строка «позиция · тикеты · время» и карта-квадрат на всю оставшуюся площадь.
 *
 * <p>Пределы текста (свод, раздел 24): позиция «Позиция: AA99-9» — до 20 знаков; тикеты — «9999» (ширина резервируется
 * под максимум); часы — «88:88:88»; имя карты · режим — до 28 + 24 знаков, не режется: не влезло — вызывающий берёт
 * одно имя карты. Строки списка ударов — значок, название (≤ 24), «готово / 88:88».
 */
public final class MapScreenLayout {
    private MapScreenLayout() {}

    /** Доли колонок: отряды · карта (Squad: отряды 25 %, карта x 28–99 %). */
    public static final double[] COLUMNS = {25.5, 74.5};

    /** Строка над картой = строка текста + 5 (14 при шрифте 9 — как у Squad при GUI 2). */
    public static final int ROW_PAD = 5;

    /** Зазор между значками строки. */
    public static final int ICON_GAP = 2;
    /** Отступ плашек карты от края области без подписей сетки. */
    public static final int MAP_PAD = 4;
    /** Строка «имя отряда + создать» внизу колонки отрядов. */
    public static final int CREATE_ROW_H = 16;
    /** Зазор между строками списка ударов. */
    public static final int SUPPORT_ROW_GAP = 2;
    /** Подсказка прицела слева от шкалы — не уже этого, иначе — над шкалой во всю ширину. */
    public static final int HINT_MIN_W = 120;
    /** Окно техники: доли экрана (Squad 52 × 60 %) и минимум. */
    public static final double WINDOW_W = 0.52;

    public static final double WINDOW_H = 0.60;
    public static final int WINDOW_MIN_W = 280;
    public static final int WINDOW_MIN_H = 160;

    /** Высота строки над картой. */
    public static int rowHeight(int lh) {
        return lh + ROW_PAD;
    }

    /** Высота шкалы: {@link MapScaleBar#COUNT} строк текста. */
    public static int scaleHeight(int lh) {
        return MapScaleBar.COUNT * (lh + 1);
    }

    /** Высота подсказки на {@code lines} строк (с полями плашки); 0 — подсказки нет. */
    public static int hintHeight(int lh, int lines) {
        return lines <= 0 ? 0 : lines * (lh + 2) + 2;
    }

    // ================================================================ плашки поверх карты

    /**
     * Что нужно положить поверх карты (ширины — по самому длинному тексту, 0 — элемента нет).
     *
     * @param gridTopH полоса букв сетки сверху (подписи слоя карты)
     * @param gridLeftW колонка цифр сетки слева
     * @param mapNameW «Карта · Режим» под шкалой
     * @param scaleW шкала: подпись + линия
     * @param supportW кнопка «★ Поддержка» (командир)
     * @param supportRows строк в списке ударов (0 — список закрыт)
     * @param supportListW ширина строки списка
     * @param adminTpW кнопка админа «Телепорт сюда»
     * @param hintLines строк подсказки прицела (резерв места даже без подсказки — соседи не прыгают)
     */
    public record OverlayNeeds(
            int gridTopH,
            int gridLeftW,
            int mapNameW,
            int scaleW,
            int supportW,
            int supportRows,
            int supportListW,
            int adminTpW,
            int hintLines) {}

    /** Плашки поверх карты; невидимое — нулевого размера. {@code supportRows} — сколько строк списка влезло. */
    public record Overlay(
            Rect free,
            Rect support,
            Rect supportList,
            int supportRows,
            Rect scale,
            Rect mapName,
            Rect hint,
            Rect adminTp) {

        /** Всё, что подписи карты ({@code LabelPlacer}) должны обходить. */
        public List<Rect> blocks() {
            List<Rect> out = new ArrayList<>();
            for (Rect r : new Rect[] {support, supportList, scale, mapName, hint, adminTp})
                if (r.w() > 0 && r.h() > 0) out.add(r);
            return out;
        }

        /** Всё, сдвинутое на (dx, dy) — выезд быстрой карты из-за края. */
        public Overlay translate(int dx, int dy) {
            return new Overlay(
                    free.translate(dx, dy),
                    support.translate(dx, dy),
                    supportList.translate(dx, dy),
                    supportRows,
                    scale.translate(dx, dy),
                    mapName.translate(dx, dy),
                    hint.translate(dx, dy),
                    adminTp.translate(dx, dy));
        }

        /** Строка {@code i} списка ударов. */
        public Rect supportRow(int i, int lh) {
            int step = rowHeight(lh) + SUPPORT_ROW_GAP;
            return Rect.of(supportList.x(), supportList.y() + i * step, supportList.w(), rowHeight(lh));
        }
    }

    private static final Rect ZERO = Rect.of(0, 0, 0, 0);

    /** Плашки поверх области карты {@code map}: шкала и имя карты справа внизу, подсказка и телепорт слева внизу. */
    public static Overlay overlay(Rect map, int lh, OverlayNeeds n) {
        int pad = MAP_PAD, rowH = rowHeight(lh);
        Rect inner = map.inset(n.gridLeftW() + pad, n.gridTopH() + pad, pad, pad);
        if (inner.w() <= 0 || inner.h() <= 0) return new Overlay(inner, ZERO, ZERO, 0, ZERO, ZERO, ZERO, ZERO);

        int nameW = Math.min(Math.max(0, n.mapNameW()), inner.w());
        Rect name =
                nameW > 0 && inner.h() >= lh ? Rect.of(inner.right() - nameW, inner.bottom() - lh, nameW, lh) : ZERO;
        int scaleH = scaleHeight(lh);
        int scaleW = Math.min(Math.max(0, n.scaleW()), inner.w() / 2);
        int scaleBottom = name.h() > 0 ? name.y() - 2 : inner.bottom();
        Rect scale = scaleW > 0 && scaleBottom - scaleH >= inner.y()
                ? Rect.of(inner.right() - scaleW, scaleBottom - scaleH, scaleW, scaleH)
                : ZERO;

        int hh = hintHeight(lh, n.hintLines());
        Rect hint = ZERO;
        if (hh > 0) {
            int edge = inner.right();
            if (scale.w() > 0) edge = Math.min(edge, scale.x());
            if (name.w() > 0) edge = Math.min(edge, name.x());
            int hw = edge - pad - inner.x();
            if (hw >= HINT_MIN_W) {
                hint = Rect.of(inner.x(), inner.bottom() - hh, hw, hh);
            } else {
                int top = inner.bottom();
                if (scale.h() > 0) top = Math.min(top, scale.y());
                if (name.h() > 0) top = Math.min(top, name.y());
                if (top - pad - hh >= inner.y()) hint = Rect.of(inner.x(), top - pad - hh, inner.w(), hh);
            }
        }

        Rect admin = ZERO;
        if (n.adminTpW() > 0) {
            int base = hint.h() > 0 ? hint.y() - pad : inner.bottom();
            int room = hint.w() > 0 ? hint.w() : edgeLeftOf(inner, scale, name, pad);
            int aw = Math.min(n.adminTpW(), room);
            if (aw > 0 && base - rowH >= inner.y()) admin = Rect.of(inner.x(), base - rowH, aw, rowH);
        }

        Rect support = ZERO, list = ZERO;
        int rows = 0;
        if (n.supportW() > 0 && inner.h() >= rowH) {
            support = Rect.of(inner.x(), inner.y(), Math.min(n.supportW(), inner.w()), rowH);
            if (n.supportRows() > 0) {
                int lw = Math.min(Math.max(n.supportListW(), support.w()), inner.w());
                int limit = inner.bottom();
                for (Rect c : new Rect[] {admin, hint, scale, name}) {
                    if (c.w() <= 0 || c.h() <= 0) continue;
                    boolean overlapX = c.x() < inner.x() + lw && inner.x() < c.right();
                    if (overlapX) limit = Math.min(limit, c.y() - pad);
                }
                int top = support.bottom() + SUPPORT_ROW_GAP;
                int step = rowH + SUPPORT_ROW_GAP;
                rows = Math.max(0, Math.min(n.supportRows(), (limit - top + SUPPORT_ROW_GAP) / step));
                if (rows > 0) list = Rect.of(inner.x(), top, lw, rows * step - SUPPORT_ROW_GAP);
            }
        }
        return new Overlay(inner, support, list, rows, scale, name, hint, admin);
    }

    /** Ширина слева от шкалы и имени карты (для плашек нижнего левого угла). */
    private static int edgeLeftOf(Rect inner, Rect scale, Rect name, int pad) {
        int edge = inner.right();
        if (scale.w() > 0) edge = Math.min(edge, scale.x() - pad);
        if (name.w() > 0) edge = Math.min(edge, name.x() - pad);
        return Math.max(0, edge - inner.x());
    }

    // ================================================================ строка над картой

    /** Строка «позиция · курсор · тикеты · время · значки»; не влезшее — нулевой ширины. */
    public record InfoRow(Rect row, Rect position, Rect cursor, Rect tickets, Rect clock, Rect[] icons) {
        public InfoRow translate(int dx, int dy) {
            Rect[] ic = new Rect[icons.length];
            for (int i = 0; i < ic.length; i++) ic[i] = icons[i].translate(dx, dy);
            return new InfoRow(
                    row.translate(dx, dy),
                    position.translate(dx, dy),
                    cursor.translate(dx, dy),
                    tickets.translate(dx, dy),
                    clock.translate(dx, dy),
                    ic);
        }
    }

    /**
     * Строка над картой. Значки — справа (квадраты высотой строки), позиция — слева. Остальное по важности: тикеты,
     * часы, курсор — кладётся, только если влезает целиком (без «…»). Порядок справа налево, как у Squad:
     * значки, часы, тикеты.
     */
    public static InfoRow infoRow(Rect row, int gap, int positionW, int cursorW, int ticketsW, int clockW, int icons) {
        int rowH = row.h();
        int n = Math.max(0, icons);
        int iconsW = n > 0 ? n * rowH + (n - 1) * ICON_GAP : 0;
        if (iconsW > row.w()) {
            n = Math.max(0, (row.w() + ICON_GAP) / (rowH + ICON_GAP));
            iconsW = n > 0 ? n * rowH + (n - 1) * ICON_GAP : 0;
        }
        Rect[] iconR = new Rect[n];
        int ix = row.right() - iconsW;
        for (int i = 0; i < n; i++) iconR[i] = Rect.of(ix + i * (rowH + ICON_GAP), row.y(), rowH, rowH);

        int x0 = row.x();
        int x1 = row.right() - iconsW - (n > 0 ? gap : 0);
        int pw = Math.max(0, Math.min(positionW, x1 - x0));
        Rect position = pw > 0 ? Rect.of(x0, row.y(), pw, rowH) : ZERO;
        if (pw > 0) x0 += pw + gap;

        int avail = x1 - x0;
        boolean tk = ticketsW > 0 && ticketsW <= avail;
        if (tk) avail -= ticketsW + gap;
        boolean ck = clockW > 0 && clockW <= avail;
        if (ck) avail -= clockW + gap;
        boolean cu = cursorW > 0 && cursorW <= avail;

        Rect clock = ZERO, tickets = ZERO, cursor = ZERO;
        int rx = x1;
        if (ck) {
            clock = Rect.of(rx - clockW, row.y(), clockW, rowH);
            rx = clock.x() - gap;
        }
        if (tk) tickets = Rect.of(rx - ticketsW, row.y(), ticketsW, rowH);
        if (cu) cursor = Rect.of(x0, row.y(), cursorW, rowH);
        return new InfoRow(row, position, cursor, tickets, clock, iconR);
    }

    // ================================================================ карта M

    /**
     * Что нужно экрану карты M.
     *
     * @param colHead высота шапки плоской колонки (UIFlatColumn.headerHeight)
     * @param colPad поле внутри колонки
     * @param createRow игрок без отряда — внизу колонки строка «имя + создать»
     * @param icons значков справа в строке (техника, поддержка)
     */
    public record Needs(
            int colHead,
            int colPad,
            boolean createRow,
            int positionW,
            int cursorW,
            int ticketsW,
            int clockW,
            int icons,
            OverlayNeeds overlay) {}

    /** Карта M: колонка отрядов, строка над картой, карта и плашки на ней. */
    public record Full(
            Rect squads, Rect squadBody, Rect squadList, Rect createRow, InfoRow info, Rect map, Overlay overlay) {}

    public static Full full(int w, int h, int lh, Needs n) {
        int m = GridGuide.margin(w);
        int gap = GridGuide.gap(w);
        int rowH = rowHeight(lh);
        Rect content = Rect.of(m, m, Math.max(0, w - 2 * m), Math.max(0, h - 2 * m));
        Rect[] cols = GridGuide.columns(content, gap, COLUMNS);
        Rect squads = cols[0], right = cols[1];

        Rect body = Rect.of(
                squads.x() + n.colPad(),
                squads.y() + n.colHead() + n.colPad(),
                Math.max(0, squads.w() - 2 * n.colPad()),
                Math.max(0, squads.h() - n.colHead() - 2 * n.colPad()));
        Rect create = ZERO, list = body;
        if (n.createRow() && body.h() >= CREATE_ROW_H) {
            create = Rect.of(body.x(), body.bottom() - CREATE_ROW_H, body.w(), CREATE_ROW_H);
            list = Rect.of(body.x(), body.y(), body.w(), Math.max(0, create.y() - GridGuide.STEP - body.y()));
        }

        Rect row = Rect.of(right.x(), right.y(), right.w(), rowH);
        InfoRow info = infoRow(row, gap, n.positionW(), n.cursorW(), n.ticketsW(), n.clockW(), n.icons());
        Rect map = Rect.of(right.x(), row.bottom() + gap, right.w(), Math.max(0, right.bottom() - row.bottom() - gap));
        return new Full(squads, body, list, create, info, map, overlay(map, lh, n.overlay()));
    }

    // ================================================================ окно техники

    /** Окно поверх карты (Squad «Vehicles» 52 × 60 %): рамка, кнопка закрытия в шапке, содержимое. */
    public record Window(Rect frame, Rect close, Rect body, int captionRoom) {}

    public static Window window(int w, int h, int lh, int colHead, int colPad) {
        int m = GridGuide.margin(w);
        int maxW = Math.max(0, w - 2 * m), maxH = Math.max(0, h - 2 * m);
        int ww = clamp((int) Math.round(w * WINDOW_W), Math.min(WINDOW_MIN_W, maxW), maxW);
        int wh = clamp((int) Math.round(h * WINDOW_H), Math.min(WINDOW_MIN_H, maxH), maxH);
        Rect frame = Rect.of((w - ww) / 2, (h - wh) / 2, ww, wh);
        int rowH = rowHeight(lh);
        int cy = frame.y() + Math.max(0, (colHead - 2 - rowH) / 2);
        Rect close = Rect.of(frame.right() - colPad / 2 - rowH, cy, rowH, rowH);
        Rect body = Rect.of(
                frame.x() + colPad,
                frame.y() + colHead + colPad,
                Math.max(0, ww - 2 * colPad),
                Math.max(0, wh - colHead - 2 * colPad));
        int captionRoom = Math.max(0, close.x() - colPad - (frame.x() + colPad));
        return new Window(frame, close, body, captionRoom);
    }

    // ================================================================ быстрая карта

    /** Сторона карты прежней формулы (настройка «Размер боковой карты»). */
    public static int quickSide(int h, float setting) {
        return Math.max(0, (int) ((h - 60) / 1.3F * setting));
    }

    /** Панель быстрой карты — та же геометрия, что раньше (HUD ужимает правый стек над ней). */
    public static Rect quickPanel(int w, int h, float setting) {
        int side = quickSide(h, setting);
        int pw = side + 30, ph = side + 40;
        return Rect.of(w - pw - 10, (h - ph) / 2, pw, ph);
    }

    /** Быстрая карта: панель, строка сверху, карта-квадрат на всю оставшуюся площадь, плашки. */
    public record Quick(Rect panel, InfoRow info, Rect map, Overlay overlay) {
        /** Сдвиг всей панели (анимация выезда справа). */
        public Quick translate(int dx, int dy) {
            return new Quick(
                    panel.translate(dx, dy), info.translate(dx, dy), map.translate(dx, dy), overlay.translate(dx, dy));
        }
    }

    /**
     * @param positionW «Позиция: C4-7»
     * @param positionShortW короткая форма «C4-7» — если полная не влезает рядом с тикетами (тикеты важнее)
     */
    public static Quick quick(
            int w,
            int h,
            float setting,
            int lh,
            int positionW,
            int positionShortW,
            int ticketsW,
            int clockW,
            OverlayNeeds n) {
        Rect panel = quickPanel(w, h, setting);
        int rowH = rowHeight(lh);
        Rect row = Rect.of(panel.x() + MAP_PAD, panel.y() + MAP_PAD, Math.max(0, panel.w() - 2 * MAP_PAD), rowH);
        int pos = positionW;
        if (pos + MAP_PAD + ticketsW > row.w()) pos = positionShortW;
        if (pos + MAP_PAD + ticketsW > row.w()) pos = 0;
        InfoRow info = infoRow(row, MAP_PAD, pos, 0, ticketsW, clockW, 0);
        Rect avail = Rect.of(
                row.x(),
                row.bottom() + MAP_PAD,
                row.w(),
                Math.max(0, panel.bottom() - MAP_PAD - (row.bottom() + MAP_PAD)));
        int s = Math.min(avail.w(), avail.h());
        Rect map = avail.align(s, s, Align.CENTER, Align.START);
        return new Quick(panel, info, map, overlay(map, lh, n));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
