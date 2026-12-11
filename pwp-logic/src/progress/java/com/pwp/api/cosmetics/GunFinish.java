package com.pwp.api.cosmetics;

import java.util.Locale;

/**
 * Отделка ствола TaCZ (решение владельца 30.11.2026, docs/SKINS_CASES_PLAN.md 2.2 C): процедурный узор поверх родной
 * текстуры ствола, считается на клиенте; файлы ганпаков не меняются и не раздаются. Одна отделка — на все стволы
 * игрока (кроме тех, где надет свой display-скин). Выключатель — {@code gunFinishes} в {@code pwpwarfare-common.toml}.
 *
 * <p>Как ложится: тёмные детали родной текстуры (металл, ствол, винты) остаются тёмными — узор идёт по «мебели» и
 * корпусу, ствол читается двухцветным, как настоящий скин. Плотность узора — от размера текстуры
 * ({@link #DENSITY} пикселей узора на сторону), поэтому на пистолете и винтовке пятна одного размера.
 *
 * <p>Ступени — как у кейса ({@link CaseGrade}); ★ — анимированные ({@link #animated}), каждая реже любого ножа
 * (★ делят 0,25 % на четверых). Анимация — {@link #apply(int, int, int, int, int, double)} со временем в секундах,
 * клиент перерисовывает текстуру ~10 раз в секунду.
 *
 * <p>Каталог core: {@code slotType = FINISH}, {@code modelPath = finish:<id>}, {@code rarity} = ступень кейса. Сервер
 * ставит на ствол NBT {@link #TAG} = id отделки; клиент по нему подменяет текстуру (миксин в рендер TaCZ). Пакет
 * компилируется в pwp-core и core-service: core сеет «Оружейный кейс» прямо из этого списка.
 */
public enum GunFinish {
    // Ширпотреб — двухцветные: краска + тёмный металл
    FIELD(CaseGrade.CONSUMER, "Полевой", Style.TWO_TONE, 0x5E6A3E, 0x1C1E18),
    DESERT(CaseGrade.CONSUMER, "Пустыня", Style.TWO_TONE, 0xC2A878, 0x2A2418),
    STEEL(CaseGrade.CONSUMER, "Воронёная сталь", Style.ANODIZED, 0x6A727C),
    // Промышленное — классические камуфляжи, каждый своей формы
    WOODLAND(CaseGrade.INDUSTRIAL, "Лес", Style.BLOTCH, 0x485632, 0x2E3C24, 0x685238, 0x1A1A14),
    TIGER(CaseGrade.INDUSTRIAL, "Тигровый камыш", Style.TIGER, 0x8C7A44, 0x2A2A1A),
    SPLINTER(CaseGrade.INDUSTRIAL, "Осколок", Style.SPLINTER, 0xBCC0A2, 0x6E7A54, 0x2C3224),
    // Армейское
    DIGITAL(CaseGrade.MILSPEC, "Цифра", Style.DIGITAL, 0x7A9058, 0x46583A, 0xAEB486, 0x22261C),
    HEX(CaseGrade.MILSPEC, "Соты", Style.HEX, 0x3A4048, 0x8A96A4),
    CARBON(CaseGrade.MILSPEC, "Карбон", Style.CARBON, 0x262A30, 0x565C66),
    // Запрещённое
    HORNET(CaseGrade.RESTRICTED, "Шершень", Style.STRIPES, 0xD47A1E, 0x1A1410),
    COBALT(CaseGrade.RESTRICTED, "Кобальт", Style.ANODIZED, 0x2850B4),
    REDLINE(CaseGrade.RESTRICTED, "Красная линия", Style.ACCENT_LINE, 0x34343A, 0xE0302E),
    // Засекреченное
    SUNSET(CaseGrade.CLASSIFIED, "Закат", Style.GRADIENT, 0xFFD650, 0xFF8228, 0xDC3278, 0x5A1E8C),
    GRAFFITI(CaseGrade.CLASSIFIED, "Граффити", Style.GRAFFITI, 0xE8E4DA, 0xFF3C78, 0x2AC8FF, 0xFFD228, 0x6EE046),
    CHROME(CaseGrade.CLASSIFIED, "Хром", Style.CHROME, 0x2C3038, 0xEEF2F6),
    // Тайное
    GILDED(CaseGrade.COVERT, "Позолота", Style.ENGRAVED, 0xB48A2A, 0xFFE08A),
    GLACIER(CaseGrade.COVERT, "Ледник", Style.ICE, 0x9CD2F0, 0xE8F8FF, 0x3C78B4),
    DAMASCUS(CaseGrade.COVERT, "Дамаск", Style.WAVES, 0x4C5056, 0xD0D6DC),
    // ★ — анимированные, реже ножей
    MAGMA(CaseGrade.EXTRAORDINARY, "Магма", Style.MAGMA, 0x3A2A26, 0xFF6410, 0xFFDC50),
    NEON(CaseGrade.EXTRAORDINARY, "Неоновый контур", Style.NEON, 0x262A3A, 0x2AF0FF, 0xFF3CC8),
    PRISM(CaseGrade.EXTRAORDINARY, "Перелив", Style.PRISM, 0x000000),
    STORM(CaseGrade.EXTRAORDINARY, "Гроза", Style.STORM, 0x2C3A5C, 0x5A70A8, 0xDCEBFF),

