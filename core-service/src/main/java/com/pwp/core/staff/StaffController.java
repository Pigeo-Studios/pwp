package com.pwp.core.staff;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.moderation.PunishTemplates;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import com.pwp.core.db.CommunityRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.PunishmentRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Персонал в core (docs/STAFF_PLAN.md): таблица прав и её переопределения, шаблоны наказаний, журнал игры и сайта,
 * заметки о игроке, предупреждение со сроком, подсказка ступени по истории, сводка смены.
 *
 * <ul>
 *   <li>{@code GET  /api/v1/staff/permissions} — переопределения для игровых серверов (только ключ);
 *   <li>{@code POST /api/v1/staff/audit} — запись журнала с игрового сервера (только ключ);
 *   <li>{@code GET/POST /api/v1/admin/staff/permissions}, {@code GET …/staff/templates}, {@code …/staff/summary},
 *       {@code …/staff/audit};
 *   <li>{@code GET/POST /api/v1/admin/player/{uuid}/notes}, {@code GET …/player/{uuid}/suggest?template=};
 *   <li>{@code POST /api/v1/admin/warn} {uuid, reason, category}.
 * </ul>
 * Право маршрутов — {@link StaffRoutes}; действия сессий журнал пишет сам (фильтр {@link #install}).
 */
public final class StaffController {
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F-]{32,36}");
    private static final long DAY = 24L * 3600_000L;

    public StaffController(Javalin app) {
        StaffRepository.reloadPermissions();

        app.get("/api/v1/staff/permissions", ctx -> {
            Map<String, String> o = new LinkedHashMap<>();
            StaffRepository.reloadPermissions().overrides().forEach((k, v) -> o.put(k, v.name()));
            ctx.json(ApiResponse.ok(Map.of("overrides", o)));
        });

        app.post("/api/v1/staff/audit", ctx -> {
            JsonObject b = body(ctx);
            StaffRepository.audit(new StaffRepository.AuditEntry(
                    b.has("at") ? b.get("at").getAsLong() : System.currentTimeMillis(),
                    str(b, "actor"),
                    str(b, "actorName"),
                    "game",
                    str(b, "server"),
                    str(b, "action"),
                    str(b, "target"),
                    str(b, "details"),
                    str(b, "result")));
            ctx.json(ApiResponse.ok("recorded"));
        });

        app.get("/api/v1/admin/staff/permissions", ctx -> {
            StaffPermTable t = StaffPermTable.current();
            AccessLevel me = StaffAccess.role(ctx);
            List<Map<String, Object>> rows = new ArrayList<>();
            for (StaffPerm p : StaffPerm.values()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.id);
                m.put("group", p.group.name());
                m.put("defaultRole", p.defaultRole.name());
                m.put("role", t.minRole(p).name());
                m.put("locked", p.locked);
                m.put("overridden", t.isOverridden(p));
                m.put("mine", t.allows(me, p));
                rows.add(m);
            }
            ctx.json(ApiResponse.ok(Map.of("role", me.name(), "perms", rows)));
        });

        app.post("/api/v1/admin/staff/permissions", ctx -> {
            JsonObject b = body(ctx);
            StaffPerm p = StaffPerm.byId(str(b, "perm"));
            if (p == null) throw new BadRequestResponse("unknown perm");
            String r = str(b, "role");
            AccessLevel role = r.isEmpty() ? null : AccessLevel.parse(r);
            if (!StaffRepository.setPermission(p, role, actor(ctx))) {
                ctx.status(400).json(ApiResponse.error("role not allowed for " + p.id));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of("perm", p.id, "role", StaffPermTable.current().minRole(p).name())));
        });

        app.get("/api/v1/admin/staff/templates", ctx -> ctx.json(ApiResponse.ok(templates())));

        app.get("/api/v1/admin/staff/summary", ctx -> {
            // сессия — сам вошедший; ключ API (сервер PWP) — исполнитель из запроса (uuid игрока)
            String q = ctx.queryParam("actor");
            String who = adminUuid(ctx) == null && q != null && UUID.matcher(q).matches() ? q : actor(ctx);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", StaffAccess.role(ctx).name());
            m.put("last24h", StaffRepository.summary(who, System.currentTimeMillis() - DAY));
            ctx.json(ApiResponse.ok(m));
        });

        app.get("/api/v1/admin/staff/audit", ctx -> ctx.json(ApiResponse.ok(StaffRepository.auditList(
                ctx.queryParam("actor"),
                ctx.queryParam("target"),
                ctx.queryParam("action"),
                com.pwp.core.api.Params.intParam(ctx, "limit", 100, 1, 500)))));

        app.get("/api/v1/admin/player/{uuid}/notes", ctx ->
                ctx.json(ApiResponse.ok(StaffRepository.notes(uuid(ctx.pathParam("uuid")), 100))));

        app.post("/api/v1/admin/player/{uuid}/notes", ctx -> {
            String uuid = uuid(ctx.pathParam("uuid"));
            JsonObject b = body(ctx);
            String text = str(b, "text");
            if (text.isEmpty() || text.length() > 500) throw new BadRequestResponse("text: 1..500");
            if (PlayerRepository.findByUuid(uuid) == null) {
                ctx.status(404).json(ApiResponse.error("player not found"));
                return;
            }
            long id = StaffRepository.addNote(uuid, actor(ctx, str(b, "by")), actorName(ctx, str(b, "by")), text);
            ctx.json(ApiResponse.ok(Map.of("id", id)));
        });

        app.get("/api/v1/admin/player/{uuid}/suggest", ctx -> {
            String uuid = uuid(ctx.pathParam("uuid"));
            PunishTemplates.Template t = PunishTemplates.byId(ctx.queryParam("template"));
            if (t == null) throw new BadRequestResponse("unknown template");
            long now = System.currentTimeMillis();
            int prior = PunishTemplates.priorCount(t.id(), history(uuid), now);
            PunishTemplates.Step s = PunishTemplates.next(t, prior);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("template", t.id());
            m.put("prior", prior);
            m.put("kind", s.kind().name());
            m.put("minutes", s.minutes());
            m.put("perm", s.perm().id);
            m.put("allowed", StaffAccess.has(ctx, s.perm()));
            ctx.json(ApiResponse.ok(m));
        });

        app.post("/api/v1/admin/warn", ctx -> {
            JsonObject b = body(ctx);
            String uuid = uuid(str(b, "uuid"));
            String reason = str(b, "reason");
            if (reason.isEmpty()) throw new BadRequestResponse("reason required");
            Player target = PlayerRepository.findByUuid(uuid);
            if (target == null) {
                ctx.status(404).json(ApiResponse.error("player not found"));
                return;
            }
            StaffAccess.requireOutranks(ctx, target.role);
            long id = PunishmentRepository.addRecord(
                    uuid,
                    "WARN",
                    StaffRepository.clip(reason, 500),
                    adminUuid(ctx),
                    null,
                    new Timestamp(System.currentTimeMillis() + PunishTemplates.WARN_DAYS * DAY),
                    category(str(b, "category")));
            ctx.json(ApiResponse.ok(Map.of("case", id)));
        });
    }

    /**
     * Журнал действий сессий персонала на сайте: каждый изменяющий запрос {@code /api/v1/admin/*} — строка
     * {@code staff_audit} (источник {@code web}). Запросы по ключу (игровой сервер, бот) пишет их источник сам.
     */
    public static void install(Javalin app) {
        app.after("/api/v1/admin/*", ctx -> {
            String method = ctx.method().name();
            if (method.equals("GET") || method.equals("OPTIONS") || method.equals("HEAD")) return;
            String uuid = ctx.attribute("adminUuid");
            if (uuid == null) return;
            String path = ctx.path().replaceFirst("^/api/v1/admin/", "");
            int status = ctx.statusCode();
            // хэндлер может уточнить строку: цель, подробности, итог (отказ по правилу при ответе 200 — DENIED)
            String target = ctx.attribute("auditTarget");
            String details = ctx.attribute("auditDetails");
            String result = ctx.attribute("auditResult");
            StaffRepository.audit(new StaffRepository.AuditEntry(
                    System.currentTimeMillis(),
                    uuid,
                    nameOf(uuid),
                    "web",
                    "",
                    "web." + method.toLowerCase() + " " + StaffRepository.clip(path, 80),
                    target != null ? target : targetOf(ctx),
                    details != null ? details : "",
                    result != null ? result : status < 300 ? "OK" : status == 403 ? "DENIED" : "FAILED"));
        });
    }

    static List<Map<String, Object>> templates() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PunishTemplates.Template t : PunishTemplates.ALL) {
            List<Map<String, Object>> steps = new ArrayList<>();
            for (PunishTemplates.Step s : t.ladder()) {
                steps.add(Map.of("kind", s.kind().name(), "minutes", s.minutes(), "perm", s.perm().id));
            }
            out.add(Map.of("id", t.id(), "steps", steps));
        }
        return out;
    }

    static List<PunishTemplates.Past> history(String uuid) throws java.sql.SQLException {
        List<PunishTemplates.Past> out = new ArrayList<>();
        for (Map<String, Object> m : CommunityRepository.punishments(uuid, 200)) {
            out.add(new PunishTemplates.Past(
                    (String) m.get("category"),
                    (String) m.get("type"),
                    ((Number) m.get("createdAt")).longValue(),
                    ((Number) m.get("expiresAt")).longValue()));
        }
        return out;
    }

    /** Категория — id шаблона или пусто. */
    public static String category(String raw) {
        PunishTemplates.Template t = PunishTemplates.byId(raw);
        return t == null ? null : t.id();
    }

    private static String targetOf(Context ctx) {
        String p = ctx.path();
        java.util.regex.Matcher m = UUID.matcher(p);
        if (m.find()) return m.group();
        try {
            JsonElement e = JsonParser.parseString(ctx.body());
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                for (String k : new String[] {"uuid", "target", "player", "targetUuid"}) {
                    if (o.has(k) && o.get(k).isJsonPrimitive()) return StaffRepository.clip(o.get(k).getAsString(), 64);
                }
            }
        } catch (RuntimeException e) {
            return "";
        }
        return "";
    }

    private static String nameOf(String uuid) {
        try {
            Player p = PlayerRepository.findByUuid(uuid);
            return p == null ? "" : p.nickname;
        } catch (java.sql.SQLException e) {
            return "";
        }
    }

    private static String adminUuid(Context ctx) {
        return ctx.attribute("adminUuid");
    }

    /** Кто действует: uuid сессии или подпись ключа ({@code key:<by>}). */
    static String actor(Context ctx) {
        return actor(ctx, null);
    }

    static String actor(Context ctx, String by) {
        String uuid = adminUuid(ctx);
        if (uuid != null) return uuid;
        return by == null || by.isBlank() ? "api-key" : "key:" + StaffRepository.clip(by, 32);
    }

    public static String actorName(Context ctx, String by) {
        String uuid = adminUuid(ctx);
        if (uuid != null) return nameOf(uuid);
        return by == null ? "" : StaffRepository.clip(by, 32);
    }

    private static JsonObject body(Context ctx) {
        try {
            JsonElement e = JsonParser.parseString(ctx.body());
            if (!e.isJsonObject()) throw new BadRequestResponse("json object expected");
            return e.getAsJsonObject();
        } catch (RuntimeException e) {
            if (e instanceof BadRequestResponse b) throw b;
            throw new BadRequestResponse("bad json");
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }

    private static String uuid(String s) {
        if (s == null || !UUID.matcher(s.trim()).matches()) throw new BadRequestResponse("bad uuid");
        return s.trim();
    }
}
