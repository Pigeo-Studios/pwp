package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.moderation.TicketClaim;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.security.AccessLevel;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.ReportRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.staff.StaffAccess;
import io.javalin.http.Context;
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
 *   <li>{@code POST /api/v1/admin/reports/resolve} {ids, by, verdict, reply} · {@code .../reply} {ids, by, text}
 *   <li>{@code POST /api/v1/admin/reports/claim} {ids, by, level?, release?, force?} — взять / отпустить / перехватить;
 *       {@code .../escalate} {ids, by, level?, reason, force?} — передать на ступень выше. Правила — {@link TicketClaim};
 *       отказ — error с кодом {@code ticket_*}. У сессии сайта исполнитель и уровень — из сессии, {@code by}/{@code
 *       level} из тела берутся только у ключа (игровой сервер сам проверил право)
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
                    List.of(id), by(ctx, o), verdict(o, false),
                    TicketRules.clean(str(o, "reply"), TicketRules.TEXT_MAX), System.currentTimeMillis());
            ctx.json(n > 0 ? ApiResponse.ok("closed") : ApiResponse.error("report not found or already closed"));
        });

        app.post("/api/v1/admin/reports/resolve", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            int n = ReportRepository.resolve(
                    ids(o), by(ctx, o), verdict(o, true),
                    TicketRules.clean(str(o, "reply"), TicketRules.TEXT_MAX), System.currentTimeMillis());
            ctx.json(ApiResponse.ok(Map.of("count", n)));
        });

        app.post("/api/v1/admin/reports/reply", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String text = TicketRules.clean(str(o, "text"), TicketRules.TEXT_MAX);
            if (text.isEmpty()) throw new BadRequestResponse("empty text");
            ctx.json(ApiResponse.ok(Map.of("count", ReportRepository.reply(ids(o), by(ctx, o), text, System.currentTimeMillis()))));
        });

        // «Взять в работу» / «Отпустить» / «Перехватить» (tickets.reply): сайт и F6 — один путь, правила TicketClaim
        app.post("/api/v1/admin/reports/claim", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String actor = actor(ctx, o);
            // старый вызов по ключу без флага: пустой by — «отпустить» (право проверил игровой сервер)
            boolean legacyRelease = StaffAccess.byKey(ctx) && actor.isEmpty() && !o.has("release");
            boolean release = legacyRelease || bool(o, "release");
            claimed(ctx, o, release ? ReportRepository.ClaimOp.RELEASE : ReportRepository.ClaimOp.TAKE, actor, "",
                    legacyRelease || bool(o, "force"));
        });

        // «Передать выше» (tickets.escalate): на ступень выше исполнителя, с причиной — метка в claimed_by,
        // очередь старших на сайте и в F6 — по префиксу TicketClaim.ESCALATED
        app.post("/api/v1/admin/reports/escalate", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            claimed(ctx, o, ReportRepository.ClaimOp.ESCALATE, actor(ctx, o),
                    TicketRules.clean(str(o, "reason"), TicketClaim.REASON_MAX), bool(o, "force"));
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

    /**
     * Взять / отпустить / передать и ответ: что-то поменялось — {count, results}; всё отказано — error с кодом первого
     * отказа ({@code ticket_taken}, {@code ticket_higher}…). Строку журнала сайта ({@code StaffController.install})
     * дополняют номера обращений, что было и причина.
     */
    private static void claimed(Context ctx, JsonObject o, ReportRepository.ClaimOp op, String actor, String reason,
            boolean force) throws SQLException {
        List<Long> ids = ids(o);
        if (actor.isEmpty() && op != ReportRepository.ClaimOp.RELEASE) throw new BadRequestResponse("no actor");
        List<ReportRepository.ClaimOutcome> res =
                ReportRepository.claim(ids, op, actor, level(ctx, o), reason, force, System.currentTimeMillis());
        int count = 0;
        TicketClaim.Result denied = null;
        List<Map<String, Object>> results = new ArrayList<>();
        StringBuilder before = new StringBuilder();
        for (ReportRepository.ClaimOutcome r : res) {
            if (r.result().changes()) count++;
            else if (r.result() != TicketClaim.Result.ALREADY && denied == null) denied = r.result();
            if (!r.before().isEmpty() && r.result().changes()) before.append(' ').append(r.id()).append('←').append(r.before());
            results.add(Map.of("id", r.id(), "result", r.result().code(), "before", r.before()));
        }
        ctx.attribute(AUDIT_TARGET, CommunityController.clip("report:" + ids, 64));
        ctx.attribute(AUDIT_DETAILS, CommunityController.clip(
                op.name().toLowerCase(Locale.ROOT) + (force ? " force" : "") + before
                        + (reason.isEmpty() ? "" : " · " + reason)
                        + (count == 0 && denied != null ? " · " + denied.code() : ""),
                250));
        if (count == 0 && denied != null) {
            ctx.attribute(AUDIT_RESULT, "DENIED");
            ctx.json(ApiResponse.error(denied.code()));
            return;
        }
        ctx.json(ApiResponse.ok(Map.of("count", count, "results", results)));
    }

    /** Атрибуты запроса для строки журнала сайта ({@code StaffController.install}). */
    public static final String AUDIT_TARGET = "auditTarget";
    public static final String AUDIT_DETAILS = "auditDetails";
    public static final String AUDIT_RESULT = "auditResult";

    /** Кто действует: у сессии — её ник (тело не слушаем), у ключа — {@code by} (игровой сервер подписал сам). */
    private static String actor(Context ctx, JsonObject o) throws SQLException {
        String session = ctx.attribute("adminUuid");
        if (session != null) {
            Player p = PlayerRepository.findByUuid(session);
            return p == null || p.nickname == null ? "" : CommunityController.clip(p.nickname, 22);
        }
        return CommunityController.clip(str(o, "by"), 22);
    }

    /** Уровень исполнителя: сессии — из сессии; ключу — {@code level} из тела или null (не прислан). */
    private static AccessLevel level(Context ctx, JsonObject o) {
        if (!StaffAccess.byKey(ctx)) return StaffAccess.role(ctx);
        String l = str(o, "level");
        return l.isEmpty() ? null : AccessLevel.parse(l);
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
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
            m.put("claimedAt", r.claimedAt);
            m.put("escalatedTo", r.escalatedTo);
            m.put("escalateReason", r.escalateReason);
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

    /** Подпись ответа и закрытия: ник сессии сайта (раньше сайт слал «web»), у ключа — {@code by}. */
    private static String by(Context ctx, JsonObject o) throws SQLException {
        String by = ctx.attribute("adminUuid") != null ? actor(ctx, o) : CommunityController.clip(str(o, "by"), 32);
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
