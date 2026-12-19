package com.pigeostudios.pwp.warfare.training;

import java.util.ArrayList;
import java.util.List;

/**
 * Мишени для наводчика на «Стрельбище» (docs/VEHICLE_GUIDE.md): неподвижные — корпуса машин вражеской фракции,
 * движущиеся — ростовые мишени, челноком по отрезку. Здесь — раскладка, движение и дальность; ставит и
 * восстанавливает их сервер ({@code RangeService}).
 */
public final class RangeTargets {
    private RangeTargets() {}

    /** Дальности ряда мишеней по умолчанию, блоков от линии огня. */
    /**
     * Дальности корпусов, м. Не дальше 300: матч-сервер шлёт сущности клиенту в пределах view-distance (22 чанка ≈
     * 336 блоков) — мишень на 400 м в игре не видна (проверка на стенде 05.12).
     */
    public static final int[] DEFAULT_RANGES = {100, 200, 300};
    /** Подбитая неподвижная мишень возвращается через столько тиков. */
    public static final long RESPAWN_TICKS = 20L * 15;
    /** Скорость движущейся мишени по умолчанию, блоков в секунду. */
    public static final double DEFAULT_SPEED = 4;

    public static final double MAX_SPEED = 20;
    /** Ниже этого над землёй машина в воздухе не висит (винты в земле, корпус на валу). */
    public static final double MIN_AIR_HEIGHT = 12;

    public enum Kind {
        /** Корпус машины (категория пула врага: {@code vehicle} — TANK, APC…). */
        HULL,
        /** Ростовая мишень, ходит от (x, z) до (x2, z2) и обратно. */
        MOVING,
        /**
         * Машина в воздухе (вертолёт, самолёт — категория пула {@code vehicle}) на {@code height} блоков над землёй:
         * висит в (x, z) или ходит челноком до (x2, z2). Сбитая — падает.
         */
        AIR
    }

    /**
     * Мишень. {@code vehicle} — категория пула врага для {@link Kind#HULL} (пусто — любая наземная) и {@link Kind#AIR},
     * {@code yaw} — разворот корпуса (0 у движущейся — по ходу), {@code height} — над землёй, блоков (только
     * {@link Kind#AIR}).
     */
    public record Spec(
            Kind kind,
            double x,
            double z,
            double x2,
            double z2,
            double speed,
            String vehicle,
            float yaw,
            double height) {
        public Spec {
            speed = Math.max(0.5, Math.min(MAX_SPEED, speed <= 0 ? DEFAULT_SPEED : speed));
            vehicle = vehicle == null ? "" : vehicle.trim();
            height = kind == Kind.AIR ? Math.max(MIN_AIR_HEIGHT, height) : 0;
        }

        public Spec(Kind kind, double x, double z, double x2, double z2, double speed, String vehicle, float yaw) {
            this(kind, x, z, x2, z2, speed, vehicle, yaw, 0);
        }

        public static Spec hull(double x, double z, String vehicle, float yaw) {
            return new Spec(Kind.HULL, x, z, x, z, DEFAULT_SPEED, vehicle, yaw);
        }

        public static Spec moving(double x, double z, double x2, double z2, double speed) {
            return new Spec(Kind.MOVING, x, z, x2, z2, speed, "", 0F);
        }

        /**
         * Машина категории {@code vehicle} в воздухе на {@code height} над землёй: от (x, z) до (x2, z2) челноком (те же
         * точки — висит бортом по {@code yaw}).
         */
        public static Spec air(
                double x, double z, double x2, double z2, double speed, String vehicle, float yaw, double height) {
            return new Spec(Kind.AIR, x, z, x2, z2, speed, vehicle, yaw, height);
        }

        /** Ходит (ростовая мишень или машина в воздухе с разными концами пути). */
        public boolean moves() {
            return kind != Kind.HULL && length() >= 0.01;
        }

        /** Неподвижная ростовая мишень (стойка), лицом по {@code yaw}. */
        public static Spec post(double x, double z, float yaw) {
            return new Spec(Kind.MOVING, x, z, x, z, DEFAULT_SPEED, "", yaw);
        }

        /**
         * Куда смотрит ростовая мишень: задан {@code yaw} (не 0) — всегда туда (лицом к стрелку), иначе — по ходу
         * движения ({@code dx, dz} — шаг за тик).
         */
        public float facing(double dx, double dz) {
            if (yaw != 0F) return yaw;
            if (Math.abs(dx) < 1e-9 && Math.abs(dz) < 1e-9) return 0F;
            return (float) Math.toDegrees(Math.atan2(-dx, dz));
        }

        /** Длина пути движущейся мишени. */
        public double length() {
            return Math.hypot(x2 - x, z2 - z);
        }
    }

    /**
     * Где движущаяся мишень в момент {@code tick}: челнок туда-обратно с постоянной скоростью. Неподвижная — на месте.
     * Возвращает {x, z}.
     */
    public static double[] positionAt(Spec s, long tick) {
        double len = s.length();
        if (!s.moves()) return new double[] {s.x(), s.z()};
        double travelled = s.speed() * Math.max(0, tick) / 20.0;
        double period = 2 * len;
        double t = travelled % period;
        double along = t <= len ? t : period - t;
        double k = along / len;
        return new double[] {s.x() + (s.x2() - s.x()) * k, s.z() + (s.z2() - s.z()) * k};
    }

    /**
     * Ряд мишеней по умолчанию, если карта не задала свои: от точки огня {@code (fx, fz)} в сторону {@code (dx, dz)}
     * (не обязательно единичной) — корпуса на {@link #DEFAULT_RANGES} (танк дальше всех, ближе — лёгкая техника),
     * поперёк направления на 150 блоках — движущаяся мишень, ход 60 блоков.
     */
    public static List<Spec> lane(double fx, double fz, double dx, double dz) {
        double len = Math.hypot(dx, dz);
        double ux = len < 1e-6 ? 1 : dx / len;
        double uz = len < 1e-6 ? 0 : dz / len;
        // поперёк — поворот на 90°
        double px = -uz;
        double pz = ux;
        float yaw = (float) Math.toDegrees(Math.atan2(-px, pz));
        String[] kinds = {"MRAP", "APC", "TANK"};
        List<Spec> out = new ArrayList<>();
        for (int i = 0; i < DEFAULT_RANGES.length; i++) {
            double d = DEFAULT_RANGES[i];
            out.add(Spec.hull(fx + ux * d, fz + uz * d, kinds[Math.min(i, kinds.length - 1)], yaw));
        }
        double md = 150;
        out.add(Spec.moving(
                fx + ux * md - px * 30,
                fz + uz * md - pz * 30,
                fx + ux * md + px * 30,
                fz + uz * md + pz * 30,
                DEFAULT_SPEED));
        return out;
    }

    /** Дальность попадания для строки «Попадание: N м» — округлена до 5 блоков. */
    public static int roundedDistance(double blocks) {
        return (int) (Math.round(Math.max(0, blocks) / 5.0) * 5);
    }
}
