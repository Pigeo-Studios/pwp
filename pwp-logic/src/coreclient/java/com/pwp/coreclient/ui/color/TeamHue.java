package com.pwp.coreclient.ui.color;

/**
 * Цвет на выбор для режима «Свой цвет» ({@link ColorVision#CUSTOM}): свои и враги — любые два разных из списка.
 * {@link #mark} — яркий цвет значков на карте и компасе, заливки панелей темнее ({@link TeamPalette#of}).
 */
public enum TeamHue {
    BLUE(0xFF3278FF),
    CYAN(0xFF3CD2FF),
    GREEN(0xFF46C846),
    YELLOW(0xFFFFE13C),
    ORANGE(0xFFFF8200),
    RED(0xFFEB2D37),
    MAGENTA(0xFFE65AE6),
    WHITE(0xFFF0F0F0);

    public final int mark;

    TeamHue(int mark) {
        this.mark = mark;
    }
}
