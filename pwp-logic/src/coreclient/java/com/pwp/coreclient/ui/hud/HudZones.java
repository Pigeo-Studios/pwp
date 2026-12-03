package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.ui.layout.Rect;

/**
 * Сетка зон HUD: где на экране живёт каждый
 * элемент HUD, чтобы элементы разных модов не налезали друг на друга. Чистая логика без Minecraft.
 *
 * <p>Вход — размер GUI-экрана ({@code guiScaledWidth/Height}) и масштаб HUD (множитель базовых
 * размеров, 0.5..2; при 1 размеры = GUI-пиксели как в аудите). Раскладка считается ОДИН раз на
 * размер экрана ({@link Cache}), покадрово — только сброс стеков ({@link #beginFrame()}) без
 * аллокаций.
 *
 * <p>Зоны:
 *
 * <ul>
 *   <li>верх-центр — полоса компаса/тикетов {@link #topBand()}, под ней стек {@link #top()} сверху
 *       вниз (этап 3: таймер фазы Invasion → виджет точки захвата → баннер события). Стек и
 *       прежние ярусы {@link #phaseTimer()}/{@link #eventBanner()} сужаются до промежутка между
 *       боковыми колонками и не опускаются на зону прицела;
 *   <li>левая колонка — один стек {@link #left()} сверху вниз: сначала верхняя группа
 *       (кровотечение, голосование старта), затем {@link Stack#advanceTo} к якорю
 *       {@link #midLeftAnchor()} и средняя группа (радио, голос). Верхняя группа может заходить
 *       ниже якоря — тогда средняя просто начнётся под ней (перекрытий нет);
 *   <li>правая колонка — один стек {@link #right()} (голосование CMD, арта, ноки); при открытой
 *       боковой карте — {@link #rightBeside} (часть колонки над картой);
 *   <li>центр — {@link #crosshair()}: кольца у прицела (радиус ≤ половины стороны);
 *   <li>низ-центр — ярусы снизу вверх: хотбар, фидбек, лента уведомлений, контекстный ярус. В
 *       контекстном ярусе показывается ОДИН элемент — победитель {@link ContextTier} по приоритету.
 *       Текст канала дрона (в аудите — «текст под прицелом») живёт тоже здесь, с высшим приоритетом:
 *       при guiScale 4 на 1080p места между прицелом и лентой нет;
 *   <li>низ-лево / низ-право — стеки снизу вверх (HP + БК, припасы); низ выровнен по низу хотбара.
 * </ul>
 *
 * <p>Когда низ-центр не помещается под прицелом (низкий экран), раскладка ужимается по шагам: лента
 * в один слот → без зазоров между ярусами → меньший отступ снизу → контекстный ярус скрыт (высота
 * 0). Блок, который не влез в стек, стек не выдаёт ({@link Stack#NONE}) — лучше скрыть, чем
 * наложить.
 */
public final class HudZones {
    // ------------------------------------------------------------ базовые размеры (HUD-единицы)
    /** Отступ от края экрана (= PWPTheme.Spacing.SM). */
    public static final int EDGE = 8;
    /** Зазор между зонами и блоками стека (= PWPTheme.Spacing.XS). */
    public static final int GAP = 4;

    public static final int TOP_PAD = 4;
    public static final int TOP_BAND_W = 320;
    public static final int TOP_BAND_H = 40;
    public static final int PHASE_W = 200;
    public static final int PHASE_H = 12;
    public static final int BANNER_W = 260;
    public static final int BANNER_H = 46;

    public static final int SIDE_W = 165;
    /** Якорь средней группы левой колонки: столько выше центра экрана. */
    public static final int MID_LEFT_ABOVE_CENTER = 40;

    public static final int CROSSHAIR = 48;

    public static final int BOTTOM_W = 260;
    public static final int BOTTOM_PAD = 10;
    public static final int BOTTOM_PAD_COMPACT = 4;
    public static final int HOTBAR_H = 32;
    public static final int FEEDBACK_H = 16;
    public static final int FEED_SLOT_H = 17;
    public static final int FEED_SLOTS = 2;
    public static final int CONTEXT_H = 24;
    public static final int GAP_FEEDBACK_FEED = 2;
    public static final int GAP_FEED_CONTEXT = 6;

