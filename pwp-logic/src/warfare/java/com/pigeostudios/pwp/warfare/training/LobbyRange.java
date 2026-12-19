package com.pigeostudios.pwp.warfare.training;

import com.pigeostudios.pwp.warfare.duel.DuelDesign;
import java.util.ArrayList;
import java.util.List;

/**
 * Мир лобби (решение владельца 07.12.2026: «стрельбище в лобби, отдельный матч не занимать»; «общая платформа, где
 * ждут матч, и отдельные места подальше — стрельбище на пехоту и на технику»). Три зоны от точки (0, 0):
 *
 * <ul>
 *   <li><b>хаб</b> — площадка вокруг места появления, тут ждут матч, никто не стреляет и не ездит;
 *   <li><b>пехотное стрельбище</b> — к северу (+Z), стрельба от хаба: 16 дорожек 25–200 м и две движущиеся мишени;
 *   <li><b>танкодром</b> — к югу (−Z): площадки машин, трасса-кольцо на время, корпуса-мишени на 75–200 м и
 *       мишени в воздухе (вертолёты, самолёт) — по раскладке {@link Layout}, её меняют в карточке «Стрельбище»;
 *   <li><b>дуэльные арены</b> — слоты далеко к востоку (+X, за прорисовкой хаба): закрытые комнатки 1 на 1. Слот
 *       строится процедурно, когда игрок создал дуэльную комнату, — в выбранном хозяином дизайне ({@link DuelDesign},
 *       «Случайная» — укрытия по зерну); попасть — только дуэлью ({@code DuelService}), пешком не зайти. В зоны
 *       ({@link #areas()}) не входят: строит и чинит их {@code DuelService}.
 * </ul>
 *
 * Здесь — вся раскладка от высоты земли: блоки по зонам ({@link #areas()}), мишени, трасса, площадки, подписи, точки
 * переноса и чанки, которые держать загруженными. Строит и чинит сервер ({@code LobbyRangeService}), мишени ставит
 * {@code RangeService}. Поменял раскладку — подними {@link #VERSION}: сервер перестроит мир.
 */
public final class LobbyRange {
    /** Версия раскладки: другая в метке мира — площадка строится заново. */
    public static final int VERSION = 3;

    // ---------------------------------------------------------------- хаб
    /** Хаб — квадрат ±HUB_HALF вокруг (0, 0). */
    public static final int HUB_HALF = 20;
    /** Ширина прохода в ограде хаба и дорожки к зонам (нечётная — по центру x = 0). */
    public static final int PATH_HALF = 2;

    // ---------------------------------------------------------------- пехота (стрельба в +Z)
    /** Где стоит стрелок (за бруствером). */
    public static final int INF_SHOOTER_Z = 160;
    /** Бруствер огневого рубежа (1 блок, стреляют поверх). */
    public static final int INF_PARAPET_Z = INF_SHOOTER_Z + 1;
    /** Площадка за рубежом: от z до z. */
    public static final int INF_PLAZA_Z0 = INF_SHOOTER_Z - 16;

    /** Дальности неподвижных мишеней по дорожкам слева направо, м: по две дорожки на дальность (толпа). */
    public static final int[] DISTANCES = {25, 25, 50, 50, 75, 75, 100, 100, 125, 125, 150, 150, 175, 175, 200, 200};
    /** Ширина дорожки, блоков. */
    public static final int LANE_W = 4;
    /** Левый край первой дорожки. */
    public static final int LANES_X0 = -52;
    /** Движущиеся мишени: {x от, x до (включительно), дальность} — справа от неподвижных. */
    public static final int[][] MOVING = {{14, 33, 50}, {35, 54, 100}};
    /** Скорость движущейся мишени, блоков в секунду. */
    public static final double MOVING_SPEED = 3;

    // ---------------------------------------------------------------- танкодром (стрельба в −Z)
    /** Площадки машин: столько, шаг по x, размер квадрата; центр первой — x = PAD_X0, ряд — на z = PAD_Z. */
    public static final int PAD_COUNT = 8;

    public static final int PAD_STEP = 10;
    public static final int PAD_SIZE = 7;
    public static final int PAD_X0 = -35;
    public static final int PAD_Z = -203;
    /** Огневой рубеж танкодрома: от него считаются дальности корпусов. */
    public static final int TANK_FIRE_Z = -220;
    /** Места корпусов-мишеней: {x, дальность}, у каждого вал; вид машины на месте — по раскладке {@link Layout}. */
    public static final int[][] HULLS = {{-35, 75}, {-20, 100}, {-5, 150}, {10, 200}, {25, 125}, {40, 175}};

