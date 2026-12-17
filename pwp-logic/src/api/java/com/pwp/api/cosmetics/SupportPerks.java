package com.pwp.api.cosmetics;

/**
 * Эффекты «Поддержки PWP» в лобби ({@code docs/SUPPORT.md}): только мир лобби, силы в бою нет. Старшая ступень
 * включает всё младших.
 *
 * <ol>
 *   <li>«Союзник» — дымовой след при ходьбе (короткий, редкий);
 *   <li>«Ветеран» — полёт в лобби (двойной пробел) и цветной сигнальный шлейф в полёте;
 *   <li>«Гвардия» — 3D-крылья: картинка {@code textures/support/wings_3.png} выдавливается в объём (пиксель → кубик,
 *       как предмет в руке), поза — пружина {@link Wing}: сложены на земле, колышутся на бегу, вдоль спины при
 *       приседании, раскрыты в полёте, взмах при наборе высоты, прижаты в пике; искры при взлёте.
 * </ol>
 *
 * Лаги в людных хабах — главная жалоба на такие эффекты на других серверах: дальность и число игроков с эффектами
 * ограничены ({@link #RANGE}, {@link #MAX_PLAYERS}), у клиента — выбор «у всех / только мои / ничьи».
 */
public final class SupportPerks {
    private SupportPerks() {}

    /** Дальше — эффекты чужого игрока не рисуются (блоки). */
    public static final double RANGE = 40;

    /** Сколько ближайших игроков с эффектами рисовать одновременно. */
    public static final int MAX_PLAYERS = 16;

    /** Чьи эффекты видеть (настройка клиента): у всех, только свои, ничьи. */
    public enum Show {
        ALL,
        MINE,
        NONE
    }

    /** Рисовать ли эффекты игрока при настройке {@code show}; {@code mine} — это сам смотрящий. */
    public static boolean visible(Show show, boolean mine) {
        if (show == null) return true;
        return switch (show) {
            case ALL -> true;
            case MINE -> mine;
            case NONE -> false;
        };
    }

    public static boolean trail(int tier) {
        return tier >= 1;
    }

    public static boolean flight(int tier) {
        return tier >= 2;
    }

    public static boolean wings(int tier) {
        return tier >= 3;
    }

    /** Хлопушка с конфетти в лобби ({@link Paintball#CONFETTI}): любая ступень. */
    public static boolean confetti(int tier) {
        return tier >= 1;
    }

    /** Пейнтбол-маркер в лобби ({@link Paintball}): «Ветеран» и выше. */
    public static boolean paintball(int tier) {
        return tier >= 2;
    }

    /** Высадка с вертолёта при входе в лобби: «Гвардия». */
    public static boolean drop(int tier) {
        return tier >= 3;
    }

    /**
     * Шаг дымового следа: идёт (горизонтальная скорость, блоки/тик, выше порога) — облачко раз в 4 тика, бежит — раз в
     * 2; в полёте след — шлейф ({@link #contrail}), стоит — ничего.
     */
    public static boolean trailTick(long tick, double horizontalSpeed, boolean flying) {
        if (flying || horizontalSpeed < 0.06) return false;
        return tick % (horizontalSpeed > 0.2 ? 2 : 4) == 0;
    }

    /** Шлейф в полёте: каждый тик, пока летит и движется (висит на месте — раз в 6 тиков, лёгкая дымка). */
    public static boolean contrail(long tick, double speed, boolean flying) {
        if (!flying) return false;
        return speed > 0.08 || tick % 6 == 0;
    }

    /** Что делает игрок — вход позы крыльев (за тик). */
    public record Motion(
            boolean flying, boolean sneaking, boolean onGround, double horizontalSpeed, double verticalSpeed) {}

    /**
     * Поза одного крыла: {@code spread} — раскрытие в градусах (0 — вдоль спины, 90 — в стороны), {@code flap} — взмах
     * (градусы вверх/вниз). Пружина с затуханием: поза плавно догоняет цель, без рывков; время — тиками.
     */
    public static final class Wing {
        /** Сложены на земле. */
        public static final float FOLDED = 14F;
        /** Раскрыты в полёте. */
        public static final float OPEN = 78F;
        /** Прижаты в пике. */
        public static final float SWEPT = 34F;
        /** Жёсткость и затухание пружины (на тик). */
        static final float STIFF = 0.22F;

        static final float DAMP = 0.62F;

        private float spread = FOLDED;
        private float spreadVel;
        private float flapPhase;
        private float flapAmp;
        private float prevSpread = FOLDED;
        private float prevFlap;
        private float flap;

        /** Цель раскрытия по движению. */
        public static float targetSpread(Motion m) {
            if (m.sneaking() && !m.flying()) return 2F;
            if (m.flying()) return m.verticalSpeed() < -0.35 ? SWEPT : OPEN;
            if (!m.onGround()) return 40F; // прыжок/падение — приоткрыты
            // бег: крылья чуть отходят от спины, как плащ
            return FOLDED + (float) Math.min(14, m.horizontalSpeed() * 50);
        }

        /** Размах взмаха: в полёте — набор высоты и разгон машут сильнее; на земле — лёгкое дыхание. */
        public static float targetFlapAmp(Motion m) {
            if (m.flying()) {
                if (m.verticalSpeed() < -0.35) return 2F; // пике: держит крылья
                return (float) Math.min(30, 9 + Math.max(0, m.verticalSpeed()) * 60 + m.horizontalSpeed() * 15);
            }
            if (m.sneaking()) return 0F;
            return m.onGround() ? 1.5F : 6F;
        }

        /** Частота взмаха (радиан за тик). */
        static float flapSpeed(Motion m) {
            return m.flying() ? 0.32F + (float) Math.min(0.25, Math.max(0, m.verticalSpeed())) : 0.08F;
        }

        public void tick(Motion m) {
            prevSpread = spread;
            prevFlap = flap;
            float target = targetSpread(m);
            spreadVel = spreadVel * DAMP + (target - spread) * STIFF;
            spread += spreadVel;
            flapAmp += (targetFlapAmp(m) - flapAmp) * 0.15F;
            flapPhase = (float) ((flapPhase + flapSpeed(m)) % (Math.PI * 2));
            flap = (float) Math.sin(flapPhase) * flapAmp;
        }

        /** Раскрытие между тиками ({@code partial} 0…1). */
        public float spread(float partial) {
            return prevSpread + (spread - prevSpread) * clamp01(partial);
        }

        public float flap(float partial) {
            return prevFlap + (flap - prevFlap) * clamp01(partial);
        }

        private static float clamp01(float v) {
            return v < 0 ? 0 : v > 1 ? 1 : v;
        }
    }
}