    public static final int BOTTOM_SIDE_W = 100;
    /** Высота низ-лево/низ-право: полоса HP+брони (16) + плашка БК (13) + зазоры. */
    public static final int BOTTOM_SIDE_H = 34;

    public static final float SCALE_MIN = 0.5F;
    public static final float SCALE_MAX = 2F;

    /**
     * Блок оружия TaCZ справа внизу ({@code GunHudOverlay}, tacz 1.2.0; координаты — из байткода: значок ствола {@code
     * (w−117, h−44)} 39×13, черта {@code w−75…w−74 × h−43…h−25}, патроны ×1,5 с {@code (w−70, h−43)}, запас ×0,8 и
     * строка версии ×0,5 на {@code h−29}). Рисуется в пикселях GUI, без масштаба HUD: ширина и высота от правого нижнего
     * угла экрана.
     */
    public static final int GUN_HUD_W = 118;

    public static final int GUN_HUD_H = 45;
    /** Нижний край блока оружия TaCZ над низом экрана (строка версии кончается ≈ h−25; с запасом). */
    public static final int GUN_HUD_BOTTOM = 19;

    /** Шаг уменьшения масштаба, когда HUD не помещается даже ужатым. */
    public static final float SCALE_STEP = 0.05F;

    private final int width;
    private final int height;
    private final float scale;
    private final float requestedScale;
    private final boolean fits;
    /** HUD v2: низ-право стоит над блоком оружия TaCZ ({@link #gunHud()}), а не на линии хотбара. */
    private final boolean gunReserve;

    private final Rect topBand;
    private final Rect phaseTimer;
    private final Rect eventBanner;
    private final Rect crosshair;
    private final Rect hotbar;
    private final Rect feedback;
    private final Rect feed;
    private final Rect context;
    private final int feedSlots;
    private final int compactLevel;
    private final Rect bottomLeft;
    private final Rect bottomRight;
    private final Rect leftColumn;
    private final Rect rightColumn;
    private final int midLeftAnchor;

    private final Rect topColumn;
    private final Stack top;
    private final Stack left;
    private final Stack right;
    private final Stack bottomLeftStack;
    private final Stack bottomRightStack;
    private final ContextTier contextTier;

    /** Правый стек «рядом с препятствием» (боковая карта); пересоздаётся только при смене препятствия. */
    private Stack rightBeside;

    private int besideX = Integer.MIN_VALUE;
    private int besideY;
    private int besideW;
    private int besideH;

