package com.pwp.api.social;

import java.util.Locale;

/**
 * Правила кланов ({@code docs/SOCIAL_PLAN.md} §2): тег и имя, роли и права, лимиты, кулдауны, очки сезона. Одни для
 * core (проверка и запись) и мода (кнопки по роли, подсказки): пакет компилируется в pwp-core и core-service
 * ({@code src/progress/java}).
 *
 * <p>Отказ — код (ключ lang мода — {@code pwp_core.clan.deny.<код>}, core отдаёт его в {@code error}).
 */
public final class ClanRules {
    public static final int TAG_MIN = 2;
    public static final int TAG_MAX = 5;
    public static final int NAME_MIN = 3;
    public static final int NAME_MAX = 24;
    public static final int DESC_MAX = 200;
    public static final int CHAT_MAX = 200;
    /** Сколько последних сообщений клана хранит core. */
    public static final int CHAT_KEEP = 100;

    public static final int MAX_MEMBERS = 50;
    public static final int MAX_OFFICERS = 5;
    /** Заявок у игрока одновременно. */
    public static final int MAX_APPLICATIONS = 5;
    /**
     * Клан надо заслужить (решение владельца 05.12): ~неделя активной игры. Уровень 5 — это 10 000 XP по {@code
     * LevelCurve}, ~12–14 матчей по ~800 XP; 7 разных дней с матчами; 1000 Coins (~10 матчей) списываются при создании.
     * Всё правится в «Настройках сообщества» ({@link SocialConfig}).
     */
    public static final int MIN_LEVEL_CREATE = 5;
    /** Разных дней с сыгранными матчами, чтобы создать клан. */
    public static final int MIN_PLAY_DAYS_CREATE = 7;
    /** Цена создания клана в Coins (списывается вместе с созданием). */
    public static final int CREATE_PRICE = 1000;

    public static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** Приглашение и заявка живут 7 дней. */
    public static final long REQUEST_TTL_MS = 7 * DAY_MS;
    /** После выхода/исключения — сутки без вступления в другой клан и без создания своего. */
    public static final long SWITCH_COOLDOWN_MS = DAY_MS;
    /** Переименование — не чаще раза в 30 дней. */
    public static final long RENAME_COOLDOWN_MS = 30 * DAY_MS;
    /** Сезон рейтинга — последние 30 дней. */
    public static final int SEASON_DAYS = 30;
    /** Новобранец — первые сутки в клане: не повышают, не передают главу, не ставят в состав вызова и турнира. */
    public static final long RECRUIT_MS = DAY_MS;

    public static final int MOTD_MAX = 200;
    /** «О себе» в заявке. */
    public static final int JOIN_MESSAGE_MAX = 80;

    public static final int MIN_JOIN_LEVEL_MAX = 50;
    /** Записей журнала для офицеров. */
    public static final int JOURNAL_MAX = 100;
    /** Варианты мута в чате клана, минуты. */
    private static final int[] MUTE_MINUTES = {15, 60, 1440};

    private ClanRules() {}

    /**
     * Роль в клане (по старшинству). В БД хранится имя, не номер: порядок можно расширять, {@code DEPUTY} встал между
     * офицером и главой ({@code docs/CLAN_ROLES_PLAN.md} §1).
     */
    public enum Role {
        MEMBER,
        OFFICER,
        /** Заместитель главы: настройки клана, офицеры, Discord; не распускает и не передаёт главенство. */
        DEPUTY,
        LEADER;

        public static Role of(String s) {
            if (s == null) return MEMBER;
            return switch (s.trim().toUpperCase(Locale.ROOT)) {
                case "LEADER" -> LEADER;
                case "DEPUTY" -> DEPUTY;
                case "OFFICER" -> OFFICER;
                default -> MEMBER;
            };
        }

        public boolean atLeast(Role r) {
            return ordinal() >= r.ordinal();
        }

        /** Строго старше {@code r} (null — да). */
        public boolean above(Role r) {
            return r == null || ordinal() > r.ordinal();
        }

