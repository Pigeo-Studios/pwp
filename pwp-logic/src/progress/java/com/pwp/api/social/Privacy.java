package com.pwp.api.social;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Приватность игрока и клана — одно правило для core, сайта, лаунчера и игры (как настройки приватности Steam):
 * кто видит профиль и «в сети», кто может звать в друзья, писать, звать в пати и в клан. Проверяет только core (все
 * пути — через него); клиенты по этому же правилу рисуют переключатели.
 *
 * <p>Три ответа на любой вопрос — {@link Audience}: «все», «свои» (друзья и соклановцы; для заявок в друзья — ещё и
 * друзья друзей), «никто». Сам себя человек видит всегда. Скрыться от топов нельзя: в топ и без того попадает только
 * проверенный аккаунт ({@code AccountTrust}), место в топе и уровень в профиле видны всем.
 *
 * <p>Клан: {@link #clanRosterShown} — состав и события клана на его странице всем или только бойцам клана; уровень,
 * очки и место в рейтинге кланов видны всем.
 */
public final class Privacy {
    /** Отказ действия из-за настроек цели (ключи lang {@code pwp_core.friend.deny.privacy} и т. п.). */
    public static final String DENY = "privacy";

    /** Кому можно. Порядок и имена — на проводе и в БД. */
    public enum Audience {
        ALL,
        /** Друзья и соклановцы. */
        CIRCLE,
        NOBODY
    }

    /** Кем смотрящий приходится владельцу настроек. */
    public enum Relation {
        SELF,
        FRIEND,
        CLANMATE,
        /** Друг друга (не друг и не соклановец). */
        FRIEND_OF_FRIEND,
        STRANGER
    }

    /** Настройка: ключ на проводе, значение по умолчанию и допустимые ответы. */
    public enum Field {
        /** Подробная статистика и последние матчи (ник, уровень, клан, значки и место в топе видны всем). */
        PROFILE("profile", Audience.ALL, List.of(Audience.ALL, Audience.CIRCLE, Audience.NOBODY)),
        /** «В сети» и где (место своим — по {@link WhereNow}); «никто» — всегда «не в сети». */
        ONLINE("online", Audience.ALL, List.of(Audience.ALL, Audience.CIRCLE, Audience.NOBODY)),
        /** Заявки в друзья; «свои» — соклановцы и друзья друзей. */
        FRIEND_REQUESTS("friendRequests", Audience.ALL, List.of(Audience.ALL, Audience.CIRCLE, Audience.NOBODY)),
        /** Личные сообщения: только друзьям ({@link FriendRules#dmDeny}) — или никому. */
        MESSAGES("messages", Audience.CIRCLE, List.of(Audience.CIRCLE, Audience.NOBODY)),
        PARTY_INVITES("partyInvites", Audience.ALL, List.of(Audience.ALL, Audience.CIRCLE, Audience.NOBODY)),
        CLAN_INVITES("clanInvites", Audience.ALL, List.of(Audience.ALL, Audience.CIRCLE, Audience.NOBODY));

        public final String key;
        public final Audience def;
        public final List<Audience> options;

        Field(String key, Audience def, List<Audience> options) {
            this.key = key;
            this.def = def;
            this.options = options;
        }

        public static Field byKey(String key) {
            for (Field f : values()) if (f.key.equals(key)) return f;
            return null;
        }
    }

    /** Поля профиля, которые видит только тот, кому разрешён {@link Field#PROFILE} (ответ core для сайта и бота). */
    public static final List<String> PROFILE_DETAILS = List.of(
            "kills",
            "deaths",
            "assists",
            "kd",
            "wins",
            "losses",
            "matches",
            "revives",
            "captures",
            "vehiclesDestroyed",
            "playtimeHours",
            "suppliesDelivered",
            "teamPlay",
            "lastMatches",
            "favoriteRole",
            "firstJoin",
            "lastJoin");

    private Privacy() {}

    /** Настройки игрока; неизменяемые, отсутствующее — по умолчанию. */
    public static final class Settings {
        private final EnumMap<Field, Audience> values;

        private Settings(EnumMap<Field, Audience> values) {
            this.values = values;
        }

        public Audience get(Field f) {
            Audience a = values.get(f);
            return a == null ? f.def : a;
        }

        /** Новое значение; недопустимое для поля — null (отказ). */
        public Settings with(Field f, Audience a) {
            if (f == null || a == null || !f.options.contains(a)) return null;
            EnumMap<Field, Audience> m = new EnumMap<>(values);
            m.put(f, a);
            return new Settings(m);
        }

        /** Для БД: {@code profile=ALL,online=CIRCLE,…} (все поля, по порядку). */
        public String encode() {
            StringBuilder b = new StringBuilder();
            for (Field f : Field.values()) {
                if (b.length() > 0) b.append(',');
                b.append(f.key).append('=').append(get(f).name());
            }
            return b.toString();
        }

        /** Для ответа клиенту: ключ → имя ответа. */
        public Map<String, String> toMap() {
            Map<String, String> m = new java.util.LinkedHashMap<>();
            for (Field f : Field.values()) m.put(f.key, get(f).name());
            return m;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Settings s && encode().equals(s.encode());
        }

        @Override
        public int hashCode() {
            return encode().hashCode();
        }

        @Override
        public String toString() {
            return encode();
        }
    }

    public static final Settings DEFAULT = new Settings(new EnumMap<>(Field.class));

    /** Строка из БД; битое и неизвестное — по умолчанию (по полю). */
    public static Settings parse(String s) {
        EnumMap<Field, Audience> m = new EnumMap<>(Field.class);
        if (s != null) {
            for (String part : s.split(",")) {
                int eq = part.indexOf('=');
                if (eq <= 0) continue;
                Field f = Field.byKey(part.substring(0, eq).trim());
                Audience a = audience(part.substring(eq + 1));
                if (f != null && a != null && f.options.contains(a)) m.put(f, a);
            }
        }
        return new Settings(m);
    }

    /** Ответ по имени ({@code ALL}/{@code CIRCLE}/{@code NOBODY}); иное — null. */
    public static Audience audience(String s) {
        if (s == null) return null;
        try {
            return Audience.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Кем приходится смотрящий: сам важнее друга, друг важнее соклановца. */
    public static Relation relation(boolean self, boolean friend, boolean clanmate, boolean friendOfFriend) {
        if (self) return Relation.SELF;
        if (friend) return Relation.FRIEND;
        if (clanmate) return Relation.CLANMATE;
        if (friendOfFriend) return Relation.FRIEND_OF_FRIEND;
        return Relation.STRANGER;
    }

    /** Разрешает ли ответ {@code a} поля {@code f} смотрящему {@code r}. */
    public static boolean allows(Field f, Audience a, Relation r) {
        if (r == Relation.SELF) return true;
        if (a == null) a = f.def;
        return switch (a) {
            case ALL -> true;
            case NOBODY -> false;
            case CIRCLE -> r == Relation.FRIEND
                    || r == Relation.CLANMATE
                    || (f == Field.FRIEND_REQUESTS && r == Relation.FRIEND_OF_FRIEND);
        };
    }

    public static boolean allows(Settings s, Field f, Relation r) {
        return allows(f, (s == null ? DEFAULT : s).get(f), r);
    }

    /** Отказ действия {@code f} над владельцем настроек {@code s}: {@link #DENY} или null. */
    public static String deny(Settings s, Field f, Relation r) {
        return allows(s, f, r) ? null : DENY;
    }

    /**
     * Что показать о месте человека: сначала его «в сети» ({@link Field#ONLINE}) — не разрешено смотрящему, значит «не в
     * сети»; дальше обычное правило {@link WhereNow#shown} (место — только своим).
     */
    public static WhereNow.Status shownStatus(WhereNow.Status actual, Settings s, Relation r) {
        if (!allows(s, Field.ONLINE, r)) return WhereNow.Status.OFFLINE;
        return WhereNow.shown(actual, viewer(r));
    }

    /** «Свой» по {@link WhereNow}: сам, друг, соклановец. */
    public static WhereNow.Viewer viewer(Relation r) {
        return r == Relation.SELF || r == Relation.FRIEND || r == Relation.CLANMATE
                ? WhereNow.Viewer.CLOSE
                : WhereNow.Viewer.OTHER;
    }

    // ───────────────────────────── клан ─────────────────────────────

    /** Допустимые ответы клана: состав всем ({@code ALL}) или только бойцам ({@code CIRCLE}). */
    public static final List<Audience> CLAN_ROSTER_OPTIONS = List.of(Audience.ALL, Audience.CIRCLE);

    /** Код в БД ({@code clans.roster_privacy}): 0 — всем, 1 — только бойцам; иное — всем. */
    public static Audience clanRoster(int code) {
        return code == 1 ? Audience.CIRCLE : Audience.ALL;
    }

    public static int clanRosterCode(Audience a) {
        return a == Audience.CIRCLE ? 1 : 0;
    }

    /** Показать ли состав и события клана: всем — да; «только бойцам» — бойцу клана. */
    public static boolean clanRosterShown(Audience a, boolean member) {
        return a != Audience.CIRCLE || member;
    }
}
