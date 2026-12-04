package com.pwp.coreclient.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import java.util.List;
import org.junit.jupiter.api.Test;

class CaseReelTest {
    static final List<CaseOdds.Entry> CASE = List.of(
            new CaseOdds.Entry("a", CaseGrade.CONSUMER, 100),
            new CaseOdds.Entry("b", CaseGrade.MILSPEC, 100),
            new CaseOdds.Entry("star", CaseGrade.EXTRAORDINARY, 100));

    @Test
    void winnerSitsOnWinIndexAndSeedIsStable() {
        CaseOdds.Entry win = CASE.get(2);
        List<CaseOdds.Entry> a = CaseReel.build(CASE, win, 7);
        List<CaseOdds.Entry> b = CaseReel.build(CASE, win, 7);
        assertEquals(CaseReel.LENGTH, a.size());
        assertSame(win, a.get(CaseReel.WIN_INDEX));
        assertEquals(a, b, "то же зерно — та же лента");
        long cheap = a.stream().filter(e -> e.grade() == CaseGrade.CONSUMER).count();
        assertTrue(cheap > 25, "лента в основном из дешёвого, как и шансы");
    }

    @Test
    void motionStartsFastEndsOnWinnerTile() {
        assertEquals(0, CaseReel.progress(0), 1e-12);
        assertEquals(1, CaseReel.progress(1), 1e-12);
        assertTrue(CaseReel.progress(0.25) > 0.6, "быстрое начало");
        for (long seed = 0; seed < 200; seed++) {
            double j = CaseReel.landJitter(seed);
            assertTrue(Math.abs(j) <= 0.4);
            assertEquals(CaseReel.WIN_INDEX, CaseReel.tileAt(CaseReel.offset(1, seed)));
        }
        assertEquals(0, CaseReel.tileAt(CaseReel.offset(0, 3)));
    }
}
