package com.pigeostudios.pwp.warfare.map;

import com.pigeostudios.pwp.warfare.match.SupportRequests;
import java.util.Set;

/**
 * Единое правило меток карты (как в Squad) — одно место на всё: кто ставит, какого цвета метка, кто её видит, кто
 * снимает, сколько она живёт и как гаснет. Сервер (метки, пути, приказы, запрос арты) и клиент (карта, компас, метки в
 * мире) спрашивают только его.
 *
 * <ul>
 *   <li><b>Ставят</b> лидер отряда и командиры звеньев (командир — лидер своего отряда-штаба).
 *   <li><b>Цвет = сторона</b>: враг — красная, командир — жёлтая (всё, что он ставит со своей вкладки меню), остальное
 *       от лидеров — зелёная. Сторону решает сервер, а не пакет клиента.
 *   <li><b>Видят</b>: метки карты, пути и запрос арты — вся команда; приказы и пинги отряда/звена — отряд
 *       ({@link com.pigeostudios.pwp.warfare.hud.WorldMarks#seesFireteamMark}).
 *   <li><b>Снимают</b>: автор или командир команды — метку и путь одинаково (ПКМ по ней → корзина).
 *   <li><b>Гаснут</b> все: полная яркость {@link #HOLD} жизни, дальше плавно до нуля, на нуле сервер снимает.
 * </ul>
 */
public final class MapMarks {
    private MapMarks() {}

    /** Сторона (цвет) метки; {@code wire} — строка видимости в пакетах и сохранении (прежняя). */
    public enum Side {
        /** Метки и пути лидеров отряда/звена — зелёные. */
        SQUAD("squad", "_g"),
        /** Метки и пути командира — жёлтые, видны всей команде. */
        COMMAND("team", "_y"),
        /** Замеченный враг — красный. */
        ENEMY("enemy", "_r");

        public final String wire;
        /** Суффикс файла значка карты ({@code textures/gui/map_icons/<id><suffix>.png}). */
        public final String suffix;

        Side(String wire, String suffix) {
            this.wire = wire;
            this.suffix = suffix;
        }

        /** По строке из пакета/сохранения; неизвестное — зелёная (своя). */
        public static Side of(String wire) {
            if ("enemy".equals(wire)) return ENEMY;
            if ("team".equals(wire) || PATH_TO_SQUAD.equals(wire)) return COMMAND;
            return SQUAD;
        }
    }

    /** Вид метки — свой срок жизни (тики мира). */
    public enum Kind {
        /** Метка карты (ПКМ по карте, «враг здесь» из радиалки). */
        MARK(6_000L),
        /** Путь (стрелка маршрута). */
        PATH(12_000L),
        /** Приказ отряда/звена (двигаться/атаковать/оборонять/строить). */
        ORDER(6_000L),
        /** Запрос поддержки лидера — арта, UAV, сброс, CAS (живёт, пока командир не ответит, {@link SupportRequests}). */
        ART_REQUEST(SupportRequests.LIFE_TICKS),
        /** Пинг лидера «смотри сюда» (короткий, отряд/звено). */
        PING(400L);

        public final long life;

        Kind(long life) {
            this.life = life;
        }
    }

    /** Путь командира конкретному отряду (с номером отряда у начала) — тип пути на проводе. */
    public static final String PATH_TO_SQUAD = "cmd_squads";

    /** Доля жизни с полной яркостью; дальше — плавное угасание. */
    public static final float HOLD = 0.6F;

    /** Длина пути на карте, блоков (короче — случайный клик, длиннее — через всю карту). */
    public static final double PATH_MIN_LENGTH = 50, PATH_MAX_LENGTH = 1500;

    /** Точек в одном пути не больше (защита от битого пакета). */
    public static final int PATH_MAX_POINTS = 256;

