package com.pwp.api.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ChatChannelTest {
    @Test
    void tabCyclesOnlyAvailableChannels() {
        List<ChatChannel> fight = ChatChannel.selectable(true, true, true);
        assertEquals(List.of(ChatChannel.ALL, ChatChannel.TEAM, ChatChannel.SQUAD, ChatChannel.CLAN), fight);
        assertEquals(ChatChannel.SQUAD, ChatChannel.next(ChatChannel.TEAM, fight));
        assertEquals(ChatChannel.ALL, ChatChannel.next(ChatChannel.CLAN, fight));
        // лобби без клана — только «все»
        List<ChatChannel> lobby = ChatChannel.selectable(false, false, false);
        assertEquals(List.of(ChatChannel.ALL), lobby);
        assertEquals(ChatChannel.ALL, ChatChannel.next(ChatChannel.ALL, lobby));
        // без отряда отряд пропускается
        assertEquals(ChatChannel.CLAN, ChatChannel.next(ChatChannel.TEAM, ChatChannel.selectable(true, false, true)));
    }

    @Test
    void defaultIsTeamInFightAndFallsBackWhenChannelGone() {
        assertEquals(ChatChannel.TEAM, ChatChannel.byDefault(true));
        assertEquals(ChatChannel.ALL, ChatChannel.byDefault(false));
        assertEquals(ChatChannel.TEAM, ChatChannel.effective(ChatChannel.SQUAD, true, false, false));
        assertEquals(ChatChannel.ALL, ChatChannel.effective(ChatChannel.TEAM, false, false, false));
        assertEquals(ChatChannel.CLAN, ChatChannel.effective(ChatChannel.CLAN, false, false, true));
        assertEquals(ChatChannel.TEAM, ChatChannel.effective(ChatChannel.DM_IN, true, true, true));
    }

    @Test
    void partyChannelInLobbyBetweenSquadAndClan() {
        List<ChatChannel> lobby = ChatChannel.selectable(false, false, true, true);
        assertEquals(List.of(ChatChannel.ALL, ChatChannel.PARTY, ChatChannel.CLAN), lobby);
        assertEquals(ChatChannel.PARTY, ChatChannel.next(ChatChannel.ALL, lobby));
        assertTrue(ChatChannel.PARTY.selectable());
        // вышел из пати — пишем «всем»
        assertEquals(ChatChannel.ALL, ChatChannel.effective(ChatChannel.PARTY, false, false, false, false));
        assertEquals(ChatChannel.PARTY, ChatChannel.effective(ChatChannel.PARTY, false, false, true, false));
        // номер на проводе — в конец, старые не сдвинулись
        assertEquals(ChatChannel.STAFF.ordinal() + 1, ChatChannel.PARTY.ordinal());
        assertEquals(ChatChannel.PARTY, ChatChannel.byId(ChatChannel.PARTY.ordinal()));
    }

    @Test
    void tabIsVanillaForCommands() {
        assertFalse(ChatChannel.tabSwitches("/msg Alpha"));
        assertFalse(ChatChannel.tabSwitches("  /tp"));
        assertTrue(ChatChannel.tabSwitches("привет"));
        assertTrue(ChatChannel.tabSwitches(""));
    }

    @Test
    void wireIdsAreStable() {
        // номер канала идёт в пакет: порядок не меняется, новые — в конец
        assertEquals(0, ChatChannel.ALL.ordinal());
        assertEquals(3, ChatChannel.CLAN.ordinal());
        assertEquals(6, ChatChannel.STAFF.ordinal());
        assertEquals(ChatChannel.ALL, ChatChannel.byId(99));
    }

    @Test
    void mentionsWholeNickOnly() {
        assertTrue(ChatMentions.mentions("@alpha сюда", "Alpha"));
        assertTrue(ChatMentions.mentions("медик, @Alpha!", "Alpha"));
        assertFalse(ChatMentions.mentions("@Alpha2 сюда", "Alpha"));
        assertFalse(ChatMentions.mentions("mail@Alpha", "Alpha"));
        assertFalse(ChatMentions.mentions("Alpha без собачки", "Alpha"));
        assertFalse(ChatMentions.mentions("@", ""));
    }
}
