package com.pwp.api.social;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Что открывает уровень клана, кроме мест и офицеров ({@code docs/CLAN_PARTY_STYLE_PLAN.md} §4.3): вид тега, герб,
 * клановые вещи. Только вид — боевых преимуществ нет. Одна таблица для core (проверка при сохранении), мода (раздел
 * «Обзор»: что открыто, что следующее) и сайта. Цвета тега считает {@link ClanLevels#colorsUnlocked} — здесь они
 * повторены как открытия для показа. Уровни выключены ({@link SocialConfig#CLAN_LEVELS}) — открыто всё.
 */
public final class ClanPerks {
    private ClanPerks() {}

    /** Открытие уровня. Порядок не важен для хранения (в БД не пишется), важен для показа. */
    public enum Perk {
        /** Сам тег и первые символы герба — с основания. */
        TAG(1),
        /** Рамка карточки игрока в профиле лобби в цвете клана. */
        CARD_FRAME(2),
        /** 5 цветов тега ({@link ClanLevels#COLORS_4_LEVEL}). */
        COLORS_5(ClanLevels.COLORS_4_LEVEL),
        /** Нашивка с гербом клана. */
        PATCH(3),
        /** Рамки тега, набор 1 ({@link TagStyle.Frame#tier} 1). */
        TAG_FRAMES_1(4),
        /** Градиент тега. */
        GRADIENT(5),
        /** 9 цветов тега ({@link ClanLevels#COLORS_8_LEVEL}). */
        COLORS_9(ClanLevels.COLORS_8_LEVEL),
        /** Отделка ствола «Цвета клана». */
        CLAN_FINISH(6),
        /** Пульс тега. */
        PULSE(7),
        /** Перелив тега. */
        SHIMMER(8),
        /** Рамки тега, набор 2 ({@link TagStyle.Frame#tier} 2). */
        TAG_FRAMES_2(9),
        /** Все символы герба. */
        ALL_SYMBOLS(9),
        /** Золотой цвет тега ({@link ClanLevels#GOLD_LEVEL}). */
        GOLD(ClanLevels.GOLD_LEVEL);

        private final int level;

        Perk(int level) {
            this.level = level;
        }

        /** Уровень клана, с которого открыто. */
        public int level() {
            return level;
        }

        /** Ключ lang подписи: {@code pwp_core.clan.perk.<имя в нижнем регистре>}. */
        public String langKey() {
            return "pwp_core.clan.perk." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Открыто ли клану этого уровня. Уровни выключены — всё открыто. */
    public static boolean has(Perk perk, int level, SocialConfig c) {
        if (perk == null) return false;
        if (c != null && !c.on(SocialConfig.CLAN_LEVELS)) return true;
        return Math.max(1, level) >= perk.level();
    }

    /** Все открытия этого уровня и ниже. */
    public static Set<Perk> unlocked(int level, SocialConfig c) {
        Set<Perk> out = EnumSet.noneOf(Perk.class);
        for (Perk p : Perk.values()) if (has(p, level, c)) out.add(p);
        return out;
    }

    /** Что открывается ровно на уровне {@code level} (для ленты «новый уровень» и таблицы в «Обзоре»). */
    public static List<Perk> at(int level) {
        List<Perk> out = new ArrayList<>();
        for (Perk p : Perk.values()) if (p.level() == level) out.add(p);
        return out;
    }

    /**
     * Ближайший уровень выше {@code level}, на котором что-то открывается, или -1 (всё открыто). Уровни выключены — -1.
     */
    public static int nextUnlockLevel(int level, SocialConfig c) {
        if (c != null && !c.on(SocialConfig.CLAN_LEVELS)) return -1;
        int best = -1;
        for (Perk p : Perk.values()) {
            if (p.level() > level && (best < 0 || p.level() < best)) best = p.level();
        }
        return best;
    }

    /**
     * Примерно сколько матчей до уровня {@code target} при {@code xpPerMatch} опыта клану за матч (среднее по клану за
     * неделю). 0 — уже там; -1 — не посчитать (нет опыта за матч или уровень вне шкалы). Округление вверх: игрок
     * должен увидеть честное «ещё ~N», а не заниженное (урок Plarium, план §2).
     */
    public static int matchesTo(long xp, int target, int xpPerMatch) {
        if (target < 1 || target > ClanLevels.MAX_LEVEL) return -1;
        long need = ClanLevels.levelStart(target) - Math.max(0, xp);
        if (need <= 0) return 0;
        if (xpPerMatch <= 0) return -1;
        long n = (need + xpPerMatch - 1) / xpPerMatch;
        return n > Integer.MAX_VALUE ? -1 : (int) n;
    }
}
