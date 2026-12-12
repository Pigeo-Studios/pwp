package com.pwp.api.social;

import java.util.Locale;

/**
 * Вид тега клана ({@code docs/CLAN_PARTY_STYLE_PLAN.md} §4.1): эффект, два цвета палитры {@link ClanLevels#TAG_COLORS}
 * и рамка. Хранится строкой {@code ЭФФЕКТ:цвет1:цвет2:РАМКА}; старый номер цвета ({@code tag_color}) — {@link
 * #solid}. Одна формула для core (проверка открытий), сервера (застывший градиент в ванильном чате и Tab) и клиента
 * (анимация на своих экранах PWP — табло, лобби, «Сообщество», профиль). Цвет буквы — {@link #rgbAt}: при {@code
 * still} (ванильный чат, настройка «Меньше анимации», выключатель сервера) время не участвует.
 *
 * <p>Перелив основателя (адский огонь, {@code FounderFx}) — только OWNER; палитры тега его не повторяют.
 */
public record TagStyle(Effect effect, int c1, int c2, Frame frame) {
    /** Эффект. Имена — навсегда (хранятся в БД). */
    public enum Effect {
        /** Один цвет {@code c1}. */
        SOLID(null, false),
        /** Градиент {@code c1 → c2} по буквам. */
        GRADIENT(ClanPerks.Perk.GRADIENT, false),
        /** Градиент (или цвет) мягко дышит яркостью. */
        PULSE(ClanPerks.Perk.PULSE, true),
        /** Бегущий блик по градиенту. */
        SHIMMER(ClanPerks.Perk.SHIMMER, true),
        /** Золото сезона: свой золотой градиент с бликом, цвета клана не участвуют. Топ рейтинга сезона. */
        SEASON_GOLD(null, true),
        /** Кубок: серебро с бликом. Победитель турнира. */
        CUP(null, true);

        private final ClanPerks.Perk perk;
        private final boolean animated;

        Effect(ClanPerks.Perk perk, boolean animated) {
            this.perk = perk;
            this.animated = animated;
        }

        /** Открытие уровня, которое нужно (null — не по уровню: всегда или по награде). */
        public ClanPerks.Perk perk() {
            return perk;
        }

        /** Меняется ли во времени (на застывших поверхностях рисуется кадром «t = 0»). */
        public boolean animated() {
            return animated;
        }

        /** Награда, а не уровень: сезон или турнир. */
        public boolean award() {
            return this == SEASON_GOLD || this == CUP;
        }
    }

    /** Рамка тега: символы шрифта Minecraft. Имена — навсегда. */
    public enum Frame {
        SQUARE("[", "]", 0),
        ROUND("(", ")", 1),
        ANGLE("«", "»", 1),
        CURLY("{", "}", 1),
        STAR("★", "★", 2),
        DIAMOND("◆", "◆", 2),
        BARS("‖", "‖", 2);

        public final String open;
        public final String close;
        /** 0 — всегда, 1 — {@link ClanPerks.Perk#TAG_FRAMES_1}, 2 — {@link ClanPerks.Perk#TAG_FRAMES_2}. */
        public final int tier;

        Frame(String open, String close, int tier) {
            this.open = open;
            this.close = close;
            this.tier = tier;
        }

        /** Открытие уровня, которое нужно (null — всегда). */
        public ClanPerks.Perk perk() {
            return tier == 0 ? null : tier == 1 ? ClanPerks.Perk.TAG_FRAMES_1 : ClanPerks.Perk.TAG_FRAMES_2;
        }
    }

    /** Золото сезона (концы градиента). */
    public static final int GOLD_A = 0xFFB020;

    public static final int GOLD_B = 0xFFE9A0;
    /** Серебро кубка. */
    public static final int SILVER_A = 0xB8C2D0;

    public static final int SILVER_B = 0xF4F7FA;
    /** Цвет блика перелива. */
    public static final int GLINT = 0xFFFFFF;

