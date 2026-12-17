package com.pwp.core.social;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Где игрок сейчас ({@code docs/SOCIAL_PLAN.md} §6.2): из heartbeat серверов (поле {@code players} — uuid онлайна), в
 * памяти core. Сервер {@code match_*} — матч (карта и режим из того же heartbeat), остальные — лобби. Нет heartbeat'а с
 * игроком дольше {@link #STALE_MS} — «не в сети». Вход игрока (не было — появился) кладёт событие {@code online} в
 * {@link SocialEvents}: серверы друзей покажут тост.
 */
public final class Presence {
    /** Heartbeat серверов — раз в ~15–30 с; три пропуска — ушёл. */
    public static final long STALE_MS = 90_000;

    /** Где игрок: сервер, лобби ли, карта и режим матча, когда видели. */
    public record Where(String server, boolean lobby, String map, String mode, long seen, String name) {}

    private static final Map<String, Where> WHERE = new ConcurrentHashMap<>();
    /** uuid онлайна по серверу из прошлого heartbeat'а — кто ушёл с сервера. */
    private static final Map<String, List<String>> BY_SERVER = new ConcurrentHashMap<>();
    /** Когда игрока последний раз видел хоть один сервер: переход лобби → матч — не «вошёл в игру». */
    private static final Map<String, Long> SEEN = new ConcurrentHashMap<>();
    /** Запуск core: первые {@link #STALE_MS} все «входят» разом — тостов «друг в сети» не шлём. */
    private static final long STARTED = System.currentTimeMillis();
    /**
     * Записи старше суток забываются ({@link #sweep}): для них {@code of} и «вошёл в игру» и так считают игрока не в
     * сети (порог {@link #STALE_MS} много меньше), а без чистки память растёт с каждым когда-либо заходившим.
     */
    static final long FORGET_MS = 24L * 60 * 60 * 1000;
    /** Чистка — не чаще раза в столько (из heartbeat'а). */
    static final long SWEEP_EVERY_MS = 10L * 60 * 1000;
    /** Когда сервер последний раз прислал heartbeat — для чистки {@link #BY_SERVER} от закрытых серверов матчей. */
    private static final Map<String, Long> SERVER_SEEN = new ConcurrentHashMap<>();

    private static final java.util.concurrent.atomic.AtomicLong LAST_SWEEP =
            new java.util.concurrent.atomic.AtomicLong(Long.MIN_VALUE);

    private Presence() {}

    /** Heartbeat сервера со списком онлайна; {@code names} — ники в том же порядке (может быть короче). */
    public static void heartbeat(
            String server, String map, String mode, List<String> players, List<String> names, long now) {
        if (server == null || players == null) return;
        boolean lobby = !server.startsWith("match_");
        List<String> list = new ArrayList<>(players.size());
        for (int i = 0; i < players.size() && i < 500; i++) {
            String u = norm(players.get(i));
            if (u.length() != 36) continue;
            String name = names != null && i < names.size() ? names.get(i) : "";
            Long seen = SEEN.put(u, now);
            boolean cameOnline = seen == null || now - seen > STALE_MS;
            WHERE.put(u, new Where(server, lobby, lobby ? "" : nz(map), lobby ? "" : nz(mode), now, nz(name)));
            if (cameOnline && now - STARTED > STALE_MS) SocialEvents.online(u, nz(name), now);
            list.add(u);
        }
        // кто был на этом сервере, но пропал — если больше нигде не виден, считаем ушедшим сразу
        List<String> before = BY_SERVER.put(server, list);
        if (before != null) {
            for (String u : before) {
                if (list.contains(u)) continue;
                Where w = WHERE.get(u);
                if (w != null && server.equals(w.server())) WHERE.remove(u);
            }
        }
        SERVER_SEEN.put(server, now);
        long last = LAST_SWEEP.get();
        if ((last == Long.MIN_VALUE || now - last >= SWEEP_EVERY_MS) && LAST_SWEEP.compareAndSet(last, now)) sweep(now);
    }

    /**
     * Забыть всё, что не обновлялось дольше {@link #FORGET_MS}: отметки «видели», места и списки замолчавших серверов.
     * Поведение не меняется — такая запись и так значит «не в сети» и «следующий заход — вход в игру».
     */
    static void sweep(long now) {
        SEEN.values().removeIf(t -> now - t > FORGET_MS);
        WHERE.values().removeIf(w -> now - w.seen() > FORGET_MS);
        SERVER_SEEN.entrySet().removeIf(e -> {
            if (now - e.getValue() <= FORGET_MS) return false;
            BY_SERVER.remove(e.getKey());
            return true;
        });
    }

    /** Только для тестов: сколько отметок «видели» в памяти. */
    static int seenCount() {
        return SEEN.size();
    }

    /** Где игрок или null (не в сети). */
    public static Where of(String uuid, long now) {
        Where w = WHERE.get(norm(uuid));
        return w == null || now - w.seen() > STALE_MS ? null : w;
    }

    /** Онлайн ли кто-то из списка (для фильтров). */
    public static List<String> online(Collection<String> uuids, long now) {
        List<String> out = new ArrayList<>();
        for (String u : uuids) if (of(u, now) != null) out.add(norm(u));
        return out;
    }

    /** Где вне игры (волна 3Б): открыт личный поток событий лаунчера или сайта. */
    public enum App {
        LAUNCHER,
        SITE
    }

    /** Открытые личные потоки: uuid → сколько по каждому месту (вкладок сайта бывает несколько). */
    private static final Map<String, int[]> APPS = new ConcurrentHashMap<>();

    public static void appOpen(String uuid, App app) {
        APPS.compute(norm(uuid), (k, v) -> {
            int[] c = v == null ? new int[App.values().length] : v;
            c[app.ordinal()]++;
            return c;
        });
    }

    public static void appClose(String uuid, App app) {
        APPS.computeIfPresent(norm(uuid), (k, v) -> {
            v[app.ordinal()] = Math.max(0, v[app.ordinal()] - 1);
            for (int n : v) if (n > 0) return v;
            return null;
        });
    }

    /** В лаунчере или на сайте (лаунчер — первым); null — ни там, ни там. */
    public static App app(String uuid, long now) {
        int[] c = APPS.get(norm(uuid));
        if (c == null) return null;
        for (App a : App.values()) if (c[a.ordinal()] > 0) return a;
        return null;
    }

    /**
     * Где человек для смотрящего с связью {@code rel}: его «в сети» закрыто ({@code Privacy.ONLINE}) — «не в сети»,
     * иначе настоящее место (дальше его режет {@code WhereNow.shown}).
     */
    public static com.pwp.api.social.WhereNow.Status shown(String uuid, com.pwp.api.social.Privacy.Relation rel, long now) {
        com.pwp.api.social.WhereNow.Status s = status(uuid, now);
        if (s == com.pwp.api.social.WhereNow.Status.OFFLINE) return s;
        boolean open = com.pwp.api.social.Privacy.allows(
                com.pwp.core.db.PrivacyRepository.get(uuid), com.pwp.api.social.Privacy.Field.ONLINE, rel);
        return open ? s : com.pwp.api.social.WhereNow.Status.OFFLINE;
    }

    /** Где человек по одному правилу {@code WhereNow} (игра важнее лаунчера и сайта). */
    public static com.pwp.api.social.WhereNow.Status status(String uuid, long now) {
        Where w = of(uuid, now);
        App a = app(uuid, now);
        return com.pwp.api.social.WhereNow.of(w == null ? null : w.lobby(), a == null ? null : a.name());
    }

    /**
     * Поля статуса для ответа: {@code status} по правилу видимости; карта и режим боя — только своим
     * ({@code WhereNow.showsMatchDetails}); {@code lfg} — «Ищу пати», {@code partySize}/{@code partyMax} — своим.
     * Строку из них собирает {@code StatusLine} у клиента.
     */
    public static void put(java.util.Map<String, Object> m, String uuid, com.pwp.api.social.WhereNow.Viewer viewer, long now) {
        put(m, uuid, viewer == com.pwp.api.social.WhereNow.Viewer.CLOSE
                ? com.pwp.api.social.Privacy.Relation.FRIEND
                : com.pwp.api.social.Privacy.Relation.STRANGER, now);
    }

    /**
     * То же по связи смотрящего с человеком: сначала его приватность «в сети» ({@code Privacy.shownStatus} — не
     * разрешено, значит «не в сети», без тегов), потом правило места {@code WhereNow}.
     */
    public static void put(java.util.Map<String, Object> m, String uuid, com.pwp.api.social.Privacy.Relation rel, long now) {
        com.pwp.api.social.WhereNow.Viewer viewer = com.pwp.api.social.Privacy.viewer(rel);
        com.pwp.api.social.WhereNow.Status s = shown(uuid, rel, now);
        m.put("status", com.pwp.api.social.WhereNow.shown(s, viewer).name());
        if (com.pwp.api.social.WhereNow.showsMatchDetails(s, viewer)) {
            Where w = of(uuid, now);
            if (w != null) {
                m.put("server", w.server());
                m.put("map", w.map());
                m.put("mode", w.mode());
            }
        }
        // теги статуса (волна 3Б, M, StatusLine.seen): «Ищу пати» — всем, кто видит человека в сети; пати — своим
        boolean online = com.pwp.api.social.WhereNow.online(s);
        if (online && PartyHub.lfg(uuid, now)) m.put("lfg", true);
        if (online && viewer == com.pwp.api.social.WhereNow.Viewer.CLOSE) {
            int[] party = PartyHub.partySize(uuid);
            if (party != null) {
                m.put("partySize", party[0]);
                m.put("partyMax", party[1]);
            }
        }
    }

    /** Только для тестов. */
    static void clear() {
        WHERE.clear();
        BY_SERVER.clear();
        SEEN.clear();
        SERVER_SEEN.clear();
        LAST_SWEEP.set(Long.MIN_VALUE);
        APPS.clear();
    }

    private static String norm(String u) {
        return u == null ? "" : u.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
