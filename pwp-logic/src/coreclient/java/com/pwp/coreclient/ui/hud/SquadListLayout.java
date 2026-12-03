package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.ui.layout.Rect;

/**
 * Раскладка списка отряда низ-лево (UI-32, этап 1.1; Squad {@code A_0450_squad_list_zoom.jpg}, SQUAD_UI §11):
 *
 * <pre>
 *  ┌──────────────────────────┐   подложка 0,45 чёрного, без рамки
 *  │ (9) ИМЯ ОТРЯДА           │   шапка: номер и имя отряда зелёным
 *  │▌◇ ник лидера          ▣ │   строка: черта звена · значок роли · ник · значок состояния
 *  │▌◇ ник                 ◁ │
 *  │  +N                      │   строка «ещё N» — место зарезервировано, если бойцы не влезли
 *  │ [Y] Скрыть               │   подсказка клавиши (только если клавиша назначена)
 *  └──────────────────────────┘
 * </pre>
 *
 * Ширина — 13 % экрана в базовых единицах HUD (Squad ≈ 12 %), не уже {@link #MIN_W} и не шире {@link #MAX_W} и левой
 * колонки зон. Низ — над стеком HP/БК, верх — не выше занятого левым стеком места (голосования, кровотечение, голос): список
 * растёт вверх по числу бойцов и ужимается по лестнице: сначала уходит подсказка клавиши, потом строки бойцов (последняя
 * видимая — «+N»). Не влезает шапка и один боец — список не рисуется (лучше скрыть, чем наложить).
 *
 * <p>Все размеры в {@link Result} — GUI-пиксели; внутри панели рендерер рисует в базовых единицах с масштабом
 * {@link Result#scale()} (как {@code HudDraw.begin}). Чистая логика без Minecraft.
 */
public final class SquadListLayout {
    private SquadListLayout() {}

    /** Доля ширины экрана (Squad ≈ 12 %; у шрифта Minecraft ники шире). */
    public static final double WIDTH_FRACTION = 0.13;
    /** Ширина в базовых единицах: не уже (ник ≈ 11 знаков) и не шире (16 знаков + значки). */
    public static final int MIN_W = 104;

    public static final int MAX_W = 140;
    /** Внутренний отступ подложки. */
    public static final int PAD = 3;
    /** Шапка: строка 9 + зазор. */
    public static final int HEADER_H = 12;
    /** Вторая строка шапки (длинное имя отряда переносится, а не режется «…»). */
    public static final int HEADER_LINE = 10;
    /** Шапка: квадрат номера 9 и зазор 3 — имя отряда начинается за ним. */
    public static final int HEADER_TEXT_X = PAD + 9 + 3;
    /** Строка бойца: строка 9 + 2. */
    public static final int ROW_H = 11;
    /** Подсказка «[Y] Скрыть»: квадрат клавиши 12 + зазор сверху 1. */
    public static final int HINT_H = 13;
    /** Черта звена, значок роли, значок состояния, зазоры строки. */
    public static final int STRIPE = 2;

    public static final int ICON = 9;
    public static final int STATE = 8;
    public static final int ROW_GAP = 3;

    /**
     * Результат раскладки.
     *
     * @param panel подложка (GUI)
     * @param header строка шапки (GUI)
     * @param firstRow первая строка бойца (GUI); следующие — со сдвигом {@link #rowH()}
     * @param rowH высота строки (GUI)
     * @param more строка «+N» (нулевая — не нужна)
     * @param hint строка подсказки клавиши (нулевая — нет места или клавиша не назначена)
     * @param visible сколько бойцов показано
     * @param hidden сколько скрыто под «+N»
     * @param baseW ширина панели в базовых единицах
     * @param nameW ширина под ник в базовых единицах
     * @param scale масштаб HUD (базовые единицы → GUI)
     * @param shown список рисуется
     */
    public record Result(
            Rect panel,
            Rect header,
            Rect firstRow,
            int rowH,
            Rect more,
            Rect hint,
            int visible,
            int hidden,
            int baseW,
            int nameW,
            float scale,
            boolean shown) {

        /** Строка бойца {@code i} (0..visible-1) в GUI-пикселях. */
        public Rect row(int i) {
            return Rect.of(firstRow.x(), firstRow.y() + i * rowH, firstRow.w(), rowH);
        }

        static Result none(float s) {
            Rect z = Rect.of(0, 0, 0, 0);
            return new Result(z, z, z, 0, z, z, 0, 0, 0, 0, s, false);
        }
    }

    /**
     * Высота строки бойца у Squad — доля высоты экрана (кадр A_0450_hud 800 × 450: 9 строк ≈ 85 px, строка ≈ 2,1 %).
     * При 1080p GUI 2 наша строка 11 GUI-px = 2,0 % — вровень; на больших окнах при том же GUI шрифт Minecraft не растёт,
     * и список становился мельче Squad (slot4) — {@link #listScale} поднимает его.
     */
    public static final double ROW_SHARE_H = 0.021;