    private HudZones(int guiW, int guiH, float hudScale, float requestedScale, boolean gunReserve) {
        this.gunReserve = gunReserve;
        this.width = Math.max(0, guiW);
        this.height = Math.max(0, guiH);
        this.scale = clampScale(hudScale);
        this.requestedScale = requestedScale;
        int edge = u(EDGE);
        int gap = u(GAP);
        int cx = width / 2;

        // ---------------------------------------------------- центр
        int cs = u(CROSSHAIR);
        crosshair = new Rect(cx - cs / 2, height / 2 - cs / 2, cs, cs);

        // ---------------------------------------------------- колонки (ширина)
        // колонки не заходят на зону прицела и друг на друга
        int sideW = Math.max(0, Math.min(u(SIDE_W), (width - 2 * edge - cs) / 2 - gap));
        int leftX = edge;
        int rightX = width - edge - sideW;

        // ---------------------------------------------------- верх-центр
        int bandW = Math.min(u(TOP_BAND_W), Math.max(0, width - 2 * edge));
        topBand = new Rect(cx - bandW / 2, u(TOP_PAD), bandW, u(TOP_BAND_H));
        int between = Math.max(0, rightX - gap - (leftX + sideW + gap));
        int phaseW = Math.min(u(PHASE_W), between);
        // таймер и баннер не опускаются на зону прицела (низкий экран / крупный масштаб)
        int phaseY = topBand.bottom() + gap;
        int phaseH = Math.max(0, Math.min(u(PHASE_H), crosshair.y() - gap - phaseY));
        phaseTimer = new Rect(cx - phaseW / 2, phaseY, phaseW, phaseH);
        int bannerW = Math.min(u(BANNER_W), between);
        int bannerY = phaseTimer.bottom() + gap;
        int bannerH = Math.max(0, Math.min(u(BANNER_H), crosshair.y() - gap - bannerY));
        eventBanner = new Rect(cx - bannerW / 2, bannerY, bannerW, bannerH);
        int topY = topBand.bottom() + gap;
        topColumn = new Rect(cx - bannerW / 2, topY, bannerW, Math.max(0, crosshair.y() - gap - topY));
        boolean sidesUnderBand = sideW > 0 && leftX + sideW > topBand.x();
        int sideTop = sidesUnderBand ? topBand.bottom() + gap : edge;

        // ---------------------------------------------------- низ-центр (с ужатием под прицел)
        int bottomW = Math.min(u(BOTTOM_W), Math.max(0, width - 2 * edge));
        int bx = cx - bottomW / 2;
        int level = 0;
        Rect[] tiers;
        while (true) {
            tiers = bottomTiers(bx, bottomW, level);
            Rect top = tiers[3].h() > 0 ? tiers[3] : tiers[2];
            if (top.y() >= crosshair.bottom() || level >= 4) break;
            level++;
        }
        hotbar = tiers[0];
        feedback = tiers[1];
        feed = tiers[2];
        context = tiers[3];
        compactLevel = level;
        fits = (context.h() > 0 ? context.y() : feed.y()) >= crosshair.bottom()
                && phaseTimer.h() > 0
                && eventBanner.h() > 0;
        feedSlots = level >= 1 ? 1 : FEED_SLOTS;
        int bottomCenterTop = context.h() > 0 ? context.y() : feed.y();

        // ---------------------------------------------------- низ-лево / низ-право
        int bsw = Math.max(0, Math.min(u(BOTTOM_SIDE_W), bx - gap - edge));
        int bsh = u(BOTTOM_SIDE_H);
        // рядом с хотбаром, низ по одной линии — но не ниже поля HUD: ужатый хотбар (отступ 4) уводил HP/БК за поле
        // у окна 854 × 480 (OUT_OF_BOUNDS slot4, плашка [8,220,71,16] при поле 8)
        int bsy = Math.min(hotbar.bottom(), height - edge) - bsh;
        bottomLeft = new Rect(edge, bsy, bsw, bsh);
        // HUD v2: HP/БК/выносливость — низ-право (у Squad низ-лево отдан списку отряда), но над блоком оружия TaCZ:
        // на линии хотбара плашки ложились на значок ствола и счёт патронов
        int brY = gunReserve ? Math.min(bsy, height - GUN_HUD_H - gap - bsh) : bsy;
        bottomRight = new Rect(width - edge - bsw, Math.max(0, brY), bsw, bsh);

        // ---------------------------------------------------- колонки (высота)
        int leftBottom = columnBottom(leftX, sideW, bottomCenterTop, bx, bottomW, bottomLeft, gap);
        int rightBottom = columnBottom(rightX, sideW, bottomCenterTop, bx, bottomW, bottomRight, gap);
        leftColumn = new Rect(leftX, sideTop, sideW, Math.max(0, leftBottom - sideTop));
        rightColumn = new Rect(rightX, sideTop, sideW, Math.max(0, rightBottom - sideTop));
        midLeftAnchor = Math.max(sideTop, height / 2 - u(MID_LEFT_ABOVE_CENTER));

        top = new Stack(topColumn, false, gap);
        left = new Stack(leftColumn, false, gap);
        right = new Stack(rightColumn, false, gap);
        bottomLeftStack = new Stack(bottomLeft, true, u(1));
        bottomRightStack = new Stack(bottomRight, true, u(1));
        contextTier = new ContextTier(context, crosshair.bottom(), gap);
    }

