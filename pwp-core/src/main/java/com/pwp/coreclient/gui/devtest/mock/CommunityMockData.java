package com.pwp.coreclient.gui.devtest.mock;

import com.pwp.api.social.ClanEmblem;
import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialMenu.Presence;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.gui.devtest.UiGallery;
import java.util.ArrayList;
import java.util.List;

/**
 * Фикстуры макетов «Сообщества» ({@code docs/ui-mocks/community.md}): люди, пати, клан. Учитывают
 * {@link UiGallery#longStrings()} и {@link UiGallery#emptyData()}. Только для галереи — после выбора варианта удаляется.
 */
final class CommunityMockData {
    private CommunityMockData() {}

    /** Клан игрока (или чужой — у друга). */
    record Clan(
            String tag, String name, TagStyle style, ClanEmblem emblem, int level, long xp, int online, int members) {}

    /**
     * Человек в списке.
     *
     * @param where «Лобби», «Матч 3 · Крутой Яр», «2 ч назад»
     * @param role роль в клане (null — не в моём клане)
     */
    record Person(String nick, Presence presence, String where, Clan clan, Role role, boolean friend, boolean ready) {}

    /** Ждёт ответа. */
    record Inbox(String kind, String who, String text) {}

    static final Clan MY_CLAN = new Clan(
            "GRZ",
            "Гроза",
            new TagStyle(TagStyle.Effect.SHIMMER, 2, 6, TagStyle.Frame.ANGLE),
            new ClanEmblem("shield", "lightning", 2, 6),
            8,
            12_400,
            7,
            34);

    static final Clan OTHER_CLAN = new Clan(
            "OAK",
            "Дубрава",
            new TagStyle(TagStyle.Effect.GRADIENT, 3, 9, TagStyle.Frame.SQUARE),
            new ClanEmblem("round", "oak", 1, 9),
            5,
            4_900,
            3,
            18);

    static boolean empty() {
        return UiGallery.emptyData();
    }

    static String nick(String normal) {
        return UiGallery.longStrings() ? "ОченьДлинныйНик" + normal.length() : normal;
    }

    static String clanName() {
        return UiGallery.longStrings() ? "Гроза над Заречьем и Крутым Яром" : MY_CLAN.name();
    }

    /** Моя пати (лидер — я); пусто — не в пати. */
    static List<Person> party() {
        if (empty()) return List.of();
        return List.of(
                new Person("PIGEO", Presence.LOBBY, "Лобби", MY_CLAN, Role.LEADER, false, true),
                new Person(nick("Ворон"), Presence.LOBBY, "Лобби", MY_CLAN, Role.OFFICER, true, true),
                new Person(nick("Медик_Лёша"), Presence.LOBBY, "Стрельбище", null, null, true, false));
    }

    static List<Person> clanOnline() {
        if (empty()) return List.of();
        List<Person> out = new ArrayList<>();
        out.add(new Person(
                nick("Kostya_Tank"), Presence.MATCH, "Матч 2 · Крутой Яр", MY_CLAN, Role.DEPUTY, true, false));
        out.add(new Person(nick("Sapper77"), Presence.MATCH, "Матч 2 · Крутой Яр", MY_CLAN, Role.MEMBER, false, false));
        out.add(new Person(nick("Ворон"), Presence.LOBBY, "Лобби · в твоей пати", MY_CLAN, Role.OFFICER, true, false));
        out.add(new Person(nick("Lisa_Snipe"), Presence.LOBBY, "Стрельбище", MY_CLAN, Role.MEMBER, false, false));
        out.add(new Person(nick("Дед_Мороз"), Presence.OFFLINE, "вчера", MY_CLAN, Role.MEMBER, false, false));
        return out;
    }

    static List<Person> friends() {
        if (empty()) return List.of();
        return List.of(
                new Person(nick("Kostya_Tank"), Presence.MATCH, "Матч 2 · 38/50", MY_CLAN, Role.DEPUTY, true, false),
                new Person(nick("Медик_Лёша"), Presence.LOBBY, "Стрельбище · в твоей пати", null, null, true, false),
                new Person(nick("Oak_Leader"), Presence.LOBBY, "Лобби", OTHER_CLAN, null, true, false),
                new Person(nick("Тихий"), Presence.OFFLINE, "3 ч назад", null, null, true, false));
    }

    static List<Person> recent() {
        if (empty()) return List.of();
        return List.of(
                new Person(nick("Gunner_K"), Presence.LOBBY, "был в твоём отряде", OTHER_CLAN, null, false, false),
                new Person(nick("Новичок12"), Presence.OFFLINE, "был в твоём отряде", null, null, false, false));
    }

    static List<Inbox> inbox() {
        if (empty()) return List.of();
        return List.of(
                new Inbox("party", nick("Gunner_K"), "зовёт в пати (4/9)"),
                new Inbox("friend", nick("Новичок12"), "хочет в друзья"),
                new Inbox("clan", nick("Lisa_Snipe"), "заявка в клан: «играю медиком, вечерами»"));
    }

    /** Лента клана. */
    static List<String> feed() {
        if (empty()) return List.of();
        return List.of(
                "Kostya_Tank и Sapper77 выиграли «Крутой Яр» в одном отряде · +45 опыта клану",
                "Клан взял 8-й уровень — открыт перелив тега",
                "Lisa_Snipe вступила в клан",
                "Вызов «Дубраве» принят — суббота, 20:00");
    }
}