    /**
     * Раскладка мишеней танкодрома (просьба владельца 19.12: «не хватает вертолётов, самолёта, лёгкой брони, разные
     * раскладки»): вид машины на каждом месте {@link #HULLS} и мишени в воздухе. Одна на всех — меняют в карточке
     * «Стрельбище» (сервер — {@code LobbyRangeService.setLayout}, с паузой между сменами).
     */
    public enum Layout {
        /** Всего понемногу: от транспорта до танка, ПВО и вертолёт над полем. */
        MIXED(
                new String[] {"TRANSPORT", "MRAP", "IFV", "TANK", "APC", "AA"},
                new Air[] {new Air("HELI_TRANSPORT", -15, -15, 160, 28, 0)}),
        /** Лёгкая техника: транспорт, бронеавтомобили, БТР — для LAT и пулемётов. */
        LIGHT(new String[] {"TRANSPORT", "MRAP", "APC", "MRAP", "TRANSPORT", "AA"}, new Air[0]),
        /** Тяжёлая броня: БМП и танки — для HAT и танкистов. */
        HEAVY(new String[] {"APC", "IFV", "TANK", "TANK", "IFV", "TANK"}, new Air[0]),
        /** Авиация для ПВО и ПЗРК: висящий транспортный вертолёт, ударный ходит над полем, самолёт — проходом. */
        AIR(new String[] {"AA", "TRANSPORT", "MRAP", "APC", "TRANSPORT", "AA"}, new Air[] {
            new Air("HELI_TRANSPORT", -25, -25, 120, 24, 0),
            new Air("HELI_ATTACK", -40, 45, 165, 34, 5),
            new Air("CAS_FIGHTER", -45, 50, 200, 60, 14)
        });

        private final String[] kinds;
        private final Air[] air;

        Layout(String[] kinds, Air[] air) {
            this.kinds = kinds;
            this.air = air;
        }

        /** Вид машины на месте {@code i} из {@link #HULLS}. */
        public String kind(int i) {
            return kinds[i];
        }

        /** «LIGHT» → раскладка; неизвестное — null. */
        public static Layout parse(String s) {
            if (s == null) return null;
            for (Layout l : values()) if (l.name().equalsIgnoreCase(s.trim())) return l;
            return null;
        }
    }

    /**
     * Мишень в воздухе: категория пула, путь по x от {@code x0} до {@code x1} (равны — висит), дальность от рубежа,
     * высота над землёй, скорость (блоков в секунду; 0 — висит).
     */
    record Air(String kind, int x0, int x1, int distance, int height, double speed) {}
    /** Трасса — кольцо ворот вокруг центра, сбоку от огневого рубежа (не под огнём). */
    public static final double COURSE_CX = -115;

    public static final double COURSE_CZ = -295;
    public static final double COURSE_R = 55;
    public static final int COURSE_GATES = 8;
    public static final double COURSE_GATE_R = 9;
    /** Колея трассы — полоса ±TRACK_HALF вокруг кольца. */
    public static final int TRACK_HALF = 5;
    /** Машина дальше этого от края танкодрома — убирается (на хаб и на рубеж пехоты не заезжают). */
    public static final int TANK_LEAVE_MARGIN = 8;

    // ---------------------------------------------------------------- дуэльные арены (далеко к востоку)
    /** Слотов-арен: у каждой дуэльной комнаты своя (столько комнат может быть разом). */
    public static final int DUEL_SLOTS = 16;
    /** Слоты сеткой: столько в ряд по x. */
    public static final int DUEL_COLS = 4;
    /** Полуширина арены внутри стен: пол от −HALF до +HALF вокруг центра (поле 27×27 блоков). */
    public static final int DUEL_HALF = 13;
    /** Высота стен (без крыши: в лобби день, сверху светло; с укрытия не перепрыгнуть — они ниже на 3). */
    public static final int DUEL_WALL_H = 6;
    /**
     * Центр первого слота и шаг сетки (между стенами — зазор). Далеко от хаба и стрельбищ (просьба владельца 13.12): за
     * прорисовкой лобби, стрельба там не слышна и не видна.
     */
    public static final int DUEL_X0 = 700;

    public static final int DUEL_Z0 = -75;
    public static final int DUEL_STEP = 50;
    /** Точки появления — на столько блоков от центра к торцам (лицом друг к другу). */
    public static final int DUEL_SPAWN = 11;

    // ---------------------------------------------------------------- общее
    /** Сколько блоков воздуха расчищать над землёй. */
    public static final int CLEAR_HEIGHT = 12;
    /** Сколько слоёв земли подсыпать под поверхность (вместе с ней). */
    public static final int GROUND_DEPTH = 3;
    /** Пехотные мишени смотрят на стрелка (−Z). */
    public static final float TARGET_YAW = 180F;
    /** Корпуса стоят бортом к рубежу. */
    public static final float HULL_YAW = 90F;
    /**
     * Дальность прорисовки лобби (server.properties), при которой клиент видит дальнюю мишень: сущность видна, только
     * пока её чанк у игрока загружен.
     */
    public static final int VIEW_DISTANCE = 16;

    private final int groundY;
    private List<Area> areas;

    private LobbyRange(int groundY) {
        this.groundY = groundY;
    }

