package com.pwp.core.holiday;

import com.google.gson.GsonBuilder;
import com.pwp.api.holiday.SeasonPhase;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Праздник в формате лаунчера ({@code pwp-launcher/docs/SEASONS.md}): {@code active} — всё для оформления (id, start,
 * end датами {@code yyyy-MM-dd}, title, body, accent, background, particles, sound, event), {@code next} — id и
 * начало. Источник — событие core из БД ({@link HolidayService}); раньше это был отдельный календарь
 * {@code seasons.json}. Всё, что уходит наружу, проверено, как проверял календарь: цвет {@code #rrggbb}, фон — только
 * http(s) или путь core, частицы и звук — из списка лаунчера.
 */
public final class LauncherSeason {
    static final Set<String> PARTICLES = Set.of("snow", "leaves", "confetti", "none");
    static final Set<String> SOUNDS = Set.of("bells", "spooky", "radio");
    static final int TITLE_MAX = 80;
    static final int BODY_MAX = 300;
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    private LauncherSeason() {}

    /**
     * Сезон для лаунчера идёт с тизера (13.12: «нет праздничного оформления» за неделю до Нового года — снег, цвет и
     * открытка «С наступающим» уже нужны) и пока событие видно игрокам: идёт, перерыв между окнами, «после».
     */
    static boolean shown(SeasonPhase p) {
        return p == SeasonPhase.TEASER || p == SeasonPhase.LIVE || p == SeasonPhase.BREAK || p == SeasonPhase.AFTERGLOW;
    }

    /** {@code active} лаунчера по событию. */
    static Map<String, Object> active(HolidayService.Event e, long now, Map<String, Object> goal) {
        HolidayConfig c = e.cfg();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id());
        // начало — с тизера (лаунчер показывает сезон с start по end); одно на весь сезон — открытка придёт один раз
        m.put("start", (e.window().teaser() != null ? e.window().teaser() : e.window().start()).toString());
        m.put("end", (e.window().afterglowUntil() != null ? e.window().afterglowUntil() : e.window().end()).toString());
        m.put("title", texts(c.title, TITLE_MAX));
        m.put("body", texts(c.greeting, BODY_MAX));
        String accent = c.theme == null || c.theme.accent == null ? "" : c.theme.accent.trim();
        m.put("accent", COLOR.matcher(accent).matches() ? accent.toLowerCase(Locale.ROOT) : "");
        m.put("background", safeUrl(c.theme == null ? null : c.theme.background));
        m.put("particles", particles(c.theme == null ? null : c.theme.particles));
        m.put("sound", sound(c.theme == null ? null : c.theme.sound, e.row().kind));
        // «ивент и награды» лаунчер только хранит: коротко — фаза, валюта, общая цель
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("kind", e.row().kind);
        ev.put("phase", e.phase(now).id());
        ev.put("currency", c.currency == null ? Map.of() : c.currency.name);
        if (goal != null) ev.put("goal", Map.of("progress", goal.get("progress"), "target", goal.get("target")));
        m.put("event", ev);
        return m;
    }

    /** Частицы лаунчера: свои значения событий сводятся к понятным лаунчеру ({@code embers} → листья и т.д.). */
    static String particles(String p) {
        if (p == null) return "none";
        String v = p.trim().toLowerCase(Locale.ROOT);
        if (PARTICLES.contains(v)) return v;
        return switch (v) {
            case "embers" -> "leaves";
            case "petals" -> "confetti";
            default -> "none";
        };
    }

    /** Звук уведомлений: из списка лаунчера, иначе по празднику (Новый год — колокола, Хеллоуин — жуткий). */
    static String sound(String s, String kind) {
        String v = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        if (SOUNDS.contains(v)) return v;
        return switch (kind == null ? "" : kind) {
            case "newyear" -> "bells";
            case "halloween" -> "spooky";
            default -> "radio";
        };
    }

    static Map<String, String> texts(Map<String, String> m, int max) {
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
        String low = u.toLowerCase(Locale.ROOT);
        boolean ok = low.startsWith("https://") || low.startsWith("http://") || (u.startsWith("/") && !u.startsWith("//"));
        return ok && u.length() <= 300 && u.chars().noneMatch(ch -> ch <= ' ' || ch == '"' || ch == '<' || ch == '>' || ch == '\\')
                ? u
                : "";
    }

    /** JSON ответа целиком ({@code success} + {@code data}, null пишутся) — ETag считается по этим байтам. */
    static String json(Map<String, Object> body) {
        Map<String, Object> wrap = new LinkedHashMap<>();
        wrap.put("success", true);
        wrap.put("data", body);
        return new GsonBuilder().disableHtmlEscaping().serializeNulls().create().toJson(wrap);
    }

    static String etag(String json) {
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
