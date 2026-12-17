package com.pwp.api.social;

/**
 * Уровень клана ({@code docs/SOCIAL_PLAN.md} §6.3): опыт, уровни 1–10 и что они открывают — места, офицеров, цвет тега.
 * Боевых преимуществ нет. Одна формула для core (начисляет, проверяет лимиты) и мода (полоса уровня, палитра).
 * Уровни выключены в настройках ({@link SocialConfig#CLAN_LEVELS}) — всё открыто сразу по пределам настроек.
 */
public final class ClanLevels {
    public static final int MAX_LEVEL = 10;
    /** Опыт, с которого начинается уровень {@code i + 1}. */
    private static final long[] THRESHOLDS = {0, 300, 800, 1600, 2800, 4500, 7000, 10500, 15000, 21000};

    /** Опыт за матч бойца — не больше этого (до множителя «вместе»). */
    public static final int MATCH_XP_CAP = 30;
    /** Победитель и проигравший вызова. */
    public static final int CHALLENGE_WIN_XP = 150;

    public static final int CHALLENGE_LOSS_XP = 50;
    /** Опыт за очко турнира ({@link ClanRules#tournamentPoints}). */
    public static final int TOURNAMENT_XP_PER_POINT = 10;
    /**
     * Недельный потолок опыта клана с матчей бойцов ({@code docs/QUESTS_CLANS_SEASONS_PLAN.md} §7.2): {@value
     * #WEEK_CAP_BASE} + {@value #WEEK_CAP_PER_ACTIVE} на активного бойца. Действует до последнего уровня: большой клан
     * растёт быстрее малого, но не в разы. Контракт, вызовы и турниры потолком не режутся.
     */
    public static final int WEEK_CAP_BASE = 300;

    public static final int WEEK_CAP_PER_ACTIVE = 40;

    /** Опыт на звезду престижа после последнего уровня и сколько звёзд всего. */
    public static final int PRESTIGE_STEP = 5000;

    public static final int MAX_STARS = 5;

    /** Уровень, с которого открываются цвета тега: 4 цвета, 8 цветов, золотой. */
    public static final int COLORS_4_LEVEL = 3;

    public static final int COLORS_8_LEVEL = 6;
    public static final int GOLD_LEVEL = 10;

    /**
     * Цвета тега (RGB): 0 — обычный; 1–4 — с {@link #COLORS_4_LEVEL}; 5–8 — с {@link #COLORS_8_LEVEL}; 9 — золотой,
     * {@link #GOLD_LEVEL}. Порядок — навсегда (номер хранится в БД). Оттенок можно сдвигать, смысл номера — нет: тег не
     * должен путаться с цветами «свои/враг/отряд» {@code TeamPalette} (тест {@code TagStyleTest}; 09.12 зелёный, синий
     * и красный сдвинуты в мятный, ультрамарин и малиновый — {@code docs/CLAN_PARTY_STYLE_PLAN.md} §4.1).
     */
    public static final int[] TAG_COLORS = {
        0xC8CDD2, // обычный
        0x46E8B4, // мятный (был зелёный — путался с «моим отрядом»)
        0x3270FF, // ультрамарин (был синий — путался со «своими»)
        0xF0A04B, // оранжевый
        0xFF327A, // малиновый (был красный — путался с «врагом»)
        0xB07CF0, // фиолетовый
        0x4FD6D0, // бирюзовый
        0xF07AB8, // розовый
        0xC9E04F, // лайм
        0xFFC83D // золотой
    };

    private ClanLevels() {}

    /** Уровень по опыту (1–10). */
    public static int level(long xp) {
        int lvl = 1;
        for (int i = 1; i < THRESHOLDS.length; i++) if (xp >= THRESHOLDS[i]) lvl = i + 1;
        return lvl;
    }

    /** Опыт начала уровня. */
    public static long levelStart(int level) {
        int i = Math.max(1, Math.min(MAX_LEVEL, level)) - 1;
        return THRESHOLDS[i];
    }

    /** Опыт следующего уровня или -1 на последнем. */
    public static long nextLevelAt(int level) {
        return level >= MAX_LEVEL ? -1 : THRESHOLDS[Math.max(1, level)];
    }

    /** Мест в клане: база + за уровень, не больше общего предела. */
    public static int slots(int level, SocialConfig c) {
        int max = c.get(SocialConfig.CLAN_MAX_MEMBERS);
        if (!c.on(SocialConfig.CLAN_LEVELS)) return max;
        int s = c.get(SocialConfig.CLAN_BASE_SLOTS)
                + (Math.max(1, level) - 1) * c.get(SocialConfig.CLAN_SLOTS_PER_LEVEL);
        return Math.min(max, s);
    }

