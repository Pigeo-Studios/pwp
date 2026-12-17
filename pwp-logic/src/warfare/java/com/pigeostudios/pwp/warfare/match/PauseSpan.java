package com.pigeostudios.pwp.warfare.match;

/**
 * Отрезок паузы матча и сдвиг абсолютных меток матча на его длину. Пауза (админ или перемирие) замораживает бой,
 * а метки «до тика N» (срок ралли, приказы и пинги, замок точки, ограничение тимкиллера, начало нока) иначе
 * истекли бы, пока все стоят. При снятии паузы каждая ещё не истёкшая к началу паузы метка сдвигается на длину
 * паузы. В памяти: пауза, пережившая рестарт процесса, отсчитывается с первого тика после загрузки.
 */
public final class PauseSpan {
    private boolean active;
    private long since;

    /** Пауза идёт (начало отмечено). */
    public boolean active() {
        return active;
    }

    /** Пауза началась в тик {@code tick}; повтор, пока пауза идёт, ничего не меняет. */
    public void begin(long tick) {
        if (active) return;
        active = true;
        since = tick;
    }

    /** Пауза кончилась в тик {@code tick}: её длина в тиках (0 — паузы не было). */
    public long end(long tick) {
        if (!active) return 0;
        active = false;
        return Math.max(0, tick - since);
    }

    /**
     * Метка-срок {@code deadline} после паузы длиной {@code dt}, кончившейся в {@code now}: не истёкшая к началу паузы
     * (позже {@code now - dt}) сдвигается на {@code dt}; истёкшая раньше и незаданная (≤ 0) — как была.
     */
    public static long shift(long deadline, long now, long dt) {
        if (deadline <= 0 || dt <= 0) return deadline;
        return deadline > now - dt ? deadline + dt : deadline;
    }
}
