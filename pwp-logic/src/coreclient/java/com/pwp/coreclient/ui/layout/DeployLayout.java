package com.pwp.coreclient.ui.layout;

/**
 * Раскладка экрана деплоя (меню K) по Squad — шаблон А свода (UI_DESIGN_SYSTEM, раздел 18; SQUAD_KIT_MENU.md §1;
 * кадры A_0820_deploy, J_0019_role_loadout_full):
 *
 * <pre>
 *  ЗАГОЛОВОК ЭКРАНА          [флаг] тикеты · таймер               ФРАКЦИЯ / ПОДРАЗДЕЛЕНИЕ     0–8 %
 *  вкладки раздела                                                                  [закрыть]  8–11 %
 *  ОТРЯДЫ ======   | РОЛИ =======   | КАРТА ===================  (или СНАРЯЖЕНИЕ | БОЕЦ)        14 %
 *  25,5 %          | 21,5 %         | 52 %                                                      |
 *  список отрядов  | сетка значков  | карта — главный объект                                    |
 *                  | ТОЧКИ СПАВНА   |                                                           |
 *  [создать]       | чат            |                                                           |  93 %
 *  ТЕКУЩАЯ РОЛЬ │ ◇ РОЛЬ           что сейчас делать (до двух строк) [ ГЛАВНАЯ КНОПКА ]  94–99 %
 * </pre>
 *
 * Узкий экран (контент уже {@link #WIDE_MIN_W}, минимальное окно 854 × 480 при GUI 2): две колонки — роли и точки ·
 * карта (40 / 60); отряды — по переключателю вместо ролей ({@code squadsInsteadOfRoles}).
 *
 * <p>Низ — как у Squad: только главная кнопка справа внизу; слева от неё — одна подсказка «что сейчас делать» (шаг
 * {@code DeployGuide}), без полосы шагов «1 точка · 2 роль · 3 снаряжение» (её смысл несут подпись кнопки и подсказка).
 *
 * <p>Точки спавна — строки {@link #SPAWN_ROW_H}: высота колонки точек всегда кратна строке (свод, раздел 24 п. 6 —
 * без полустрок у края), и, если колонка позволяет, видно не меньше {@link #SPAWN_ROWS_MIN} строк (раньше на GUI 3
 * влезало полторы).
 *
 * <p>Режим «снаряжение» (как в Squad, выбрал роль — колонку карты заменяют панель кита и боец): {@code kitView}.
 */
public final class DeployLayout {
    private DeployLayout() {}

    /** Доли колонок шаблона А (отряды · роли и точки · карта). */
    public static final double[] COLUMNS = {25.5, 21.5, 52};

    /** Уже этого контент — узкий режим (две колонки). */
    public static final int WIDE_MIN_W = 560;

    /** Шапка колонки (подпись + линия), строка вкладок, высота главной кнопки, строка «создать отряд». */
    public static final int COLUMN_HEADER = 20;

    public static final int TABS_H = 14;
    public static final int BUTTON_H = 20;
    /** Строка «создать отряд» / «Отряд: имя» узкого экрана — две строки текста (длинное имя переносится). */
    public static final int CREATE_ROW_H = 20;
    /** Нижняя полоса — высотой с главную кнопку (у Squad внизу только кнопка). */
    public static final int FOOTER_H = BUTTON_H;
    /**
     * Строка точки спавна — одна строка текста, как SPAWN SELECT у Squad («MAIN BASE (G6-2-1)», ≈ 18 px при 1080p =
     * 9 GUI 2; раньше 22 — две строки со статусом, вдвое крупнее). Длинное имя занимает две такие строки.
     */
    public static final int SPAWN_ROW_H = 12;

    public static final int SPAWN_ROW_GAP = 1;
    /** Видимых строк точек не меньше (если точек столько есть и колонка позволяет). */
    public static final int SPAWN_ROWS_MIN = 3;
    /** Поля внутри колонки (UIFlatColumn: под шапкой и снизу). */
    public static final int COLUMN_PAD = 4;
    /** Чат в колонке ролей — не ниже, иначе отдаётся точкам спавна. */
    public static final int CHAT_MIN_H = 48;
    /** Доля колонки ролей под точки спавна (не выше); роли — по содержимому ({@link #rolesMaxH}). */
    public static final double SPAWNS_MAX = 0.30;
    /** Доли колонки карты в режиме снаряжения: панель кита и боец (Squad 47,8–73 % и 73–99 %). */
    public static final double LOADOUT_SHARE = 0.49;

