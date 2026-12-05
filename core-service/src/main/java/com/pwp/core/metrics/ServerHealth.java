package com.pwp.core.metrics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Состояние игровых серверов для сайта ({@code GET /api/v1/public/health}): журнал heartbeat'ов за последний час
 * в памяти core (без таблицы) — TPS, MSPT, heap, CPU процесса, онлайн. Отсюда статус (норма / просадка / лаг /
 * нет связи), стабильность (доля замеров с TPS ≥ {@link #OK_TPS}), просадки, обрывы связи и поминутная история
 * для графика. Без IP и портов. Время — аргументом, чтобы тест не зависел от часов.
 */
public final class ServerHealth {
    public static final ServerHealth INSTANCE = new ServerHealth();

    /** Окно журнала и графика. */
    public static final long WINDOW_MS = 60 * 60_000L;
    /** Минут в истории (одна точка — минута). */
    public static final int MINUTES = 60;
    /** Без heartbeat'а дольше — «нет связи» (heartbeat раз в 200 тиков: на 10 TPS это уже 20 с). */
    public static final long DOWN_MS = 60_000L;
    /** Матч-сервер, замолчавший дольше, убираем: бой кончился, сервер закрыт штатно. */
    static final long FORGET_MATCH_MS = 3 * 60_000L;
    /** Лобби и прочие держим «без связи» час — падение видно. */
    static final long FORGET_MS = WINDOW_MS;
    public static final double OK_TPS = 18.0;
    public static final double BAD_TPS = 15.0;

    /** Один замер: {@code tps <= 0} — сервер старой версии, производительность не шлёт; {@code cpu < 0} — нет данных. */
    public record Sample(long at, int online, double tps, double mspt, long heapUsedMb, long heapMaxMb, double cpu) {
        boolean hasTps() {
            return tps > 0;
        }
    }

    private static final class Track {
        final Deque<Sample> samples = new ArrayDeque<>();
        long runStart;
        long lastSeen;
        long reportedUptimeSec;
    }

    private final Map<String, Track> tracks = new ConcurrentHashMap<>();

    /** Heartbeat сервера. {@code uptimeSec} — аптайм JVM сервера (0 — не прислал, считаем от первого heartbeat'а). */
    public void record(String server, Sample s, long uptimeSec) {
        if (server == null || server.isEmpty() || s == null) return;
        Track t = tracks.computeIfAbsent(server, k -> new Track());
        synchronized (t) {
            // лобби переиспользует номера матчей: под тем же именем уже другой процесс (аптайм пошёл заново) — это
            // новый матч, а не обрыв связи прошлого
            if (kind(server).equals("match") && uptimeSec > 0 && uptimeSec < t.reportedUptimeSec) {
                t.samples.clear();
                t.runStart = s.at();
            }
            if (t.lastSeen == 0 || s.at() - t.lastSeen > DOWN_MS) t.runStart = s.at();
            t.lastSeen = s.at();
            t.reportedUptimeSec = Math.max(0, uptimeSec);
            t.samples.addLast(s);
            trim(t, s.at());
        }
    }

    /** Серверы для сайта: лобби первым, потом матчи по имени. Забытые убираются здесь же. */
    public List<Map<String, Object>> snapshot(long now) {
        tracks.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                long silent = now - e.getValue().lastSeen;
                return silent > (kind(e.getKey()).equals("match") ? FORGET_MATCH_MS : FORGET_MS);
            }
        });
        List<Map<String, Object>> out = new ArrayList<>();
        tracks.forEach((name, t) -> {
            synchronized (t) {
                trim(t, now);
                out.add(view(name, t, now));
            }
        });
        out.sort(Comparator.<Map<String, Object>>comparingInt(m -> "lobby".equals(m.get("kind")) ? 0 : 1)
                .thenComparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    /** Для тестов. */
    void clear() {
        tracks.clear();
    }

    static String kind(String server) {
        if ("lobby".equals(server)) return "lobby";
        if (server.startsWith("match")) return "match";
        return "other";
    }

    /** Статус по последнему замеру: ok / lag (просадка) / bad (лаг) / nodata (жив, но TPS не шлёт) / down. */
    static String status(Sample last, boolean down) {
        if (down) return "down";
        if (last == null || !last.hasTps()) return "nodata";
        if (last.tps() >= OK_TPS) return "ok";
        return last.tps() >= BAD_TPS ? "lag" : "bad";
    }

    private static void trim(Track t, long now) {
        while (!t.samples.isEmpty() && now - t.samples.peekFirst().at() > WINDOW_MS) t.samples.pollFirst();
    }

    private static Map<String, Object> view(String name, Track t, long now) {
        Sample last = t.samples.peekLast();
        boolean down = now - t.lastSeen > DOWN_MS;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("kind", kind(name));
        m.put("status", status(last, down));
        m.put("silentSec", Math.max(0, (now - t.lastSeen) / 1000));
        if (!down) {
            long up = t.reportedUptimeSec > 0
                    ? t.reportedUptimeSec + Math.max(0, now - t.lastSeen) / 1000
                    : Math.max(0, now - t.runStart) / 1000;
            m.put("uptimeSec", up);
        }
        if (last != null) {
            m.put("online", last.online());
            m.put("tps", last.hasTps() ? round(last.tps()) : null);
            m.put("mspt", last.hasTps() ? round(last.mspt()) : null);
            m.put("heapUsedMb", last.heapUsedMb());
            m.put("heapMaxMb", last.heapMaxMb());
            m.put("cpu", last.cpu() >= 0 ? round(last.cpu()) : null);
        }
        // стабильность за окно: доля замеров с нормальным TPS, просадки (заходы ниже нормы), минимум, обрывы связи
        int withTps = 0;
        int okCount = 0;
        int dips = 0;
        int gaps = 0;
        double min = Double.MAX_VALUE;
        double sum = 0;
        boolean inDip = false;
        Sample prev = null;
        for (Sample s : t.samples) {
            if (prev != null && s.at() - prev.at() > DOWN_MS) gaps++;
            prev = s;
            if (!s.hasTps()) continue;
            withTps++;
            sum += s.tps();
            min = Math.min(min, s.tps());
            boolean ok = s.tps() >= OK_TPS;
            if (ok) okCount++;
            if (!ok && !inDip) dips++;
            inDip = !ok;
        }
        if (down) gaps++;
        m.put("stability", withTps == 0 ? null : (int) Math.round(100.0 * okCount / withTps));
        m.put("minTps", withTps == 0 ? null : round(min));
        m.put("avgTps", withTps == 0 ? null : round(sum / withTps));
        m.put("dips", dips);
        m.put("gaps", gaps);
        m.put("samples", t.samples.size());
        m.put("history", history(t.samples, now));
        return m;
    }

    /**
     * Поминутная история за {@link #MINUTES} минут, старое первым, последний элемент — текущая минута. TPS — минимум
     * минуты (просадку не сглаживаем), heap и CPU — максимум, в процентах. Минута без замеров — null (обрыв виден).
     */
    static Map<String, Object> history(Iterable<Sample> samples, long now) {
        Double[] tps = new Double[MINUTES];
        Double[] heap = new Double[MINUTES];
        Double[] cpu = new Double[MINUTES];
        for (Sample s : samples) {
            long ago = (now - s.at()) / 60_000L;
            if (ago < 0 || ago >= MINUTES) continue;
            int i = MINUTES - 1 - (int) ago;
            if (s.hasTps()) tps[i] = tps[i] == null ? round(s.tps()) : Math.min(tps[i], round(s.tps()));
            if (s.heapMaxMb() > 0) {
                double h = round(100.0 * s.heapUsedMb() / s.heapMaxMb());
                heap[i] = heap[i] == null ? h : Math.max(heap[i], h);
            }
            if (s.cpu() >= 0) cpu[i] = cpu[i] == null ? round(s.cpu()) : Math.max(cpu[i], round(s.cpu()));
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("tps", Arrays.asList(tps));
        h.put("heap", Arrays.asList(heap));
        h.put("cpu", Arrays.asList(cpu));
        return h;
    }

    static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
