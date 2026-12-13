package com.pwp.core.model;

import java.util.List;

public class PlayerProfile {
    public Player player;
    public PlayerStats stats;
    public long coins;
    public long totalEarned;
    public long totalSpent;
    public long xp;
    public int level;
    public int prestige;
    public List<CosmeticItem> cosmetics;
    /** Аккаунт проверен (Telegram 1 к 1, AccountTrust) — значок «проверен» в профиле; номер Telegram не уходит. */
    public boolean verified;
    /** Этап 8: надетый титул (skinId), запасной текст из каталога, значок нашивки (id PNG) — в «Лидерах». */
    public String title;

    public String titleName;
    public String patch;
    /** Ранги ролей (фича 9 AAS): роль → секунды игры ей; уровень — RoleRank. */
    public java.util.Map<String, Long> roleTime;
    /**
     * Подробности скрыты приватностью владельца ({@code Privacy.PROFILE}): нет статистики, рангов ролей и дат; ник,
     * уровень, значки и клан видны.
     */
    public Boolean hidden;
}
