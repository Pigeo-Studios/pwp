package com.pigeostudios.pwp.warfare.build;

/**
 * Огонь по постройкам PWP — рации ФОБа, стенам, колючке, станции техники (как в Squad: стрелковое оружие построек не
 * берёт, фугас и тяжёлый калибр — берут). Блоки построек взрывом не сносятся ({@link BlastRules}); вместо этого у
 * постройки копится износ (доля 0..1), на единице она рушится — как после подкопа врага.
 *
 * <p>Прямое попадание считается по калибру: «сколько попаданий держит целая постройка» — таблица {@link #hits}. У
 * снарядов техники Frontline Combat Pack свои маленькие числа урона (бронебойный 30 мм — 29, фугас 125 мм — 29
 * взрыва), поэтому урон из чисел снаряда не берём — только калибр. Осколки взрыва снаряда задевают соседние
 * постройки: доля прямого попадания × спад по радиусу. Взрывы без калибра (FPV, C4, миномёт, авиабомба) — по силе
 * взрыва, как у рации: {@link FobDamage#explosion} против {@link Target#blastHp}.
 */
public final class StructureFire {
    private StructureFire() {}

    /** Калибр попадания. */
    public enum Caliber {
        /** Винтовки, автоматы, единые пулемёты, картечь. */
        SMALL_ARMS,
        /** Крупнокалиберный пулемёт: 12,7 / 14,5 мм (КПВТ, ДШК, M2). */
        HEAVY_MG,
        /** Автопушка 20–40 мм, бронебойный. */
        AUTOCANNON_AP,
        /** Автопушка 20–40 мм, фугасный. */
        AUTOCANNON_HE,
        /** Автоматический гранатомёт 40 мм (АГС, Mk19). */
        GRENADE_40,
        /** Танковая или противотанковая пушка, бронебойный. */
        TANK_AP,
        /** Танковая пушка, фугасный. */
        TANK_HE,
        /** ПТУР, РПГ, неуправляемая ракета, 73-мм «Гром». */
        MISSILE
    }

    /** Постройка под огнём. {@code blastHp} — прочность против взрыва без калибра в единицах рации (1000). */
    public enum Target {
        FOB_RADIO(1000),
        /** Стена 1×1 и полублок. */
        WALL_SMALL(250),
        /** Стена 2×2. */
        WALL(500),
        /** Стена 3×3, амбразура, бункер. */
        WALL_LARGE(1000),
        WIRE(150),
        VEHICLE_STATION(700),
        /** Спавн-бункер ФОБа: мешки с крышей — крепче станции, крупнокалиберный точит его долго. */
        HAB(1000);

        public final int blastHp;

        Target(int blastHp) {
            this.blastHp = blastHp;
        }
    }

    /** Порог урона пули SBW, с которого она — крупный калибр (КПВТ 21,3, ДШК 15,7, M2 14,8; ПКТ 9,4). */
    public static final float HEAVY_BULLET_DAMAGE = 12F;

    /** Порог урона пули TaCZ, с которого она — крупный калибр (противоматериальные винтовки). */
    public static final float HEAVY_GUN_DAMAGE = 30F;

    /** Прямой урон снаряда, с которого он — ракета/ПТУР, а не снаряд автопушки (ПТУР FCP 174, «Гром» 174). */
    public static final float MISSILE_DAMAGE = 100F;

    /** Радиус взрыва танкового снаряда, с которого он фугасный (фугас 125 мм — 19,5; бронебойный — 0). */
    public static final float TANK_HE_RADIUS = 6F;

    /** Спад осколков: ближе этого — как прямое попадание. */
    public static final double FULL_SPLASH_DISTANCE = 1.0;

