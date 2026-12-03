package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.RoleView.Button;
import org.junit.jupiter.api.Test;

class RoleViewTest {
    @Test
    void deadViewingUnavailableRoleIsBlocked() {
        assertEquals(Button.UNAVAILABLE, RoleView.button(true, false, false, false));
        // мёртвый со своей, но ставшей недоступной ролью — тоже «роль недоступна» (как в Squad)
        assertEquals(Button.UNAVAILABLE, RoleView.button(true, false, true, false));
        assertEquals(Button.NORMAL, RoleView.button(true, true, false, false));
    }

    @Test
    void aliveKeepsOwnRoleButtonEvenIfLimitShifted() {
        assertEquals(Button.NORMAL, RoleView.button(false, false, true, true));
        assertEquals(Button.UNAVAILABLE, RoleView.button(false, false, false, true));
        assertEquals(Button.UNAVAILABLE, RoleView.button(false, false, false, false));
    }

    @Test
    void aliveEquippedViewingOtherRoleCanSwitch() {
        assertEquals(Button.SWITCH, RoleView.button(false, true, false, true));
        assertEquals(Button.NORMAL, RoleView.button(false, true, true, true));
        // без снаряжения — шаг DeployGuide (возьмёт просматриваемую роль кнопкой «Взять снаряжение»)
        assertEquals(Button.NORMAL, RoleView.button(false, true, false, false));
    }

    @Test
    void aliveWithoutSquadKeepsSquadStep() {
        assertEquals(Button.NORMAL, RoleView.button(false, false, false, false, DeployGuide.Step.SQUAD));
        assertEquals(Button.NORMAL, RoleView.button(false, false, false, false, DeployGuide.Step.TEAM));
        assertEquals(Button.UNAVAILABLE, RoleView.button(false, false, false, false, DeployGuide.Step.ROLE));
        // мёртвому шаг живого не важен
        assertEquals(Button.UNAVAILABLE, RoleView.button(true, false, false, false, DeployGuide.Step.SQUAD));
    }

    @Test
    void variantGoesNowOnlyForCurrentRole() {
        assertTrue(RoleView.sendVariantNow(true));
        assertFalse(RoleView.sendVariantNow(false));
    }
}
