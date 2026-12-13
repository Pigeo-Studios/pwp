package com.pwp.api.social;

import com.pwp.api.social.ClanRules.Role;
import java.util.ArrayList;
import java.util.List;

/**
 * Меню действий над игроком — одно для всех списков «Сообщества» ({@code docs/CLAN_PARTY_STYLE_PLAN.md} §3.3): друзья,
 * пати, клан, турнир, «Недавние», табло лобби. Те же пункты в том же порядке, где бы ни стояла строка; блок в любую
 * сторону убирает связь одним правилом. Это только показ: сервер проверяет каждое действие сам ({@code PartyBook},
 * {@code FriendRules}, {@link ClanPermissions}). Причина серого пункта — lang {@code pwp_core.social.menu.deny.<код>}.
 *
 * <p>Группы по порядку: связь → пати → друзья → клан → прочее.
 */
public final class SocialMenu {
    private SocialMenu() {}

    /** Пункт меню. Имена — ключи lang {@code pwp_core.social.menu.<имя в нижнем регистре>}. */
    public enum Item {
        MESSAGE,
        PROFILE,
        JOIN_GAME,
        PARTY_INVITE,
        PARTY_REQUEST,
        PARTY_PROMOTE,
        PARTY_KICK,
        FRIEND_ADD,
        FRIEND_REMOVE,
        CLAN_INVITE,
        /** Действие над соклановцем из {@link ClanPermissions#menuFor} (повысить, понизить, мут, исключить, главу). */
        CLAN_ACTION,
        REPORT,
        BLOCK,
        UNBLOCK
    }

    /** Где стоит строка — от этого зависит главное действие (двойной клик). */
    public enum Section {
        FRIENDS,
        PARTY,
        CLAN,
        RECENT,
        TOURNAMENT,
        LOBBY
    }

    /** Где игрок сейчас ({@code WhereNow}: лаунчер и сайт — в сети вне игры, звать можно, «к нему» — нельзя). */
    public enum Presence {
        LOBBY,
        MATCH,
        OFFLINE,
        LAUNCHER,
        SITE
    }

    /** Пункт: действие, можно ли, код причины (null — можно), пункт клана для {@link Item#CLAN_ACTION}. */
    public record Entry(Item item, boolean enabled, String reason, ClanPermissions.MenuItem clan) {
        static Entry on(Item item) {
            return new Entry(item, true, null, null);
        }

        static Entry off(Item item, String reason) {
            return new Entry(item, false, reason, null);
        }
    }

    /**
     * Кто смотрит.
     *
     * @param inParty в пати
     * @param partyLeader лидер своей пати
     * @param partyFull своя пати полна
     * @param clanRole роль в клане (null — не в клане)
     * @param clanFull в клане нет мест
     * @param dmEnabled сервер разрешает личные сообщения ({@link SocialConfig#DIRECT_MESSAGES})
     */
    public record Viewer(
            boolean inParty,
            boolean partyLeader,
            boolean partyFull,
            Role clanRole,
            boolean clanFull,
            boolean dmEnabled) {
        public static final Viewer ALONE = new Viewer(false, false, false, null, false, true);
    }

    /**
     * Про кого меню.
     *
     * @param self это сам смотрящий
     * @param presence где он
     * @param sameServer он на том же сервере, что и смотрящий («К нему» не нужно)
     * @param matchHasSlots в его матче есть место (для «К нему»)
     * @param friend друг
     * @param friendRequestSent смотрящий уже отправил ему заявку в друзья
     * @param inMyParty в пати смотрящего
     * @param inOtherParty в чужой пати
     * @param clanRole его роль в клане смотрящего (null — не в клане смотрящего)
     * @param inOtherClan в другом клане
     * @param recruit новобранец клана ({@link ClanRules#isRecruit})
     * @param clanMuted заглушён в чате клана
     * @param blockedByMe смотрящий его заблокировал
     * @param blocksMe он заблокировал смотрящего (не раскрываем: связь просто пропадает, как у оффлайна)
     * @param bot болванчик (в пати, друзья и клан не зовутся — {@code Bots})
     */
    public record Target(
            boolean self,
            Presence presence,
            boolean sameServer,
            boolean matchHasSlots,
            boolean friend,
            boolean friendRequestSent,
            boolean inMyParty,
            boolean inOtherParty,
            Role clanRole,
            boolean inOtherClan,
            boolean recruit,
            boolean clanMuted,
            boolean blockedByMe,
            boolean blocksMe,
            boolean bot) {}

