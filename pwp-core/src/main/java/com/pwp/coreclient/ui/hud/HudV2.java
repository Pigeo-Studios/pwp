package com.pwp.coreclient.ui.hud;

/**
 * Выключатель боевого HUD «как Squad», этап 1 (docs/ui-reference/UI_PLAN.md): список отряда низ-лево, подсказка действия у
 * прицела и карточка запроса, фишки ФОБа верх-лево, плашка точки верх-право и баннер события, места и клавиши техники.
 *
 * <p>По умолчанию ВКЛЮЧЁН (решение 03.12 после живой проверки на стенде). Откат к старому HUD — {@code -Dpwp.hud.v2=false}
 * в JVM-аргументах клиента (Prism → «Настройки → Java → аргументы»). Галерея {@code /pwpui} рисует новые элементы
 * независимо от флага.
 *
 * <p>При выключенном флаге ничего из этапа 1 не рисуется и старый HUD не меняется. При включённом новые элементы
 * рисуются сами; чтобы старые плашки не дублировали их, владельцы чужих файлов проверяют {@link #on()} (список — в отчёте
 * этапа 1 и в UI_PROGRESS.md).
 */
public final class HudV2 {
    private HudV2() {}

    private static final boolean ON = Boolean.parseBoolean(System.getProperty("pwp.hud.v2", "true"));

    /** Новый HUD включён. */
    public static boolean on() {
        return ON;
    }

    /**
     * Стек плашек HP/БК/выносливости. У Squad низ-лево целиком — список отряда (SQUAD_UI §11: x 1–13 %, y 74–97 %),
     * полосы здоровья нет, а состояние бойца — у стойки и оружия справа внизу (§11 п. 2). Поэтому при новом HUD плашки
     * уходят в низ-право; при старом — как были, низ-лево.
     */
    public static HudZones.Stack vitalsStack(HudZones z) {
        return ON ? z.bottomRightStack() : z.bottomLeftStack();
    }
}
