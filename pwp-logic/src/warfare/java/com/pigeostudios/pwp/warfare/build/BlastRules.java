package com.pigeostudios.pwp.warfare.build;

import com.pigeostudios.pwp.warfare.build.StructureFire.Caliber;

/**
 * Что взрывы и снаряды делают с блоками (решения владельца 07.12: постройки PWP неразрушимы; мир ломается
 * реалистично — блок под огнём автопушки копит трещины и вылетает с нескольких попаданий, по прочности материала, а не
 * с каждого выстрела). Одно правило на все пути сноса: взрыв SBW, ванильный и TaCZ, воронки Explosion Overhaul, прямой
 * удар снаряда.
 *
 * <p>Взрыв бьёт блоки только в своей «пробоине» ({@link #breachRadius}: по калибру снаряда, у взрыва без калибра —
 * по радиусу), а не во всём радиусе урона. Каждый блок в пробоине получает урон {@link #blockDamage} (сила взрыва
 * {@link #power} со спадом к краю) и копит его; вылетает, когда накопленное дошло до его прочности
 * {@link #toughness} — от твёрдости блока, с разбросом и редким «слабым местом». Фугас автопушки (сила 1) снимает
 * стекло сразу, песок и землю — с 1–2, камень — с 3–5, кирпич, бетон и дерево — обычно с 4–7, изредка с первого;
 * танковый фугас (сила 8) выбивает дыру около 3×3 за выстрел.
 */
public final class BlastRules {
    /** Вид блока для взрыва. */
    public enum Kind {
        /** Постройка PWP (ФОБ, стены, колючка, станции, установки): взрыв её не сносит, прочность — своя. */
        STRUCTURE,
        /** Постройка, которую взрыв сносит всегда (ралли). */
        FRAGILE_STRUCTURE,
        /** Камень, дерево, терракота, лёд, тег `pwpblast:hard_blast`. */
        HARD,
        /** Земля, песок, гравий, снег. */
        SOFT,
        /** Всё прочее: бетон, кирпич, стекло, шерсть… */
        OTHER
    }

    /** Пробоина взрыва без калибра — доля его радиуса, в пределах {@link #MIN_BREACH}..{@link #MAX_BREACH}. */
    public static final double BREACH_PER_RADIUS = 0.3;

    public static final double MIN_BREACH = 0.75;
    public static final double MAX_BREACH = 5.0;

    /** Сила взрыва без калибра на блок радиуса, в пределах 1..{@link #MAX_POWER}. */
    public static final double POWER_PER_RADIUS = 1.0;

    public static final double MAX_POWER = 12.0;

    /** Ближе этого к центру взрыва (до центра блока) — полная сила: блок, в который попал снаряд. */
    public static final double FULL_POWER_DISTANCE = 0.9;

    /** Прочность блока = твёрдость Minecraft × это (стекло 0,3 → 0,75; песок 0,5 → 1,25; кирпич 2 → 5). */
    public static final double TOUGHNESS_PER_HARDNESS = 2.5;

    public static final double MIN_TOUGHNESS = 0.5;
    public static final double MAX_TOUGHNESS = 12.0;

    /** Разброс прочности одного блока: ±30 %. */
    public static final double TOUGHNESS_SPREAD = 0.3;

    /** Доля блоков со «слабым местом»: вылетают с первого фугаса автопушки. */
    public static final double WEAK_SPOT_CHANCE = 0.05;

    /** Прочность блока со слабым местом. */
    public static final double WEAK_SPOT_TOUGHNESS = 1.0;

    private BlastRules() {}

    /**
     * Радиус пробоины в блоках (от центра взрыва до центра блока): фугас автопушки и АГС — только блок, в который
     * попал; танковый фугас — около 3×3; ПТУР/РПГ — 2×2…3×3; бомба — воронка до 5 блоков.
     *
     * @param caliber калибр снаряда или null (взрыв без калибра)
     * @param explosionRadius радиус взрыва (урона) — для взрыва без калибра
     */
    public static double breachRadius(Caliber caliber, double explosionRadius) {
        if (caliber != null) {
            return switch (caliber) {
                case SMALL_ARMS, HEAVY_MG, AUTOCANNON_AP -> 0.0;
                case AUTOCANNON_HE, GRENADE_40 -> 1.0;
                case TANK_AP -> 0.75;
                case TANK_HE -> 2.5;
                case MISSILE -> 2.0;
            };
        }
        if (explosionRadius <= 0) return 0.0;
        return clamp(explosionRadius * BREACH_PER_RADIUS, MIN_BREACH, MAX_BREACH);
    }