    /**
     * Раскладка для экрана {@code guiW x guiH} (GUI-пиксели) и масштаба HUD. Если HUD не помещается
     * даже полностью ужатым (низ-центр налезает на прицел, верхним ярусам нет места) — масштаб
     * уменьшается шагами {@link #SCALE_STEP} до {@link #SCALE_MIN}; {@link #scale()} — итоговый.
     */
    public static HudZones layout(int guiW, int guiH, float hudScale) {
        return layout(guiW, guiH, hudScale, false);
    }

    /** То же; {@code gunReserve} — HUD v2: низ-право над блоком оружия TaCZ ({@link #gunHud()}). */
    public static HudZones layout(int guiW, int guiH, float hudScale, boolean gunReserve) {
        float req = clampScale(hudScale);
        HudZones z = new HudZones(guiW, guiH, req, req, gunReserve);
        for (float s = req - SCALE_STEP; !z.fits && s >= SCALE_MIN - 1e-4F; s -= SCALE_STEP) {
            z = new HudZones(guiW, guiH, s, req, gunReserve);
        }
        return z;
    }

    /** Место блока оружия TaCZ справа внизу (GUI); его рисует TaCZ, PWP туда не кладёт ничего при HUD v2. */
    public Rect gunHud() {
        int w = Math.min(GUN_HUD_W, width);
        return new Rect(width - w, Math.max(0, height - GUN_HUD_H), w, GUN_HUD_H - GUN_HUD_BOTTOM);
    }

    /**
     * HUD техники SBW 0.8.9.2 слева внизу ({@code VehicleHudOverlay}, координаты из байткода): места — строки через
     * {@link #SBW_SEAT_STEP} вверх от {@code h−}{@link #SBW_SEAT_BASE} (значок с x=30, ник с x=42); полосы энергии и
     * прочности x 10…80 на {@code h−22…h−6}; скорость, шасси, мотор — с x=85 на {@code h−22} и {@code h−13}. Рисуется
     * в пикселях GUI без масштаба HUD. Список отряда в машине стоит над этим прямоугольником (правило — здесь, тест
     * {@code HudSquadLayoutTest}); ширина взята с запасом под строку мотора FCP («Кнопка 4 ▭»).
     *
     * @param seats мест в машине (SBW рисует строку на каждое, пустые — «---»)
     */
    public Rect sbwVehicleHud(int seats) {
        int n = Math.max(1, seats);
        int top = height - Math.max(SBW_BARS_TOP, SBW_SEAT_BASE + (n - 1) * SBW_SEAT_STEP) - SBW_MARGIN;
        top = Math.max(0, top);
        return new Rect(0, top, Math.min(SBW_VEHICLE_W, width), height - top);
    }

    /** Нижняя строка списка мест SBW: {@code h − 35}. */
    public static final int SBW_SEAT_BASE = 35;
    /** Шаг строк списка мест SBW. */
    public static final int SBW_SEAT_STEP = 12;
    /** Верх полос и строки скорости SBW: {@code h − 22} (без поправки на бронепластину Curios). */
    public static final int SBW_BARS_TOP = 22;
    /** Запас над верхней строкой SBW (тень текста, значок места 8 px). */
    public static final int SBW_MARGIN = 2;
    /** Ширина HUD техники SBW слева (ник места до ≈ x 42+100, мотор FCP до ≈ x 245). */
    public static final int SBW_VEHICLE_W = 250;

    /** Раскладка с резервом под блок оружия TaCZ (HUD v2). */
    public boolean gunReserve() {
        return gunReserve;
    }

    public static float clampScale(float s) {
        if (Float.isNaN(s)) return 1F;
        return Math.max(SCALE_MIN, Math.min(SCALE_MAX, s));
    }

    /** Базовый размер в GUI-пикселях с учётом масштаба HUD. */
    public int u(int base) {
        return Math.round(base * scale);
    }