        /** Ключ lang названия роли: {@code pwp_core.clan.role.<имя>}. */
        public String labelKey() {
            return "pwp_core.clan.role." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** Действие над кланом/бойцом. */
    public enum Action {
        /** Пригласить игрока или принять его заявку. */
        INVITE,
        KICK,
        /** На ступень выше: боец → офицер → заместитель. */
        PROMOTE,
        /** На ступень ниже: заместитель → офицер → боец. */
        DEMOTE,
        /** Передать главу. */
        TRANSFER,
        /** Описание клана. */
        EDIT,
        RENAME,
        DISBAND,
        LEAVE,
        /** Объявление клана (MOTD). */
        SET_MOTD,
        /** Политика набора и минимальный уровень. */
        SET_POLICY,
        SET_COLOR,
        /** Мут в чате клана. */
        MUTE,
        UNMUTE,
        /** Привязать/отвязать канал Discord. */
        DISCORD,
        /** Полный журнал клана. */
        VIEW_JOURNAL,
        /** Выбрать контракт недели ({@link ClanContracts}). */
        CONTRACT
    }

    // ───────────────────────────── тег и имя ─────────────────────────────

    private static boolean tagChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || (c >= 'А' && c <= 'Я')
                || c == 'Ё'
                || c == 'І'
                || c == 'Ї'
                || c == 'Є'
                || c == 'Ґ';
    }

    /** Тег в верхнем регистре; не те знаки или длина — null. */
    public static String normalizeTag(String raw) {
        if (raw == null) return null;
        String t = raw.trim().toUpperCase(Locale.ROOT);
        if (t.length() < TAG_MIN || t.length() > TAG_MAX) return null;
        for (char c : t.toCharArray()) if (!tagChar(c)) return null;
        return t;
    }

    /**
     * «Скелет» тега для уникальности: похожие кириллические буквы и цифры сводятся к латинским ({@code РWР} =
     * {@code PWP}, {@code 0} = {@code O}). Нельзя завести двойника чужого тега.
     */
    public static String tagKey(String tag) {
        if (tag == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : tag.toUpperCase(Locale.ROOT).toCharArray()) {
            b.append(
                    switch (c) {
                        case 'А' -> 'A';
                        case 'В' -> 'B';
                        case 'Е', 'Ё', 'Є' -> 'E';
                        case 'К' -> 'K';
                        case 'М' -> 'M';
                        case 'Н' -> 'H';
                        case 'О', '0' -> 'O';
                        case 'Р' -> 'P';
                        case 'С' -> 'C';
                        case 'Т' -> 'T';
                        case 'У' -> 'Y';
                        case 'Х' -> 'X';
                        case 'І', 'Ї', '1' -> 'I';
                        case 'З', '3' -> '3';
                        case 'Б' -> '6';
                        default -> c;
                    });
        }
        return b.toString();
    }

    /** Имя: обрезка пробелов, двойные пробелы → один; не те знаки или длина — null. */
    public static String normalizeName(String raw) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll(" {2,}", " ");
        if (t.length() < NAME_MIN || t.length() > NAME_MAX) return null;
        for (char c : t.toCharArray()) {
            if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_')) return null;
        }
        return t;
    }

    /** Описание: до {@link #DESC_MAX}, переводы строк → пробел; null → пусто. */
    public static String normalizeDesc(String raw) {
        return oneLine(raw, DESC_MAX);
    }

    /** Объявление клана: до {@link #MOTD_MAX}, одной строкой. */
    public static String normalizeMotd(String raw) {
        return oneLine(raw, MOTD_MAX);
    }

    /** «О себе» в заявке: до {@link #JOIN_MESSAGE_MAX}, одной строкой. */
    public static String normalizeJoinMessage(String raw) {
        return oneLine(raw, JOIN_MESSAGE_MAX);
    }

    private static String oneLine(String raw, int max) {
        // переводы строк — пробел; §-коды и невидимые символы — прочь (как в чате)
        return com.pwp.api.chat.ChatText.line(raw, max);
    }

    // ───────────────────────────── права ─────────────────────────────

    /**
     * Можно ли {@code actor} сделать {@code action} над {@code target} (null — действие над кланом). Код отказа или
     * null.
     */
    public static String deny(Action action, Role actor, Role target) {
        return ClanPermissions.deny(action, actor, target);
    }

    /** Новобранец ли: вступил меньше {@link #RECRUIT_MS} назад (метки вступления нет — нет). */
    public static boolean isRecruit(long joinedAt, long now) {
        return joinedAt > 0 && now - joinedAt < RECRUIT_MS;
    }

    /** Варианты мута в чате клана, минуты (копия). */
    public static int[] muteMinutes() {
        return MUTE_MINUTES.clone();
    }

    /** Можно ли мут на столько минут (только варианты {@link #muteMinutes}). */
    public static boolean muteMinutesValid(int minutes) {
        for (int m : MUTE_MINUTES) if (m == minutes) return true;
        return false;
    }

