package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.build.AmmoBagCost.Kind;
import com.pigeostudios.pwp.warfare.build.AmmoBagCost.Need;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Мешок патронов: цена по предмету, выдача по очереди, пустого мешка не бывает «в минус». */
class AmmoBagCostTest {

    @Test
    void kindsByItemId() {
        assertEquals(Kind.AMMO, AmmoBagCost.kindOf("tacz:ammo"));
        assertEquals(Kind.AMMO_BOX, AmmoBagCost.kindOf("superbwarfare:ammo_box"));
        assertEquals(Kind.MEDICAL, AmmoBagCost.kindOf("pwp_medicine:bandage"));
        assertEquals(Kind.SMOKE, AmmoBagCost.kindOf("superbwarfare:m18_smoke_grenade"));
        assertEquals(Kind.GRENADE, AmmoBagCost.kindOf("lrtactical:throwable"));
        assertEquals(Kind.GRENADE, AmmoBagCost.kindOf("superbwarfare:rgo_grenade"));
        assertEquals(Kind.TUBE, AmmoBagCost.kindOf("superbwarfare:rpg_rocket_standard"));
        assertEquals(Kind.TUBE, AmmoBagCost.kindOf("vvp:at4"));
        assertEquals(Kind.TUBE, AmmoBagCost.kindOf("superbwarfare:javelin_missile"));
        assertEquals(Kind.EXPLOSIVE, AmmoBagCost.kindOf("superbwarfare:c4_bomb"));
        assertEquals(Kind.EXPLOSIVE, AmmoBagCost.kindOf("superbwarfare:tm_62"));
        assertEquals(Kind.EXPLOSIVE, AmmoBagCost.kindOf("superbwarfare:claymore_mine"));
        assertEquals(Kind.OTHER, AmmoBagCost.kindOf("minecraft:stick"));
        assertEquals(Kind.OTHER, AmmoBagCost.kindOf(null));
    }

    @Test
    void magazineCostsFourPoints() {
        var p = AmmoBagCost.plan(List.of(new Need(Kind.AMMO, 30)), 100, false);
        assertNull(p.denyKey());
        assertEquals(30, p.give()[0]);
        assertEquals(4, p.spend());
    }

    @Test
    void cheapFirstTubeLast() {
        // 20 очков: патроны (4) и бинты (2×2) выдаются, на трубу (40) не хватает
        var p = AmmoBagCost.plan(
                List.of(new Need(Kind.TUBE, 1), new Need(Kind.AMMO, 30), new Need(Kind.MEDICAL, 2)), 20, false);
        assertArrayEquals(new int[] {0, 30, 2}, p.give());
        assertEquals(8, p.spend());
    }

    @Test
    void bagNeverOverspends() {
        var p = AmmoBagCost.plan(List.of(new Need(Kind.GRENADE, 5)), 25, false);
        assertEquals(2, p.give()[0]);
        assertEquals(20, p.spend());
        assertTrue(p.spend() <= 25);
        // сотня очков — гранатомётчик берёт две трубы, не больше
        assertEquals(
                2, AmmoBagCost.plan(List.of(new Need(Kind.TUBE, 4)), 100, false).give()[0]);
    }

    @Test
    void denials() {
        assertEquals(
                "pwpwarfare.msg.ammo.full",
                AmmoBagCost.plan(List.of(new Need(Kind.AMMO, 0)), 100, false).denyKey());
        assertEquals(
                "pwpwarfare.msg.ammo_bag.too_little",
                AmmoBagCost.plan(List.of(new Need(Kind.TUBE, 1)), 10, false).denyKey());
    }

    @Test
    void creativeIsFree() {
        var p = AmmoBagCost.plan(List.of(new Need(Kind.TUBE, 3)), 0, true);
        assertEquals(3, p.give()[0]);
        assertEquals(0, p.spend());
    }

    @Test
    void partialRoundsRoundUp() {
        // 7 патронов = 0,93 очка → списывается 1
        assertEquals(
                1, AmmoBagCost.plan(List.of(new Need(Kind.AMMO, 7)), 100, false).spend());
    }
}