    /** Период дыхания пульса и прохода блика, мс. */
    public static final long PULSE_MS = 2000;

    public static final long SHIMMER_MS = 2400;
    /**
     * Пульс светлеет к белому до этой доли и обратно (не темнеет: тёмный кадр уронил бы контраст ультрамарина ниже
     * читаемого).
     */
    public static final double PULSE_GLOW = 0.3;
    /** Сила блика в центре (доля смешивания с {@link #GLINT}). */
    public static final double GLINT_MIX = 0.55;

    public static final TagStyle DEFAULT = new TagStyle(Effect.SOLID, 0, 0, Frame.SQUARE);

    /** Старый номер цвета ({@code clans.tag_color}) как вид: один цвет в квадратных скобках. */
    public static TagStyle solid(int color) {
        int c = color >= 0 && color < ClanLevels.TAG_COLORS.length ? color : 0;
        return new TagStyle(Effect.SOLID, c, c, Frame.SQUARE);
    }

    /** Строка хранения. */
    public String encode() {
        return effect.name() + ":" + c1 + ":" + c2 + ":" + frame.name();
    }

    /**
     * Разбор строки хранения. Пусто — {@link #solid}({@code legacyColor}); битая строка или неизвестные части — то же
     * (вид не должен ломать показ ника).
     */
    public static TagStyle parse(String s, int legacyColor) {
        if (s == null || s.isBlank()) return solid(legacyColor);
        String[] p = s.trim().split(":");
        if (p.length != 4) return solid(legacyColor);
        try {
            Effect e = Effect.valueOf(p[0].toUpperCase(Locale.ROOT));
            Frame f = Frame.valueOf(p[3].toUpperCase(Locale.ROOT));
            int a = Integer.parseInt(p[1]), b = Integer.parseInt(p[2]);
            if (!validColor(a) || !validColor(b)) return solid(legacyColor);
            return new TagStyle(e, a, b, f);
        } catch (IllegalArgumentException ex) {
            return solid(legacyColor);
        }
    }

    private static boolean validColor(int c) {
        return c >= 0 && c < ClanLevels.TAG_COLORS.length;
    }

    /** Номер цвета для старых мест, где тег — один цвет (первый цвет вида). */
    public int legacyColor() {
        return c1;
    }

    /** Тег в рамке: {@code [TAG]}, {@code «TAG»}… */
    public String framed(String tag) {
        return frame.open + (tag == null ? "" : tag) + frame.close;
    }

    /**
     * Можно ли клану поставить такой вид: null или код отказа ({@code pwp_core.clan.deny.<код>}): {@code style_bad},
     * {@code style_locked} (эффект или рамка не открыты уровнем), {@code color_locked}, {@code style_award} (нет
     * награды сезона/турнира), {@code style_off} (сервер выключил анимированные теги).
     *
     * @param seasonTop клан в топе прошлого сезона (право на {@link Effect#SEASON_GOLD})
     * @param cupHolder клан держит кубок турнира (право на {@link Effect#CUP})
     * @param animatedAllowed сервер разрешает анимированные теги
     */
    public static String deny(
            TagStyle s, int level, SocialConfig c, boolean seasonTop, boolean cupHolder, boolean animatedAllowed) {
        if (s == null || s.effect == null || s.frame == null || !validColor(s.c1) || !validColor(s.c2))
            return "style_bad";
        if (s.effect.animated() && !animatedAllowed) return "style_off";
        if (s.effect == Effect.SEASON_GOLD && !seasonTop) return "style_award";
        if (s.effect == Effect.CUP && !cupHolder) return "style_award";
        if (s.effect.perk() != null && !ClanPerks.has(s.effect.perk(), level, c)) return "style_locked";
        if (s.frame.perk() != null && !ClanPerks.has(s.frame.perk(), level, c)) return "style_locked";
        if (!s.effect.award()) {
            if (!ClanLevels.colorAllowed(s.c1, level, c)) return "color_locked";
            if (s.usesSecondColor() && !ClanLevels.colorAllowed(s.c2, level, c)) return "color_locked";
        }
        return null;
    }

