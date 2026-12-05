package com.pwp.core.events;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Источники событий, которые core видит только опросом (раз в {@link #TICK_MS}):
 *
 * <ul>
 *   <li>{@code seeding} — онлайн сети и «до боя не хватает N» (heartbeat'ы серверов, {@code SeedingGoal}).
 *       Цель сменилась — сразу (но не чаще раза в 30 с), изменился только онлайн — не чаще раза в минуту;
 *   <li>{@code match} — бой на карте: карта, режим, фаза (ни счёта, ни тикетов);
 *   <li>{@code update} — изменился манифест файлов игры или вышел лаунчер (раз в минуту, первая сверка — только
 *       запоминает);
 *   <li>{@code season} — начался или кончился праздник ({@code HolidayService.activeSeasonId}, события core в БД): {@code {id}}, пусто — кончился.
 * </ul>
 *
 * Новости и ответы на обращения шлются сразу из своих мест (NewsController, ReportRepository).
 */
public final class EventWatch {
    private static final Logger LOG = LoggerFactory.getLogger(EventWatch.class);
    public static final long TICK_MS = 15_000;
    static final long SEEDING_MIN_GAP = 30_000;
    static final long ONLINE_MIN_GAP = 60_000;
    static final int MANIFEST_EVERY = 4;

    /** Что видно о сборе: онлайн, цель (NONE|START|MICRO|FULL), сколько не хватает и до скольких. */
    public record Seeding(int online, int lobby, String kind, int need, int target) {}

    public record Match(String map, String mode, String phase) {}

    private final EventHub hub;
    private final Supplier<Map<String, Object>> seedingSource;
    private final Supplier<String> manifestSource;
    private final LongSupplier clock;

    private Seeding sentSeeding;
    private long sentSeedingAt;
    private boolean seedingBaseline;
    private Match sentMatch;
    private boolean matchBaseline;
    private String manifest;
    private int ticks;
    private ScheduledExecutorService exec;
    private Supplier<String> seasonSource = () -> null;
    private String sentSeason;

    /**
     * @param seedingSource тело {@code /api/v1/public/seeding} ({@code NetworkController.publicSeeding})
     * @param manifestSource подпись манифеста и версии лаунчера (null — БД недоступна, пропуск)
     */
    public EventWatch(EventHub hub, Supplier<Map<String, Object>> seedingSource, Supplier<String> manifestSource,
            LongSupplier clock) {
        this.hub = hub;
        this.seedingSource = seedingSource;
        this.manifestSource = manifestSource;
        this.clock = clock;
    }

    /** Источник id идущего праздника (пусто — нет, null — пропуск). */
    public EventWatch withSeason(Supplier<String> source) {
        this.seasonSource = source;
        return this;
    }

    public EventWatch start() {
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pwp-events-watch");
            t.setDaemon(true);
            return t;
        });
        exec.scheduleAtFixedRate(() -> {
            try {
                tick();
            } catch (RuntimeException e) {
                LOG.warn("EventWatch: опрос источников событий", e);
            }
        }, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
        return this;
    }

    public void stop() {
        if (exec != null) exec.shutdownNow();
    }

    /** Один опрос источников (публичен для тестов). */
    public void tick() {
        long now = clock.getAsLong();
        Map<String, Object> s = seedingSource.get();
        Seeding seeding = seeding(s);
        if (!seedingBaseline) {
            sentSeeding = seeding;
            sentSeedingAt = now;
            seedingBaseline = true;
        } else if (shouldSendSeeding(sentSeeding, seeding, now - sentSeedingAt)) {
            hub.publish("seeding", null, seedingPayload(seeding));
            sentSeeding = seeding;
            sentSeedingAt = now;
        }

        Match match = match(s);
        if (!matchBaseline) {
            sentMatch = match;
            matchBaseline = true;
        } else if (!Objects.equals(match, sentMatch)) {
            hub.publish("match", null, matchPayload(match));
            sentMatch = match;
        }

        String season = seasonSource.get();
        if (season != null) {
            if (sentSeason != null && !sentSeason.equals(season)) {
                // без ключа склейки: событие и так только на смене, а ключ «season:<id>» глушил повторное начало,
                // пока первое ещё в кольце (выключили и снова включили праздник)
                hub.publish("season", null, Map.of("id", season));
            }
            sentSeason = season;
        }

        if (ticks++ % MANIFEST_EVERY == 0) {
            String sig = manifestSource.get();
            if (sig != null) {
                if (manifest != null && !manifest.equals(sig)) {
                    hub.publish("update", "update:" + sig, Map.of("sig", Integer.toHexString(sig.hashCode())));
                }
                manifest = sig;
            }
        }
    }

    /** Слать ли «Сбор на бой»: цель или нехватка изменились — да (≥ 30 с с прошлого); только онлайн — раз в минуту. */
    static boolean shouldSendSeeding(Seeding sent, Seeding now, long sinceSent) {
        if (Objects.equals(sent, now)) return false;
        if (sinceSent < SEEDING_MIN_GAP) return false;
        if (sent == null || now == null) return true;
        boolean goalChanged = !Objects.equals(sent.kind(), now.kind()) || sent.need() != now.need();
        return goalChanged || sinceSent >= ONLINE_MIN_GAP;
    }

    @SuppressWarnings("unchecked")
    static Seeding seeding(Map<String, Object> s) {
        if (s == null || !Boolean.TRUE.equals(s.get("available"))) return null;
        Map<String, Object> goal = s.get("goal") instanceof Map<?, ?> g ? (Map<String, Object>) g : Map.of();
        return new Seeding(num(s.get("online")), num(s.get("lobby")), String.valueOf(goal.getOrDefault("kind", "NONE")),
                num(goal.get("need")), num(goal.get("target")));
    }

    @SuppressWarnings("unchecked")
    static Match match(Map<String, Object> s) {
        if (s == null || !(s.get("match") instanceof Map<?, ?> m)) return null;
        Map<String, Object> mm = (Map<String, Object>) m;
        return new Match(str(mm.get("map")), str(mm.get("mode")), str(mm.get("phase")));
    }

    /** Событие {@code state} при подключении: то же, что seeding + match одним куском. */
    public static Map<String, Object> snapshot(Map<String, Object> s) {
        Map<String, Object> out = seedingPayload(seeding(s));
        Match m = match(s);
        if (m != null) out.put("match", matchPayload(m));
        return out;
    }

    static Map<String, Object> seedingPayload(Seeding s) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (s == null) {
            m.put("available", false);
            return m;
        }
        m.put("online", s.online());
        m.put("lobby", s.lobby());
        m.put("kind", s.kind());
        m.put("need", s.need());
        m.put("target", s.target());
        return m;
    }

    static Map<String, Object> matchPayload(Match m) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (m == null) return out; // боя нет
        out.put("map", m.map());
        out.put("mode", m.mode());
        out.put("phase", m.phase());
        return out;
    }

    private static int num(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }
}
