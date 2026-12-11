package com.pigeostudios.pwp.warfare.match;

import java.util.Locale;

/**
 * Запросы поддержки у командира (как в Squad): лидер отряда из меню ПКМ карты просит артналёт, разведку (UAV), сброс
 * снабжения или авиаудар (CAS). Очередь одна на команду, у отряда — не больше одного запроса; командир отвечает на
 * самый старый плашкой «подтвердить / отклонить». Подтверждение запускает ту же способность командира ({@link
 * CommanderRules.Ability}) с тем же кулдауном. Не ответил за {@link #LIFE_TICKS} — запрос гаснет.
 *
 * <ul>
 *   <li>Повторный запрос того же отряда заменяет живой (новая точка или вид), но не раньше {@link #REPEAT_TICKS} от
 *       его подачи.
 *   <li>Запрос кончился (принят, отклонён, погас) — отряд ждёт {@link #REPEAT_TICKS}, прежде чем просить снова.
 *   <li>Отряду — тост «принято / отклонено / не ответил» ({@link #toastKey}).
 * </ul>
 *
 * <p>60 с на ответ — из брифа (в Squad окно запроса не опубликовано); 30 с между запросами отряда — выбрано, в Squad не
 * опубликовано.
 */
public final class SupportRequests {
    private SupportRequests() {}

    /** Сколько запрос ждёт ответа командира, тиков (60 с). */
    public static final int LIFE_TICKS = 20 * 60;
    /** Перерыв отряда между запросами, тиков. */
    public static final int REPEAT_TICKS = 20 * 30;

    /** Вид запроса: id пункта меню, тип метки карты (на проводе и в сохранении — прежний у арты), способность. */
    public enum Kind {
        ARTILLERY("art_request", "Artillery Request", CommanderRules.Ability.ARTILLERY),
        UAV("uav_request", "UAV Request", CommanderRules.Ability.UAV),
        SUPPLY("supply_request", "Supply Request", CommanderRules.Ability.SUPPLY),
        CAS("cas_request", "CAS Request", CommanderRules.Ability.CAS);

        public final String menuId;
        public final String markerType;
        public final CommanderRules.Ability ability;

        Kind(String menuId, String markerType, CommanderRules.Ability ability) {
            this.menuId = menuId;
            this.markerType = markerType;
            this.ability = ability;
        }

        /** Файл значка метки карты без суффикса ({@code textures/gui/map_icons/<…>.png}). */
        public String iconFile() {
            return markerType.toLowerCase(Locale.ROOT).replace(' ', '_') + "_marker";
        }

        /** Ключ lang названия вида ({@code pwpwarfare.support.kind.<вид>}). */
        public String langKey() {
            return "pwpwarfare.support.kind." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** По id пункта меню; не запрос — null. */
    public static Kind ofMenu(String id) {
        for (Kind k : Kind.values()) if (k.menuId.equals(id)) return k;
        return null;
    }

    /** По типу метки карты; не запрос — null. */
    public static Kind ofMarker(String type) {
        for (Kind k : Kind.values()) if (k.markerType.equals(type)) return k;
        return null;
    }

    /** Из сохранения ({@code Kind} — имя); старые миры без поля — артналёт. */
    public static Kind ofSaved(String name) {
        if (name == null || name.isEmpty()) return Kind.ARTILLERY;
        try {
            return Kind.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Kind.ARTILLERY;
        }
    }

    /** Остаток таймера из сохранения: старые миры хранили до 10 минут — не дольше нового окна. */
    public static int savedTimer(int timer) {
        return Math.max(0, Math.min(LIFE_TICKS, timer));
    }

    /** Через сколько секунд отряд может заменить живой запрос; {@code ticksLeft} — его остаток (0 — нет). */
    public static int repeatWaitSeconds(int ticksLeft) {
        if (ticksLeft <= 0) return 0;
        int wait = REPEAT_TICKS - (LIFE_TICKS - ticksLeft);
        return wait <= 0 ? 0 : (wait + 19) / 20;
    }

    /** Секунд до нового запроса после конца прежнего ({@code until} — метка «до», 0 — нет перерыва). */
    public static int cooldownSeconds(long now, long until) {
        long left = until - now;
        return left <= 0 ? 0 : (int) ((left + 19) / 20);
    }

    /** Метка «до» перерыва отряда, взводится, когда запрос кончился. */
    public static long cooldownUntil(long now) {
        return now + REPEAT_TICKS;
    }

    /** Чем кончился запрос — для тоста отряду. */
    public enum Outcome {
        ACCEPTED,
        REJECTED,
        EXPIRED
    }

    /** Ключ lang тоста отряду: исход и вид ({@code pwpwarfare.support.toast.<исход>.<вид>}; тост без аргументов). */
    public static String toastKey(Outcome o, Kind k) {
        return "pwpwarfare.support.toast." + o.name().toLowerCase(Locale.ROOT) + "."
                + k.name().toLowerCase(Locale.ROOT);
    }
}
