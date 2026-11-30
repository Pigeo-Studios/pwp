package com.pigeostudios.pwp.warfare.observe;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Пули в полёте и счётчики стрелков для наблюдателя: откуда вылетела, куда пришла, попала ли в игрока. Счётчики —
 * только подсказка модератору («на этого стоит посмотреть»), не доказательство.
 */
public final class ShotBook {
    /** Пуль в полёте помним не больше этого: потерянные (чанк выгрузился без события) вытесняются. */
    static final int LIVE_MAX = 2000;

    /** Счётчики стрелка с запуска сервера. Дробь считается по дробинам. */
    public static final class Stats {
        private int shots;
        private int hits;
        private int headshots;

        public int shots() {
            return shots;
        }

        public int hits() {
            return hits;
        }

        public int headshots() {
            return headshots;
        }

        /** Доля пуль, попавших в игрока, %. */
        public int accuracy() {
            return shots == 0 ? 0 : Math.min(100, hits * 100 / shots);
        }

        /** Доля попаданий в голову, %. */
        public int headshotRate() {
            return hits == 0 ? 0 : Math.min(100, headshots * 100 / hits);
        }

        /** Необычно метко на заметной выборке — повод присмотреться. */
        public boolean suspicious() {
            return (hits >= 15 && headshotRate() >= 60) || (shots >= 60 && accuracy() >= 55);
        }
    }

    /** Отрезок пути пули. */
    public record Segment(
            UUID shooter,
            double x0,
            double y0,
            double z0,
            double x1,
            double y1,
            double z1,
            boolean hitPlayer,
            boolean headshot) {}

    private static final class Live {
        final UUID shooter;
        final double x;
        final double y;
        final double z;
        double[] end;
        boolean player;
        boolean head;

        Live(UUID shooter, double x, double y, double z) {
            this.shooter = shooter;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private final Map<Integer, Live> live = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Live> eldest) {
            return size() > LIVE_MAX;
        }
    };
    private final Map<UUID, Stats> stats = new HashMap<>();

    public void fired(int bullet, UUID shooter, double x, double y, double z) {
        stats(shooter).shots++;
        live.put(bullet, new Live(shooter, x, y, z));
    }

    /**
     * Пуля во что-то пришла. Пробивающая пуля может прийти несколько раз: конец — последнее место, а попадание в
     * игрока засчитывается один раз.
     */
    public void hit(int bullet, double x, double y, double z, boolean player, boolean headshot) {
        Live l = live.get(bullet);
        if (l == null) return;
        l.end = new double[] {x, y, z};
        if (!player) return;
        Stats s = stats(l.shooter);
        if (!l.player) {
            l.player = true;
            s.hits++;
        }
        if (headshot && !l.head) {
            l.head = true;
            s.headshots++;
        }
    }

    /** Пуля исчезла; {@code x,y,z} — где она была бы, если ни во что не пришла. {@code null} — такую не видели. */
    public Segment finished(int bullet, double x, double y, double z) {
        Live l = live.remove(bullet);
        if (l == null) return null;
        double[] e = l.end != null ? l.end : new double[] {x, y, z};
        return new Segment(l.shooter, l.x, l.y, l.z, e[0], e[1], e[2], l.player, l.head);
    }

    public Stats stats(UUID shooter) {
        return stats.computeIfAbsent(shooter, k -> new Stats());
    }

    public void clear() {
        live.clear();
        stats.clear();
    }
}
