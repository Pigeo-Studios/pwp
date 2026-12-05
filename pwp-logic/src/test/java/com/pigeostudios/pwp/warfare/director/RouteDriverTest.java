package com.pigeostudios.pwp.warfare.director;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RouteDriverTest {
    /** Простая машина: руль — 4°/тик, газ +0,5 блок/с за тик, тормоз −1, сопротивление. Курс Minecraft. */
    static final class Car {
        double x;
        double z;
        float yaw;
        double v;

        Car(double x, double z, float yaw) {
            this.x = x;
            this.z = z;
            this.yaw = yaw;
        }

        void apply(RouteDriver.Keys k) {
            if (k.has(RouteDriver.RIGHT)) yaw += 4;
            if (k.has(RouteDriver.LEFT)) yaw -= 4;
            if (k.has(RouteDriver.FORWARD)) v += 0.5;
            if (k.has(RouteDriver.BACK)) v -= 1;
            v *= 0.97;
            double r = Math.toRadians(yaw);
            x += -Math.sin(r) * v / 20;
            z += Math.cos(r) * v / 20;
        }
    }

    private static SplinePath lRoute() {
        return new SplinePath(List.of(
                new double[] {0, 0, 0}, new double[] {0, 0, 40}, new double[] {-40, 0, 40}, new double[] {-40, 0, 80}));
    }

    private static double offRoute(SplinePath path, double x, double z) {
        double best = Double.MAX_VALUE;
        for (double d = 0; d <= path.length(); d += 0.25) {
            double[] p = path.at(d);
            best = Math.min(best, Math.hypot(p[0] - x, p[2] - z));
        }
        return best;
    }

    @Test
    void drivesTheWholeRouteAndStopsAtTheEnd() {
        SplinePath path = lRoute();
        RouteDriver driver = new RouteDriver(path, 8, false);
        Car car = new Car(0, -2, 0);
        double worst = 0;
        boolean done = false;
        for (int tick = 0; tick < 20 * 60 && !done; tick++) {
            RouteDriver.Keys k = driver.step(car.x, car.z, car.yaw, car.v, Double.NaN, 0);
            car.apply(k);
            worst = Math.max(worst, offRoute(path, car.x, car.z));
            done = k.done() && Math.abs(car.v) < 0.5;
        }
        assertTrue(done, "доехал и встал");
        assertTrue(worst < 4, "держится маршрута, отклонение " + worst);
        assertEquals(-40, car.x, 3);
        assertEquals(80, car.z, 3);
    }

    @Test
    void neverMuchFasterThanAsked() {
        SplinePath path = new SplinePath(List.of(new double[] {0, 0, 0}, new double[] {0, 0, 200}));
        RouteDriver driver = new RouteDriver(path, 6, false);
        Car car = new Car(0, 0, 0);
        double top = 0;
        for (int tick = 0; tick < 20 * 20; tick++) {
            car.apply(driver.step(car.x, car.z, car.yaw, car.v, Double.NaN, 0));
            top = Math.max(top, car.v);
        }
        assertTrue(top < 6 + 1.5, "скорость " + top);
        assertTrue(top > 5, "разогнался " + top);
    }

    @Test
    void steersTowardsTheRoute() {
        SplinePath path = new SplinePath(List.of(new double[] {0, 0, 0}, new double[] {0, 0, 100}));
        // смотрит на +Z, маршрут левее (x меньше) — по курсу Minecraft это поворот вправо (yaw растёт к −X)
        RouteDriver driver = new RouteDriver(path, 6, false);
        RouteDriver.Keys k = driver.step(10, 0, 0, 0, Double.NaN, 0);
        assertTrue(k.has(RouteDriver.RIGHT), "к −X — вправо");
        RouteDriver inverted = new RouteDriver(path, 6, true);
        assertTrue(inverted.step(10, 0, 0, 0, Double.NaN, 0).has(RouteDriver.LEFT));
    }

    @Test
    void columnKeepsItsGap() {
        SplinePath path = new SplinePath(List.of(new double[] {0, 0, 0}, new double[] {0, 0, 300}));
        RouteDriver lead = new RouteDriver(path, 5, false);
        RouteDriver tail = new RouteDriver(path, 5, false);
        Car a = new Car(0, 12, 0);
        Car b = new Car(0, 0, 0);
        double closest = Double.MAX_VALUE;
        for (int tick = 0; tick < 20 * 30; tick++) {
            a.apply(lead.step(a.x, a.z, a.yaw, a.v, Double.NaN, 12));
            double ahead = lead.progress() - tail.progress();
            b.apply(tail.step(b.x, b.z, b.yaw, b.v, ahead, 12));
            if (tick > 20) closest = Math.min(closest, a.z - b.z);
        }
        assertTrue(closest > 6, "не наезжает: " + closest);
        assertTrue(a.z - b.z < 24, "не отстаёт: " + (a.z - b.z));
    }

    @Test
    void stopsWhenTheCarAheadStops() {
        SplinePath path = new SplinePath(List.of(new double[] {0, 0, 0}, new double[] {0, 0, 300}));
        RouteDriver tail = new RouteDriver(path, 5, false);
        RouteDriver.Keys k = tail.step(0, 0, 0, 4, 3, 12);
        assertEquals(0, k.targetSpeed(), 1e-9);
        assertTrue(k.has(RouteDriver.BACK), "тормозит");
    }

    @Test
    void kmhToBlocks() {
        assertEquals(10, RouteDriver.kmh(36), 1e-9);
    }
}
