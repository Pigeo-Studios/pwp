package com.pwp.core.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.feedback.FeedbackContact;
import com.pwp.api.feedback.FeedbackLimits;
import com.pwp.api.feedback.FeedbackStatus;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.progress.Funnel;
import com.pwp.api.progress.Retention;
import com.pwp.api.progress.WeeklyQuests;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.db.ProgressRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.progress.QuestService;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Этапы 6–7 беты: задания недели, «Баг или идея», воронка новичка, D1/D7.
 *
 * <ul>
 *   <li>{@code GET  /api/v1/quests/{uuid}} — задания недели, уровень, «Основатель» (сессия — только свой uuid)
 *   <li>{@code POST /api/v1/feedback} (только сервер) {kind, uuid, name, server, map, mode, pos, versions, text, log,
 *       contact?};
 *       лимит частоты {@link FeedbackLimits} — отказ {@code {success:false, error:"rate_limited", data:{seconds, daily}}}
 *   <li>{@code GET  /api/v1/admin/feedback?status=open|closed|all&after=&limit=&newest=1} — без лога
 *       ({@code hasLog}); {@code open} — незаконченные (новые, в работе, в планах)
 *   <li>{@code GET  /api/v1/admin/feedback/by-player/{uuid}} — свои сообщения игрока (спрашивает игровой сервер)
 *   <li>{@code POST /api/v1/admin/feedback/{id}/update} {by, status?, reply?} — статус и/или ответ, игроку уведомление
 *   <li>{@code POST /api/v1/feedback/{id}/message} (только сервер) {uuid, name, text} — игрок дописывает; все списки
 *       отдают переписку в {@code messages}
 *   <li>{@code GET  /api/v1/admin/feedback/{id}} — с хвостом лога; {@code POST /api/v1/admin/feedback/{id}/close}
 *   <li>{@code POST /api/v1/metrics/events} (только сервер) {server, events: [{uuid, step, at}]}
 *   <li>{@code GET  /api/v1/admin/metrics/funnel?days=7} — уникальные игроки по шагам за период
 *   <li>{@code GET  /api/v1/admin/metrics/retention?days=30} — D1/D7 по когорте первых заходов за период
 * </ul>
 */