    /** Ярусы низ-центра: [хотбар, фидбек, лента, контекст]; {@code level} — шаг ужатия 0..4. */
    private Rect[] bottomTiers(int x, int w, int level) {
        int slots = level >= 1 ? 1 : FEED_SLOTS;
        boolean noGaps = level >= 2;
        int pad = level >= 3 ? u(BOTTOM_PAD_COMPACT) : u(BOTTOM_PAD);
        boolean noContext = level >= 4;
        int y = height - pad;
        Rect hb = new Rect(x, y - u(HOTBAR_H), w, u(HOTBAR_H));
        y = hb.y();
        Rect fb = new Rect(x, y - u(FEEDBACK_H), w, u(FEEDBACK_H));
        y = fb.y() - (noGaps ? 0 : u(GAP_FEEDBACK_FEED));
        int feedH = u(FEED_SLOT_H) * slots;
        Rect fd = new Rect(x, y - feedH, w, feedH);
        y = fd.y() - (noGaps ? 0 : u(GAP_FEED_CONTEXT));
        Rect ctx = noContext ? new Rect(x, y, w, 0) : new Rect(x, y - u(CONTEXT_H), w, u(CONTEXT_H));
        return new Rect[] {hb, fb, fd, ctx};
    }

    private static int columnBottom(int colX, int colW, int bottomCenterTop, int bx, int bw, Rect bottomSide, int gap) {
        int limit = bottomSide.y() - gap;
        boolean overBottomCenter = colW > 0 && colX < bx + bw && colX + colW > bx;
        if (overBottomCenter) limit = Math.min(limit, bottomCenterTop - gap);
        return limit;
    }

