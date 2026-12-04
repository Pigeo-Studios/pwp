package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Раскладка экрана K по Squad (шаблон А): доли, без наложений, внутри поля, на GUI 2/3 и минимальном окне. */
class DeployLayoutTest {
    private static DeployLayout.Result at(int w, int h, boolean kit) {
        return DeployLayout.compute(w, h, 18, 130, 60, 158, 5, true, kit, false);
    }

    private static boolean overlap(Rect a, Rect b) {
        return a.w() > 0 && a.h() > 0 && b.w() > 0 && b.h() > 0 && a.intersects(b);
    }

    @Test
    void squadProportionsAtGuiTwo() {
        // 1920×1080 при GUI 2 → 960×540
        DeployLayout.Result r = at(960, 540, false);
        assertFalse(r.narrow());
        int free = r.content().w() - 2 * GridGuide.gap(960);
        assertTrue(Math.abs(r.squads().w() - free * 25.5 / 99) <= 2);
        assertTrue(Math.abs(r.roles().w() - free * 21.5 / 99) <= 2);
        // карта — главный объект: ≈ 52 % ширины контента и не ниже 70 % высоты экрана (Squad ≈ 74 % с шапкой колонки)
        assertTrue(r.mapColumn().w() >= r.content().w() * 50 / 100);
        assertTrue(
                r.map().h() >= 540 * 70 / 100,
                "карта ниже 70 % экрана: " + r.map().h());
        // колонки — с 14 % высоты, главная кнопка — справа внизу внутри поля
        assertEquals(Math.round(540 * 0.14), r.content().y(), 1);
        int m = GridGuide.margin(960);
        assertEquals(960 - m, r.deployButton().right());
        assertEquals(540 - m, r.deployButton().bottom());
        assertTrue(r.deployButton().w() >= 125);
    }

    @Test
    void noOverlapsAndInsideScreen() {
        for (int[] s : new int[][] {{960, 540}, {640, 360}, {427, 240}, {1280, 720}}) {
            for (boolean kit : new boolean[] {false, true}) {
                DeployLayout.Result r = at(s[0], s[1], kit);
                List<Rect> blocks = List.of(
                        r.squads(), r.roles(), r.spawns(), r.chat(), r.mapColumn(), r.deployButton(), r.status());
                for (int i = 0; i < blocks.size(); i++) {
                    Rect a = blocks.get(i);
                    if (a.w() > 0) assertTrue(a.x() >= 0 && a.right() <= s[0] && a.bottom() <= s[1], "за экраном");
                    for (int j = i + 1; j < blocks.size(); j++)
                        assertFalse(overlap(a, blocks.get(j)), s[0] + "x" + s[1] + " " + i + "↔" + j);
                }
                assertFalse(overlap(r.tabs(), r.close()));
                assertFalse(overlap(r.top(), r.content()));
                if (kit) {
                    assertEquals(0, r.map().w());
                    assertFalse(overlap(r.loadout(), r.portrait()));
                } else {
                    assertEquals(0, r.loadout().w());
                }
            }
        }
    }

    @Test
    void narrowWindowTwoColumns() {
        // 854×480 при GUI 2 → 427×240: роли и точки · карта, отряды — по переключателю
        DeployLayout.Result r = at(427, 240, false);
        assertTrue(r.narrow());
        assertEquals(0, r.squads().w());
        DeployLayout.Result s = DeployLayout.compute(427, 240, 18, 130, 60, 158, 5, true, false, true);
        assertTrue(s.squads().w() > 0);
        assertEquals(0, s.roles().h());
    }

    @Test
    void chatGoesToSpawnsWhenShort() {
        // строки точек в одну строку текста (12 px, как Squad): чтобы точкам было что забирать, их 20
        DeployLayout.Result r = DeployLayout.compute(640, 300, 18, 130, 60, 158, 20, true, false, false);
        // мало высоты — чата нет, точки забирают остаток целыми строками
        assertEquals(0, r.chat().h());
        int rows = DeployLayout.spawnRowsIn(r.spawns().h());
        assertEquals(DeployLayout.spawnsHeight(rows), r.spawns().h());
        assertTrue(r.content().bottom() - r.spawns().bottom() < DeployLayout.SPAWN_ROW_H + DeployLayout.SPAWN_ROW_GAP);
    }

    @Test
    void spawnColumnWholeRowsAndAtLeastThree() {
        // 1920×1080 (плотный экран — GUI 2: 960×540), 1280×720 при GUI 2 (640×360), 2560×1440 (GUI 2: 1280×720)
        for (int[] s : new int[][] {{960, 540}, {640, 360}, {1280, 720}}) {
            DeployLayout.Result r = at(s[0], s[1], false);
            int rows = DeployLayout.spawnRowsIn(r.spawns().h());
            assertTrue(rows >= DeployLayout.SPAWN_ROWS_MIN, s[0] + "x" + s[1] + " строк точек " + rows);
            // высота — ровно под целые строки: нижняя строка не срезана краем (slot3: «ЗАБЛОКИРОВАН…» под краем)
            assertEquals(DeployLayout.spawnsHeight(rows), r.spawns().h(), s[0] + "x" + s[1]);
        }
        // минимальное окно — меньше, но тоже целые строки
        DeployLayout.Result n = at(427, 240, false);
        int rows = DeployLayout.spawnRowsIn(n.spawns().h());
        assertTrue(rows >= 1);
        assertEquals(DeployLayout.spawnsHeight(rows), n.spawns().h());
        // точек меньше трёх — колонка по их числу
        DeployLayout.Result one = DeployLayout.compute(960, 540, 18, 130, 60, 158, 1, true, false, false);
        assertEquals(DeployLayout.spawnsHeight(1), one.spawns().h());
    }