    /** Раскладка на земле высотой {@code groundY} (верхний блок земли; стоят на groundY + 1). */
    public static LobbyRange at(int groundY) {
        return new LobbyRange(groundY);
    }

    public int groundY() {
        return groundY;
    }

    /** Зоны лобби: куда переносит карточка «Стрельбище». */
    public enum Zone {
        HUB,
        INFANTRY,
        TANKS
    }

    /** Из чего блок. Сервер переводит в блоки Minecraft. */
    public enum Material {
        AIR,
        /** Трава поля. */
        GROUND,
        /** Земля под травой. */
        DIRT,
        /** Пол площадок (хаб, рубеж, стоянка машин). */
        FLOOR,
        /** Бруствер рубежа. */
        PARAPET,
        /** Перегородка между дорожками. */
        DIVIDER,
        /** Отметка дальности поперёк дорожек. */
        MARK,
        /** Гравий: ось дорожки, тропы между зонами. */
        PATH,
        /** Вал за мишенью. */
        BERM,
        /** Щит за пехотной мишенью — светлый фон, мишень видно на 200 м. */
        BOARD,
        /** Низкая ограда хаба. */
        WALL,
        /** Площадка машины. */
        PAD,
        /** Колея трассы. */
        TRACK,
        /** Столб ворот трассы. */
        POST,
        /** Пол дуэльной арены: светлый камень (склад). */
        ARENA_FLOOR,
        /** Пол: замшелый булыжник (руины). */
        ARENA_FLOOR_MOSS,
        /** Пол: тёмный (коридоры, контейнеры). */
        ARENA_FLOOR_DARK,
        /** Пол: песчаник (пустыня). */
        ARENA_FLOOR_SAND,
        /** Стена арены: тёмный сланец. */
        ARENA_WALL,
        /** Стена: потрескавшийся кирпич (руины). */
        ARENA_WALL_RUIN,
        /** Стена: бетон (коридоры). */
        ARENA_WALL_CONCRETE,
        /** Стена: резной песчаник (пустыня). */
        ARENA_WALL_SAND,
        /** Укрытие: ящики (доски). */
        COVER,
        /** Укрытие: булыжник. */
        COVER_STONE,
        /** Укрытие: бетон. */
        COVER_CONCRETE,
        /** Укрытие: песчаник. */
        COVER_SAND,
        /** Укрытие: контейнер (крашеный металл). */
        COVER_CONTAINER
    }

    /** Фигура из блоков; порядок в зоне важен — позднее перекрывает раннее. */
    public sealed interface Shape permits Box, Ring {
        Material material();

        boolean has(int x, int y, int z);

        int minX();

        int maxX();

        int minY();

        int maxY();

        int minZ();

        int maxZ();
    }

    /** Параллелепипед блоков, концы включительно. */
    public record Box(int x0, int y0, int z0, int x1, int y1, int z1, Material material) implements Shape {
        public Box {
            int ax = Math.min(x0, x1), bx = Math.max(x0, x1);
            int ay = Math.min(y0, y1), by = Math.max(y0, y1);
            int az = Math.min(z0, z1), bz = Math.max(z0, z1);
            x0 = ax;
            x1 = bx;
            y0 = ay;
            y1 = by;
            z0 = az;
            z1 = bz;
        }

        public boolean contains(double x, double y, double z) {
            return x >= x0 && x < x1 + 1 && y >= y0 && y < y1 + 1 && z >= z0 && z < z1 + 1;
        }

        @Override
        public boolean has(int x, int y, int z) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1;
        }

        @Override
        public int minX() {
            return x0;
        }

        @Override
        public int maxX() {
            return x1;
        }

        @Override
        public int minY() {
            return y0;
        }

        @Override
        public int maxY() {
            return y1;
        }

        @Override
        public int minZ() {
            return z0;
        }