    // праздничные (Новый год 2026/27, docs/HOLIDAY_EVENTS_PLAN.md §5.1): не из оружейного кейса — магазин события,
    // дорожка и общая цель ({@link #event()}); узоры — существующие стили, свои палитры
    NY_FROST(CaseGrade.CLASSIFIED, "Иней", Style.ICE, 0xD8ECFA, 0xFFFFFF, 0x6A9CC8),
    NY_GARLAND(CaseGrade.EXTRAORDINARY, "Гирлянда", Style.NEON, 0x1C3424, 0xFF4A3A, 0xFFD24A),
    NY_ORNAMENT(CaseGrade.CLASSIFIED, "Ёлочный шар", Style.CHROME, 0x8A1424, 0xFFD8DE),
    NY_TANGERINE(CaseGrade.RESTRICTED, "Мандарин", Style.GRADIENT, 0xFFB436, 0xFF8018, 0xE85C0A, 0x3C6E2A);

    /** NBT ствола: id отделки (ставит только сервер PWP). */
    public static final String TAG = "PwpFinish";

    public static final String SLOT = "FINISH";
    public static final String PREFIX = "finish:";

    /** Сила наложения на светлые части: 1 — только узор (с тенями родной текстуры), 0 — родная текстура. */
    public static final float STRENGTH = 0.9F;
    /**
     * Узор считается в сетке DENSITY×DENSITY на всю текстуру — одинаковая плотность на любом стволе. Крупно нарочно:
     * развёртка ствола порезана на мелкие куски-грани, мелкий узор рвётся по ним в «месиво»; крупный ложится на каждую
     * грань почти одним цветом (как покраска по деталям).
     */
    public static final int DENSITY = 36;
    /** Ниже этой яркости пиксель — «металл»: остаётся тёмным (двухцветный вид). */
    static final double METAL = 0.17;

    enum Style {
        TWO_TONE,
        ANODIZED,
        BLOTCH,
        TIGER,
        SPLINTER,
        DIGITAL,
        HEX,
        CARBON,
        STRIPES,
        ACCENT_LINE,
        GRADIENT,
        GRAFFITI,
        CHROME,
        ENGRAVED,
        ICE,
        WAVES,
        MAGMA,
        NEON,
        PRISM,
        STORM
    }

    public final CaseGrade grade;
    /** Название в каталоге core (русское); игроку — ключ lang {@link #langKey()}. */
    public final String nameRu;
    /** Узор меняется со временем (★). */
    public final boolean animated;

    private final Style style;
    private final int[] palette;

    GunFinish(CaseGrade grade, String nameRu, Style style, int... palette) {
        this.grade = grade;
        this.nameRu = nameRu;
        this.style = style;
        this.palette = palette;
        this.animated = style == Style.MAGMA || style == Style.NEON || style == Style.PRISM || style == Style.STORM;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Праздничная отделка: в оружейный кейс не кладётся, выдаётся событием (магазин, дорожка, цель). */
    public boolean event() {
        return name().startsWith("NY_");
    }

    /** skinId в каталоге: {@code finish_woodland}. */
    public String skinId() {
        return "finish_" + id();
    }

    public String modelPath() {
        return PREFIX + id();
    }

    public String langKey() {
        return "pwp_cosmetics.finish." + id();
    }

    /**
     * Можно ли красить ствол {@code gunId} ({@code cib:ak74}) при списке разрешённых паков {@code packs} — неймспейсы
     * GunId ({@code gunFinishPacks}); {@code *} — все. Пустой список — ни один.
     */
    public static boolean packAllowed(String gunId, java.util.Collection<String> packs) {
        if (gunId == null || packs == null || packs.isEmpty()) return false;
        int c = gunId.indexOf(':');
        String ns = c > 0 ? gunId.substring(0, c) : "minecraft";
        for (String p : packs) {
            String v = p == null ? "" : p.trim().toLowerCase(Locale.ROOT);
            if (v.equals("*") || v.equals(ns)) return true;
        }
        return false;
    }

    public static GunFinish of(String id) {
        if (id == null) return null;
        String v = id.trim();
        if (v.startsWith(PREFIX)) v = v.substring(PREFIX.length());
        for (GunFinish f : values()) if (f.id().equals(v)) return f;
        return null;
    }

    /** Отделка из определения каталога ({@code FINISH}, {@code finish:<id>}) или null. */
    public static GunFinish parse(String slotType, String modelPath) {
        if (!SLOT.equals(slotType) || modelPath == null || !modelPath.startsWith(PREFIX)) return null;
        return of(modelPath);
    }

    /** NBT ствола: износ экземпляра отделки, тысячные 0..999 ({@link ItemTraits}). */
    public static final String WEAR_TAG = "PwpFinishWear";
    /** NBT ствола: узор экземпляра 0..999 ({@link ItemTraits#PATTERN_MAX}) — сдвиг узора по модели. */
    public static final String SEED_TAG = "PwpFinishSeed";
    /** Цвет пыли и грязи (серо-бежевый). */
    static final int DUST = 0xA89C84;

    /** Пиксель родной текстуры с отделкой (статичный кадр, без износа). */
    public int apply(int argb, int x, int y, int w, int h) {
        return apply(argb, x, y, w, h, 0);
    }

    /** То же в момент {@code t} без износа. */
    public int apply(int argb, int x, int y, int w, int h, double t) {
        return apply(argb, x, y, w, h, t, 0);
    }

    /**
     * Пиксель родной текстуры (ARGB) с отделкой в момент {@code t} секунд. Светлые части — цвет узора × яркость родного
     * пикселя (тени и надписи остаются), тёмные («металл») — родные, чуть темнее; светящиеся детали узора (магма, неон,
     * молния) горят поверх всего. Прозрачность — родная.
     */
    public int apply(int argb, int x, int y, int w, int h, double t, int wearMilli) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        double lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        double k = (double) DENSITY / Math.max(1, Math.max(w, h));
        double u = x * k, v = y * k;
        int p = rgb(u, v, t);
        int glow = glow(u, v, t);
        // металл: тёмное остаётся родным, узор на нём лишь лёгким оттенком
        double metal = lum < METAL ? 1 - lum / METAL : 0;
        double s = STRENGTH * (1 - 0.85 * metal);
        double kk = 0.40 + 1.0 * lum;
        int pr = clamp((int) Math.round(((p >> 16) & 0xFF) * kk));
        int pg = clamp((int) Math.round(((p >> 8) & 0xFF) * kk));
        int pb = clamp((int) Math.round((p & 0xFF) * kk));
        int nr = clamp((int) Math.round(r + (pr - r) * s));
        int ng = clamp((int) Math.round(g + (pg - g) * s));
        int nb = clamp((int) Math.round(b + (pb - b) * s));
        if (wearMilli > 0) {
            int worn = wear((nr << 16) | (ng << 8) | nb, r, g, b, u, v, wearMilli);
            nr = (worn >> 16) & 0xFF;
            ng = (worn >> 8) & 0xFF;
            nb = worn & 0xFF;
        }
        if (glow != 0) {
            double ga = ((glow >>> 24) & 0xFF) / 255.0;
            nr = clamp((int) Math.round(nr + (((glow >> 16) & 0xFF) - nr) * ga));
            ng = clamp((int) Math.round(ng + (((glow >> 8) & 0xFF) - ng) * ga));
            nb = clamp((int) Math.round(nb + ((glow & 0xFF) - nb) * ga));
        }
        return (a << 24) | (nr << 16) | (ng << 8) | nb;
    }

