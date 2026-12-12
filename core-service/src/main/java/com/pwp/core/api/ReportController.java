package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.moderation.TicketRules;
import com.pwp.core.db.ReportRepository;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Обращения игроков: жалобы и просьбы о помощи. Подают только игровые серверы ({@code AccessPolicy.SERVER_ONLY}),
 * разбирают — модераторы ({@code /api/v1/admin/*} проверяет общий {@code verifyAdmin}).
 *
 * <ul>
 *   <li>{@code POST /api/v1/reports} {kind?, server, reporterUuid, reporterName, targetUuid, targetName, reason,
 *       details} → {id, result: create|merge} или error с кодом отказа ({@code limit_*})
 *   <li>{@code POST /api/v1/reports/{id}/message} {uuid, name, text} — игрок дописывает в своё обращение
 *   <li>{@code GET  /api/v1/admin/reports?status=open|closed|all&after=&limit=&messages=1}
 *   <li>{@code POST /api/v1/admin/reports/{id}/close} {by, verdict?, reply?}
 *   <li>{@code POST /api/v1/admin/reports/resolve} {ids, by, verdict, reply} · {@code .../reply} {ids, by, text} ·
 *       {@code .../claim} {ids, by}
 *   <li>{@code GET  /api/v1/admin/reports/by-reporter/{uuid}} · {@code GET /api/v1/admin/reports/target/{uuid}}
 *   <li>{@code POST /api/v1/admin/inbox/claim} {uuids} — непрочитанные ответы игрокам онлайн
 * </ul>
 */
public class ReportController {
    private static final int IDS_MAX = 100;

    public ReportController(Javalin app) {
        app.post("/api/v1/reports", ctx -> {
            ReportRepository.Report r = CommunityController.parseReport(CommunityController.body(ctx.body()));
            ReportRepository.Filed filed = ReportRepository.file(r, System.currentTimeMillis());
            ctx.json(filed.decision().accepted()
                    ? ApiResponse.ok(Map.of("id", filed.id(), "result", filed.decision().code()))
                    : ApiResponse.error(filed.decision().code()));
        });

        app.post("/api/v1/reports/{id}/message", ctx -> {
            long id = id(ctx.pathParam("id"));
            JsonObject o = CommunityController.body(ctx.body());
            String text = TicketRules.clean(str(o, "text"), TicketRules.TEXT_MAX);
            if (text.isEmpty()) throw new BadRequestResponse("empty text");
            TicketRules.Decision d = ReportRepository.playerMessage(
                    id,
                    CommunityController.uuid(str(o, "uuid")),
                    CommunityController.name(str(o, "name")),
                    text,
                    System.currentTimeMillis());
            if (d == null) ctx.json(ApiResponse.error("closed"));
            else ctx.json(d.accepted() ? ApiResponse.ok("added") : ApiResponse.error(d.code()));
        });

        app.get("/api/v1/admin/reports", ctx -> {
            String st = ctx.queryParam("status");
            String status = st == null || st.isBlank() ? "open" : st.toLowerCase(Locale.ROOT);
            if (!Set.of("open", "closed", "all").contains(status)) throw new BadRequestResponse("bad status");
            long after = Params.longOr(ctx.queryParam("after"), 0);
            int limit = (int) Math.max(1, Math.min(200, Params.longOr(ctx.queryParam("limit"), 50)));
            List<ReportRepository.Report> rows =
                    ReportRepository.reports("all".equals(status) ? null : status, after, limit);
            ctx.json(ApiResponse.ok(view(rows, "1".equals(ctx.queryParam("messages")))));
        });

        app.get("/api/v1/admin/reports/by-reporter/{uuid}", ctx -> {
            String uuid = CommunityController.uuid(ctx.pathParam("uuid"));
            ctx.json(ApiResponse.ok(view(ReportRepository.byReporter(uuid, 10), true)));
        });

        app.get("/api/v1/admin/reports/target/{uuid}", ctx ->
                ctx.json(ApiResponse.ok(ReportRepository.targetCounts(CommunityController.uuid(ctx.pathParam("uuid"))))));

        app.post("/api/v1/admin/reports/{id}/close", ctx -> {
            long id = id(ctx.pathParam("id"));
            JsonObject o = CommunityController.body(ctx.body().isBlank() ? "{}" : ctx.body());
            int n = ReportRepository.resolve(
                    List.of(id), by(o), verdict(o, false),
                    TicketRules.clean(str(o, "reply"), TicketRules.TEXT_MAX), System.currentTimeMillis());
            ctx.json(n > 0 ? ApiResponse.ok("closed") : ApiResponse.error("report not found or already closed"));
        });

        app.post("/api/v1/admin/reports/resolve", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            int n = ReportRepository.resolve(
                    ids(o), by(o), verdict(o, true),
                    TicketRules.clean(str(o, "reply"), TicketRules.TEXT_MAX), System.currentTimeMillis());
            ctx.json(ApiResponse.ok(Map.of("count", n)));
        });

        app.post("/api/v1/admin/reports/reply", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String text = TicketRules.clean(str(o, "text"), TicketRules.TEXT_MAX);
            if (text.isEmpty()) throw new BadRequestResponse("empty text");
            ctx.json(ApiResponse.ok(Map.of("count", ReportRepository.reply(ids(o), by(o), text, System.currentTimeMillis()))));
        });

        app.post("/api/v1/admin/reports/claim", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String by = CommunityController.clip(str(o, "by"), 32);
            ctx.json(ApiResponse.ok(Map.of("count", ReportRepository.claim(ids(o), by, System.currentTimeMillis()))));
        });

        // «Передать старшему» (tickets.escalate): помощник отдаёт дело модератору — метка в claimed_by,
        // очередь старших на сайте и в F6 — по префиксу ReportRepository.ESCALATED
        app.post("/api/v1/admin/reports/escalate", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String by = CommunityController.clip(str(o, "by"), 24);
            ctx.json(ApiResponse.ok(Map.of(
                    "count",
                    ReportRepository.claim(ids(o), ReportRepository.ESCALATED + by, System.currentTimeMillis()))));
        });

        app.post("/api/v1/admin/inbox/claim", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            Set<String> uuids = new LinkedHashSet<>();
            if (o.has("uuids") && o.get("uuids").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("uuids")) {
                    if (uuids.size() >= 200) break;
                    uuids.add(CommunityController.uuid(e.getAsString()));
                }
            }
            try {
                ctx.json(ApiResponse.ok(ReportRepository.claimInbox(uuids, System.currentTimeMillis())));
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static List<Map<String, Object>> view(List<ReportRepository.Report> rows, boolean withMessages)
            throws SQLException {
        Map<Long, List<ReportRepository.Message>> messages = withMessages
                ? ReportRepository.messages(rows.stream().map(r -> r.id).toList())
                : Map.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ReportRepository.Report r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id);
            m.put("kind", r.kind);
            m.put("server", r.server);
            m.put("reporter", r.reporterName);
            m.put("reporterUuid", r.reporterUuid);
            m.put("target", r.targetName);
            m.put("targetUuid", r.targetUuid);
            m.put("reason", r.reason);
            m.put("details", r.details);
            m.put("status", r.status);
            m.put("handledBy", r.handledBy);
            m.put("claimedBy", r.claimedBy);
            m.put("verdict", r.verdict);
            m.put("hits", r.hits);
            m.put("createdAt", r.createdAt);
            m.put("updatedAt", r.updatedAt);
            m.put("closedAt", r.closedAt);
            if (withMessages) {
                List<Map<String, Object>> list = new ArrayList<>();
                for (ReportRepository.Message msg : messages.getOrDefault(r.id, List.of())) {
                    list.add(Map.of("author", msg.author(), "staff", msg.staff(), "text", msg.text(), "at", msg.at()));
                }
                m.put("messages", list);
            }
            out.add(m);
        }
        return out;
    }

    static List<Long> ids(JsonObject o) {
        Set<Long> ids = new LinkedHashSet<>();
        if (o.has("ids") && o.get("ids").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("ids")) {
                long id = e.isJsonPrimitive() ? Params.longOr(e.getAsString(), -1) : -1;
                if (id > 0) ids.add(id);
                if (ids.size() >= IDS_MAX) break;
            }
        }
        if (ids.isEmpty()) throw new BadRequestResponse("no ids");
        return new ArrayList<>(ids);
    }

    private static String by(JsonObject o) {
        String by = CommunityController.clip(str(o, "by"), 32);
        return by.isEmpty() ? "admin" : by;
    }

    /** Код вердикта; {@code required=false} — можно без него. */
    static String verdict(JsonObject o, boolean required) {
        String code = str(o, "verdict");
        if (code.isEmpty() && !required) return "";
        if (TicketRules.Verdict.parse(code) == null) throw new BadRequestResponse("bad verdict");
        return code;
    }

    private static long id(String s) {
        long id = Params.longOr(s, -1);
        if (id <= 0) throw new BadRequestResponse("bad id");
        return id;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

}
