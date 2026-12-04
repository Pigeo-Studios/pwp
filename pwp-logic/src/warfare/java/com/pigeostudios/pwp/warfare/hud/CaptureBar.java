package com.pigeostudios.pwp.warfare.hud;

/**
 * Полоса захвата точки на HUD (этап 3 редизайна HUD) — «перетягивание каната»: левая половина —
 * BLUE, правая — RED, центр — нейтраль. Чистая логика без Minecraft: положение маркера, направление
 * движения и состояние точки по данным {@code PacketSyncPoint} (owner, capturingTeam, progress,
 * captureRate, isContested, isLocked).
 *
 * <p>Сервер ({@code GameLogicEvents}) шлёт {@code capturingTeam} = команда, которая СЕЙЧАС влияет
 * на точку («NONE», если никто), а {@code captureRate} &gt; 0 — захват/укрепление, &lt; 0 —
 * нейтрализация чужого прогресса. Нейтральная точка с прогрессом и без влияния не знает, чей
 * прогресс, — тогда вызывающий передаёт запомненную команду ({@code lastTeam}).
 */
public final class CaptureBar {
    private CaptureBar() {}

    public static final String BLUE = "BLUE";
    public static final String RED = "RED";
    public static final String NEUTRAL = "NEUTRAL";
    public static final String NONE = "NONE";

    /** Состояние точки для подписи и иконки. */
    public enum State {
        /** Заблокирована (порядок AAS или таймер блокировки). */
        LOCKED,
        /** Обе команды на точке поровну (CaptureRules). */
        CONTESTED,
        /** Нейтральную точку захватывают. */
        CAPTURING,
        /** Сбивают чужой прогресс / чужую точку. */
        NEUTRALIZING,
        /** Владелец добирает прогресс до 100%. */
        SECURING,
        /** Точка чья-то, никто не влияет. */
        HELD,
        /** Нейтральная, никто не влияет. */
        NEUTRAL
    }

    /**
     * Команда, на чьей стороне прогресс: владелец, иначе команда-захватчик, иначе {@code lastTeam};
     * {@link #NONE}, если не известно.
     */
    public static String side(String owner, String capturingTeam, String lastTeam) {
        if (BLUE.equals(owner) || RED.equals(owner)) return owner;
        if (BLUE.equals(capturingTeam) || RED.equals(capturingTeam)) return capturingTeam;
        if (BLUE.equals(lastTeam) || RED.equals(lastTeam)) return lastTeam;
        return NONE;
    }

    /**
     * Чей прогресс на полосе с учётом хода: владелец; у нейтральной точки — команда-захватчик, а если она сбивает
     * чужой прогресс ({@code rate} &lt; 0) — её противник; иначе {@code lastTeam}. В отличие от {@link #side}, при
     * сбивании нейтральной точки полоса не перекрашивается в цвет того, кто сбивает.
     */
    public static String progressSide(String owner, String capturingTeam, int rate, String lastTeam) {
        if (BLUE.equals(owner) || RED.equals(owner)) return owner;
        if (BLUE.equals(capturingTeam) || RED.equals(capturingTeam)) {
            if (rate >= 0) return capturingTeam;
            return BLUE.equals(capturingTeam) ? RED : BLUE;
        }
        if (BLUE.equals(lastTeam) || RED.equals(lastTeam)) return lastTeam;
        return NONE;
    }

    /**
     * Куда идёт заливка полосы хода в плашке «как в Squad» (заливка от левого края): +1 — растёт (захват,
     * укрепление), −1 — убывает (сбивают), 0 — стоит (никто не влияет, оспаривают, точка закрыта).
     */
    public static int fillDirection(int rate, boolean contested, boolean locked) {
        if (contested || locked) return 0;
        return Integer.signum(rate);
    }

    /**
     * Положение маркера в [−1, 1]: −1 — полностью BLUE, +1 — полностью RED, 0 — нейтраль.
     *
     * @param side результат {@link #side}
     */
    public static float signed(String side, float progress) {
        float p = Float.isNaN(progress) ? 0F : Math.max(0F, Math.min(1F, progress));
        if (BLUE.equals(side)) return -p;
        if (RED.equals(side)) return p;
        return 0F;
    }

    /**
     * Куда движется маркер: −1 — к BLUE, +1 — к RED, 0 — стоит. Влияющая команда тянет маркер к
     * своей стороне и при захвате, и при нейтрализации чужого прогресса.
     */
    public static int direction(String capturingTeam, int rate) {
        if (rate == 0) return 0;
        if (BLUE.equals(capturingTeam)) return -1;
        if (RED.equals(capturingTeam)) return 1;
        return 0;
    }

    /**
     * Сколько шевронов на полосе (как стрелки «Capture Rate Indicator» Squad v2.15 — показывают, как быстро точку
     * берут или теряют): {@code |rate|} — перевес бойцов (сервер, {@code CaptureRules}); 1 — перевес 1–2, 2 — 3–5,
     * 3 — 6 и больше; 0 — ход стоит.
     */
    public static int arrows(int rate) {
        int a = Math.abs(rate);
        if (a == 0) return 0;
        if (a <= 2) return 1;
        return a <= 5 ? 2 : 3;
    }

    /** Период бегущей волны шевронов (мс) при перевесе 1; быстрее захват — быстрее волна. */
    public static final int ARROW_WAVE_MS = 900;

    /**
     * Яркость шеврона {@code i} (0 — задний, {@code n−1} — передний, в сторону хода) в момент {@code timeMs}: по
     * шевронам от заднего к переднему бежит волна, её скорость — скорость захвата
     * ({@link com.pigeostudios.pwp.warfare.match.CaptureRules#speedFactor}). 0.4…1.
     */
    public static float arrowAlpha(int i, int n, long timeMs, int rate) {
        if (n <= 0) return 1F;
        float speed = Math.max(1F, com.pigeostudios.pwp.warfare.match.CaptureRules.speedFactor(Math.abs(rate)));
        long period = Math.max(1L, Math.round(ARROW_WAVE_MS / speed));
        float phase = Math.floorMod(timeMs, period) / (float) period;
        float head = phase * (n + 1) - 0.5F;
        float lit = Math.max(0F, 1F - Math.abs(i - head));
        return 0.4F + 0.6F * lit;
    }

    /** Сила влияния для шевронов: |rate| в пределах 0..{@code max}. */
    public static int strength(int rate, int max) {
        return Math.min(Math.abs(rate), Math.max(0, max));
    }

    public static State state(String owner, int rate, boolean contested, boolean locked) {
        if (locked) return State.LOCKED;
        if (contested) return State.CONTESTED;
        boolean neutral = !BLUE.equals(owner) && !RED.equals(owner);
        if (rate < 0) return State.NEUTRALIZING;
        if (rate > 0) return neutral ? State.CAPTURING : State.SECURING;
        return neutral ? State.NEUTRAL : State.HELD;
    }
}
