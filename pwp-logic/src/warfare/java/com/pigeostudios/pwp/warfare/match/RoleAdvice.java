package com.pigeostudios.pwp.warfare.match;

import java.util.List;

/**
 * Рекомендованная роль для меню деплоя (этап 5 беты, «низкий порог входа»): новичок не выбирает из 15 ролей, а видит
 * подсвеченную — ту, которой не хватает отряду. Сервер отдаёт её как выбранную в списке китов, пока у игрока нет своей
 * роли ({@code PacketRequestKitMenu}); сам выбор остаётся за игроком.
 *
 * <p>Правило (как в Squad): лидер отряда — только роль лидера ({@link KitLimits#leaderKit}, «Офицер»); боец отряда —
 * медик, если в отряде его нет; иначе стрелок; иначе первая доступная роль не для лидера.
 */
public final class RoleAdvice {
    /** Медик — первая нехватка отряда: без него раненых некому поднять. */
    public static final String MEDIC = "Medic";

    public static final String RIFLEMAN = "Rifleman";

    private RoleAdvice() {}

    /**
     * Роль в списке меню.
     *
     * @param kit имя кита
     * @param available доступна ли игроку сейчас ({@link KitLimits#reasonOf} == null)
     * @param leaderOnly роль только для лидера
     */
    public record Option(String kit, boolean available, boolean leaderOnly) {}

    /**
     * @param isLeader игрок — лидер отряда
     * @param inSquad игрок в отряде
     * @param options роли команды в порядке меню
     * @param squadKits роли других участников отряда (с которыми они пойдут в бой)
     * @return имя рекомендованного кита или null (рекомендовать нечего)
     */
    public static String recommend(boolean isLeader, boolean inSquad, List<Option> options, List<String> squadKits) {
        if (options == null || options.isEmpty()) return null;
        if (isLeader) {
            List<String> leader = options.stream()
                    .filter(o -> o.available() && o.leaderOnly())
                    .map(Option::kit)
                    .toList();
            String k = KitLimits.leaderKit(leader);
            if (k != null) return k;
        }
        if (inSquad && !isLeader && available(options, MEDIC) && (squadKits == null || !squadKits.contains(MEDIC))) {
            return MEDIC;
        }
        if (available(options, RIFLEMAN)) return RIFLEMAN;
        for (Option o : options) {
            if (o.available() && !o.leaderOnly() && !KitLimits.UNASSIGNED.equals(o.kit())) return o.kit();
        }
        return null;
    }

    private static boolean available(List<Option> options, String kit) {
        for (Option o : options) if (o.kit().equals(kit)) return o.available();
        return false;
    }
}
