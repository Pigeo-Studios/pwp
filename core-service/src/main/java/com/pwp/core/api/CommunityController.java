package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.moderation.TicketRules;
import com.pwp.core.auth.LinkCodes;
import com.pwp.core.backup.BackupService;
import com.pwp.core.db.CommunityRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.PunishmentRepository;
import com.pwp.core.db.ReportRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Публичный сервер, серверная сторона (этап 10 ROADMAP). Писать могут только игровые серверы и боты по
 * API-ключу ({@code AccessPolicy.SERVER_ONLY}); {@code /api/v1/admin/*} проверяет общий {@code verifyAdmin}.
 *
 * <ul>
 *   <li>жалобы и просьбы о помощи — {@link ReportController}
 *   <li>{@code POST /api/v1/punishments} {uuid, type, reason, adminUuid, minutes} — кик/варн/мут/тимкилл
 *   <li>{@code GET  /api/v1/admin/player/{uuid}/punishments}
 *   <li>{@code POST /api/v1/discord/code} {uuid} → {code, ttlSeconds}; {@code POST /api/v1/discord/link} {code, discordId}
 *   <li>{@code GET  /api/v1/discord/by-discord/{id}}, {@code GET /api/v1/discord/by-uuid/{uuid}}
 *   <li>{@code GET  /api/v1/admin/backup}, {@code POST /api/v1/admin/backup/run}
 * </ul>
 */
public class CommunityController {
    static final Pattern UUID = Pattern.compile("[0-9a-fA-F-]{32,36}");
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    static final Pattern DISCORD_ID = Pattern.compile("\\d{5,25}");
    static final Set<String> TYPES = Set.of("KICK", "WARN", "MUTE", "TEAMKILL", "AFK");
    private static final int MAX_BODY = 8 * 1024;

    static final LinkCodes CODES = new LinkCodes(new SecureRandom());

    /** Попыток {@code /discord/link} с одного discordId в минуту. */
    static final int LINK_PER_MINUTE = 5;

    public CommunityController(Javalin app) {
        app.post("/api/v1/punishments", ctx -> {
            JsonObject o = body(ctx.body());
            String uuid = uuid(str(o, "uuid"));
            String type = str(o, "type").toUpperCase(Locale.ROOT);
            if (!TYPES.contains(type)) throw new BadRequestResponse("bad type: " + type);
            String admin = str(o, "adminUuid");
            Integer minutes = o.has("minutes") && o.get("minutes").isJsonPrimitive() ? o.get("minutes").getAsInt() : null;
            PlayerRepository.ensurePlayerExists(uuid);
            // предупреждение живёт WARN_DAYS (потом в лестницу не идёт), мут — свой срок
            long now = System.currentTimeMillis();
            java.sql.Timestamp expires = type.equals("WARN")
                    ? new java.sql.Timestamp(now + com.pwp.api.moderation.PunishTemplates.WARN_DAYS * 86_400_000L)
                    : minutes != null && minutes > 0 ? new java.sql.Timestamp(now + minutes * 60_000L) : null;
            long id = PunishmentRepository.addRecord(uuid, type, clip(str(o, "reason"), 500),
                    admin.isEmpty() ? null : uuid(admin), minutes, expires,
                    com.pwp.core.staff.StaffController.category(str(o, "category")));
            ctx.json(ApiResponse.ok(Map.of("case", id)));
        });

        app.get("/api/v1/admin/player/{uuid}/punishments", ctx -> {
            String uuid = uuid(ctx.pathParam("uuid"));
            ctx.json(ApiResponse.ok(CommunityRepository.punishments(uuid, 50)));
        });

        app.post("/api/v1/discord/code", ctx -> {
            String uuid = uuid(str(body(ctx.body()), "uuid"));
            String code = CODES.issue(uuid, System.currentTimeMillis());
            ctx.json(ApiResponse.ok(Map.of("code", code, "ttlSeconds", LinkCodes.TTL_MS / 1000)));
        });

        app.post("/api/v1/discord/link", ctx -> {
            JsonObject o = body(ctx.body());
            String discordId = str(o, "discordId");
            if (!DISCORD_ID.matcher(discordId).matches()) throw new BadRequestResponse("bad discordId");
            // бот ходит с ключом — лимит по IP его не держит: перебор 6 цифр ограничен по discordId (5 в минуту,
            // после трёх неверных подряд — заперт на срок кода)
            long now = System.currentTimeMillis();
            if (!com.pwp.core.auth.AuthMiddleware.checkIpRateLimit("discord-link:" + discordId, LINK_PER_MINUTE)
                    || CODES.locked(discordId, now)) {
                ctx.status(429).json(ApiResponse.error("too many attempts"));
                return;
            }
            String uuid = CODES.redeem(str(o, "code"), discordId, now);
            if (uuid == null) {
                ctx.json(ApiResponse.error("code invalid or expired"));
                return;
            }
            CommunityRepository.linkDiscord(uuid, discordId, System.currentTimeMillis());
            ctx.json(ApiResponse.ok(CommunityRepository.findLink("uuid", uuid)));
        });

        app.get("/api/v1/discord/by-discord/{id}", ctx -> {
            String id = ctx.pathParam("id");
            if (!DISCORD_ID.matcher(id).matches()) throw new BadRequestResponse("bad id");
            Map<String, Object> m = CommunityRepository.findLink("discord_id", id);
            ctx.json(m == null ? ApiResponse.error("not linked") : ApiResponse.ok(m));
        });

        app.get("/api/v1/discord/by-uuid/{uuid}", ctx -> {
            Map<String, Object> m = CommunityRepository.findLink("uuid", uuid(ctx.pathParam("uuid")));
            ctx.json(m == null ? ApiResponse.error("not linked") : ApiResponse.ok(m));
        });

        app.get("/api/v1/admin/backup", ctx -> ctx.json(ApiResponse.ok(BackupService.status())));

        app.post("/api/v1/admin/backup/run", ctx -> {
            // в фоне: дамп большой БД — минуты, HTTP-запрос не держим
            Thread t = new Thread(BackupService::runNow, "PWP-Backup-Manual");
            t.setDaemon(true);
            t.start();
            ctx.json(ApiResponse.ok("backup started"));
        });
    }

    static ReportRepository.Report parseReport(JsonObject o) {
        ReportRepository.Report r = new ReportRepository.Report();
        r.server = clip(str(o, "server"), 64);
        r.reporterUuid = uuid(str(o, "reporterUuid"));
        r.reporterName = name(str(o, "reporterName"));
        r.details = clip(str(o, "details"), 300);
        if (TicketRules.HELP.equals(str(o, "kind"))) {
            // просьба о помощи — не на кого-то: цели нет, причина одна
            r.kind = TicketRules.HELP;
            r.reason = TicketRules.HELP_REASON;
            if (r.details.isEmpty()) throw new BadRequestResponse("empty help");
            return r;
        }
        r.targetUuid = uuid(str(o, "targetUuid"));
        r.targetName = name(str(o, "targetName"));
        r.reason = str(o, "reason").trim().toLowerCase(Locale.ROOT);
        if (!Pattern.matches("[a-z_]{1,24}", r.reason)) throw new BadRequestResponse("bad reason");
        if (r.reporterUuid.equalsIgnoreCase(r.targetUuid)) throw new BadRequestResponse("self report");
        return r;
    }

    static JsonObject body(String raw) {
        if (raw == null || raw.length() > MAX_BODY) throw new BadRequestResponse("body too large");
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

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    static String clip(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}]", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }


    /** Ник для публичных страниц: существующий игрок или null. */
    static Player byNickname(String nick) throws java.sql.SQLException {
        return NAME.matcher(nick).matches() ? PlayerRepository.findByNickname(nick) : null;
    }
}
