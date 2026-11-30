package com.pwp.core.metrics;

import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Нагрузка машины, на которой работает core (на VPS — та же машина, что и игровые серверы): CPU системы, занятая
 * физическая память, ядра, heap и аптайм core. Замер — не чаще раза в {@link #SAMPLE_MS}, история за час — тот же
 * формат, что у серверов ({@link ServerHealth#history}: поле {@code heap} здесь — занятая RAM машины, %).
 */
public final class HostLoad {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(HostLoad.class);
    static final long SAMPLE_MS = 10_000L;
    private static final long STARTED = System.currentTimeMillis();
    private static final Deque<ServerHealth.Sample> SAMPLES = new ArrayDeque<>();
    private static boolean warned;

    private HostLoad() {}

    /** Замер, если прошлый старше {@link #SAMPLE_MS}. Зовут heartbeat и запрос сайта. */
    public static synchronized void sample(long now) {
        ServerHealth.Sample last = SAMPLES.peekLast();
        if (last != null && now - last.at() < SAMPLE_MS) return;
        long[] ram = ram();
        SAMPLES.addLast(new ServerHealth.Sample(now, 0, 0, 0, ram[0], ram[1], cpu()));
        while (!SAMPLES.isEmpty() && now - SAMPLES.peekFirst().at() > ServerHealth.WINDOW_MS) SAMPLES.pollFirst();
    }

    public static synchronized Map<String, Object> snapshot(long now) {
        sample(now);
        ServerHealth.Sample last = SAMPLES.peekLast();
        Runtime rt = Runtime.getRuntime();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cores", rt.availableProcessors());
        m.put("cpu", last != null && last.cpu() >= 0 ? ServerHealth.round(last.cpu()) : null);
        m.put("ramUsedMb", last != null && last.heapMaxMb() > 0 ? last.heapUsedMb() : null);
        m.put("ramTotalMb", last != null && last.heapMaxMb() > 0 ? last.heapMaxMb() : null);
        m.put("coreHeapUsedMb", (rt.totalMemory() - rt.freeMemory()) >> 20);
        m.put("coreHeapMaxMb", rt.maxMemory() >> 20);
        m.put("coreUptimeSec", (now - STARTED) / 1000);
        m.put("history", ServerHealth.history(SAMPLES, now));
        return m;
    }

    /** CPU всей машины, %; -1 — JVM не отдаёт. */
    private static double cpu() {
        try {
            OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
                double v = sun.getCpuLoad();
                return v >= 0 ? v * 100.0 : -1;
            }
        } catch (RuntimeException | LinkageError e) {
            warnOnce(e);
        }
        return -1;
    }

    /** {занято, всего} физической памяти, МБ; {0, 0} — JVM не отдаёт. */
    private static long[] ram() {
        try {
            OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
                long total = sun.getTotalMemorySize();
                long free = sun.getFreeMemorySize();
                if (total > 0) return new long[] {(total - free) >> 20, total >> 20};
            }
        } catch (RuntimeException | LinkageError e) {
            warnOnce(e);
        }
        return new long[] {0, 0};
    }

    private static void warnOnce(Throwable e) {
        if (warned) return;
        warned = true;
        LOG.warn("Нагрузка машины недоступна (com.sun.management)", e);
    }
}
