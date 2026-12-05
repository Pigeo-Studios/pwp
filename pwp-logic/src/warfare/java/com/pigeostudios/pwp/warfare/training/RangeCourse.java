package com.pigeostudios.pwp.warfare.training;

import java.util.ArrayList;
import java.util.List;

/**
 * Трасса вождения на «Стрельбище» (docs/VEHICLE_GUIDE.md): ворота-цилиндры по порядку. Таймер стартует, когда водитель
 * выезжает из первых ворот (стоять в них можно сколько угодно), каждые следующие — отсечка, последние — финиш.
 * Ворота проходятся только по порядку; вылез из-за руля или ехал дольше {@link #TIMEOUT_TICKS} — заезд сброшен.
 * Время считает сервер в тиках; клиент только показывает.
 */
public final class RangeCourse {
    /** Предел заезда: 10 минут. */
    public static final long TIMEOUT_TICKS = 20L * 60 * 10;
    /** Радиус ворот — в этих пределах (меньше — не попасть, больше — срезают). */
    public static final double MIN_RADIUS = 4;

    public static final double MAX_RADIUS = 30;
    /** Ворот на трассе: старт, хотя бы одна отсечка или финиш. */
    public static final int MIN_GATES = 2;

    public static final int MAX_GATES = 32;

    /** Ворота: центр и радиус по горизонтали (высота не важна). */
    public record Gate(double x, double z, double r) {
        public Gate {
            r = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, r));
        }

        public boolean contains(double px, double pz) {
            double dx = px - x;
            double dz = pz - z;
            return dx * dx + dz * dz <= r * r;
        }

        public double distance(double px, double pz) {
            return Math.max(0, Math.hypot(px - x, pz - z) - r);
        }
    }

    public enum Event {
        NONE,
        /** Заехал в стартовые ворота — заезд готов, таймер пойдёт на выезде. */
        ARMED,
        /** Выехал из стартовых ворот — таймер пошёл. */
        STARTED,
        /** Прошёл отсечку. */
        GATE,
        FINISHED,
        ABORTED
    }

    /** Итог шага: событие, номер ворот (следующих или пройденных) и время заезда в тиках. */
    public record Step(Event event, int gate, long elapsed) {
        static final Step NONE = new Step(Event.NONE, 0, 0);
    }

    /** Заезд одного водителя (живёт у сервера в памяти). */
    public static final class Run {
        /** Индекс следующих ворот; 0 — не на трассе, 1 — в стартовых или едет к первой отсечке. */
        int next;

        boolean timing;
        long startTick;

        public boolean active() {
            return next > 0;
        }

        public boolean timing() {
            return timing;
        }

        public int next() {
            return next;
        }

        public long elapsed(long now) {
            return timing ? Math.max(0, now - startTick) : 0;
        }

        void reset() {
            next = 0;
            timing = false;
            startTick = 0;
        }
    }

    private final List<Gate> gates;

    public RangeCourse(List<Gate> gates) {
        this.gates = List.copyOf(gates);
    }

    public List<Gate> gates() {
        return gates;
    }

    /** Трасса пригодна: ворот {@link #MIN_GATES}..{@link #MAX_GATES}. */
    public boolean valid() {
        return gates.size() >= MIN_GATES && gates.size() <= MAX_GATES;
    }

    /**
     * Шаг заезда.
     *
     * @param driving игрок за рулём машины (место 0)
     * @param now тики сервера
     */
    public Step update(Run run, double x, double z, long now, boolean driving) {
        if (!valid()) return Step.NONE;
        if (!driving) {
            if (!run.active()) return Step.NONE;
            run.reset();
            return new Step(Event.ABORTED, 0, 0);
        }
        Gate start = gates.get(0);
        if (!run.active()) {
            if (!start.contains(x, z)) return Step.NONE;
            run.next = 1;
            run.timing = false;
            return new Step(Event.ARMED, 1, 0);
        }
        if (run.next == 1 && start.contains(x, z)) {
            // стоит или вернулся в стартовые ворота до первой отсечки — время пойдёт с нового выезда
            boolean wasTiming = run.timing;
            run.timing = false;
            return wasTiming ? new Step(Event.ARMED, 1, 0) : Step.NONE;
        }
        if (!run.timing) {
            run.timing = true;
            run.startTick = now;
            return new Step(Event.STARTED, run.next, 0);
        }
        long elapsed = now - run.startTick;
        if (elapsed > TIMEOUT_TICKS) {
            run.reset();
            return new Step(Event.ABORTED, 0, elapsed);
        }
        Gate g = gates.get(run.next);
        if (!g.contains(x, z)) return Step.NONE;
        int passed = run.next;
        run.next++;
        if (run.next >= gates.size()) {
            run.reset();
            return new Step(Event.FINISHED, passed, elapsed);
        }
        return new Step(Event.GATE, passed, elapsed);
    }

    /** Новый рекорд: лучшего нет (≤ 0) или время меньше. */
    public static boolean isBest(long previousBest, long time) {
        return time > 0 && (previousBest <= 0 || time < previousBest);
    }

    /**
     * Трасса по умолчанию — кольцо вокруг точки (центр мейна), если карта не задала свою: {@code n} ворот по кругу
     * радиуса {@code radius}, старт и финиш — одни ворота (последние совпадают с первыми). {@code startAngle} —
     * откуда начинать (радианы, 0 — на восток, по часовой при взгляде сверху, как в Minecraft +z — юг).
     */
    public static RangeCourse ring(double cx, double cz, double radius, int n, double gateRadius, double startAngle) {
        int count = Math.max(MIN_GATES + 1, Math.min(MAX_GATES - 1, n));
        List<Gate> out = new ArrayList<>(count + 1);
        for (int i = 0; i < count; i++) {
            double a = startAngle + 2 * Math.PI * i / count;
            out.add(new Gate(cx + Math.cos(a) * radius, cz + Math.sin(a) * radius, gateRadius));
        }
        out.add(out.get(0));
        return new RangeCourse(out);
    }

    /** «1:23.4» из тиков. */
    public static String format(long ticks) {
        long tenths = Math.max(0, ticks) / 2;
        long min = tenths / 600;
        long sec = (tenths / 10) % 60;
        return min + ":" + (sec < 10 ? "0" : "") + sec + "." + (tenths % 10);
    }
}
