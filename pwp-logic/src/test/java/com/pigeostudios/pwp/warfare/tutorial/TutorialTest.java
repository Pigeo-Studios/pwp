package com.pigeostudios.pwp.warfare.tutorial;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.tutorial.Tutorial.Snapshot;
import com.pigeostudios.pwp.warfare.tutorial.Tutorial.Step;
import org.junit.jupiter.api.Test;

class TutorialTest {

    @Test
    void walksThroughFirstMatchInOrder() {
        Tutorial t = new Tutorial();
        assertEquals(Step.TEAM, t.update(new Snapshot(false, false, false, false, false, false)));
        assertEquals(Step.SQUAD, t.update(new Snapshot(true, false, false, false, false, false)));
        assertEquals(Step.ROLE, t.update(new Snapshot(true, true, false, false, false, false)));
        // кит взят в ожидании — деплой возможен только в бою
        assertEquals(Step.DEPLOY, t.update(new Snapshot(true, true, true, false, false, false)));
        assertEquals(Step.DEPLOY, t.update(new Snapshot(true, true, true, true, false, false)));
        assertEquals(Step.CAPTURE, t.update(new Snapshot(true, true, true, true, true, false)));
        // захват — дальше пояснение «медик»: оно показывается хотя бы раз, даже если время уже «набежало»
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, true, true, true, 99, false, false)));
        assertEquals(Step.MARKS, t.update(new Snapshot(true, true, true, true, true, true, 15, false, false)));
        assertEquals(Step.RALLY, t.update(new Snapshot(true, true, true, true, true, false, 15, false, false)));
        assertEquals(Step.SUPPLY, t.update(new Snapshot(true, true, true, true, true, false, 15, false, false)));
        assertEquals(Step.DONE, t.update(new Snapshot(true, true, true, true, true, false, 15, false, false)));
        assertTrue(t.done());
    }

    @Test
    void deployCountsWhenAlreadyOnPoint() {
        // клиент мог не узнать о выходе из мейна (деплой на ралли у точки): стоит на точке — деплой засчитан
        Tutorial t = new Tutorial(Step.DEPLOY);
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, true, false, true)));
    }

    @Test
    void infoStepsNeedBattleTimeOrOwnEvent() {
        Tutorial t = new Tutorial(Step.MEDIC);
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, true, true, false, 5, false, false)));
        // вне боя время не считается
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, false, false, false, 40, false, false)));
        // упал в нок — пояснение про медика выполнено
        assertEquals(Step.MARKS, t.update(new Snapshot(true, true, true, true, true, false, 1, true, false)));
        // увидел метку лидера — пояснение про метки выполнено через 3 с
        assertEquals(Step.MARKS, t.update(new Snapshot(true, true, true, true, true, false, 1, false, true)));
        assertEquals(Step.RALLY, t.update(new Snapshot(true, true, true, true, true, false, 3, false, true)));
    }

    @Test
    void progressNeverGoesBack() {
        Tutorial t = new Tutorial();
        t.update(new Snapshot(true, true, false, false, false, false));
        assertEquals(Step.ROLE, t.step());
        // вышел из отряда и сменил команду — обучение не откатывается
        assertEquals(Step.ROLE, t.update(new Snapshot(false, false, false, false, false, false)));
    }

    @Test
    void skipsSeveralStepsAtOnceForVeteranState() {
        Tutorial t = new Tutorial();
        assertEquals(Step.DEPLOY, t.update(new Snapshot(true, true, true, false, false, false)));
    }

    @Test
    void numbersAndKeys() {
        assertEquals(1, Step.TEAM.number());
        assertEquals(5, Step.CAPTURE.number());
        assertEquals(9, Step.SUPPLY.number());
        assertEquals(9, Step.DONE.number());
        assertEquals("gui.pwpwarfare.tutorial.deploy", Step.DEPLOY.langKey());
        assertTrue(Step.RALLY.info());
        assertFalse(Step.CAPTURE.info());
        Tutorial t = new Tutorial(Step.SQUAD);
        t.skip();
        assertTrue(t.done());
    }
}