        @Override
        public int maxZ() {
            return z1;
        }
    }

    /** Кольцо в один слой: блоки, чей центр от (cx, cz) на расстоянии от rIn до rOut. */
    public record Ring(double cx, double cz, double rIn, double rOut, int y, Material material) implements Shape {
        @Override
        public boolean has(int x, int yy, int z) {
            if (yy != y) return false;
            double d = Math.hypot(x + 0.5 - cx, z + 0.5 - cz);
            return d >= rIn && d <= rOut;
        }

        @Override
        public int minX() {
            return (int) Math.floor(cx - rOut);
        }

        @Override
        public int maxX() {
            return (int) Math.ceil(cx + rOut);
        }

        @Override
        public int minY() {
            return y;
        }

        @Override
        public int maxY() {
            return y;
        }

        @Override
        public int minZ() {
            return (int) Math.floor(cz - rOut);
        }

        @Override
        public int maxZ() {
            return (int) Math.ceil(cz + rOut);
        }
    }

    /** Прямоугольник поля (концы включительно) и его фигуры по порядку. */
    public record Area(Zone zone, int x0, int z0, int x1, int z1, List<Shape> shapes) {
        public boolean contains(int x, int z) {
            return x >= x0 && x <= x1 && z >= z0 && z <= z1;
        }

        public long columns() {
            return (long) (x1 - x0 + 1) * (z1 - z0 + 1);
        }
    }

    /** Подпись в мире (текст-дисплей): ключ lang и число-аргумент (−1 — без аргумента). */
    public record Label(double x, double y, double z, String key, int arg, float scale) {}

    /** Пехотная дорожка: центр по x, края, дальность мишени, движущаяся ли. */
    public record Lane(int index, double centerX, int x0, int x1, int distance, boolean moving) {}

    /** Площадка машины: центр блока и куда смотрит машина. */
    public record Pad(int index, double x, double z, float yaw) {}

    // ================================================================ края зон

    public static int infMinX() {
        return LANES_X0 - 4;
    }

    public static int infMaxX() {
        return MOVING[MOVING.length - 1][1] + 4;
    }

    public static int infMinZ() {
        return INF_PLAZA_Z0 - 2;
    }

    public static int infMaxZ() {
        return INF_SHOOTER_Z + maxDistance() + 15;
    }

    public static int tankMinX() {
        return (int) Math.floor(COURSE_CX - COURSE_R - TRACK_HALF - 8);
    }

    public static int tankMaxX() {
        return 50;
    }

    public static int tankMinZ() {
        return TANK_FIRE_Z - maxHullDistance() - 12;
    }

    public static int tankMaxZ() {
        return PAD_Z + 15;
    }

    /** Огневые края танкодрома (держим чанки загруженными): рубеж, корпуса и валы. */
    static int tankFireMinX() {
        return -45;
    }

    static int tankFireMaxX() {
        return tankMaxX();
    }

    /** Самый западный край арен (с запасом вокруг стен). */
    public static int duelMinX() {
        return DUEL_X0 - DUEL_HALF - 4;
    }

    public static int maxDistance() {
        int m = 0;
        for (int d : DISTANCES) m = Math.max(m, d);
        for (int[] mv : MOVING) m = Math.max(m, mv[2]);
        return m;
    }

    public static int maxHullDistance() {
        int m = 0;
        for (int[] h : HULLS) m = Math.max(m, h[1]);
        return m;
    }

    // ================================================================ пехота

    /** Дорожки: неподвижные слева направо, затем движущиеся. */
    public static List<Lane> lanes() {
        List<Lane> out = new ArrayList<>();
        for (int i = 0; i < DISTANCES.length; i++) {
            int x0 = LANES_X0 + LANE_W * i;
            out.add(new Lane(i, x0 + LANE_W / 2.0, x0, x0 + LANE_W - 1, DISTANCES[i], false));
        }
        for (int i = 0; i < MOVING.length; i++) {
            int[] m = MOVING[i];
            out.add(new Lane(DISTANCES.length + i, (m[0] + m[1] + 1) / 2.0, m[0], m[1], m[2], true));
        }
        return out;
    }

    /** z пехотной мишени на дальности {@code d}. */
    public static double targetZ(int d) {
        return INF_SHOOTER_Z + d + 0.5;
    }

    /** Пехотные мишени: по одной на дорожку, движущиеся — челноком поперёк своей дорожки. */
    public static List<RangeTargets.Spec> infantryTargets() {
        List<RangeTargets.Spec> out = new ArrayList<>();
        for (Lane l : lanes()) {
            double z = targetZ(l.distance());
            if (l.moving()) {
                out.add(new RangeTargets.Spec(
                        RangeTargets.Kind.MOVING, l.x0() + 2.5, z, l.x1() - 1.5, z, MOVING_SPEED, "", TARGET_YAW));
            } else {
                out.add(RangeTargets.Spec.post(l.centerX(), z, TARGET_YAW));
            }
        }
        return out;
    }

    // ================================================================ танкодром

    /** z корпуса на дальности {@code d} от рубежа танкодрома. */
    public static double hullZ(int d) {
        return TANK_FIRE_Z - d + 0.5;
    }

    /** Мишени танкодрома по раскладке по умолчанию ({@link Layout#MIXED}). */
    public static List<RangeTargets.Spec> hullTargets() {
        return hullTargets(Layout.MIXED);
    }

    /**
     * Мишени танкодрома раскладки {@code layout}: корпуса на местах {@link #HULLS} бортом к рубежу, затем мишени в
     * воздухе (висящая — бортом, движущаяся — по ходу).
     */
    public static List<RangeTargets.Spec> hullTargets(Layout layout) {
        List<RangeTargets.Spec> out = new ArrayList<>();
        for (int i = 0; i < HULLS.length; i++) {
            double x = HULLS[i][0] + 0.5;
            double z = hullZ(HULLS[i][1]);
            out.add(new RangeTargets.Spec(RangeTargets.Kind.HULL, x, z, x, z, 1, layout.kind(i), HULL_YAW));
        }
        for (Air a : layout.air) {
            double z = hullZ(a.distance());
            boolean hover = a.x0() == a.x1() || a.speed() <= 0;
            double x1 = hover ? a.x0() + 0.5 : a.x1() + 0.5;
            out.add(RangeTargets.Spec.air(
                    a.x0() + 0.5, z, x1, z, hover ? 1 : a.speed(), a.kind(), hover ? HULL_YAW : 0F, a.height()));
        }
        return out;
    }

    /** Площадки машин слева направо; машина смотрит на огневой рубеж (−Z). */
    public static List<Pad> pads() {
        List<Pad> out = new ArrayList<>();
        for (int i = 0; i < PAD_COUNT; i++) out.add(new Pad(i, PAD_X0 + PAD_STEP * i + 0.5, PAD_Z + 0.5, 180F));
        return out;
    }

    /** Трасса: кольцо ворот, старт — ближайшие к площадкам ворота. */
    public static RangeCourse course() {
        double start = Math.atan2(PAD_Z - COURSE_CZ, PAD_X0 - COURSE_CX);
        return RangeCourse.ring(COURSE_CX, COURSE_CZ, COURSE_R, COURSE_GATES, COURSE_GATE_R, start);
    }

    /** Точка, от которой считается дальность на танкодроме (подпись «до рубежа»). */
    public static double[] tankFire() {
        return new double[] {0.5, TANK_FIRE_Z + 0.5};
    }

    /**
     * Игрок на стрельбище — в зоне пехоты или танкодрома (хаб и тропы — нет). Правило «тихого стрельбища»
     * ({@code com.pwp.api.lobby.LobbyQuiet}): такого лобби не дёргает. Границы зон от высоты земли не зависят.
     */
    public static boolean atRange(double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        return (bx >= infMinX() && bx <= infMaxX() && bz >= infMinZ() && bz <= infMaxZ())
                || (bx >= tankMinX() && bx <= tankMaxX() && bz >= tankMinZ() && bz <= tankMaxZ());
    }

    /** Машина ещё на танкодроме (с запасом {@link #TANK_LEAVE_MARGIN}). */
    public static boolean inTankZone(double x, double z) {
        return x >= tankMinX() - TANK_LEAVE_MARGIN
                && x < tankMaxX() + 1 + TANK_LEAVE_MARGIN
                && z >= tankMinZ() - TANK_LEAVE_MARGIN
                && z < tankMaxZ() + 1 + TANK_LEAVE_MARGIN;
    }

    // ================================================================ дуэльные комнатки

    /** Центр слота-арены по x (блок). */
    public static int duelCenterX(int slot) {
        return DUEL_X0 + DUEL_STEP * (slot % DUEL_COLS);
    }

    /** Центр слота-арены по z (блок). */
    public static int duelCenterZ(int slot) {
        return DUEL_Z0 + DUEL_STEP * (slot / DUEL_COLS);
    }

    /** Слот-арена, в которой точка (внутри стен, сами стены — тоже), или −1. Дуэлянт вне своей — ушёл из дуэли. */
    public static int duelRoomAt(double x, double z) {
        int col = (int) Math.floor((x - DUEL_X0 + DUEL_STEP / 2.0) / DUEL_STEP);
        int row = (int) Math.floor((z - DUEL_Z0 + DUEL_STEP / 2.0) / DUEL_STEP);
        if (col < 0 || col >= DUEL_COLS || row < 0 || row * DUEL_COLS >= DUEL_SLOTS) return -1;
        int slot = row * DUEL_COLS + col;
        if (slot >= DUEL_SLOTS) return -1;
        double dx = x - duelCenterX(slot), dz = z - duelCenterZ(slot);
        boolean in = dx >= -DUEL_HALF - 1 && dx < DUEL_HALF + 2 && dz >= -DUEL_HALF - 1 && dz < DUEL_HALF + 2;
        return in ? slot : -1;
    }

    /**
     * Точка появления стороны {@code side} (0 — хозяин, у южного торца, лицом на север; 1 — соперник, у северного,
     * лицом на юг): {x, y, z, yaw}.
     */
    public double[] duelSpawn(int slot, int side) {
        double x = duelCenterX(slot) + 0.5;
        int cz = duelCenterZ(slot);
        return side == 0
                ? new double[] {x, groundY + 1, cz - DUEL_SPAWN + 0.5, 0}
                : new double[] {x, groundY + 1, cz + DUEL_SPAWN + 0.5, 180};
    }

    /**
     * Фигуры арены слота {@code slot} в дизайне {@code design} (зерно {@code seed} — для «Случайной»): воздух внутри,
     * пол, стены кругом без прохода, укрытия — одинаковые у обеих сторон. Сервер ставит по ним блоки, когда создана
     * комната или начинается бой (заодно чинит побитое).
     */
    public List<Shape> duelRoomShapes(int slot, DuelDesign design, long seed) {
        DuelDesign t = design.theme(seed);
        int g = groundY;
        int h = DUEL_HALF, top = g + DUEL_WALL_H;
        int cx = duelCenterX(slot), cz = duelCenterZ(slot);
        List<Shape> s = new ArrayList<>();
        s.add(new Box(cx - h, g + 1, cz - h, cx + h, g + CLEAR_HEIGHT, cz + h, Material.AIR));
        s.add(new Box(cx - h - 1, g, cz - h - 1, cx + h + 1, g, cz + h + 1, t.floor));
        s.add(new Box(cx - h - 1, g + 1, cz - h - 1, cx + h + 1, top, cz - h - 1, t.wall));
        s.add(new Box(cx - h - 1, g + 1, cz + h + 1, cx + h + 1, top, cz + h + 1, t.wall));
        s.add(new Box(cx - h - 1, g + 1, cz - h - 1, cx - h - 1, top, cz + h + 1, t.wall));
        s.add(new Box(cx + h + 1, g + 1, cz - h - 1, cx + h + 1, top, cz + h + 1, t.wall));
        for (int[] c : design.covers(seed))
            s.add(new Box(cx + c[0], g + 1, cz + c[1], cx + c[2], g + c[4], cz + c[3], t.cover));
        return s;
    }

    /** Из чего блок арены (последняя накрывшая фигура); вне арены — null. Для проверок и превью. */
    public Material duelMaterialAt(int slot, DuelDesign design, long seed, int x, int y, int z) {
        Material m = null;
        for (Shape sh : duelRoomShapes(slot, design, seed)) if (sh.has(x, y, z)) m = sh.material();
        return m;
    }

    /**
     * «Тихое» лобби ({@code com.pwp.api.lobby.LobbyQuiet}): игрок на стрельбище или в дуэльной комнатке — меню само не
     * всплывает, в матч без голоса не перебрасывает.
     */
    public static boolean quiet(double x, double z) {
        return atRange(x, z) || duelRoomAt(x, z) >= 0;
    }

    // ================================================================ точки переноса

    /** Куда переносит кнопка зоны: {x, y, z, yaw}. */
    public double[] spawn(Zone zone) {
        return switch (zone) {
            case HUB -> new double[] {0.5, groundY + 1, 0.5, 0};
            case INFANTRY -> new double[] {0.5, groundY + 1, INF_PLAZA_Z0 + 8.5, 0};
            case TANKS -> new double[] {0.5, groundY + 1, PAD_Z + 9.5, 180};
        };
    }

    /** Место появления в лобби — хаб. */
    public double[] spawn() {
        return spawn(Zone.HUB);
    }

    // ================================================================ блоки

    /** Зоны и их фигуры: хаб, тропы, пехота, танкодром. */
    public List<Area> areas() {
        if (areas == null) areas = List.copyOf(buildAreas());
        return areas;
    }

    private List<Area> buildAreas() {
        List<Area> out = new ArrayList<>();
        out.add(hub());
        // тропы от хаба к зонам: по траве, гравием
        out.add(path(HUB_HALF + 1, infMinZ() - 1));
        out.add(path(tankMaxZ() + 1, -HUB_HALF - 1));
        out.add(infantry());
        out.add(tanks());
        return out;
    }

    /** Земля и расчистка воздуха по прямоугольнику — основа любой зоны. */
    private List<Shape> base(int x0, int z0, int x1, int z1) {
        int g = groundY;
        List<Shape> s = new ArrayList<>();
        s.add(new Box(x0, g + 1, z0, x1, g + CLEAR_HEIGHT, z1, Material.AIR));
        s.add(new Box(x0, g - GROUND_DEPTH + 1, z0, x1, g - 1, z1, Material.DIRT));
        s.add(new Box(x0, g, z0, x1, g, z1, Material.GROUND));
        return s;
    }

    private Area hub() {
        int g = groundY;
        int h = HUB_HALF;
        List<Shape> s = base(-h, -h, h, h);
        s.add(new Box(-h, g, -h, h, g, h, Material.FLOOR));
        // низкая ограда с проходами на север (пехота) и юг (танкодром)
        s.add(new Box(-h, g + 1, -h, h, g + 1, -h, Material.WALL));
        s.add(new Box(-h, g + 1, h, h, g + 1, h, Material.WALL));
        s.add(new Box(-h, g + 1, -h, -h, g + 1, h, Material.WALL));
        s.add(new Box(h, g + 1, -h, h, g + 1, h, Material.WALL));
        s.add(new Box(-PATH_HALF, g + 1, h, PATH_HALF, g + 1, h, Material.AIR));
        s.add(new Box(-PATH_HALF, g + 1, -h, PATH_HALF, g + 1, -h, Material.AIR));
        return new Area(Zone.HUB, -h, -h, h, h, s);
    }

    private Area path(int z0, int z1) {
        int lo = Math.min(z0, z1), hi = Math.max(z0, z1);
        List<Shape> s = base(-PATH_HALF, lo, PATH_HALF, hi);
        s.add(new Box(-PATH_HALF, groundY, lo, PATH_HALF, groundY, hi, Material.PATH));
        return new Area(Zone.HUB, -PATH_HALF, lo, PATH_HALF, hi, s);
    }

    private Area infantry() {
        int g = groundY;
        int x0 = infMinX(), x1 = infMaxX(), z0 = infMinZ(), z1 = infMaxZ();
        int lx0 = LANES_X0, lx1 = MOVING[MOVING.length - 1][1];
        List<Shape> s = base(x0, z0, x1, z1);
        // площадка и пол рубежа
        s.add(new Box(lx0, g, INF_PLAZA_Z0, lx1, g, INF_PARAPET_Z, Material.FLOOR));
        // бруствер по всему рубежу
        s.add(new Box(lx0, g + 1, INF_PARAPET_Z, lx1, g + 1, INF_PARAPET_Z, Material.PARAPET));
        // перегородки между дорожками: 3 блока до бруствера, 2 в высоту
        List<Lane> lanes = lanes();
        for (Lane l : lanes) {
            s.add(new Box(l.x0(), g + 1, INF_SHOOTER_Z - 2, l.x0(), g + 2, INF_PARAPET_Z, Material.DIVIDER));
        }
        s.add(new Box(lx1, g + 1, INF_SHOOTER_Z - 2, lx1, g + 2, INF_PARAPET_Z, Material.DIVIDER));
        // ось неподвижной дорожки — гравий до мишени
        for (Lane l : lanes) {
            if (l.moving()) continue;
            int x = (int) Math.floor(l.centerX());
            int tz = (int) Math.floor(targetZ(l.distance()));
            s.add(new Box(x, g, INF_PARAPET_Z + 1, x, g, tz - 1, Material.PATH));
        }
        // отметки дальности поперёк всех дорожек каждые 25 м
        for (int d = 25; d <= maxDistance(); d += 25) {
            s.add(new Box(lx0, g, INF_SHOOTER_Z + d, lx1, g, INF_SHOOTER_Z + d, Material.MARK));
        }
        // за мишенью — светлый щит, за ним вал: ловит пули и виден издалека
        for (Lane l : lanes) {
            int tz = (int) Math.floor(targetZ(l.distance()));
            int bx0 = l.moving() ? l.x0() : (int) Math.floor(l.centerX()) - 1;
            int bx1 = l.moving() ? l.x1() : (int) Math.floor(l.centerX()) + 1;
            int h = l.distance() >= 100 ? 4 : 3;
            s.add(new Box(bx0, g + 1, tz + 1, bx1, g + 3, tz + 1, Material.BOARD));
            s.add(new Box(l.x0(), g + 1, tz + 2, l.x1(), g + h + 1, tz + 3, Material.BERM));
        }
        return new Area(Zone.INFANTRY, x0, z0, x1, z1, s);
    }

    private Area tanks() {
        int g = groundY;
        int x0 = tankMinX(), x1 = tankMaxX(), z0 = tankMinZ(), z1 = tankMaxZ();
        List<Shape> s = base(x0, z0, x1, z1);
        // стоянка: пол и площадки машин
        int padHalf = PAD_SIZE / 2;
        int sx0 = PAD_X0 - padHalf - 4, sx1 = PAD_X0 + PAD_STEP * (PAD_COUNT - 1) + padHalf + 4;
        s.add(new Box(sx0, g, PAD_Z - padHalf - 3, sx1, g, z1 - 2, Material.FLOOR));
        for (Pad p : pads()) {
            int cx = (int) Math.floor(p.x()), cz = (int) Math.floor(p.z());
            s.add(new Box(cx - padHalf, g, cz - padHalf, cx + padHalf, g, cz + padHalf, Material.PAD));
        }
        // огневой рубеж и отметки дальности каждые 50 м
        s.add(new Box(tankFireMinX(), g, TANK_FIRE_Z, tankFireMaxX() - 5, g, TANK_FIRE_Z, Material.MARK));
        for (int d = 50; d <= maxHullDistance(); d += 50) {
            s.add(new Box(tankFireMinX(), g, TANK_FIRE_Z - d, tankFireMaxX() - 5, g, TANK_FIRE_Z - d, Material.PATH));
        }
        // вал за каждым корпусом
        for (int[] h : HULLS) {
            int hz = (int) Math.floor(hullZ(h[1]));
            s.add(new Box(h[0] - 6, g + 1, hz - 7, h[0] + 6, g + 5, hz - 5, Material.BERM));
        }
        // трасса: колея кольцом и столбы снаружи у каждых ворот
        s.add(new Ring(COURSE_CX, COURSE_CZ, COURSE_R - TRACK_HALF, COURSE_R + TRACK_HALF, g, Material.TRACK));
        RangeCourse c = course();
        for (int i = 0; i < c.gates().size() - 1; i++) {
            RangeCourse.Gate gate = c.gates().get(i);
            double dx = gate.x() - COURSE_CX, dz = gate.z() - COURSE_CZ;
            double len = Math.hypot(dx, dz);
            int px = (int) Math.floor(COURSE_CX + dx / len * (COURSE_R + TRACK_HALF + 2));
            int pz = (int) Math.floor(COURSE_CZ + dz / len * (COURSE_R + TRACK_HALF + 2));
            s.add(new Box(px, g + 1, pz, px, g + 3, pz, Material.POST));
        }
        return new Area(Zone.TANKS, x0, z0, x1, z1, s);
    }

    /** Нижний слой поля (подсыпка земли). */
    public int fieldMinY() {
        return groundY - GROUND_DEPTH + 1;
    }

    /** Верхний слой поля (расчищенный воздух). */
    public int fieldMaxY() {
        return groundY + CLEAR_HEIGHT;
    }

    /**
     * Из чего должен быть блок (последняя накрывшая фигура первой зоны, где лежит столбец); вне зон и по высоте вне поля
     * — null. Для починки: сервер сверяет мир с этим и возвращает сломанное.
     */
    public Material materialAt(int x, int y, int z) {
        if (y < fieldMinY() || y > fieldMaxY()) return null;
        for (Area a : areas()) {
            if (!a.contains(x, z)) continue;
            Material m = null;
            for (Shape s : a.shapes()) if (s.has(x, y, z)) m = s.material();
            return m;
        }
        return null;
    }

    /** Зона, где лежит столбец; вне зон — null. */
    public Zone zoneAt(int x, int z) {
        for (Area a : areas()) if (a.contains(x, z)) return a.zone();
        return null;
    }

    // ================================================================ подписи

    /** Подписи: табло хаба и указатели, дальности дорожек, табло рубежа и танкодрома, дальности корпусов. */
    public List<Label> labels() {
        List<Label> out = new ArrayList<>();
        int g = groundY;
        String k = "gui.pwpwarfare.lobby_range.";
        // хаб: табло в середине, указатели у проходов
        out.add(new Label(0.5, g + 3.6, 4.5, k + "hub_board", -1, 1.6F));
        out.add(new Label(0.5, g + 3.0, HUB_HALF - 0.5, k + "to_infantry", INF_SHOOTER_Z - HUB_HALF, 1.3F));
        out.add(new Label(0.5, g + 3.0, -HUB_HALF + 0.5, k + "to_tanks", -HUB_HALF - PAD_Z, 1.3F));
        // пехота: дальность над бруствером каждой дорожки и табло над площадкой
        for (Lane l : lanes()) {
            out.add(new Label(
                    l.centerX(),
                    g + 2.6,
                    INF_PARAPET_Z + 0.5,
                    l.moving() ? k + "lane_moving" : k + "lane",
                    l.distance(),
                    1.0F));
        }
        out.add(new Label(0.5, g + 3.6, INF_PLAZA_Z0 + 4.5, k + "board", -1, 1.6F));
        // танкодром: табло у стоянки, рубеж, дальность над каждым корпусом, старт трассы
        out.add(new Label(0.5, g + 3.6, PAD_Z + 12.5, k + "tank_board", -1, 1.6F));
        out.add(new Label(0.5, g + 2.2, TANK_FIRE_Z + 0.5, k + "tank_fire", -1, 1.2F));
        for (int[] h : HULLS) out.add(new Label(h[0] + 0.5, g + 7.0, hullZ(h[1]) - 6, k + "lane", h[1], 2.0F));
        RangeCourse.Gate start = course().gates().get(0);
        out.add(new Label(start.x(), g + 4.0, start.z(), k + "course_start", -1, 1.4F));
        return out;
    }

    // ================================================================ чанки

    /**
     * Чанки {x, z}, которые держать загруженными: поле пехоты и огневая часть танкодрома — иначе пули, снаряды и
     * мишени вдали от игроков не тикают. Хаб и трассу держат сами игроки рядом.
     */
    public static List<int[]> chunks() {
        List<int[]> out = new ArrayList<>();
        addChunks(out, infMinX(), infMinZ(), infMaxX(), infMaxZ());
        addChunks(out, tankFireMinX(), tankMinZ(), tankFireMaxX(), tankMaxZ());
        return out;
    }

    private static void addChunks(List<int[]> out, int x0, int z0, int x1, int z1) {
        for (int cx = Math.floorDiv(x0, 16); cx <= Math.floorDiv(x1, 16); cx++)
            for (int cz = Math.floorDiv(z0, 16); cz <= Math.floorDiv(z1, 16); cz++) out.add(new int[] {cx, cz});
    }

    /** Сколько чанков прорисовки нужно стрелку на рубеже, чтобы видеть самую дальнюю мишень (пехота и танкодром). */
    public static int viewDistanceNeeded() {
        int inf = Math.floorDiv(infMaxZ(), 16) - Math.floorDiv(INF_SHOOTER_Z, 16) + 1;
        int tank = Math.floorDiv(TANK_FIRE_Z, 16) - Math.floorDiv(tankMinZ(), 16) + 1;
        return Math.max(inf, tank);
    }
}
