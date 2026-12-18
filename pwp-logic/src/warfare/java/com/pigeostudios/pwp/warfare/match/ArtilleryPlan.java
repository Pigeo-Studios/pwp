package com.pigeostudios.pwp.warfare.match;

/**
 * Артналёт командира с пристрелкой (фича 7, docs/AAS_FEATURES.md): подлёт, 3 пристрелочных снаряда, 5 с тишины, затем
 * 3 залпа по 15 с с паузами 10 с. Форма — круг (центр и радиус), прямоугольник (начало, конец, ширина; огонь идёт от
 * начала к концу внутри каждого залпа) или «ползущий» огонь ({@link #CREEP}, как в Squad: полоса разрывов, которая с
 * каждым залпом сдвигается вперёд по направлению — залп {@code s} бьёт свою треть длины). Числа — стартовые, проверяются в игре (у AAS зоны в 2–3 раза больше — для наших карт много).
 *
 * <p>Время — тики от подтверждения удара ({@code elapsed}). Запрет по мейнам проверяется по всему контуру зоны
 * ({@link Zone#outline}), а не только по центру.
 */
public final class ArtilleryPlan {
    private ArtilleryPlan() {}

    /** Подлёт: от подтверждения до первого пристрелочного. */
    public static final int APPROACH_TICKS = CombatRules.STRIKE_DELAY_TICKS;

    public static final int RANGING_SHELLS = 3;
    public static final int RANGING_INTERVAL = 20;
    public static final int SILENCE_TICKS = 100;
    public static final int SALVOS = 3;
    public static final int SALVO_TICKS = 300;
    public static final int SALVO_GAP_TICKS = 200;
    public static final int SALVO_SHELLS = 12;
    public static final int SALVO_INTERVAL = SALVO_TICKS / SALVO_SHELLS;

    public static final int RADIUS_MIN = 20, RADIUS_MAX = 40, RADIUS_DEFAULT = 30;
    public static final int LENGTH_MIN = 40, LENGTH_MAX = 120;
    public static final int WIDTH_MIN = 15, WIDTH_MAX = 40, WIDTH_DEFAULT = 25;

    /**
     * Длина «ползущего» огня: на треть длиннее прямоугольника — каждый из трёх залпов накрывает свою полосу 20–50 м.
     * Выбрано, в Squad не опубликовано.
     */
    public static final int CREEP_LENGTH_MIN = 60, CREEP_LENGTH_MAX = 150;

    /**
     * Запас за краем зоны, в котором свой боец считается «в зоне удара» (осколки снаряда на краю), блоков. Выбрано,
     * в Squad не опубликовано.
     */
    public static final int DANGER_MARGIN = 8;

    public static final byte CIRCLE = 0;
    public static final byte RECT = 1;
    /** Ползущий огонь: полоса разрывов шагает вперёд от залпа к залпу. */
    public static final byte CREEP = 2;

    /** Известная форма (пакет командира). */
    public static boolean validShape(byte shape) {
        return shape == CIRCLE || shape == RECT || shape == CREEP;
    }

    /** Вытянутая форма (начало → конец, ширина): прямоугольник или ползущий огонь. */
    public static boolean linear(byte shape) {
        return shape == RECT || shape == CREEP;
    }

    /** Следующая форма по Tab в прицеле: круг → прямоугольник → ползущий → круг. */
    public static byte nextShape(byte shape) {
        return switch (shape) {
            case CIRCLE -> RECT;
            case RECT -> CREEP;
            default -> CIRCLE;
        };
    }

    /** Начало залпа {@code s} (0…{@link #SALVOS}−1) в тиках от подтверждения. */
    public static int salvoStart(int s) {
        int firstSalvo = APPROACH_TICKS + (RANGING_SHELLS - 1) * RANGING_INTERVAL + SILENCE_TICKS;
        return firstSalvo + s * (SALVO_TICKS + SALVO_GAP_TICKS);
    }

    /** Весь удар: от подтверждения до конца последнего залпа. */
    public static final int TOTAL_TICKS = salvoStart(SALVOS - 1) + SALVO_TICKS;

    public enum Kind {
        RANGING,
        SALVO
    }

    /** Снаряд: пристрелочный или залповый; {@code index} — номер в серии (для хода огня в прямоугольнике). */
    public record Shot(Kind kind, int salvo, int index) {}

