package com.pwp.api.social;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Книга пати лобби ({@code docs/SOCIAL_PLAN.md} §1): кто с кем, лидер, код, приглашения, кто где. Живёт в памяти
 * лобби (матчи — на той же машине, им уходит файл {@code lobby_parties.json}). Решает сервер, клиент только просит.
 *
 * <p>Игроки — строки uuid; время — тики сервера ({@code GameClock.serverTicks}). Отказ — ключ lang
 * {@code pwp_core.party.deny.<код>}, успех — {@code null}. Каждое изменение поднимает {@link #revision()} — по нему
 * лобби понимает, что пора разослать состав и переписать файл матчам.
 */
public final class PartyBook {
    /** Размер пати — как отряд в Squad ({@code SquadPick.MAX_MEMBERS}; тест держит равенство). */
    public static final int MAX_SIZE = 9;
    /** Приглашение живёт 60 с. */
    public static final long INVITE_TTL_TICKS = 60L * 20L;
    /** Нет ни в лобби, ни в матче дольше — из пати исключается (10 мин). */
    public static final long OFFLINE_GRACE_TICKS = 10L * 60L * 20L;
    /** Лидер не на связи дольше — лидерство переходит дальше (60 с). */
    public static final long LEADER_GRACE_TICKS = 60L * 20L;

    public static final int CODE_LEN = 6;
    /** Без похожих знаков (O/0, I/1): код диктуют голосом и копируют из Discord. */
    public static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public static final String DENY = "pwp_core.party.deny.";

    /** Где участник. */
    public enum Presence {
        LOBBY,
        MATCH,
        OFFLINE
    }

    /** Участник пати. */
    public static final class Member {
        public final String id;
        public String name;
        public Presence presence = Presence.LOBBY;
        /** Тик, с которого «не в сети» (для {@link Presence#OFFLINE}). */
        public long offlineSince;

        Member(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** Пати: участники по порядку вступления, лидер — один из них. */
    public static final class Party {
        public final int id;
        public String code;
        public String leader;
        final LinkedHashMap<String, Member> members = new LinkedHashMap<>();

        Party(int id) {
            this.id = id;
        }

        public List<Member> members() {
            return List.copyOf(members.values());
        }

        public List<String> memberIds() {
            return List.copyOf(members.keySet());
        }

        public int size() {
            return members.size();
        }

        public boolean has(String id) {
            return members.containsKey(id);
        }

        public Member member(String id) {
            return members.get(id);
        }

        public boolean full(int max) {
            return members.size() >= max;
        }
    }

    /** Приглашение: в какую пати, кто позвал, до какого тика. */
    public record Invite(int partyId, String inviterName, long expiresAt) {
        public boolean expired(long now) {
            return now >= expiresAt;
        }

        public int secondsLeft(long now) {
            long t = expiresAt - now;
            return t <= 0 ? 0 : (int) ((t + 19) / 20);
        }
    }

    private final Map<Integer, Party> parties = new LinkedHashMap<>();
    private final Map<String, Integer> byMember = new HashMap<>();
    private final Map<String, Integer> byCode = new HashMap<>();
    private final Map<String, Invite> invites = new HashMap<>();
    private final Random random;
    private int nextId = 1;
    private int revision;
    /** Лимиты из настроек сообщества (docs/SOCIAL_PLAN.md §6.6); по умолчанию — константы выше. */
    private int maxSize = MAX_SIZE;

    private long inviteTtlTicks = INVITE_TTL_TICKS;
    private long offlineGraceTicks = OFFLINE_GRACE_TICKS;

    public PartyBook() {
        this(new Random());
    }

    /** Для тестов — предсказуемые коды. */
    public PartyBook(Random random) {
        this.random = random;
    }

    /**
     * Лимиты из настроек админа: размер (2…{@link #MAX_SIZE} — больше отряда пати не бывает), срок приглашения и
     * «не в сети» в тиках. Уже собранные пати сверх нового размера не режутся — новых не примут.
     */
    public synchronized void limits(int size, long inviteTicks, long offlineTicks) {
        maxSize = Math.max(2, Math.min(MAX_SIZE, size));
        inviteTtlTicks = Math.max(20, inviteTicks);
        offlineGraceTicks = Math.max(20, offlineTicks);
    }

    public synchronized int maxSize() {
        return maxSize;
    }

    // ───────────────────────────── чтение ─────────────────────────────

    public synchronized int revision() {
        return revision;
    }

    public synchronized Party partyOf(String id) {
        Integer pid = byMember.get(id);
        return pid == null ? null : parties.get(pid);
    }

    public synchronized Party party(int partyId) {
        return parties.get(partyId);
    }

    public synchronized Collection<Party> parties() {
        return List.copyOf(parties.values());
    }

    /** Живое приглашение игрока (истёкшее — null). */
    public synchronized Invite inviteOf(String id, long now) {
        Invite inv = invites.get(id);
        if (inv == null || inv.expired(now) || !parties.containsKey(inv.partyId())) return null;
        return inv;
    }

    public synchronized boolean isLeader(String id) {
        Party p = partyOf(id);
        return p != null && id.equals(p.leader);
    }

    // ───────────────────────────── действия ─────────────────────────────

    /** Создать пати (игрок — лидер). Уже в пати — отказ. */
    public synchronized String create(String id, String name) {
        if (byMember.containsKey(id)) return DENY + "already_in_party";
        Party p = new Party(nextId++);
        p.code = freshCode();
        byCode.put(p.code, p.id);
        p.leader = id;
        p.members.put(id, new Member(id, name));
        parties.put(p.id, p);
        byMember.put(id, p.id);
        invites.remove(id);
        changed();
        return null;
    }

    /**
     * Позвать игрока. Нет пати у зовущего — создаётся (кнопка «Позвать» на пустом месте сразу собирает пати).
     *
     * @param targetOnline приглашаемый в лобби
     * @param targetIsBot болванчик — пати не получает
     */
    public synchronized String invite(
            String inviterId,
            String inviterName,
            String targetId,
            boolean targetOnline,
            boolean targetIsBot,
            long now) {
        if (targetIsBot) return DENY + "bot";
        if (inviterId.equals(targetId)) return DENY + "self";
        if (!targetOnline) return DENY + "offline";
        Party p = partyOf(inviterId);
        if (p != null && !inviterId.equals(p.leader)) return DENY + "not_leader";
        if (p != null && p.has(targetId)) return DENY + "already_member";
        if (p != null && p.full(maxSize)) return DENY + "full";
        if (p != null) {
            Invite old = inviteOf(targetId, now);
            if (old != null && old.partyId() == p.id) return DENY + "already_sent";
        }
        if (p == null) {
            String err = create(inviterId, inviterName);
            if (err != null) return err;
            p = partyOf(inviterId);
        }
        invites.put(targetId, new Invite(p.id, inviterName, now + inviteTtlTicks));
        changed();
        return null;
    }

    /** Принять приглашение; был в другой пати — выходит из неё. */
    public synchronized String accept(String id, String name, long now) {
        Invite inv = inviteOf(id, now);
        invites.remove(id);
        if (inv == null) return DENY + "expired";
        Party p = parties.get(inv.partyId());
        if (p == null) return DENY + "gone";
        return joinParty(p, id, name);
    }

    public synchronized boolean decline(String id) {
        boolean had = invites.remove(id) != null;
        if (had) changed();
        return had;
    }

    /** Войти по коду (без приглашения). */
    public synchronized String joinByCode(String id, String name, String rawCode) {
        String code = normalizeCode(rawCode);
        if (code == null) return DENY + "bad_code";
        Integer pid = byCode.get(code);
        Party p = pid == null ? null : parties.get(pid);
        if (p == null) return DENY + "bad_code";
        return joinParty(p, id, name);
    }

    private String joinParty(Party p, String id, String name) {
        if (p.has(id)) return DENY + "already_member";
        if (p.full(maxSize)) return DENY + "full";
        Party old = partyOf(id);
        if (old != null) removeMember(old, id);
        p.members.put(id, new Member(id, name));
        byMember.put(id, p.id);
        invites.remove(id);
        changed();
        return null;
    }

    /** Выйти. Лидер уходит — лидерство дальше; последний — пати распускается. */
    public synchronized String leave(String id) {
        Party p = partyOf(id);
        if (p == null) return DENY + "no_party";
        removeMember(p, id);
        changed();
        return null;
    }

    public synchronized String kick(String leaderId, String targetId) {
        Party p = partyOf(leaderId);
        if (p == null) return DENY + "no_party";
        if (!leaderId.equals(p.leader)) return DENY + "not_leader";
        if (leaderId.equals(targetId)) return DENY + "self";
        if (!p.has(targetId)) return DENY + "not_member";
        removeMember(p, targetId);
        changed();
        return null;
    }

    public synchronized String promote(String leaderId, String targetId) {
        Party p = partyOf(leaderId);
        if (p == null) return DENY + "no_party";
        if (!leaderId.equals(p.leader)) return DENY + "not_leader";
        if (leaderId.equals(targetId)) return DENY + "self";
        if (!p.has(targetId)) return DENY + "not_member";
        p.leader = targetId;
        changed();
        return null;
    }

    /** Новый код (старый перестаёт работать). */
    public synchronized String newCode(String leaderId) {
        Party p = partyOf(leaderId);
        if (p == null) return DENY + "no_party";
        if (!leaderId.equals(p.leader)) return DENY + "not_leader";
        byCode.remove(p.code);
        p.code = freshCode();
        byCode.put(p.code, p.id);
        changed();
        return null;
    }

    public synchronized String disband(String leaderId) {
        Party p = partyOf(leaderId);
        if (p == null) return DENY + "no_party";
        if (!leaderId.equals(p.leader)) return DENY + "not_leader";
        for (String m : p.memberIds()) byMember.remove(m);
        drop(p);
        changed();
        return null;
    }

    /** Ник участника сменился (вход с другим ником) — обновить для показа. */
    public synchronized void rename(String id, String name) {
        Party p = partyOf(id);
        if (p == null || name == null) return;
        Member m = p.member(id);
        if (m != null && !name.equals(m.name)) {
            m.name = name;
            changed();
        }
    }

    /** Где сейчас игрок (лобби/матч/не в сети). Не в пати — ничего. */
    public synchronized void presence(String id, Presence where, long now) {
        Party p = partyOf(id);
        if (p == null) return;
        Member m = p.member(id);
        if (m == null || m.presence == where) return;
        if (where == Presence.OFFLINE) m.offlineSince = now;
        m.presence = where;
        changed();
    }

    /**
     * Раз в секунду: снять истёкшие приглашения, исключить давно пропавших, передать лидерство от пропавшего лидера.
     * Возвращает исключённых по таймауту (кому сказать «вы выбыли из пати» — их уже нет, это для журнала).
     */
    public synchronized List<String> tick(long now) {
        List<String> removed = new ArrayList<>();
        boolean dirty = invites.values().removeIf(i -> i.expired(now) || !parties.containsKey(i.partyId()));
        for (Party p : List.copyOf(parties.values())) {
            for (Member m : p.members()) {
                if (m.presence == Presence.OFFLINE && now - m.offlineSince >= offlineGraceTicks) {
                    removeMember(p, m.id);
                    removed.add(m.id);
                    dirty = true;
                }
            }
            if (!parties.containsKey(p.id)) continue;
            Member lead = p.member(p.leader);
            if (lead != null && lead.presence == Presence.OFFLINE && now - lead.offlineSince >= LEADER_GRACE_TICKS) {
                String next = nextLeader(p, p.leader);
                if (next != null) {
                    p.leader = next;
                    dirty = true;
                }
            }
        }
        if (dirty) changed();
        return removed;
    }

    // ───────────────────────────── код ─────────────────────────────

    /** Привести ввод к коду: верхний регистр, без пробелов и дефисов; не тот алфавит/длина — null. */
    public static String normalizeCode(String raw) {
        if (raw == null) return null;
        StringBuilder b = new StringBuilder();
        for (char c : raw.toUpperCase(Locale.ROOT).toCharArray()) {
            if (c == ' ' || c == '-' || c == '#') continue;
            if (CODE_ALPHABET.indexOf(c) < 0) return null;
            b.append(c);
        }
        return b.length() == CODE_LEN ? b.toString() : null;
    }

    private String freshCode() {
        for (int attempt = 0; ; attempt++) {
            StringBuilder b = new StringBuilder(CODE_LEN);
            for (int i = 0; i < CODE_LEN; i++) b.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            String c = b.toString();
            if (!byCode.containsKey(c) || attempt > 1000) return c;
        }
    }

    // ───────────────────────────── внутреннее ─────────────────────────────

    private void removeMember(Party p, String id) {
        p.members.remove(id);
        byMember.remove(id);
        if (p.members.isEmpty()) {
            drop(p);
            return;
        }
        if (id.equals(p.leader)) {
            String next = nextLeader(p, null);
            p.leader = next != null ? next : p.members.keySet().iterator().next();
        }
    }

    /** Следующий лидер: первый по порядку вступления, кто на связи (не {@code except}); никого — null. */
    private static String nextLeader(Party p, String except) {
        for (Member m : p.members.values()) {
            if (m.id.equals(except)) continue;
            if (m.presence != Presence.OFFLINE) return m.id;
        }
        return null;
    }

    private void drop(Party p) {
        parties.remove(p.id);
        byCode.remove(p.code);
        for (Iterator<Invite> it = invites.values().iterator(); it.hasNext(); ) {
            if (it.next().partyId() == p.id) it.remove();
        }
    }

    private void changed() {
        revision++;
    }
}