    /** Высота колонки точек на {@code rows} строк: шапка, поля и строки с зазорами. */
    public static int spawnsHeight(int rows) {
        int k = Math.max(0, rows);
        return COLUMN_HEADER + 2 * COLUMN_PAD + k * SPAWN_ROW_H + Math.max(0, k - 1) * SPAWN_ROW_GAP;
    }

    /**
     * Наибольшая высота колонки ролей (с шапкой) в средней колонке высотой {@code middleH} на экране шириной {@code w},
     * если точкам спавна оставить {@code spawnRows} строк (не меньше одной).
     */
    public static int rolesMaxH(int middleH, int w, int spawnRows) {
        return Math.max(0, middleH - GridGuide.gap(w) - spawnsHeight(Math.max(1, spawnRows)));
    }

    /** Сколько строк точек целиком помещается в колонке высотой {@code h}. */
    public static int spawnRowsIn(int h) {
        int body = h - COLUMN_HEADER - 2 * COLUMN_PAD;
        return body < SPAWN_ROW_H ? 0 : (body + SPAWN_ROW_GAP) / (SPAWN_ROW_H + SPAWN_ROW_GAP);
    }

    /** Доля ширины середины шапки (флаг · тикеты · время) — Squad x 42–56 %. */
    public static final double HEADER_CENTER_SHARE = 0.30;

    /** Строка отряда — 5 % высоты экрана (Squad A_0820: «Squad 12 / Sgt. Boris» в две строки). */
    public static final double SQUAD_ROW_SHARE = 0.05;

    /** Строка бойца раскрытого отряда (ник и силуэт оружия под ним) — 6,5 % высоты (Squad ≈ 8 % с большим силуэтом). */
    public static final double MEMBER_ROW_SHARE = 0.065;

    /** Размер значка предмета Minecraft (силуэт оружия бойца). */
    public static final int ITEM = 16;

    /** Высота строки отряда: 5 % экрана, но не ниже двух строк текста с полями. */
    public static int squadRowH(int screenH, int lineH) {
        return Math.max(2 * lineH + 6, (int) Math.round(screenH * SQUAD_ROW_SHARE));
    }

    /** Высота строки бойца: ник + силуэт оружия {@link #ITEM}, не ниже их с полями. */
    public static int memberRowH(int screenH, int lineH) {
        return Math.max(lineH + ITEM + 5, (int) Math.round(screenH * MEMBER_ROW_SHARE));
    }

    /** Как уложена строка отряда: всё в строку 1 · счётчик на строке 2 · имя в две строки (лидер — в подсказку). */
    public enum SquadRowMode {
        ONE_LINE,
        COUNT_BELOW,
        NAME_TWO_LINES
    }

    /**
     * Части строки отряда (Squad A_0820 / A_2149): слева кружок с номером, справа действие (Вступить/Покинуть), счётчик
     * «2/9» и замок; имя отряда — строка 1, под ним раскрытие и лидер. Имя отряда не режется «…»: не влезает с
     * счётчиком — счётчик и замок уходят на строку 2; не влезает и так — имя в две строки, лидер — в подсказку.
     *
     * @param nameW ширина имени отряда одной строкой
     * @param countW ширина счётчика «N/9»
     * @param actionW ширина кнопки действия (0 — нет кнопки)
     * @param lock рисовать ли замок
     */
    public record SquadRow(
            Rect badge, Rect name, Rect sub, Rect arrow, Rect count, Rect lock, Rect action, SquadRowMode mode) {}

    /** Значок замка/раскрытия в строке отряда. */
    public static final int ROW_ICON = 8;

