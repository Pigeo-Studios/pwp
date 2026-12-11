package com.pigeostudios.pwp.warfare.match;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Строка журнала персонала ({@code logs/pwp-staff.log} матч-сервера): кто какую метку поставил/снял, кто какой путь
 * провёл, кто что запросил у командира, кто где задеплоился. Не в чат — в файл, одной строкой на событие, чтобы панель
 * персонала читала его построчно ({@link #parse}).
 *
 * <pre>
 * 2026-12-12T18:04:11.250Z	mark_add	team=BLUE	player=Nick	uuid=…	side=enemy	icon=tank	x=120	z=-40
 * </pre>
 *
 * Поля — {@code ключ=значение} через табуляцию; время — UTC ISO-8601, второе поле — событие. В значениях табуляция,
 * перевод строки и обратная косая экранируются ({@code \t}, {@code \n}, {@code \\}).
 */
public final class StaffLogLine {
    private StaffLogLine() {}

    /** События журнала. */
    public static final String MARK_ADD = "mark_add",
            MARK_REMOVE = "mark_remove",
            PATH_ADD = "path_add",
            PATH_REMOVE = "path_remove",
            REQUEST = "request",
            DEPLOY = "deploy";

    /** Строка без перевода строки в конце. {@code fields} — в порядке вставки. */
    public static String format(long epochMillis, String event, Map<String, String> fields) {
        StringBuilder sb = new StringBuilder(96);
        sb.append(Instant.ofEpochMilli(epochMillis)).append('\t').append(escape(event));
        if (fields != null) {
            for (var e : fields.entrySet()) {
                if (e.getKey() == null || e.getKey().isEmpty()) continue;
                sb.append('\t').append(key(e.getKey())).append('=').append(escape(e.getValue()));
            }
        }
        return sb.toString();
    }

    /** Разбор строки: {@code time}, {@code event} и поля; битая строка (меньше двух частей) — пустая карта. */
    public static Map<String, String> parse(String line) {
        Map<String, String> out = new LinkedHashMap<>();
        if (line == null) return out;
        String[] parts = line.split("\t", -1);
        if (parts.length < 2) return out;
        out.put("time", parts[0]);
        out.put("event", unescape(parts[1]));
        for (int i = 2; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) continue;
            out.put(parts[i].substring(0, eq), unescape(parts[i].substring(eq + 1)));
        }
        return out;
    }

    /** Ключ — только латиница, цифры и «_» (прочее выкидывается): ключ не ломает разбор. */
    static String key(String k) {
        StringBuilder sb = new StringBuilder(k.length());
        for (char c : k.toCharArray()) {
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_') sb.append(c);
        }
        return sb.toString();
    }

    static String escape(String v) {
        if (v == null) return "";
        StringBuilder sb = new StringBuilder(v.length());
        for (char c : v.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\t' -> sb.append("\\t");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    static String unescape(String v) {
        StringBuilder sb = new StringBuilder(v.length());
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                sb.append(
                        switch (n) {
                            case 't' -> '\t';
                            case 'n' -> '\n';
                            case 'r' -> '\r';
                            default -> n;
                        });
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
