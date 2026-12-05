package com.pwp.coreclient.ui.color;

import java.util.List;

/**
 * Палитра смысла — ЕДИНСТВЕННОЕ место, где задаются цвета команд, своих/врагов и «хорошо/плохо». Клиент кладёт её в
 * тему ({@code TeamColors.apply} → {@code PWPTheme}, {@code HudTheme}, {@code WTheme}) и в значки карты
 * ({@code MapIconRecolor}); рисующий код берёт цвета из темы и не зашивает свои. Тест {@code TeamPaletteTest}
 * проверяет различимость каждой пары в симуляции дальтонизма режима ({@link Cvd}).
 *
 * <p>Две группы цветов:
 * <ul>
 *   <li><b>метки</b> ({@link #friendly}, {@link #enemy}, {@link #squad}, {@link #command}, {@link #neutral}) —
 *       яркие значки и точки на карте, компасе, в мире: «свои/враг/мой отряд/приказ команды/ничья»;
 *   <li><b>заливки</b> — команды BLUE/RED на панелях (табло, выбор стороны, тикеты), их тёмный фон и светлый
 *       текст, и состояния «успех/опасность» (кнопки, полоски HP, отказ).
 * </ul>
 *
 * <p>Форма — второй канал смысла ({@link TeamShape}): враг — ромб, свой — круг. Цвет без формы не доходит до
 * ~8 % мужчин; форма без цвета работает у всех.
 */