    /**
     * Износ поверх отделки (0..999 тысячных, как у экземпляра): краска выцветает, мелкие сколы открывают металл
     * (родной пиксель, чуть светлее — «голая сталь»), по впадинам ложится пыль. «Новый» (&lt; 70) почти чистый, «Боевой»
     * (≥ 450) — сколы, пыль, потёртости; так ствол не выглядит залитым одной тёмной краской.
     */
    int wear(int painted, int r0, int g0, int b0, double u, double v, int wearMilli) {
        double w = Math.max(0, Math.min(999, wearMilli)) / 999.0;
        int seed = 4049;
        int pr = (painted >> 16) & 0xFF, pg = (painted >> 8) & 0xFF, pb = painted & 0xFF;
        // выцветание: к серому
        double grey = 0.299 * pr + 0.587 * pg + 0.114 * pb;
        double fade = 0.3 * w;
        pr = (int) Math.round(pr + (grey - pr) * fade);
        pg = (int) Math.round(pg + (grey - pg) * fade);
        pb = (int) Math.round(pb + (grey - pb) * fade);
        // сколы: мелкий шум выше порога → металл
        double chip = noise(u * 1.4, v * 1.4, 2.0, seed) * 0.6 + noise(u, v, 4, seed + 1) * 0.4;
        if (chip > 0.9 - 0.32 * w) { // сколы растут ровно с износом
            pr = clamp((int) Math.round(r0 * 1.15 + 18));
            pg = clamp((int) Math.round(g0 * 1.15 + 18));
            pb = clamp((int) Math.round(b0 * 1.15 + 18));
        }
        // пыль: крупные пятна и мелкая крошка
        double dust = noise(u, v, 10, seed + 2) * 0.75 + noise(u * 2, v * 2, 3, seed + 3) * 0.25;
        double da = Math.max(0, dust - (0.8 - 0.3 * w)) * 1.3 * Math.pow(w, 0.7);
        pr = (int) Math.round(pr + (((DUST >> 16) & 0xFF) - pr) * Math.min(0.4, da));
        pg = (int) Math.round(pg + (((DUST >> 8) & 0xFF) - pg) * Math.min(0.4, da));
        pb = (int) Math.round(pb + ((DUST & 0xFF) - pb) * Math.min(0.4, da));
        return (clamp(pr) << 16) | (clamp(pg) << 8) | clamp(pb);
    }

    // ---------------------------------------------------------------- узор по объёму (модель в игре)

    /** Цвет кубика модели и светится ли он. {@code r,g,b} — множители 0..1 цвета вершин, {@code glow} — полная яркость. */
    public record CubeTint(float r, float g, float b, boolean glow) {}

    /**
     * Цвет кубика модели ствола по его центру ({@code x,y,z} — единицы модели, 1/16 блока) и размерам: узор идёт по
     * объёму модели непрерывно (развёртка текстуры порезана на тысячи граней — узор по ней превращается в месиво).
     * Текстуру при этом клиент делает нейтральной ({@link #neutral}) — детали и тени от неё, цвет — отсюда.
     * {@code minSide} — самая тонкая сторона кубика: тонкие детали (спуск, мушка, планки) — акценты у части отделок.
     */
    public CubeTint cube(double x, double y, double z, double minSide, double t, int wearMilli) {
        return cube(x, y, z, minSide, t, wearMilli, 0);
    }

