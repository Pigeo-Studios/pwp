package com.pwp.core.events;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Живые события для лаунчера и сайта (SSE, лаунчер 5.1): новость, обновление файлов, «Сбор на бой», бой на
 * карте, ответ на обращение.
 *
 * <ul>
 *   <li>Событие — тип + маленький JSON (≤ {@link #MAX_DATA_BYTES} байт): заголовок и id, полный текст клиент
 *       берёт обычным запросом. Публичные события — без uuid/IP/портов; личное ({@link #publishTo}) уходит только
 *       своему uuid.
 *   <li>Кольцо последних {@link #RING} событий: переподключившийся клиент присылает {@code Last-Event-ID} и
 *       получает пропущенное — без потерь и дублей (клиент склеивает по id). Устаревшее не досылается
 *       ({@link #replayTtl}: «Сбор на бой» старше 2 мин уже неправда).
 *   <li>id растут и между перезапусками core: счёт начинается с текущего времени в мс.
 *   <li>Лимит потоков с одного IP и общий — {@link #subscribe} отвечает отказом, подписка не создаётся.
 *   <li>{@code key} склеивает повтор (правка новости не зовёт второй раз).
 * </ul>
 *
 * Сеть — {@link Sink} (в проде — {@code SseClient} Javalin, в тестах — список). Отправка — вне общего замка;
 * порядок и дубли на одном клиенте держит {@code lastSent} подписки.
 */
public final class EventHub {
    private static final Logger LOG = LoggerFactory.getLogger(EventHub.class);

    public static final int MAX_DATA_BYTES = 300;
    public static final int RING = 256;
    static final long DAY = 24 * 3600_000L;

    /** Общий хаб core: 6 потоков с IP (семья за одним роутером), 5000 всего. */
    public static final EventHub INSTANCE = new EventHub(6, 5000, System::currentTimeMillis);

    /** Куда писать события одного клиента. false — клиент отвалился, подписка снимается. */
    public interface Sink {
        /** id == null — событие вне кольца (снимок состояния при подключении). */
        boolean send(String id, String type, String data);

        boolean ping();

        void close();
    }

    public record Event(long id, String type, String key, String data, String uuid, long at) {}

    public enum Open {
        OK,
        IP_LIMIT,
        FULL
    }

    private static final class Sub {
        final String ip;
        final String uuid;
        long lastSent;

        Sub(String ip, String uuid) {
            this.ip = ip;
            this.uuid = uuid;
        }
    }

    private final int maxPerIp;
    private final int maxTotal;
    private final LongSupplier clock;
    private final Gson gson = new com.google.gson.GsonBuilder().disableHtmlEscaping().create();
    private final Deque<Event> ring = new ArrayDeque<>();
    private final Map<Sink, Sub> subs = new ConcurrentHashMap<>();
    private long seq;

    public EventHub(int maxPerIp, int maxTotal, LongSupplier clock) {
        this.maxPerIp = maxPerIp;
        this.maxTotal = maxTotal;
        this.clock = clock;
        this.seq = clock.getAsLong();
    }

    /** Сколько живых событий досылать при переподключении (мс). */
    static long replayTtl(String type) {
        return switch (type) {
            case "seeding", "match" -> 120_000L;
            default -> DAY;
        };
    }

    /** Откажет ли {@link #subscribe} этому IP прямо сейчас — для 429 до открытия потока. */
    public Open check(String ip) {
        if (subs.size() >= maxTotal) return Open.FULL;
        long fromIp = subs.values().stream().filter(s -> s.ip.equals(ip)).count();
        return fromIp >= maxPerIp ? Open.IP_LIMIT : Open.OK;
    }

    /**
     * Подписать клиента. uuid == null — публичный поток; иначе — публичные + личные этого uuid.
     * lastEventId — заголовок {@code Last-Event-ID} (null/мусор — без досылки).
     */
    public Open subscribe(Sink sink, String ip, String uuid, String lastEventId, Map<String, ?> snapshot) {
        Objects.requireNonNull(sink);
        Sub sub;
        List<Event> replay = new ArrayList<>();
        synchronized (this) {
            Open o = check(ip);
            if (o != Open.OK) return o;
            sub = new Sub(ip, uuid);
            subs.put(sink, sub);
            long last = parseId(lastEventId);
            long now = clock.getAsLong();
            if (last >= 0) {
                for (Event e : ring) {
                    if (e.id > last && visible(e, uuid) && now - e.at <= replayTtl(e.type)) replay.add(e);
                }
            }
        }
        if (snapshot != null && !sink.send(null, "state", fit(snapshot))) {
            drop(sink);
            return Open.OK;
        }
        for (Event e : replay) deliver(sink, sub, e);
        return Open.OK;
    }

    public void unsubscribe(Sink sink) {
        subs.remove(sink);
    }

    /** Публичное событие всем. key != null — повтор с тем же key (пока он в кольце) не отправляется. */
    public Event publish(String type, String key, Map<String, ?> payload) {
        return add(type, key, payload, null);
    }

    /** Личное событие одному игроку (его поток {@code /api/v1/launcher/events}). */
    public Event publishTo(String uuid, String type, Map<String, ?> payload) {
        Objects.requireNonNull(uuid, "uuid");
        return add(type, null, payload, uuid);
    }

    /** Пинг-комментарий всем (держит соединение через прокси и выявляет отвалившихся). */
    public void ping() {
        for (Sink s : new ArrayList<>(subs.keySet())) {
            boolean ok;
            try {
                ok = s.ping();
            } catch (RuntimeException e) {
                ok = false;
            }
            if (!ok) drop(s);
        }
    }

    public int size() {
        return subs.size();
    }

    synchronized List<Event> ringCopy() {
        return new ArrayList<>(ring);
    }

    private Event add(String type, String key, Map<String, ?> payload, String uuid) {
        Objects.requireNonNull(type, "type");
        String data = fit(payload);
        Event e;
        synchronized (this) {
            if (key != null) {
                for (Event x : ring) {
                    if (key.equals(x.key)) return null;
                }
            }
            e = new Event(++seq, type, key, data, uuid, clock.getAsLong());
            ring.addLast(e);
            while (ring.size() > RING) ring.removeFirst();
        }
        for (Map.Entry<Sink, Sub> en : subs.entrySet()) {
            if (visible(e, en.getValue().uuid)) deliver(en.getKey(), en.getValue(), e);
        }
        return e;
    }

    private void deliver(Sink sink, Sub sub, Event e) {
        boolean ok;
        synchronized (sub) {
            if (e.id <= sub.lastSent) return; // уже ушло (досылка и рассылка пересеклись)
            try {
                ok = sink.send(Long.toString(e.id), e.type, e.data);
            } catch (RuntimeException ex) {
                ok = false;
            }
            if (ok) sub.lastSent = e.id;
        }
        if (!ok) drop(sink);
    }

    private void drop(Sink sink) {
        if (subs.remove(sink) == null) return;
        try {
            sink.close();
        } catch (RuntimeException e) {
            LOG.debug("EventHub: закрытие потока — {}", e.toString());
        }
    }

    private static boolean visible(Event e, String uuid) {
        return e.uuid == null || e.uuid.equals(uuid);
    }

    static long parseId(String s) {
        if (s == null || s.isBlank()) return -1;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * JSON события в пределах {@link #MAX_DATA_BYTES}: длинные строки (заголовок, тема) укорачиваются с «…»;
     * не влезло и так — ошибка программиста (в событие кладут только короткое).
     */
    String fit(Map<String, ?> payload) {
        JsonObject o = gson.toJsonTree(payload == null ? Map.of() : payload).getAsJsonObject();
        String s = gson.toJson(o);
        int limit = 160;
        while (bytes(s) > MAX_DATA_BYTES && limit >= 8) {
            for (Map.Entry<String, JsonElement> en : o.entrySet()) {
                JsonElement v = en.getValue();
                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                    String t = v.getAsString();
                    if (t.codePointCount(0, t.length()) > limit) {
                        o.addProperty(en.getKey(), t.substring(0, t.offsetByCodePoints(0, limit - 1)) + "…");
                    }
                }
            }
            s = gson.toJson(o);
            limit /= 2;
        }
        if (bytes(s) > MAX_DATA_BYTES) throw new IllegalArgumentException("event too large: " + bytes(s));
        return s;
    }

    private static int bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }
}
