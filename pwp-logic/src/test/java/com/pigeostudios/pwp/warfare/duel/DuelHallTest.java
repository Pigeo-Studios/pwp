package com.pigeostudios.pwp.warfare.duel;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Комнаты игроков, приглашения и арены: кто создаёт и меняет настройки, кто может войти, кулдауны приглашений, раздача
 * арен по очереди, уход и сдача.
 */
class DuelHallTest {
    private static final DuelRules.Settings OPEN = DuelRules.Settings.of(
            "Склад", DuelDesign.WAREHOUSE, 0L, "russia", "Rifleman", "usa", "Sniper", 2, 120, true);
    private static final DuelRules.Settings PRIVATE =
            DuelRules.Settings.of("", DuelDesign.RUINS, 0L, "russia", "Medic", "russia", "Medic", 1, 60, false);
    private static final String K = DuelRules.K;

    @Test
    void createJoinGetsArenaOwnerIsSideA() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", OPEN, true, 0));
        DuelHall.Room r = h.owned("a");
        assertNotNull(r);
        assertTrue(r.open());
        assertFalse(h.busy("a"), "хозяин пустой комнаты свободен");
        assertNull(h.join("b", r.id(), false, 1));
        assertSame(r, h.guestRoom("b"));
        assertTrue(h.busy("a") && h.busy("b"));
        List<DuelHall.Start> st = h.pump(2);
        assertEquals(1, st.size());
        assertSame(r, st.get(0).room());
        assertTrue(h.pump(3).isEmpty(), "бой уже идёт");
        assertEquals("a", r.match().a(), "хозяин — сторона A");
        assertEquals("b", r.match().b());
        assertEquals(OPEN, r.match().settings());
        assertEquals(r.slot(), h.arenaOf("b"));
        assertEquals(1, h.fights());
        assertSame(r, h.finish(r.slot()));
        assertNull(r.guest(), "соперник вышел, комната снова ждёт");
        assertNotNull(h.owned("a"));
        assertFalse(h.inArena("a"));
    }

    @Test
    void configureRulesAndEditing() {
        DuelHall h = new DuelHall(4);
        assertEquals(K + "no_kit", h.configure("a", OPEN, false, 0));
        assertEquals(
                K + "no_kit",
                h.configure("a", DuelRules.Settings.of("", null, 0L, "r", "k", "", "", 1, 60, true), true, 0));
        assertNull(h.configure("a", OPEN, true, 0));
        int id = h.owned("a").id();
        assertNull(h.configure("a", PRIVATE, true, 1), "свою меняет");
        assertEquals(id, h.owned("a").id(), "та же комната");
        assertEquals(DuelDesign.RUINS, h.owned("a").settings().design());
        assertEquals(1, h.rooms().size());
        // соперник в чужой комнате свою не заводит
        assertNull(h.configure("c", OPEN, true, 0));
        assertNull(h.join("d", h.owned("c").id(), false, 0));
        assertEquals(K + "busy_me", h.configure("d", OPEN, true, 1));
        // в бою настройки не меняются
        h.pump(2);
        assertEquals(K + "busy_me", h.configure("c", PRIVATE, true, 3));
        // лимит комнат
        DuelHall lim = new DuelHall(3);
        for (int i = 0; i < 3; i++) assertNull(lim.configure("p" + i, OPEN, true, 0));
        assertEquals(K + "too_many_rooms", lim.configure("extra", OPEN, true, 0), "слоты кончились");
        assertNotNull(lim.close("p1"));
        assertNull(lim.configure("extra", OPEN, true, 1));
        assertEquals(1, lim.owned("extra").slot(), "освободившийся слот — новой комнате");
    }

    @Test
    void joinDenials() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", PRIVATE, true, 0));
        int id = h.owned("a").id();
        assertEquals(K + "no_room", h.join("b", 999, false, 0));
        assertEquals(K + "own_room", h.join("a", id, false, 0));
        assertEquals(K + "private", h.join("b", id, false, 0), "закрытая — только по приглашению");
        assertNull(h.join("b", id, true, 0));
        assertEquals(K + "room_full", h.join("c", id, true, 0));
        assertEquals(K + "no_open_rooms", h.quickJoin("c", 0), "закрытую быстрый вход не берёт");
        assertNull(h.configure("e", OPEN, true, 0));
        assertNull(h.quickJoin("c", 1));
        assertEquals("e", h.guestRoom("c").owner());
        assertEquals(K + "busy_me", h.join("c", id, true, 1), "уже соперник в другой");
    }

    @Test
    void joiningAnotherClosesOwnEmptyRoom() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", OPEN, true, 0));
        assertNull(h.configure("b", OPEN, true, 0));
        int bRoom = h.owned("b").id();
        assertNull(h.invite("a", "b", true, 0), "хозяина пустой комнаты звать можно");
        assertNull(h.join("b", h.owned("a").id(), false, 1));
        assertNotNull(h.lastClosed());
        assertEquals(bRoom, h.lastClosed().id());
        assertNull(h.owned("b"));
        assertNull(h.outgoing("a", 1), "приглашение b снято — он уже здесь");
        // хозяин комнаты с соперником в чужую не идёт
        assertNull(h.configure("x", OPEN, true, 0));
        assertEquals(K + "busy_me", h.join("a", h.owned("x").id(), false, 2));
    }

    @Test
    void invitesAcceptDeclineCooldowns() {
        DuelHall h = new DuelHall(4);
        assertEquals(K + "no_room", h.invite("a", "b", true, 0));
        assertNull(h.configure("a", PRIVATE, true, 0));
        assertEquals(K + "self", h.invite("a", "a", true, 0));
        assertEquals(K + "offline", h.invite("a", "b", false, 0));
        h.setAccepting("b", false);
        assertEquals(K + "closed", h.invite("a", "b", true, 0));
        assertFalse(h.accepting("b"));
        h.setAccepting("b", true);
        assertNull(h.invite("a", "b", true, 0));
        assertEquals(K + "pending", h.invite("a", "b", true, 100));
        assertEquals(K + "too_fast", h.invite("a", "c", true, 10));
        assertEquals(1, h.incoming("b", 10).size());
        assertNotNull(h.decline("b", "a", 20));
        assertNull(h.decline("b", "a", 21));
        long t = 20 + DuelRules.CHALLENGE_GAP_TICKS;
        assertEquals(K + "cooldown", h.invite("a", "b", true, t));
        assertNull(h.invite("a", "c", true, t), "другого — можно");
        List<DuelHall.Invite> gone = h.expire(t + DuelRules.REQUEST_TICKS);
        assertEquals(1, gone.size());
        assertEquals(K + "expired", h.accept("c", "a", t + DuelRules.REQUEST_TICKS + 1));
        long later = t + DuelRules.REQUEST_TICKS + DuelRules.SAME_TARGET_TICKS;
        assertNull(h.invite("a", "c", true, later));
        assertNull(h.accept("c", "a", later + 1), "по приглашению — и в закрытую");
        assertEquals("c", h.owned("a").guest());
        assertEquals(K + "room_full", h.invite("a", "d", true, later + DuelRules.CHALLENGE_GAP_TICKS));
    }

    @Test
    void busyTargetCannotBeInvited() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", OPEN, true, 0));
        assertNull(h.join("b", h.owned("a").id(), false, 0));
        assertNull(h.configure("z", OPEN, true, 0));
        assertEquals(K + "busy_target", h.invite("z", "b", true, 1));
        assertEquals(K + "busy_target", h.invite("z", "a", true, 1), "у хозяина уже есть соперник");
    }

    @Test
    void everyRoomHasOwnSlotFightsRunTogether() {
        DuelHall h = new DuelHall(4);
        for (String o : new String[] {"a", "c", "e"}) assertNull(h.configure(o, OPEN, true, 0));
        java.util.Set<Integer> slots = new java.util.HashSet<>();
        for (DuelHall.Room r : h.rooms()) slots.add(r.slot());
        assertEquals(3, slots.size(), "слоты разные");
        assertNull(h.join("b", h.owned("a").id(), false, 1));
        assertNull(h.join("d", h.owned("c").id(), false, 1));
        assertEquals(2, h.pump(2).size(), "два боя разом, ждать арену не надо");
        assertSame(h.owned("c"), h.slotRoom(h.arenaOf("d")));
        assertNotNull(h.match(h.owned("a").slot()));
        assertNull(h.match(h.owned("e").slot()), "пустая комната не дерётся");
        assertNull(h.leaveAsGuest("b"), "в бою из комнаты не выйти — только сдаться");
    }

    @Test
    void quittingMidFightForfeitsBlocksAndClosesAfter() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", OPEN, true, 0));
        assertNull(h.join("b", h.owned("a").id(), false, 0));
        DuelMatch m = h.pump(1).get(0).room().match();
        DuelHall.Left l = h.leave("a", true, 10);
        assertEquals(DuelMatch.Event.RESULT, l.event());
        assertEquals("b", l.partner());
        assertEquals(DuelMatch.Side.B, m.winner());
        assertFalse(l.roomClosed(), "комната живёт до итога");
        assertTrue(h.quitBlockSeconds("a", 10) > 0);
        assertNull(h.finish(0).guest());
        assertNull(h.owned("a"), "после итога комната ушедшего хозяина закрыта");
        assertEquals(K + "quit_block", h.configure("a", OPEN, true, 20));
        long free = 10 + DuelRules.QUIT_BLOCK_TICKS;
        h.expire(free);
        assertNull(h.configure("a", OPEN, true, free));
        // сдался (не вышел) — без паузы, комната цела
        assertNull(h.join("b", h.owned("a").id(), false, free));
        h.pump(free);
        assertNotNull(h.leave("b", false, free + 1).event());
        assertEquals(0, h.quitBlockSeconds("b", free + 1));
        assertNotNull(h.owned("a"));
    }

    @Test
    void quittingOutsideFightClosesRoomAndFreesGuest() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", OPEN, true, 0));
        assertNull(h.configure("x", OPEN, true, 0));
        assertNull(h.join("b", h.owned("a").id(), false, 0));
        assertNull(h.invite("x", "c", true, 0));
        h.setAccepting("c", false);
        DuelHall.Left l = h.leave("a", true, 5);
        assertTrue(l.roomClosed());
        assertEquals("b", l.partner());
        assertNull(l.event());
        assertFalse(h.busy("b"));
        assertEquals(0, h.quitBlockSeconds("a", 5), "не дрался — паузы нет");
        h.leave("c", true, 5);
        assertNull(h.outgoing("x", 5), "приглашение ушедшему снято");
        assertTrue(h.accepting("c"), "вышел — выключатель сброшен");
        // соперник ушёл до боя — хозяин снова ждёт
        assertNull(h.join("d", h.owned("x").id(), false, 6));
        assertEquals("x", h.leave("d", true, 7).partner());
        assertTrue(h.owned("x").open());
    }

    @Test
    void closeOnlyWhenNotFighting() {
        DuelHall h = new DuelHall(4);
        assertNull(h.configure("a", OPEN, true, 0));
        assertNull(h.join("b", h.owned("a").id(), false, 0));
        DuelHall.Room r = h.close("a");
        assertEquals("b", r.guest(), "серверу — кому сказать");
        assertFalse(h.busy("b"));
        assertNull(h.configure("a", OPEN, true, 1));
        assertNull(h.join("b", h.owned("a").id(), false, 1));
        h.pump(2);
        assertNull(h.close("a"), "в бою не закрыть — только сдаться");
    }
}
