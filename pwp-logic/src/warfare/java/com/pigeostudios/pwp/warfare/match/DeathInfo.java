package com.pigeostudios.pwp.warfare.match;

/**
 * «Чем убит» на экране нока/смерти/деплоя (этап 10 беты): причина, оружие или техника, расстояние и сторона света
 * до стрелявшего. Решает сервер (данные урона есть только у него), клиент показывает и пересчитывает стрелку по
 * своему взгляду.
 *
 * <p>Видимость (как {@code MapPlayerInfo.anonymous}): врага — только обезличенно (без ника; расстояние и сторона
 * — как метка «враг здесь»). Ник — только своего при тимкилле, при любой причине (как в Squad). Удар командира —
 * без расстояния: командир не стоит там, откуда прилетело.
 */
public final class DeathInfo {
    private DeathInfo() {}

    /** Причина. Порядок — номер в пакете (только в конец). */
    public enum Cause {
        /** Стрелок с оружием (огнестрел, нож, граната с владельцем). */
        WEAPON,
        /** Техника: огонь из машины или наезд. */
        VEHICLE,
        /** Артналёт/авиаудар командира. */
        STRIKE,
        /** Взрыв без стрелка (мина, обломки, бочка). */
        EXPLOSION,
        /** Падение. */
        FALL,
        /** Свой взрыв / сам себя. */
        SELF,
        /** Прочее (утонул, огонь, неизвестно). */
        OTHER,
        /** Зона мейна противника (10 с внутри — смерть, {@code MainZoneGuard}). */
        ENEMY_MAIN;

        public static Cause of(int ordinal) {
            Cause[] all = values();
            return ordinal >= 0 && ordinal < all.length ? all[ordinal] : OTHER;
        }
    }

    /**
     * Причина по признакам урона.
     *
     * @param fall урон от падения
     * @param explosion урон взрывом
     * @param strike снаряд удара командира
     * @param hasAttacker есть игрок-виновник (владелец снаряда/машины)
     * @param self виновник — сама жертва
     * @param vehicle стрелял из техники или задавил машиной
     */
    public static Cause classify(
            boolean fall, boolean explosion, boolean strike, boolean hasAttacker, boolean self, boolean vehicle) {
        return classify(false, fall, explosion, strike, hasAttacker, self, vehicle);
    }

    /**
     * То же с зоной мейна противника: её убийство ({@code MainZoneGuard}) — без стрелка и с уроном «убит», раньше
     * экран смерти показывал «Ранение» (финальная проверка 30.11).
     *
     * @param enemyMain убит зоной мейна противника
     */
    public static Cause classify(
            boolean enemyMain,
            boolean fall,
            boolean explosion,
            boolean strike,
            boolean hasAttacker,
            boolean self,
            boolean vehicle) {
        if (enemyMain) return Cause.ENEMY_MAIN;
        if (strike) return Cause.STRIKE;
        if (hasAttacker && self) return Cause.SELF;
        if (hasAttacker && vehicle) return Cause.VEHICLE;
        if (hasAttacker) return Cause.WEAPON;
        if (fall) return Cause.FALL;
        if (explosion) return Cause.EXPLOSION;
        return Cause.OTHER;
    }

    /**
     * Показать ник виновника: только свой (тимкилл), как в Squad — при любой причине, где виноват союзник (оружие,
     * техника, его мина, удар командира-союзника). Не сам себя и не зона мейна (виновника нет).
     */
    public static boolean revealName(Cause cause, boolean sameTeam) {
        return sameTeam && cause != Cause.SELF && cause != Cause.ENEMY_MAIN;
    }

    /** Показать расстояние и сторону: есть стрелок, стоящий там, откуда прилетело. */
    public static boolean showBearing(Cause cause) {
        return cause == Cause.WEAPON || cause == Cause.VEHICLE;
    }

    /** Показать, из чего (предмет в руке стрелка или машина). */
    public static boolean showWeapon(Cause cause) {
        return cause == Cause.WEAPON || cause == Cause.VEHICLE;
    }

    /**
     * Азимут от жертвы на стрелка в градусах 0..359 по часовой от севера. В Minecraft север — {@code -Z}, восток —
     * {@code +X}.
     */
    public static int bearing(double dx, double dz) {
        if (dx == 0 && dz == 0) return 0;
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        int b = (int) Math.round(deg);
        return ((b % 360) + 360) % 360;
    }

    /** Сторона света 0..7: С, СВ, В, ЮВ, Ю, ЮЗ, З, СЗ. */
    public static int compass8(int bearing) {
        int b = ((bearing % 360) + 360) % 360;
        return (int) (((b + 22.5) / 45.0)) % 8;
    }

    /**
     * Направление на стрелка относительно взгляда в градусах −180..180 (0 — прямо, 90 — справа). {@code yaw} —
     * поворот игрока Minecraft (0 — юг, 90 — запад, 180 — север).
     */
    public static int relative(int bearing, float yaw) {
        double facing = yaw + 180.0; // азимут взгляда от севера по часовой
        double d = bearing - facing;
        d = ((d % 360) + 540) % 360 - 180;
        return (int) Math.round(d);
    }

    /** Стрелка 0..7 по относительному направлению: 0 — вперёд, 2 — вправо, 4 — назад, 6 — влево. */
    public static int arrow8(int relative) {
        return compass8(relative);
    }

    /** Расстояние в метрах (блоках), целое, не меньше 1. */
    public static int meters(double distance) {
        if (!(distance > 0) || Double.isInfinite(distance)) return 1;
        return (int) Math.max(1, Math.round(Math.min(distance, 100_000)));
    }
}