    /** Снаряд в этот тик или null. */
    public static Shot shotAt(int elapsed) {
        for (int i = 0; i < RANGING_SHELLS; i++) {
            if (elapsed == APPROACH_TICKS + i * RANGING_INTERVAL) return new Shot(Kind.RANGING, -1, i);
        }
        for (int s = 0; s < SALVOS; s++) {
            int e = elapsed - salvoStart(s);
            if (e < 0 || e >= SALVO_TICKS || e % SALVO_INTERVAL != 0) continue;
            int idx = e / SALVO_INTERVAL;
            if (idx < SALVO_SHELLS) return new Shot(Kind.SALVO, s, idx);
        }
        return null;
    }

    /** Фаза удара для подписи зоны на карте: пристрелка, тишина перед залпом, залп, конец. */
    public enum Stage {
        RANGING,
        SILENCE,
        SALVO,
        DONE
    }

    /**
     * Фаза в момент {@code elapsed}: {@code salvo} — номер залпа с 1 (у тишины — ближайшего), {@code ticksLeft} — до
     * конца фазы. Пристрелка — от подтверждения до последнего пристрелочного снаряда включительно.
     */
    public record Phase(Stage stage, int salvo, int ticksLeft) {}

    public static Phase phase(int elapsed) {
        int e = Math.max(0, elapsed);
        int rangingEnd = APPROACH_TICKS + (RANGING_SHELLS - 1) * RANGING_INTERVAL + 1;
        if (e < rangingEnd) return new Phase(Stage.RANGING, 0, rangingEnd - e);
        for (int s = 0; s < SALVOS; s++) {
            int start = salvoStart(s);
            if (e < start) return new Phase(Stage.SILENCE, s + 1, start - e);
            if (e < start + SALVO_TICKS) return new Phase(Stage.SALVO, s + 1, start + SALVO_TICKS - e);
        }
        return new Phase(Stage.DONE, SALVOS, 0);
    }

    public static int totalShells() {
        int n = 0;
        for (int t = 0; t <= TOTAL_TICKS; t++) if (shotAt(t) != null) n++;
        return n;
    }

    /**
     * Зона удара. Круг: ({@code x},{@code z}) — центр, {@code size} — радиус. Прямоугольник: ({@code x},{@code z}) —
     * начало, ({@code ex},{@code ez}) — конец, {@code size} — ширина.
     */
    public record Zone(byte shape, double x, double z, double ex, double ez, double size) {
        /** Зона по форме (из пакета или прицела); неизвестная форма — круг. */
        public static Zone of(byte shape, double x, double z, double ex, double ez, double size) {
            if (shape == RECT) return rect(x, z, ex, ez, size);
            if (shape == CREEP) return creep(x, z, ex, ez, size);
            return circle(x, z, Math.max(size, 0));
        }

        public static Zone circle(double x, double z, double radius) {
            return new Zone(CIRCLE, x, z, x, z, clamp(radius, RADIUS_MIN, RADIUS_MAX));
        }

        /** Длина приводится к {@link #LENGTH_MIN}…{@link #LENGTH_MAX} вдоль направления; без направления — на север. */
        public static Zone rect(double x, double z, double ex, double ez, double width) {
            return linear(RECT, x, z, ex, ez, width, LENGTH_MIN, LENGTH_MAX);
        }

        /** Ползущий огонь: как прямоугольник, длина {@link #CREEP_LENGTH_MIN}…{@link #CREEP_LENGTH_MAX}. */
        public static Zone creep(double x, double z, double ex, double ez, double width) {
            return linear(CREEP, x, z, ex, ez, width, CREEP_LENGTH_MIN, CREEP_LENGTH_MAX);
        }

        private static Zone linear(byte shape, double x, double z, double ex, double ez, double width, int lo, int hi) {
            double dx = ex - x, dz = ez - z;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1e-6) {
                dx = 0;
                dz = -1;
                len = 1;
            }
            double want = clamp(len, lo, hi);
            double k = want / len;
            return new Zone(shape, x, z, x + dx * k, z + dz * k, clamp(width, WIDTH_MIN, WIDTH_MAX));
        }

        public double length() {
            double dx = ex - x, dz = ez - z;
            return Math.sqrt(dx * dx + dz * dz);
        }

