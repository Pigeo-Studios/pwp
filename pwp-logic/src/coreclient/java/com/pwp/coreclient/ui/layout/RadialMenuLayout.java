package com.pwp.coreclient.ui.layout;

/**
 * Раскладка радиального меню «как Squad» (шаблон Ж свода, UI_DESIGN_SYSTEM раздел 18; SQUAD_UI.md §18, §24;
 * SQUAD_BUILD_LOGISTICS.md §3, §6.1). Чистая геометрия без Minecraft — её рисует {@code WarfareRadialScreen}.
 *
 * <pre>
 *                 [фишки запаса: стройка | патроны]         над диском (машина, ФОБ)
 *              .-''   слот 5     слот 0   ''-.               внешний Ø = 50 % высоты экрана
 *            /  «назад»                       \             внутренний Ø = 28 %
 *           |  слот 4    ( НАЗВАНИЕ  )  слот 1 |  +-----------------+
 *           |            (  ⛏ 500   )         |  | подсказка сбоку |  справа (не влезла — слева, затем под диском)
 *            \   слот 3            слот 2     /   +-----------------+
 *              '-..                    ..-'
 *                         ЛКМ — выбрать   ПКМ — назад            строка клавиш внизу экрана
 * </pre>
 *
 * Что измерено по кадрам Squad (`squad-frames/`) и стало правилом:
 *
 * <ul>
 *   <li><b>Граница секторов — на 12 часах</b> (G_0358: крест разрывов белого кольца сверху/снизу/слева/справа;
 *       D_1153: значки на 30°, 90°, 150°…). Слот k занимает [k·шаг, (k+1)·шаг] по часовой от «вверх».
 *   <li><b>Число слотов чётное и не меньше четырёх</b>: у ящика 5 действий в 6 слотах (D_1153, слот на 330° пуст),
 *       у раздела построек 3 постройки и «назад» в 4 слотах (G_0358). Пункты заполняют слоты по часовой с 12 часов,
 *       пустые остаются в конце — слева сверху.
 *   <li><b>«Назад» — последний слот</b> (слева сверху, G_0358: белый круг со стрелкой на среднем радиусе кольца).
 * </ul>
 */
public final class RadialMenuLayout {
    private RadialMenuLayout() {}

    /** Наименьшее число слотов (Squad: раздел из трёх построек + «назад» — четыре четверти). */
    public static final int MIN_SLOTS = 4;

    /** Внешний и внутренний диаметр — доли высоты экрана (Squad: 50 % и 28 %). */
    public static final double DIAMETER_H = 0.5;

    public static final double INNER_DIAMETER_H = 0.28;
    /**
     * Наименьшее поле от края экрана, px GUI. Настоящее поле — {@link #edge(int)}: поле экрана свода 1,5 % ({@link
     * GridGuide#margin}), как у всех экранов (проверка {@code LayoutAudit} меряет им же; при 8 подсказка у края
     * окна 854 × 480 выходила за поле — OUT_OF_BOUNDS slot3).
     */
    public static final int EDGE = GridGuide.MARGIN_MIN;

    /** Поле от края экрана шириной {@code w} (GUI): 1,5 % ширины, не меньше {@link #EDGE}. */
    public static int edge(int w) {
        return Math.max(EDGE, GridGuide.margin(w));
    }
    /**
     * Внешний радиус не меньше, если экран позволяет. Шрифт Minecraft в пикселях GUI не мельчает вместе с окном, а
     * Ø 50 % высоты у окна 854 × 480 (GUI 2, экран 240) — всего 60: в круг центра не входило «Construction» и подпись
     * падала до ×0,75 (TINY_TEXT slot4). При 82 хорда круга центра на строку — не меньше {@link #CENTER_WORD_MIN}.
     */
    public static final int OUTER_MIN = 82;
    /** Самое длинное слово подписи центра, которое обязано встать строкой при ×1 на любом окне (px GUI). */
    public static final int CENTER_WORD_MIN = 72;
    /**
     * Белое кольцо Squad — составное: дуги по секторам с явными зазорами на границах (G_0358, A_1850). Зазор — не меньше
     * {@link #RING_GAP_DEG} и не меньше {@link #RING_GAP_PX} по окружности.
     */
    public static final double RING_GAP_DEG = 5.0;

