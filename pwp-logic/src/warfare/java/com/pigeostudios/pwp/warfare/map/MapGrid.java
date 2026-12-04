package com.pigeostudios.pwp.warfare.map;

/**
 * Сетка тактической карты (как в Squad): квадраты {@link #CELL} блоков от левого-верхнего угла карты матча, колонки
 * A–Z, AA…, строки 1–N; внутри квадрата — «клавиатура» 3×3 (7 8 9 сверху, 1 2 3 снизу), например «C4-7». Одна
 * формула для клиента (подписи сетки) и сервера (сообщения способностей командира, запросы).
 */
public final class MapGrid {
    /** Размер квадрата, блоков. */
    public static final long CELL = 300L;
    /** Подквадрат «клавиатуры», блоков. */
    public static final long SUB = CELL / 3;

    private MapGrid() {}

    /** Начало сетки по оси: угол карты матча, кратно {@link #CELL}. */
    public static long origin(double mapCenter, double mapSize) {
        return Math.floorDiv((long) (mapCenter - mapSize / 2.0), CELL) * CELL; // как MapView раньше
    }

    /** Колонка буквами: 0 → A, 25 → Z, 26 → AA; отрицательная — «?». */
    public static String column(long n) {
        if (n < 0) return "?";
        StringBuilder sb = new StringBuilder();
        while (true) {
            sb.insert(0, (char) ('A' + (int) (n % 26)));
            if (n < 26) break;
            n = n / 26 - 1;
        }
        return sb.toString();
    }

    /**
     * Точка внутри карты матча (квадрат {@code mapSize} с центром в {@code mapCenter}) — у неё есть квадрат сетки. Вне
     * карты колонка уходит в минус («?») или строка в ноль: такой «квадрат» игроку не показывать. Карта не
     * синхронизирована ({@code mapSize ≤ 0}) — считается, что внутри (поведение до проверки).
     */
    public static boolean contains(double wx, double wz, double mapCenterX, double mapCenterZ, double mapSize) {
        if (!(mapSize > 0)) return true;
        double h = mapSize / 2.0;
        return wx >= mapCenterX - h && wx < mapCenterX + h && wz >= mapCenterZ - h && wz < mapCenterZ + h;
    }

    /** Квадрат точки, напр. «C4». */
    public static String kp(double wx, double wz, double mapCenterX, double mapCenterZ, double mapSize) {
        long col = Math.floorDiv((long) wx - origin(mapCenterX, mapSize), CELL);
        long row = Math.floorDiv((long) wz - origin(mapCenterZ, mapSize), CELL) + 1;
        return column(col) + row;
    }

    /** Квадрат с клавиатурой, напр. «C4-7» (7 — верхний левый подквадрат, 3 — нижний правый). */
    public static String kpKeypad(double wx, double wz, double mapCenterX, double mapCenterZ, double mapSize) {
        long dx = Math.floorMod((long) wx - origin(mapCenterX, mapSize), CELL);
        long dz = Math.floorMod((long) wz - origin(mapCenterZ, mapSize), CELL);
        int subCol = (int) (dx / SUB), subRow = (int) (dz / SUB);
        int key = (2 - subRow) * 3 + subCol + 1;
        return kp(wx, wz, mapCenterX, mapCenterZ, mapSize) + "-" + key;
    }
}
