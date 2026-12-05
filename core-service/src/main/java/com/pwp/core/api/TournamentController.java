package com.pwp.core.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.social.TournamentRules;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.TournamentRepository;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.List;
import java.util.Map;

/**
 * Турниры ({@code docs/SOCIAL_PLAN.md} §3). Игровое API — только серверы по ключу ({@code AccessPolicy.SERVER_ONLY}),
 * управление — {@code /api/v1/admin/*} (сайт-модерация и судья из игры через {@code AdminAction}), сайт — публично и без
 * uuid. Отказ — {@code error} = код ({@code pwp_core.tournament.deny.<код>}).
 *
 * <ul>
 *   <li>{@code GET  /api/v1/tournaments/me/{uuid}} — турниры для экрана игрока и его команда
 *   <li>{@code POST /api/v1/tournaments/register} {uuid, id, name} · {@code /join} {uuid, id, code} · {@code /leave}
 *       {uuid, id}
 *   <li>{@code GET  /api/v1/tournaments/pending} — матчи к запуску (лобби) · {@code POST /claim} {id, match, server}
 *   <li>{@code POST /api/v1/tournaments/result} {id, match, winner, by} — итог с сервера матча; {@code /release}
 *       {id, match} — матч не состоялся (снять «идёт»)
 *   <li>{@code GET  /api/v1/tournaments/view/{id}} — страница с uuid (сервер)
 *   <li>админ: {@code GET /api/v1/admin/tournaments}, {@code POST /api/v1/admin/tournaments/save}, {@code POST
 *       /api/v1/admin/tournaments/{id}/status|result|reset}
 *   <li>публично: {@code GET /api/v1/public/tournaments}, {@code /public/tournament/{id}},
 *       {@code /public/tournament-events?after=N}
 * </ul>
 */
public class TournamentController {
    public TournamentController(Javalin app) {
        // ── игра ──
        app.get("/api/v1/tournaments/me/{uuid}", ctx -> {
            String uuid = CommunityController.uuid(ctx.pathParam("uuid"));
            ctx.json(ApiResponse.ok(TournamentRepository.me(uuid, now())));
        });

        app.get("/api/v1/tournaments/view/{id}", ctx -> view(ctx, true));

        app.post("/api/v1/tournaments/register", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            PlayerRepository.ensurePlayerExists(uuid);
            reply(ctx, TournamentRepository.register(uuid, num(o, "id"), str(o, "name"), now()));
        });

        app.post("/api/v1/tournaments/join", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = CommunityController.uuid(str(o, "uuid"));
            PlayerRepository.ensurePlayerExists(uuid);
            reply(ctx, TournamentRepository.join(uuid, num(o, "id"), str(o, "code"), now()));
        });

        app.post("/api/v1/tournaments/leave", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, TournamentRepository.leave(CommunityController.uuid(str(o, "uuid")), num(o, "id")));
        });

        app.get("/api/v1/tournaments/pending", ctx -> ctx.json(ApiResponse.ok(TournamentRepository.pending())));

        app.post("/api/v1/tournaments/claim", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            Map<String, Object> m = TournamentRepository.claim(num(o, "id"), (int) num(o, "match"), str(o, "server"), now());
            ctx.json(m == null ? ApiResponse.error("taken") : ApiResponse.ok(m));
        });

        app.post("/api/v1/tournaments/result", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, TournamentRepository.result(num(o, "id"), (int) num(o, "match"), num(o, "winner"), str(o, "by"), now()));
        });

        app.post("/api/v1/tournaments/release", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            boolean ok = TournamentRepository.release(num(o, "id"), (int) num(o, "match"), now());
            ctx.json(ApiResponse.ok(Map.of("released", ok)));
        });

        // ── управление ──
        app.get("/api/v1/admin/tournaments", ctx -> ctx.json(ApiResponse.ok(TournamentRepository.list(true))));

        app.get("/api/v1/admin/tournaments/{id}", ctx -> view(ctx, true));

        app.post("/api/v1/admin/tournaments/save", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            TournamentRepository.Draft d = new TournamentRepository.Draft(
                    str(o, "title"),
                    str(o, "description"),
                    str(o, "format"),
                    str(o, "kind"),
                    (int) num(o, "teamSize"),
                    (int) num(o, "maxTeams"),
                    str(o, "map"),
                    str(o, "mode"),
                    num(o, "startsAt"));
            Object[] r = TournamentRepository.save(num(o, "id"), d, str(o, "by"), now());
            ctx.json(r[0] != null ? ApiResponse.error((String) r[0]) : ApiResponse.ok(Map.of("id", r[1])));
        });

        app.post("/api/v1/admin/tournaments/{id}/status", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            TournamentRules.Status to = TournamentRules.Status.of(str(o, "status"));
            reply(ctx, TournamentRepository.setStatus(id(ctx), to, str(o, "by"), now()));
        });

        app.post("/api/v1/admin/tournaments/{id}/result", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, TournamentRepository.result(id(ctx), (int) num(o, "match"), num(o, "winner"), str(o, "by"), now()));
        });

        app.post("/api/v1/admin/tournaments/{id}/reset", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            reply(ctx, TournamentRepository.reset(id(ctx), (int) num(o, "match"), now()));
        });

        // ── сайт ──
        app.get("/api/v1/public/tournaments", ctx -> {
            Object list = PublicController.CACHE.get("tournaments", () -> {
                try {
                    return TournamentRepository.list(false);
                } catch (java.sql.SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
            ctx.json(ApiResponse.ok(list));
        });

        app.get("/api/v1/public/tournament/{id}", ctx -> view(ctx, false));

        app.get("/api/v1/public/tournament-events", ctx -> {
            long after = parse(ctx.queryParam("after"), 0);
            List<Map<String, Object>> ev = TournamentRepository.events(Math.max(0, after), 100);
            ctx.json(ApiResponse.ok(ev));
        });
    }

    private static void view(Context ctx, boolean uuids) throws java.sql.SQLException {
        Map<String, Object> m = TournamentRepository.view(id(ctx), uuids);
        if (m == null) {
            ctx.status(404).json(ApiResponse.error("tournament not found"));
            return;
        }
        ctx.json(ApiResponse.ok(m));
    }

    private static void reply(Context ctx, String deny) {
        ctx.json(deny != null ? ApiResponse.error(deny) : ApiResponse.ok(Map.of()));
    }

    private static long id(Context ctx) {
        return parse(ctx.pathParam("id"), 0);
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long num(JsonObject o, String k) {
        return parse(str(o, k), 0);
    }

    private static long parse(String s, long def) {
        if (s == null) return def;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
