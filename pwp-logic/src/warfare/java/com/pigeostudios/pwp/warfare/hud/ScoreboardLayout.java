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
 *   <li>ник главный: сначала прячутся второстепенные колонки — «ms», затем «Роль» — пока ник (самый длинный в
 *       списке, не больше 16 символов) не влезет целиком; затем «О», «С», «У» — только пока ник уже {@code nickMin};
 *       очки видны всегда;
 *   <li>две колонки команд (своя слева, враг справа) — если обе влезают с ником целиком, иначе враг под своей
 *       командой на всю ширину ({@link Split#stacked}).
 * </ul>
 *
 * Координаты — смещения от левого края колонки команды; {@code -1} — колонка скрыта.
 */
public final class ScoreboardLayout {
    /** Поля панели табло слева и справа. */
    public static final int PAD = 4;
    /** Зазор между колонками команд. */
    public static final int TEAM_GAP = 8;

    private ScoreboardLayout() {}

    /**
     * Замеры шрифта (GUI-пиксели).
     *
     * @param nick ширина самого длинного ника строки (со «★ »), не больше ширины 16 символов
     * @param nickMin меньше этого ник не ужимаем, пока есть что прятать (≈10 символов)
     * @param role колонка роли
     * @param num колонка «У»/«С»/«О» («00»)
     * @param ping колонка «ms» («000ms»)
     * @param score колонка очков («0000»)
     * @param gap зазор между колонками
     */
    public record Metrics(int nick, int nickMin, int role, int num, int ping, int score, int gap) {}

    /** Колонки подробной строки: ширина ника и смещения колонок ({@code -1} — скрыта). */
    public record Columns(int nameW, int roleX, int roleW, int kX, int dX, int rX, int pingX, int scoreX) {
        public boolean showRole() {
            return roleX >= 0;
        }
    }

    /** Раскладка колонок команд в панели: две рядом или враг под своей; ширины колонок и смещение второй. */
    public record Split(boolean stacked, int ownW, int enemyX, int enemyW) {}

    /** Ширина панели табло (как прежде): по Tab с картой — слева от карты, не уже половины экрана, не шире 620. */
    public static int panelWidth(int screenW, boolean mapOpen, int sideMapX) {
        return Math.max(0, Math.min(area(screenW, mapOpen, sideMapX) - 24, 620));
    }

    /** Ширина области под табло (панель по её центру). */
    public static int area(int screenW, boolean mapOpen, int sideMapX) {
        return mapOpen ? Math.max(screenW / 2, sideMapX - 6) : screenW;
    }

    /** Подробная строка (своя команда, наблюдатель): ник + роль + У/С/О + ms + очки. */
    public static Columns detailed(int w, Metrics m) {
        // порядок справа налево: очки, ms, О, С, У, роль; прячем: ms, роль (до ника целиком), О, С, У (до nickMin)
        boolean ping = true, role = true, r = true, d = true, k = true;
        if (name(w, m, ping, role, r, d, k) < m.nick()) ping = false;
        if (name(w, m, ping, role, r, d, k) < m.nick()) role = false;
        // без роли места хватило и на «ms» — вернуть её
        if (!ping && !role && name(w, m, true, false, r, d, k) >= m.nick()) ping = true;
        if (name(w, m, ping, role, r, d, k) < m.nickMin()) r = false;
        if (name(w, m, ping, role, r, d, k) < m.nickMin()) d = false;
        if (name(w, m, ping, role, r, d, k) < m.nickMin()) k = false;
        int scoreX = Math.max(0, w - m.score());
        int cur = scoreX - m.gap();
        int pingX = -1, rX = -1, dX = -1, kX = -1, roleX = -1;
        if (ping) {
            pingX = cur - m.ping();
            cur = pingX - m.gap();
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
            roleX = cur - m.role();
            cur = roleX - m.gap();
        }
        return new Columns(Math.max(0, cur), roleX, role ? m.role() : 0, kX, dX, rX, pingX, scoreX);
    }

    /** Краткая строка (враг): ник + очки. */
    public static Columns brief(int w, Metrics m) {
        int scoreX = Math.max(0, w - m.score());
        return new Columns(Math.max(0, scoreX - m.gap()), -1, 0, -1, -1, -1, -1, scoreX);
    }

    /**
     * Колонки команд во внутренней ширине панели {@code inner} (без {@link #PAD}). Рядом — если своя влезает с ником
     * целиком и «У/С/О», а враг — с ником целиком (наблюдатель: обе подробные поровну); иначе враг под своей.
     */
    public static Split split(int inner, boolean observer, Metrics m) {
        int in = Math.max(0, inner);
        int own = m.nick() + 3 * (m.num() + m.gap()) + m.score() + m.gap();
        int enemy = observer ? own : m.nick() + m.score() + m.gap();
        if (in < own + TEAM_GAP + enemy) return new Split(true, in, 0, in);
        int half = (in - TEAM_GAP) / 2;
        int enemyW = observer ? in - TEAM_GAP - half : clamp(in * 38 / 100, enemy, in - TEAM_GAP - own);
        int ownW = in - TEAM_GAP - enemyW;
        return new Split(false, ownW, ownW + TEAM_GAP, enemyW);
    }

    private static int name(int w, Metrics m, boolean ping, boolean role, boolean r, boolean d, boolean k) {
        int used = m.score() + m.gap();
        if (ping) used += m.ping() + m.gap();
        if (r) used += m.num() + m.gap();
        if (d) used += m.num() + m.gap();
        if (k) used += m.num() + m.gap();
        if (role) used += m.role() + m.gap();
        return w - used;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
