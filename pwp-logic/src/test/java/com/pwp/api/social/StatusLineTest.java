package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.StatusLine.Info;
import com.pwp.api.social.StatusLine.Word;
import com.pwp.api.social.WhereNow.Status;
import com.pwp.api.social.WhereNow.Viewer;
import org.junit.jupiter.api.Test;

/** Волна 3Б, M: одна строка статуса с тегами; чужим — не больше, чем разрешает WhereNow. */
class StatusLineTest {
    private static final StatusLine.Words RU = StatusLine.table("ru");

    @Test
    void closeSeesPlaceMapModePartyAndLfg() {
        Info me = new Info(Status.MATCH, "Фаллуджа", "Наступление", 2, 5, false);
        assertEquals(
                "В бою · Фаллуджа · Наступление · В пати 2/5", StatusLine.line(StatusLine.seen(me, Viewer.CLOSE), RU));
        Info lobby = new Info(Status.LOBBY, "", "", 0, 0, true);
        assertEquals("В лобби · Ищу пати", StatusLine.line(StatusLine.seen(lobby, Viewer.CLOSE), RU));
        assertEquals("В лаунчере", StatusLine.line(new Info(Status.LAUNCHER, "x", "y", 0, 0, false), RU));
    }

    @Test
    void otherSeesOnlyOnlineAndLfg() {
        Info inMatch = new Info(Status.MATCH, "Фаллуджа", "Наступление", 3, 9, true);
        Info seen = StatusLine.seen(inMatch, Viewer.OTHER);
        assertEquals("В сети · Ищу пати", StatusLine.line(seen, RU));
        assertEquals("", seen.map());
        assertEquals(0, seen.partySize());
        Info off = StatusLine.seen(new Info(Status.OFFLINE, "", "", 0, 0, true), Viewer.OTHER);
        assertEquals("Не в сети", StatusLine.line(off, RU));
        assertFalse(off.lfg());
    }

    @Test
    void discordHasNoPartyTextAndNoSide() {
        Info me = new Info(Status.MATCH, "Фаллуджа", "Наступление", 2, 5, true);
        assertEquals("В бою · Фаллуджа · Наступление · Ищу пати", StatusLine.discordState(me, RU));
        assertEquals("[ABC] Ranger ✓", StatusLine.name("ABC", "Ranger", true));
        assertEquals("Ranger", StatusLine.name("", "Ranger", false));
    }

    @Test
    void lfgDropsInPartyOrOffline() {
        assertTrue(StatusLine.keepLfg(true, Status.SITE, false));
        assertFalse(StatusLine.keepLfg(true, Status.LOBBY, true));
        assertFalse(StatusLine.keepLfg(true, Status.OFFLINE, false));
        assertFalse(StatusLine.keepLfg(false, Status.LOBBY, false));
    }

    @Test
    void tableHasEveryWordInEveryLanguage() {
        for (Word w : Word.values()) {
            assertEquals(StatusLine.LANGS.size(), StatusLine.WORDS.get(w).size(), w.name());
            for (String s : StatusLine.WORDS.get(w)) assertFalse(s.isBlank(), w.name());
        }
        assertEquals("In a party 1/9", StatusLine.table("en").get(Word.PARTY, 1, 9));
        assertEquals("Шукаю паті", StatusLine.table("uk").get(Word.LFG));
        assertEquals("В сети", StatusLine.table("??").get(Word.ONLINE));
    }
}
