package com.pigeostudios.pwp.warfare.match;

/**
 * Степень победы по доле оставшихся тикетов победителя от его стартовых. Доли, а не числа: в малых режимах тикетов
 * меньше. Пороги — 1/16, 1/8 и 3/8 (50/100/300 из 800). Проигравшему показывается парная степень поражения.
 *
 * <p>Сервер считает степень сам и шлёт её код клиенту: тикеты врага клиенту не уходят.
 */
public enum VictoryDegree {
    /** Старт неизвестен (старый мир, бесконечные тикеты) — экран без степени. */
    NONE,
    /** До 1/16 стартовых: «пиррова победа» / «почётное поражение». */
    PYRRHIC,
    /** До 1/8: «незначительная победа» / «незначительное поражение». */
    MARGINAL,
    /** До 3/8: «полная победа» / «полное поражение». */
    DECISIVE,
    /** Больше 3/8: «сокрушительная победа» / «разгром». */
    CRUSHING;

    /** Код для пакета: имя в нижнем регистре, часть ключа lang {@code pwpwarfare.victory.degree.<код>.win|lose}. */
    public String code() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static VictoryDegree fromCode(String code) {
        if (code == null || code.isEmpty()) return NONE;
        for (VictoryDegree d : values()) {
            if (d.code().equals(code)) return d;
        }
        return NONE;
    }

    /**
     * @param winnerLeft тикетов осталось у победителя
     * @param winnerStart тикетов было у победителя на старте боя (0 и меньше — неизвестно)
     * @param unlimited значение «бесконечных» тикетов режима (стрельбище, разминка) — степени нет
     */
    public static VictoryDegree of(int winnerLeft, int winnerStart, int unlimited) {
        if (winnerStart <= 0 || winnerStart >= unlimited) return NONE;
        long left = Math.max(0, winnerLeft);
        // целочисленно, без float: left/start <= 1/16  <=>  16*left <= start
        if (16L * left <= winnerStart) return PYRRHIC;
        if (8L * left <= winnerStart) return MARGINAL;
        if (8L * left <= 3L * winnerStart) return DECISIVE;
        return CRUSHING;
    }
}
