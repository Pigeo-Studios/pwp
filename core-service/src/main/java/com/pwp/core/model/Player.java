package com.pwp.core.model;

/**
 * Аккаунт игрока из БД. Объект уходит в JSON целиком (профиль {@code /api/v1/player/*}, лидерборд), а GET профиля
 * открыт любой сессии лаунчера — поэтому секреты и личные данные помечены {@code transient}: Gson их не
 * сериализует никогда. Нужны наружу (карточка модерации, «Мой аккаунт») — кладите поле в ответ явно, с маской
 * ({@code maskEmail}) и только за проверкой прав. Тест — {@code PlayerJsonTest}.
 */
public class Player {
    public long accountId;
    public String uuid;
    public String nickname;
    public String login;
    public transient String email;
    public transient String passwordHash;
    public transient Long telegramId;
    public transient String hwid;
    public boolean privacyPolicyAccepted;
    public transient boolean launcher2faEnabled;
    public String firstJoin;
    public String lastJoin;
    public transient String lastIp;
    public String donateTier;
    public String role;
    public boolean isBanned;
    public String banReason;
    public String bannedUntil;
}
