package com.pwp.coreclient.ui.color;

/**
 * Режим цветового зрения (настройка «Цвета и дальтонизм», {@code access.color_vision}). Палитру режима строит
 * {@link TeamPalette#of}; что меняется в игре — {@code docs/COLORBLIND.md}.
 */
public enum ColorVision {
    /** Как задумано: синие свои, красные враги, зелёный отряд, жёлтые приказы команды. */
    NORMAL,
    /** Нет красных колбочек: красный тёмный и сливается с зелёным — враги оранжевые, свои синие, отряд голубой. */
    PROTANOPIA,
    /** Нет зелёных колбочек (самый частый, ~5 % мужчин): та же пара синий/оранжевый. */
    DEUTERANOPIA,
    /** Нет синих колбочек (редко): синий путается с зелёным, жёлтый с розовым — свои голубые, враги красные. */
    TRITANOPIA,
    /** Высокий контраст: ярче и насыщеннее для слабого зрения и ярких экранов. */
    HIGH_CONTRAST,
    /** Свой цвет своих и врагов (две настройки ниже), отряд и команда подбираются, чтобы не слиться с ними. */
    CUSTOM;

    /** Симуляция, которой проверяется палитра режима (обычное зрение — без симуляции). */
    public Cvd.Kind simulated() {
        return switch (this) {
            case PROTANOPIA -> Cvd.Kind.PROTAN;
            case DEUTERANOPIA, CUSTOM -> Cvd.Kind.DEUTAN;
            case TRITANOPIA -> Cvd.Kind.TRITAN;
            default -> Cvd.Kind.NONE;
        };
    }
}
