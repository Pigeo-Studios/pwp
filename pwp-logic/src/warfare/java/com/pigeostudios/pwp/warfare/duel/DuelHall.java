package com.pigeostudios.pwp.warfare.duel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Все дуэли лобби, как на UKN: игрок создаёт <b>комнату</b> со своими настройками ({@link DuelRules.Settings}: имя,
 * дизайн арены, кит стороны A и B, серия, время раунда, открытая или по приглашению) и ждёт соперника. У комнаты свой
 * <b>слот-арена</b> в мире ({@code LobbyRange.DUEL_SLOTS}, строится процедурно при создании). Соперник входит сам
 * (открытая комната, «Быстрый вход») или по приглашению хозяина — и бой ({@link DuelMatch}) сразу начинается на арене
 * комнаты. После дуэли соперник выходит, комната хозяина остаётся (реванш — позвать снова).
 *
 * <p>Игроки — строки (сервер даёт UUID), время — тики сервера. Здесь всё «можно ли» (ключи отказов — {@link
 * DuelRules#K}); сервер ({@code DuelService}) только исполняет и показывает.
 *
 * <ul>
 *   <li>Одна комната на хозяина; комнат не больше, чем слотов. Настройки меняются, пока нет боя.
 *   <li>Приглашение: от хозяина, живёт {@link DuelRules#REQUEST_TICKS}; между приглашениями —
 *       {@link DuelRules#CHALLENGE_GAP_TICKS}, тому же после отказа или тишины — {@link DuelRules#SAME_TARGET_TICKS}.
 *       Кто выключил «Принимать приглашения», того позвать нельзя (причина видна).
 *   <li>Вошёл в чужую комнату — своя пустая закрывается (две сразу не держат).
 *   <li>Ушёл с сервера посреди боя — поражение и {@link DuelRules#QUIT_BLOCK_TICKS} без новых дуэлей (Duelist).
 * </ul>
 */
public final class DuelHall {
    /** Комната игрока. */
    public static final class Room {
        private final int id;
        private final String owner;
        private final int slot;
        private DuelRules.Settings settings;
        private String guest;
        private DuelMatch match;
        /** Хозяин ушёл с сервера во время боя — закрыть после итога. */
        private boolean closing;

        Room(int id, String owner, int slot, DuelRules.Settings settings) {
            this.id = id;
            this.owner = owner;
            this.slot = slot;
            this.settings = settings;
        }

        public int id() {
            return id;
        }

        public String owner() {
            return owner;
        }

        /** Слот-арена комнаты в мире. */
        public int slot() {
            return slot;
        }

        public DuelRules.Settings settings() {
            return settings;
        }

        /** Соперник или null — ждём. */
        public String guest() {
            return guest;
        }

        public DuelMatch match() {
            return match;
        }

        public boolean open() {
            return guest == null;
        }

        public boolean fighting() {
            return match != null;
        }

        public boolean has(String p) {
            return owner.equals(p) || p.equals(guest);
        }
    }

    /** Приглашение хозяина комнаты {@code room}. */
    public record Invite(int room, String from, String to, long until) {
        public boolean expired(long now) {
            return now >= until;
        }

        public int secondsLeft(long now) {
            return DuelRules.secondsLeft(until, now);
        }
    }

    /** В комнате начат бой (на её слоте). */
    public record Start(Room room) {}

    /**
     * Что стало после ухода: комната, где он был, бывший партнёр (кому сказать), сданный бой и его событие.
     */
    public record Left(Room room, String partner, DuelMatch.Event event, boolean roomClosed) {}

    private final Room[] slots;
    private final Map<Integer, Room> rooms = new LinkedHashMap<>();
    private final Map<String, Invite> invites = new LinkedHashMap<>();
    private final Map<String, Long> nextInvite = new HashMap<>();
    private final Map<String, Long> sameTarget = new HashMap<>();
    private final Map<String, Long> quitBlock = new HashMap<>();
    private final Set<String> closed = new HashSet<>();
    private int nextId = 1;

    public DuelHall(int slots) {
        if (slots <= 0) throw new IllegalArgumentException("нужен хотя бы один слот");
        this.slots = new Room[slots];
    }

    // ================================================================ комната

    /**
     * Создать комнату или поменять настройки своей: причина отказа (ключ lang) или null.
     *
     * @param kitsKnown оба кита из настроек есть у сервера
     */
    public String configure(String owner, DuelRules.Settings s, boolean kitsKnown, long now) {
        String mine = quitDeny(owner, now);
        if (mine != null) return mine;
        Room own = owned(owner);
        if (own != null && own.fighting()) return DuelRules.K + "busy_me";
        if (own == null && guestRoom(owner) != null) return DuelRules.K + "busy_me";
        if (s == null || !s.hasKits() || !kitsKnown) return DuelRules.K + "no_kit";
        if (own != null) {
            own.settings = s;
            return null;
        }
        int slot = -1;
        for (int i = 0; i < slots.length && slot < 0; i++) if (slots[i] == null) slot = i;
        if (slot < 0) return DuelRules.K + "too_many_rooms";
        Room r = new Room(nextId++, owner, slot, s);
        rooms.put(r.id, r);
        slots[slot] = r;
        return null;
    }

    /**
     * Закрыть свою комнату (не в бою): соперник (если был) свободен — его вернуть серверу, приглашения сняты. Нет
     * комнаты — null.
     */
    public Room close(String owner) {
        Room r = owned(owner);
        if (r == null || r.fighting()) return null;
        remove(r);
        return r;
    }

    private void remove(Room r) {
        rooms.remove(r.id);
        if (slots[r.slot] == r) slots[r.slot] = null;
        dropRoomInvites(r.id);
    }

    /**
     * Войти в комнату {@code roomId}: причина отказа или null. По приглашению ({@code invited}) — и в закрытую. Своя
     * пустая комната при этом закрывается (её id — в {@link #lastClosed}).
     */
    public String join(String p, int roomId, boolean invited, long now) {
        Room r = rooms.get(roomId);
        if (r == null) return DuelRules.K + "no_room";
        if (r.owner.equals(p)) return DuelRules.K + "own_room";
        String mine = quitDeny(p, now);
        if (mine != null) return mine;
        if (guestRoom(p) != null) return DuelRules.K + "busy_me";
        Room own = owned(p);
        if (own != null && own.guest != null) return DuelRules.K + "busy_me";
        if (r.guest != null) return DuelRules.K + "room_full";
        if (!r.settings.open() && !invited) return DuelRules.K + "private";
        lastClosed = null;
        if (own != null) lastClosed = close(p);
        r.guest = p;
        invites.remove(r.owner);
        return null;
    }

    private Room lastClosed;

    /** Комната, закрытая последним {@link #join} (вошёл в чужую — своя пустая закрылась), или null. */
    public Room lastClosed() {
        return lastClosed;
    }

    /** «Быстрый вход»: первая открытая чужая комната без соперника; причина отказа или null. */
    public String quickJoin(String p, long now) {
        for (Room r : rooms.values())
            if (!r.owner.equals(p) && r.guest == null && r.settings.open()) return join(p, r.id, false, now);
        return DuelRules.K + "no_open_rooms";
    }

    /** Соперник выходит из комнаты, пока боя нет: хозяину сказать. Комната или null. */
    public Room leaveAsGuest(String p) {
        Room r = guestRoom(p);
        if (r == null || r.fighting()) return null;
        r.guest = null;
        return r;
    }

    // ================================================================ приглашения

    /**
     * Позвать {@code to} в свою комнату: причина отказа или null — приглашение записано (одно на хозяина: новое
     * заменяет старое).
     */
    public String invite(String from, String to, boolean targetOnline, long now) {
        if (from.equals(to)) return DuelRules.K + "self";
        if (!targetOnline) return DuelRules.K + "offline";
        Room r = owned(from);
        if (r == null) return DuelRules.K + "no_room";
        if (r.guest != null) return DuelRules.K + "room_full";
        if (busy(to)) return DuelRules.K + "busy_target";
        if (closed.contains(to)) return DuelRules.K + "closed";
        Invite cur = outgoing(from, now);
        if (cur != null && cur.to().equals(to)) return DuelRules.K + "pending";
        if (now < nextInvite.getOrDefault(from, Long.MIN_VALUE)) return DuelRules.K + "too_fast";
        if (now < sameTarget.getOrDefault(pairKey(from, to), Long.MIN_VALUE)) return DuelRules.K + "cooldown";
        invites.put(from, new Invite(r.id, from, to, now + DuelRules.REQUEST_TICKS));
        nextInvite.put(from, now + DuelRules.CHALLENGE_GAP_TICKS);
        return null;
    }

    /** Своё живое приглашение или null. */
    public Invite outgoing(String from, long now) {
        Invite i = invites.get(from);
        return i == null || i.expired(now) ? null : i;
    }

    /** Живые приглашения игроку, старые сначала. */
    public List<Invite> incoming(String to, long now) {
        List<Invite> out = new ArrayList<>();
        for (Invite i : invites.values()) if (i.to().equals(to) && !i.expired(now)) out.add(i);
        return out;
    }

    /** Принять приглашение {@code from}: войти в его комнату; причина отказа или null. */
    public String accept(String to, String from, long now) {
        Invite i = outgoing(from, now);
        if (i == null || !i.to().equals(to) || !rooms.containsKey(i.room())) return DuelRules.K + "expired";
        return join(to, i.room(), true, now);
    }

    /** Отказать: снятое приглашение (хозяину — «отказался») или null. */
    public Invite decline(String to, String from, long now) {
        Invite i = outgoing(from, now);
        if (i == null || !i.to().equals(to)) return null;
        invites.remove(from);
        sameTarget.put(pairKey(from, to), now + DuelRules.SAME_TARGET_TICKS);
        return i;
    }

    /** Отозвать своё приглашение; снятое или null. */
    public Invite cancelInvite(String from) {
        return invites.remove(from);
    }

    /** Истёкшие приглашения — снять (хозяину — «не ответил»); тому же — пауза. */
    public List<Invite> expire(long now) {
        List<Invite> out = new ArrayList<>();
        for (Iterator<Invite> it = invites.values().iterator(); it.hasNext(); ) {
            Invite i = it.next();
            if (!i.expired(now)) continue;
            it.remove();
            sameTarget.put(pairKey(i.from(), i.to()), now + DuelRules.SAME_TARGET_TICKS);
            out.add(i);
        }
        nextInvite.values().removeIf(t -> t <= now);
        sameTarget.values().removeIf(t -> t <= now);
        quitBlock.values().removeIf(t -> t <= now);
        return out;
    }

    /** Снять приглашения к игроку (он занят): снятые — хозяевам сказать. */
    public List<Invite> dropInvitesTo(String p) {
        List<Invite> out = new ArrayList<>();
        for (Iterator<Invite> it = invites.values().iterator(); it.hasNext(); ) {
            Invite i = it.next();
            if (!i.to().equals(p)) continue;
            it.remove();
            out.add(i);
        }
        return out;
    }

    private void dropRoomInvites(int roomId) {
        invites.values().removeIf(i -> i.room() == roomId);
    }

    // ================================================================ «принимать приглашения»

    public void setAccepting(String p, boolean on) {
        if (on) closed.remove(p);
        else closed.add(p);
    }

    public boolean accepting(String p) {
        return !closed.contains(p);
    }

    // ================================================================ бои

    /** Начать бой в комнатах, где собралась пара (у каждой свой слот — ждать некого). */
    public List<Start> pump(long now) {
        List<Start> out = new ArrayList<>();
        for (Room r : rooms.values()) {
            if (r.guest == null || r.match != null) continue;
            r.match = DuelMatch.start(r.owner, r.guest, r.settings, now);
            out.add(new Start(r));
        }
        return out;
    }

    /**
     * Бой в слоте кончился ({@link DuelMatch.Event#DONE}): соперник выходит, комната хозяина снова ждёт (или
     * закрывается, если хозяин ушёл). Комната или null.
     */
    public Room finish(int slot) {
        Room r = slots[slot];
        if (r == null) return null;
        r.match = null;
        r.guest = null;
        if (r.closing) remove(r);
        return r;
    }

    public int slotCount() {
        return slots.length;
    }

    /** Сколько боёв идёт. */
    public int fights() {
        int n = 0;
        for (Room r : rooms.values()) if (r.fighting()) n++;
        return n;
    }

    /** Бой в слоте или null. */
    public DuelMatch match(int slot) {
        Room r = slots[slot];
        return r == null ? null : r.match;
    }

    /** Комната слота или null. */
    public Room slotRoom(int slot) {
        return slots[slot];
    }

    /** Слот, где игрок дерётся, или −1. */
    public int arenaOf(String p) {
        for (Room r : rooms.values()) if (r.fighting() && r.has(p)) return r.slot;
        return -1;
    }

    public boolean inArena(String p) {
        return arenaOf(p) >= 0;
    }

    // ================================================================ поиск

    /** Комнаты по порядку создания. */
    public List<Room> rooms() {
        return new ArrayList<>(rooms.values());
    }

    public Room room(int id) {
        return rooms.get(id);
    }

    /** Комната, где игрок хозяин, или null. */
    public Room owned(String p) {
        for (Room r : rooms.values()) if (r.owner.equals(p)) return r;
        return null;
    }

    /** Комната, где игрок соперник, или null. */
    public Room guestRoom(String p) {
        for (Room r : rooms.values()) if (p.equals(r.guest)) return r;
        return null;
    }

    /** Комната игрока (хозяин или соперник) или null. */
    public Room roomOf(String p) {
        Room r = owned(p);
        return r != null ? r : guestRoom(p);
    }

    /** Занят: дерётся или пара уже собрана. Хозяин пустой комнаты — свободен. */
    public boolean busy(String p) {
        Room r = roomOf(p);
        return r != null && r.guest != null;
    }

    // ================================================================ уход

    /**
     * Игрок ушёл ({@code quit} — с сервера; иначе — сдался, вышел из арены, умер по-настоящему). Бой — сдан; ушедший с
     * сервера посреди боя получает паузу на новые дуэли. При {@code quit} ещё и: его комната закрывается (идёт бой —
     * после итога), из чужой он выходит, приглашения к нему и от него сняты.
     */
    public Left leave(String p, boolean quit, long now) {
        Room r = roomOf(p);
        DuelMatch.Event ev = null;
        String partner = null;
        boolean roomClosed = false;
        if (r != null) {
            partner = r.owner.equals(p) ? r.guest : r.owner;
            if (r.fighting()) {
                ev = r.match.forfeit(p, now);
                if (ev != null && quit) quitBlock.put(p, now + DuelRules.QUIT_BLOCK_TICKS);
                if (quit && r.owner.equals(p)) r.closing = true;
            } else if (quit) {
                if (r.owner.equals(p)) {
                    remove(r);
                    roomClosed = true;
                } else {
                    r.guest = null;
                }
            }
        }
        if (quit) {
            invites.remove(p);
            dropInvitesTo(p);
            closed.remove(p);
        }
        return new Left(r, partner, ev, roomClosed);
    }

    /** Сколько секунд игрок ещё не может начать дуэль после ухода с сервера (0 — может). */
    public int quitBlockSeconds(String p, long now) {
        return DuelRules.secondsLeft(quitBlock.getOrDefault(p, now), now);
    }

    private String quitDeny(String p, long now) {
        return now < quitBlock.getOrDefault(p, Long.MIN_VALUE) ? DuelRules.K + "quit_block" : null;
    }

    private static String pairKey(String from, String to) {
        return from + "\n" + to;
    }
}
