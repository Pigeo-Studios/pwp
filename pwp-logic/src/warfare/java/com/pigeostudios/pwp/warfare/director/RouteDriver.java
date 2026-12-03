package com.pigeostudios.pwp.warfare.director;

/**
 * Водитель-бот на маршруте: какие клавиши машины держать в этот тик. Держит курс на точку чуть впереди по маршруту
 * («преследование точки»), сбавляет перед поворотом и к концу, в колонне держит дистанцию до впереди идущей машины.
 * Состояние — на одну машину (где она на маршруте). Клавиши — как у живого водителя SBW ({@link #bits}).
 */
public final class RouteDriver {
    /** Биты ввода SBW ({@code VehicleEntity.processInput}): Left=1, Right=2, Forward=4, Back=8. */
    public static final int LEFT = 1;

    public static final int RIGHT = 2;
    public static final int FORWARD = 4;
    public static final int BACK = 8;

    /** Не крутить руль, пока ошибка курса меньше (градусы). */
    static final float DEADBAND = 4;
    /** Поиск своего места на маршруте — не дальше этого от прошлого (блоки). */
    private static final double SEARCH = 24;
    /** Тормоз «до точки остановки»: замедление, блоков/с². */
    private static final double DECEL = 3;

    /** Что жать и где машина. */
    public record Keys(int bits, double progress, double targetSpeed, boolean done) {
        public boolean has(int key) {
            return (bits & key) != 0;
        }
    }

    private final SplinePath path;
    private final double speed;
    private final boolean invertSteer;
    private double progress;
    private boolean started;

    /**
     * @param speed желаемая скорость, блоков/с
     * @param invertSteer A/D у машины повёрнуты наоборот (проверяется в игре)
     */
    public RouteDriver(SplinePath path, double speed, boolean invertSteer) {
        this.path = path;
        this.speed = Math.max(0.5, speed);
        this.invertSteer = invertSteer;
    }

    public double progress() {
        return progress;
    }

    /**
     * Шаг водителя.
     *
     * @param yaw курс машины (градусы Minecraft)
     * @param forwardSpeed скорость вдоль курса, блоков/с (назад — меньше нуля)
     * @param ahead сколько блоков по маршруту до машины впереди (NaN — впереди никого)
     * @param gap желаемая дистанция в колонне, блоки
     */
    public Keys step(double x, double z, float yaw, double forwardSpeed, double ahead, double gap) {
        progress = locate(x, z);
        double length = path.length();
        double left = length - progress;
        if (left < 1.5) return brake(forwardSpeed, true);

        double lookahead = Math.max(5, Math.min(14, 4 + Math.abs(forwardSpeed) * 0.7));
        double[] target = path.at(Math.min(length, progress + lookahead));
        float wanted = CameraPath.lookYaw(x, z, target[0], target[2]);
        float error = CameraPath.delta(yaw, wanted);

        double want = speed;
        // впереди поворот — тише (угол между направлением здесь и дальше по маршруту)
        double turn = Math.abs(headingChange(progress, Math.min(length, progress + lookahead * 2)));
        want *= clamp(1 - turn / 110, 0.35, 1);
        // руль вывернут сильно — почти стоим, разворачиваемся
        if (Math.abs(error) > 60) want = Math.min(want, 1.5);
        // успеть остановиться к концу
        want = Math.min(want, Math.sqrt(2 * DECEL * Math.max(0, left - 1)));
        // колонна: ближе дистанции — тише, совсем близко — стоп
        if (!Double.isNaN(ahead)) {
            double slack = ahead - gap;
            if (slack < 0) want = Math.max(0, Math.min(want, want + slack * 0.6));
            if (ahead < gap * 0.5) want = 0;
        }

        int bits = 0;
        if (Math.abs(error) > DEADBAND) {
            boolean right = error > 0 != invertSteer;
            bits |= right ? RIGHT : LEFT;
        }
        if (want <= 0.05) {
            Keys stop = brake(forwardSpeed, false);
            return new Keys(stop.bits(), progress, 0, false);
        }
        if (forwardSpeed < want - 0.3) bits |= FORWARD;
        else if (forwardSpeed > want + 1.2) bits |= BACK;
        return new Keys(bits, progress, want, false);
    }

    private Keys brake(double forwardSpeed, boolean done) {
        int bits = forwardSpeed > 0.4 ? BACK : forwardSpeed < -0.4 ? FORWARD : 0;
        return new Keys(bits, progress, 0, done);
    }

    /** Ближайшая точка маршрута к машине — около прошлого места (машина не «прыгает» на соседний виток). */
    double locate(double x, double z) {
        double length = path.length();
        double from = started ? Math.max(0, progress - SEARCH / 3) : 0;
        double to = started ? Math.min(length, progress + SEARCH) : length;
        double best = from;
        double bestDist = Double.MAX_VALUE;
        for (double d = from; d <= to; d += 0.5) {
            double[] p = path.at(d);
            double dx = p[0] - x;
            double dz = p[2] - z;
            double dist = dx * dx + dz * dz;
            if (dist < bestDist) {
                bestDist = dist;
                best = d;
            }
        }
        started = true;
        return best;
    }

    /** На сколько градусов поворачивает маршрут между двумя местами. */
    double headingChange(double a, double b) {
        double[] ta = path.tangent(a);
        double[] tb = path.tangent(b);
        float ya = (float) Math.toDegrees(Math.atan2(-ta[0], ta[2]));
        float yb = (float) Math.toDegrees(Math.atan2(-tb[0], tb[2]));
        return CameraPath.delta(ya, yb);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** км/ч → блоков/с (блок = метр). */
    public static double kmh(double kmh) {
        return kmh / 3.6;
    }
}