        /**
         * Точка ({@code px}, {@code pz}) в зоне поражения: внутри формы или не дальше {@code margin} блоков от края
         * (осколки разрыва на краю). Для предупреждения командиру «в зоне N своих».
         */
        public boolean contains(double px, double pz, double margin) {
            double m = Math.max(0, margin);
            if (shape == CIRCLE) {
                double dx = px - x, dz = pz - z, r = size + m;
                return dx * dx + dz * dz <= r * r;
            }
            double len = length();
            if (len < 1e-6) return false;
            double ux = (ex - x) / len, uz = (ez - z) / len;
            double rx = px - x, rz = pz - z;
            double along = rx * ux + rz * uz;
            double side = -rx * uz + rz * ux;
            return along >= -m && along <= len + m && Math.abs(side) <= size / 2 + m;
        }

        /**
         * Точка разрыва. Круг: пристрелочные — ближе к центру (до половины радиуса), залп — по всему кругу. Прямоугольник:
         * пристрелочные — у начала, залп — идёт от начала к концу (снаряд {@code index} — свой отрезок длины), вбок —
         * случайно в ширину. {@code u1}, {@code u2} — случайные 0…1.
         *
         * @return {x, z}
         */
        public double[] point(Shot shot, double u1, double u2) {
            if (shape == CIRCLE) {
                double r = shot.kind() == Kind.RANGING ? size * 0.5 : size;
                double[] d = CombatRules.shellOffset(u1, u2, r);
                return new double[] {x + d[0], z + d[1]};
            }
            double len = length();
            double ux = (ex - x) / len, uz = (ez - z) / len;
            double nx = -uz, nz = ux; // поперёк
            double t;
            if (shape == CREEP) {
                // ползущий: пристрелка — в начале первой полосы, залп s — своя треть длины (полоса шагает вперёд)
                t = shot.kind() == Kind.RANGING
                        ? 0.15 / SALVOS * clamp(u1, 0, 1)
                        : (clamp(shot.salvo(), 0, SALVOS - 1) + clamp(u1, 0, 1)) / SALVOS;
            } else {
                t = shot.kind() == Kind.RANGING ? 0.15 * u1 : (shot.index() + clamp(u1, 0, 1)) / SALVO_SHELLS;
            }
            double along = t * len;
            double side = (clamp(u2, 0, 1) - 0.5) * size;
            return new double[] {x + ux * along + nx * side, z + uz * along + nz * side};
        }

        /** Точки контура (и центр) — для запрета по мейнам по всей площади. */
        public double[][] outline() {
            if (shape == CIRCLE) {
                double[][] out = new double[13][];
                out[0] = new double[] {x, z};
                for (int i = 0; i < 12; i++) {
                    double a = 2 * Math.PI * i / 12;
                    out[i + 1] = new double[] {x + Math.cos(a) * size, z + Math.sin(a) * size};
                }
                return out;
            }
            double len = length();
            double ux = (ex - x) / len, uz = (ez - z) / len;
            double hx = -uz * size / 2, hz = ux * size / 2;
            double mx = (x + ex) / 2, mz = (z + ez) / 2;
            return new double[][] {
                {x + hx, z + hz},
                {x - hx, z - hz},
                {ex + hx, ez + hz},
                {ex - hx, ez - hz},
                {mx + hx, mz + hz},
                {mx - hx, mz - hz},
                {x, z},
                {ex, ez},
                {mx, mz}
            };
        }

        /**
         * Границы полос ползущего огня поперёк направления (для рисования): {@code SALVOS - 1} отрезков {x1, z1, x2, z2};
         * у других форм — пусто.
         */
        public double[][] bandEdges() {
            if (shape != CREEP) return new double[0][];
            double len = length();
            double ux = (ex - x) / len, uz = (ez - z) / len;
            double hx = -uz * size / 2, hz = ux * size / 2;
            double[][] out = new double[SALVOS - 1][];
            for (int i = 1; i < SALVOS; i++) {
                double mx = x + ux * len * i / SALVOS, mz = z + uz * len * i / SALVOS;
                out[i - 1] = new double[] {mx + hx, mz + hz, mx - hx, mz - hz};
            }
            return out;
        }

        /** Углы прямоугольника по кругу (для рисования); у круга — пусто. */
        public double[][] corners() {
            if (shape == CIRCLE) return new double[0][];
            double len = length();
            double ux = (ex - x) / len, uz = (ez - z) / len;
            double hx = -uz * size / 2, hz = ux * size / 2;
            return new double[][] {{x + hx, z + hz}, {ex + hx, ez + hz}, {ex - hx, ez - hz}, {x - hx, z - hz}};
        }
    }

    static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