    public static final int RING_GAP_PX = 4;
    /** Наведённый сектор подрастает наружу на столько, px. */
    public static final int GROW = 4;
    /** Мёртвая зона в центре без действия центра, px. */
    public static final int DEADZONE = 10;
    /** Зазор от диска до подсказки и фишек. */
    public static final int GAP = 6;
    /** Значок сектора: крупный, если кольцо толщиной от {@link #BIG_RING}. */
    public static final int ICON = 16;

    public static final int ICON_BIG = 24;
    public static final int BIG_RING = 40;
    /** Высота строки текста (шрифт 9 + 1). */
    public static final int LINE_H = 10;

    /**
     * Сколько слотов у кольца.
     *
     * @param items пунктов
     * @param back есть ли слот «назад»
     */
    public static int slots(int items, boolean back) {
        int n = Math.max(0, items) + (back ? 1 : 0);
        if (n == 0) return 0;
        return Math.max(MIN_SLOTS, n + (n & 1));
    }

    /**
     * Кольцо на экране.
     *
     * @param cx центр
     * @param r0 внутренний радиус (там белое кольцо)
     * @param r1 внешний радиус
     * @param slots число слотов
     * @param items число пунктов (слоты 0..items-1)
     * @param backSlot слот «назад» или -1
     * @param icon размер значка в секторе
     */
    public record Ring(int cx, int cy, float r0, float r1, int slots, int items, int backSlot, int icon) {
        /** Угол слота, градусы от «вверх» по часовой. */
        public double step() {
            return slots == 0 ? 360.0 : 360.0 / slots;
        }

        public double start(int slot) {
            return slot * step();
        }

        public double center(int slot) {
            return (slot + 0.5) * step();
        }

        /** Средний радиус кольца — там стоят значки. */
        public float mid() {
            return (r0 + r1) / 2F;
        }

        public float thickness() {
            return r1 - r0;
        }

        /** Точка значка слота (центр). */
        public int[] iconAt(int slot) {
            double rad = Math.toRadians(center(slot));
            return new int[] {cx + (int) Math.round(Math.sin(rad) * mid()), cy - (int) Math.round(Math.cos(rad) * mid())
            };
        }

        /** Квадрат значка слота. */
        public Rect iconRect(int slot) {
            int[] c = iconAt(slot);
            return Rect.of(c[0] - icon / 2, c[1] - icon / 2, icon, icon);
        }

        /** Пункт слота: индекс пункта, {@link #BACK}, {@link #EMPTY}. */
        public int itemAt(int slot) {
            if (slot < 0) return EMPTY;
            if (slot == backSlot) return BACK;
            return slot < items ? slot : EMPTY;
        }

        /** Слот пункта (обратное к {@link #itemAt}). */
        public int slotOf(int item) {
            return item >= 0 && item < items ? item : -1;
        }

        /** Прямоугольник, описанный вокруг диска с учётом подрастания наведённого сектора. */
        public Rect bounds() {
            int r = (int) Math.ceil(r1 + GROW);
            return Rect.of(cx - r, cy - r, 2 * r, 2 * r);
        }
    }

    /** Толщина белого кольца по его радиусу (Squad: ≈1/25 радиуса; 3 px GUI при 1080p GUI 2), не тоньше 2. */
    public static int ringWidth(float r0) {
        return Math.max(2, Math.round(r0 / 25F));
    }

    /** Зазор между дугами белого кольца на границе слотов, градусы (не больше четверти слота). */
    public static double ringGapDeg(float r0, double step) {
        double px = r0 <= 0 ? RING_GAP_DEG : Math.toDegrees(RING_GAP_PX / (double) r0);
        return Math.min(step * 0.25, Math.max(RING_GAP_DEG, px));
    }

