package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.match.FobPlacement.Verdict;
import com.pigeostudios.pwp.warfare.match.FobPlacement.Zone;
import java.util.List;
import org.junit.jupiter.api.Test;

class FobPlacementTest {
    // свой мейн — коробка 0..100 по X/Z, вражеский — цилиндр радиусом 50 с центром (1000, 0)
    private final List<Zone> zones =
            List.of(new Zone(true, false, 0, 0, 100, 100), new Zone(false, true, 950, -50, 1050, 50));

    @Test
    void insideOwnMainDenied() {
        assertEquals(Verdict.IN_OWN_MAIN, FobPlacement.check(50.5, 50.5, zones));
        assertEquals(Verdict.IN_OWN_MAIN, FobPlacement.check(100, 50, zones), "граница — тоже мейн");
    }

    @Test
    void nearOwnMainDeniedUntilBuffer() {
        assertEquals(Verdict.NEAR_OWN_MAIN, FobPlacement.check(110, 50, zones));
        assertEquals(Verdict.NEAR_OWN_MAIN, FobPlacement.check(100 + FobPlacement.OWN_MAIN_BUFFER - 1, 50, zones));
        assertEquals(Verdict.OK, FobPlacement.check(100 + FobPlacement.OWN_MAIN_BUFFER, 50, zones));
        // по диагонали от угла: 25 и 25 → ~35 блоков, дальше буфера
        assertEquals(Verdict.OK, FobPlacement.check(125, 125, zones));
    }

    @Test
    void enemyMainDeniedInsideOnly() {
        assertEquals(Verdict.IN_ENEMY_MAIN, FobPlacement.check(1000, 30, zones));
        // рядом с вражеским мейном (цилиндр) — можно: туда и так не дойти живым, а буфер — про свой мейн
        assertEquals(Verdict.OK, FobPlacement.check(1000, 60, zones));
        // цилиндр, а не коробка: угол описанного квадрата — снаружи
        assertEquals(Verdict.OK, FobPlacement.check(1045, 45, zones));
    }

    @Test
    void noZonesAllowed() {
        assertEquals(Verdict.OK, FobPlacement.check(0, 0, null));
        assertEquals(Verdict.OK, FobPlacement.check(0, 0, List.of()));
    }

    @Test
    void matesNeededLikeSquad() {
        assertEquals(1, FobPlacement.matesNeeded("officer", false));
        assertEquals(1, FobPlacement.matesNeeded(null, false));
        assertEquals(3, FobPlacement.matesNeeded("mechanic_officer", false));
        assertEquals(3, FobPlacement.matesNeeded("pilot_officer", false));
        assertEquals(0, FobPlacement.matesNeeded("pilot_officer", true));
    }
}
