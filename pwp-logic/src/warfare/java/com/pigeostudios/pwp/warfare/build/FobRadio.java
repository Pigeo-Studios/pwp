package com.pigeostudios.pwp.warfare.build;

/**
 * Рация ФОБа как в Squad (патч v15, вики «HAB»/«Spawn Bunker», v4.4 — горение 75 с):
 *
 * <ul>
 *   <li>Износ рации — подкоп/разбор лопатой и урон от огня вместе (0 — целая, 1 — на нуле).
 *   <li>Прочность ниже 75 % (износ больше четверти) — спавн на ФОБе выключен; остальное (пополнение, станции,
 *       установки) работает, пока рация жива. Починили лопатой — спавн вернулся.
 *   <li>Враг довёл рацию до нуля (подкопом или огнём) — рация горит {@link #BLEED_SECONDS} с: спавна нет, враг её
 *       больше не копает, свои могут отстроить лопатой (износ до {@link #BLEED_SAVED_WEAR}) или сами снести её без
 *       потери тикетов. Не успели — рация уничтожена, команда теряет тикеты.
 *   <li>Свои разобрали рацию целиком — сразу и без тикетов.
 *   <li>Рации нет — вместе с ней сносятся её постройки в радиусе стройки: станции техники и установки.
 * </ul>
 */
public final class FobRadio {
    private FobRadio() {}

    /** Сколько горит рация, доведённая врагом до нуля (Squad v4.4). */
    public static final int BLEED_SECONDS = 75;

    public static final long BLEED_TICKS = BLEED_SECONDS * 20L;

    /** Износ, выше которого спавн выключен: прочность ниже 75 % (Squad v15). */
    public static final float SPAWN_OFF_WEAR = 0.25F;

    /** Горящая рация спасена, когда её отстроили на четверть: износ не больше этого. */
    public static final float BLEED_SAVED_WEAR = 0.75F;

    /** Тиков ЛКМ лопатой своим, чтобы снести горящую рацию (без потери тикетов). */
    public static final int BLEED_DIG_TICKS = 100;

    /** Износ 0..1: доля разбора лопатой + доля потерянной прочности (в процентах, как её видит клиент). */
    public static float wear(int dismantle, int maxDismantle, int healthPercent) {
        float dig = maxDismantle <= 0 ? 0F : Math.max(0, dismantle) / (float) maxDismantle;
        float fire = (100 - Math.max(0, Math.min(100, healthPercent))) / 100F;
        return Math.max(0F, Math.min(1F, dig + fire));
    }

    /** Можно ли спавниться на ФОБе по состоянию рации (враги рядом — отдельная проверка). */
    public static boolean spawnAllowed(boolean constructed, boolean burning, float wear) {
        return constructed && !burning && wear <= SPAWN_OFF_WEAR;
    }

    /** Рация на нуле. */
    public static boolean atZero(float wear) {
        return wear >= 1F;
    }

    /** Горящую рацию отстроили. */
    public static boolean saved(float wear) {
        return wear <= BLEED_SAVED_WEAR;
    }

    /** Когда догорит рация, загоревшаяся в тик {@code now}. */
    public static long bleedUntil(long now) {
        return now + BLEED_TICKS;
    }

    /** Секунд до конца горения (вверх, не меньше 0). */
    public static int secondsLeft(long now, long until) {
        if (until <= now) return 0;
        return (int) ((until - now + 19) / 20);
    }

    /** Может ли враг копать рацию: горящую — нет (Squad v1.0). */
    public static boolean enemyMayDig(boolean burning) {
        return !burning;
    }
}