    /**
     * Масштаб списка: масштаб HUD × наибольший «чистый» шаг (целое число пикселей окна на пиксель шрифта: при GUI 2 —
     * ×1,5, ×2), при котором строка не крупнее строки Squad больше чем на 10 % и панель минимальной ширины встаёт в
     * колонку {@code columnW} (GUI). На 1080p GUI 2 и меньших окнах — ×1 (как было).
     *
     * @param screenH высота экрана (GUI)
     * @param hudScale масштаб HUD (настройка игрока)
     * @param guiScale масштаб GUI Minecraft
     * @param columnW ширина левой колонки зон (GUI)
     */
    public static float listScale(int screenH, float hudScale, double guiScale, int columnW) {
        float hs = hudScale <= 0F ? 1F : hudScale;
        if (guiScale < 1) return hs;
        double target = screenH * ROW_SHARE_H * 1.1 / ROW_H;
        int g = (int) Math.round(guiScale);
        float best = 1F;
        for (int k = g + 1; k <= 2 * g; k++) {
            float step = k / (float) g;
            if (step > target + 1e-6) break;
            if (MIN_W * step * hs > columnW) break;
            best = step;
        }
        return hs * best;
    }

    /** Ширина панели в базовых единицах для экрана {@code screenW} (GUI) и масштаба HUD {@code s}. */
    public static int baseWidth(int screenW, float s) {
        float sc = s <= 0F ? 1F : s;
        int w = (int) Math.round(screenW * WIDTH_FRACTION / sc);
        return Math.max(MIN_W, Math.min(MAX_W, w));
    }

    /** Ширина под ник в строке бойца (базовые единицы). */
    public static int nameWidth(int baseW) {
        int left = PAD + STRIPE + 2 + ICON + ROW_GAP;
        int right = ROW_GAP + STATE + PAD;
        return Math.max(0, baseW - left - right);
    }

    /** Высота панели в базовых единицах: {@code rows} строк бойцов (с «+N»), с подсказкой или без. */
    public static int baseHeight(int rows, boolean hint) {
        return PAD + HEADER_H + rows * ROW_H + (hint ? HINT_H : 0) + PAD;
    }

    /**
     * Раскладка внутри зон HUD: панель у левого края левой колонки, низ — над занятым стеком низ-лево, верх — не выше
     * {@code occupiedTop} (низ занятого левым стеком места этого кадра; {@code Integer.MIN_VALUE} — левый стек пуст).
     *
     * @param z зоны HUD
     * @param occupiedTop низ занятого в левом стеке (GUI) или {@code Integer.MIN_VALUE}
     * @param bottomLeftTop верх занятого в стеке низ-лево (HP, БК) (GUI); {@code z.bottomLeft().bottom()} — стек пуст,
     *     список опускается к нижнему полю HUD ({@link #floor})
     * @param members бойцов в отряде
     * @param hint клавиша скрытия назначена — показать подсказку
     */
    public static Result inZones(HudZones z, int occupiedTop, int bottomLeftTop, int members, boolean hint) {
        return inZones(z, occupiedTop, bottomLeftTop, members, hint, 1);
    }

    /** То же с шапкой в {@code headerLines} строк (1 или 2: имя отряда не влезло в ширину — перенос). */
    public static Result inZones(
            HudZones z, int occupiedTop, int bottomLeftTop, int members, boolean hint, int headerLines) {
        return inZones(z, occupiedTop, bottomLeftTop, members, hint, headerLines, z.scale());
    }

    /** То же с масштабом списка {@code scale} (см. {@link #listScale}) вместо масштаба HUD. */
    public static Result inZones(
            HudZones z, int occupiedTop, int bottomLeftTop, int members, boolean hint, int headerLines, float scale) {
        return inZones(z, occupiedTop, bottomLeftTop, members, hint, headerLines, scale, Integer.MAX_VALUE);
    }

    /**
     * То же с чужим блоком внизу слева: низ списка не ниже {@code foreignTop − GAP} (GUI). В технике это HUD SBW
     * ({@link HudZones#sbwVehicleHud}): список мест, скорость и полосы лежали прямо на списке отряда (проба 03.12);
     * {@code Integer.MAX_VALUE} — чужого блока нет.
     */
    public static Result inZones(
            HudZones z,
            int occupiedTop,
            int bottomLeftTop,
            int members,
            boolean hint,
            int headerLines,
            float scale,
            int foreignTop) {
        Rect col = z.leftColumn();
        int gap = z.u(HudZones.GAP);
        int top = occupiedTop == Integer.MIN_VALUE ? col.y() : Math.max(col.y(), occupiedTop + gap);
        int bottom = bottomLeftTop >= z.bottomLeft().bottom()
                ? floor(z, col.x(), panelWidth(z.width(), scale, col.w()))
                : Math.min(col.bottom(), bottomLeftTop - gap);
        if (foreignTop != Integer.MAX_VALUE) bottom = Math.min(bottom, foreignTop - gap);
        return compute(z.width(), scale, col.x(), col.w(), top, bottom, members, hint, headerLines);
    }

