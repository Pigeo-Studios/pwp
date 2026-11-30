package com.pwp.coreclient.lobby;

/**
 * Правая колонка «Главной» лобби сверху вниз: профиль, карточка заданий (слот), «Лидеры», кнопка «Меню PWP» внизу.
 * Раньше высоты складывались без учёта колонки: при GUI 3–4 карточка заданий заходила на «Меню PWP», «Лидеры»
 * получали отрицательную высоту. Теперь по приоритету: кнопка всегда целиком внизу, профиль — не больше
 * {@code 2/5} места, задания — сколько осталось (не меньше своего минимума — иначе скрыты), «Лидеры» — только если
 * им остаётся не меньше минимума (подробно — своя вкладка «Лидеры»). Ничего не перекрывается по построению.
 */
public final class HomeSideLayout {
    private HomeSideLayout() {}

    /**
     * Высоты частей (0 — часть скрыта) и их верхние края относительно верха колонки.
     *
     * @param hubY верх кнопки «Меню PWP» (= высота колонки − высота кнопки)
     */
    public record Parts(int profileH, int slotY, int slotH, int leadersY, int leadersH, int hubY, int hubH) {
        /** Низ последней видимой карточки над кнопкой. */
        public int contentBottom() {
            if (leadersH > 0) return leadersY + leadersH;
            if (slotH > 0) return slotY + slotH;
            return profileH;
        }
    }

    /**
     * @param h высота колонки
     * @param gap зазор между частями
     * @param hubH высота кнопки «Меню PWP»
     * @param profilePref желаемая высота профиля (все строки)
     * @param profileMin профиль не ниже (заголовок, ник, строка)
     * @param slotPref желаемая высота карточки заданий (0 — слота нет)
     * @param slotMin карточка не ниже (заголовок, уровень, «ещё N»); меньше — не показывать
     * @param leadersMin «Лидеры» не ниже (заголовок и три строки); меньше — не показывать
     */
    public static Parts split(
            int h, int gap, int hubH, int profilePref, int profileMin, int slotPref, int slotMin, int leadersMin) {
        int hub = Math.max(0, Math.min(hubH, h));
        int hubY = h - hub;
        int avail = Math.max(0, hubY - gap);
        int profile = Math.min(avail, Math.min(profilePref, Math.max(profileMin, avail * 2 / 5)));
        int y = profile;
        int slotY = y, slot = 0;
        if (slotPref > 0) {
            int room = avail - y - gap;
            int s = Math.min(slotPref, room);
            if (s >= slotMin && s > 0) {
                slotY = y + gap;
                slot = s;
                y = slotY + slot;
            }
        }
        int leadersY = y + gap;
        int leaders = avail - leadersY;
        if (leaders < leadersMin || leaders <= 0) {
            leaders = 0;
            leadersY = y;
        }
        return new Parts(profile, slotY, slot, leadersY, leaders, hubY, hub);
    }
}
