package com.pwp.api.social;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Настройки сообщества ({@code docs/SOCIAL_PLAN.md} §6.6): пати, кланы, друзья, Discord. Один список полей с умолчанием
 * и пределами — для core (хранит в {@code social_config}, применяет), серверов (перечитывают раз в минуту) и формы
 * админа (рисуется по {@link #FIELDS}, подпись — lang {@code pwp_core.social_cfg.<ключ>}). Неизвестный ключ и число
 * вне пределов при чтении заменяются умолчанием — битая запись в БД не ломает правила.
 */
public final class SocialConfig {
    /** Группа формы админа. */
    public enum Group {
        PARTY,
        CLAN,
        FRIENDS,
        DISCORD
    }

    /** Поле: ключ, группа, умолчание, пределы; {@code flag} — выключатель (0/1). */
    public record Field(String key, Group group, int def, int min, int max, boolean flag) {
        public boolean valid(int v) {
            return v >= min && v <= max;
        }
    }

    // ── пати
    public static final String PARTY_MAX = "party.max";
    public static final String PARTY_INVITE_SEC = "party.inviteSec";
    public static final String PARTY_OFFLINE_MIN = "party.offlineMin";
    // ── кланы
    public static final String CLAN_MAX_MEMBERS = "clan.maxMembers";
    public static final String CLAN_BASE_SLOTS = "clan.baseSlots";
    public static final String CLAN_SLOTS_PER_LEVEL = "clan.slotsPerLevel";
    public static final String CLAN_MAX_OFFICERS = "clan.maxOfficers";
    public static final String CLAN_MIN_LEVEL = "clan.minLevel";
    public static final String CLAN_SWITCH_HOURS = "clan.switchHours";
    public static final String CLAN_RENAME_DAYS = "clan.renameDays";
    public static final String CLAN_SEASON_DAYS = "clan.seasonDays";
    public static final String CLAN_WIN_POINTS = "clan.winPoints";
    public static final String CLAN_LOSS_POINTS = "clan.lossPoints";
    public static final String CLAN_LEVELS = "clan.levels";
    public static final String CLAN_CHAT = "clan.chat";
    public static final String CLAN_QUESTS = "clan.quests";
    public static final String CHALLENGES = "clan.challenges";
    public static final String CHALLENGE_HOURS = "clan.challengeHours";
    public static final String ELO_K = "clan.eloK";
    public static final String TOGETHER_PERCENT = "clan.togetherPercent";
    public static final String CLAN_MAX_DEPUTIES = "clan.maxDeputies";
    public static final String CLAN_LEADER_IDLE_DAYS = "clan.leaderIdleDays";
    public static final String CLAN_ACTIVE_DAYS = "clan.activeDays";
    public static final String CLAN_MIN_PLAY_DAYS = "clan.minPlayDays";
    public static final String CLAN_CREATE_PRICE = "clan.createPrice";
    // ── друзья
    public static final String FRIENDS_MAX = "friends.max";
    public static final String FRIEND_REQUESTS_MAX = "friends.requestsMax";
    public static final String FRIEND_REQUEST_DAYS = "friends.requestDays";
    public static final String DIRECT_MESSAGES = "friends.dm";
    public static final String FRIEND_TOAST = "friends.onlineToast";
    // ── Discord
    public static final String DISCORD_BRIDGE = "discord.bridge";
    public static final String DISCORD_TO_GAME = "discord.toGame";
    public static final String DISCORD_FEED = "discord.feed";

    public static final List<Field> FIELDS = List.of(
            new Field(PARTY_MAX, Group.PARTY, 9, 2, PartyLimits.SQUAD_MAX, false),
            new Field(PARTY_INVITE_SEC, Group.PARTY, 60, 15, 600, false),
            new Field(PARTY_OFFLINE_MIN, Group.PARTY, 10, 1, 60, false),
            new Field(CLAN_MAX_MEMBERS, Group.CLAN, 50, 5, 200, false),
            new Field(CLAN_BASE_SLOTS, Group.CLAN, 20, 5, 200, false),
            new Field(CLAN_SLOTS_PER_LEVEL, Group.CLAN, 5, 0, 50, false),
            new Field(CLAN_MAX_OFFICERS, Group.CLAN, 5, 1, 20, false),
            new Field(CLAN_MIN_LEVEL, Group.CLAN, ClanRules.MIN_LEVEL_CREATE, 1, 100, false),
            new Field(CLAN_SWITCH_HOURS, Group.CLAN, 24, 0, 720, false),
            new Field(CLAN_RENAME_DAYS, Group.CLAN, 30, 0, 365, false),
            new Field(CLAN_SEASON_DAYS, Group.CLAN, 30, 7, 365, false),
            new Field(CLAN_WIN_POINTS, Group.CLAN, 3, 0, 50, false),
            new Field(CLAN_LOSS_POINTS, Group.CLAN, 1, 0, 50, false),
            new Field(CLAN_LEVELS, Group.CLAN, 1, 0, 1, true),
            new Field(CLAN_CHAT, Group.CLAN, 1, 0, 1, true),
            new Field(CLAN_QUESTS, Group.CLAN, 1, 0, 1, true),
            new Field(CHALLENGES, Group.CLAN, 1, 0, 1, true),
            new Field(CHALLENGE_HOURS, Group.CLAN, 24, 1, 168, false),
            new Field(ELO_K, Group.CLAN, 32, 4, 64, false),
            new Field(TOGETHER_PERCENT, Group.CLAN, 10, 0, 50, false),
            new Field(CLAN_MAX_DEPUTIES, Group.CLAN, 2, 0, 5, false),
            new Field(CLAN_LEADER_IDLE_DAYS, Group.CLAN, 30, 0, 365, false),
            new Field(CLAN_ACTIVE_DAYS, Group.CLAN, 14, 3, 90, false),
            new Field(CLAN_MIN_PLAY_DAYS, Group.CLAN, ClanRules.MIN_PLAY_DAYS_CREATE, 0, 60, false),
            new Field(CLAN_CREATE_PRICE, Group.CLAN, ClanRules.CREATE_PRICE, 0, 100000, false),
            new Field(FRIENDS_MAX, Group.FRIENDS, 100, 5, 500, false),
            new Field(FRIEND_REQUESTS_MAX, Group.FRIENDS, 20, 1, 100, false),
            new Field(FRIEND_REQUEST_DAYS, Group.FRIENDS, 14, 1, 90, false),
            new Field(DIRECT_MESSAGES, Group.FRIENDS, 1, 0, 1, true),
            new Field(FRIEND_TOAST, Group.FRIENDS, 1, 0, 1, true),
            new Field(DISCORD_BRIDGE, Group.DISCORD, 1, 0, 1, true),
            new Field(DISCORD_TO_GAME, Group.DISCORD, 1, 0, 1, true),
            new Field(DISCORD_FEED, Group.DISCORD, 1, 0, 1, true));

    private static final Map<String, Field> BY_KEY;

    static {
        Map<String, Field> m = new LinkedHashMap<>();
        for (Field f : FIELDS) m.put(f.key(), f);
        BY_KEY = Collections.unmodifiableMap(m);
    }

    private static final SocialConfig DEFAULTS = new SocialConfig(Map.of());

    private final Map<String, Integer> values;

    private SocialConfig(Map<String, Integer> values) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Field f : FIELDS) {
            Integer v = values.get(f.key());
            m.put(f.key(), v != null && f.valid(v) ? v : f.def());
        }
        this.values = Collections.unmodifiableMap(m);
    }

    public static SocialConfig defaults() {
        return DEFAULTS;
    }

    public static Field field(String key) {
        return BY_KEY.get(key);
    }

    /**
     * Из сохранённого (числа, строки с числом, true/false); чужое и вне пределов — умолчание.
     */
    public static SocialConfig fromMap(Map<String, ?> raw) {
        if (raw == null || raw.isEmpty()) return DEFAULTS;
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Map.Entry<String, ?> e : raw.entrySet()) {
            Integer v = toInt(e.getValue());
            if (v != null && BY_KEY.containsKey(e.getKey())) m.put(e.getKey(), v);
        }
        return new SocialConfig(m);
    }

    private static Integer toInt(Object o) {
        if (o instanceof Boolean b) return b ? 1 : 0;
        if (o instanceof Number n) {
            double d = n.doubleValue();
            return d == Math.rint(d) && Math.abs(d) < Integer.MAX_VALUE ? (int) d : null;
        }
        if (o instanceof String s) {
            String t = s.trim();
            if (t.equalsIgnoreCase("true")) return 1;
            if (t.equalsIgnoreCase("false")) return 0;
            try {
                return Integer.parseInt(t);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** Код отказа для формы админа ({@code unknown}, {@code range}) или null. */
    public static String deny(String key, int value) {
        Field f = BY_KEY.get(key);
        if (f == null) return "unknown";
        return f.valid(value) ? null : "range";
    }

    /** Копия с одним полем (поле должно пройти {@link #deny}). */
    public SocialConfig with(String key, int value) {
        if (deny(key, value) != null) throw new IllegalArgumentException(key + "=" + value);
        Map<String, Integer> m = new LinkedHashMap<>(values);
        m.put(key, value);
        return new SocialConfig(m);
    }

    public int get(String key) {
        Integer v = values.get(key);
        if (v == null) throw new IllegalArgumentException("unknown social config key " + key);
        return v;
    }

    public boolean on(String key) {
        return get(key) != 0;
    }

    /** Все поля в порядке {@link #FIELDS}. */
    public Map<String, Integer> toMap() {
        return values;
    }

    /** Поля, отличные от умолчания (что писать в БД). */
    public List<String> changedKeys() {
        List<String> out = new ArrayList<>();
        for (Field f : FIELDS) if (values.get(f.key()) != f.def()) out.add(f.key());
        return out;
    }

    // ── удобные чтения

    public long partyInviteMs() {
        return get(PARTY_INVITE_SEC) * 1000L;
    }

    public long partyOfflineMs() {
        return get(PARTY_OFFLINE_MIN) * 60_000L;
    }

    public long clanSwitchCooldownMs() {
        return get(CLAN_SWITCH_HOURS) * 3_600_000L;
    }

    public long clanRenameCooldownMs() {
        return get(CLAN_RENAME_DAYS) * ClanRules.DAY_MS;
    }

    public long clanSeasonMs() {
        return get(CLAN_SEASON_DAYS) * ClanRules.DAY_MS;
    }

    public long friendRequestTtlMs() {
        return get(FRIEND_REQUEST_DAYS) * ClanRules.DAY_MS;
    }

    public long challengeTtlMs() {
        return get(CHALLENGE_HOURS) * 3_600_000L;
    }

    /** Предел размера пати — размер отряда Squad (тест держит равенство с {@code SquadPick.MAX_MEMBERS}). */
    public static final class PartyLimits {
        public static final int SQUAD_MAX = 9;

        private PartyLimits() {}
    }
}