    /** Окна 854×480…3840×2160 при GUI 2 (экран K плотный: при GUI 3/4 рисуется в GUI 2). */
    private static final int[][] WINDOWS_GUI2 = {{427, 240}, {640, 360}, {960, 540}, {1280, 720}, {1920, 1080}};

    @Test
    void headerCenterIsCentredAndClearOfSides() {
        for (int[] s : WINDOWS_GUI2) {
            DeployLayout.Result r = at(s[0], s[1], false);
            assertTrue(Math.abs(r.center().centerX() - s[0] / 2) <= 1, "середина шапки не по центру " + s[0]);
            assertFalse(overlap(r.center(), r.side()));
            assertTrue(r.side().right() <= s[0] - GridGuide.margin(s[0]));
            // заголовок «ДЕПЛОЙ» ×2 (≈ 80 px) помещается левее середины
            assertTrue(r.center().x() - GridGuide.margin(s[0]) >= 80, "заголовку тесно " + s[0]);
        }
    }

    @Test
    void currentRoleSitsUnderSquadColumnLeftOfHint() {
        for (int[] s : WINDOWS_GUI2) {
            DeployLayout.Result r = at(s[0], s[1], false);
            assertEquals(r.content().x(), r.currentRole().x());
            assertEquals(r.deployButton().y(), r.currentRole().y());
            assertTrue(r.currentRole().right() < r.status().x(), "роль наезжает на подсказку " + s[0]);
            assertTrue(r.status().right() < r.deployButton().x());
            // «ТЕКУЩАЯ РОЛЬ │ ◇ Пулемётчик» ≈ 140 px — помещается и на минимальном окне
            assertTrue(
                    r.currentRole().w() >= 140,
                    "строке роли тесно: " + r.currentRole().w());
            if (!r.narrow())
                assertTrue(Math.abs(r.currentRole().w() - r.squads().w()) <= 1);
        }
    }

    @Test
    void squadRowIsFivePercentAndHoldsTwoLines() {
        assertEquals(27, DeployLayout.squadRowH(540, 9));
        assertEquals(54, DeployLayout.squadRowH(1080, 9));
        for (int[] s : WINDOWS_GUI2) {
            int rh = DeployLayout.squadRowH(s[1], 9);
            assertTrue(rh >= 2 * 9 + 6, "строка отряда ниже двух строк текста " + s[1]);
            assertTrue(rh >= Math.round(s[1] * 0.05) - 1);
            assertTrue(DeployLayout.memberRowH(s[1], 9) >= 9 + DeployLayout.ITEM + 5);
        }
    }

    @Test
    void squadNameNeverClipped() {
        // имя до 12 знаков (поле ввода): «Командование» ≈ 72 px, кнопка «Вступить» ≈ 50, «9/9» ≈ 17
        int lineH = 9;
        for (int[] s : WINDOWS_GUI2) {
            for (boolean squadsCol : new boolean[] {false, true}) {
                DeployLayout.Result r = DeployLayout.compute(s[0], s[1], 18, 130, 60, 158, 5, true, false, squadsCol);
                Rect list = r.squadList();
                if (list.w() <= 0) continue;
                Rect row = Rect.of(list.x(), list.y(), list.w(), DeployLayout.squadRowH(s[1], lineH));
                for (int nameW : new int[] {30, 72, 110}) {
                    var p = DeployLayout.squadRow(row, lineH, nameW, 17, 50, true);
                    int lines = p.mode() == DeployLayout.SquadRowMode.NAME_TWO_LINES ? 2 : 1;
                    assertTrue(
                            p.name().w() * lines >= nameW,
                            s[0] + "x" + s[1] + " имя " + nameW + " в "
                                    + p.name().w() + "×" + lines);
                    for (Rect a : List.of(p.badge(), p.name(), p.sub(), p.count(), p.lock(), p.action())) {
                        if (a.w() <= 0) continue;
                        assertTrue(a.x() >= row.x() && a.right() <= row.right(), "за строкой " + s[0]);
                        assertTrue(a.y() >= row.y() && a.bottom() <= row.bottom(), "ниже строки " + s[0]);
                    }
                    List<Rect> parts = List.of(p.badge(), p.name(), p.sub(), p.count(), p.lock(), p.action());
                    for (int i = 0; i < parts.size(); i++)
                        for (int j = i + 1; j < parts.size(); j++)
                            assertFalse(overlap(parts.get(i), parts.get(j)), s[0] + " части " + i + "↔" + j);
                }
            }
        }
    }

    @Test
    void footerIsOnlyTheButtonRow() {
        // у Squad внизу только кнопка: подсказка слева от неё в той же строке, без второй полосы
        for (int[] s : new int[][] {{960, 540}, {427, 240}}) {
            DeployLayout.Result r = at(s[0], s[1], false);
            assertEquals(DeployLayout.BUTTON_H, r.status().h());
            assertEquals(r.deployButton().y(), r.status().y());
            assertTrue(r.status().right() < r.deployButton().x());
            assertTrue(r.content().bottom() <= r.status().y());
        }
    }
}