    /**
     * Живых меток и путей одного автора не больше: каждая уходит всей команде, а лидер с макросом заливал карту и сеть
     * (проверка безопасности 13.12). Новая сверх предела снимает самую старую того же автора.
     */
    public static final int MAX_MARKS_PER_PLAYER = 12, MAX_PATHS_PER_PLAYER = 8;

    /** Сколько самых старых записей автора снять перед новой: {@code own} — его живых сейчас. */
    public static int overflow(int own, int max) {
        return Math.max(0, own + 1 - max);
    }

    /** Ставить метки, пути и приказы может только лидер отряда или звена (командир — лидер отряда-штаба). */
    public static boolean canPlace(boolean squadLeader, boolean fireteamLeader) {
        return squadLeader || fireteamLeader;
    }

    /**
     * «Наблюдать» (как в Squad 10.6): пинг «смотри сюда» может поставить любой боец отряда, не только лидер —
     * в общий пинг отряда, с перерывом {@link #OBSERVE_COOLDOWN} и не поверх ещё живого пинга командира отряда.
     */
    public static final long OBSERVE_COOLDOWN = 200L;

    /** Тиков до следующего «Наблюдать» бойца (0 — можно); {@code lastPlaced < 0} — ещё не ставил. */
    public static long observeWait(long now, long lastPlaced) {
        if (lastPlaced < 0 || now < lastPlaced) return 0;
        return Math.max(0, OBSERVE_COOLDOWN - (now - lastPlaced));
    }

    /** Пинг бойца не затирает живой пинг командира отряда (свой прежний — затирает). */
    public static boolean observeReplaces(boolean currentAlive, boolean currentByMember) {
        return !currentAlive || currentByMember;
    }

    /** Снять метку или путь может автор или командир своей команды. */
    public static boolean canRemove(boolean author, boolean commander) {
        return author || commander;
    }

    /** Видит ли метку этого вида вся команда (иначе — только свой отряд/звено). */
    public static boolean teamWide(Kind k) {
        return k != Kind.ORDER && k != Kind.PING;
    }

    /**
     * Сторона метки по категории группы меню (её присылает клиент; сторону решает сервер): {@code enemy} — враг,
     * вкладка командира ({@code cmd_top}) у командира — жёлтая, всё остальное — зелёная. Не командир жёлтую не
     * поставит, даже прислав её в пакете.
     */
    public static Side side(String category, boolean commander) {
        if ("enemy".equals(category)) return Side.ENEMY;
        if (commander && ("cmd_top".equals(category) || PATH_TO_SQUAD.equals(category))) return Side.COMMAND;
        return Side.SQUAD;
    }

    /**
     * Тип пути, который сервер примет от игрока: {@code squad} (зелёный), {@code enemy} (красный), {@code team}
     * (жёлтый, командир) и {@link #PATH_TO_SQUAD} (командир → отряд). Жёлтые — только командиру (иначе — зелёный);
     * неизвестный тип — null (отказ).
     */
    public static String pathType(String requested, boolean commander) {
        if ("enemy".equals(requested) || "squad".equals(requested)) return requested;
        if ("team".equals(requested) || PATH_TO_SQUAD.equals(requested)) return commander ? requested : "squad";
        return null;
    }

    /** Новый путь заменяет старый того же автора, типа и отряда (новый приказ — старая линия не висит рядом). */
    public static boolean replaces(
            String owner, String type, int squad, String oldOwner, String oldType, int oldSquad) {
        return owner != null
                && !owner.isEmpty()
                && owner.equals(oldOwner)
                && type != null
                && type.equals(oldType)
                && squad == oldSquad;
    }

    /** Подходит ли длина пути (блоков). */
    public static boolean pathLengthOk(double length) {
        return length >= PATH_MIN_LENGTH && length <= PATH_MAX_LENGTH;
    }

