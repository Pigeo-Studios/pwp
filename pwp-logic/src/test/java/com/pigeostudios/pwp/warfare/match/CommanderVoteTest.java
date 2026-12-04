package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.match.CommanderVote.Result;
import org.junit.jupiter.api.Test;

class CommanderVoteTest {
    @Test
    void artilleryStartsOnCooldown() {
        CommanderRules.Cooldowns c = new CommanderRules.Cooldowns();
        c.arm("BLUE", CommanderRules.Ability.ARTILLERY, 100L, CommanderRules.artilleryStartTicks("aas"));
        assertEquals(CommanderRules.ARTILLERY_START_TICKS, c.remaining("BLUE", CommanderRules.Ability.ARTILLERY, 100L));
        assertEquals(0, c.remaining("RED", CommanderRules.Ability.ARTILLERY, 100L));
        assertEquals(CommanderRules.ARTILLERY_START_SMALL_TICKS, CommanderRules.artilleryStartTicks("micro"));
        assertEquals(0, CommanderRules.artilleryStartTicks("warmup"));
    }

    @Test
    void aloneBecomesCommander() {
        assertEquals(Result.WIN, CommanderVote.decide(0, 0, 0, false));
    }

    @Test
    void majorityDecidesEarly() {
        assertEquals(Result.WIN, CommanderVote.decide(3, 2, 0, false));
        assertEquals(Result.FAIL, CommanderVote.decide(3, 0, 2, false));
        assertEquals(Result.PENDING, CommanderVote.decide(3, 1, 0, false));
        assertEquals(Result.PENDING, CommanderVote.decide(2, 1, 1, false));
    }

    @Test
    void timeoutPassesUnlessMoreNo() {
        assertEquals(Result.WIN, CommanderVote.decide(4, 0, 0, true));
        assertEquals(Result.WIN, CommanderVote.decide(4, 1, 1, true));
        assertEquals(Result.FAIL, CommanderVote.decide(4, 0, 1, true));
    }
}
