package com.pigeostudios.pwp.warfare.build;

/**
 * Стадии постройки (ФОБ, станция техники, стены, колючка) и когда она работает. Одно правило для тика постройки и
 * блокстейта (свойство {@code build_stage}).
 *
 * <p>Стройка: 0 — голограмма-чертёж (ни одного удара лопатой), 1 — каркас (до половины), 2 — почти готово; готовая
 * постройка — стадия 2 с {@code constructed}. Разбор идёт обратно: 2 — цела, 1 — снята первая треть, 0 — последняя.
 * Станция и колючка работают только целыми: разбор снял первую стадию — не чинит/не ранит, досыпали — снова работает.
 * Рация ФОБа работает по своему правилу, как в Squad, — {@link FobRadio} (стадия у неё — только вид износа).
 */
public final class BuildStages {
    private BuildStages() {}

    /** Голограмма-чертёж / каркас / почти готово. */
    public static final int BLUEPRINT = 0;

    public static final int FRAME = 1;
    public static final int FULL = 2;

    /** Раз во столько тиков сервер шлёт ход стройки/разбора, пока по постройке бьют лопатой (полоса без рывков). */
    public static final int SYNC_TICKS = 2;

    /** Стадия недостроенной постройки по ходу стройки {@code progress} из {@code max}. */
    public static int building(int progress, int max) {
        if (progress <= 0) return BLUEPRINT;
        return progress >= max / 2 ? FULL : FRAME;
    }

    /** Стадия готовой постройки по ходу разбора {@code dismantle} из {@code max}. */
    public static int dismantling(int dismantle, int max) {
        if (dismantle >= (max * 2) / 3) return BLUEPRINT;
        if (dismantle >= max / 3) return FRAME;
        return FULL;
    }

    /** Работает ли постройка: достроена и разбор ещё не снял первую стадию. */
    public static boolean operational(boolean constructed, int dismantle, int max) {
        return constructed && dismantling(dismantle, max) == FULL;
    }

    /** То же по блокстейту: достроена и видимая стадия полная (её держит тик постройки). */
    public static boolean operational(boolean constructed, int stage) {
        return constructed && stage == FULL;
    }

    /** Слать ли клиентам ход стройки в этот тик: только пока работают лопатой и раз в {@link #SYNC_TICKS}. */
    public static boolean shouldSync(long tick, boolean working, boolean finished) {
        return finished || (working && tick % SYNC_TICKS == 0);
    }

    /**
     * Плавная полоса на клиенте: показанное значение догоняет пришедшее с сервера за ~0,1 с, без ступенек между
     * пакетами. Скачок больше четверти (взгляд на другую постройку, достроили) — сразу.
     */
    public static float smooth(float shown, float target, float frameSeconds) {
        if (shown < 0F || target < 0F || Math.abs(target - shown) > 0.25F) return target;
        float k = Math.min(1F, Math.max(0F, frameSeconds) * 12F);
        float next = shown + (target - shown) * k;
        return Math.abs(target - next) < 0.001F ? target : next;
    }
}
