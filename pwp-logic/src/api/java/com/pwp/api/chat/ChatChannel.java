package com.pwp.api.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Канал строки чата PWP (волна 3, docs/LAUNCH_PROGRAM.md). Выбираемые в строке ввода — {@link #ALL}, {@link #TEAM},
 * {@link #SQUAD}, {@link #PARTY}, {@link #CLAN} (Tab по кругу, {@link #selectable}); остальные — только приходят (ЛС,
 * персонал).
 * Номер в пакете — {@link #ordinal()}: новые каналы — только в конец.
 */
public enum ChatChannel {
    ALL,
    TEAM,
    SQUAD,
    CLAN,
    /** Личное сообщение мне. */
    DM_IN,
    /** Моё личное сообщение (эхо отправителю). */
    DM_OUT,
    /** Чат персонала ({@code /a}). */
    STAFF,
    /**
     * Пати — в лобби (до боя пати — свой «отряд», как отрядный канал Squad; голос пати и так слышен по всему лобби). В
     * бою пати идёт в один отряд ({@code PartyMatch}) — там есть {@link #SQUAD}.
     */
    PARTY;

    /** Ключ lang плашки канала: {@code pwp_core.chat.channel.<id>}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ChatChannel byId(int ordinal) {
        ChatChannel[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : ALL;
    }

    /** Доступные в строке ввода по порядку Tab: всегда «все», дальше — что есть у игрока сейчас. */
    public static List<ChatChannel> selectable(boolean hasTeam, boolean hasSquad, boolean hasClan) {
        return selectable(hasTeam, hasSquad, false, hasClan);
    }

    /** То же с пати: «все», команда, отряд, пати, клан. */
    public static List<ChatChannel> selectable(boolean hasTeam, boolean hasSquad, boolean hasParty, boolean hasClan) {
        List<ChatChannel> out = new ArrayList<>(5);
        out.add(ALL);
        if (hasTeam) out.add(TEAM);
        if (hasSquad) out.add(SQUAD);
        if (hasParty) out.add(PARTY);
        if (hasClan) out.add(CLAN);
        return out;
    }

    /** По умолчанию: в бою — команда (как было), без команды (лобби) — все. */
    public static ChatChannel byDefault(boolean hasTeam) {
        return hasTeam ? TEAM : ALL;
    }

    /** Выбранный канал, если он сейчас есть; иначе — канал по умолчанию (вышел из отряда — пишем в команду). */
    public static ChatChannel effective(ChatChannel chosen, boolean hasTeam, boolean hasSquad, boolean hasClan) {
        return effective(chosen, hasTeam, hasSquad, false, hasClan);
    }

    /** То же с пати (вышел из пати — пишем в канал по умолчанию). */
    public static ChatChannel effective(
            ChatChannel chosen, boolean hasTeam, boolean hasSquad, boolean hasParty, boolean hasClan) {
        List<ChatChannel> list = selectable(hasTeam, hasSquad, hasParty, hasClan);
        return chosen != null && list.contains(chosen) ? chosen : byDefault(hasTeam);
    }

    /** Следующий по Tab (по кругу); нет текущего в списке — первый. */
    public static ChatChannel next(ChatChannel current, List<ChatChannel> list) {
        if (list.isEmpty()) return ALL;
        int i = list.indexOf(current);
        return list.get((i + 1) % list.size());
    }

    /** Tab переключает канал, если строка не команда: с «/» Tab — ванильное дополнение. */
    public static boolean tabSwitches(String input) {
        return input == null || !input.stripLeading().startsWith("/");
    }

    /** Выбирается ли канал в строке ввода (остальные только приходят). */
    public boolean selectable() {
        return this == ALL || this == TEAM || this == SQUAD || this == PARTY || this == CLAN;
    }
}