    /** Офицеров: 2 на 1-м, +1 на 3-м, 5-м, 7-м; не больше предела настроек. */
    public static int officers(int level, SocialConfig c) {
        int max = c.get(SocialConfig.CLAN_MAX_OFFICERS);
        if (!c.on(SocialConfig.CLAN_LEVELS)) return max;
        int o = 2 + (level >= 3 ? 1 : 0) + (level >= 5 ? 1 : 0) + (level >= 7 ? 1 : 0);
        return Math.min(max, o);
    }

    /** Заместителей: 1 на уровнях 1–5, 2 с 6-го; не больше предела настроек (0 — заместителей нет). */
    public static int deputies(int level, SocialConfig c) {
        int max = c.get(SocialConfig.CLAN_MAX_DEPUTIES);
        if (!c.on(SocialConfig.CLAN_LEVELS)) return max;
        return Math.min(max, level >= COLORS_8_LEVEL ? 2 : 1);
    }

    /** Сколько цветов тега доступно (считая обычный): 1, 5, 9 или 10. */
    public static int colorsUnlocked(int level, SocialConfig c) {
        if (!c.on(SocialConfig.CLAN_LEVELS)) return TAG_COLORS.length;
        if (level >= GOLD_LEVEL) return 10;
        if (level >= COLORS_8_LEVEL) return 9;
        if (level >= COLORS_4_LEVEL) return 5;
        return 1;
    }

    /** Цвет доступен ли клану этого уровня. */
    public static boolean colorAllowed(int color, int level, SocialConfig c) {
        return color >= 0 && color < colorsUnlocked(level, c);
    }

    /** RGB цвета тега; чужой номер — обычный. */
    public static int rgb(int color) {
        return color >= 0 && color < TAG_COLORS.length ? TAG_COLORS[color] : TAG_COLORS[0];
    }

    /**
     * Опыт клану за засчитанный матч бойца: очки / 10, не больше {@link #MATCH_XP_CAP}; ×1.5, если в его отряде был ещё
     * боец клана.
     */
    public static int matchXp(int score, boolean clanmateInSquad) {
        int base = Math.max(0, Math.min(MATCH_XP_CAP, score / 10));
        return clanmateInSquad ? (base * 3 + 1) / 2 : base;
    }

    /**
     * Изменение рейтинга Elo победителя (проигравший теряет столько же): {@code K × (1 − ожидание)}, не меньше 1.
     *
     * @param winner рейтинг победителя до матча
     * @param loser рейтинг проигравшего
     */
    public static int eloGain(int winner, int loser, int k) {
        double expected = 1.0 / (1.0 + Math.pow(10.0, (loser - winner) / 400.0));
        return Math.max(1, (int) Math.round(k * (1.0 - expected)));
    }

    /** Потолок опыта с матчей за неделю для клана с {@code active} активными бойцами. */
    public static int weekMatchCap(int active) {
        return WEEK_CAP_BASE + WEEK_CAP_PER_ACTIVE * Math.max(0, active);
    }

    /**
     * Сколько из {@code gain} опыта с матча клан получит: до последнего уровня — не больше остатка недельного потолка
     * ({@code earnedThisWeek} — уже получено с матчей за неделю), на последнем уровне — всё (идёт в престиж).
     */
    public static int matchXpAllowed(long clanXp, int earnedThisWeek, int gain, int active) {
        if (gain <= 0) return 0;
        if (level(clanXp) >= MAX_LEVEL) return gain;
        return Math.max(0, Math.min(gain, weekMatchCap(active) - Math.max(0, earnedThisWeek)));
    }

    /** Часть начисления {@code gain}, ушедшая выше начала последнего уровня (идёт в опыт престижа). */
    public static long prestigeGain(long before, long gain) {
        long top = THRESHOLDS[MAX_LEVEL - 1];
        long b = Math.max(0, before), g = Math.max(0, gain);
        return Math.max(0, b + g - top) - Math.max(0, b - top);
    }

    /** Звёзд престижа (0–{@value #MAX_STARS}) при опыте престижа {@code prestigeXp}. */
    public static int stars(long prestigeXp) {
        return (int) Math.min(MAX_STARS, Math.max(0, prestigeXp) / PRESTIGE_STEP);
    }

    /** Стартовый рейтинг клана. */
    public static final int ELO_START = 1000;
}