    /** Радиус круга текста в центре: внутри белого кольца, с полем 3 px. */
    public static float textRadius(Ring r) {
        return r.r0() - ringWidth(r.r0()) - 3;
    }

    /** Пункт «назад» в {@link Ring#itemAt}. */
    public static final int BACK = -2;
    /** Пустой слот или центр в {@link Ring#itemAt}. */
    public static final int EMPTY = -1;

    /**
     * Кольцо по центру экрана: Ø 50 % высоты, внутренний Ø 28 %, не выходит за поле экрана.
     *
     * @param w ширина экрана (GUI)
     * @param h высота экрана (GUI)
     */
    public static Ring ring(int w, int h, int items, boolean back) {
        int slots = slots(items, back);
        float want = (float) (h * DIAMETER_H / 2.0);
        float limit = Math.min(w, h) / 2F - edge(w) - GROW;
        float r1 = Math.max(Math.min(OUTER_MIN, limit), Math.min(want, limit));
        r1 = Math.max(8F, r1);
        float r0 = (float) (r1 * (INNER_DIAMETER_H / DIAMETER_H));
        int icon = r1 - r0 >= BIG_RING ? ICON_BIG : ICON;
        return new Ring(w / 2, h / 2, r0, r1, slots, Math.max(0, items), back ? slots - 1 : -1, icon);
    }

    /**
     * Слот под курсором; {@code -1} — центр (внутри мёртвой зоны или внутри круга при действии центра). Внешнего
     * предела нет: курсор за диском выбирает сектор по направлению (как в Squad и прежних радиалках).
     */
    public static int slotAt(Ring r, double mx, double my, boolean centerAction) {
        if (r.slots() == 0) return -1;
        double dx = mx - r.cx(), dy = my - r.cy();
        double dist = Math.sqrt(dx * dx + dy * dy);
        if (centerAction && dist < r.r0()) return -1;
        if (dist <= DEADZONE) return -1;
        double angle = Math.toDegrees(Math.atan2(dx, -dy));
        if (angle < 0) angle += 360.0;
        int s = (int) Math.floor(angle / r.step());
        return Math.min(r.slots() - 1, Math.max(0, s));
    }

    /**
     * Подсказка сбоку (Squad G_0358: «HAB (Spawn Bunker) · 500 · описание» справа от диска): справа, по центру диска
     * по высоте; не влезла — слева; нет места и там — под диском. Всегда целиком на экране и выше строки клавиш.
     *
     * @param keysTop верх строки клавиш внизу экрана (подсказка не ложится на неё)
     */
    public static Rect hint(Ring r, int w, int h, int hintW, int hintH, int keysTop) {
        int e = edge(w);
        int hw = Math.min(hintW, Math.max(0, w - 2 * e));
        if (sideRoom(r, w) >= hw && hw > 0) {
            // сбоку справа: по центру диска по высоте, целиком на экране и выше строки клавиш
            int x = r.cx() + (int) Math.ceil(r.r1() + GROW + GAP);
            int bottomLimit = Math.min(h - e, keysTop - 2);
            int y = Math.max(e, Math.min(r.cy() - hintH / 2, bottomLimit - hintH));
            return Rect.of(x, y, hw, hintH);
        }
        return hintFallback(r, w, h, hw, hintH, keysTop);
    }

    /** Наименьшая ширина подсказки сбоку; уже — подсказка уходит под диск. */
    public static final int HINT_MIN_W = 96;

    /** Свободная ширина справа от диска (до поля экрана). */
    public static int sideRoom(Ring r, int w) {
        return w - edge(w) - (r.cx() + (int) Math.ceil(r.r1() + GROW + GAP));
    }

    /**
     * Ширина подсказки: желаемая, но не шире места сбоку, если там не меньше {@link #HINT_MIN_W}; иначе — желаемая
     * (подсказка встанет под диском). Экран переносит текст по этой ширине и только потом зовёт {@link #hint}.
     */
    public static int hintWidth(Ring r, int w, int want) {
        int room = sideRoom(r, w);
        if (room >= want) return want;
        if (room >= HINT_MIN_W) return room;
        return Math.min(want, Math.max(0, w - 2 * edge(w)));
    }

