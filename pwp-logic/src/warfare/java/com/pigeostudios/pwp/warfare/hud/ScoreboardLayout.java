package com.pigeostudios.pwp.warfare.hud;

/**
 * Раскладка табло Tab ({@code ScoreboardOverlay}) по ширине — чистая логика, проверяется тестом на размерах окна и
 * GUI 2/3/4 без игры. Перепроверка 30.11: при открытой по Tab карте и GUI 3–4 колонки счёта считались от правого
 * края фиксированными ширинами, колонка ника уходила в ноль или в минус — «Игрок» налезал на «С О ms», ник
 * превращался в «★…», при GUI 4 таблица вылезала за левый край.
 *
 * <p>Правила:
 *
 * <ul>
 *   <li>ник главный: сначала прячутся второстепенные колонки — «П» (помощь), затем «Роль» — пока ник (самый длинный
 *       в списке, не больше 16 символов) не влезет целиком; затем «О», «С», «У» — только пока ник уже
 *       {@code nickMin}; очки и пинг видны всегда; лишнее место подробной строки уходит роли (до {@code roleMax});
 *   <li>краткая колонка (враг) — ник и пинг ровно по ширине содержимого, всё остальное — своей команде;
 *   <li>две колонки команд — если обе влезают с ником целиком, иначе вторая под первой на всю ширину
 *       ({@link Split#stacked}).
 * </ul>
 *
 * Координаты — смещения от левого края колонки команды; {@code -1} — колонка скрыта.
 */
public final class ScoreboardLayout {
    /** Поля панели табло слева и справа. */
    public static final int PAD = 4;
    /** Зазор между колонками команд. */
    public static final int TEAM_GAP = 8;

    /** Отступ ника от левого края колонки команды. */
    public static final int NAME_INSET = 2;

    private ScoreboardLayout() {}

    /**
     * Замеры шрифта (GUI-пиксели).
     *
     * @param nick ширина самого длинного ника строки (со «★ »), не больше ширины 16 символов
     * @param nickMin меньше этого ник не ужимаем, пока есть что прятать (≈10 символов)
     * @param role колонка роли — наименьшая
     * @param roleMax до этой ширины роль растёт, если место есть
     * @param num колонка «У»/«С»/«О»/«П» («00»)
     * @param ping колонка пинга
     * @param score колонка очков («0000»)
     * @param gap зазор между колонками
     */
    public record Metrics(int nick, int nickMin, int role, int roleMax, int num, int ping, int score, int gap) {}

    /** Колонки строки: ширина ника и смещения колонок ({@code -1} — скрыта). */
    public record Columns(int nameW, int roleX, int roleW, int kX, int dX, int rX, int aX, int scoreX, int pingX) {
        public boolean showRole() {
            return roleX >= 0;
        }
    }

    /** Раскладка колонок команд в панели: две рядом или вторая под первой; ширины колонок и смещение второй. */
    public record Split(boolean stacked, int leftW, int rightX, int rightW) {}

    /** Ширина панели табло: по Tab с картой — слева от карты, не уже половины экрана, не шире 640. */
    public static int panelWidth(int screenW, boolean mapOpen, int sideMapX) {
        return Math.max(0, Math.min(area(screenW, mapOpen, sideMapX) - 24, 640));
    }

    /** Ширина области под табло (панель по её центру). */
    public static int area(int screenW, boolean mapOpen, int sideMapX) {
        return mapOpen ? Math.max(screenW / 2, sideMapX - 6) : screenW;
    }

    /** Подробная строка (своя команда, наблюдатель): ник + роль + У/С/О/П + очки + пинг. */
    public static Columns detailed(int w, Metrics m) {
        boolean role = true, k = true, d = true, r = true, a = true;
        if (name(w, m, role, k, d, r, a) < m.nick()) a = false;
        if (name(w, m, role, k, d, r, a) < m.nick()) role = false;
        // без роли места хватило и на «П» — вернуть её
        if (!role && !a && name(w, m, false, k, d, r, true) >= m.nick()) a = true;
        if (name(w, m, role, k, d, r, a) < m.nickMin()) a = false;
        if (name(w, m, role, k, d, r, a) < m.nickMin()) r = false;
        if (name(w, m, role, k, d, r, a) < m.nickMin()) d = false;
        if (name(w, m, role, k, d, r, a) < m.nickMin()) k = false;
        int roleW = 0;
        if (role) {
            int spare = name(w, m, true, k, d, r, a) - m.nick();
            roleW = m.role() + clamp(spare, 0, Math.max(0, m.roleMax() - m.role()));
        }
        // справа налево: пинг, очки, П, О, С, У, роль
        int pingX = Math.max(0, w - m.ping());
        int scoreX = Math.max(0, pingX - m.gap() - m.score());
        int cur = scoreX - m.gap();
        int aX = -1, rX = -1, dX = -1, kX = -1, roleX = -1;
        if (a) {
            aX = cur - m.num();
            cur = aX - m.gap();
        }
        if (r) {
            rX = cur - m.num();
            cur = rX - m.gap();
        }
        if (d) {
            dX = cur - m.num();
            cur = dX - m.gap();
        }
        if (k) {
            kX = cur - m.num();
            cur = kX - m.gap();
        }
        if (role) {
            roleX = cur - roleW;
            cur = roleX - m.gap();
        }
        return new Columns(Math.max(0, cur), roleX, roleW, kX, dX, rX, aX, scoreX, pingX);
    }

    /** Краткая строка (враг): ник + пинг. */
    public static Columns brief(int w, Metrics m) {
        int pingX = Math.max(0, w - m.ping());
        return new Columns(Math.max(0, pingX - m.gap()), -1, 0, -1, -1, -1, -1, -1, pingX);
    }

    /**
     * Колонки команд во внутренней ширине панели {@code inner} (без {@link #PAD}). Одинаковые (обе подробные у
     * наблюдателя, обе краткие у игрока без команды) — пополам; своя и враг — врагу ровно под ник и пинг, остальное
     * своей. Не влезают с ником целиком — вторая под первой.
     */
    public static Split split(int inner, boolean leftDetailed, boolean rightDetailed, Metrics m) {
        int in = Math.max(0, inner);
        int left = minWidth(leftDetailed, m);
        int right = minWidth(rightDetailed, m);
        if (in < left + TEAM_GAP + right) return new Split(true, in, 0, in);
        int rightW = leftDetailed == rightDetailed ? (in - TEAM_GAP) / 2 : right;
        int leftW = in - TEAM_GAP - rightW;
        return new Split(false, leftW, leftW + TEAM_GAP, rightW);
    }

    private static int minWidth(boolean detailed, Metrics m) {
        int w = m.nick() + NAME_INSET + m.gap() + m.ping();
        return detailed ? w + 3 * (m.num() + m.gap()) + m.score() + m.gap() : w;
    }

    private static int name(int w, Metrics m, boolean role, boolean k, boolean d, boolean r, boolean a) {
        int used = m.score() + m.gap() + m.ping() + m.gap();
        if (k) used += m.num() + m.gap();
        if (d) used += m.num() + m.gap();
        if (r) used += m.num() + m.gap();
        if (a) used += m.num() + m.gap();
        if (role) used += m.role() + m.gap();
        return w - used;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