public class ProgressController {
    static final Pattern UUID = Pattern.compile("[0-9a-fA-F-]{32,36}");
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    static final int MAX_FEEDBACK_BODY = 64 * 1024;
    static final int MAX_LOG = 40_000;
    /** Текст сообщения: с запасом к лимиту игрока (сервер мода сам проверяет {@link FeedbackLimits#MAX_TEXT}). */
    static final int MAX_TEXT = FeedbackLimits.MAX_TEXT + 100;
    static final String FEEDBACK_RATE_LIMITED = "rate_limited";
    private static final Object FEEDBACK_LOCK = new Object();
    static final int MAX_EVENTS = 500;
    private static final int MY_LIMIT = 15;
    static final long DAY_MS = 86_400_000L;
    private static final DateTimeFormatter ENDED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public ProgressController(Javalin app) {
        app.get("/api/v1/quests/{uuid}", ctx -> {
            String uuid = uuid(ctx.pathParam("uuid"));
            ownOnly(ctx, uuid);
            ctx.json(ApiResponse.ok(QuestService.current(uuid, System.currentTimeMillis())));
        });

        app.post("/api/v1/feedback", ctx -> {
            ProgressRepository.Feedback f = parseFeedback(body(ctx.body(), MAX_FEEDBACK_BODY));
            // лимит частоты — по БД: переживает перезапуск и смену сервера (каждый матч — новый процесс)
            synchronized (FEEDBACK_LOCK) {
                long now = System.currentTimeMillis();
                FeedbackLimits.Wait w = FeedbackLimits.check(
                        ProgressRepository.feedbackTimes(f.uuid, now - FeedbackLimits.DAY_MS), now);
                if (!w.allowed()) {
                    ctx.json(rateLimited(w));
                    return;
                }
                f.createdAt = now;
                f.id = ProgressRepository.addFeedback(f);
            }
            ctx.json(ApiResponse.ok(Map.of("id", f.id)));
        });

        app.post("/api/v1/feedback/{id}/message", ctx -> {
            long id = parseLong(ctx.pathParam("id"), -1);
            if (id <= 0) throw new BadRequestResponse("bad id");
            JsonObject o = body(ctx.body(), MAX_FEEDBACK_BODY);
            String text = TicketRules.clean(str(o, "text"), TicketRules.TEXT_MAX);
            if (text.isEmpty()) throw new BadRequestResponse("empty text");
            switch (ProgressRepository.playerMessage(
                    id, uuid(str(o, "uuid")), name(str(o, "name")), text, System.currentTimeMillis())) {
                case OK -> ctx.json(ApiResponse.ok("added"));
                case LIMIT -> ctx.json(ApiResponse.error(TicketRules.Decision.LIMIT_MESSAGES.code()));
                default -> ctx.json(ApiResponse.error("closed"));
            }
        });

        app.get("/api/v1/admin/feedback", ctx -> {
            String st = ctx.queryParam("status");
            String status = st == null || st.isBlank() ? "open" : st.toLowerCase(Locale.ROOT);
            if (!Set.of("open", "closed", "all").contains(status)) throw new BadRequestResponse("bad status");
            long after = parseLong(ctx.queryParam("after"), 0);
            int limit = (int) Math.max(1, Math.min(200, parseLong(ctx.queryParam("limit"), 50)));
            ctx.json(ApiResponse.ok(list(ProgressRepository.feedback(
                    "all".equals(status) ? null : status, after, limit, "1".equals(ctx.queryParam("newest"))))));
        });

        app.get("/api/v1/admin/feedback/by-player/{uuid}", ctx ->
                ctx.json(ApiResponse.ok(list(ProgressRepository.feedbackBy(uuid(ctx.pathParam("uuid")), MY_LIMIT)))));

        app.post("/api/v1/admin/feedback/{id}/update", ctx -> {
            long id = parseLong(ctx.pathParam("id"), -1);
            if (id <= 0) throw new BadRequestResponse("bad id");
            Answer a = parseAnswer(body(ctx.body(), MAX_FEEDBACK_BODY));
            switch (ProgressRepository.updateFeedback(id, a.by(), a.status(), a.reply(), System.currentTimeMillis())) {
                case OK -> ctx.json(ApiResponse.ok("updated"));
                case NOT_FOUND -> ctx.json(ApiResponse.error("not found"));
                default -> ctx.json(ApiResponse.error("nothing to change"));
            }
        });

        app.get("/api/v1/admin/feedback/{id}", ctx -> {
            long id = parseLong(ctx.pathParam("id"), -1);
            if (id <= 0) throw new BadRequestResponse("bad id");
            ProgressRepository.Feedback f = ProgressRepository.feedbackById(id);
            if (f == null) {
                ctx.json(ApiResponse.error("not found"));
                return;
            }
            Map<String, Object> m = view(f);
            m.put("log", f.log);
            m.put("messages", messages(ProgressRepository.feedbackMessages(List.of(f.id)).get(f.id)));
            ctx.json(ApiResponse.ok(m));
        });

        app.post("/api/v1/admin/feedback/{id}/close", ctx -> {
            long id = parseLong(ctx.pathParam("id"), -1);
            if (id <= 0) throw new BadRequestResponse("bad id");
            boolean ok = ProgressRepository.closeFeedback(id, System.currentTimeMillis());
            ctx.json(ok ? ApiResponse.ok("closed") : ApiResponse.error("not found or already closed"));
        });

        app.post("/api/v1/metrics/events", ctx -> {
            List<ProgressRepository.FunnelEvent> events =
                    parseEvents(body(ctx.body(), 128 * 1024), System.currentTimeMillis());
            ctx.json(ApiResponse.ok(Map.of("saved", ProgressRepository.addFunnelEvents(events))));
        });

        app.get("/api/v1/admin/metrics/funnel", ctx -> {
            int days = days(ctx.queryParam("days"), 7);
            long to = System.currentTimeMillis();
            long from = to - days * DAY_MS;
            ctx.json(ApiResponse.ok(funnel(ProgressRepository.funnelSteps(from, to), days)));
        });

        app.get("/api/v1/admin/metrics/retention", ctx -> {
            int days = days(ctx.queryParam("days"), 30);
            long now = System.currentTimeMillis();
            LocalDate today = day(now);
            LocalDate from = today.minusDays(days);
            long fromSec = from.atStartOfDay(WeeklyQuests.ZONE).toEpochSecond();
            Map<String, LocalDate> first = new HashMap<>();
            for (Map.Entry<String, Long> e : ProgressRepository.firstJoins(fromSec).entrySet()) {
                first.put(e.getKey(), day(e.getValue() * 1000L));
            }
            Map<String, Set<LocalDate>> play = new HashMap<>();
            for (ProgressRepository.PlayedMatch pm : ProgressRepository.playedMatches(fromSec)) {
                LocalDate d = playDay(pm.savedAt(), pm.endedAt());
                if (d != null) play.computeIfAbsent(pm.uuid(), k -> new HashSet<>()).add(d);
            }
            ctx.json(ApiResponse.ok(retention(first, play, from, today, days)));
        });
    }

