package com.pigeostudios.pwp.warfare.vehicles;

/**
 * Закрепление техники за отрядом, как в Squad (этап 10 ROADMAP). Решение принимается только при посадке
 * ВОДИТЕЛЕМ (первый пассажир); пассажиром садиться можно всегда.
 *
 * <ul>
 *   <li>Машина свободна (нет закрепления или отряд-владелец распался) — водит любой; у игрока есть отряд —
 *       машина закрепляется за ним.
 *   <li>Машина закреплена за живым отрядом — водить может только он (модераторы и выше — всегда).
 * </ul>
 */
public final class VehicleClaim {
    public enum Decision {
        ALLOW,
        CLAIM,
        DENY
    }

    private VehicleClaim() {}

    /**
     * Сколько машин отряд держит закреплёнными одновременно. Раньше — без предела: отряд закреплял каждую машину, за
     * руль которой садился, и техника «бесконечно» висела на одном отряде (плейтест 29.11).
     */
    public static final int MAX_PER_SQUAD = 2;

    public static boolean canClaimMore(int squadClaims) {
        return squadClaims < MAX_PER_SQUAD;
    }

    /**
     * Посадка водителем с учётом лимита: отряд у предела — машина не закрепляется, но водить её можно.
     */
    public static Decision decide(
            int claimSquad, boolean claimSquadAlive, int playerSquad, boolean staff, int squadClaims) {
        Decision d = decide(claimSquad, claimSquadAlive, playerSquad, staff);
        return d == Decision.CLAIM && !canClaimMore(squadClaims) ? Decision.ALLOW : d;
    }

    /**
     * @param claimSquad id отряда-владельца, 0 — не закреплена
     * @param claimSquadAlive отряд-владелец ещё существует в той же команде
     * @param playerSquad id отряда игрока, 0 — без отряда
     */
    public static Decision decide(int claimSquad, boolean claimSquadAlive, int playerSquad, boolean staff) {
        boolean claimed = claimSquad != 0 && claimSquadAlive;
        if (claimed) {
            if (playerSquad == claimSquad || staff) return Decision.ALLOW;
            return Decision.DENY;
        }
        return playerSquad != 0 ? Decision.CLAIM : Decision.ALLOW;
    }

    /**
     * Любое место, с учётом замка «только мой отряд» (этап 17a). Водитель — по {@link #decide}; пассажир
     * запертой машины живого отряда — только из этого отряда (модераторы и выше — всегда).
     */
    public static Decision decideSeat(
            int claimSquad, boolean claimSquadAlive, int playerSquad, boolean staff, boolean locked, boolean driver) {
        return decideSeat(claimSquad, claimSquadAlive, playerSquad, staff, locked, driver, 0);
    }

    public static Decision decideSeat(
            int claimSquad,
            boolean claimSquadAlive,
            int playerSquad,
            boolean staff,
            boolean locked,
            boolean driver,
            int squadClaims) {
        if (driver) return decide(claimSquad, claimSquadAlive, playerSquad, staff, squadClaims);
        boolean claimed = claimSquad != 0 && claimSquadAlive;
        if (locked && claimed && playerSquad != claimSquad && !staff) return Decision.DENY;
        return Decision.ALLOW;
    }
}