    public static SquadRow squadRow(Rect r, int lineH, int nameW, int countW, int actionW, boolean lock) {
        int pad = 3;
        int d = Math.max(0, Math.min(lineH + 5, r.h() - 4));
        Rect badge = Rect.of(r.x() + pad, r.centerY() - d / 2, d, d);
        int x0 = badge.right() + 4;
        int textH = 2 * lineH + 2;
        int y1 = r.y() + Math.max(0, (r.h() - textH) / 2);
        int y2 = y1 + lineH + 2;
        int right = r.right() - pad;
        int ah = Math.min(r.h() - 2, lineH + 5);
        Rect action =
                actionW > 0 ? Rect.of(right - actionW, r.centerY() - ah / 2, actionW, ah) : Rect.of(right, r.y(), 0, 0);
        int clusterRight = actionW > 0 ? action.x() - 4 : right;
        int lockW = lock ? ROW_ICON + 2 : 0;
        // режим 1: имя | замок счётчик действие — всё по центру строки
        int countX = clusterRight - countW;
        int lockX = countX - (lock ? lockW + 2 : 0);
        int textR1 = (lock ? lockX : countX) - 4;
        SquadRowMode mode;
        Rect name, count, lockR;
        if (nameW <= textR1 - x0) {
            mode = SquadRowMode.ONE_LINE;
            name = Rect.of(x0, y1, Math.max(0, textR1 - x0), lineH);
            count = Rect.of(countX, r.centerY() - lineH / 2, countW, lineH);
            lockR = Rect.of(lockX, r.centerY() - ROW_ICON / 2, lock ? lockW : 0, ROW_ICON);
        } else if (nameW <= clusterRight - x0) {
            // режим 2: строка 1 — имя до кнопки; счётчик и замок — справа на строке 2
            mode = SquadRowMode.COUNT_BELOW;
            name = Rect.of(x0, y1, Math.max(0, clusterRight - x0), lineH);
            count = Rect.of(clusterRight - countW, y2, countW, lineH);
            lockR = Rect.of(
                    count.x() - (lock ? lockW + 2 : 0), y2 + (lineH - ROW_ICON) / 2, lock ? lockW : 0, ROW_ICON);
            textR1 = (lock ? lockR.x() : count.x()) - 4;
        } else {
            // режим 3: имя в две строки слева от кнопки, счётчик — под кнопкой
            mode = SquadRowMode.NAME_TWO_LINES;
            // кнопка — строка 1, счётчик под ней
            if (actionW > 0) action = Rect.of(action.x(), Math.max(r.y(), y1 - 1), actionW, lineH + 2);
            count = Rect.of(right - countW, y2, countW, lineH);
            lockR = Rect.of(
                    count.x() - (lock ? lockW + 2 : 0), y2 + (lineH - ROW_ICON) / 2, lock ? lockW : 0, ROW_ICON);
            int nr = Math.min(clusterRight, (lock ? lockR.x() : count.x()) - 4);
            name = Rect.of(x0, y1, Math.max(0, nr - x0), textH);
        }
        Rect arrow, sub;
        if (mode == SquadRowMode.NAME_TWO_LINES) {
            arrow = Rect.of(x0, y2, 0, 0);
            sub = Rect.of(x0, y2, 0, 0);
        } else {
            int subRight = mode == SquadRowMode.COUNT_BELOW ? textR1 : (actionW > 0 ? clusterRight : right);
            if (mode == SquadRowMode.ONE_LINE) subRight = Math.min(subRight, lock ? lockX - 4 : countX - 4);
            arrow = Rect.of(x0, y2, ROW_ICON + 2, lineH);
            sub = Rect.of(arrow.right() + 2, y2, Math.max(0, subRight - arrow.right() - 2), lineH);
        }
        return new SquadRow(badge, name, sub, arrow, count, lockR, action, mode);
    }

    /**
     * Прямоугольники экрана. Невидимое — нулевой ширины/высоты.
     *
     * @param title строка заголовка экрана (роль «название»)
     * @param tabs строка вкладок раздела под заголовком
     * @param center середина шапки: флаг, тикеты, таймер
     * @param side правая часть шапки: фракция и подразделение
     * @param close кнопка «закрыть» — справа в строке вкладок
     */
    public record Result(
            Rect top,
            Rect title,
            Rect tabs,
            Rect center,
            Rect side,
            Rect close,
            Rect content,
            Rect squads,
            Rect squadList,
            Rect createRow,
            Rect roles,
            Rect spawns,
            Rect chat,
            Rect mapColumn,
            Rect map,
            Rect loadout,
            Rect portrait,
            Rect viewSwitch,
            Rect bottom,
            Rect status,
            Rect deployButton,
            boolean narrow,
            Rect currentRole) {}