    /** Ширина панели (GUI) при масштабе {@code s} в колонке {@code maxW}. */
    static int panelWidth(int screenW, float s, int maxW) {
        float sc = s <= 0F ? 1F : s;
        int base = Math.min(baseWidth(screenW, sc), (int) Math.floor(maxW / sc));
        return Math.round(base * sc);
    }

    /**
     * Низ списка, когда стек низ-лево пуст (HUD v2: HP/БК — низ-право): как у Squad, у нижнего поля HUD (A_0450_hud:
     * низ списка ≈ 97 % высоты). Шире места левее хотбара — над ярусами низ-центра (хотбар, фидбек, лента, контекст).
     */
    static int floor(HudZones z, int x, int w) {
        int gap = z.u(HudZones.GAP);
        int edgeBottom = z.height() - z.u(HudZones.EDGE);
        if (x + w <= z.hotbar().x() - gap) return edgeBottom;
        int centerTop = z.context().h() > 0 ? z.context().y() : z.feed().y();
        return Math.min(edgeBottom, centerTop - gap);
    }

    /** Ширина под имя отряда в шапке (базовые единицы). */
    public static int headerTextWidth(int baseW) {
        return Math.max(0, baseW - HEADER_TEXT_X - PAD);
    }

    /**
     * Раскладка в полосе {@code [top, bottom]} (GUI) у левого края {@code x}, не шире {@code maxW} (GUI).
     *
     * @param screenW ширина экрана (GUI)
     * @param s масштаб HUD
     */
    public static Result compute(
            int screenW, float s, int x, int maxW, int top, int bottom, int members, boolean hint) {
        return compute(screenW, s, x, maxW, top, bottom, members, hint, 1);
    }

    /** То же с шапкой в {@code headerLines} строк. */
    public static Result compute(
            int screenW, float s, int x, int maxW, int top, int bottom, int members, boolean hint, int headerLines) {
        int hl = Math.max(1, Math.min(2, headerLines));
        Result r = computeAt(screenW, s, x, maxW, top, bottom, members, hint, hl);
        // крупный масштаб HUD и бойцы не влезли — шаг лестницы «меньшая роль текста», но не мельче ×1 (свод, раздел 24)
        if (s > 1F && (!r.shown() || r.hidden() > 0)) {
            Result small = computeAt(screenW, 1F, x, maxW, top, bottom, members, hint, hl);
            if (small.shown() && (!r.shown() || small.visible() > r.visible())) return small;
        }
        return r;
    }

    private static Result computeAt(
            int screenW, float s, int x, int maxW, int top, int bottom, int members, boolean hint, int headerLines) {
        float sc = s <= 0F ? 1F : s;
        int n = Math.max(0, members);
        int maxBase = (int) Math.floor(maxW / sc);
        int baseW = Math.min(baseWidth(screenW, sc), maxBase);
        // уже минимума — ники не читаются; лучше не рисовать
        if (baseW < MIN_W || n == 0) return Result.none(sc);
        // считаем в GUI-пикселях из уже округлённых частей: сумма частей = высота панели (без «вылезания» строк)
        int pad = Math.round(PAD * sc);
        int headerH = Math.round((HEADER_H + (headerLines - 1) * HEADER_LINE) * sc);
        int rowH = Math.max(1, Math.round(ROW_H * sc));
        int hintH = Math.round(HINT_H * sc);
        int space = bottom - top;
        int fixed = 2 * pad + headerH;
        // лестница: с подсказкой → без подсказки; строки бойцов — SideList (последняя видимая — «+N»)
        boolean withHint = hint;
        int visible = SideList.visible(space, fixed + (withHint ? hintH : 0), rowH, n, 1);
        if (withHint && visible != n) {
            int noHint = SideList.visible(space, fixed, rowH, n, 1);
            if (noHint != SideList.NONE && (visible == SideList.NONE || noHint > visible)) {
                withHint = false;
                visible = noHint;
            }
        }
        if (visible == SideList.NONE) return Result.none(sc);
        int rows = SideList.rows(visible, n);
        int w = Math.round(baseW * sc);
        int h = fixed + rows * rowH + (withHint ? hintH : 0);
        int y = bottom - h;
        Rect panel = Rect.of(x, y, w, h);
        Rect header = Rect.of(x, y + pad, w, headerH);
        Rect firstRow = Rect.of(x, header.bottom(), w, rowH);
        Rect more = visible < n ? Rect.of(x, firstRow.y() + visible * rowH, w, rowH) : Rect.of(0, 0, 0, 0);
        int rowsEnd = firstRow.y() + rows * rowH;
        Rect hintR = withHint ? Rect.of(x, rowsEnd, w, hintH) : Rect.of(0, 0, 0, 0);
        return new Result(
                panel, header, firstRow, rowH, more, hintR, visible, n - visible, baseW, nameWidth(baseW), sc, true);
    }
}