    // ===================================================== разбор и расчёт (тест — ProgressControllerTest)

    /** Сессия игрока читает только свои задания; ключ сервера/бота — любые. */
    static void ownOnly(Context ctx, String uuid) {
        if (!"session".equals(ctx.attribute(AuthMiddleware.AUTH_KIND))) return;
        String own = ctx.attribute(AuthMiddleware.SESSION_UUID);
        if (!norm(uuid).equals(norm(own))) throw new ForbiddenResponse("foreign uuid");
    }

    /**
     * Отказ по частоте — 200 с {@code success:false}: серверу мода нужны {@code data.seconds}/{@code data.daily}
     * для текста игроку (не-200 CoreApi отдаёт как null — «core недоступен»).
     */
    static ApiResponse rateLimited(FeedbackLimits.Wait w) {
        ApiResponse r = ApiResponse.error(FEEDBACK_RATE_LIMITED);
        r.data = Map.of("seconds", w.seconds(), "daily", w.daily());
        return r;
    }

    static ProgressRepository.Feedback parseFeedback(JsonObject o) {
        ProgressRepository.Feedback f = new ProgressRepository.Feedback();
        f.kind = str(o, "kind").trim().toLowerCase(Locale.ROOT);
        if (!f.kind.equals("bug") && !f.kind.equals("idea")) throw new BadRequestResponse("bad kind");
        f.uuid = uuid(str(o, "uuid"));
        f.name = name(str(o, "name"));
        f.server = clip(str(o, "server"), 64);
        f.map = clip(str(o, "map"), 64);
        f.mode = clip(str(o, "mode"), 32);
        f.pos = clip(str(o, "pos"), 64);
        f.versions = clip(str(o, "versions"), 255);
        f.text = clip(str(o, "text"), MAX_TEXT);
        if (f.text.length() < 3) throw new BadRequestResponse("text too short");
        String log = str(o, "log");
        f.log = log.length() > MAX_LOG ? log.substring(log.length() - MAX_LOG) : log;
        // обязательность связи для бага проверяет сервер мода; здесь — только формат (старый сервер шлёт без неё)
        String contact = str(o, "contact");
        if (!contact.isEmpty() && !FeedbackContact.valid(contact)) throw new BadRequestResponse("bad contact");
        f.contact = contact;
        return f;
    }

    private static List<Map<String, Object>> list(List<ProgressRepository.Feedback> rows)
            throws java.sql.SQLException {
        Map<Long, List<ProgressRepository.Message>> talk =
                ProgressRepository.feedbackMessages(rows.stream().map(f -> f.id).toList());
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProgressRepository.Feedback f : rows) {
            Map<String, Object> m = view(f);
            m.put("hasLog", f.log == null);
            m.put("messages", messages(talk.get(f.id)));
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> messages(List<ProgressRepository.Message> talk) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (talk == null) return out;
        for (ProgressRepository.Message m : talk) {
            out.add(Map.of("author", m.author(), "staff", m.staff(), "text", m.text(), "status", m.status(),
                    "at", m.at()));
        }
        return out;
    }

    /** Действие админа: кто, новый статус (null — не менять) и ответ игроку ("" — без ответа). */
    record Answer(String by, FeedbackStatus status, String reply) {}

    static Answer parseAnswer(JsonObject o) {
        String code = str(o, "status");
        FeedbackStatus status = null;
        if (!code.isEmpty()) {
            status = FeedbackStatus.parse(code);
            if (status == null || !status.settable()) throw new BadRequestResponse("bad status");
        }
        String reply = TicketRules.clean(str(o, "reply"), TicketRules.TEXT_MAX);
        if (status == null && reply.isEmpty()) throw new BadRequestResponse("nothing to change");
        String by = clip(str(o, "by"), 32);
        return new Answer(by.isEmpty() ? "admin" : by, status, reply);
    }

