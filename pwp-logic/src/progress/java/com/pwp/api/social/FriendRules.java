package com.pwp.api.social;

import java.util.Locale;

/**
 * Друзья ({@code docs/SOCIAL_PLAN.md} §6.2): заявки, лимиты, блок, личные сообщения, бонус «вместе». Одни правила для
 * core (проверка и запись) и мода (кнопки, подсказки). Отказ — код, ключ lang мода {@code pwp_core.friend.deny.<код>}.
 */
public final class FriendRules {
    /** Сколько последних ЛС пары хранит core. */
    public static final int DM_KEEP = 50;

    public static final int DM_MAX = 200;
    /** «Недавние»: соигроки последних матчей. */
    public static final int RECENT_MATCHES = 5;

    public static final int RECENT_MAX = 30;
    /** Блок-лист игрока. */
    public static final int BLOCK_MAX = 200;

    private FriendRules() {}

    /** Где друг сейчас. */
    public enum Status {
        LOBBY,
        MATCH,
        OFFLINE
    }

    /** Пара в каноническом порядке (меньший uuid первым) — одна строка дружбы на двоих. */
    public static String[] pair(String a, String b) {
        String x = norm(a), y = norm(b);
        return x.compareTo(y) <= 0 ? new String[] {x, y} : new String[] {y, x};
    }

    public static String norm(String uuid) {
        return uuid == null ? "" : uuid.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Можно ли послать заявку {@code self → target}. Встречная заявка обрабатывается раньше (сразу дружба) — сюда не
     * доходит.
     *
     * @param blocked кто-то из двоих заблокировал другого
     * @param myFriends мои друзья сейчас
     * @param theirFriends его друзья
     * @param myOutgoing мои живые исходящие заявки
     * @param alreadyRequested моя заявка ему уже есть
     */
    public static String requestDeny(
            String self,
            String target,
            boolean targetIsBot,
            boolean areFriends,
            boolean blocked,
            int myFriends,
            int theirFriends,
            int myOutgoing,
            boolean alreadyRequested,
            SocialConfig c) {
        if (target == null || target.isBlank()) return "not_found";
        if (norm(self).equals(norm(target))) return "self";
        if (targetIsBot) return "bot";
        if (areFriends) return "already_friends";
        if (blocked) return "blocked";
        if (alreadyRequested) return "already_requested";
        int max = c.get(SocialConfig.FRIENDS_MAX);
        if (myFriends >= max) return "friends_full";
        if (theirFriends >= max) return "target_full";
        if (myOutgoing >= c.get(SocialConfig.FRIEND_REQUESTS_MAX)) return "requests_full";
        return null;
    }

    /** Принять заявку: лимиты могли заполниться, пока она ждала. */
    public static String acceptDeny(boolean blocked, int myFriends, int theirFriends, SocialConfig c) {
        if (blocked) return "blocked";
        int max = c.get(SocialConfig.FRIENDS_MAX);
        if (myFriends >= max) return "friends_full";
        if (theirFriends >= max) return "target_full";
        return null;
    }

    /** ЛС: только друзьям, без блока, когда ЛС включены; текст 1–{@link #DM_MAX}. */
    public static String dmDeny(boolean areFriends, boolean blocked, String text, SocialConfig c) {
        if (!c.on(SocialConfig.DIRECT_MESSAGES)) return "dm_off";
        if (blocked) return "blocked";
        if (!areFriends) return "not_friends";
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return "empty";
        if (t.length() > DM_MAX) return "too_long";
        return null;
    }

    /** Блок: не себя и не больше {@link #BLOCK_MAX}. */
    public static String blockDeny(String self, String target, int blockedCount) {
        if (norm(self).equals(norm(target))) return "self";
        if (blockedCount >= BLOCK_MAX) return "block_full";
        return null;
    }

    /**
     * Бонус «вместе» к XP за матч, %: в отряде был друг, боец клана или участник пати — {@link
     * SocialConfig#TOGETHER_PERCENT}; один бонус, не складывается.
     */
    public static int togetherPercent(
            boolean friendInSquad, boolean clanmateInSquad, boolean partyInSquad, SocialConfig c) {
        return friendInSquad || clanmateInSquad || partyInSquad ? c.get(SocialConfig.TOGETHER_PERCENT) : 0;
    }

    /** XP с бонусом «вместе» (округление вниз, бонус не меньше 1 XP, если процент > 0 и XP > 0). */
    public static long withBonus(long xp, int percent) {
        if (xp <= 0 || percent <= 0) return xp;
        return xp + Math.max(1, xp * percent / 100);
    }
}