    /** То же с узором экземпляра {@code seed} (0..999, {@link ItemTraits}): узор сдвинут по модели ({@link #seedShift}). */
    public CubeTint cube(double x, double y, double z, double minSide, double t, int wearMilli, int seed) {
        double[] sh = seedShift(seed);
        x += sh[0];
        y += sh[1];
        z += sh[2];
        int packed = pattern(x, y, z, minSide < THIN, t);
        int rgb = packed & 0xFFFFFF;
        boolean glow = (packed & GLOW_BIT) != 0;
        // износ: краска выцветает к серому, часть кубиков — сколы до металла (нейтральная текстура как есть)
        if (wearMilli > 0 && !glow) {
            double w = Math.max(0, Math.min(999, wearMilli)) / 999.0;
            int grey =
                    (int) Math.round(0.299 * ((rgb >> 16) & 0xFF) + 0.587 * ((rgb >> 8) & 0xFF) + 0.114 * (rgb & 0xFF));
            rgb = mix(rgb, (grey << 16) | (grey << 8) | grey, 0.35 * w);
            if (noise3(x, y, z, 6, ordinal() * 7919 + 116) > 1 - 0.18 * w * w) rgb = 0xC8C8C8;
        }
        return new CubeTint(((rgb >> 16) & 0xFF) / 255F, ((rgb >> 8) & 0xFF) / 255F, (rgb & 0xFF) / 255F, glow);
    }

    /** Тоньше этого (самая тонкая сторона кубика, единицы модели) — «тонкая деталь»: акцент у части отделок. */
    static final double THIN = 0.75;

    private static final int GLOW_BIT = 1 << 24;

    /**
     * Цвет узора в точке модели (RGB; бит 24 — точка светится). Один узор для кубика целиком ({@link #cube}) и для
     * текселя запечённой текстуры ({@link #texel}); {@code x} — поперёк ствола, {@code y} — вверх, {@code z} — вдоль.
     */
    int pattern(double x, double y, double z, boolean thin, double t) {
        int seed = ordinal() * 7919 + 17;
        int[] c = palette;
        int rgb;
        boolean glow = false;
        switch (style) {
            case TWO_TONE -> rgb = thin ? c[1] : c[0];
            case ANODIZED -> rgb = c[0];
            case BLOTCH -> {
                double n = noise3(x, y, z, 11, seed);
                int i = Math.min(c.length - 1, (int) (n * c.length * 0.999));
                if (noise3(x + 40, y, z, 8, seed + 7) > 0.78) i = c.length - 1;
                rgb = c[i];
            }
            case TIGER -> rgb = Math.sin(z * 0.32 + noise3(x, y, z, 10, seed) * 5) > 0.3 ? c[1] : c[0];
            case SPLINTER -> {
                double n = noise3(Math.floor((z + y * 0.6) / 5) * 5, Math.floor(y / 4) * 4, x, 11, seed);
                rgb = c[Math.min(c.length - 1, (int) (n * c.length * 0.999))];
            }
            case DIGITAL -> rgb =
                    c[(int) (hash3(Math.floor(x / 4), Math.floor(y / 4), Math.floor(z / 4), seed) * c.length * 0.999)];
            case HEX -> rgb = thin || hexEdge(z / 6, y / 6) < 0.12 ? c[1] : c[0];
            case CARBON -> rgb =
                    ((int) (Math.floor(x / 2) + Math.floor(y / 2) + Math.floor(z / 2)) & 1) == 0 ? c[0] : c[1];
            case STRIPES -> rgb =
                    ((int) Math.floor((z + y * 1.4 + noise3(x, y, z, 14, seed) * 5) / 7)) % 2 == 0 ? c[0] : c[1];
            case ACCENT_LINE -> rgb = thin ? c[1] : c[0];
            case GRADIENT -> rgb = ramp(c, 0.5 + z / 60 + y / 160);
            case GRAFFITI -> {
                int pick = 0;
                for (int i = 1; i < c.length; i++) if (noise3(x, y, z, 9, seed + i * 31) > 0.6) pick = i;
                rgb = c[pick];
            }
            case CHROME -> rgb = mix(c[0], c[1], 0.35 + 0.65 * (Math.sin(y * 0.45 + z * 0.04) + 1) / 2);
            case ENGRAVED -> rgb = thin ? shade(c[0], 0.7) : mix(c[0], c[1], 0.45 + 0.45 * noise3(x, y, z, 14, seed));
            case ICE -> rgb = mix(c[2], c[1], 0.3 + 0.7 * noise3(x, y, z, 12, seed));
            case WAVES -> rgb = mix(c[0], c[1], (Math.sin(z * 0.3 + Math.sin(y * 0.45) * 2.2) + 1) / 2);
            case MAGMA -> {
                double d = Math.abs(noise3(x + t * 2.5, y - t, z, 9, seed) - 0.5);
                double pulse = 0.8 + 0.2 * Math.sin(t * 2.2 + z * 0.1);
                if (d < 0.07) {
                    rgb = shade(d < 0.03 ? c[2] : c[1], pulse);
                    glow = true;
                } else rgb = c[0];
            }
            case NEON -> {
                double wave = Math.sin(z * 0.15 + y * 0.12 - t * 4);
                if (thin && wave > -0.2) {
                    rgb = shade(((int) Math.floor((z + 200) / 18)) % 2 == 0 ? c[1] : c[2], 0.55 + 0.45 * wave);
                    glow = true;
                } else rgb = c[0];
            }
            case PRISM -> {
                double hue = (z + y * 0.7) / 80 + t * 0.12;
                rgb = hsv(hue - Math.floor(hue), 0.7, 1.0);
            }
            case STORM -> {
                rgb = mix(c[0], c[1], noise3(x + t * 3, y, z, 12, seed));
                double phase = t % 3.1;
                if (phase < 0.3) {
                    int bolt = (int) Math.floor(t / 3.1);
                    double path = (hash(bolt, 1, seed) - 0.5) * 30 + (noise3(y, bolt * 13, 0, 4, seed) - 0.5) * 10;
                    if (Math.abs(z - path) < 2.5) {
                        rgb = mix(rgb, c[2], 1 - phase / 0.3);
                        glow = true;
                    }
                }
            }
            default -> rgb = 0xFFFFFF;
        }
        return (rgb & 0xFFFFFF) | (glow ? GLOW_BIT : 0);
    }