    static List<ProgressRepository.FunnelEvent> parseEvents(JsonObject o, long now) {
        String server = clip(str(o, "server"), 64);
        JsonElement arr = o.get("events");
        if (arr == null || !arr.isJsonArray()) throw new BadRequestResponse("events must be an array");
        JsonArray a = arr.getAsJsonArray();
        if (a.size() > MAX_EVENTS) throw new BadRequestResponse("too many events");
        List<ProgressRepository.FunnelEvent> out = new ArrayList<>(a.size());
        for (JsonElement e : a) {
            if (!e.isJsonObject()) throw new BadRequestResponse("bad event");
            JsonObject ev = e.getAsJsonObject();
            Funnel.Step step = Funnel.Step.byId(str(ev, "step"));
            if (step == null) throw new BadRequestResponse("bad step");
            long at = parseLong(str(ev, "at"), now);
            // батч копится на сервере секунды; часы серверов не уводят событие в будущее или в далёкое прошлое
            at = Math.max(now - DAY_MS, Math.min(now, at));
            out.add(new ProgressRepository.FunnelEvent(uuid(str(ev, "uuid")), step.id(), server, at));
        }
        return out;
    }

    static Map<String, Object> funnel(Map<String, Set<String>> stepsByPlayer, int days) {
        List<Set<Funnel.Step>> players = new ArrayList<>();
        for (Set<String> ids : stepsByPlayer.values()) {
            Set<Funnel.Step> s = EnumSet.noneOf(Funnel.Step.class);
            for (String id : ids) {
                Funnel.Step st = Funnel.Step.byId(id);
                if (st != null) s.add(st);
            }
            players.add(s);
        }
        Map<Funnel.Step, Funnel.Row> rows = Funnel.count(players);
        List<Map<String, Object>> steps = new ArrayList<>();
        for (Funnel.Step s : Funnel.Step.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("step", s.id());
            m.put("reached", rows.get(s).reached());
            m.put("funnel", rows.get(s).funnel());
            steps.add(m);
        }
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("days", days);
        o.put("players", players.size());
        o.put("steps", steps);
        return o;
    }

    static Map<String, Object> retention(
            Map<String, LocalDate> first, Map<String, Set<LocalDate>> play, LocalDate from, LocalDate today, int days) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("days", days);
        o.put("from", from.toString());
        o.put("to", today.toString());
        o.put("newPlayers", first.size());
        for (int n : new int[] {1, 7}) {
            Retention.Result r = Retention.compute(n, first, play, from, today, today);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("cohort", r.cohort());
            m.put("returned", r.returned());
            m.put("rate", Math.round(r.rate() * 1000) / 1000.0);
            o.put("d" + n, m);
        }
        return o;
    }

    /** День матча по Москве: время записи в core, у старых матчей — строка {@code ended_at} (время сервера = МСК). */
    static LocalDate playDay(long savedAt, String endedAt) {
        if (savedAt > 0) return day(savedAt);
        if (endedAt == null || endedAt.isBlank()) return null;
        try {
            return LocalDateTime.parse(endedAt.trim(), ENDED_AT).toLocalDate();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static LocalDate day(long epochMs) {
        return Instant.ofEpochMilli(epochMs).atZone(WeeklyQuests.ZONE).toLocalDate();
    }

    static int days(String q, int def) {
        return (int) Math.max(1, Math.min(365, parseLong(q, def)));
    }

    static Map<String, Object> view(ProgressRepository.Feedback f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.id);
        m.put("kind", f.kind);
        m.put("name", f.name);
        m.put("uuid", f.uuid);
        m.put("server", f.server);
        m.put("map", f.map);
        m.put("mode", f.mode);
        m.put("pos", f.pos);
        m.put("versions", f.versions);
        m.put("text", f.text);
        m.put("status", f.status);
        m.put("createdAt", f.createdAt);
        m.put("closedAt", f.closedAt);
        m.put("contact", f.contact);
        m.put("updatedAt", f.updatedAt);
        return m;
    }

    private static JsonObject body(String raw, int max) {
        if (raw == null || raw.length() > max) throw new BadRequestResponse("body too large");
        JsonElement e;
        try {
            e = JsonParser.parseString(raw);
        } catch (RuntimeException ex) {
            throw new BadRequestResponse("bad json");
        }
        if (!e.isJsonObject()) throw new BadRequestResponse("body must be an object");
        return e.getAsJsonObject();
    }

    static String uuid(String s) {
        if (s == null || !UUID.matcher(s).matches()) throw new BadRequestResponse("bad uuid");
        return s;
    }

    static String name(String s) {
        if (s == null || !NAME.matcher(s).matches()) throw new BadRequestResponse("bad name");
        return s;
    }

    private static String norm(String uuid) {
        return uuid == null ? "" : uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    /** Без управляющих символов (кроме переноса строки в тексте игрока), обрезано до {@code max}. */
    static String clip(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static long parseLong(String s, long def) {
        if (s == null || s.isBlank()) return def;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