    /** Сила взрыва по блокам (единица — фугас автопушки). */
    public static double power(Caliber caliber, double explosionRadius) {
        if (caliber != null) {
            return switch (caliber) {
                case SMALL_ARMS, HEAVY_MG, AUTOCANNON_AP -> 0.0;
                case AUTOCANNON_HE, GRENADE_40 -> 1.0;
                case TANK_AP -> 1.5;
                case TANK_HE -> 8.0;
                case MISSILE -> 6.0;
            };
        }
        if (explosionRadius <= 0) return 0.0;
        return clamp(explosionRadius * POWER_PER_RADIUS, 1.0, MAX_POWER);
    }

    /**
     * Износ блоку от прямого попадания без взрыва (в долях фугаса автопушки): крупнокалиберный пулемёт и бронебойный
     * автопушки точат блок, в который попали. Очередь КПВТ прошивает доски (с 6–12), кирпич держит дольше; бронебойный
     * ломает стену хуже фугаса (кирпич с 6–11 против 4–7) — по стенам выгоднее фугас. Остальное бьёт взрывом
     * ({@link #power}), стрелковое блоки не трогает.
     */
    public static double directWear(Caliber caliber) {
        if (caliber == null) return 0.0;
        return switch (caliber) {
            case HEAVY_MG -> 0.35;
            case AUTOCANNON_AP -> 0.6;
            default -> 0.0;
        };
    }

    /** Урон блоку на расстоянии {@code distance} (до центра блока): полный у точки попадания, к краю пробоины — 0. */
    public static double blockDamage(double power, double distance, double breach) {
        if (power <= 0 || breach <= 0 || distance >= breach) return 0.0;
        if (distance <= FULL_POWER_DISTANCE) return power;
        return power * (breach - distance) / Math.max(1e-6, breach - FULL_POWER_DISTANCE);
    }

    /**
     * Прочность блока (сколько урона копит до вылета).
     *
     * @param hardness твёрдость блока Minecraft ({@code destroySpeed}; меньше 0 — неразрушимый, как бедрок)
     * @param roll случайное число из [0, 1), одно на блок — пока у него копится износ
     */
    /**
     * Дерево (доски, брёвна, деревянные блоки модов) держит фугас хуже кирпича: в Minecraft у досок твёрдость как у
     * кирпича (2), а для взрыва это не так — доля {@value #WOOD_HARDNESS_FACTOR}: доски от автопушки — с 3–4.
     */
    public static final float WOOD_HARDNESS_FACTOR = 0.6F;

    /** Твёрдость для износа: твёрдость Minecraft, у дерева — ослабленная. */
    public static float blastHardness(float hardness, boolean wood) {
        return wood && hardness > 0 ? hardness * WOOD_HARDNESS_FACTOR : hardness;
    }

    public static double toughness(float hardness, double roll) {
        if (hardness < 0) return Double.POSITIVE_INFINITY;
        double base = clamp(hardness * TOUGHNESS_PER_HARDNESS, MIN_TOUGHNESS, MAX_TOUGHNESS);
        if (roll < WEAK_SPOT_CHANCE) return Math.min(base, WEAK_SPOT_TOUGHNESS);
        double r = (roll - WEAK_SPOT_CHANCE) / (1.0 - WEAK_SPOT_CHANCE);
        return base * (1.0 - TOUGHNESS_SPREAD + 2.0 * TOUGHNESS_SPREAD * r);
    }

    /** Стадия трещин 0..9 для {@code destroyBlockProgress}. */
    public static int crackStage(double wear, double toughness) {
        if (wear <= 0 || !(toughness > 0) || Double.isInfinite(toughness)) return 0;
        return (int) Math.max(0, Math.min(9, Math.floor(wear / toughness * 10.0)));
    }

    /**
     * Воронка Explosion Overhaul (свой обход блоков, центра взрыва не знает): копает только грунт, в домах и камне
     * воронок нет — там работает износ блоков.
     */
    public static boolean craterBreaks(Kind kind, boolean groundCraters) {
        if (kind == Kind.FRAGILE_STRUCTURE) return true;
        return groundCraters && kind == Kind.SOFT;
    }

    /** Выбивает ли прямое попадание снаряда блок (без взрыва). Постройки — никогда. */
    public static boolean directHitBreaks(Kind kind, boolean directHitsBreakBlocks) {
        if (kind == Kind.STRUCTURE) return false;
        return directHitsBreakBlocks;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