public record TeamPalette(
        ColorVision vision,
        int friendly,
        int enemy,
        int squad,
        int command,
        int neutral,
        int teamBlue,
        int teamBlueDark,
        int teamBlueText,
        int teamRed,
        int teamRedDark,
        int teamRedText,
        int success,
        int successLight,
        int danger,
        int dangerText) {

    /** Серый «ничьей» точки и нейтральных меток — одинаков во всех режимах. */
    public static final int NEUTRAL = 0xFFB0B4B8;

    /** Обычная палитра: ровно прежние цвета темы и значков (до режима дальтоника). */
    public static final TeamPalette NORMAL = new TeamPalette(
            ColorVision.NORMAL,
            0xFF3D8EF0, // свои: корпус значков «_g» (generate_map_icons.py SIDES)
            0xFFE5413A, // враг: «_r»
            0xFF5DAA35, // свой отряд: зелёный (= SUCCESS_LIGHT)
            0xFFF2B630, // команда / запросы: «_y»
            NEUTRAL,
            0xFF2E87C1,
            0xFF14384F,
            0xFF7DBDE8,
            0xFFA23124,
            0xFF4A1610,
            0xFFE8806F,
            0xFF2D8834,
            0xFF5DAA35,
            0xFFA23124,
            0xFFE2594A);

    /** Протанопия и дейтеранопия: пара синий/оранжевый, отряд голубой, команда светло-жёлтая. */
    private static final int[] RED_GREEN = {0xFF3278FF, 0xFFFF8200, 0xFF82EBFF, 0xFFFFF596};
    /** Тританопия: голубой/красный, отряд мятный, команда розовая (жёлтый у тританопа — розоватый). */
    private static final int[] BLUE_YELLOW = {0xFF0096E6, 0xFFEB2D37, 0xFF96FFC8, 0xFFFFBEE1};
    /** Высокий контраст: насыщенные цвета прежнего смысла. */
    private static final int[] HIGH = {0xFF00A0FF, 0xFFFF3220, 0xFF00FFAA, 0xFFFFF000};

    /** Кандидаты в цвет отряда и команды для режима «Свой цвет» (выбирается самый далёкий от своих/врагов). */
    private static final List<Integer> SQUAD_CANDIDATES = List.of(0xFF82EBFF, 0xFF96FFC8, 0xFFE65AE6, 0xFFF0F0F0);

    private static final List<Integer> COMMAND_CANDIDATES = List.of(0xFFFFF596, 0xFFFFBEE1, 0xFFF0F0F0, 0xFF82EBFF);

    /** Палитра режима; {@code friend}/{@code foe} нужны только для {@link ColorVision#CUSTOM}. */
    public static TeamPalette of(ColorVision vision, TeamHue friend, TeamHue foe) {
        if (vision == null) return NORMAL;
        return switch (vision) {
            case NORMAL -> NORMAL;
            case PROTANOPIA, DEUTERANOPIA -> build(vision, RED_GREEN, 0xFF1E78B4, 0xFF5CC8F0, 0xFFB35C00, 0xFFFF9A3C);
            case TRITANOPIA -> build(vision, BLUE_YELLOW, 0xFF2E8B57, 0xFF6FD69A, 0xFFB4232D, 0xFFFF6B75);
            case HIGH_CONTRAST -> build(vision, HIGH, 0xFF1E9E46, 0xFF3CFF8C, 0xFFC82814, 0xFFFF6A5A);
            case CUSTOM -> custom(friend, foe);
        };
    }

    private static TeamPalette build(ColorVision v, int[] marks, int ok, int okLight, int bad, int badText) {
        int blue = fill(marks[0]), red = fill(marks[1]);
        return new TeamPalette(
                v,
                marks[0],
                marks[1],
                marks[2],
                marks[3],
                NEUTRAL,
                blue,
                dark(blue),
                text(marks[0]),
                red,
                dark(red),
                text(marks[1]),
                ok,
                okLight,
                bad,
                badText);
    }

    private static TeamPalette custom(TeamHue friend, TeamHue foe) {
        TeamHue f = friend == null ? TeamHue.BLUE : friend;
        TeamHue e = foe == null || foe == f ? farthest(f) : foe;
        int squad = pick(SQUAD_CANDIDATES, f.mark, e.mark);
        int command = pick(COMMAND_CANDIDATES, f.mark, e.mark, squad);
        TeamPalette base = build(ColorVision.CUSTOM, RED_GREEN, 0xFF1E78B4, 0xFF5CC8F0, 0xFFB35C00, 0xFFFF9A3C);
        int blue = fill(f.mark), red = fill(e.mark);
        return new TeamPalette(
                ColorVision.CUSTOM,
                f.mark,
                e.mark,
                squad,
                command,
                NEUTRAL,
                blue,
                dark(blue),
                text(f.mark),
                red,
                dark(red),
                text(e.mark),
                base.success,
                base.successLight,
                base.danger,
                base.dangerText);
    }

    /** Цвет врага, если в «Своём цвете» выбрали два одинаковых: самый непохожий на цвет своих. */
    static TeamHue farthest(TeamHue f) {
        TeamHue best = TeamHue.ORANGE;
        double bd = -1;
        for (TeamHue h : TeamHue.values()) {
            if (h == f) continue;
            double d = worstDelta(h.mark, f.mark);
            if (d > bd) {
                bd = d;
                best = h;
            }
        }
        return best;
    }

    /** Из кандидатов — тот, чьё худшее ΔE (обычное зрение, протан, дейтан) до занятых цветов и серого больше всех. */
    private static int pick(List<Integer> candidates, int... taken) {
        int best = candidates.get(0);
        double bd = -1;
        for (int c : candidates) {
            double d = worstDelta(c, NEUTRAL);
            for (int t : taken) d = Math.min(d, worstDelta(c, t));
            if (d > bd) {
                bd = d;
                best = c;
            }
        }
        return best;
    }

    private static double worstDelta(int a, int b) {
        return Math.min(
                Cvd.deltaE(a, b), Math.min(Cvd.deltaE(a, b, Cvd.Kind.DEUTAN), Cvd.deltaE(a, b, Cvd.Kind.PROTAN)));
    }

    /** Заливка панели из цвета метки: чуть темнее, чтобы белый текст на ней читался. */
    static int fill(int mark) {
        return Cvd.mix(mark, 0xFF000000, 0.22);
    }

    /** Тёмный фон команды (подложки, виньетка смерти). */
    static int dark(int fill) {
        return Cvd.mix(fill, 0xFF000000, 0.62);
    }

    /** Цвет текста команды на тёмной панели. */
    static int text(int mark) {
        return Cvd.mix(mark, 0xFFFFFFFF, 0.35);
    }

    /** Метки по смыслу (порядок — {@link TeamShape.Relation}). */
    public int mark(TeamShape.Relation r) {
        return switch (r) {
            case FRIENDLY -> friendly;
            case ENEMY -> enemy;
            case SQUAD -> squad;
            case COMMAND -> command;
            case NEUTRAL -> neutral;
        };
    }

    /**
     * Цвет текста из сообщения сервера (ChatFormatting 0xRRGGBB): зелёный → «успех», красный → «опасность» палитры
     * (отказы и «Снаряжение получено» в плашке фидбека HUD). Остальные цвета и обычный режим — как есть.
     */
    public int recolorText(int rgb) {
        if (vision == ColorVision.NORMAL) return rgb;
        return switch (rgb & 0xFFFFFF) {
            case 0x55FF55, 0x00AA00 -> successLight & 0xFFFFFF; // GREEN, DARK_GREEN
            case 0xFF5555, 0xAA0000 -> dangerText & 0xFFFFFF; // RED, DARK_RED
            default -> rgb;
        };
    }

    /** Тёмный ободок значка карты того же тона (как в {@code generate_map_icons.py}). */
    public static int rimOf(int mark) {
        return Cvd.mix(mark, 0xFF000000, 0.84);
    }
}