    // Попаданий до разрушения целой постройки; 0 — этот калибр её не берёт.
    // Колонки — Caliber по порядку: SA, HMG, AC_AP, AC_HE, GR40, TANK_AP, TANK_HE, MISSILE.
    private static final int[][] HITS = {
        /* FOB_RADIO       */ {0, 120, 30, 15, 20, 4, 2, 3},
        /* WALL_SMALL      */ {0, 25, 6, 3, 4, 1, 1, 1},
        /* WALL            */ {0, 40, 10, 5, 6, 2, 1, 2},
        /* WALL_LARGE      */ {0, 80, 20, 10, 12, 3, 2, 3},
        /* WIRE            */ {0, 0, 0, 2, 2, 0, 1, 1},
        /* VEHICLE_STATION */ {0, 40, 10, 6, 8, 2, 1, 2},
        /* HAB             */ {0, 50, 20, 12, 15, 4, 2, 3},
    };

    /** Сколько прямых попаданий держит целая постройка; 0 — калибр её не берёт. */
    public static int hits(Target target, Caliber caliber) {
        return HITS[target.ordinal()][caliber.ordinal()];
    }

    /** Износ (доля прочности) от одного прямого попадания. */
    public static float directHit(Target target, Caliber caliber) {
        int n = hits(target, caliber);
        return n <= 0 ? 0F : 1F / n;
    }

    /**
     * Износ соседней постройки от взрыва снаряда калибра {@code caliber}: доля прямого попадания со спадом к краю
     * радиуса, за преградой — {@link FobDamage#COVER_FACTOR}.
     */
    public static float splash(Target target, Caliber caliber, double radius, double distance, boolean covered) {
        if (radius <= 0 || distance >= radius) return 0F;
        double falloff = distance <= FULL_SPLASH_DISTANCE
                ? 1.0
                : (radius - distance) / Math.max(1e-6, radius - FULL_SPLASH_DISTANCE);
        return (float) (directHit(target, caliber) * falloff * (covered ? FobDamage.COVER_FACTOR : 1F));
    }

    /** Износ от взрыва без калибра (FPV, C4, миномёт, бомба): сила как у рации ÷ прочность постройки. */
    public static float blast(Target target, float damage, double radius, double distance, boolean covered) {
        return FobDamage.explosion(damage, radius, distance, covered) / target.blastHp;
    }

    /** Пуля SBW (пулемёт техники и установок) по урону. */
    public static Caliber sbwBullet(float damage) {
        return damage >= HEAVY_BULLET_DAMAGE ? Caliber.HEAVY_MG : Caliber.SMALL_ARMS;
    }

    /** Пуля TaCZ (ручное оружие) по урону. */
    public static Caliber gunBullet(float damage) {
        return damage >= HEAVY_GUN_DAMAGE ? Caliber.HEAVY_MG : Caliber.SMALL_ARMS;
    }

    /** Снаряд автопушки (SBW {@code small_cannon_shell}): фугас — если взрывается. */
    public static Caliber autocannon(float damage, float explosionDamage) {
        if (damage >= MISSILE_DAMAGE) return Caliber.MISSILE;
        return explosionDamage > 0 ? Caliber.AUTOCANNON_HE : Caliber.AUTOCANNON_AP;
    }

    /** Снаряд танковой пушки (SBW {@code cannon_shell}): фугас — по радиусу взрыва. */
    public static Caliber tankShell(float explosionRadius) {
        return explosionRadius >= TANK_HE_RADIUS ? Caliber.TANK_HE : Caliber.TANK_AP;
    }

    /** Незнакомый снаряд SBW/FCP/vvp: по числам. */
    public static Caliber unknownShell(float damage, float explosionDamage) {
        if (damage >= MISSILE_DAMAGE) return Caliber.MISSILE;
        return autocannon(damage, explosionDamage);
    }

    /** Тип стены по её прогрессу стройки (300 — 1×1, 600 — 2×2, 1200 — большая). */
    public static Target wallBySize(int maxProgress) {
        if (maxProgress >= 1200) return Target.WALL_LARGE;
        if (maxProgress >= 600) return Target.WALL;
        return Target.WALL_SMALL;
    }

    /** Шаг износа в единицах прогресса разбора постройки (не меньше 1, если износ есть). */
    public static int dismantleStep(float wear, int maxProgress) {
        if (wear <= 0 || maxProgress <= 0) return 0;
        return Math.max(1, (int) Math.ceil(wear * maxProgress));
    }
}
