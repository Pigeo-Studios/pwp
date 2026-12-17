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
        // захват — дальше проба «рация»: она показывается хотя бы раз, даже если время уже «набежало»
        assertEquals(Step.RADIO, t.update(new Snapshot(true, true, true, true, true, true, 99, false, false)));
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, true, true, true, 40, false, false)));
        assertEquals(Step.BANDAGE, t.update(new Snapshot(true, true, true, true, true, true, 15, false, false)));
        assertEquals(Step.MARKS, t.update(new Snapshot(true, true, true, true, true, true, 40, false, false)));
        assertEquals(Step.RALLY, t.update(new Snapshot(true, true, true, true, true, false, 15, false, false)));
        assertEquals(Step.SUPPLY, t.update(new Snapshot(true, true, true, true, true, false, 15, false, false)));
        assertEquals(Step.DONE, t.update(new Snapshot(true, true, true, true, true, false, 15, false, false)));
        assertTrue(t.done());
    }

    @Test
    void deployCountsWhenAlreadyOnPoint() {
        // клиент мог не узнать о выходе из мейна (деплой на ралли у точки): стоит на точке — деплой засчитан
        Tutorial t = new Tutorial(Step.DEPLOY);
        assertEquals(Step.RADIO, t.update(new Snapshot(true, true, true, true, false, true)));
    }

    @Test
    void infoStepsNeedBattleTimeOrOwnEvent() {
        Tutorial t = new Tutorial(Step.MEDIC);
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, true, true, false, 5, false, false)));
        // вне боя время не считается
        assertEquals(Step.MEDIC, t.update(new Snapshot(true, true, true, false, false, false, 40, false, false)));
        // упал в нок — пояснение про медика выполнено
        assertEquals(Step.BANDAGE, t.update(new Snapshot(true, true, true, true, true, false, 1, true, false)));
        t = new Tutorial(Step.MARKS);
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
        assertEquals(6, Step.RADIO.number());
        assertEquals(8, Step.BANDAGE.number());
        assertEquals(11, Step.SUPPLY.number());
        assertEquals(11, Step.DONE.number());
        assertEquals(Tutorial.TOTAL, Step.values().length - 1);
        assertEquals("gui.pwpwarfare.tutorial.radio", Step.RADIO.langKey());
        assertTrue(Step.BANDAGE.info());
        assertTrue(Step.RADIO.tryIt());
        assertFalse(Step.MEDIC.tryIt());
        assertEquals("gui.pwpwarfare.tutorial.deploy", Step.DEPLOY.langKey());
        assertTrue(Step.RALLY.info());
        assertFalse(Step.CAPTURE.info());
        Tutorial t = new Tutorial(Step.SQUAD);
        t.skip();
        assertTrue(t.done());
    }

    @Test
    void radioCountsOnFirstPressOrAfterTryTime() {
        Tutorial t = new Tutorial(Step.RADIO);
        // показ 15 с пояснению хватило бы, пробе — нет: успеть найти клавишу
        assertEquals(Step.RADIO, t.update(radio(20, false)));
        // вне боя время не считается
        assertEquals(Step.RADIO, t.update(new Snapshot(true, true, true, false, false, false, 99, false, false)));
        // зажал рацию — засчитано сразу
        assertEquals(Step.MEDIC, t.update(radio(1, true)));
        // без микрофона — дальше через TRY_SECONDS
        Tutorial mute = new Tutorial(Step.RADIO);
        assertEquals(Step.MEDIC, mute.update(radio(Tutorial.TRY_SECONDS, false)));
    }

    @Test
    void bandageCountsOnFirstUseOrAfterTryTime() {
        Tutorial t = new Tutorial(Step.BANDAGE);
        assertEquals(Step.BANDAGE, t.update(bandage(Tutorial.TRY_SECONDS - 1, false)));
        // перевязал себя или начал поднимать товарища бинтом
        assertEquals(Step.MARKS, t.update(bandage(0, true)));
        Tutorial idle = new Tutorial(Step.BANDAGE);
        assertEquals(Step.MARKS, idle.update(bandage(Tutorial.TRY_SECONDS, false)));
    }

    @Test
    void savedProgressSurvivesNewSteps() {
        // прошедшие обучение до появления новых шагов — остаются прошедшими
        Tutorial done = new Tutorial(Step.fromSaved("DONE"));
        assertTrue(done.done());
        assertEquals(Step.DONE, done.update(radio(0, false)));
        // сохранённый шаг продолжается со своего места: новые шаги до него не включаются
        assertEquals(Step.MARKS, Step.fromSaved("MARKS"));
        assertEquals(Step.MEDIC, Step.fromSaved("MEDIC"));
        // битое или пустое — с начала
        assertEquals(Step.TEAM, Step.fromSaved("NOPE"));
        assertEquals(Step.TEAM, Step.fromSaved(""));
        assertEquals(Step.TEAM, Step.fromSaved(null));
    }

    private static Snapshot radio(int seconds, boolean spoke) {
        return new Snapshot(true, true, true, true, true, false, seconds, false, false, spoke, false);
    }

    private static Snapshot bandage(int seconds, boolean used) {
        return new Snapshot(true, true, true, true, true, false, seconds, false, false, false, used);
    }
}
