package com.pwp.coreclient.gui.devtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class ShotPlanTest {
    @Test
    void fullMatrixCount() {
        // 3 языка × 3 масштаба × 3 окна × 4 набора × 2 экрана
        List<String> combos = ShotPlan.combos(List.of("ru_ru", "en_us", "uk_ua"), List.of(2, 3, 4));
        List<ShotPlan.Window> ws = List.of(
                ShotPlan.Window.parse("854x480"),
                ShotPlan.Window.parse("1920x1080"),
                ShotPlan.Window.parse("2560x1440"));
        List<ShotPlan.Data> ds =
                List.of(ShotPlan.Data.NORMAL, ShotPlan.Data.LONG, ShotPlan.Data.EMPTY, ShotPlan.Data.MAX);
        List<ShotPlan.Shot> plan = ShotPlan.build(combos, List.of("a", "b"), ws, ds);
        assertEquals(3 * 3 * 3 * 4 * 2, plan.size());
        // дорогие переключения реже: окно меняется 3 раза, набор данных — 12
        int windowSwitches = 0, dataSwitches = 0;
        for (int i = 1; i < plan.size(); i++) {
            if (!plan.get(i).window().equals(plan.get(i - 1).window())) windowSwitches++;
            if (plan.get(i).data() != plan.get(i - 1).data()) dataSwitches++;
        }
        assertEquals(2, windowSwitches);
        assertEquals(11, dataSwitches);
    }

    @Test
    void plainShootKeepsOldPaths() {
        List<ShotPlan.Shot> plan = ShotPlan.build(List.of("ru_ru:3"), List.of("core.hub"), List.of(), List.of());
        assertEquals(1, plan.size());
        assertEquals("ui_audit/ru_ru/core.hub_g3", plan.get(0).path("ui_audit"));
    }

    @Test
    void matrixPaths() {
        ShotPlan.Shot s = new ShotPlan.Shot(
                "uk_ua", 4, "warfare.scoreboard", ShotPlan.Window.parse("854x480"), ShotPlan.Data.MAX);
        assertEquals("audit/uk_ua/854x480/max/warfare.scoreboard_g4", s.path("audit"));
    }

    @Test
    void visionsAreOuterLoopWithOwnPathSegment() {
        List<ShotPlan.Shot> plan = ShotPlan.build(
                List.of("ru_ru:3"), List.of("warfare.map.m", "hud"), null, null, List.of("normal", "deuteranopia"));
        assertEquals(4, plan.size());
        assertEquals("normal", plan.get(1).vision());
        assertEquals("deuteranopia", plan.get(2).vision());
        assertEquals("cb/ru_ru/deuteranopia/warfare.map.m_g3", plan.get(2).path("cb"));
        // без перебора — прежний путь
        assertEquals("cb/ru_ru/hud_g3", new ShotPlan.Shot("ru_ru", 3, "hud", null, null).path("cb"));
    }

    @Test
    void parsing() {
        assertEquals(new ShotPlan.Window(854, 480), ShotPlan.Window.parse(" 854X480 "));
        assertNull(ShotPlan.Window.parse("800"));
        assertNull(ShotPlan.Window.parse("100x100"));
        assertEquals(ShotPlan.Data.LONG, ShotPlan.Data.parse("longStrings"));
        assertNull(ShotPlan.Data.parse("huge"));
        // битые пары пропускаются
        assertEquals(
                1,
                ShotPlan.build(List.of("ru_ru:x", "en_us:2", "bad"), List.of("a"), null, null)
                        .size());
    }
}
