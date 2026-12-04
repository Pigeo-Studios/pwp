package com.pigeostudios.pwp.warfare.build;

/**
 * Лопата как в Squad: ПКМ (удерживать) — строить свой каркас, ЛКМ (удерживать) — разбирать свою готовую постройку
 * или подкапывать вражескую. Один ответ на (кнопка, состояние постройки, чья) — для сервера (что делать) и для
 * подсказки у прицела (что подписать).
 */
public final class ShovelRules {
    public enum Action {
        /** Вложить очки стройки в свой каркас. */
        BUILD,
        /** Разобрать свою готовую постройку (материалы возвращаются по правилам постройки). */
        DISMANTLE,
        /** Подкапывать вражескую постройку. */
        DIG,
        /** Досыпать обратно свою постройку, которую начали разбирать (как в Squad: разбор не необратим). */
        REPAIR,
        NONE
    }

    private ShovelRules() {}

    /** Роль, которая строит вдвое быстрее. */
    private static final String BUILDER_KIT = "sapper";

    /**
     * Добавка к стройке за тик сверх обычной: у сапёра — ещё один вклад одиночного строителя ({@code speed} —
     * множитель скорости стройки из конфига, округление вверх, как в тике построек), у остальных 0.
     */
    public static int bonusProgress(String appliedKit, double speed) {
        boolean sapper = appliedKit != null
                && appliedKit.trim().toLowerCase(java.util.Locale.ROOT).startsWith(BUILDER_KIT);
        return sapper ? (int) Math.ceil((float) speed) : 0;
    }

    /** Удержание ПКМ: строится только свой каркас. */
    public static Action onUse(boolean constructed, boolean enemy) {
        return onUse(constructed, enemy, false);
    }

    /**
     * Удержание ПКМ: свой каркас — строить; своя готовая, но частично разобранная ({@code dismantling}) — досыпать
     * обратно; остальное — ничего (разбор и подкоп — ЛКМ).
     */
    public static Action onUse(boolean constructed, boolean enemy, boolean dismantling) {
        if (enemy) return Action.NONE;
        if (!constructed) return Action.BUILD;
        return dismantling ? Action.REPAIR : Action.NONE;
    }

    /** Удержание ЛКМ: готовая постройка — разобрать свою / подкопать вражескую; каркас ЛКМ не трогается. */
    public static Action onAttack(boolean constructed, boolean enemy) {
        if (!constructed) return Action.NONE;
        return enemy ? Action.DIG : Action.DISMANTLE;
    }
}
