package com.pigeostudios.pwp.warfare.vehicles;

import java.util.List;

/**
 * Резерв слота площадки за отрядом до выезда машины (как в Squad: техника «за отрядом» ещё до спавна, чтобы её не угнал
 * случайный игрок). Выехавшая машина сразу закреплена за отрядом ({@link VehicleClaim}), резерв снимается.
 *
 * <ul>
 *   <li>Командир — ПКМ по площадке перебирает отряды команды по кругу: никто → 1-й → 2-й … → никто.
 *   <li>Лидер — ставит/снимает резерв своего отряда; слот чужого отряда не трогает; резерв считается в лимите
 *       закреплений.
 * </ul>
 */
public final class PadReserve {
    private PadReserve() {}

    /** Итог: новый резерв ({@code squad}, 0 — снят) или отказ ({@code denyKey} — ключ lang). */
    public record Result(int squad, String denyKey) {
        static Result ok(int squad) {
            return new Result(squad, null);
        }

        static Result deny(String key) {
            return new Result(-1, key);
        }

        public boolean denied() {
            return denyKey != null;
        }
    }

    /**
     * @param current текущий резерв (0 — нет)
     * @param teamSquads id живых отрядов команды по возрастанию (командирский — исключён вызывающим)
     * @param commander нажал командир
     * @param mySquad отряд нажавшего (0 — нет)
     * @param leader нажавший — лидер своего отряда
     * @param myClaims закреплений и резервов у отряда нажавшего (без этого слота)
     */
    public static Result click(
            int current, List<Integer> teamSquads, boolean commander, int mySquad, boolean leader, int myClaims) {
        if (commander) {
            if (teamSquads.isEmpty()) return Result.ok(0);
            int i = teamSquads.indexOf(current);
            if (current == 0 || i < 0) return Result.ok(teamSquads.get(0));
            return Result.ok(i + 1 < teamSquads.size() ? teamSquads.get(i + 1) : 0);
        }
        if (!leader || mySquad == 0) return Result.deny("pwpwarfare.msg.pad.leaders_only");
        if (current == mySquad) return Result.ok(0);
        if (current != 0 && teamSquads.contains(current)) return Result.deny("pwpwarfare.msg.pad.reserved_other");
        if (!VehicleClaim.canClaimMore(myClaims)) return Result.deny("pwpwarfare.msg.pad.limit");
        return Result.ok(mySquad);
    }
}