    /**
     * Яркость метки через {@code elapsed} тиков после создания: 1 — первые {@link #HOLD} жизни, дальше плавно (ease-out)
     * до 0 к концу; отрицательное (часы разошлись) — 1.
     */
    public static float alpha(Kind k, long elapsed) {
        if (elapsed <= 0) return 1F;
        if (elapsed >= k.life) return 0F;
        float t = elapsed / (float) k.life;
        if (t < HOLD) return 1F;
        float f = (t - HOLD) / (1F - HOLD);
        return Math.max(0F, 1F - f * f);
    }

    /** Яркость по моменту окончания (у приказов и запроса арты хранится конец, а не начало). */
    public static float alphaUntil(Kind k, long expiryTick, long now) {
        return alpha(k, now - (expiryTick - k.life));
    }

    /** Истекла ли метка; без времени создания ({@code createdAt <= 0}) — не истекает по часам. */
    public static boolean expired(Kind k, long createdAt, long now) {
        return createdAt > 0 && now - createdAt >= k.life;
    }

    /** Метка, у которой хранится конец жизни: истекла ли. */
    public static boolean expiredUntil(long expiryTick, long now) {
        return now >= expiryTick;
    }

    /** Сколько тиков жизни осталось (для пакета: клиент восстанавливает возраст по своим часам). */
    public static long remaining(Kind k, long createdAt, long now) {
        return Math.max(0L, k.life - Math.max(0L, now - createdAt));
    }

    /**
     * Расстояние от точки до ломаной пути (экранные пиксели) — попадание ПКМ по пути, чтобы его удалить, как метку.
     * Меньше двух точек — бесконечность.
     */
    public static double distanceToPath(double x, double y, double[] xs, double[] ys) {
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i + 1 < Math.min(xs.length, ys.length); i++) {
            double ax = xs[i], ay = ys[i], bx = xs[i + 1], by = ys[i + 1];
            double dx = bx - ax, dy = by - ay;
            double len2 = dx * dx + dy * dy;
            double t = len2 <= 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len2));
            best = Math.min(best, Math.hypot(x - (ax + t * dx), y - (ay + t * dy)));
        }
        return best;
    }

    /**
     * Значки меток врага (как в Squad: лидер и командир помечают, что видят): пехота, пулемёт, снайпер, ПТ-расчёт
     * (лёгкий/тяжёлый гранатомёт), лёгкая техника, бронетехника (БТР, БМП, танк, МТ-ЛБ, ЗСУ), авиация (дрон, вертолёты),
     * постройки (ФОБ, станковые пулемёт и ПТРК, миномёт, мины) и стрелка направления.
     */
    public static final Set<String> ENEMY_ICONS = Set.of(
            "infantry",
            "mg",
            "marksman",
            "lat",
            "hat",
            "light_veh",
            "apc",
            "ifv",
            "tank",
            "tracked_ifv",
            "aaa",
            "drone",
            "transport_helo",
            "attack_helo",
            "fob",
            "hmg",
            "atgm",
            "mortar",
            "mine",
            "arrow");

    /**
     * Значки своих меток: точка движения, планируемый ФОБ, огневая задача миномёту, позиции миномёта и станковых,
     * снабжение, ремонт, захват, логистика и транспорт (командир), стрелка.
     */
    public static final Set<String> OWN_ICONS = Set.of(
            "player_self",
            "fob",
            "fire_mission",
            "mortar",
            "hmg",
            "atgm",
            "ammo",
            "repair",
            "pickup",
            "logistic",
            "transport",
            "arrow");

    /** Можно ли поставить метку с этим значком этой стороны (иное — битый пакет, сервер молча отбрасывает). */
    public static boolean iconAllowed(Side side, String icon) {
        if (icon == null) return false;
        return side == Side.ENEMY ? ENEMY_ICONS.contains(icon) : OWN_ICONS.contains(icon);
    }

    /** Радиус попадания ПКМ по метке или пути, пиксели экрана. */
    public static final int HIT_RADIUS = 8;
}