    /** Сбоку тесно (узкий экран): под диском; не влезла снизу — над ним; нигде — прижата к полю (диск важнее). */
    private static Rect hintFallback(Ring r, int w, int h, int hw, int hintH, int keysTop) {
        int e = edge(w);
        int reach = (int) Math.ceil(r.r1() + GROW + GAP);
        int x = Math.max(e, Math.min(r.cx() - hw / 2, w - e - hw));
        int bottomLimit = Math.min(h - e, keysTop - 2);
        int y = r.cy() + reach;
        if (y + hintH > bottomLimit) {
            int above = r.cy() - reach - hintH;
            y = above >= e ? above : Math.max(e, bottomLimit - hintH);
        }
        return Rect.of(x, y, hw, hintH);
    }

    /** Фишки запаса над диском (Squad A_1850: «🔴 1 500 | 🔨 900» и полоса), по центру; у края — прижаты к полю. */
    public static Rect chips(Ring r, int w, int chipsW, int chipsH) {
        int e = edge(w);
        int cw = Math.min(chipsW, Math.max(0, w - 2 * e));
        int top = (int) Math.floor(r.cy() - r.r1() - GROW - GAP) - chipsH;
        top = Math.max(e, top);
        int x = Math.max(e, Math.min(r.cx() - cw / 2, w - e - cw));
        return Rect.of(x, top, cw, chipsH);
    }

    /** Верх строки клавиш («ЛКМ — выбрать · ПКМ — назад») у нижнего края экрана {@code w × h}. */
    public static int keysTop(int w, int h) {
        return h - edge(w) - (LINE_H - 1);
    }

    /** Строке клавиш хватает места под диском (иначе её не рисуют — диск важнее). */
    public static boolean keysFit(Ring r, int w, int h) {
        return keysTop(w, h) >= r.cy() + r.r1() + GROW + 2;
    }

    /**
     * Строка клавиш: одна строка «выбрать · назад», если влезает в ширину между полями; иначе — только «выбрать» (назад
     * есть значком «назад» на диске). Две подписи никогда не ложатся друг на друга.
     *
     * @return 2 — обе подписи, 1 — только «выбрать», 0 — ничего не влезает
     */
    public static int keysParts(int w, int selectW, int backW, int sepW) {
        int room = Math.max(0, w - 2 * edge(w));
        if (backW > 0 && selectW + sepW + backW <= room) return 2;
        return selectW <= room ? 1 : 0;
    }

    /**
     * Блок центра: название (строки), под ним цена со значком или причина отказа. Возвращает верх каждого блока так,
     * чтобы стопка стояла по центру круга; {@code fits} — стопка вписана в круг (ширина каждого блока — по хорде на
     * его высоте).
     *
     * @param inner радиус круга центра (без белого кольца)
     * @param heights высоты блоков сверху вниз (0 — блока нет)
     * @param widths ширины блоков
     */
    public static Stack centerStack(int cy, float inner, int gap, int[] heights, int[] widths) {
        int total = 0, count = 0;
        for (int hh : heights)
            if (hh > 0) {
                total += hh;
                count++;
            }
        total += Math.max(0, count - 1) * gap;
        int[] tops = new int[heights.length];
        int y = cy - total / 2;
        boolean fits = total <= 2 * inner;
        for (int i = 0; i < heights.length; i++) {
            tops[i] = y;
            if (heights[i] <= 0) continue;
            // самая широкая строка блока — у края блока, дальнего от центра
            double far = Math.max(Math.abs(y - cy), Math.abs(y + heights[i] - cy));
            double chord = far >= inner ? 0 : 2 * Math.sqrt(inner * inner - far * far);
            if (widths[i] > chord) fits = false;
            y += heights[i] + gap;
        }
        return new Stack(tops, total, fits);
    }

    /** Результат {@link #centerStack}. */
    public record Stack(int[] tops, int total, boolean fits) {}
}