    /** Мс до конца кулдауна смены клана (0 — можно). */
    public static long switchCooldownLeft(long lastLeftAt, long now) {
        return cooldownLeft(lastLeftAt, now, SWITCH_COOLDOWN_MS);
    }

    /** Мс до следующего переименования (0 — можно). */
    public static long renameCooldownLeft(long renamedAt, long now) {
        return cooldownLeft(renamedAt, now, RENAME_COOLDOWN_MS);
    }

    /** Мс до конца кулдауна длиной {@code cooldownMs} от метки {@code at} (0 — можно; метки нет — 0). */
    public static long cooldownLeft(long at, long now, long cooldownMs) {
        if (at <= 0 || cooldownMs <= 0) return 0;
        long left = at + cooldownMs - now;
        return left <= 0 ? 0 : Math.min(left, cooldownMs);
    }

    /**
     * Можно ли создать клан: уровень, уже в клане, кулдаун; код отказа или null (тег/имя проверяются отдельно).
     */
    public static String createDeny(int level, boolean inClan, long cooldownLeft) {
        return createDeny(level, inClan, cooldownLeft, MIN_LEVEL_CREATE);
    }

    /** То же с порогом уровня из настроек ({@link SocialConfig#CLAN_MIN_LEVEL}); дни и Coins не проверяются. */
    public static String createDeny(int level, boolean inClan, long cooldownLeft, int minLevel) {
        return createDeny(inClan, cooldownLeft, new CreateNeeds(level, minLevel, 0, 0, 0, 0));
    }

    /**
     * Полная проверка создания: уже в клане, кулдаун, затем «заслужить» — уровень ({@code low_level}), игровые дни
     * ({@code few_days}), Coins ({@code no_coins}). Тег/имя проверяются отдельно.
     */
    public static String createDeny(boolean inClan, long cooldownLeft, CreateNeeds n) {
        if (inClan) return "already_in_clan";
        if (cooldownLeft > 0) return "cooldown";
        if (!n.levelOk()) return "low_level";
        if (!n.daysOk()) return "few_days";
        if (!n.coinsOk()) return "no_coins";
        return null;
    }

    /**
     * Что нужно, чтобы создать клан, и что есть у игрока: core проверяет по нему, экран рисует по нему список
     * «уровень / дни / Coins». Пороги ≤ 0 — условие выключено.
     */
    public record CreateNeeds(int level, int minLevel, int playDays, int minPlayDays, long coins, long price) {
        public boolean levelOk() {
            return level >= minLevel;
        }

        public boolean daysOk() {
            return minPlayDays <= 0 || playDays >= minPlayDays;
        }

        public boolean coinsOk() {
            return price <= 0 || coins >= price;
        }

        public boolean ready() {
            return levelOk() && daysOk() && coinsOk();
        }
    }

    /** Можно ли вступить (по приглашению или заявке): уже в клане, кулдаун, клан полон. */
    public static String joinDeny(boolean inClan, long cooldownLeft, int members) {
        return joinDeny(inClan, cooldownLeft, members, MAX_MEMBERS);
    }

    /** То же с местами клана ({@link ClanLevels#slots}). */
    public static String joinDeny(boolean inClan, long cooldownLeft, int members, int slots) {
        if (inClan) return "already_in_clan";
        if (cooldownLeft > 0) return "cooldown";
        if (members >= slots) return "full";
        return null;
    }

    // ───────────────────────────── очки сезона ─────────────────────────────

    /**
     * Очки клану за матч: только если ≥ 2 бойца клана играли в одной команде; победа — 3, поражение — 1 за каждого (до
     * 9, как отряд). Разминка/стрельбище — 0 (решает вызывающий через {@code StatModes}).
     */
    public static int matchPoints(int membersTogether, boolean won) {
        return matchPoints(membersTogether, won, 3, 1);
    }

    /** То же с очками из настроек ({@link SocialConfig#CLAN_WIN_POINTS}, {@link SocialConfig#CLAN_LOSS_POINTS}). */
    public static int matchPoints(int membersTogether, boolean won, int winPoints, int lossPoints) {
        if (membersTogether < 2) return 0;
        return Math.min(membersTogether, 9) * (won ? winPoints : lossPoints);
    }

    /** Очки за место в турнире: 1 — 100, 2 — 60, 3–4 — 30, остальные участники — 10. */
    public static int tournamentPoints(int place) {
        if (place == 1) return 100;
        if (place == 2) return 60;
        if (place == 3 || place == 4) return 30;
        return 10;
    }
}
