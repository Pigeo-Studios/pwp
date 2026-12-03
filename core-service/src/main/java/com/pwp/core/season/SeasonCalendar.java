package com.pwp.core.season;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Календарь праздников («сезонов») для лаунчера: каждый год с {@code from} по {@code to} (MM-DD, через Новый год —
 * можно), тексты открытки на ru/uk/en, акцент, фон, частицы, звук и пока пустое {@code event} (ивент и награды —
 * отдельная задача). Формат файла — {@code pwp-launcher/docs/SEASONS.md}.
 *
 * <p>Битая запись не роняет календарь: пропускается с предупреждением в лог. Всё, что уходит наружу, проверено:
 * ссылки — только http(s) или путь core ({@code /…}), цвет — {@code #RRGGBB}, частицы и звук — из списка.
 */
public final class SeasonCalendar {
    private static final Logger LOG = LoggerFactory.getLogger(SeasonCalendar.class);
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Europe/Moscow");
    static final Set<String> PARTICLES = Set.of("snow", "leaves", "confetti", "none");
    static final Set<String> SOUNDS = Set.of("bells", "spooky", "radio");
    static final Set<String> LANGS = Set.of("ru", "uk", "en");
    static final int TITLE_MAX = 80;
    static final int BODY_MAX = 300;
    static final int EVENT_MAX_BYTES = 4096;
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM-dd");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** Запись файла (Gson). */
    public static final class Season {
        public String id;
        public String from;
        public String to;
        public Map<String, String> title;
        public Map<String, String> body;
        public String accent;
        public String background;
        public String particles;
        public String sound;
        /** Ивент сезона и награды — пока свободная форма (объект до 4 КБ, иначе null), лаунчер его не трогает. */
        public JsonElement event;
    }

    /** Файл целиком: пояс, в котором меняется день (по умолчанию Москва), и сезоны по порядку приоритета. */
    public static final class FileData {
        public String zone;
        public List<Season> seasons;
    }

    /** Проверенный сезон с днями начала и конца. */
    record Entry(Season s, MonthDay from, MonthDay to) {}

    /** Сезон, идущий в конкретном году: первый и последний день включительно. */
    public record Window(Season season, LocalDate start, LocalDate end) {}

    private final List<Entry> entries;
    private final ZoneId zone;

    private SeasonCalendar(List<Entry> entries, ZoneId zone) {
        this.entries = entries;
        this.zone = zone;
    }

    public static SeasonCalendar empty() {
        return new SeasonCalendar(List.of(), DEFAULT_ZONE);
    }

    /** Разобрать файл; кривое — пропустить (весь файл битый — пустой календарь). */
    public static SeasonCalendar parse(String json) {
        FileData f;
        try {
            f = GSON.fromJson(json, FileData.class);
        } catch (JsonParseException e) {
            LOG.warn("Сезоны: файл не разобран — праздников нет", e);
            return empty();
        }
        if (f == null) return empty();
        ZoneId zone = DEFAULT_ZONE;
        if (f.zone != null && !f.zone.isBlank()) {
            try {
                zone = ZoneId.of(f.zone.trim());
            } catch (DateTimeException e) {
                LOG.warn("Сезоны: неизвестный пояс {} — беру Europe/Moscow", f.zone, e);
            }
        }
        List<Entry> out = new ArrayList<>();
        Set<String> ids = new java.util.HashSet<>();
        if (f.seasons != null) {
            for (Season s : f.seasons) {
                Entry e = check(s);
                if (e != null && ids.add(e.s().id)) out.add(e);
                else if (e != null) LOG.warn("Сезоны: повтор id {} — пропущен", e.s().id);
            }
        }
        return new SeasonCalendar(List.copyOf(out), zone);
    }

    static Entry check(Season s) {
        if (s == null || s.id == null || !ID.matcher(s.id).matches()) {
            LOG.warn("Сезоны: запись без верного id (a-z, 0-9, _ -, до 32) — пропущена");
            return null;
        }
        MonthDay from;
        MonthDay to;
        try {
            from = MonthDay.parse(s.from, MD);
            to = MonthDay.parse(s.to, MD);
        } catch (RuntimeException e) {
            LOG.warn("Сезоны: {} — даты from/to не MM-DD, пропущен", s.id, e);
            return null;
        }
        Season c = new Season();
        c.id = s.id;
        c.from = s.from;
        c.to = s.to;
        c.title = texts(s.title, TITLE_MAX);
        c.body = texts(s.body, BODY_MAX);
        if (!c.title.containsKey("ru") && !c.title.containsKey("en")) {
            LOG.warn("Сезоны: {} — нет заголовка ни на ru, ни на en, пропущен", s.id);
            return null;
        }
        c.accent = s.accent != null && COLOR.matcher(s.accent.trim()).matches() ? s.accent.trim().toLowerCase(java.util.Locale.ROOT) : "";
        c.background = safeUrl(s.background);
        c.particles = s.particles != null && PARTICLES.contains(s.particles) ? s.particles : "none";
        c.sound = s.sound != null && SOUNDS.contains(s.sound) ? s.sound : "radio";
        if (s.event != null && s.event.isJsonObject()) {
            int size = GSON.toJson(s.event).getBytes(StandardCharsets.UTF_8).length;
            if (size <= EVENT_MAX_BYTES) c.event = s.event;
            else LOG.warn("Сезоны: {} — event больше {} байт, не отдаю", s.id, EVENT_MAX_BYTES);
        }
        return new Entry(c, from, to);
    }

    private static Map<String, String> texts(Map<String, String> m, int max) {
        Map<String, String> out = new LinkedHashMap<>();
        if (m == null) return out;
        for (String lang : List.of("ru", "uk", "en")) {
            String v = m.get(lang);
            if (v == null || v.isBlank()) continue;
            v = v.trim();
            out.put(lang, v.length() > max ? v.substring(0, max - 1) + "…" : v);
        }
        return out;
    }

    /** Фон: http(s)-ссылка или путь core от корня ({@code /season/newyear.webp}); иначе пусто. */
    static String safeUrl(String url) {
        if (url == null) return "";
        String u = url.trim();
        String low = u.toLowerCase(java.util.Locale.ROOT);
        boolean ok = low.startsWith("https://") || low.startsWith("http://") || (u.startsWith("/") && !u.startsWith("//"));
        return ok && u.length() <= 300 && u.chars().noneMatch(c -> c <= ' ' || c == '"' || c == '<' || c == '>' || c == '\\') ? u : "";
    }

    public ZoneId zone() {
        return zone;
    }

    public int size() {
        return entries.size();
    }

    /** Окно сезона, в котором лежит день: начало в этом или прошлом году (Новый год 25.12–14.01). */
    static Window windowAround(Entry e, LocalDate day) {
        for (int y : new int[] {day.getYear(), day.getYear() - 1}) {
            LocalDate start = e.from().atYear(y);
            LocalDate end = e.to().atYear(e.to().isBefore(e.from()) ? y + 1 : y);
            if (!day.isBefore(start) && !day.isAfter(end)) return new Window(e.s(), start, end);
        }
        return null;
    }

    /** Идущий сезон (первый по порядку файла, если совпали) или null. */
    public Window active(LocalDate day) {
        for (Entry e : entries) {
            Window w = windowAround(e, day);
            if (w != null) return w;
        }
        return null;
    }

    /** Ближайший будущий сезон (начинается позже этого дня, в пределах года). */
    public Window next(LocalDate day) {
        Window best = null;
        for (Entry e : entries) {
            for (int y : new int[] {day.getYear(), day.getYear() + 1}) {
                LocalDate start = e.from().atYear(y);
                if (!start.isAfter(day)) continue;
                if (best == null || start.isBefore(best.start())) {
                    LocalDate end = e.to().atYear(e.to().isBefore(e.from()) ? y + 1 : y);
                    best = new Window(e.s(), start, end);
                }
                break;
            }
        }
        return best;
    }

    /** id идущего сезона или пустая строка. */
    public String activeId(LocalDate day) {
        Window w = active(day);
        return w == null ? "" : w.season().id;
    }

    /** Тело {@code /api/v1/public/season}: {@code active} (всё для оформления) и {@code next} (id и начало). */
    public Map<String, Object> body(LocalDate day) {
        Map<String, Object> m = new LinkedHashMap<>();
        Window a = active(day);
        m.put("active", a == null ? null : full(a));
        Window n = next(day);
        if (n != null) {
            Map<String, Object> nx = new LinkedHashMap<>();
            nx.put("id", n.season().id);
            nx.put("start", n.start().toString());
            m.put("next", nx);
        } else {
            m.put("next", null);
        }
        return m;
    }

    private static Map<String, Object> full(Window w) {
        Season s = w.season();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id);
        m.put("start", w.start().toString());
        m.put("end", w.end().toString());
        m.put("title", s.title);
        m.put("body", s.body);
        m.put("accent", s.accent);
        m.put("background", s.background);
        m.put("particles", s.particles);
        m.put("sound", s.sound);
        m.put("event", s.event);
        return m;
    }

    /** JSON ответа целиком (с {@code success}) — один раз, чтобы ETag считался по тем же байтам. */
    public static String json(Map<String, Object> body) {
        Map<String, Object> wrap = new LinkedHashMap<>();
        wrap.put("success", true);
        wrap.put("data", body);
        return new GsonBuilder().disableHtmlEscaping().serializeNulls().create().toJson(wrap);
    }

    /** Слабый, но стабильный ETag: первые 16 hex SHA-256 тела. */
    public static String etag(String json) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("\"");
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
            return sb.append('"').toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