    /**
     * @param w ширина экрана (GUI)
     * @param h высота экрана (GUI)
     * @param titleH высота строки заголовка (×2 шрифта)
     * @param buttonW ширина главной кнопки (подпись + поля, не уже 125)
     * @param closeW ширина кнопки «закрыть»
     * @param rolesNeed высота сетки ролей с шапкой колонки
     * @param spawnCount сколько точек спавна (строк {@link #SPAWN_ROW_H})
     * @param noSquad игрок без отряда — внизу колонки отрядов строка «создать»
     * @param kitView колонку карты занимают снаряжение и боец
     * @param squadsInsteadOfRoles узкий экран: отряды вместо ролей
     */
    public static Result compute(
            int w,
            int h,
            int titleH,
            int buttonW,
            int closeW,
            int rolesNeed,
            int spawnCount,
            boolean noSquad,
            boolean kitView,
            boolean squadsInsteadOfRoles) {
        Rect zero = Rect.of(0, 0, 0, 0);
        int m = GridGuide.margin(w);
        int gap = GridGuide.gap(w);
        // шапка: заголовок, под ним вкладки; колонки — с 14 % высоты (не выше низа шапки)
        Rect title = Rect.of(m, m, Math.max(0, w - 2 * m), titleH);
        int tabsY = title.bottom() + 2;
        int topBottom = Math.max(tabsY + TABS_H + gap, (int) Math.round(h * 0.14));
        Rect top = Rect.of(0, 0, w, topBottom - gap);
        int cw = Math.max(0, Math.min(closeW, w - 2 * m));
        Rect close = Rect.of(w - m - cw, tabsY, cw, TABS_H);
        Rect tabs = Rect.of(m, tabsY, Math.max(0, close.x() - gap - m), TABS_H);
        // середина шапки — по центру экрана (Squad: флаг · тикеты · часы · время, x 42–56 %), справа от неё до поля —
        // имя дивизии/фракции крупно
        int midW = Math.max(0, (int) Math.round((w - 2 * m) * HEADER_CENTER_SHARE));
        Rect center = Rect.of(w / 2 - midW / 2, title.y(), midW, titleH);
        Rect side = Rect.of(center.right() + gap, title.y(), Math.max(0, w - m - center.right() - gap), titleH);

        // низ: главная кнопка — справа внизу внутри поля; слева «ТЕКУЩАЯ РОЛЬ │ роль» под колонкой отрядов (как
        // Squad), между ними — подсказка «что сейчас делать» (DeployGuide)
        int bw = Math.max(0, Math.min(buttonW, (w - 2 * m) / 2));
        int footY = h - m - FOOTER_H;
        Rect deployButton = Rect.of(w - m - bw, h - m - BUTTON_H, bw, BUTTON_H);
        Rect bottom = Rect.of(0, footY - gap / 2, w, h - (footY - gap / 2));

        Rect content = Rect.of(m, topBottom, Math.max(0, w - 2 * m), Math.max(0, footY - gap - topBottom));
        boolean narrow = content.w() < WIDE_MIN_W;
        Rect squads, middle, mapColumn;
        Rect narrowRow = null;
        if (!narrow) {
            Rect[] cols = GridGuide.columns(content, gap, COLUMNS);
            squads = cols[0];
            middle = cols[1];
            mapColumn = cols[2];
        } else {
            Rect[] cols = GridGuide.columns(content, gap, 40, 60);
            // строка отряда (создать / переключатель «Отряды | Роли») — над левой колонкой
            narrowRow = cols[0].top(CREATE_ROW_H);
            Rect rest = Rect.of(
                    cols[0].x(), narrowRow.bottom() + 4, cols[0].w(), Math.max(0, cols[0].h() - CREATE_ROW_H - 4));
            if (squadsInsteadOfRoles) {
                squads = rest;
                middle = Rect.of(rest.x(), rest.y(), rest.w(), 0);
            } else {
                squads = Rect.of(rest.x(), rest.y(), 0, 0);
                middle = rest;
            }
            mapColumn = cols[1];
        }
        int firstColW = narrow ? GridGuide.columns(content, gap, 40, 60)[0].w() : squads.w();
        Rect currentRole = Rect.of(m, footY, Math.max(0, Math.min(firstColW, deployButton.x() - gap - m)), FOOTER_H);
        int statusX = currentRole.right() + gap;
        Rect status = Rect.of(statusX, footY, Math.max(0, deployButton.x() - gap - statusX), FOOTER_H);

        // колонка отрядов: список, внизу «создать отряд» (на узком — строка отряда над колонкой)
        Rect squadList = zero, createRow = narrowRow != null ? narrowRow : zero;
        if (squads.w() > 0 && squads.h() > 0 && narrowRow != null) {
            squadList = squads.inset(4, COLUMN_HEADER + 4, 4, 4);
        } else if (squads.w() > 0 && squads.h() > 0) {
            Rect body = squads.inset(4, COLUMN_HEADER + 4, 4, 4);
            int create = noSquad ? CREATE_ROW_H : 0;
            squadList = Rect.of(body.x(), body.y(), body.w(), Math.max(0, body.h() - (create > 0 ? create + 4 : 0)));
            createRow = create > 0 ? Rect.of(body.x(), body.bottom() - create, body.w(), create) : zero;
        }

        // колонка ролей: роли сверху (по содержимому, точкам — не меньше строки), точки — целыми строками (до трёх,
        // если есть место; дальше не выше 30 %), чат — остаток (меньше CHAT_MIN_H — отдаётся точкам)
        Rect roles = zero, spawns = zero, chat = zero;
        if (middle.w() > 0 && middle.h() > 0) {
            int roleMin = COLUMN_HEADER + 26;
            int want = Math.max(1, spawnCount);
            int minRows = Math.min(want, SPAWN_ROWS_MIN);
            // роли — по содержимому и в первую очередь: все группы ролей видны без прокрутки (живая игра 03.12,
            // 1600×900: «Специалисты» уехали под прокрутку при потолке 45 %); точкам остаётся хотя бы одна строка,
            // дальше — до трёх, чат — остаток. Сетка ужимается под {@link #rolesMaxH} (RoleGridLayout.fit).
            int rolesH = Math.min(Math.max(rolesNeed, roleMin), middle.h() - gap - spawnsHeight(1));
            rolesH = Math.max(Math.min(roleMin, middle.h()), rolesH);
            int avail = Math.max(0, middle.h() - rolesH - gap);
            int cap = Math.max(spawnsHeight(minRows), (int) Math.round(middle.h() * SPAWNS_MAX));
            int rows = want;
            while (rows > minRows && spawnsHeight(rows) > cap) rows--;
            int chatH = avail - spawnsHeight(rows) - gap;
            if (chatH < CHAT_MIN_H) {
                chatH = 0;
                rows = Math.min(want, spawnRowsIn(avail));
            }
            int spawnsH = rows > 0 ? Math.min(avail, spawnsHeight(rows)) : Math.min(avail, roleMin);
            roles = Rect.of(middle.x(), middle.y(), middle.w(), rolesH);
            spawns = Rect.of(middle.x(), roles.bottom() + gap, middle.w(), spawnsH);
            chat = chatH > 0 ? Rect.of(middle.x(), spawns.bottom() + gap, middle.w(), chatH) : zero;
        }

        // колонка карты: карта во всю колонку; в режиме снаряжения — панель кита и боец
        Rect map = zero, loadout = zero, portrait = zero;
        // «Карта | Снаряжение» — подписи ×1 целиком и на минимальном окне (аудит slot4: «Снаряжение» ужималось до 90 %)
        int switchW = Math.min(mapColumn.w() * 3 / 5, 170);
        Rect viewSwitch =
                mapColumn.w() > 0 ? Rect.of(mapColumn.right() - switchW - 4, mapColumn.y() + 3, switchW, TABS_H) : zero;
        if (mapColumn.w() > 0 && mapColumn.h() > 0) {
            Rect body = mapColumn.inset(4, COLUMN_HEADER + 4, 4, 4);
            if (kitView) {
                Rect[] lp = GridGuide.columns(body, gap, LOADOUT_SHARE, 1 - LOADOUT_SHARE);
                loadout = lp[0];
                portrait = lp[1];
            } else {
                map = body;
            }
        }
        return new Result(
                top,
                title,
                tabs,
                center,
                side,
                close,
                content,
                squads,
                squadList,
                createRow,
                roles,
                spawns,
                chat,
                mapColumn,
                map,
                loadout,
                portrait,
                viewSwitch,
                bottom,
                status,
                deployButton,
                narrow,
                currentRole);
    }
}
