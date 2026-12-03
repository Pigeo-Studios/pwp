package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pigeostudios.pwp.warfare.match.LookPrompt.Context;
import com.pigeostudios.pwp.warfare.match.LookPrompt.Key;
import com.pigeostudios.pwp.warfare.match.LookPrompt.Target;
import org.junit.jupiter.api.Test;

class LookPromptTest {
    private static final Context EMPTY = new Context(false, true, false, false);
    private static final Context SHOVEL = new Context(true, false, false, false);

    @Test
    void fobDependsOnHand() {
        assertEquals(Key.USE, LookPrompt.of(Target.OWN_FOB, EMPTY).key());
        assertEquals("dismantle", LookPrompt.of(Target.OWN_FOB, SHOVEL).action());
        assertNull(LookPrompt.of(Target.OWN_FOB, new Context(false, false, false, false))
                .key());
        assertEquals(Key.HOLD_ATTACK, LookPrompt.of(Target.ENEMY_FOB, SHOVEL).key());
        assertEquals(Key.HOLD_ATTACK, LookPrompt.of(Target.OWN_FOB, SHOVEL).key());
        assertNull(LookPrompt.of(Target.ENEMY_FOB, EMPTY).key());
    }

    @Test
    void structures() {
        assertEquals("build", LookPrompt.of(Target.OWN_BLUEPRINT, SHOVEL).action());
        assertEquals(
                "need_shovel_build", LookPrompt.of(Target.OWN_BLUEPRINT, EMPTY).action());
        assertNull(LookPrompt.of(Target.OWN_STRUCTURE, EMPTY));
        assertEquals("dig", LookPrompt.of(Target.ENEMY_STRUCTURE, SHOVEL).action());
        // как в Squad: ПКМ — строить каркас, ЛКМ — разобрать свою / подкопать вражескую постройку
        assertEquals(Key.HOLD_USE, LookPrompt.of(Target.OWN_BLUEPRINT, SHOVEL).key());
        assertEquals(
                Key.HOLD_ATTACK, LookPrompt.of(Target.OWN_STRUCTURE, SHOVEL).key());
        assertEquals(
                Key.HOLD_ATTACK, LookPrompt.of(Target.ENEMY_STRUCTURE, SHOVEL).key());
    }

    @Test
    void ownMineIsBuriedWithShovel() {
        assertEquals(Key.HOLD_USE, LookPrompt.of(Target.OWN_MINE, SHOVEL).key());
        assertEquals("need_shovel_bury", LookPrompt.of(Target.OWN_MINE, EMPTY).action());
        assertNull(LookPrompt.of(Target.OWN_MINE_BURIED, SHOVEL).key());
    }

    @Test
    void shovelInHandShowsBothButtons() {
        var idle = LookPrompt.of(Target.NONE, SHOVEL);
        assertNotNull(idle);
        assertEquals(Key.HOLD_USE, idle.key());
        assertEquals(Key.HOLD_ATTACK, idle.altKey());
    }

    @Test
    void vehicleAndAmmoHaveSecondAction() {
        var v = LookPrompt.of(Target.OWN_VEHICLE, EMPTY);
        // пополнение и смена роли — в меню техники (J), отдельного Shift+ПКМ больше нет
        assertEquals(Key.VEHICLE_MENU, v.altKey());
        // мешок — одно действие: ПКМ открывает круговое меню «Пополнить / Забрать»
        assertEquals(Key.USE, LookPrompt.of(Target.AMMO_BAG, EMPTY).key());
    }

    @Test
    void downedAlly() {
        assertEquals(
                Key.HOLD_USE,
                LookPrompt.of(Target.DOWNED_ALLY, new Context(false, false, true, true))
                        .key());
        // без бинта: главное — оттащить, рядом простым текстом, чего не хватает; «позвать медика» нет
        var soldier = LookPrompt.of(Target.DOWNED_ALLY, EMPTY);
        assertNotNull(soldier);
        assertEquals("drag", soldier.action());
        assertEquals(Key.DRAG, soldier.key());
        assertEquals("need_bandage", soldier.altAction());
        assertNull(soldier.altKey());
        assertNull(soldier.alt2Action());
        var medic = LookPrompt.of(Target.DOWNED_ALLY, new Context(false, true, true, false));
        assertEquals("drag", medic.action());
        assertEquals("need_medkit", medic.altAction());
        // не медик с аптечкой в руке: поднять ею нельзя и Shift + ПКМ не тащит
        var wrongItem = LookPrompt.of(Target.DOWNED_ALLY, new Context(false, false, false, true));
        assertEquals("need_bandage", wrongItem.action());
        assertNull(wrongItem.key());
        assertNull(LookPrompt.of(Target.DOWNED_ALLY, new Context(false, false, true, true))
                .altKey());
        assertNull(LookPrompt.of(Target.NONE, EMPTY));
    }

    @Test
    void bandageRevivesForAnyone() {
        var soldier = LookPrompt.of(Target.DOWNED_ALLY, new Context(false, false, false, false, false, true));
        assertEquals("revive", soldier.action());
        assertEquals(Key.HOLD_USE, soldier.key());
        assertNull(soldier.altKey()); // одно действие: вторая подпись не влезала в плашку
        var medic = LookPrompt.of(Target.DOWNED_ALLY, new Context(false, false, true, false, false, true));
        assertEquals("revive", medic.action());
        assertNull(medic.altKey());
    }

    @Test
    void centralizedVehicleHints() {
        var own = LookPrompt.of(Target.OWN_VEHICLE, EMPTY);
        assertEquals("enter", own.action());
        assertEquals(Key.VEHICLE_MENU, own.altKey()); // пополнение — в меню техники (J)
        var noKit = LookPrompt.of(Target.OWN_VEHICLE, new Context(false, true, false, false, true));
        assertEquals("need_crew_kit", noKit.action());
        assertNull(noKit.key());
        org.junit.jupiter.api.Assertions.assertTrue(noKit.warn());
        org.junit.jupiter.api.Assertions.assertTrue(
                LookPrompt.of(Target.ENEMY_VEHICLE, EMPTY).warn());
    }

    @Test
    void materialsShownOnFobAndCrateOnly() {
        org.junit.jupiter.api.Assertions.assertTrue(
                LookPrompt.of(Target.OWN_FOB, SHOVEL).materials());
        org.junit.jupiter.api.Assertions.assertTrue(
                LookPrompt.of(Target.SUPPLY_CRATE, EMPTY).materials());
        org.junit.jupiter.api.Assertions.assertFalse(
                LookPrompt.of(Target.AMMO_BAG, EMPTY).materials());
        assertEquals("main_supply", LookPrompt.of(Target.MAIN_SUPPLY, EMPTY).action());
    }
}
