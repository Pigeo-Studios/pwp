package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.build.ShovelRules.Action;
import org.junit.jupiter.api.Test;

class ShovelRulesTest {
    @Test
    void sapperAddsOneMoreBuildersWorth() {
        assertEquals(1, ShovelRules.bonusProgress("Sapper", 1.0));
        assertEquals(3, ShovelRules.bonusProgress("Sapper", 2.575)); // тик постройки: ceil(1 × 2.575) = 3
        assertEquals(0, ShovelRules.bonusProgress("Rifleman", 2.575));
        assertEquals(0, ShovelRules.bonusProgress(null, 1.0));
    }

    @Test
    void rightButtonBuildsOnlyOwnBlueprint() {
        assertEquals(Action.BUILD, ShovelRules.onUse(false, false));
        assertEquals(Action.NONE, ShovelRules.onUse(false, true));
        // готовую постройку ПКМ больше не разбирает (раньше удержание ПКМ и строило, и разбирало)
        assertEquals(Action.NONE, ShovelRules.onUse(true, false));
        assertEquals(Action.NONE, ShovelRules.onUse(true, true));
    }

    @Test
    void leftButtonDismantlesOwnAndDigsEnemyBuilt() {
        assertEquals(Action.DISMANTLE, ShovelRules.onAttack(true, false));
        assertEquals(Action.DIG, ShovelRules.onAttack(true, true));
    }

    @Test
    void leftButtonIgnoresBlueprints() {
        assertEquals(Action.NONE, ShovelRules.onAttack(false, false));
        assertEquals(Action.NONE, ShovelRules.onAttack(false, true));
    }

    @org.junit.jupiter.api.Test
    void repairPartlyDismantled() {
        org.junit.jupiter.api.Assertions.assertEquals(ShovelRules.Action.REPAIR, ShovelRules.onUse(true, false, true));
        org.junit.jupiter.api.Assertions.assertEquals(ShovelRules.Action.NONE, ShovelRules.onUse(true, false, false));
        org.junit.jupiter.api.Assertions.assertEquals(ShovelRules.Action.NONE, ShovelRules.onUse(true, true, true));
        org.junit.jupiter.api.Assertions.assertEquals(ShovelRules.Action.BUILD, ShovelRules.onUse(false, false, true));
    }
}