    /** Меню над игроком {@code t} для смотрящего {@code v}. Себе — только профиль. */
    public static List<Entry> menuFor(Viewer v, Target t, ClanPermissions.Capacity cap) {
        List<Entry> out = new ArrayList<>();
        if (v == null || t == null) return out;
        if (t.self()) {
            out.add(Entry.on(Item.PROFILE));
            return out;
        }
        if (t.blockedByMe()) {
            out.add(Entry.on(Item.PROFILE));
            out.add(Entry.on(Item.REPORT));
            out.add(Entry.on(Item.UNBLOCK));
            return out;
        }
        boolean contact = !t.blocksMe() && !t.bot();
        boolean online = t.presence() != Presence.OFFLINE;

        // связь
        if (contact) {
            if (!v.dmEnabled()) out.add(Entry.off(Item.MESSAGE, "dm_off"));
            else if (!t.friend()) out.add(Entry.off(Item.MESSAGE, "dm_friends"));
            else out.add(Entry.on(Item.MESSAGE));
        }
        out.add(Entry.on(Item.PROFILE));
        if (contact
                && t.presence() == Presence.MATCH
                && !t.sameServer()
                && (t.friend() || t.clanRole() != null || t.inMyParty())) {
            out.add(t.matchHasSlots() ? Entry.on(Item.JOIN_GAME) : Entry.off(Item.JOIN_GAME, "match_full"));
        }

        // пати
        if (t.inMyParty()) {
            if (v.partyLeader()) {
                out.add(online ? Entry.on(Item.PARTY_PROMOTE) : Entry.off(Item.PARTY_PROMOTE, "offline"));
                out.add(Entry.on(Item.PARTY_KICK));
            }
        } else if (contact) {
            out.add(partyInvite(v, t));
            if (t.inOtherParty() && !v.inParty() && (t.friend() || t.clanRole() != null)) {
                out.add(
                        t.presence() == Presence.LOBBY
                                ? Entry.on(Item.PARTY_REQUEST)
                                : Entry.off(Item.PARTY_REQUEST, online ? "in_match" : "offline"));
            }
        }

        // друзья
        if (t.friend()) out.add(Entry.on(Item.FRIEND_REMOVE));
        else if (contact)
            out.add(t.friendRequestSent() ? Entry.off(Item.FRIEND_ADD, "request_sent") : Entry.on(Item.FRIEND_ADD));

        // клан
        if (v.clanRole() != null) {
            if (t.clanRole() != null) {
                for (ClanPermissions.MenuItem m :
                        ClanPermissions.menuFor(v.clanRole(), t.clanRole(), false, t.recruit(), t.clanMuted(), cap)) {
                    out.add(new Entry(Item.CLAN_ACTION, m.enabled(), m.reasonCode(), m));
                }
            } else if (contact
                    && !t.inOtherClan()
                    && ClanPermissions.allowed(ClanRules.Action.INVITE, v.clanRole(), null)) {
                // рядовому «Позвать в клан» не показываем вовсе — у него нет права, пункт был бы вечно серым
                out.add(v.clanFull() ? Entry.off(Item.CLAN_INVITE, "clan_full") : Entry.on(Item.CLAN_INVITE));
            }
        }

        // прочее
        if (!t.bot()) out.add(Entry.on(Item.REPORT));
        out.add(Entry.on(Item.BLOCK));
        return out;
    }

    private static Entry partyInvite(Viewer v, Target t) {
        if (t.presence() == Presence.OFFLINE) return Entry.off(Item.PARTY_INVITE, "offline");
        if (t.presence() == Presence.MATCH) return Entry.off(Item.PARTY_INVITE, "in_match");
        if (v.inParty() && !v.partyLeader()) return Entry.off(Item.PARTY_INVITE, "not_leader");
        if (v.inParty() && v.partyFull()) return Entry.off(Item.PARTY_INVITE, "party_full");
        return Entry.on(Item.PARTY_INVITE);
    }

    /**
     * Главное действие строки (двойной клик) — первый доступный пункт из предпочтений раздела; null — нечего делать
     * (двойной клик открывает меню).
     */
    public static Item primary(List<Entry> menu, Section section) {
        if (menu == null) return null;
        Item[] pref =
                switch (section) {
                    case FRIENDS -> new Item[] {Item.MESSAGE, Item.JOIN_GAME, Item.PROFILE};
                    case PARTY -> new Item[] {Item.PROFILE};
                    case CLAN, TOURNAMENT -> new Item[] {Item.PROFILE};
                    case RECENT -> new Item[] {Item.FRIEND_ADD, Item.PROFILE};
                    case LOBBY -> new Item[] {Item.PARTY_INVITE, Item.PROFILE};
                };
        for (Item want : pref) {
            for (Entry e : menu) if (e.item() == want && e.enabled()) return want;
        }
        return null;
    }
}
