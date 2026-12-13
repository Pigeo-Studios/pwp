package com.pwp.api.social;

import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialMenu.Presence;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Один список людей «Сообщества / Главная» (вариант B, {@code docs/ui-mocks/community.md}): пати, клан в сети, друзья,
 * недавние. Один человек — одна строка: сведения из всех источников сливаются по uuid (друг и соклановец в пати — это
 * одна строка в «Пати» с меню друга и клана), строка встаёт в первую подходящую группу по порядку групп.
 *
 * <p>Это только показ: что можно сделать с человеком, решает {@link SocialMenu} по {@link Person#target()}, а сервер
 * проверяет каждое действие сам.
 */
public final class SocialRoster {
    private SocialRoster() {}

    /** Недавних соратников на «Главной» не больше этого — остальное в разделе «Друзья». */
    public static final int RECENT_MAX = 5;

    /** Группы в порядке показа (и приоритета: человек встаёт в первую подходящую). */
    public enum Group {
        PARTY,
        CLAN,
        FRIENDS,
        RECENT
    }

    /**
     * Человек со слитыми сведениями.
     *
     * @param presence где он; {@code null} — неизвестно (старый core не прислал статус соклановца)
     * @param map карта, если в бою (id), иначе пусто
     * @param lastSeen когда был в сети (мс, 0 — неизвестно) — порядок «не в сети»
     */
    public record Person(
            String uuid,
            String name,
            Presence presence,
            String map,
            long lastSeen,
            boolean me,
            boolean inMyParty,
            boolean partyLeader,
            boolean friend,
            boolean friendRequestSent,
            Role clanRole,
            boolean recruit,
            boolean clanMuted,
            boolean blockedByMe) {
        public boolean online() {
            return presence != null && presence != Presence.OFFLINE;
        }

        /** Где он для меню: неизвестно — как «не в сети» (ничего не обещаем). */
        public Presence presenceOrOffline() {
            return presence == null ? Presence.OFFLINE : presence;
        }

        /**
         * Цель для {@link SocialMenu#menuFor}. Сервер и место в чужом матче клиенту неизвестны: «К нему» показываем,
         * проверит сервер; чужие пати и кланы клиент не видит — их пункты не показываются.
         */
        public SocialMenu.Target target() {
            return new SocialMenu.Target(
                    me,
                    presenceOrOffline(),
                    false,
                    true,
                    friend,
                    friendRequestSent,
                    inMyParty,
                    false,
                    clanRole,
                    false,
                    recruit,
                    clanMuted,
                    blockedByMe,
                    false,
                    false);
        }
    }

    /** Строка списка. */
    public record Row(Group group, Person person) {}

    /** Сборщик: источники в любом порядке, повторы сливаются. */
    public static final class Builder {
        private final Map<String, Acc> people = new LinkedHashMap<>();
        private final Set<String> recent = new HashSet<>();
        private final List<String> recentOrder = new ArrayList<>();
        private String me = "";

        public Builder me(String uuid) {
            me = key(uuid);
            return this;
        }

        public Builder party(String uuid, String name, Presence presence, boolean leader) {
            Acc a = acc(uuid, name);
            if (a == null) return this;
            a.inParty = true;
            a.partyLeader = leader;
            a.see(presence, "", 0);
            return this;
        }

        public Builder clan(
                String uuid, String name, Role role, boolean recruit, boolean muted, Presence presence, String map) {
            Acc a = acc(uuid, name);
            if (a == null) return this;
            a.clanRole = role == null ? Role.MEMBER : role;
            a.recruit = recruit;
            a.muted = muted;
            a.see(presence, map, 0);
            return this;
        }

        public Builder friend(String uuid, String name, Presence presence, String map, long lastSeen) {
            Acc a = acc(uuid, name);
            if (a == null) return this;
            a.friend = true;
            a.see(presence, map, lastSeen);
            return this;
        }

        public Builder recent(String uuid, String name) {
            Acc a = acc(uuid, name);
            if (a == null) return this;
            if (recent.add(a.uuid)) recentOrder.add(a.uuid);
            return this;
        }

        public Builder requestSent(String uuid) {
            Acc a = people.get(key(uuid));
            if (a != null) a.requestSent = true;
            return this;
        }

        public Builder blocked(String uuid) {
            Acc a = people.get(key(uuid));
            if (a != null) a.blocked = true;
            return this;
        }

        public List<Row> build() {
            List<Row> out = new ArrayList<>();
            Set<String> placed = new HashSet<>();
            // пати: глава первым, дальше по имени; себя показываем — видно, что ты в пати
            List<Person> party = new ArrayList<>();
            for (Acc a : people.values()) if (a.inParty) party.add(a.person(me));
            party.sort(Comparator.comparing((Person p) -> !p.partyLeader()).thenComparing(SocialRoster::byName));
            add(out, placed, Group.PARTY, party);

            // клан в сети: только с известным статусом и онлайн; в лобби — первыми (их можно позвать)
            List<Person> clan = new ArrayList<>();
            for (Acc a : people.values()) {
                if (a.clanRole == null || a.blocked || placed.contains(a.uuid) || a.uuid.equals(me)) continue;
                Person p = a.person(me);
                if (p.online()) clan.add(p);
            }
            clan.sort(Comparator.comparingInt(SocialRoster::presenceOrder).thenComparing(SocialRoster::byName));
            add(out, placed, Group.CLAN, clan);

            // друзья: в лобби, в бою, потом не в сети — кто был недавно, выше
            List<Person> friends = new ArrayList<>();
            for (Acc a : people.values()) {
                if (!a.friend || a.blocked || placed.contains(a.uuid) || a.uuid.equals(me)) continue;
                friends.add(a.person(me));
            }
            friends.sort(Comparator.comparingInt(SocialRoster::presenceOrder)
                    .thenComparing(Comparator.comparingLong(Person::lastSeen).reversed())
                    .thenComparing(SocialRoster::byName));
            add(out, placed, Group.FRIENDS, friends);

            // недавние: в порядке прихода, без уже показанных
            List<Person> rec = new ArrayList<>();
            for (String u : recentOrder) {
                if (rec.size() >= RECENT_MAX) break;
                Acc a = people.get(u);
                if (a == null || a.blocked || placed.contains(u) || u.equals(me)) continue;
                rec.add(a.person(me));
            }
            add(out, placed, Group.RECENT, rec);
            return out;
        }

        private static void add(List<Row> out, Set<String> placed, Group g, List<Person> ps) {
            for (Person p : ps) {
                if (placed.add(p.uuid())) out.add(new Row(g, p));
            }
        }

        private Acc acc(String uuid, String name) {
            String k = key(uuid);
            if (k.isEmpty()) return null;
            Acc a = people.computeIfAbsent(k, Acc::new);
            if ((a.name == null || a.name.isEmpty()) && name != null) a.name = name;
            return a;
        }
    }

    /** Сколько строк в группе. */
    public static int count(List<Row> rows, Group g) {
        int n = 0;
        for (Row r : rows) if (r.group() == g) n++;
        return n;
    }

    private static int presenceOrder(Person p) {
        if (p.presence() == Presence.LOBBY) return 0;
        if (p.presence() == Presence.MATCH) return 1;
        if (p.presence() == Presence.LAUNCHER || p.presence() == Presence.SITE) return 2;
        return 3;
    }

    private static String byName(Person p) {
        return p.name() == null ? "" : p.name().toLowerCase(Locale.ROOT);
    }

    private static String key(String uuid) {
        return uuid == null ? "" : uuid.trim().toLowerCase(Locale.ROOT);
    }

    private static final class Acc {
        final String uuid;
        String name;
        Presence presence;
        String map = "";
        long lastSeen;
        boolean inParty;
        boolean partyLeader;
        boolean friend;
        boolean requestSent;
        Role clanRole;
        boolean recruit;
        boolean muted;
        boolean blocked;

        Acc(String uuid) {
            this.uuid = uuid;
        }

        /** Сведения о том, где он: онлайн из любого источника важнее «не в сети», бой с картой — важнее лобби. */
        void see(Presence p, String m, long seen) {
            if (seen > lastSeen) lastSeen = seen;
            if (p == null) return;
            if (rank(p) > rank(presence)) {
                presence = p;
                map = p == Presence.MATCH && m != null ? m : "";
            } else if (p == Presence.MATCH && presence == Presence.MATCH && map.isEmpty() && m != null) {
                map = m;
            }
        }

        private static int rank(Presence p) {
            if (p == null) return -1;
            return switch (p) {
                case OFFLINE -> 0;
                case SITE -> 1; // вне игры — слабее игры (WhereNow: игра важнее приложения)
                case LAUNCHER -> 2;
                case LOBBY -> 3;
                case MATCH -> 4;
            };
        }

        Person person(String me) {
            return new Person(
                    uuid,
                    name == null ? "" : name,
                    presence,
                    map,
                    lastSeen,
                    uuid.equals(me),
                    inParty,
                    partyLeader,
                    friend,
                    requestSent,
                    clanRole,
                    recruit,
                    muted,
                    blocked);
        }
    }
}
