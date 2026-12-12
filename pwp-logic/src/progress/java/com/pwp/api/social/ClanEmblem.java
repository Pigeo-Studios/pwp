package com.pwp.api.social;

import java.util.List;
import java.util.Locale;

/**
 * Герб клана из готовых частей ({@code docs/CLAN_PARTY_STYLE_PLAN.md} §4.2): форма, символ, тёмный фон и цвет символа
 * из открытых цветов тега ({@link ClanLevels#TAG_COLORS}). Картинки не загружаются — модерировать нечего. Хранится
 * строкой {@code форма:символ:фон:цвет} (id формы и символа — навсегда, новые — в конец списков; генератор значков
 * {@code tools/generate_clan_emblems.py} рисует по тем же спискам). Одна проверка для core (сохранение) и мода
 * (редактор вида клана).
 */
public record ClanEmblem(String shape, String symbol, int bg, int fg) {
    /** Формы щита. Порядок = порядок в генераторе; новые — в конец. */
    public static final List<String> SHAPES =
            List.of("shield", "round", "diamond", "pennant", "chevron", "hex", "square", "cross");

    /**
     * Символы. Первые {@link #BASE_SYMBOLS} доступны с основания, остальные открываются уровнями (все — {@link
     * ClanPerks.Perk#ALL_SYMBOLS}). Порядок = порядок в генераторе; новые — в конец.
     */
    public static final List<String> SYMBOLS = List.of(
            "star",
            "skull",
            "wings",
            "crosshair",
            "arrow",
            "lightning",
            "crown",
            "anchor",
            // ↑ с основания (BASE_SYMBOLS); ↓ открываются уровнями
            "wolf",
            "raven",
            "bear",
            "eagle",
            "snake",
            "tank",
            "helicopter",
            "rifle",
            "knife",
            "grenade",
            "helmet",
            "flame",
            "mountain",
            "oak",
            "sword",
            "axe",
            "compass",
            "tower",
            "moon",
            "sun");

    public static final int BASE_SYMBOLS = 8;
    /** Сколько символов добавляет каждый уровень после первого. */
    public static final int SYMBOLS_PER_LEVEL = 3;

    /** Тёмные фоны герба (RGB): на любом из них любой цвет тега читается. Порядок — навсегда. */
    public static final int[] BACKGROUNDS = {
        0x1A1C1E, // уголь
        0x2B3320, // олива
        0x1B2740, // ночь
        0x3A1C1C, // бордо
        0x2A1F3D, // слива
        0x123332, // хвоя
        0x3A2A14, // охра
        0x2E2E2E // графит
    };

    /** Герб по умолчанию: щит, звезда, уголь, обычный цвет. */
    public static final ClanEmblem DEFAULT = new ClanEmblem("shield", "star", 0, 0);

    /** Сколько символов открыто клану этого уровня. Уровни выключены — все. */
    public static int symbolsUnlocked(int level, SocialConfig c) {
        if (ClanPerks.has(ClanPerks.Perk.ALL_SYMBOLS, level, c)) return SYMBOLS.size();
        int n = BASE_SYMBOLS + (Math.max(1, level) - 1) * SYMBOLS_PER_LEVEL;
        return Math.min(SYMBOLS.size(), n);
    }

    /** Уровень, с которого открыт символ (1 — с основания), или -1 для неизвестного. */
    public static int symbolLevel(String symbol) {
        int i = SYMBOLS.indexOf(symbol);
        if (i < 0) return -1;
        if (i < BASE_SYMBOLS) return 1;
        int lvl = 1 + (i - BASE_SYMBOLS + SYMBOLS_PER_LEVEL) / SYMBOLS_PER_LEVEL;
        return Math.min(lvl, ClanPerks.Perk.ALL_SYMBOLS.level());
    }

    /** Строка хранения. */
    public String encode() {
        return shape + ":" + symbol + ":" + bg + ":" + fg;
    }

    /** RGB фона. */
    public int bgRgb() {
        return bg >= 0 && bg < BACKGROUNDS.length ? BACKGROUNDS[bg] : BACKGROUNDS[0];
    }

    /** RGB символа. */
    public int fgRgb() {
        return ClanLevels.rgb(fg);
    }

    /**
     * Разбор строки хранения; битая, пустая или с неизвестными частями — {@link #DEFAULT} (старые кланы без герба и
     * удалённые части не ломают показ).
     */
    public static ClanEmblem parse(String s) {
        if (s == null || s.isBlank()) return DEFAULT;
        String[] p = s.trim().toLowerCase(Locale.ROOT).split(":");
        if (p.length != 4) return DEFAULT;
        try {
            ClanEmblem e = new ClanEmblem(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            return e.wellFormed() ? e : DEFAULT;
        } catch (NumberFormatException ex) {
            return DEFAULT;
        }
    }

    private boolean wellFormed() {
        return SHAPES.contains(shape)
                && SYMBOLS.contains(symbol)
                && bg >= 0
                && bg < BACKGROUNDS.length
                && fg >= 0
                && fg < ClanLevels.TAG_COLORS.length;
    }

    /**
     * Можно ли клану этого уровня поставить такой герб: null или код отказа ({@code pwp_core.clan.deny.<код>}):
     * {@code emblem_bad} (неизвестная часть), {@code emblem_symbol_locked}, {@code emblem_color_locked}.
     */
    public static String deny(ClanEmblem e, int level, SocialConfig c) {
        if (e == null || !e.wellFormed()) return "emblem_bad";
        if (SYMBOLS.indexOf(e.symbol) >= symbolsUnlocked(level, c)) return "emblem_symbol_locked";
        if (!ClanLevels.colorAllowed(e.fg, level, c)) return "emblem_color_locked";
        return null;
    }

    /** Герб, который показывать клану этого уровня: сохранённый, если ещё разрешён, иначе {@link #DEFAULT}. */
    public static ClanEmblem shown(String raw, int level, SocialConfig c) {
        ClanEmblem e = parse(raw);
        return deny(e, level, c) == null ? e : DEFAULT;
    }
}
