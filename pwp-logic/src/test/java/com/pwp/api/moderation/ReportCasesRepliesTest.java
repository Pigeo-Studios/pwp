package com.pwp.api.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Готовые ответы F6 «Обращения»: свои наборы жалобе и просьбе о помощи. */
class ReportCasesRepliesTest {

    @Test
    void reportHasVerdictsProofEscalationAndBug() {
        List<Integer> r = ReportCases.replyTemplates(false);
        // наказан, не подтвердилось, доказательства, передано старшему, баг
        assertTrue(r.containsAll(List.of(2, 3, 6, 7, 8)));
        assertEquals(1, r.get(0), "первым — «смотрю, подождите»");
    }

    @Test
    void helpHasNoPunishmentOrProof() {
        List<Integer> h = ReportCases.replyTemplates(true);
        assertFalse(h.contains(2));
        assertFalse(h.contains(3));
        assertFalse(h.contains(6));
        assertTrue(h.containsAll(List.of(1, 9, 7, 8)));
    }

    @Test
    void numbersAreUniqueAndKnown() {
        for (boolean help : new boolean[] {false, true}) {
            List<Integer> l = ReportCases.replyTemplates(help);
            assertEquals(l.size(), new HashSet<>(l).size());
            for (int n : l) assertTrue(n >= 1 && n <= 9, "нет ключа pwp_core.ticket.template." + n);
        }
    }
}
