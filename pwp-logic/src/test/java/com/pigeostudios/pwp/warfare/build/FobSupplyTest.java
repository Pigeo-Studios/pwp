package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FobSupplyTest {

    @Test
    void poolsAreCappedAndNeverNegative() {
        assertEquals(FobSupply.CAP, FobSupply.add(2900, 500));
        assertEquals(300, FobSupply.add(200, 100));
        assertEquals(200, FobSupply.add(200, -50));
    }

    @Test
    void heavyRolesCostMore() {
        assertTrue(FobSupply.roleCost("HAT") > FobSupply.roleCost("LAT"));
        assertTrue(FobSupply.roleCost("LAT") > FobSupply.roleCost("Rifleman"));
        assertTrue(FobSupply.roleCost("Medic") >= FobSupply.roleCost("Rifleman")); // медик/офицер ≥ остальные
        assertEquals(15, FobSupply.roleCost(null));
    }

    @Test
    void costOrderAsSquad() {
        // HAT > LAT/ПВО > сапёр > пулемёты/гренадёр > снайпер/марксман > медик/офицер ≥ остальные
        String[][] order = {
            {"HAT"},
            {"LAT", "Anti_air"},
            {"Sapper"},
            {"LMG", "HMG", "Grenadier"},
            {"Sniper", "Marksman"},
            {"Medic", "Officer"},
            {"Rifleman", "Scout", "Pilot"}
        };
        for (int i = 0; i + 1 < order.length; i++) {
            for (String hi : order[i]) {
                for (String lo : order[i + 1]) {
                    if (i + 2 == order.length) {
                        assertTrue(FobSupply.roleCost(hi) >= FobSupply.roleCost(lo), hi + " >= " + lo);
                    } else {
                        assertTrue(FobSupply.roleCost(hi) > FobSupply.roleCost(lo), hi + " > " + lo);
                    }
                }
            }
        }
    }

    @Test
    void fullRefillCostsProportionalToMissing() {
        // нет половины снаряжения стрелка (20) — 10 очков, выдаётся всё недостающее
        FobSupply.Refill r = FobSupply.refill(5, 10, 20, 500, false);
        assertNull(r.denyKey());
        assertEquals(10, r.spend());
        assertEquals(1.0, r.fraction());
    }

    @Test
    void partialRefillWhenAmmoIsShort() {
        FobSupply.Refill r = FobSupply.refill(10, 10, 60, 15, false);
        assertNull(r.denyKey());
        assertEquals(15, r.spend());
        assertEquals(0.25, r.fraction(), 1e-9);
        assertEquals(2, FobSupply.give(8, r.fraction()));
        assertEquals(1, FobSupply.give(1, 0.1)); // хоть что-то
    }

    @Test
    void denyWithReason() {
        assertEquals(
                "pwpwarfare.msg.ammo.full",
                FobSupply.refill(0, 10, 20, 500, false).denyKey());
        assertEquals(
                "pwpwarfare.msg.resupply.no_ammo_points",
                FobSupply.refill(3, 10, 20, 0, false).denyKey());
    }

    @Test
    void creativeIsFree() {
        FobSupply.Refill r = FobSupply.refill(3, 10, 20, 0, true);
        assertNull(r.denyKey());
        assertEquals(0, r.spend());
    }

    @Test
    void roleChangePaysDifferenceAndRefunds() {
        // осталась половина снаряжения роли за 20 → стоит 10; новая роль 60 → доплата 50
        int value = FobSupply.kitValue(20, 5, 10);
        assertEquals(10, value);
        var up = FobSupply.roleChange(60, value, 100, false);
        assertEquals(50, up.spend());
        assertEquals(0, up.refund());
        // полная роль за 40 → на роль за 15: возврат 25
        var down = FobSupply.roleChange(15, FobSupply.kitValue(40, 0, 8), 0, false);
        assertEquals(0, down.spend());
        assertEquals(25, down.refund());
        // не хватает боеприпасов — отказ
        assertEquals(
                "pwpwarfare.msg.role.no_ammo_points",
                FobSupply.roleChange(60, 0, 10, false).denyKey());
        assertEquals(0, FobSupply.roleChange(60, 0, 0, true).spend());
        assertEquals(0, FobSupply.kitValue(20, 0, 0));
    }

    @Test
    void repairCostPerHealth() {
        assertEquals(0, FobSupply.repairCost(0));
        assertEquals(1, FobSupply.repairCost(3));
        assertEquals(5, FobSupply.repairCost(50));
        assertEquals(50F, FobSupply.repairFor(5));
    }

    @org.junit.jupiter.api.Test
    void spawnCostsAmmoNotBuild() {
        org.junit.jupiter.api.Assertions.assertNull(FobSupply.spawnDeny(true, 30, 30));
        org.junit.jupiter.api.Assertions.assertEquals(
                "pwpwarfare.msg.spawn.fob_no_ammo", FobSupply.spawnDeny(true, 0, 30));
        org.junit.jupiter.api.Assertions.assertNull(FobSupply.spawnDeny(false, 0, 30));
    }
}
