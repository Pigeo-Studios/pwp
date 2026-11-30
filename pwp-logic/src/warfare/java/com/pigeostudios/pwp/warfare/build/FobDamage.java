package com.pigeostudios.pwp.warfare.build;

/**
 * Прочность радио ФОБа под огнём (кроме подкопа лопатой): взрывы бьют больно, пулями — долго. При 1000 HP это около
 * четырёх FPV с зарядом ПГ, один C4 или ~500 автоматных пуль.
 */
public final class FobDamage {
    /** Урон взрыва по радио = урон взрыва × это. */
    public static final float EXPLOSION_MULTIPLIER = 4F;
    /** Урон пули/снаряда прямым попаданием × это. */
    public static final float BULLET_MULTIPLIER = 0.25F;
    /** Взрыв за преградой (мешки, стена, склон). */
    public static final float COVER_FACTOR = 0.35F;
    /** Ближе этого к блоку взрыв бьёт в полную силу. */
    public static final double FULL_DAMAGE_DISTANCE = 1.0;
    /** За столько тиков один игрок с лопатой чинит радио с нуля. */
    public static final int REPAIR_TICKS = 1200;
    /** Урон взрыва, у которого известен только радиус (ваниль, TaCZ). */
    private static final float DAMAGE_PER_RADIUS = 20F;
    /** Прочность клиентам шлётся шагами, а не на каждую пулю. */
    private static final int SYNC_STEP_PERCENT = 5;

    private FobDamage() {}

    public static float damageByRadius(float radius) {
        return Math.max(0F, radius) * DAMAGE_PER_RADIUS;
    }

    /** Расстояние от точки до блока (0 — внутри блока). */
    public static double distanceToBlock(double x, double y, double z, int bx, int by, int bz) {
        double dx = Math.max(0, Math.abs(x - bx - 0.5) - 0.5);
        double dy = Math.max(0, Math.abs(y - by - 0.5) - 0.5);
        double dz = Math.max(0, Math.abs(z - bz - 0.5) - 0.5);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static float explosion(float damage, double radius, double distance, boolean covered) {
        if (damage <= 0 || distance >= radius) return 0F;
        double falloff = distance <= FULL_DAMAGE_DISTANCE ? 1.0 : (radius - distance) / (radius - FULL_DAMAGE_DISTANCE);
        return (float) (damage * EXPLOSION_MULTIPLIER * falloff * (covered ? COVER_FACTOR : 1F));
    }

    public static float bullet(float damage) {
        return Math.max(0F, damage) * BULLET_MULTIPLIER;
    }

    /** Остаток прочности в процентах: 100 только у целого, 0 только у уничтоженного. */
    public static int percent(float taken, int max) {
        if (taken <= 0) return 100;
        if (taken >= max) return 0;
        return Math.max(1, Math.min(99, (int) ((max - taken) * 100 / max)));
    }

    public static boolean needsSync(float before, float after, int max) {
        int a = percent(before, max);
        int b = percent(after, max);
        return a != b && (a == 100 || b == 100 || (a - 1) / SYNC_STEP_PERCENT != (b - 1) / SYNC_STEP_PERCENT);
    }

    /** Урон после тика починки лопатой. */
    public static float repair(float taken, int amount, int max) {
        return Math.max(0F, taken - amount * (float) max / REPAIR_TICKS);
    }
}
