package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.core.model.RankDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;

/** За матч перешагнули несколько порогов — положены все звания до уровня, по возрастанию. */
class RankDueTest {
    private static RankDefinition r(int id, int level) {
        RankDefinition d = new RankDefinition();
        d.rankId = id;
        d.levelRequired = level;
        return d;
    }

    @Test
    void allRanksUpToLevelInOrder() {
        List<RankDefinition> all = List.of(r(3, 20), r(1, 1), r(2, 10), r(4, 30));
        List<Integer> due = RankController.dueRanks(all, 25).stream().map(d -> d.rankId).toList();
        assertEquals(List.of(1, 2, 3), due);
        assertEquals(List.of(), RankController.dueRanks(all, 0));
    }
}
