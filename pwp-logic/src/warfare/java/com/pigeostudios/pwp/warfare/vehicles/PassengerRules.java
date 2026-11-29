package com.pigeostudios.pwp.warfare.vehicles;

/**
 * Пассажиры в меню техники J (как в Squad): любой боец своей команды может сесть в машину пунктом меню, не только
 * ПКМ по ней (дальше действуют обычные правила посадки — кит экипажа, закрепление, замок отряда); лидер отряда в
 * машине своего отряда (или в незакреплённой, в которой сидит) управляет пассажирами — высадить или пересадить на
 * свободное место.
 */
public final class PassengerRules {
    private PassengerRules() {}

    /** Пункт «Сесть»: машина своей команды, игрок не в ней, есть свободное место. */
    public static boolean canEnter(boolean ownTeam, boolean inThisVehicle, int freeSeats) {
        return ownTeam && !inThisVehicle && freeSeats > 0;
    }

    /**
     * Раздел «Пассажиры»: лидер отряда; машина закреплена за его отрядом, либо не закреплена и он в ней сидит.
     *
     * @param claimedByMySquad машина закреплена за отрядом игрока
     * @param claimed машина закреплена за каким-то живым отрядом
     */
    public static boolean canManage(
            boolean ownTeam, boolean squadLeader, boolean claimedByMySquad, boolean claimed, boolean inThisVehicle) {
        if (!ownTeam || !squadLeader) return false;
        return claimedByMySquad || (!claimed && inThisVehicle);
    }

    /** Первое свободное место, кроме места водителя (0), если оно занято; -1 — свободных нет. */
    public static int freeSeat(boolean[] occupied) {
        for (int i = 1; i < occupied.length; i++) if (!occupied[i]) return i;
        return occupied.length > 0 && !occupied[0] ? 0 : -1;
    }
}
