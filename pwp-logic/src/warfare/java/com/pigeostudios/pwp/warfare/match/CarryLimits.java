package com.pigeostudios.pwp.warfare.match;

/** Сколько боец может нести того, что в бою не должно копиться без предела. */
public final class CarryLimits {
    private CarryLimits() {}

    /** Миномётные мины на одного бойца. */
    public static final int MORTAR_SHELLS = 8;

    /** Сколько лишних штук надо выложить. */
    public static int excess(int carried, int limit) {
        return Math.max(0, carried - limit);
    }
}
