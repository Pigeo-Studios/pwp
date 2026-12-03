package com.pigeostudios.pwp.warfare.match;

/**
 * «Смотришь ≠ взял» меню деплоя K, как в Squad (SQUAD_KIT_MENU §2.8, §4, §6): клик по роли только открывает её для
 * просмотра (снаряжение справа), текущая роль не меняется, пока игрок не нажмёт главную кнопку (возродиться, взять
 * снаряжение, взять роль). Недоступную роль тоже можно открыть — главная кнопка тогда «Роль недоступна» с причиной.
 *
 * <p>Сервер это правило не знает и не должен: роль по-прежнему берёт {@code PacketSelectKit}, права проверяет
 * {@code KitAccess}; клиент лишь не шлёт выбор на каждый клик.
 */
public final class RoleView {
    private RoleView() {}

    /** Чем становится главная кнопка из-за просматриваемой роли. */
    public enum Button {
        /** Как раньше: шаг {@link DeployGuide} живого или «возродиться» мёртвого (роль уйдёт с действием). */
        NORMAL,
        /** Просматриваемая роль недоступна — кнопка выключена, подпись «Роль недоступна», рядом причина. */
        UNAVAILABLE,
        /** Живой со снаряжением смотрит другую доступную роль — кнопка «взять роль» шлёт выбор серверу. */
        SWITCH
    }

    /**
     * @param dead игрок мёртв или ранен (ждёт возрождения)
     * @param available просматриваемая роль доступна ему (KitAccess на сервере, флаг пришёл в меню китов)
     * @param current просматриваемая роль — уже его текущая
     * @param equipped на живом уже снаряжение
     */
    public static Button button(boolean dead, boolean available, boolean current, boolean equipped) {
        return button(dead, available, current, equipped, null);
    }

    /**
     * То же с шагом живого: пока у живого без снаряжения есть шаг раньше роли (нет команды, нет отряда), главная
     * кнопка — этот шаг («В отряд»): роли без отряда часто недоступны, и «Роль недоступна» спрятало бы выход.
     */
    public static Button button(
            boolean dead, boolean available, boolean current, boolean equipped, DeployGuide.Step aliveStep) {
        if (!dead && (aliveStep == DeployGuide.Step.TEAM || aliveStep == DeployGuide.Step.SQUAD)) return Button.NORMAL;
        // своя текущая роль у живого не «запирает» кнопку: лимит мог сместиться, а он уже воюет ею
        if (!available && (dead || !current)) return Button.UNAVAILABLE;
        if (!dead && equipped && !current) return Button.SWITCH;
        return Button.NORMAL;
    }

    /**
     * Вариант ствола (окно плиток) уходит серверу сразу только для текущей роли: у просматриваемой выбор держит
     * клиент и отправит вместе с ролью — иначе выбор варианта молча взял бы роль.
     */
    public static boolean sendVariantNow(boolean current) {
        return current;
    }
}
