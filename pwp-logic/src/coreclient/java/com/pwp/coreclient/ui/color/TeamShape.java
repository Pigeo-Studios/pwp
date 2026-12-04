package com.pwp.coreclient.ui.color;

/**
 * Форма как второй канал смысла «свой/враг» (поверх цвета {@link TeamPalette}): враг — ромб, свой — круг, приказ и
 * запрос команды — квадрат, ничья — без значка. Где рисуется — {@code docs/COLORBLIND.md}; значки — UI-кит
 * ({@code UIIcon.SHAPE_*}) и рамка-ромб у вражеских значков карты ({@code MapIconRecolor}).
 */
public final class TeamShape {
    private TeamShape() {}

    /** Кем приходится отметка смотрящему. */
    public enum Relation {
        FRIENDLY,
        ENEMY,
        SQUAD,
        COMMAND,
        NEUTRAL
    }

    public enum Shape {
        NONE,
        CIRCLE,
        DIAMOND,
        SQUARE
    }

    /** Настройка {@code access.team_shapes}: «Авто» — формы включены в любом режиме, кроме обычного. */
    public enum Mode {
        AUTO,
        ON,
        OFF
    }

    public static Shape of(Relation r) {
        if (r == null) return Shape.NONE;
        return switch (r) {
            case FRIENDLY, SQUAD -> Shape.CIRCLE;
            case ENEMY -> Shape.DIAMOND;
            case COMMAND -> Shape.SQUARE;
            case NEUTRAL -> Shape.NONE;
        };
    }

    /** Рисовать ли формы при этой настройке и режиме цвета. */
    public static boolean enabled(Mode mode, ColorVision vision) {
        if (mode == Mode.ON) return true;
        if (mode == Mode.OFF) return false;
        return vision != null && vision != ColorVision.NORMAL;
    }

    /**
     * Отношение команды {@code team} ("BLUE"/"RED"/прочее) к смотрящему из {@code myTeam}. Наблюдатель и игрок без
     * команды видят BLUE «своими» — так же, как карта красит технику ({@code SquadMapRenderer.friendly}).
     */
    public static Relation relation(String team, String myTeam) {
        if (team == null || !("BLUE".equals(team) || "RED".equals(team))) return Relation.NEUTRAL;
        String me = "BLUE".equals(myTeam) || "RED".equals(myTeam) ? myTeam : "BLUE";
        return team.equals(me) ? Relation.FRIENDLY : Relation.ENEMY;
    }
}