    /**
     * Сдвиг узора по модели для узора экземпляра {@code seed} (0..999): у двух экземпляров одной отделки пятна и полосы
     * лежат в разных местах, как pattern seed в CS. 0 — без сдвига (старые предметы, проба админа).
     */
    public static double[] seedShift(int seed) {
        int s = Math.max(0, Math.min(ItemTraits.PATTERN_MAX, seed));
        if (s == 0) return new double[] {0, 0, 0};
        return new double[] {
            (hash(s, 11, 7001) - 0.5) * 64, (hash(s, 23, 7002) - 0.5) * 96, (hash(s, 37, 7003) - 0.5) * 400
        };
    }

    /** Ширина кромки, где краска стирается первой, при полном износе (единицы модели). */
    static final double EDGE_WIDTH = 0.9;

    /**
     * Тексель запечённой текстуры ствола (ARGB): узор в точке модели {@code x,y,z} (уже в системе модели, сдвиг
     * {@link #seedShift} добавляется здесь) поверх светотени родного пикселя. Износ — как у настоящей краски: первой
     * стирается на открытых кромках ({@code edge} — расстояние до ближайшей открытой кромки детали в единицах модели,
     * {@link Double#MAX_VALUE} — кромки рядом нет), сколы открывают родной пиксель {@code nativeArgb}, по плоскостям —
     * выцветание и пыль. {@code detail} — множитель светотени детали ({@link #detailOnPart}). Светящихся деталей нет —
     * анимированные отделки (★) запекать нельзя, они идут цветом кубиков.
     */
    public int texel(
            double x,
            double y,
            double z,
            double minSide,
            int seed,
            int wearMilli,
            double edge,
            int nativeArgb,
            double detail) {
        int a = nativeArgb >>> 24;
        if (a == 0) return nativeArgb;
        double[] sh = seedShift(seed);
        double px = x + sh[0], py = y + sh[1], pz = z + sh[2];
        int rgb = pattern(px, py, pz, minSide < THIN, 0) & 0xFFFFFF;
        if (wearMilli > 0) {
            double w = Math.max(0, Math.min(999, wearMilli)) / 999.0;
            int sd = ordinal() * 7919 + 4049;
            // сколы: мелкий шум + кромка; на кромке порог ниже тем сильнее, чем больше износ
            double chip = noise3(px, py, pz, 1.8, sd) * 0.6 + noise3(px, py, pz, 5, sd + 1) * 0.4;
            double width = 0.25 + EDGE_WIDTH * w;
            if (edge < width) {
                double e = 1 - edge / width;
                // кромка стирается не вся: участками — по низкой частоте
                double along = Math.max(0, noise3(px, py, pz, 7, sd + 5) - 0.35) * 1.5;
                chip += e * along * 0.5 * Math.pow(w, 0.8);
            }
            if (chip > 0.95 - 0.24 * w) {
                // голый материал — родной пиксель, чуть светлее (потёртый)
                int r0 = (nativeArgb >> 16) & 0xFF, g0 = (nativeArgb >> 8) & 0xFF, b0 = nativeArgb & 0xFF;
                return (a << 24)
                        | (clamp((int) Math.round(r0 * 1.12 + 14)) << 16)
                        | (clamp((int) Math.round(g0 * 1.12 + 14)) << 8)
                        | clamp((int) Math.round(b0 * 1.12 + 14));
            }
            int grey =
                    (int) Math.round(0.299 * ((rgb >> 16) & 0xFF) + 0.587 * ((rgb >> 8) & 0xFF) + 0.114 * (rgb & 0xFF));
            rgb = mix(rgb, (grey << 16) | (grey << 8) | grey, 0.3 * w);
            double dust = noise3(px, py, pz, 9, sd + 2) * 0.75 + noise3(px, py, pz, 2.5, sd + 3) * 0.25;
            double da = Math.max(0, dust - (0.8 - 0.3 * w)) * 1.3 * Math.pow(w, 0.7);
            rgb = mix(rgb, DUST, Math.min(0.4, da));
        }
        return (a << 24) | shade(rgb, detail);
    }

    /**
     * Светотень детали под краской, множитель 0,45..1 (как {@link #neutralOnPart}): от родной текстуры остаются только
     * отклонения пикселя от средней яркости детали {@code partLum} — швы, тени, надписи.
     */
    public static double detailOnPart(int argb, double partLum) {
        return Math.max(0.45, Math.min(1.0, PAINT_TONE + (lum(argb) - partLum) * DETAIL));
    }

