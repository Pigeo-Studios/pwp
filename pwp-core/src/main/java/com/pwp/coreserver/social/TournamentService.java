package com.pwp.coreserver.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.ServerRole;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.social.TournamentRules;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreserver.community.ChatGuard;
import com.pwp.coreserver.community.ReportService;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Турниры на игровом сервере ({@code docs/SOCIAL_PLAN.md} §3): данные экрана «Турниры» (тип {@link #TYPE} — список и
 * моя команда, {@link #VIEW_TYPE} — сетка и составы), действия игрока (заявить команду, войти по коду, выйти, «В бой»)
 * и судьи (итог/переигровка — MODERATOR+, статус турнира — ADMIN+, оба через {@link AdminAction} в аудит). Правила
 * проверяет core ({@code TournamentRules}); клиенту uuid игроков не уходят — только ники.
 */
public final class TournamentService {
    public static final String TYPE = "tournaments";
    public static final String VIEW_TYPE = "tournamentView";
    private static final Pattern CODE = Pattern.compile("[a-z_]{1,32}");
    private static final Set<String> ACTIONS = Set.of("register", "join", "leave");

    private TournamentService() {}

    // ───────────────────────────── данные ─────────────────────────────

    public static CompletableFuture<JsonObject> fetchList(ServerPlayer p) {
        if (Bots.isBot(p) || !CoreApi.isConfigured()) return DataRequests.empty();
        CompletableFuture<JsonObject> me = CoreApi.tournamentsMe(p.getStringUUID());
        if (!PwpPermissions.has(p, StaffPerm.TOURNAMENT_MANAGE)) return me;
        // админу — ещё черновики и закрытые (управление статусом)
        return me.thenCombine(CoreApi.adminTournaments(), (m, all) -> {
            if (m == null) return null;
            JsonArray arr = CoreApi.isSuccess(all) ? CoreApi.dataArray(all) : null;
            JsonObject d = CoreApi.dataObject(m);
            if (d != null && arr != null) d.add("all", arr);
            return m;
        });
    }

    public static String listJson(ServerPlayer p, JsonObject resp) {
        JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
        if (d == null) return "{\"error\":true}";
        d.addProperty("judge", PwpPermissions.has(p, StaffPerm.TOURNAMENT_JUDGE));
        d.addProperty("admin", PwpPermissions.has(p, StaffPerm.TOURNAMENT_MANAGE));
        d.addProperty("lobby", !ServerRole.isMatchServer());
        return d.toString();
    }

    public static CompletableFuture<JsonObject> fetchView(ServerPlayer p, long id) {
        if (Bots.isBot(p) || !CoreApi.isConfigured() || id <= 0) return DataRequests.empty();
        return CoreApi.tournamentView(id, PwpPermissions.has(p, StaffPerm.TOURNAMENT_MANAGE));
    }

    /** Составы — ники; команда игрока помечена {@code mine}. */
    public static String viewJson(ServerPlayer p, JsonObject resp) {
        JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
        if (d == null) return "{\"error\":true}";
        // черновик (ещё не объявлен) — только организатору: core отдаёт серверу вид с uuid и черновиками, и перебором
        // id
        // любой игрок читал название, карту и формат будущего турнира (публичная страница черновики не показывает)
        if (d.has("status")
                && "DRAFT".equals(d.get("status").getAsString())
                && !PwpPermissions.has(p, StaffPerm.TOURNAMENT_MANAGE)) return "{\"error\":true}";
        String me = p.getStringUUID().toLowerCase(Locale.ROOT);
        JsonElement teams = d.get("teamList");
        if (teams != null && teams.isJsonArray()) {
            for (JsonElement t : teams.getAsJsonArray()) {
                JsonObject team = t.getAsJsonObject();
                JsonArray names = new JsonArray();
                boolean mine = false;
                JsonElement players = team.get("players");
                if (players != null && players.isJsonArray()) {
                    for (JsonElement pl : players.getAsJsonArray()) {
                        if (pl.isJsonObject()) {
                            JsonObject o = pl.getAsJsonObject();
                            names.add(o.has("name") ? o.get("name").getAsString() : "?");
                            if (o.has("uuid")
                                    && me.equalsIgnoreCase(o.get("uuid").getAsString())) mine = true;
                        } else {
                            names.add(pl);
                        }
                    }
                }
                team.add("players", names);
                team.addProperty("mine", mine);
            }
        }
        return d.toString();
    }

    // ───────────────────────────── действия игрока ─────────────────────────────

    public static void action(ServerPlayer p, String action, long id, String text) {
        if (!ACTIONS.contains(action) || Bots.isBot(p)) return;
        if (!CoreApi.isConfigured()) {
            deny(p, "offline");
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("uuid", p.getStringUUID());
        body.addProperty("id", id);
        if (action.equals("register")) {
            // название сборной видят все — фильтр как у чата
            if (!text.isBlank() && TournamentRules.normalizeTeamName(text) == null) {
                deny(p, "bad_name");
                return;
            }
            if (!ChatGuard.isClean(text)) {
                deny(p, "bad_words");
                return;
            }
            body.addProperty("name", text);
        }
        if (action.equals("join")) body.addProperty("code", text);
        ServerThread.thenForPlayer(CoreApi.tournamentAction(action, body), p, (online, resp) -> {
            if (resp == null) {
                deny(online, "offline");
                return;
            }
            if (!CoreApi.isSuccess(resp)) {
                deny(online, error(resp));
                return;
            }
            ReportService.notice(
                    online,
                    Component.translatable("pwp_core.tournament.ok." + action).withStyle(ChatFormatting.GREEN),
                    "success");
            refresh(online, id);
        });
    }

    /** «В бой»: в лобби — перенос на поднятый матч, где игрок в составе. */
    public static void play(ServerPlayer p, long id) {
        if (Bots.isBot(p)) return;
        if (ServerRole.isMatchServer()) {
            deny(p, "not_lobby");
            return;
        }
        com.pwp.lobby.tournament.TournamentLauncher.play(p, id);
    }

    // ───────────────────────────── судья ─────────────────────────────

    /** Итог матча сетки ({@code winner} — id команды) или переигровка ({@code winner = 0}). MODERATOR+. */
    public static void judge(ServerPlayer p, long id, int match, long winner) {
        JsonObject body = new JsonObject();
        body.addProperty("match", match);
        String action = winner > 0 ? "result" : "reset";
        if (winner > 0) {
            body.addProperty("winner", winner);
            body.addProperty("by", p.getGameProfile().getName());
        }
        String details = "tournament " + id + " match " + (match + 1) + (winner > 0 ? " winner " + winner : " reset");
        AdminAction.run(p, "tournament." + action, details, StaffPerm.TOURNAMENT_JUDGE, () -> CoreApi.adminTournament(
                        id, action, body)
                .thenApply(TournamentService::localizeError)
                .whenComplete((r, e) -> after(p, id, r)));
    }

    /** Статус турнира (открыть регистрацию, закрыть, старт, отмена…). ADMIN+. */
    public static void status(ServerPlayer p, long id, String status) {
        TournamentRules.Status to = TournamentRules.Status.of(status);
        JsonObject body = new JsonObject();
        body.addProperty("status", to.name());
        body.addProperty("by", p.getGameProfile().getName());
        AdminAction.run(
                p,
                "tournament.status",
                "tournament " + id + " -> " + to,
                StaffPerm.TOURNAMENT_MANAGE,
                () -> CoreApi.adminTournament(id, "status", body)
                        .thenApply(TournamentService::localizeError)
                        .whenComplete((r, e) -> after(p, id, r)));
    }

    /** Ошибка core — код; клиенту — ключ lang. */
    private static JsonObject localizeError(JsonObject resp) {
        if (resp != null && !CoreApi.isSuccess(resp))
            resp.addProperty("error", "pwp_core.tournament.deny." + safe(error(resp)));
        return resp;
    }

    private static void after(ServerPlayer p, long id, JsonObject resp) {
        p.server.execute(() -> {
            ServerPlayer online = p.server.getPlayerList().getPlayer(p.getUUID());
            if (online == null) return;
            if (CoreApi.isSuccess(resp)) {
                ReportService.notice(
                        online,
                        Component.translatable("pwp_core.tournament.ok.judge").withStyle(ChatFormatting.GREEN),
                        "success");
            } else {
                String key =
                        resp != null && resp.has("error") ? resp.get("error").getAsString() : "";
                ReportService.notice(
                        online,
                        Component.translatable(
                                        key.startsWith("pwp_core.tournament.deny.")
                                                ? key
                                                : "pwp_core.tournament.deny.offline")
                                .withStyle(ChatFormatting.RED),
                        "error");
            }
            refresh(online, id);
        });
    }

    private static void refresh(ServerPlayer p, long id) {
        DataRequests.refresh(p, TYPE);
        if (id <= 0) return;
        ServerThread.thenForPlayer(
                fetchView(p, id), p, (online, resp) -> DataRequests.send(online, VIEW_TYPE, viewJson(online, resp)));
    }

    public static void deny(ServerPlayer p, String code) {
        ReportService.notice(
                p,
                Component.translatable("pwp_core.tournament.deny." + safe(code)).withStyle(ChatFormatting.RED),
                "error");
    }

    private static String error(JsonObject resp) {
        return resp != null && resp.has("error") && !resp.get("error").isJsonNull()
                ? resp.get("error").getAsString()
                : "";
    }

    private static String safe(String code) {
        return code != null && CODE.matcher(code).matches() ? code : "unknown";
    }
}