    /**
     * Вид, который показывать клану этого уровня: сохранённый, если он ещё разрешён, иначе один цвет — старый номер,
     * если он открыт, или обычный. Уровень мог упасть (выключили уровни, поменяли пороги), награда — истечь: показ не
     * должен давать того, что сейчас поставить нельзя.
     */
    public static TagStyle shown(
            String raw,
            int legacyColor,
            int level,
            SocialConfig c,
            boolean seasonTop,
            boolean cupHolder,
            boolean animatedAllowed) {
        TagStyle s = parse(raw, legacyColor);
        if (deny(s, level, c, seasonTop, cupHolder, animatedAllowed) == null) return s;
        return solid(ClanLevels.colorAllowed(legacyColor, level, c) ? legacyColor : 0);
    }

    /** Участвует ли второй цвет (градиент, пульс и перелив по двум цветам). */
    public boolean usesSecondColor() {
        return effect == Effect.GRADIENT || effect == Effect.PULSE || effect == Effect.SHIMMER;
    }

    /** Концы градиента вида (RGB). */
    private int endA() {
        return switch (effect) {
            case SEASON_GOLD -> GOLD_A;
            case CUP -> SILVER_A;
            default -> ClanLevels.rgb(c1);
        };
    }

    private int endB() {
        return switch (effect) {
            case SEASON_GOLD -> GOLD_B;
            case CUP -> SILVER_B;
            case SOLID -> ClanLevels.rgb(c1);
            default -> ClanLevels.rgb(c2);
        };
    }

    /**
     * Цвет буквы {@code i} из {@code length} (рамка — тоже буквы) в момент {@code timeMs} (RGB без альфы).
     *
     * @param still застывший кадр: ванильный чат и Tab, «Меньше анимации», сервер выключил анимацию
     */
    public int rgbAt(int i, int length, long timeMs, boolean still) {
        int n = Math.max(1, length);
        double pos = n == 1 ? 0 : Math.max(0, Math.min(1, i / (double) (n - 1)));
        int base = readable(mix(endA(), endB(), pos));
        if (still || !effect.animated()) return base;
        if (effect == Effect.PULSE) {
            double phase = Math.floorMod(timeMs, PULSE_MS) / (double) PULSE_MS;
            return mix(base, GLINT, PULSE_GLOW * (0.5 - 0.5 * Math.cos(phase * 2 * Math.PI)));
        }
        // блик идёт слева направо с запасом за края, чтобы входил и уходил плавно
        double phase = Math.floorMod(timeMs, SHIMMER_MS) / (double) SHIMMER_MS;
        double center = -2 + phase * (n + 3);
        double w = Math.max(0, 1 - Math.abs(i - center) / 1.5);
        return mix(base, GLINT, GLINT_MIX * w);
    }

    /** Тёмная плашка, на которой рисуется тег (фон панелей PWP и подложка HUD). */
    public static final int PANEL = 0x0D0C0B;
    /** Контраст WCAG текста тега к {@link #PANEL}: ниже — не читается. */
    public static final double MIN_CONTRAST = 4.5;

    /**
     * Середина градиента двух цветов бывает темнее обоих концов (ультрамарин → малиновый): такую букву осветляем к
     * белому, пока не станет читаемой.
     */
    static int readable(int rgb) {
        int c = rgb;
        for (int step = 0; step < 12 && contrast(c, PANEL) < MIN_CONTRAST; step++) c = mix(c, GLINT, 0.1);
        return c;
    }

    /** Контраст WCAG 2.x (1..21). */
    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    static double luminance(int rgb) {
        return 0.2126 * lin((rgb >> 16) & 0xFF) + 0.7152 * lin((rgb >> 8) & 0xFF) + 0.0722 * lin(rgb & 0xFF);
    }

    private static double lin(int c) {
        double v = c / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Смесь RGB (t=0 — a, t=1 — b). */
    static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