    /** Сброс стеков и контекстного яруса — раз в кадр перед отрисовкой HUD. Без аллокаций. */
    public void beginFrame() {
        top.reset();
        left.reset();
        right.reset();
        bottomLeftStack.reset();
        bottomRightStack.reset();
        if (rightBeside != null) rightBeside.reset();
        contextTier.reset();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Итоговый масштаб (может быть меньше запрошенного на низком экране). */
    public float scale() {
        return scale;
    }

    /** Масштаб, который просили (настройка). */
    public float requestedScale() {
        return requestedScale;
    }

    /** Всё поместилось без наложений (false — только на экранах ниже минимального GUI). */
    public boolean fits() {
        return fits;
    }

    /** Полоса компаса и тикетов (верх-центр). */
    public Rect topBand() {
        return topBand;
    }

    /** Таймер фазы (подготовка Invasion) под полосой компаса. */
    public Rect phaseTimer() {
        return phaseTimer;
    }

    /** Баннер события (уведомления о захвате). */
    public Rect eventBanner() {
        return eventBanner;
    }

    /** Квадрат вокруг прицела: кольца HP цели, кольцо дрона. */
    public Rect crosshair() {
        return crosshair;
    }

    public Rect hotbar() {
        return hotbar;
    }

    public Rect feedback() {
        return feedback;
    }

    public Rect feed() {
        return feed;
    }

    /** Сколько слотов ленты уведомлений помещается (2, на низком экране 1). */
    public int feedSlots() {
        return feedSlots;
    }

    /** Контекстный ярус низ-центра (высота 0 = скрыт: не помещается под прицелом). */
    public Rect context() {
        return context;
    }

    /** Шаг ужатия низ-центра: 0 — полная раскладка, 4 — контекстный ярус скрыт. */
    public int compactLevel() {
        return compactLevel;
    }

    public Rect bottomLeft() {
        return bottomLeft;
    }

    public Rect bottomRight() {
        return bottomRight;
    }

    public Rect leftColumn() {
        return leftColumn;
    }

    public Rect rightColumn() {
        return rightColumn;
    }

    /** Y начала средней группы левой колонки (радио/голос). */
    public int midLeftAnchor() {
        return midLeftAnchor;
    }

    /** Область стека верх-центра под полосой компаса (до зоны прицела). */
    public Rect topColumn() {
        return topColumn;
    }

    /** Стек верх-центра сверху вниз: таймер фазы, точка захвата, баннер события. */
    public Stack top() {
        return top;
    }

    public Stack left() {
        return left;
    }

    public Stack right() {
        return right;
    }

    /**
     * Правый стек, когда справа открыто препятствие {@code x,y,w,h} (боковая карта в конечном
     * положении): если препятствие перекрывает правую колонку по горизонтали, стек — часть колонки
     * НАД ним (до {@code y - GAP}; высота 0, если места нет), иначе — обычная колонка. Объект
     * пересоздаётся только при смене препятствия (размер экрана/настройка карты), покадрово —
     * только сброс в {@link #beginFrame()}.
     */
    public Stack rightBeside(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return right;
        if (rightBeside == null || x != besideX || y != besideY || w != besideW || h != besideH) {
            besideX = x;
            besideY = y;
            besideW = w;
            besideH = h;
            Rect col = rightColumn;
            Rect area = col;
            boolean overlapsX = x < col.right() && x + w > col.x();
            boolean overlapsY = y < col.bottom() && y + h > col.y();
            if (overlapsX && overlapsY) {
                int bottom = Math.max(col.y(), Math.min(col.bottom(), y - u(GAP)));
                area = new Rect(col.x(), col.y(), col.w(), bottom - col.y());
            }
            rightBeside = new Stack(area, false, u(GAP));
        }
        return rightBeside;
    }

    /** Низ-лево снизу вверх: HP-бар, над ним БК. */
    public Stack bottomLeftStack() {
        return bottomLeftStack;
    }

    /** Низ-право снизу вверх: припасы. */
    public Stack bottomRightStack() {
        return bottomRightStack;
    }

    public ContextTier contextTier() {
        return contextTier;
    }

    /**
     * Низ ванильного чата (Y нижней строки; ванила — {@code высота − 40}): не ниже верха стека низ-лево с
     * зазором, иначе плашка HP/БК закрывает последнюю строку чата. Выше просьбы не поднимает.
     */
    public int chatBottom(int requested) {
        return Math.min(requested, bottomLeft.y() - u(GAP));
    }

    /**
     * Низ чата, когда низ-лево занят чужим блоком высотой {@code reserve} GUI-пикселей от нижнего края (места в
     * технике у HUD SBW): чат встаёт над ним с зазором (живая игра 02.12: «… теперь сидит на …» ложилось на список мест
     * [2]–[4]). {@code reserve} ≤ 0 — как {@link #chatBottom(int)}.
     */
    public int chatBottom(int requested, int reserve) {
        int base = chatBottom(requested);
        if (reserve <= 0) return base;
        return Math.min(base, height() - reserve - u(GAP));
    }

    // ================================================================ стек

    /**
     * Вертикальный стек блоков внутри области: каждый следующий блок ставится под (или над, для
     * стека снизу вверх) предыдущим с зазором. Блок, который не помещается, не выдаётся.
     */
    public static final class Stack {
        /** «Места нет» — результат {@link #next}. */
        public static final int NONE = Integer.MIN_VALUE;

        private final Rect area;
        private final boolean up;
        private final int gap;
        private int cursor;
        private boolean empty;

        public Stack(Rect area, boolean up, int gap) {
            this.area = area;
            this.up = up;
            this.gap = Math.max(0, gap);
            reset();
        }

        public Rect area() {
            return area;
        }

        public boolean up() {
            return up;
        }

        public void reset() {
            cursor = up ? area.bottom() : area.y();
            empty = true;
        }

        /** Ничего не занято с последнего {@link #reset}. */
        public boolean isEmpty() {
            return empty;
        }

        /** Край занятого: у стека сверху вниз — низ последнего блока, снизу вверх — его верх. */
        public int edge() {
            return cursor;
        }

        /** Влезет ли блок высотой {@code h}. */
        public boolean fits(int h) {
            if (h < 0 || area.w() <= 0) return false;
            int start = empty ? cursor : (up ? cursor - gap : cursor + gap);
            return up ? start - h >= area.y() : start + h <= area.bottom();
        }

        /** Занять блок высотой {@code h}: Y его верхнего края или {@link #NONE}. */
        public int next(int h) {
            if (!fits(h)) return NONE;
            int start = empty ? cursor : (up ? cursor - gap : cursor + gap);
            empty = false;
            if (up) {
                cursor = start - h;
                return cursor;
            }
            cursor = start + h;
            return start;
        }

        /**
         * Стек сверху вниз: следующий блок не выше {@code y} (якорь группы). Если стек уже ниже —
         * ничего не меняется.
         */
        public void advanceTo(int y) {
            if (up) return;
            int start = empty ? cursor : cursor + gap;
            if (y > start) {
                cursor = Math.min(y, area.bottom());
                empty = true; // зазор к якорю не нужен
            }
        }

        /** Свободное место по высоте для следующего блока. */
        public int remaining() {
            int start = empty ? cursor : (up ? cursor - gap : cursor + gap);
            return Math.max(0, up ? start - area.y() : area.bottom() - start);
        }
    }

    // ================================================================ контекстный ярус

    /**
     * Контекстный ярус низ-центра держит ОДИН элемент. Порядок кадра: {@link #reset()} (делает
     * {@link HudZones#beginFrame()}), затем каждый желающий элемент вызывает {@link #offer}, затем
     * рисует только тот, для кого {@link #shows} = true.
     */
    public static final class ContextTier {
        public static final int NONE = Integer.MIN_VALUE;
        /** Канал установки/перезарядки дрона. */
        public static final int DRONE_CHANNEL = 50;
        /** Прогресс стройки (лопата). */
        public static final int CONSTRUCTION = 40;
        /** Подсказки режима постройки (Build Mode). */
        public static final int PLACEMENT = 30;
        /** Look-at: материалы, статус техники. */
        public static final int LOOK_AT = 20;
        /** Пациент: «тебя лечат». */
        public static final int PATIENT = 10;

        private final Rect area;
        private final int ceiling;
        private final int gap;
        private int best = NONE;
        private int reservedTop = NONE;

        public ContextTier(Rect area) {
            this(area, area.y(), 0);
        }

        /**
         * @param ceiling выше этого Y блок не поднимается (низ зоны прицела)
         * @param gap зазор до занятой части яруса
         */
        public ContextTier(Rect area, int ceiling, int gap) {
            this.area = area;
            this.ceiling = ceiling;
            this.gap = Math.max(0, gap);
        }

        public Rect area() {
            return area;
        }

        /** Ярус помещается на экране (на очень низком экране — нет). */
        public boolean enabled() {
            return area.h() > 0 && area.w() > 0;
        }

        public void reset() {
            best = NONE;
            reservedTop = NONE;
        }

        /**
         * Старый элемент (look-at подсказки, Build Mode — пока рисуются по своим координатам) в
         * этом кадре уже занял ярус до Y {@code top}. Победитель яруса тогда ставится над ним
         * ({@link #place}).
         */
        public void reserve(int top) {
            reservedTop = reservedTop == NONE ? top : Math.min(reservedTop, top);
        }

        public boolean reserved() {
            return reservedTop != NONE;
        }

        /**
         * Y верхнего края блока высотой {@code h} для победителя: в ярусе (по нижней грани), если
         * ярус свободен; над занятой частью, если его занял старый элемент; {@link #NONE} — не
         * влезает под прицел (лучше скрыть, чем наложить).
         */
        public int place(int h) {
            if (!enabled() || h <= 0) return NONE;
            int bottom = reserved() ? Math.min(area.y(), reservedTop) - gap : area.bottom();
            int y = bottom - h;
            return y >= ceiling ? y : NONE;
        }

        public void offer(int priority) {
            if (priority > best) best = priority;
        }

        public int winner() {
            return enabled() ? best : NONE;
        }

        public boolean shows(int priority) {
            return enabled() && best == priority;
        }
    }

    // ================================================================ кэш

    /** Кэш раскладки: пересчёт только при смене размера экрана или масштаба. */
    public static final class Cache {
        private HudZones zones;

        public HudZones get(int guiW, int guiH, float hudScale) {
            return get(guiW, guiH, hudScale, false);
        }

        public HudZones get(int guiW, int guiH, float hudScale, boolean gunReserve) {
            float s = clampScale(hudScale);
            HudZones z = zones;
            if (z == null
                    || z.width != guiW
                    || z.height != guiH
                    || z.requestedScale != s
                    || z.gunReserve != gunReserve) {
                z = layout(guiW, guiH, s, gunReserve);
                zones = z;
            }
            return z;
        }
    }
}