    /**
     * Сплошная покраска (★, «Тайное», хром): узор и по дереву, металлу и прицельным, как у редких скинов; остальные —
     * только корпус, пластиковая мебель и магазин, ствол и дерево родные (что из чего — {@code GunParts}, pwp-game).
     */
    public boolean wrap() {
        return grade.ordinal() >= CaseGrade.COVERT.ordinal() || style == Style.CHROME;
    }

    private static double lum(int argb) {
        return (0.299 * ((argb >> 16) & 0xFF) + 0.587 * ((argb >> 8) & 0xFF) + 0.114 * (argb & 0xFF)) / 255.0;
    }

    /**
     * Диапазон яркости текстуры ствола {lo, hi} — 5-й и 95-й перцентили непрозрачных пикселей: светотень нейтральной
     * текстуры считается от него (у каждого пака своя «темнота» — ствол не чернеет и не выцветает).
     */
    public static double[] lumRange(int[] argb) {
        int[] hist = new int[256];
        int n = 0;
        for (int p : argb) {
            if ((p >>> 24) < 16) continue;
            hist[(int) Math.round(lum(p) * 255)]++;
            n++;
        }
        if (n == 0) return new double[] {0, 1};
        int lo = -1, hi = 255, acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (lo < 0 && acc >= n * 0.05) lo = i;
            if (acc >= n * 0.95) {
                hi = i;
                break;
            }
        }
        return new double[] {lo / 255.0, Math.max(lo + 13, hi) / 255.0};
    }

    /** Тон краски на детали: средний пиксель крашеной детали после {@link #neutralOnPart}. */
    public static final double PAINT_TONE = 0.80;
    /** Во сколько раз усилить отклонения от среднего детали (швы, тени, надписи). */
    public static final double DETAIL = 1.6;

    /**
     * Нейтральный пиксель под крашеной деталью: краска кроет деталь одинаково, чёрный пластик или серый металл под ней —
     * неважно; от родной текстуры остаются только отклонения от среднего детали ({@code partLum} — средняя яркость
     * пикселей этого кубика): швы, тени, надписи. Без этого узор на чёрной рамке и тёмной коробке выходил почти чёрным,
     * а на светлом кожухе того же ствола — ярким. Износ — пыль по впадинам.
     */
    public static int neutralOnPart(int argb, double partLum, int x, int y, int w, int h, int wearMilli) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        double k = Math.max(0.45, Math.min(1.0, PAINT_TONE + (lum(argb) - partLum) * DETAIL));
        int lv = clamp((int) Math.round(k * 255));
        int out = (lv << 16) | (lv << 8) | lv;
        if (wearMilli > 0) {
            double kk = (double) DENSITY / Math.max(1, Math.max(w, h));
            double ww = Math.max(0, Math.min(999, wearMilli)) / 999.0;
            double dust = noise(x * kk, y * kk, 6, 4051);
            double da = Math.max(0, dust - (0.8 - 0.3 * ww)) * 1.3 * Math.pow(ww, 0.7);
            out = mix(out, DUST, Math.min(0.35, da));
        }
        return (a << 24) | out;
    }

    /** Яркость пикселя 0..1 (для среднего детали в {@link #neutralOnPart}). */
    public static double luminance(int argb) {
        return lum(argb);
    }

    /**
     * Нейтральный пиксель родной текстуры для 3D-узора: цвет даёт кубик ({@link #cube}), текстура — светотень и швы в
     * контрасте своей текстуры ({@code lo..hi} из {@link #lumRange}: тёмное → 0,45, светлое → 1). Запасной путь, когда
     * пиксель не принадлежит ни одной детали ({@link #neutralOnPart}). Износ — пыль по впадинам.
     */
    public static int neutral(int argb, double lo, double hi, int x, int y, int w, int h, int wearMilli) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        double kl = Math.max(0, Math.min(1, (lum(argb) - lo) / Math.max(0.05, hi - lo)));
        int lv = clamp((int) Math.round((0.45 + 0.55 * kl) * 255));
        int out = (lv << 16) | (lv << 8) | lv;
        if (wearMilli > 0) {
            double k = (double) DENSITY / Math.max(1, Math.max(w, h));
            double ww = Math.max(0, Math.min(999, wearMilli)) / 999.0;
            double dust = noise(x * k, y * k, 6, 4051);
            double da = Math.max(0, dust - (0.8 - 0.3 * ww)) * 1.3 * Math.pow(ww, 0.7);
            out = mix(out, DUST, Math.min(0.35, da));
        }
        return (a << 24) | out;
    }

    static double hash3(double x, double y, double z, int s) {
        return hash(
                (int) Math.floor(x * 4) * 73856093 ^ (int) Math.floor(z * 4) * 19349663, (int) Math.floor(y * 4), s);
    }

    static double noise3(double x, double y, double z, double scale, int s) {
        // две плоскости шума — дёшево и без швов по осям; среднее двух сжимает разброс к 0,5 — растягиваем обратно,
        // иначе камуфляж выходит почти одноцветным
        double n = 0.5 * noise(z, y, scale, s) + 0.5 * noise(x * 1.7 + z * 0.5, y + z * 0.3, scale, s + 101);
        return Math.max(0, Math.min(0.999, (n - 0.5) * 2.0 + 0.5));
    }

    /** Цвет узора в координатах сетки DENSITY (RGB). */
    int rgb(double u, double v, double t) {
        int seed = ordinal() * 7919 + 17;
        int[] c = palette;
        return switch (style) {
            case TWO_TONE -> shade(c[0], 0.92 + 0.16 * noise(u, v, 6, seed));
            case ANODIZED -> {
                // матовый металл: продольная «шлифовка» + редкие царапины
                double brush = noise(u * 0.3, v * 2, 3, seed);
                yield shade(c[0], 0.86 + 0.22 * brush);
            }
            case BLOTCH -> {
                double n = noise(u, v * 1.3, 14, seed);
                double n2 = noise(u + 40, v * 1.3, 9, seed + 7);
                int i = (int) (n * c.length * 0.999);
                if (n2 > 0.75) i = c.length - 1;
                yield c[Math.min(i, c.length - 1)];
            }
            case TIGER -> {
                // вертикальные мазки, изогнутые шумом — «камыш»
                double s = Math.sin(u * 0.55 + noise(u, v, 10, seed) * 6 + noise(u, v, 4, seed + 3) * 1.5);
                yield s > 0.35 ? c[1] : c[0];
            }
            case SPLINTER -> {
                // угловатые осколки: шум в повёрнутых координатах, ступенями
                double ru = u * 0.8 + v * 0.45, rv = v * 0.8 - u * 0.45;
                double n = noise(Math.floor(ru / 6) * 6, Math.floor(rv / 3) * 3, 14, seed);
                yield c[Math.min(c.length - 1, (int) (n * c.length * 0.999))];
            }
            case DIGITAL -> c[(int) (hash((int) (u / 4), (int) (v / 4), seed) * c.length * 0.999)];
            case HEX -> {
                double d = hexEdge(u / 6, v / 6);
                yield d < 0.12 ? c[1] : c[0];
            }
            case CARBON -> {
                // мелкое плетение, но мягкое (низкий контраст) — не рябит
                double cell = 1.0;
                int cx = (int) Math.floor(u / cell), cy = (int) Math.floor(v / cell);
                boolean warp = ((cx + cy) & 1) == 0;
                double f = warp ? (u % cell) / cell : (v % cell) / cell;
                yield mix(c[0], c[1], 0.35 + 0.3 * Math.sin(Math.PI * f));
            }
            case STRIPES -> {
                double s = u + v * 1.4 + noise(u, v, 12, seed) * 5;
                yield ((int) Math.floor(s / 7)) % 2 == 0 ? c[0] : c[1];
            }
            case ACCENT_LINE -> {
                double band = Math.abs(v - DENSITY * 0.5 - Math.sin(u * 0.05) * 6);
                yield band < 2.2 ? c[1] : c[0];
            }
            case GRADIENT -> ramp(c, u / DENSITY + 0.15 * v / DENSITY);
            case GRAFFITI -> {
                // светлая основа, цветные кляксы с потёками вниз
                int out = c[0];
                for (int i = 1; i < c.length; i++) {
                    double blob = noise(u, v * 0.8, 11, seed + i * 31);
                    boolean drip = blob > 0.55 && noise(u * 2, Math.floor(v / 10) * 0.3, 3, seed + i * 13) > 0.7;
                    if (blob > 0.68 || drip) {
                        out = c[i];
                        break;
                    }
                }
                yield out;
            }
            case CHROME -> {
                // отражение: полосы неба/земли по высоте, чуть волнистые
                double s = Math.sin(v * 0.18 + Math.sin(u * 0.04) * 1.2);
                yield mix(c[0], c[1], Math.pow((s + 1) / 2, 0.6));
            }
            case ENGRAVED -> {
                // золото с гравировкой-вензелями
                double vine = Math.abs(Math.sin(u * 0.3 + Math.sin(v * 0.3) * 2.5) * Math.cos(v * 0.25 + u * 0.08));
                yield vine < 0.12 ? shade(c[0], 0.6) : mix(c[0], c[1], 0.45 + 0.4 * noise(u, v, 10, seed));
            }
            case ICE -> {
                double[] f = cell(u / 10, v / 10, seed);
                yield f[1] - f[0] < 0.08 ? c[1] : mix(c[2], c[0], 0.35 + 0.65 * f[0]);
            }
            case WAVES -> {
                double s = Math.sin(u * 0.18 + Math.sin(v * 0.4 + u * 0.05) * 2.2);
                yield mix(c[0], c[1], (s + 1) / 2);
            }
            case MAGMA -> shade(c[0], 0.85 + 0.3 * noise(u, v, 8, seed));
            case NEON -> c[0];
            case PRISM -> {
                // радужный хром: оттенок плывёт по диагонали и во времени
                double hue = (u + v) / (DENSITY * 1.2) + t * 0.12 + 0.15 * Math.sin(v * 0.2);
                yield hsv(hue - Math.floor(hue), 0.75, 0.95);
            }
            case STORM -> {
                double n = noise(u + t * 6, v, 18, seed) * 0.6 + noise(u * 2 + t * 10, v * 2, 9, seed + 5) * 0.4;
                yield mix(c[0], c[1], n);
            }
        };
    }

    /** Светящиеся детали поверх всего (ARGB с альфой силы свечения) или 0. */
    int glow(double u, double v, double t) {
        int seed = ordinal() * 7919 + 17;
        int[] c = palette;
        switch (style) {
            case MAGMA -> {
                // трещины текут (шум сдвигается), свечение дышит
                double d = Math.abs(noise(u + t * 3, v - t * 1.5, 16, seed) - 0.5);
                double pulse = 0.75 + 0.25 * Math.sin(t * 2.2 + u * 0.05);
                if (d < 0.03) return argb(pulse, c[2]);
                if (d < 0.07) return argb(0.85 * pulse, c[1]);
                return 0;
            }
            case NEON -> {
                // контур-схема: линии по сетке, по ним бежит импульс
                boolean line = Math.abs((u % 9) - 4.5) < 0.45 || Math.abs((v % 9) - 4.5) < 0.45;
                if (!line) return 0;
                double wave = Math.sin((u + v) * 0.12 - t * 4);
                int col = ((int) Math.floor((u + v) / 64)) % 2 == 0 ? c[1] : c[2];
                return argb(0.35 + 0.65 * Math.max(0, wave), col);
            }
            case STORM -> {
                // вспышка молнии раз в ~3 с: ломаная линия, гаснет за 0,3 с
                double phase = t % 3.1;
                if (phase > 0.3) return 0;
                int bolt = (int) Math.floor(t / 3.1);
                double path =
                        DENSITY * 0.3 + hash(bolt, 1, seed) * DENSITY * 0.4 + (noise(v, bolt * 13, 6, seed) - 0.5) * 26;
                double dist = Math.abs(u - path);
                double a = (1 - phase / 0.3) * (dist < 1.2 ? 1 : dist < 4 ? 0.35 : 0);
                return a <= 0 ? 0 : argb(a, c[2]);
            }
            default -> {
                return 0;
            }
        }
    }

    // ---------------------------------------------------------------- шум и цвет

    static double hash(int x, int y, int s) {
        long n = (x * 374761393L + y * 668265263L + s * 2147483647L) & 0xFFFFFFFFL;
        n = ((n ^ (n >>> 13)) * 1274126177L) & 0xFFFFFFFFL;
        return ((n ^ (n >>> 16)) & 0xFFFF) / 65536.0;
    }

    static double noise(double x, double y, double scale, int s) {
        double fx = x / scale, fy = y / scale;
        int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
        double tx = fx - ix, ty = fy - iy;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        double a = hash(ix, iy, s), b = hash(ix + 1, iy, s), c = hash(ix, iy + 1, s), d = hash(ix + 1, iy + 1, s);
        double top = a + (b - a) * tx, bot = c + (d - c) * tx;
        return top + (bot - top) * ty;
    }

    /** Ячеистый шум: расстояния до ближайшей и второй точки (для кристаллов льда). */
    static double[] cell(double x, double y, int s) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double d1 = 9, d2 = 9;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                double px = ix + dx + hash(ix + dx, iy + dy, s), py = iy + dy + hash(ix + dx, iy + dy, s + 1);
                double d = Math.hypot(px - x, py - y);
                if (d < d1) {
                    d2 = d1;
                    d1 = d;
                } else if (d < d2) d2 = d;
            }
        }
        return new double[] {Math.min(1, d1), Math.min(1, d2)};
    }

    /** Близость к краю шестиугольника соты (0 — на линии). */
    static double hexEdge(double x, double y) {
        double q = x * 2.0 / 3.0, r = (-x / 3.0 + Math.sqrt(3) / 3.0 * y);
        double cx = Math.round(q), cz = Math.round(r), cy = Math.round(-q - r);
        double dx = Math.abs(cx - q), dz = Math.abs(cz - r), dy = Math.abs(cy + q + r);
        double m = Math.max(dx, Math.max(dy, dz));
        return Math.abs(0.5 - m);
    }

    static int hsv(double h, double s, double v) {
        double i = Math.floor(h * 6), f = h * 6 - i;
        double p = v * (1 - s), q = v * (1 - f * s), tt = v * (1 - (1 - f) * s);
        double r, g, b;
        switch ((int) i % 6) {
            case 0 -> {
                r = v;
                g = tt;
                b = p;
            }
            case 1 -> {
                r = q;
                g = v;
                b = p;
            }
            case 2 -> {
                r = p;
                g = v;
                b = tt;
            }
            case 3 -> {
                r = p;
                g = q;
                b = v;
            }
            case 4 -> {
                r = tt;
                g = p;
                b = v;
            }
            default -> {
                r = v;
                g = p;
                b = q;
            }
        }
        return (clamp((int) (r * 255)) << 16) | (clamp((int) (g * 255)) << 8) | clamp((int) (b * 255));
    }

    static int mix(int c0, int c1, double t) {
        double k = Math.max(0, Math.min(1, t));
        int r = (int) Math.round(((c0 >> 16) & 0xFF) + ((((c1 >> 16) & 0xFF) - ((c0 >> 16) & 0xFF)) * k));
        int g = (int) Math.round(((c0 >> 8) & 0xFF) + ((((c1 >> 8) & 0xFF) - ((c0 >> 8) & 0xFF)) * k));
        int b = (int) Math.round((c0 & 0xFF) + (((c1 & 0xFF) - (c0 & 0xFF)) * k));
        return (r << 16) | (g << 8) | b;
    }

    static int shade(int c, double k) {
        return (clamp((int) Math.round(((c >> 16) & 0xFF) * k)) << 16)
                | (clamp((int) Math.round(((c >> 8) & 0xFF) * k)) << 8)
                | clamp((int) Math.round((c & 0xFF) * k));
    }

    static int ramp(int[] stops, double t) {
        double k = Math.max(0, Math.min(1, t)) * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) Math.floor(k));
        return mix(stops[i], stops[i + 1], k - i);
    }

    private static int argb(double a, int rgb) {
        return (clamp((int) Math.round(a * 255)) << 24) | (rgb & 0xFFFFFF);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
